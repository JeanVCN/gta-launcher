package com.jeanvitor.carlauncher

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Atualizador interno via GitHub Releases (v8).
 *
 * Repositorio do Jean (slug exato, com hifen no final):
 *   JeanVCN/gta-launcher
 * O app consulta a release mais recente, compara a tag com a
 * versao instalada e, se houver APK novo, baixa dentro do app e
 * abre o instalador do Android. O toque final em "Instalar" e do
 * Jean: atualizacao silenciosa so a Play Store faz.
 *
 * Sem token embutido: funciona com repositorio publico e uma
 * Release publicada com o .apk anexado. Repositorio privado, sem
 * release ou sem internet = mensagem clara, sem travar.
 */
object Updater {

    const val REPO = "JeanVCN/gta-launcher"
    // v18: SEM api.github.com. A API sem login limita por IP
    // (403 rate limit) e a central do Jean tomou esse bloqueio
    // em 17/12/2026. A pagina /releases/latest redireciona para
    // /releases/tag/vN sem limite de API: lemos o Location e
    // montamos a URL do asset pelo padrao car-launcher-vN.apk
    // que o workflow de release sempre publica.
    private const val LATEST_URL =
        "https://github.com/JeanVCN/gta-launcher/releases/latest"

    data class Release(
        val tag: String,
        val name: String,
        val notes: String,
        val apkUrl: String,
        val apkName: String
    )

    fun installedCode(activity: Activity): Int = try {
        @Suppress("DEPRECATION")
        activity.packageManager.getPackageInfo(activity.packageName, 0)
            .versionCode
    } catch (_: Exception) { 0 }

    fun installedVersion(activity: Activity): String = try {
        activity.packageManager.getPackageInfo(activity.packageName, 0)
            .versionName ?: "?"
    } catch (_: Exception) { "?" }

    /** Checagem discreta ao abrir: no maximo 1x/dia, erro = silencio. */
    fun checkOnLaunch(activity: Activity) {
        val prefs = LauncherPrefs.prefs(activity)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (prefs.getString("update_checked_day", "") == today) return
        prefs.edit().putString("update_checked_day", today).apply()
        check(activity, manual = false)
    }

