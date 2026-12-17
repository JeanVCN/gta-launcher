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
