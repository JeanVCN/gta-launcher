package com.jeanvitor.carlauncher

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.session.PlaybackState
import android.view.KeyEvent

/**
 * v36: controle de midia compartilhado (mini player da home e
 * tela RADIO). Na central do Jean pause/proxima/anterior nao
 * faziam nada: a reproducao Bluetooth (A2DP) mora no
 * celular/stack do fabricante e a media key local nao chega la
 * v37: o Jean testou a v36 — rota e volume ok, mas nome da
 * faixa e anterior/play/proxima seguem sem responder. Nova
 * primeira camada: AVRCP controller via reflection
 * (AvrcpControl), o caminho de controle remoto Bluetooth.
 * Depois as camadas da v36:
 * 1) AVRCP passthrough direto pro celular conectado;
 * 2) sessao de midia ativa (TrackListener) via
 *    transportControls — caminho certo quando existe;
 * 3) dispatchMediaKeyEvent (celular/Spotify local);
 * 4) broadcast ACTION_MEDIA_BUTTON direto pro pacote do app
 *    BT da central (BtApps), em segundo plano.
 * Melhor esforco em stack fechado: se nenhum pegar, o teste
 * na multimidia diz, e o diagnostico registra a tentativa.
 */
object MediaControls {

    fun send(ctx: Context, code: Int) {
        // v37: AVRCP primeiro (Musica BT mora no celular).
        // Se entregar, para aqui; senao cai nas camadas v36.
        try {
            if (AvrcpControl.send(ctx, code)) return
        } catch (_: Exception) {
        }
        val controller = TrackListener.controller
        if (controller != null) {
            try {
                val tc = controller.transportControls
                when (code) {
                    KeyEvent.KEYCODE_MEDIA_NEXT -> tc.skipToNext()
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> tc.skipToPrevious()
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> tc.pause()
                    KeyEvent.KEYCODE_MEDIA_PLAY -> tc.play()
                    else -> {
                        val playing = controller.playbackState?.state ==
                            PlaybackState.STATE_PLAYING
                        if (playing) tc.pause() else tc.play()
                    }
                }
                return
            } catch (_: Exception) {
            }
        }
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE)
                as AudioManager
            am.dispatchMediaKeyEvent(
                KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(
                KeyEvent(KeyEvent.ACTION_UP, code))
        } catch (_: Exception) {
        }
        val appCtx = ctx.applicationContext
        Thread {
            try {
                val pkg = BtApps.best(appCtx, music = true)?.pkg
                if (pkg != null) {
                    for (action in listOf(
                        KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                        val intent = Intent(
                            Intent.ACTION_MEDIA_BUTTON).apply {
                            setPackage(pkg)
                            putExtra(Intent.EXTRA_KEY_EVENT,
                                KeyEvent(action, code))
                        }
                        appCtx.sendBroadcast(intent)
                    }
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    /** Volume do aparelho (funciona na central — Jean confirmou). */
    fun volume(ctx: Context, dir: Int) {
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE)
                as AudioManager
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir,
                AudioManager.FLAG_SHOW_UI)
        } catch (_: Exception) {
        }
    }
}
