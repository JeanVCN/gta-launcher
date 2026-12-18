package com.jeanvitor.carlauncher

import android.content.Context
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * v34: sanidade do relogio da central.
 *
 * No teste da v33 a multimidia do Astra estava com a data em
 * 04/05 (mes errado, hora certa). Data errada quebra a
 * validacao do certificado HTTPS: o atualizador dizia "GitHub
 * indisponivel" e a rota OSRM caia na linha reta, mesmo com
 * internet — no celular, com a data certa, os dois funcionavam.
 *
 * Aqui so detectamos e avisamos em portugues; quem acerta a
 * data e o Jean nas configuracoes da central. Nada de mexer no
 * relogio do sistema nem de furar validacao TLS.
 */
object ClockCheck {

    private val warned = mutableSetOf<String>()

    /**
     * Aviso se a data do aparelho esta claramente errada:
     * ano anterior a 2025, ou mais de 1 dia longe da hora do
     * ultimo fix de GPS (quando houver). Null = relogio ok.
     */
    fun warning(ctx: Context): String? {
        val now = System.currentTimeMillis()
        val year = Calendar.getInstance().get(Calendar.YEAR)
        val gpsTime = LauncherPrefs.prefs(ctx)
            .getLong(LauncherPrefs.KEY_LAST_FIX_GPS_TIME, 0L)
        val farFromGps = gpsTime > 0 &&
            kotlin.math.abs(now - gpsTime) > 24L * 60 * 60 * 1000
        if (year >= 2025 && !farFromGps) return null
        val fmt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR"))
        val gpsPart = if (farFromGps)
            " (o GPS diz ${fmt.format(Date(gpsTime))})" else ""
        return "A data/hora desta central parece errada: o aparelho " +
            "diz ${fmt.format(Date(now))}$gpsPart. Com a data errada, " +
            "sites seguros (GitHub do atualizador, rota do mapa) " +
            "sao recusados. Acerte a data e a hora nas " +
            "configuracoes da multimidia e tente de novo."
    }

    /** Toast de aviso, no maximo 1x por processo e por origem. */
    fun warnOnce(ctx: Context, origin: String) {
        if (!warned.add(origin)) return
        val msg = warning(ctx) ?: return
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
    }
}
