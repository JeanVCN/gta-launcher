package com.jeanvitor.carlauncher

import android.content.Context
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pontos de comercio / servicos de Cianorte (v9), estilo blips GTA.
 *
 * Fonte: camada "pois" do PMTiles embutido (dados OpenStreetMap via
 * Protomaps, zoom 15), extraida na maquina da Muse para
 * assets/pois.json (101 pontos, 97 com nome). E a MESMA base do
 * mapa offline: nenhum download, nenhuma rede. O OSM de Cianorte e
 * esparso em comercio (1 banco, 5 restaurantes etc.) — o que nao
 * esta no OpenStreetMap nao aparece; nao inventamos ponto nenhum.
 */
object Pois {

    data class Poi(
        val index: Int,
        val name: String,
        val cat: String,
        val kind: String,
        val lat: Double,
        val lng: Double
    ) {
        val displayName: String
            get() = if (name.isNotBlank()) name else categoryLabel(cat)
    }

    /** Categoria -> (rotulo pt-BR, cor do blip, letra do icone). */
    val CATEGORIES: List<Triple<String, String, String>> = listOf(
        Triple("mercado", "Mercado", "#22C55E"),
        Triple("posto", "Posto de gasolina", "#F97316"),
        Triple("restaurante", "Restaurante / lanche", "#EF4444"),
        Triple("farmacia", "Farmácia", "#EC4899"),
        Triple("banco", "Banco", "#EAB308"),
        Triple("bar", "Bar", "#A855F7"),
        Triple("loja", "Loja / comércio", "#38BDF8"),
        Triple("saude", "Hospital / posto de saúde", "#F43F5E"),
        Triple("escola", "Escola", "#60A5FA"),
        Triple("igreja", "Igreja", "#E7E5E4"),
        Triple("parque", "Parque / praça", "#4ADE80"),
        Triple("academia", "Academia / esporte", "#2DD4BF"),
        Triple("servicos", "Serviços (polícia, bombeiros, terminal)", "#94A3B8")
    )

    fun categoryLabel(cat: String): String =
        CATEGORIES.firstOrNull { it.first == cat }?.second ?: "Comércio"

    private var cache: List<Poi>? = null

    fun load(ctx: Context): List<Poi> {
        cache?.let { return it }
        val list = mutableListOf<Poi>()
        try {
            val text = ctx.assets.open("pois.json").bufferedReader().use { it.readText() }
            val arr = JSONObject(text).getJSONArray("pois")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list += Poi(
                    index = i,
                    name = o.optString("name", ""),
                    cat = o.optString("cat", "loja"),
                    kind = o.optString("kind", ""),
                    lat = o.getDouble("lat"),
                    lng = o.getDouble("lng")
                )
            }
        } catch (_: Exception) {
            // Sem pois.json o mapa segue sem blips, sem travar.
        }
        cache = list
        return list
    }

    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2) * sin(dLng / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    fun formatDistance(meters: Double?): String {
        if (meters == null) return "--"
        return if (meters < 950) "${(meters / 10).roundToInt() * 10} m"
        else "%.1f km".format(meters / 1000.0).replace('.', ',')
    }
}
