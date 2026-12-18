package com.jeanvitor.carlauncher

import android.content.Context
import android.content.SharedPreferences

/** Preferencias persistentes do launcher (tema e toggles). */
object LauncherPrefs {
    private const val FILE = "launcher_prefs"
    const val KEY_THEME = "theme"
    const val KEY_SHOW_SPEED = "show_speed"
    const val KEY_SHOW_CLOCK = "show_clock"
    const val KEY_ICON_SIZE = "icon_size" // "normal" | "grande"
    const val KEY_MAPS_API_KEY = "maps_api_key"
    const val KEY_MISSION = "mission_text"
    const val KEY_SHOW_MINIMAP = "show_minimap"
    const val KEY_SHOW_POIS = "show_pois"
    // Destino ativo da missao GTA (v9), persistido entre aberturas.
    const val KEY_DEST_NAME = "dest_name"
    const val KEY_DEST_CAT = "dest_cat"
    const val KEY_DEST_LAT = "dest_lat"
    const val KEY_DEST_LNG = "dest_lng"
    // v16: modo do mapa. "auto" = MapLibre/WebGL com queda
    // automatica p/ mapa leve se nao renderizar (central fraca);
    // "lite" = mapa leve sempre; "gl" = MapLibre sempre (retry).
    const val KEY_MAP_MODE = "map_mode"
    const val KEY_MAP_GL_FAILED = "map_gl_failed"
    const val KEY_DIAG_REPORT = "diag_report"
    const val KEY_DIAG_AT = "diag_at"
    const val KEY_LAST_FIX_PROVIDER = "last_fix_provider"
    const val KEY_LAST_FIX_ACC = "last_fix_acc"
    const val KEY_LAST_FIX_GPS_TIME = "last_fix_gps_time"
    const val KEY_LAST_FIX_SYS_TIME = "last_fix_sys_time"
    // v34: resultado da ultima tentativa OSRM (HTTP/excecao),
    // p/ diagnostico fotografavel quando a rota fica reta.
    const val KEY_OSRM_LAST = "osrm_last"
    const val KEY_OSRM_AT = "osrm_at"
    // v37: resultado da ultima tentativa de controle de midia
    // (AVRCP/sessao/broadcast), p/ diagnostico fotografavel.
    const val KEY_MEDIA_LAST = "media_last"
    const val KEY_MEDIA_AT = "media_at"

    const val THEME_ESPORTE = "esporte"
    const val THEME_AZUL = "azul"
    const val THEME_CLARO = "claro"
    const val THEME_GTA = "gta"

    fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun themeId(ctx: Context): String =
        prefs(ctx).getString(KEY_THEME, THEME_ESPORTE) ?: THEME_ESPORTE

    fun showSpeed(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SHOW_SPEED, true)
    fun showClock(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SHOW_CLOCK, true)
    // v9: a tela da central E o mini mapa do GTA (mapa principal
    // seguindo o jogador de perto, com blips). O radar circular
    // vira opcional, desligado por padrao.
    fun showMinimap(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SHOW_MINIMAP, false)
    fun showPois(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SHOW_POIS, true)

    // v17 (pedido do Jean): mapa leve e o PADRAO — mesmo visual
    // GTA, zero WebGL, roda igual no celular e na central fraca.
    // O vetorial MapLibre continua em Configurar p/ quem quiser.
    fun mapMode(ctx: Context): String =
        prefs(ctx).getString(KEY_MAP_MODE, "lite") ?: "lite"

    /** Mapa leve em uso? Manual "lite", ou "auto" apos o WebGL
     *  ja ter falhado uma vez neste aparelho (v16, central). */
    fun useLiteMap(ctx: Context): Boolean = when (mapMode(ctx)) {
        "lite" -> true
        "gl" -> false
        else -> prefs(ctx).getBoolean(KEY_MAP_GL_FAILED, false)
    }

    data class Destination(val name: String, val cat: String, val lat: Double, val lng: Double)

    fun destination(ctx: Context): Destination? {
        val p = prefs(ctx)
        val name = p.getString(KEY_DEST_NAME, "") ?: ""
        if (name.isEmpty()) return null
        return Destination(name, p.getString(KEY_DEST_CAT, "") ?: "",
            p.getFloat(KEY_DEST_LAT, 0f).toDouble(),
            p.getFloat(KEY_DEST_LNG, 0f).toDouble())
    }

    fun setDestination(ctx: Context, dest: Destination?) {
        val e = prefs(ctx).edit()
        if (dest == null) {
            e.remove(KEY_DEST_NAME).remove(KEY_DEST_CAT)
                .remove(KEY_DEST_LAT).remove(KEY_DEST_LNG)
        } else {
            e.putString(KEY_DEST_NAME, dest.name)
                .putString(KEY_DEST_CAT, dest.cat)
                .putFloat(KEY_DEST_LAT, dest.lat.toFloat())
                .putFloat(KEY_DEST_LNG, dest.lng.toFloat())
        }
        e.apply()
    }
    fun iconSize(ctx: Context): String =
        prefs(ctx).getString(KEY_ICON_SIZE, "normal") ?: "normal"

    fun mapsApiKey(ctx: Context): String =
        (prefs(ctx).getString(KEY_MAPS_API_KEY, "") ?: "").trim()

    fun missionText(ctx: Context): String {
        val saved = (prefs(ctx).getString(KEY_MISSION, "") ?: "").trim()
        return if (saved.isEmpty()) "MISSÃO: Vá até o destino" else saved
    }

    data class Palette(
        val id: String,
        val name: String,
        val bg: Int,
        val panel: Int,
        val cell: Int,
        val text: Int,
        val muted: Int,
        val accent: Int
    )

    fun palette(id: String): Palette = when (id) {
        THEME_GTA -> Palette(
            THEME_GTA, "GTA Missão",
            0xFF0A0A10.toInt(), 0xE612121C.toInt(), 0xE61E1E2C.toInt(),
            0xFFFFFFFF.toInt(), 0xFFB8B8CC.toInt(), 0xFFA855F7.toInt()
        )
        THEME_AZUL -> Palette(
            THEME_AZUL, "Azul Noturno",
            0xFF071426.toInt(), 0xFF0D2138.toInt(), 0xFF14304F.toInt(),
            0xFFFFFFFF.toInt(), 0xFFA8C0DC.toInt(), 0xFF4CC9F0.toInt()
        )
        THEME_CLARO -> Palette(
            THEME_CLARO, "Claro Minimalista",
            0xFFF2F4F7.toInt(), 0xFFFFFFFF.toInt(), 0xFFE3EAF2.toInt(),
            0xFF14202B.toInt(), 0xFF5A6B7A.toInt(), 0xFF1565C0.toInt()
        )
        else -> Palette(
            THEME_ESPORTE, "Escuro Esportivo",
            0xFF0B0F14.toInt(), 0xFF121A24.toInt(), 0xFF1A2433.toInt(),
            0xFFFFFFFF.toInt(), 0xFF9AA7B4.toInt(), 0xFFE63946.toInt()
        )
    }

    fun currentPalette(ctx: Context): Palette = palette(themeId(ctx))
}