    fun check(activity: Activity, manual: Boolean) {
        Thread {
            val result = fetchLatest(activity)
            Handler(Looper.getMainLooper()).post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                result.fold(
                    onSuccess = { release ->
                        if (isNewer(release.tag, installedVersion(activity), installedCode(activity))) {
                            showUpdateDialog(activity, release)
                        } else if (manual) {
                            AlertDialog.Builder(activity)
                                .setTitle("Launcher atualizado")
                                .setMessage(
                                    "Você já está na versão mais recente " +
                                    "(${installedVersion(activity)}). " +
                                    "Última release no GitHub: ${release.tag}.")
                                .setPositiveButton("Beleza", null)
                                .show()
                        }
                    },
                    onFailure = { e ->
                        if (manual) {
                            AlertDialog.Builder(activity)
                                .setTitle("Não consegui checar atualização")
                                .setMessage(e.message ?: "Erro desconhecido.")
                                .setPositiveButton("Beleza", null)
                                .show()
                        }
                        // Automatica: offline/sem release = silencio.
                    }
                )
            }
        }.start()
    }

    private fun fetchLatest(activity: Activity): Result<Release> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(LATEST_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = false
                requestMethod = "HEAD"
                setRequestProperty("User-Agent", "CarLauncher-Astra")
            }
            val code = conn.responseCode
            val location = conn.getHeaderField("Location") ?: ""
            val tag = location.substringAfterLast("/tag/").trim()
                .takeIf { it.isNotEmpty() && !it.contains("/") }
            when {
                (code in 300..399) && tag != null -> Result.success(Release(
                    tag = tag,
                    name = tag,
                    notes = "",
                    apkUrl = "https://github.com/$REPO/releases/download/" +
                        "$tag/car-launcher-$tag.apk",
                    apkName = "car-launcher-$tag.apk"
                ))
                code == 404 -> Result.failure(Exception(
                    "Nenhuma release encontrada em github.com/$REPO. " +
                    "Confira se o repositório está público e se já " +
                    "existe uma Release publicada com o APK anexado."))
                else -> Result.failure(Exception(
                    "O GitHub respondeu $code ao checar atualização. " +
                    "Tente de novo com internet."))
            }
        } catch (_: Exception) {
            // v34: data errada da central quebra o certificado
            // HTTPS do GitHub (foi o caso 04/05 na v33).
            val clock = ClockCheck.warning(activity)
            Result.failure(Exception(
                "Sem internet ou GitHub inacessível agora. " +
                "Conecte no Wi-Fi e tente de novo." +
                (if (clock != null) "\n\n$clock" else "")))
        } finally {
            conn?.disconnect()
        }
    }

    /** "v9", "0.9", "v0.9.1" > "0.8" ? Compara numero a numero. */
    fun isNewer(tag: String, installed: String, installedCode: Int = 0): Boolean {
        fun parts(v: String): List<Int> =
            v.trim().removePrefix("v").removePrefix("V")
                .split(Regex("[^0-9]+"))
                .filter { it.isNotEmpty() }
                .mapNotNull { it.toIntOrNull() }
        val t = parts(tag)
        val i = parts(installed)
        if (t.isEmpty()) return false
        // Tag de um numero so ("v17") compara com o versionCode
        // (17), nao com o versionName (1.7) — senao a propria
        // versao instalada pareceria sempre desatualizada.
        if (t.size == 1) return t[0] > installedCode
        for (idx in 0 until maxOf(t.size, i.size)) {
            val tv = t.getOrElse(idx) { 0 }
            val iv = i.getOrElse(idx) { 0 }
            if (tv != iv) return tv > iv
        }
        return false
    }

    private fun showUpdateDialog(activity: Activity, release: Release) {
        val notes = release.notes.take(600)
        AlertDialog.Builder(activity)
            .setTitle("Versão ${release.tag} disponível")
            .setMessage(
                "Você está na ${installedVersion(activity)}. " +
                "Baixar e instalar a ${release.tag} agora?" +
                if (notes.isNotEmpty()) "\n\n$notes" else "")
            .setPositiveButton("Baixar e instalar") { _, _ ->
                downloadAndInstall(activity, release)
            }
            .setNegativeButton("Depois", null)
            .show()
    }

    private fun downloadAndInstall(activity: Activity, release: Release) {
        if (Build.VERSION.SDK_INT >= 26 &&
            !activity.packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(activity)
                .setTitle("Permitir instalar pelo launcher")
                .setMessage(
                    "O Android precisa da sua permissão para o Car " +
                    "Launcher instalar atualizações. Toque em " +
                    "\"Abrir configurações\", ative \"Permitir desta " +
                    "fonte\" e depois toque em Atualizar de novo.")
                .setPositiveButton("Abrir configurações") { _, _ ->
                    try {
                        activity.startActivity(Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${activity.packageName}")))
                    } catch (_: Exception) {
                        Toast.makeText(activity,
                            "Abra Configurações → Apps → Car Launcher",
                            Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("Cancelar", null)
                .show()
            return
        }

        val bar = ProgressBar(
            activity, null, android.R.attr.progressBarStyleHorizontal)
        bar.max = 100
        val label = TextView(activity).apply { text = "Baixando…" }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
            addView(label)
            addView(bar)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Baixando ${release.tag}")
            .setView(box)
            .setCancelable(false)
            .create()
        dialog.show()

        Thread {
            val main = Handler(Looper.getMainLooper())
            try {
                val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
                val out = File(dir, "car-launcher-update.apk")
                var conn: HttpURLConnection? = null
                try {
                    conn = (URL(release.apkUrl).openConnection()
                        as HttpURLConnection).apply {
                        connectTimeout = 15_000
                        readTimeout = 30_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "CarLauncher-Astra")
                    }
                    if (conn.responseCode !in 200..299) {
                        throw Exception("download respondeu ${conn.responseCode}")
                    }
                    val total = conn.contentLengthLong
                    conn.inputStream.use { input ->
                        out.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                done += n
                                if (total > 0) {
                                    val pct = (done * 100 / total).toInt()
                                    main.post {
                                        bar.progress = pct
                                        label.text =
                                            "Baixando… $pct% " +
                                            "(${done / 1024} KB)"
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    conn?.disconnect()
                }
                // Sanidade: APK e um zip (PK) de tamanho plausivel.
                val head = ByteArray(2)
                out.inputStream().use { it.read(head) }
                if (out.length() < 100_000 ||
                    head[0] != 'P'.code.toByte() ||
                    head[1] != 'K'.code.toByte()) {
                    throw Exception("arquivo baixado não parece um APK")
                }
                main.post {
                    dialog.dismiss()
                    openInstaller(activity, out)
                }
            } catch (e: Exception) {
                main.post {
                    dialog.dismiss()
                    AlertDialog.Builder(activity)
                        .setTitle("Download falhou")
                        .setMessage(
                            "Não consegui baixar a atualização " +
                            "(${e.message}). Confira a internet e " +
                            "tente de novo em Configurar → Atualizar.")
                        .setPositiveButton("Beleza", null)
                        .show()
                }
            }
        }.start()
    }

    private fun openInstaller(activity: Activity, apk: File) {
        val uri = Uri.parse(
            "content://${activity.packageName}.files/updates/${apk.name}")
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            activity.startActivity(intent)
            Toast.makeText(activity,
                "Toque em Instalar para concluir a atualização.",
                Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(activity,
                "Não consegui abrir o instalador: ${e.message}",
                Toast.LENGTH_LONG).show()
        }
    }
}

/**
 * FileProvider minimo, sem AndroidX: serve so o APK baixado em
 * cacheDir/updates/ para o instalador do Android (content://).
 */
class ApkFileProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        val name = uri.lastPathSegment ?: return null
        if (name.contains("/") || name.contains("..")) return null
        val file = File(File(ctx.cacheDir, "updates"), name)
        if (!file.exists()) return null
        return ParcelFileDescriptor.open(
            file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String =
        "application/vnd.android.package-archive"
    override fun query(
        uri: Uri, projection: Array<out String>?,
        selection: String?, selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(
        uri: Uri, selection: String?, selectionArgs: Array<out String>?
    ): Int = 0
    override fun update(
        uri: Uri, values: ContentValues?,
        selection: String?, selectionArgs: Array<out String>?
    ): Int = 0
}
