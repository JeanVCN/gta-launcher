package com.jeanvitor.carlauncher

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.Normalizer
import java.util.Locale

/**
 * v17: "radio" estilo GTA — roda de fontes + controles.
 *
 * Honestidade: nao existe API publica para sintonizar o FM de
 * central generica (app fechado do fabricante). Entao a roda
 * troca de FONTE igual ao GTA troca de estacao: Radio FM (abre
 * o app da central), Musica BT, Spotify, YouTube Music e
 * silencio. Play/pause/proxima/anterior vao por media keys do
 * Android, que controlam o que estiver tocando (inclusive o
 * Spotify do celular via Bluetooth).
 */
class RadioActivity : Activity() {

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private val condensed: Typeface
        get() = Typeface.create("sans-serif-condensed", Typeface.BOLD)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(0xE60E0E13.toInt())
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        root.addView(TextView(this).apply {
            text = "RÁDIO"
            textSize = 30f
            typeface = condensed
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "Escolha a fonte — igual trocar de estação"
            textSize = 13f
            typeface = condensed
            setTextColor(0xFFB8B8CC.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(14))
        })

        val sources = listOf(
            Triple("📻", "Rádio FM", { openByKeywords(
                listOf("radio", "fm"), "Rádio FM não encontrada nesta central") }),
            Triple("🎧", "Música BT", { openBtMusic() }),
            Triple("🟢", "Spotify", { openPackage("com.spotify.music",
                "Spotify não instalado aqui") }),
            Triple("▶", "YouTube Music", { openPackage(
                "com.google.android.apps.youtube.music",
                "YouTube Music não instalado aqui") }),
            Triple("🔇", "Silêncio", { mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE) })
        )
        for ((icon, label, action) in sources) {
            root.addView(Button(this).apply {
                text = "$icon  $label"
                textSize = 18f
                typeface = condensed
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 4f
                    setColor(0xD9000000.toInt())
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(56)
                ).apply { topMargin = dp(6) }
                setOnClickListener { action() }
            })
        }

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        }
        listOf(
            "⏮" to KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            "⏯" to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            "⏭" to KeyEvent.KEYCODE_MEDIA_NEXT,
            "🔉" to -1,
            "🔊" to -2
        ).forEach { (label, code) ->
            controls.addView(Button(this).apply {
                text = label
                textSize = 20f
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 4f
                    setColor(0xFF26262E.toInt())
                }
                layoutParams = LinearLayout.LayoutParams(dp(64), dp(56))
                    .apply { marginStart = dp(4); marginEnd = dp(4) }
                setOnClickListener {
                    when (code) {
                        -1 -> volume(AudioManager.ADJUST_LOWER)
                        -2 -> volume(AudioManager.ADJUST_RAISE)
                        else -> mediaKey(code)
                    }
                }
            })
        }
        root.addView(controls)
        setContentView(root)
    }

    private fun mediaKey(code: Int) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun volume(dir: Int) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir,
            AudioManager.FLAG_SHOW_UI)
    }

    private fun norm(t: String): String = Normalizer
        .normalize(t.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")

    /** Abre app do sistema por palavra no rotulo/pacote (FM, BT). */
    /** v33: mesma descoberta ampla do START (BtApps). */
    private fun openBtMusic() {
        val bt = BtApps.best(this, music = true)
        if (bt == null || !BtApps.launch(this, bt)) {
            Toast.makeText(this,
                "App de Música BT não identificado nesta central. " +
                "Veja Configurar → Diagnóstico e me mande a foto.",
                Toast.LENGTH_LONG).show()
        }
    }

    private fun openByKeywords(keywords: List<String>, notFound: String) {
        val pm = packageManager
        val apps = try {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN), 0)
        } catch (_: Exception) { emptyList() }
        val match = apps.firstOrNull { info ->
            val hay = norm(info.loadLabel(pm).toString() + " " +
                info.activityInfo.packageName)
            keywords.any { hay.contains(it) } && info.activityInfo.exported
        }
        if (match == null) {
            Toast.makeText(this, notFound, Toast.LENGTH_LONG).show()
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_MAIN).apply {
                component = ComponentName(match.activityInfo.packageName,
                    match.activityInfo.name)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            })
        } catch (_: Exception) {
            Toast.makeText(this, "Não consegui abrir", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openPackage(pkg: String, notFound: String) {
        val intent = packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            Toast.makeText(this, notFound, Toast.LENGTH_LONG).show()
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }
}
