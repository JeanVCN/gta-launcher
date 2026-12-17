package com.jeanvitor.carlauncher

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

/**
 * v17: grade de apps propria, estilo GTA.
 *
 * O APPS antigo abria o seletor do sistema (ACTION_MAIN +
 * CATEGORY_LAUNCHER) e na central o app "Musica BT" nao
 * aparecia — apps fechados da multimidia (Musica BT, Telefone
 * BT, Radio FM, AV) muitas vezes nao declaram CATEGORY_LAUNCHER,
 * so ACTION_MAIN. Aqui listamos ACTION_MAIN inteiro: entra quem
 * tem LAUNCHER ou e app de sistema, um por pacote, e o toque
 * abre o componente direto.
 */
class AppsActivity : Activity() {

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val condensed = Typeface.create("sans-serif-condensed", Typeface.BOLD)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0E0E13.toInt())
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        root.addView(TextView(this).apply {
            text = "APPS"
            textSize = 26f
            typeface = condensed
            setTextColor(Color.WHITE)
        })
        root.addView(TextView(this).apply {
            text = "Inclui os apps da central (Música BT, Rádio FM, AV…)"
            textSize = 13f
            typeface = condensed
            setTextColor(0xFFB8B8CC.toInt())
            setPadding(0, 0, 0, dp(10))
        })

        val grid = GridLayout(this).apply {
            columnCount = if (resources.configuration.orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE) 6 else 4
        }

        val pm = packageManager
        val main = Intent(Intent.ACTION_MAIN)
        val all = try {
            pm.queryIntentActivities(main, 0)
        } catch (_: Exception) { emptyList() }
        val launcherPkgs = try {
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName }.toSet()
        } catch (_: Exception) { emptySet() }

        data class Entry(val label: String, val pkg: String,
                         val cls: String, val icon: android.graphics.drawable.Drawable)

        val byPkg = LinkedHashMap<String, Entry>()
        // Launcher primeiro (componente "oficial"), sistema depois.
        val sorted = all.sortedWith(
            compareByDescending<android.content.pm.ResolveInfo> {
                it.activityInfo.packageName in launcherPkgs
            }.thenBy { it.loadLabel(pm).toString().lowercase(Locale.getDefault()) })
        for (info in sorted) {
            val pkg = info.activityInfo.packageName
            if (pkg == packageName || byPkg.containsKey(pkg)) continue
            val isSystem = (info.activityInfo.applicationInfo.flags and
                ApplicationInfo.FLAG_SYSTEM) != 0
            if (pkg !in launcherPkgs && !isSystem) continue
            if (!info.activityInfo.exported) continue
            byPkg[pkg] = Entry(
                info.loadLabel(pm).toString(), pkg,
                info.activityInfo.name, info.loadIcon(pm))
        }

        for (entry in byPkg.values.sortedBy {
            it.label.lowercase(Locale.getDefault()) }) {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(12), dp(8), dp(10))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 4f
                    setColor(0xD9000000.toInt())
                }
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
                isClickable = true
                setOnClickListener { launch(entry.pkg, entry.cls) }
            }
            cell.addView(ImageView(this).apply {
                setImageDrawable(entry.icon)
                layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
            })
            cell.addView(TextView(this).apply {
                text = entry.label
                textSize = 13f
                typeface = condensed
                gravity = Gravity.CENTER
                maxLines = 2
                setTextColor(Color.WHITE)
                setPadding(0, dp(6), 0, 0)
            })
            grid.addView(cell)
        }

        root.addView(ScrollView(this).apply { addView(grid) })
        setContentView(root)
    }

    private fun launch(pkg: String, cls: String) {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(pkg, cls)
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            // Componente sem LAUNCHER pode recusar a categoria:
            // tenta sem, e por ultimo o launch intent do pacote.
            try {
                startActivity(Intent(Intent.ACTION_MAIN).apply {
                    component = ComponentName(pkg, cls)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                })
            } catch (_: Exception) {
                val fallback = packageManager.getLaunchIntentForPackage(pkg)
                if (fallback != null) {
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(fallback)
                } else {
                    Toast.makeText(this, "Não consegui abrir este app",
                        Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
