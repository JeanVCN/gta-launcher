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
 *
 * v37: nome da faixa tambem pelas notificacoes do app
 * Bluetooth da central (pacote nxos/yunovo ou o pacote que o
 * BtApps identifica como Musica BT): titulo/texto da
 * notificacao viram candidato quando a sessao nao entrega
 * metadado. E o refresh consulta os metadados AVRCP
 * (AvrcpControl) como outra fonte. Sessao de midia continua
 * tendo prioridade sobre notificacao.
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

    // v37: faixa vinda de notificacao do app BT da central
    // (so vale enquanto a sessao de midia nao entregar nome).
    @Volatile private var notifTrack: String? = null

    // Pacote da Musica BT (BtApps), descoberto em segundo
    // plano uma vez — a varredura nao pode travar o listener.
    @Volatile private var btPkg: String? = null
    @Volatile private var btPkgSearched = false

    override fun onListenerConnected() {
        AvrcpControl.ensureInit(this)
        refresh()
        watchSessions()
        // Notificacoes ja ativas (musica ja tocando ao ligar).
        try {
            activeNotifications?.forEach { inspectNotification(it) }
        } catch (_: Exception) {
        }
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
        if (sbn != null) inspectNotification(sbn)
        refresh()
    }

    override fun onNotificationRemoved(
        sbn: android.service.notification.StatusBarNotification?
    ) {
        // Notificacao do BT sumiu: nao segura nome velho.
        if (sbn != null && isVendorBt(sbn.packageName)) {
            notifTrack = null
            refresh()
        }
    }

    private fun isVendorBt(pkg: String?): Boolean {
        if (pkg.isNullOrBlank()) return false
        val lower = pkg.lowercase()
        return lower.contains("nxos") || lower.contains("yunovo") ||
            pkg == btPkg
    }

    /**
     * v37: titulo/texto da notificacao do app BT da central
     * como candidato a nome da faixa. So pacotes do fabricante
     * (ou o pacote Musica BT do BtApps) — notificacao de
     * outros apps nao vira faixa.
     */
    private fun inspectNotification(
        sbn: android.service.notification.StatusBarNotification
    ) {
        try {
            if (!isVendorBt(sbn.packageName)) {
                searchBtPkgOnce()
                if (!isVendorBt(sbn.packageName)) return
            }
            val extras = sbn.notification?.extras ?: return
            fun text(key: String) =
                extras.getCharSequence(key)?.toString()?.trim()
            val title = text(
                android.app.Notification.EXTRA_TITLE)
            val body = text(android.app.Notification.EXTRA_TEXT)
                ?: text(android.app.Notification.EXTRA_SUB_TEXT)
            val candidate = when {
                !title.isNullOrBlank() && !body.isNullOrBlank() &&
                    title != body -> "$title — $body"
                !title.isNullOrBlank() -> title
                !body.isNullOrBlank() -> body
                else -> null
            }
            // Rotulos genericos do app nao sao faixa.
            if (candidate.isNullOrBlank() ||
                candidate.equals("Musica BT", ignoreCase = true) ||
                candidate.equals("Música BT", ignoreCase = true) ||
                candidate.equals("Bluetooth", ignoreCase = true)
            ) return
            notifTrack = candidate
            if (track == null) track = candidate
        } catch (_: Exception) {
        }
    }

    private fun searchBtPkgOnce() {
        if (btPkgSearched) return
        btPkgSearched = true
        val appCtx = applicationContext
        Thread {
            try {
                btPkg = BtApps.best(appCtx, music = true)?.pkg
                // Reexamina as ativas ja sabendo o pacote.
                handler.post {
                    try {
                        activeNotifications?.forEach {
                            inspectNotification(it)
                        }
                    } catch (_: Exception) {
                    }
                }
            } catch (_: Exception) {
            }
        }.start()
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
            // v37: sessao sem metadado — tenta AVRCP direto e,
            // por ultimo, a notificacao do app BT da central.
            track = AvrcpControl.fetchTrack(this) ?: notifTrack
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
