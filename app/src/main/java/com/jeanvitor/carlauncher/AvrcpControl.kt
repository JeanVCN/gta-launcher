package com.jeanvitor.carlauncher

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.media.MediaMetadata
import android.view.KeyEvent
import java.lang.reflect.Method

/**
 * v37: controle AVRCP direto, via reflection (melhor esforco).
 *
 * Na v36 o Jean confirmou: rota e volume funcionam, mas nome
 * da faixa nao aparece e anterior/play/proxima nao controlam a
 * Musica BT. As camadas da v36 (sessao de midia,
 * dispatchMediaKeyEvent, broadcast pro app BT) nao pegaram no
 * stack fechado da central (cn.yunovo.nxos.bt).
 *
 * O caminho que sobra e o perfil Bluetooth AVRCP controller
 * (a central como controle remoto do celular): e API escondida
 * do Android (BluetoothAvrcpController, perfil 12), entao tudo
 * aqui e reflection defensiva com try/catch — se a central nao
 * expuser o perfil, nada quebra, so nao controla, e o
 * diagnostico registra onde parou. Nada de sucesso inventado:
 * o veredito e o teste do Jean na multimidia.
 */
object AvrcpControl {

    @Volatile private var proxy: BluetoothProfile? = null
    @Volatile private var initStarted = false

    // Estado presumido p/ alternar play/pause quando nao da pra
    // ler o estado real: o Jean toca pause com a musica
    // tocando, entao comeca "tocando" e alterna a cada toque.
    @Volatile private var assumedPlaying = true

    /** Registra a ultima tentativa p/ linha do diagnostico. */
    fun record(ctx: Context, msg: String) {
        try {
            LauncherPrefs.prefs(ctx).edit()
                .putString(LauncherPrefs.KEY_MEDIA_LAST, msg)
                .putLong(LauncherPrefs.KEY_MEDIA_AT,
                    System.currentTimeMillis())
                .apply()
        } catch (_: Exception) {
        }
    }

    private fun profileId(): Int = try {
        BluetoothProfile::class.java
            .getField("AVRCP_CONTROLLER").getInt(null)
    } catch (_: Exception) {
        12 // BluetoothProfile.AVRCP_CONTROLLER (escondido)
    }

    /** Liga no perfil AVRCP controller (assincrono, uma vez). */
    fun ensureInit(ctx: Context) {
        if (proxy != null || initStarted) return
        initStarted = true
        val appCtx = ctx.applicationContext
        try {
            val adapter = BluetoothAdapter.getDefaultAdapter()
            if (adapter == null) {
                record(appCtx, "avrcp: sem adaptador Bluetooth")
                return
            }
            val ok = adapter.getProfileProxy(appCtx,
                object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(
                        profile: Int, p: BluetoothProfile?
                    ) {
                        proxy = p
                        val n = try {
                            p?.connectedDevices?.size ?: 0
                        } catch (_: Exception) { -1 }
                        record(appCtx,
                            "avrcp: proxy conectado, " +
                            "$n aparelho(s); sessao ativa " +
                            if (TrackListener.controller != null)
                                "sim" else "nao")
                        // Ja conectado: tenta pegar a faixa.
                        fetchTrack(appCtx)?.let {
                            TrackListener.track = it
                        }
                    }

                    override fun onServiceDisconnected(profile: Int) {
                        proxy = null
                        initStarted = false
                    }
                }, profileId())
            if (!ok) {
                initStarted = false
                record(appCtx,
                    "avrcp: getProfileProxy recusado " +
                    "(perfil ${profileId()})")
            }
        } catch (e: Exception) {
            initStarted = false
            record(appCtx,
                "avrcp: erro ao ligar ${e.javaClass.simpleName}")
        }
    }

    private fun method(name: String, vararg types: Class<*>): Method? =
        try {
            proxy?.javaClass?.getMethod(name, *types)
        } catch (_: Exception) {
            null
        }

    private fun devices(): List<BluetoothDevice> = try {
        proxy?.connectedDevices ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    /**
     * Envia anterior/play/pause/proxima via AVRCP passthrough.
     * Retorna true so se o comando foi entregue ao perfil.
     */
    fun send(ctx: Context, code: Int): Boolean {
        ensureInit(ctx)
        val p = proxy
        if (p == null) {
            record(ctx, "avrcp: proxy ainda nao conectado; " +
                "sessao ativa " +
                if (TrackListener.controller != null) "sim" else "nao")
            return false
        }
        val devs = devices()
        if (devs.isEmpty()) {
            record(ctx, "avrcp: proxy ok, nenhum aparelho " +
                "conectado; sessao ativa " +
                if (TrackListener.controller != null) "sim" else "nao")
            return false
        }
        val send = method("sendPassThroughCommand",
            BluetoothDevice::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!)
        if (send == null) {
            record(ctx, "avrcp: sem sendPassThroughCommand " +
                "(${p.javaClass.simpleName})")
            return false
        }
        val key = when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                val playing = playbackPlaying(devs.first())
                    ?: assumedPlaying
                assumedPlaying = !playing
                if (playing) KeyEvent.KEYCODE_MEDIA_PAUSE
                else KeyEvent.KEYCODE_MEDIA_PLAY
            }
            else -> code
        }
        var delivered = false
        var error: String? = null
        for (dev in devs) {
            try {
                // KEY_STATE_PRESSED=0, KEY_STATE_RELEASED=1
                val down = send.invoke(p, dev, key, 0)
                val up = send.invoke(p, dev, key, 1)
                if (down == true || up == true) delivered = true
            } catch (e: Exception) {
                error = (e.cause ?: e).javaClass.simpleName
            }
        }
        record(ctx, "avrcp: proxy ok, ${devs.size} aparelho(s), " +
            "tecla $key " +
            (if (delivered) "entregue" else "recusada") +
            (error?.let { " (erro $it)" } ?: "") +
            "; sessao ativa " +
            if (TrackListener.controller != null) "sim" else "nao")
        return delivered
    }

    /** Estado real via reflection, se o perfil expuser. */
    private fun playbackPlaying(dev: BluetoothDevice): Boolean? {
        val p = proxy ?: return null
        for (name in listOf("getPlaybackState",
            "getCurrentMediaState")) {
            val m = method(name, BluetoothDevice::class.java)
                ?: continue
            try {
                val state = m.invoke(p, dev) ?: continue
                // PlaybackState.getState(): PLAYING=3
                val getState = state.javaClass
                    .getMethod("getState")
                val value = getState.invoke(state) as? Int
                    ?: continue
                return value == 3
            } catch (_: Exception) {
            }
        }
        return null
    }

    /**
     * Nome da faixa via metadados AVRCP, se o perfil expuser
     * getMetadata. Null quando nao da — sem inventar faixa.
     */
    fun fetchTrack(ctx: Context): String? {
        ensureInit(ctx)
        val p = proxy ?: return null
        val dev = devices().firstOrNull() ?: return null
        val m = method("getMetadata", BluetoothDevice::class.java)
            ?: return null
        return try {
            val md = m.invoke(p, dev) as? MediaMetadata
                ?: return null
            val title = md.getString(
                MediaMetadata.METADATA_KEY_TITLE)
            val artist = md.getString(
                MediaMetadata.METADATA_KEY_ARTIST)
            if (title.isNullOrBlank()) null
            else if (artist.isNullOrBlank()) title
            else "$title — $artist"
        } catch (_: Exception) {
            null
        }
    }
}
