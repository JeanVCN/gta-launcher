package com.jeanvitor.carlauncher

import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService

/**
 * v24: nome da faixa no mini player. Le a sessao de midia ativa
 * (Spotify, YouTube, Musica BT) via acesso a notificacoes, que o
 * usuario concede uma vez em Configurar. Sem a permissao, o
 * player mostra so os controles.
 *
 * v36: o Jean confirmou o acesso a notificacoes liberado, mas o
 * nome nao aparecia — no Bluetooth (AVRCP) os metadados chegam
 * DEPOIS da notificacao/sessao, e o refresh antigo so rodava na
 * conexao e em notificacao nova, perdendo a faixa. Agora cada
 * sessao ativa ganha um MediaController.Callback
 * (onMetadataChanged/onPlaybackStateChanged -> refresh) e a
 * lista de sessoes e acompanhada via
 * OnActiveSessionsChangedListener, sem callback duplicado.
 * Se a central nunca publicar sessao/metadados do BT, o nome
 * fica "♪ —" mesmo: limitacao da central, nao inventamos faixa.
 */
class TrackListener : NotificationListenerService() {
    companion object {
        @Volatile var track: String? = null

        // v36: sessao ativa p/ os controles do mini player
        // (preferindo a que esta tocando). Null se a central
        // nao publicar sessao nenhuma.
        @Volatile var controller: MediaController? = null
    }

    private val handler = Handler(Looper.getMainLooper())

    // Callbacks registrados, por token da sessao (sem duplicar).
    private val registered =
        mutableMapOf<MediaSession.Token, MediaController.Callback>()
    private var sessionsListener:
        MediaSessionManager.OnActiveSessionsChangedListener? = null

    override fun onListenerConnected() {
        refresh()
        watchSessions()
    }

    override fun onListenerDisconnected() {
        try {
            val msm = getSystemService(MEDIA_SESSION_SERVICE)
                as MediaSessionManager
            sessionsListener?.let {
                msm.removeOnActiveSessionsChangedListener(it)
            }
        } catch (_: Exception) {
        }
        sessionsListener = null
        // Controllers somem com o listener; limpa o registro
        // para reconectar sem achar que ja esta registrado.
        registered.clear()
    }

    override fun onNotificationPosted(
        sbn: android.service.notification.StatusBarNotification?
    ) {
        refresh()
    }

    /** Acompanha sessoes que nascem/morrem depois da conexao. */
    private fun watchSessions() {
        try {
            val msm = getSystemService(MEDIA_SESSION_SERVICE)
                as MediaSessionManager
            if (sessionsListener == null) {
                val listener =
                    MediaSessionManager.OnActiveSessionsChangedListener {
                        refresh()
                    }
                msm.addOnActiveSessionsChangedListener(
                    listener,
                    ComponentName(this, TrackListener::class.java),
                    handler
                )
                sessionsListener = listener
            }
        } catch (_: Exception) {
        }
    }

    private fun refresh() {
        try {
            val msm = getSystemService(MEDIA_SESSION_SERVICE)
                as MediaSessionManager
            val sessions = msm.getActiveSessions(
                ComponentName(this, TrackListener::class.java)
            )
            syncCallbacks(sessions)
            controller = sessions.firstOrNull {
                it.playbackState?.state == PlaybackState.STATE_PLAYING
            } ?: sessions.firstOrNull { it.metadata != null }
                ?: sessions.firstOrNull()
            for (c in sessions) {
                val md = c.metadata ?: continue
                val title = md.getString(MediaMetadata.METADATA_KEY_TITLE)
                val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST)
                if (!title.isNullOrBlank()) {
                    track = if (artist.isNullOrBlank()) title
                        else "$title — $artist"
                    return
                }
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Um callback por sessao ativa: registra nas novas, tira das
     * que sumiram. E o callback que pega o metadado do Bluetooth
     * chegando atrasado.
     */
    private fun syncCallbacks(sessions: List<MediaController>) {
        try {
            val alive = sessions.map { it.sessionToken }.toSet()
            val dead = registered.keys.filter { it !in alive }
            for (token in dead) registered.remove(token)
            for (c in sessions) {
                if (c.sessionToken in registered) continue
                val callback = object : MediaController.Callback() {
                    override fun onMetadataChanged(
                        metadata: MediaMetadata?
                    ) {
                        refresh()
                    }

                    override fun onPlaybackStateChanged(
                        state: PlaybackState?
                    ) {
                        refresh()
                    }

                    override fun onSessionDestroyed() {
                        registered.remove(c.sessionToken)
                        refresh()
                    }
                }
                try {
                    c.registerCallback(callback, handler)
                    registered[c.sessionToken] = callback
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
    }
}
