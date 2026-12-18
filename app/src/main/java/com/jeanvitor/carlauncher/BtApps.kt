package com.jeanvitor.carlauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.text.Normalizer
import java.util.Locale

/**
 * v33: descoberta dos apps Bluetooth da central (musica/telefone).
 *
 * Na multimidia do Astra o app de musica BT nao aparece nem na
 * grade de apps — so um "Multimidia" de conteudo interno com o
 * mesmo layout. No launcher antigo o Jean usava musica BT, entao
 * o app existe: ou sem icone de launcher (activity exportada
 * chamada por intent do fabricante), ou com outro nome.
 *
 * A busca antiga (v16) so olhava activities CATEGORY_LAUNCHER com
 * bt/bluetooth no rotulo/pacote. Agora varre TODAS as activities
 * instaladas (QUERY_ALL_PACKAGES ja esta no manifest), incluindo
 * o nome da classe da activity no texto buscado (ex.: pacote
 * com.fabricante.media com BtMusicActivity dentro), intents
 * tipicos (categoria APP_MUSIC) e prefixos de fabricantes chineses
 * comuns de central. Nada e inventado: so entra candidato que
 * existe no aparelho, e a lista completa vai pro diagnostico em
 * Configurar p/ o Jean fotografar.
 *
 * Score baixo (so "media/multimidia", sem sinal de BT) aparece no
 * diagnostico mas NUNCA e aberto automaticamente — seria o app
 * de conteudo interno, nao o Bluetooth.
 */
object BtApps {

    data class Candidate(
        val label: String,
        val pkg: String,
        val activity: String,
        val exported: Boolean,
        val score: Int
    )

    // Prefixos comuns de fabricantes/plataformas de central chinesa.
    private val VENDOR_PREFIXES = listOf(
        "com.nwd", "com.ts.", "com.syu", "com.topway", "com.fyt",
        "com.zlink", "com.hzbhd", "com.microntek", "com.eonon",
        "com.joying", "com.carletter", "com.autochips",
        "com.allwinner", "com.spd", "com.tw.", "com.klyde",
        "com.junsun", "com.ylb", "com.bonroad", "com.wits",
        // v34: a central do Astra e Yunovo/NXOS (Telefone BT
        // achado em cn.yunovo.nxos.bt na foto do diagnostico).
        "cn.yunovo", "com.yunovo", "cn.nxos", "com.nxos"
    )

    // Rotulos exatos do app de musica BT (sem acento/caixa).
    private val EXACT_BT_LABELS = setOf("musica bt", "music bt")

