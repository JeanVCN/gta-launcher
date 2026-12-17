package com.jeanvitor.carlauncher

import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.service.notification.NotificationListenerService

/**
 * v24: nome da faixa no mini player. Le a sessao de midia ativa
 * (Spotify, YouTube, Musica BT) via acesso a notificacoes, que o
 * usuario concede uma vez em Configurar. Sem a permissao, o
 * player mostra so os controles.
 */
class TrackListener : NotificationListenerService() {
    companion object {
        @Volatile var track: String? = null
    }

    override fun onListenerConnected() {
        refresh()
    }

    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification?) {
        refresh()
    }

    private fun refresh() {
        try {
            val msm = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
            val sessions = msm.getActiveSessions(
                ComponentName(this, TrackListener::class.java)
            )
            for (c in sessions) {
                val md = c.metadata ?: continue
                val title = md.getString(MediaMetadata.METADATA_KEY_TITLE)
                val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST)
                if (!title.isNullOrBlank()) {
                    track = if (artist.isNullOrBlank()) title else "$title — $artist"
                    return
                }
            }
        } catch (_: Exception) {
        }
    }
}
