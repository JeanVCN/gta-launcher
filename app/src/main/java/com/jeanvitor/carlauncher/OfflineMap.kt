package com.jeanvitor.carlauncher

import android.content.Context
import java.io.File

/**
 * Mapa offline de Cianorte (v5): PMTiles vetorial embutido no APK.
 *
 * A v4 baixava tiles raster em massa de tile.openstreetmap.org e o
 * servidor de voluntarios do OSM bloqueou (403 "Access blocked"),
 * com as imagens de erro indo parar no cache. Nao contornamos esse
 * bloqueio: a v5 nao baixa tile raster nenhum. Em vez disso, um
 * extrato regional unico (Protomaps, dados OpenStreetMap) de
 * Cianorte e regiao ja vem dentro do APK em assets/cianorte.pmtiles
 * (bbox lon -52.76..-52.46, lat -23.80..-23.52, zoom max 15,
 * ~2,9 MB) e e renderizado localmente pelo MapLibre GL JS em
 * WebView, sem internet e sem chave.
 *
 * Na primeira abertura da v5, o cache de tiles raster da v4
 * (files/tiles/, com os 403) e apagado automaticamente.
 */
object OfflineMap {

    const val ASSET_NAME = "cianorte.pmtiles"
    const val CENTER_LAT = -23.66
    const val CENTER_LNG = -52.61

    private const val PREF_MIGRATED = "v5_pmtiles_migrated"

    /** Apaga o cache raster bloqueado da v4, uma unica vez. */
    fun migrateFromV4(ctx: Context) {
        val prefs = LauncherPrefs.prefs(ctx)
        if (prefs.getBoolean(PREF_MIGRATED, false)) return
        Thread {
            try {
                File(ctx.filesDir, "tiles").deleteRecursively()
            } catch (_: Exception) {
                // Best-effort: se nao apagar agora, tenta na proxima.
                return@Thread
            }
            prefs.edit().putBoolean(PREF_MIGRATED, true).apply()
        }.start()
    }

    /** Tamanho do PMTiles embutido, em bytes (ler fora da UI). */
    fun bundledBytes(ctx: Context): Long = try {
        ctx.assets.open(ASSET_NAME).use { input ->
            var total = 0L
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
            }
            total
        }
    } catch (_: Exception) {
        0L
    }

    fun statusText(ctx: Context): String {
        val mb = bundledBytes(ctx) / (1024.0 * 1024.0)
        return if (mb > 0)
            "Mapa offline de Cianorte: incluído no app • %.1f MB".format(mb)
        else
            "Mapa offline de Cianorte: incluído no app"
    }
}