    private fun norm(t: String) = Normalizer
        .normalize(t.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")

    fun candidates(ctx: Context, music: Boolean): List<Candidate> {
        val pm = ctx.packageManager
        val kind = if (music)
            listOf("music", "musica", "audio", "a2dp", "avrcp",
                "player", "media")
        else
            listOf("phone", "telefone", "dialer", "call", "ligacao")
        val strongKind = kind.dropLast(if (music) 1 else 0)

        // Activities que respondem a intent tipico de musica.
        val intentPkgs = mutableSetOf<String>()
        if (music) {
            try {
                val i = Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_APP_MUSIC)
                pm.queryIntentActivities(i, 0).forEach {
                    intentPkgs += it.activityInfo.packageName
                }
            } catch (_: Exception) { }
        }

        val found = mutableMapOf<String, Candidate>()
        val packages = try {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(PackageManager.GET_ACTIVITIES)
        } catch (_: Exception) { emptyList() }

        for (pkgInfo in packages) {
            val pkg = pkgInfo.packageName
            if (pkg == ctx.packageName) continue
            val appLabel = try {
                pkgInfo.applicationInfo?.loadLabel(pm)?.toString() ?: pkg
            } catch (_: Exception) { pkg }
            val vendor = VENDOR_PREFIXES.any { pkg.startsWith(it) }
            val nxos = pkg.contains("nxos") || pkg.contains("yunovo")
            for (act in pkgInfo.activities ?: emptyArray()) {
                val actLabel = try {
                    act.loadLabel(pm).toString()
                } catch (_: Exception) { appLabel }
                val label = actLabel.ifBlank { appLabel }
                // Rotulo + pacote + classe da activity: o sinal de
                // BT pode estar so no nome da classe.
                val hay = norm("$label $appLabel $pkg ${act.name}")
                // v34: nunca Música BT — configuracoes do Android,
                // transferencia de arquivo, pareamento/permissao e
                // Spotify (Jean: musica BT e o player da central).
                // v35: audiofx/"Definicoes de som" e equalizador/
                // ajuste de som, nunca o player — na v34 ele
                // empatou em 110 com o nxos.player. Rotulo exato
                // "Musica BT" (foto do Jean) e o app de verdade.
                val exactBtLabel = music &&
                    (norm(label).trim() in EXACT_BT_LABELS ||
                        norm(appLabel).trim() in EXACT_BT_LABELS)
                if (music && (pkg == "com.android.settings" ||
                        pkg == "com.spotify.music" ||
                        hay.contains("audiofx") ||
                        hay.contains("definicoes de som") ||
                        hay.contains("sound settings") ||
                        hay.contains("equalizer") ||
                        hay.contains("equalizador") ||
                        hay.contains("bluetoothopp") ||
                        hay.contains("pairing") ||
                        hay.contains("requestpermission") ||
                        hay.contains("talking") ||
                        hay.contains("dialer"))) continue
                val hasBt = hay.contains("bluetooth") ||
                    Regex("(^|[^a-z])bt([^a-z]|$)").containsMatchIn(hay) ||
                    hay.contains("a2dp")
                val hasKind = strongKind.any { hay.contains(it) }
                val hasMedia = music && hay.contains("media")
                val score = when {
                    exactBtLabel -> 200
                    nxos && hasKind -> 110
                    hasBt && hasKind -> 100
                    // nxos so com BT (ex.: BluetoothActivity do
                    // telefone) nao abre sozinho: fica no
                    // diagnostico ate a foto confirmar.
                    nxos && hasBt -> 55
                    pkg.contains("btmusic") ||
                        pkg.contains("bluetoothmusic") -> 95
                    vendor && hasBt -> 85
                    vendor && hasKind -> 80
                    hasBt && label.length <= 14 -> 60
                    pkg in intentPkgs && hasBt -> 90
                    pkg in intentPkgs -> 40
                    vendor && hasMedia -> 35
                    hasMedia -> 30
                    else -> 0
                }
                if (score == 0) continue
                val cand = Candidate(label, pkg, act.name,
                    act.exported, score)
                val key = "$pkg/${act.name}"
                val prev = found[key]
                if (prev == null || cand.score > prev.score) {
                    found[key] = cand
                }
            }
        }
        // Exportadas primeiro (sao as chamaveis), depois score.
        return found.values.sortedWith(
            compareByDescending<Candidate> { it.exported }
                .thenByDescending { it.score }
                .thenByDescending {
                    it.activity.substringAfterLast('.')
                        .contains("main", ignoreCase = true)
                })
    }

    /**
     * v34: TODAS as activities dos pacotes da central
     * (nxos/yunovo), sem filtro — a tela de musica BT pode ter
     * nome que nenhum filtro pega; a lista vai pro diagnostico
     * p/ identificar pela foto.
     */
    fun vendorDump(ctx: Context): List<Candidate> {
        val pm = ctx.packageManager
        val out = mutableListOf<Candidate>()
        val packages = try {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(PackageManager.GET_ACTIVITIES)
        } catch (_: Exception) { emptyList() }
        for (pkgInfo in packages) {
            val pkg = pkgInfo.packageName
            if (!pkg.contains("nxos") && !pkg.contains("yunovo")) continue
            val appLabel = try {
                pkgInfo.applicationInfo?.loadLabel(pm)?.toString() ?: pkg
            } catch (_: Exception) { pkg }
            for (act in pkgInfo.activities ?: emptyArray()) {
                val label = try { act.loadLabel(pm).toString() }
                    catch (_: Exception) { appLabel }
                out += Candidate(label.ifBlank { appLabel }, pkg,
                    act.name, act.exported, 0)
            }
        }
        return out.sortedWith(
            compareByDescending<Candidate> { it.exported }
                .thenBy { it.activity })
    }

    /** Melhor candidato chamavel; null se so houver score fraco. */
    fun best(ctx: Context, music: Boolean): Candidate? =
        candidates(ctx, music).firstOrNull { it.exported && it.score >= 60 }

    /** Abre pela activity exata; reserva: intent de launcher. */
    fun launch(ctx: Context, cand: Candidate): Boolean {
        val pm = ctx.packageManager
        val attempts = listOf(
            Intent(Intent.ACTION_MAIN).apply {
                component = ComponentName(cand.pkg, cand.activity)
                addCategory(Intent.CATEGORY_LAUNCHER)
            },
            Intent(Intent.ACTION_MAIN).apply {
                component = ComponentName(cand.pkg, cand.activity)
            },
            pm.getLaunchIntentForPackage(cand.pkg)
        )
        for (intent in attempts) {
            if (intent == null) continue
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
                return true
            } catch (_: Exception) { }
        }
        return false
    }
}
