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
     * Aviso se a data DO APARELHO esta claramente errada: ano
     * anterior a 2025 ou posterior a 2035. Null = relogio ok.
     *
     * v35: nada de comparar com a hora do GPS. Na foto do
     * diagnostico da v34 a central estava com a data certa
     * (18/12/2026) mas o chip de GPS antigo devolveu
     * 04/05/2007 (week-rollover) e o aviso disparou a toa.
     * Hora de GPS nesta central nao e confiavel; so a data do
     * aparelho, quando absurda por si so, gera aviso.
     */
    fun warning(ctx: Context): String? {
        val now = System.currentTimeMillis()
        val year = Calendar.getInstance().get(Calendar.YEAR)
        if (year in 2025..2035) return null
        val fmt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR"))
        return "A data/hora desta central parece errada: o aparelho " +
            "diz ${fmt.format(Date(now))}. Com a data errada, " +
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
