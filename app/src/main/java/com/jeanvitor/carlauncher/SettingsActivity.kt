package com.jeanvitor.carlauncher

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.graphics.drawable.GradientDrawable
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.webkit.WebView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.text.InputType
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Tela de configuracoes do launcher (v2).
 * UI montada em codigo para manter o projeto leve e sem dependencias.
 * Tudo salva na hora em SharedPreferences; a tela inicial relê no onResume.
 */
class SettingsActivity : Activity() {

    private lateinit var root: LinearLayout
    private lateinit var title: TextView
    private val themeButtons = mutableListOf<Pair<String, Button>>()
    private lateinit var iconNormalBtn: Button
    private lateinit var iconGrandeBtn: Button
    private val switches = mutableListOf<Switch>()
    private val editTexts = mutableListOf<EditText>()
    private val sectionLabels = mutableListOf<TextView>()
    private val genericButtons = mutableListOf<Button>()
    private lateinit var offlineStatus: TextView
    private lateinit var locationBtn: Button
    // v36: diagnostico calculado em segundo plano (a varredura
    // de apps BT na thread principal travava a abertura da
    // tela na central fraca); cache p/ o botao copiar.
    @Volatile private var diagCache: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val portrait = resources.configuration.orientation ==
                Configuration.ORIENTATION_PORTRAIT
            val pad = ((if (portrait) 18 else 40) *
                resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        scroll.addView(root)
        setContentView(scroll)

        title = TextView(this).apply {
            text = "Configurações do Launcher"
            textSize = 32f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        root.addView(title)

        // v34: versao visivel no topo (Jean nao achou na v33 —
        // estava enterrada no diagnostico).
        val versionTop = TextView(this).apply {
            text = "Versão instalada: " +
                "${Updater.installedVersion(this@SettingsActivity)} " +
                "(v${Updater.installedCode(this@SettingsActivity)})"
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 6, 0, 6)
        }
        sectionLabels += versionTop
        root.addView(versionTop)

        addSection("Tema")
        listOf(
            LauncherPrefs.THEME_ESPORTE to "●  Escuro Esportivo  (preto + vermelho)",
            LauncherPrefs.THEME_AZUL to "●  Azul Noturno  (azul escuro + ciano)",
            LauncherPrefs.THEME_CLARO to "●  Claro Minimalista  (claro + azul)",
            LauncherPrefs.THEME_GTA to "●  GTA Missão  (mapa real + HUD, offline Cianorte)"
        ).forEach { (id, label) ->
            val btn = bigButton(label) {
                LauncherPrefs.prefs(this).edit()
                    .putString(LauncherPrefs.KEY_THEME, id).apply()
                applyPalette()
                Toast.makeText(this, "Tema: ${LauncherPrefs.palette(id).name}", Toast.LENGTH_SHORT).show()
            }
            themeButtons += id to btn
            root.addView(btn)
        }

        addSection("Mostrar na tela inicial")
        addSwitch("Relógio e data", LauncherPrefs.KEY_SHOW_CLOCK, true)
        addSwitch("Velocímetro GPS", LauncherPrefs.KEY_SHOW_SPEED, true)
        addSwitch("Mini mapa circular (opcional; a tela já é o radar)", LauncherPrefs.KEY_SHOW_MINIMAP, false)
        addSwitch("Pontos de comércio (blips GTA)", LauncherPrefs.KEY_SHOW_POIS, true)
        // v16: mapa leve p/ central fraca (tiles pre-renderizados
        // no mesmo estilo GTA, sem WebGL). Ligado = leve sempre;
        // desligado = tenta o mapa vetorial de novo.
        val liteSwitch = Switch(this).apply {
            text = "Mapa leve (central fraca, sem WebGL)"
            textSize = 20f
            setPadding(16, 20, 16, 20)
            isChecked = LauncherPrefs.useLiteMap(this@SettingsActivity)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnCheckedChangeListener { _, checked ->
                LauncherPrefs.prefs(this@SettingsActivity).edit()
                    .putString(LauncherPrefs.KEY_MAP_MODE,
                        if (checked) "lite" else "gl")
                    .putBoolean(LauncherPrefs.KEY_MAP_GL_FAILED, false)
                    .apply()
                Toast.makeText(this@SettingsActivity,
                    if (checked) "Mapa leve ligado. Volte para a tela inicial."
                    else "Mapa vetorial (WebGL) ligado. Volte para a tela inicial.",
                    Toast.LENGTH_SHORT).show()
            }
        }
        switches += liteSwitch
        root.addView(liteSwitch)

        addSection("Tamanho dos ícones / grade")
        iconNormalBtn = bigButton("Normal  (4 colunas)") {
            LauncherPrefs.prefs(this).edit()
                .putString(LauncherPrefs.KEY_ICON_SIZE, "normal").apply()
            applyPalette()
        }
        root.addView(iconNormalBtn)
        iconGrandeBtn = bigButton("Grande  (3 colunas, ícones maiores)") {
            LauncherPrefs.prefs(this).edit()
                .putString(LauncherPrefs.KEY_ICON_SIZE, "grande").apply()
            applyPalette()
        }
        root.addView(iconGrandeBtn)

        addSection("Atualização")
        val updHint = TextView(this).apply {
            text = "Versão instalada: ${Updater.installedVersion(this@SettingsActivity)}. " +
                "As atualizações vêm das Releases do GitHub " +
                "(github.com/JeanVCN/gta-launcher): o app baixa o " +
                "APK novo por dentro e abre o instalador; você só " +
                "toca em Instalar. Também checa sozinho ao abrir, " +
                "no máximo uma vez por dia, sem encher o saco."
            textSize = 15f
            setPadding(0, 0, 0, 10)
        }
        sectionLabels += updHint
        root.addView(updHint)
        root.addView(bigButton("⬇  Atualizar o launcher") {
            Updater.check(this, manual = true)
        })

        addSection("Localização (GPS)")
        val locHint = TextView(this).apply {
            text = "A seta do mapa e o velocímetro usam a sua " +
                "localização real. Sem permissão, o mapa abre em " +
                "Cianorte sem seta nenhuma. Se você negou e o " +
                "Android não perguntar de novo, libere em " +
                "Configurações do Android → Apps → Car Launcher → " +
                "Permissões → Localização."
            textSize = 15f
            setPadding(0, 0, 0, 10)
        }
        sectionLabels += locHint
        root.addView(locHint)
        locationBtn = bigButton("") { requestLocation() }
        root.addView(locationBtn)
        root.addView(bigButton("Abrir configurações do app no Android") {
            try {
                startActivity(Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                Toast.makeText(this,
                    "Não consegui abrir as configurações",
                    Toast.LENGTH_SHORT).show()
            }
        })
        refreshLocationButton()

        addSection("Mapa offline — Cianorte")
        val offlineHint = TextView(this).apply {
            text = "O mapa de Cianorte e região já vem incluído no app " +
                "(arquivo PMTiles vetorial, dados OpenStreetMap via " +
                "Protomaps): não precisa baixar nada, nem Wi-Fi, nem " +
                "rotear o celular. A v4 baixava tiles do servidor do " +
                "OpenStreetMap e foi bloqueada (erro 403); a v5 apaga " +
                "aquele cache automaticamente e não baixa tile nenhum. " +
                "Fora da área incluída o mapa fica vazio, mas HUD, " +
                "velocidade GPS e atalhos continuam funcionando.\n\n" +
                "Ícones do mapa: game-icons.net, por Delapouite e " +
                "Lorc, licença CC BY 3.0 " +
                "(https://creativecommons.org/licenses/by/3.0/)."
            textSize = 15f
            setPadding(0, 0, 0, 10)
        }
        sectionLabels += offlineHint
        root.addView(offlineHint)
        offlineStatus = TextView(this).apply {
            text = "Mapa offline de Cianorte: incluído no app"
            textSize = 17f
            setPadding(0, 0, 0, 10)
        }
        sectionLabels += offlineStatus
        root.addView(offlineStatus)
        refreshOfflineStatus()

        addSection("Mapa GTA — Google Maps (opcional)")
        val keyHint = TextView(this).apply {
            text = "OPCIONAL. Sem chave nenhuma, o tema GTA já funciona com " +
                "mapa real grátis e offline de Cianorte (OpenStreetMap/Protomaps). A chave do Google Maps " +
                "só é necessária se você quiser o mapa do Google, e ela exige " +
                "conta de faturamento no Google Cloud. Velocidade e GPS não " +
                "usam chave. O mapa padrão de Cianorte já vem incluído " +
                "no app e nem precisa de internet."
            textSize = 15f
            setPadding(0, 0, 0, 10)
        }
        sectionLabels += keyHint
        root.addView(keyHint)

        val keyEdit = EditText(this).apply {
            hint = "Chave Google Maps opcional (AIza...)"
            setText(LauncherPrefs.mapsApiKey(this@SettingsActivity))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(true)
            textSize = 16f
            setPadding(24, 24, 24, 24)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        editTexts += keyEdit
        root.addView(keyEdit)
        root.addView(bigButton("Salvar chave do Google Maps (opcional)") {
            LauncherPrefs.prefs(this).edit()
                .putString(LauncherPrefs.KEY_MAPS_API_KEY, keyEdit.text.toString().trim())
                .apply()
            Toast.makeText(this, "Chave salva. Volte e escolha o tema GTA Missão.", Toast.LENGTH_LONG).show()
        })

        addSection("Missão GTA")
        val missionHint = TextView(this).apply {
            text = "Na tela GTA, toque na barrinha da missão para " +
                "escolher um destino (mercado, posto, farmácia...) " +
                "ou toque num blip de comércio no mapa. O destino " +
                "fica marcado com waypoint roxo e a distância " +
                "atualiza com o GPS. O botão START abre o menu " +
                "de pausa estilo GTA, com o mapa afastado."
            textSize = 15f
            setPadding(0, 0, 0, 10)
        }
        sectionLabels += missionHint
        root.addView(missionHint)
        addSection("Texto da missão (tema GTA, sem destino ativo)")
        val missionEdit = EditText(this).apply {
            hint = "MISSÃO: Vá até o destino"
            setText(LauncherPrefs.missionText(this@SettingsActivity))
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            textSize = 17f
            setPadding(24, 24, 24, 24)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        editTexts += missionEdit
        root.addView(missionEdit)
        root.addView(bigButton("Salvar texto da missão") {
            LauncherPrefs.prefs(this).edit()
                .putString(LauncherPrefs.KEY_MISSION, missionEdit.text.toString().trim())
                .apply()
            Toast.makeText(this, "Missão salva.", Toast.LENGTH_SHORT).show()
        })

        // v16: diagnostico foto-amigavel (mapa/GPS/WebView).
        // v36: abre na hora com placeholder; o texto (que varre
        // os apps BT da central) calcula em segundo plano.
        addSection("Diagnóstico (mapa e GPS)")
        val diagText = TextView(this).apply {
            text = "Carregando diagnóstico…"
            textSize = 14f
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(0, 0, 0, 10)
        }
        sectionLabels += diagText
        root.addView(diagText)
        Thread {
            val text = try { diagnosticsText() } catch (e: Exception) {
                "Diagnóstico falhou: ${e.javaClass.simpleName}: ${e.message}"
            }
            diagCache = text
            runOnUiThread {
                if (!isFinishing && !isDestroyed) diagText.text = text
            }
        }.start()
        root.addView(bigButton("Copiar diagnóstico") {
            val text = diagCache
            if (text == null) {
                Toast.makeText(this, "Diagnóstico ainda carregando…",
                    Toast.LENGTH_SHORT).show()
            } else {
                val cm = getSystemService(CLIPBOARD_SERVICE)
                    as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText(
                    "diagnostico", text))
                Toast.makeText(this, "Diagnóstico copiado.",
                    Toast.LENGTH_SHORT).show()
            }
        })

        val hint = TextView(this).apply {
            text = "As mudanças valem na hora ao voltar para a tela inicial. " +
                "Funciona no celular (retrato ou paisagem) e na central do Astra (1024x600). " +
                "Para usar como launcher padrão: Configurações do Android → Apps → Apps padrão → App inicial; " +
                "para voltar, escolha o launcher anterior no mesmo lugar."
            textSize = 15f
            setPadding(0, 28, 0, 16)
        }
        sectionLabels += hint
        root.addView(hint)

        val back = bigButton("←  VOLTAR") { finish() }
        root.addView(back)

        applyPalette()
    }

    override fun onResume() {
        super.onResume()
        if (::locationBtn.isInitialized) refreshLocationButton()
    }

    private fun diagnosticsText(): String {
        val prefs = LauncherPrefs.prefs(this)
        val dm = resources.displayMetrics
        val webViewPkg = try {
            WebView.getCurrentWebViewPackage()?.let {
                "${it.packageName} ${it.versionName}"
            } ?: "?"
        } catch (_: Exception) { "?" }
        val fmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale("pt", "BR"))
        val diagAt = prefs.getLong(LauncherPrefs.KEY_DIAG_AT, 0L)
        val gpsTime = prefs.getLong(LauncherPrefs.KEY_LAST_FIX_GPS_TIME, 0L)
        val sysTime = prefs.getLong(LauncherPrefs.KEY_LAST_FIX_SYS_TIME, 0L)
        val acc = prefs.getFloat(LauncherPrefs.KEY_LAST_FIX_ACC, -1f)
        val lm = getSystemService(LOCATION_SERVICE)
            as android.location.LocationManager
        fun prov(name: String) = try {
            if (lm.isProviderEnabled(name)) "ligado" else "desligado"
        } catch (_: Exception) { "?" }
        return buildString {
            appendLine("App: v${Updater.installedVersion(this@SettingsActivity)}")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Aparelho: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Tela: ${dm.widthPixels}x${dm.heightPixels} dens ${dm.density}")
            appendLine("WebView: $webViewPkg")
            appendLine("Mapa: modo=${LauncherPrefs.mapMode(this@SettingsActivity)} " +
                "leve=${LauncherPrefs.useLiteMap(this@SettingsActivity)} " +
                "glFalhou=${prefs.getBoolean(LauncherPrefs.KEY_MAP_GL_FAILED, false)}")
            appendLine("Ultimo relatorio do mapa" +
                (if (diagAt > 0) " (${fmt.format(Date(diagAt))})" else "") + ":")
            appendLine(prefs.getString(LauncherPrefs.KEY_DIAG_REPORT, "(nenhum ainda)"))
            appendLine("GPS provedor: gps=${prov(android.location.LocationManager.GPS_PROVIDER)} " +
                "rede=${prov(android.location.LocationManager.NETWORK_PROVIDER)}")
            appendLine("Permissao localizacao: " +
                if (hasLocationPermission()) "concedida" else "negada")
            if (gpsTime > 0) {
                appendLine("Ultimo fix: ${prefs.getString(LauncherPrefs.KEY_LAST_FIX_PROVIDER, "?")} " +
                    (if (acc >= 0) "±${Math.round(acc)} m" else "sem precisao"))
                appendLine("Hora do GPS: ${fmt.format(Date(gpsTime))}")
                appendLine("Hora do aparelho no fix: ${fmt.format(Date(sysTime))}")
                appendLine("Diferenca aparelho-GPS: ${(sysTime - gpsTime) / 1000} s")
            } else {
                appendLine("Ultimo fix: nenhum ainda")
            }
            appendLine("Hora do aparelho agora: " +
                SimpleDateFormat("dd/MM/yyyy HH:mm:ss",
                    Locale("pt", "BR")).format(Date()))
            ClockCheck.warning(this@SettingsActivity)?.let {
                appendLine("RELOGIO: $it")
            }
            val osrmAt = prefs.getLong(LauncherPrefs.KEY_OSRM_AT, 0L)
            appendLine("Ultima rota OSRM" +
                (if (osrmAt > 0) " (${fmt.format(Date(osrmAt))})" else "") +
                ": " + prefs.getString(LauncherPrefs.KEY_OSRM_LAST,
                    "(nenhuma tentativa ainda)"))
            appendLine("Candidatos Musica BT:\n  " +
                btCandidateLabels(music = true).ifEmpty { "(nenhum)" })
            appendLine("Candidatos Telefone BT:\n  " +
                btCandidateLabels(music = false).ifEmpty { "(nenhum)" })
            // v34: todas as telas dos pacotes nxos/yunovo, sem
            // filtro, p/ achar a musica BT pelo nome real.
            append("Todas as telas nxos/yunovo:\n  " +
                BtApps.vendorDump(this@SettingsActivity)
                    .joinToString("\n  ") {
                        "${it.label}=${it.pkg}/" +
                        it.activity.substringAfterLast('.') +
                        if (it.exported) "" else " (nao-exportada)"
                    }.ifEmpty { "(nenhuma)" })
        }
    }

    /**
     * v33: candidatos a app BT da central, p/ foto do Jean.
     * Lista ampla (BtApps): rotulo=pacote/activity + score, p/
     * identificar o app real de musica/telefone Bluetooth que
     * nao aparece na grade de apps.
     */
    private fun btCandidateLabels(music: Boolean): String =
        BtApps.candidates(this, music).take(10).joinToString("\n  ") {
            "${it.label}=${it.pkg}/${it.activity.substringAfterLast('.')}" +
                " (${it.score}${if (it.exported) "" else ", nao-exportada"})"
        }

    private fun hasLocationPermission(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
        checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun refreshLocationButton() {
        locationBtn.text = if (hasLocationPermission())
            "Permissão de localização: concedida ✓"
        else
            "Permissão de localização: negada — tocar para pedir"
    }

    private fun requestLocation() {
        if (hasLocationPermission()) {
            Toast.makeText(this,
                "Localização já concedida. A seta usa o GPS real.",
                Toast.LENGTH_SHORT).show()
            refreshLocationButton()
            return
        }
        requestPermissions(arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION), 43)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 43) {
            refreshLocationButton()
            Toast.makeText(this,
                if (hasLocationPermission())
                    "Localização concedida ✓ Volte para a tela inicial."
                else
                    "Localização negada. Libere nas configurações do app.",
                Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshOfflineStatus() {
        Thread {
            val text = OfflineMap.statusText(this)
            runOnUiThread { offlineStatus.text = text }
        }.start()
    }

    private fun addSection(text: String) {
        val tv = TextView(this).apply {
            this.text = text
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 32, 0, 12)
        }
        sectionLabels += tv
        root.addView(tv)
    }

    private fun bigButton(text: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            genericButtons += this
            this.text = text
            textSize = 19f
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(32, 0, 32, 0)
            minHeight = (64 * resources.displayMetrics.density).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * resources.displayMetrics.density).toInt() }
            setOnClickListener { onClick() }
        }
    }

    private fun addSwitch(label: String, key: String, default: Boolean) {
        val sw = Switch(this).apply {
            text = label
            textSize = 20f
            setPadding(16, 20, 16, 20)
            isChecked = LauncherPrefs.prefs(this@SettingsActivity)
                .getBoolean(key, default)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnCheckedChangeListener { _, checked ->
                LauncherPrefs.prefs(this@SettingsActivity).edit()
                    .putBoolean(key, checked).apply()
            }
        }
        switches += sw
        root.addView(sw)
    }

    private fun rounded(color: Int, stroke: Int? = null): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 24f
            setColor(color)
            if (stroke != null) setStroke(4, stroke)
        }
    }

    private fun applyPalette() {
        val p = LauncherPrefs.currentPalette(this)
        root.setBackgroundColor(p.bg)
        title.setTextColor(p.text)
        sectionLabels.forEach { it.setTextColor(p.muted) }
        switches.forEach { it.setTextColor(p.text) }
        editTexts.forEach {
            it.setTextColor(p.text)
            it.setHintTextColor(p.muted)
            it.background = rounded(p.cell, p.accent)
        }

        genericButtons.forEach { btn ->
            btn.background = rounded(p.cell)
            btn.setTextColor(p.text)
        }
        val selectedTheme = LauncherPrefs.themeId(this)
        themeButtons.forEach { (id, btn) ->
            val selected = id == selectedTheme
            btn.background = rounded(p.cell, if (selected) p.accent else null)
            btn.setTextColor(if (selected) p.accent else p.text)
            btn.text = btn.text.toString().replace(Regex("^[✓●]\\s+"), if (selected) "✓  " else "●  ")
        }
        val grande = LauncherPrefs.iconSize(this) == "grande"
        iconNormalBtn.background = rounded(p.cell, if (!grande) p.accent else null)
        iconNormalBtn.setTextColor(if (!grande) p.accent else p.text)
        iconGrandeBtn.background = rounded(p.cell, if (grande) p.accent else null)
        iconGrandeBtn.setTextColor(if (grande) p.accent else p.text)
    }
}
