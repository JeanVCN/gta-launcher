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

    // v36: varredura unica com cache curto. Antes, abrir
    // Configurar rodava 3x getInstalledPackages(GET_ACTIVITIES)
    // com loadLabel() em cada activity (musica, telefone e
    // vendorDump) na thread principal — a tela demorava muito
    // pra abrir na central fraca. Agora uma varredura so
    // alimenta as tres listas e fica em cache por 60s, entao
    // reabrir Configurar e tocar em Musica BT/Telefone BT
    // nao revarre tudo. Pontuacao identica a v35.
    private class Scan(
        val music: List<Candidate>,
        val phone: List<Candidate>,
        val vendor: List<Candidate>
    )

    @Volatile private var cachedScan: Scan? = null
    @Volatile private var cachedAtMs: Long = 0L

    fun candidates(ctx: Context, music: Boolean): List<Candidate> =
        if (music) scan(ctx).music else scan(ctx).phone

    /**
     * v34: TODAS as activities dos pacotes da central
     * (nxos/yunovo), sem filtro — a tela de musica BT pode ter
     * nome que nenhum filtro pega; a lista vai pro diagnostico
     * p/ identificar pela foto.
     */
    fun vendorDump(ctx: Context): List<Candidate> = scan(ctx).vendor

    @Synchronized
    private fun scan(ctx: Context): Scan {
        val now = System.currentTimeMillis()
        cachedScan?.let {
            if (now - cachedAtMs < 60_000L) return it
        }
        val pm = ctx.packageManager

        // Activities que respondem a intent tipico de musica.
        val intentPkgs = mutableSetOf<String>()
        try {
            val i = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_APP_MUSIC)
            pm.queryIntentActivities(i, 0).forEach {
                intentPkgs += it.activityInfo.packageName
            }
        } catch (_: Exception) { }

        val foundMusic = mutableMapOf<String, Candidate>()
        val foundPhone = mutableMapOf<String, Candidate>()
        val vendor = mutableListOf<Candidate>()
        val packages = try {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(PackageManager.GET_ACTIVITIES)
        } catch (_: Exception) { emptyList() }

        for (pkgInfo in packages) {
            val pkg = pkgInfo.packageName
            val appLabel = try {
                pkgInfo.applicationInfo?.loadLabel(pm)?.toString() ?: pkg
            } catch (_: Exception) { pkg }
            val isVendorPkg = pkg.contains("nxos") ||
                pkg.contains("yunovo")
            val vendorPrefix = VENDOR_PREFIXES.any { pkg.startsWith(it) }
            for (act in pkgInfo.activities ?: emptyArray()) {
                val actLabel = try {
                    act.loadLabel(pm).toString()
                } catch (_: Exception) { appLabel }
                val label = actLabel.ifBlank { appLabel }
                if (isVendorPkg) {
                    vendor += Candidate(label, pkg, act.name,
                        act.exported, 0)
                }
                if (pkg == ctx.packageName) continue
                // Rotulo + pacote + classe da activity: o sinal de
                // BT pode estar so no nome da classe.
                val hay = norm("$label $appLabel $pkg ${act.name}")
                for (music in listOf(true, false)) {
                    val score = score(music, pkg, label, appLabel, hay,
                        vendorPrefix, isVendorPkg,
                        if (music) intentPkgs else emptySet())
                    if (score == 0) continue
                    val cand = Candidate(label, pkg, act.name,
                        act.exported, score)
                    val found = if (music) foundMusic else foundPhone
                    val key = "$pkg/${act.name}"
                    val prev = found[key]
                    if (prev == null || cand.score > prev.score) {
                        found[key] = cand
                    }
                }
            }
        }
        // Exportadas primeiro (sao as chamaveis), depois score.
        val order = compareByDescending<Candidate> { it.exported }
            .thenByDescending { it.score }
            .thenByDescending {
                it.activity.substringAfterLast('.')
                    .contains("main", ignoreCase = true)
            }
        val result = Scan(
            foundMusic.values.sortedWith(order),
            foundPhone.values.sortedWith(order),
            vendor.sortedWith(
                compareByDescending<Candidate> { it.exported }
                    .thenBy { it.activity })
        )
        cachedScan = result
        cachedAtMs = now
        return result
    }

    private fun score(
        music: Boolean,
        pkg: String,
        label: String,
        appLabel: String,
        hay: String,
        vendor: Boolean,
        nxos: Boolean,
        intentPkgs: Set<String>
    ): Int {
        val kind = if (music)
            listOf("music", "musica", "audio", "a2dp", "avrcp",
                "player", "media")
        else
            listOf("phone", "telefone", "dialer", "call", "ligacao")
        val strongKind = kind.dropLast(if (music) 1 else 0)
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
                hay.contains("dialer"))) return 0
        val hasBt = hay.contains("bluetooth") ||
            Regex("(^|[^a-z])bt([^a-z]|$)").containsMatchIn(hay) ||
            hay.contains("a2dp")
        val hasKind = strongKind.any { hay.contains(it) }
        val hasMedia = music && hay.contains("media")
        return when {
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
