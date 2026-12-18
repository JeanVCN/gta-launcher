package com.jeanvitor.carlauncher

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.JavascriptInterface
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.SSLException
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * MVP de launcher para central generica 1024x600 (Y6/NXOS, Android 12).
 *
 * Propositalmente SEM AndroidX, Compose e Play Services:
 * - roda leve em central com pouca RAM
 * - GPS via LocationManager (funciona mesmo sem servicos Google completos)
 *
 * O que faz:
 * - declara HOME + LAUNCHER no Manifest (ver AndroidManifest.xml)
 * - relogio/data em pt-BR atualizados a cada segundo
 * - velocimetro por GPS (m/s -> km/h), "--" sem sinal/permissao
 * - grade de atalhos: apps fixos conhecidos primeiro, depois o resto
 *   dos apps instalados com icone de launcher
 *
 * Limites conhecidos (centrais genericas):
 * - Radio FM / Bluetooth / camera de re sao apps fechados do fabricante.
 *   Da pra abrir por atalho, controlar por dentro nem sempre da.
 * - Camera de re costuma ser do MCU/sistema e abre por cima do launcher.
 */
class MainActivity : Activity() {

    private lateinit var tvClock: TextView
    private lateinit var tvDate: TextView
    private lateinit var tvSpeed: TextView
    private lateinit var tvSpeedHint: TextView
    private lateinit var btnLocation: Button
    private lateinit var grid: GridLayout
    private var palette: LauncherPrefs.Palette? = null
    private var gtaWebView: WebView? = null
    private var loadedMapsKey: String? = null
    private var lastLat: Double? = null
    private var lastLng: Double? = null
    private var lastHeading: Float? = null
    // v15: velocidade suavizada (EMA) p/ HUD nao pular a cada fix.
    private var smoothSpeedMps = 0f
    private var lastSpeedMps = 0f
    // v8: so existe seta do jogador com posicao REAL. Sem fix,
    // nada de seta roxa no centro padrao de Cianorte (parecia um
    // endereco aleatorio no print da v7).
    private var hasRealFix = false
    private var lastFixAtMs = 0L
    private var gpsStatusText = "Buscando GPS…"
    // v9: destino ativo da missao (persistido) + trava da chegada.
    private var missionDest: LauncherPrefs.Destination? = null
    private var missionArrivedShown = false
    // v16: mapa renderizou? Se o MapLibre/WebGL nao desenhar em
    // 9 s (central fraca: tela azul vazia), cai p/ mapa leve.
    private var mapRendered = false
    private var glTimeout: Runnable? = null
    private var tilesZip: java.util.zip.ZipFile? = null
    private var missionDoneUntilMs = 0L

    private val handler = Handler(Looper.getMainLooper())
    private var locationManager: LocationManager? = null

    private val clockTick = object : Runnable {
        override fun run() {
            updateClock()
            // v36: nome da faixa ao vivo (antes so no onResume).
            val trackText = TrackListener.track?.let { "♪ $it" } ?: "♪ —"
            val tvTrack = findViewById<TextView>(R.id.tvTrack)
            if (tvTrack != null && tvTrack.text.toString() != trackText) {
                tvTrack.text = trackText
            }
            // Fix velho (>30 s sem update): velocidade volta a "--"
            // e o status avisa; a seta fica na ultima posicao REAL,
            // nunca volta para um centro inventado.
            if (hasRealFix && System.currentTimeMillis() - lastFixAtMs > 30_000L &&
                !gpsStatusText.startsWith("Buscando")) {
                tvSpeed.text = "--"
                findViewById<TextView>(R.id.tvGtaSpeed)?.text = "-- km/h"
                setGpsStatus("Buscando GPS…")
            }
            handler.postDelayed(this, 1000L)
        }
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            // Posicao real (GPS ou rede): so agora a seta aparece.
            hasRealFix = true
            lastFixAtMs = System.currentTimeMillis()
            lastLat = location.latitude
            lastLng = location.longitude
            // Rumo so quando o GPS entrega rumo de verdade (em
            // movimento); parado/sem rumo, norte para cima.
            lastHeading = if (location.hasBearing() &&
                (!location.hasSpeed() || location.speed > 0.5f))
                location.bearing else null
            // Com fix, parado e 0 km/h (nunca "--" com posicao real).
            // v15: EMA na velocidade; parado (<0,5 m/s) zera na hora.
            val rawSpeed = if (location.hasSpeed()) location.speed else 0f
            lastSpeedMps = rawSpeed
            smoothSpeedMps = if (rawSpeed < 0.5f) 0f
                else smoothSpeedMps + 0.35f * (rawSpeed - smoothSpeedMps)
            val kmh = Math.round(smoothSpeedMps * 3.6f)
            tvSpeed.text = kmh.toString()
            tvSpeedHint.text = ""
            findViewById<TextView>(R.id.tvGtaSpeed)?.text = "$kmh km/h"
            val acc = if (location.hasAccuracy())
                " ±${Math.round(location.accuracy)} m" else ""
            setGpsStatus(
                if (location.provider == LocationManager.GPS_PROVIDER)
                    "GPS$acc" else "Localização$acc")
            // v16: ultimo fix p/ diagnostico em Configurar
            // (provedor, precisao, hora do GPS x hora do aparelho).
            LauncherPrefs.prefs(this@MainActivity).edit()
                .putString(LauncherPrefs.KEY_LAST_FIX_PROVIDER,
                    location.provider ?: "?")
                .putFloat(LauncherPrefs.KEY_LAST_FIX_ACC,
                    if (location.hasAccuracy()) location.accuracy else -1f)
                .putLong(LauncherPrefs.KEY_LAST_FIX_GPS_TIME, location.time)
                .putLong(LauncherPrefs.KEY_LAST_FIX_SYS_TIME,
                    System.currentTimeMillis())
                .apply()
            pushLocationToMap()
            updateMissionBar()
            checkMissionArrival()
        }

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) {
            if (!hasRealFix) setGpsStatus("Buscando GPS…")
        }
        override fun onProviderDisabled(provider: String) {
            val lm = locationManager
            val anyOn = lm != null && listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER
            ).any { try { lm.isProviderEnabled(it) } catch (_: Exception) { false } }
            if (!anyOn) {
                tvSpeed.text = "--"
                findViewById<TextView>(R.id.tvGtaSpeed)?.text = "-- km/h"
                tvSpeedHint.text = "Localização desligada nas configurações do Android"
                setGpsStatus("Localização desligada")
                if (!hasRealFix) pushLocationToMap()
            }
        }
    }

    private fun setGpsStatus(text: String) {
        gpsStatusText = text
        findViewById<TextView>(R.id.tvGtaGpsStatus)?.text = text
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvClock = findViewById(R.id.tvClock)
        tvDate = findViewById(R.id.tvDate)
        tvSpeed = findViewById(R.id.tvSpeed)
        tvSpeedHint = findViewById(R.id.tvSpeedHint)
        btnLocation = findViewById(R.id.btnLocation)
        grid = findViewById(R.id.gridShortcuts)

        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager

        btnLocation.setOnClickListener {
            requestLocationPermission()
        }

        findViewById<Button>(R.id.btnAllApps).setOnClickListener {
            openAllApps()
        }
        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        // v9: radar circular desligado por padrao (a tela e o
        // mini mapa). Migracao unica para quem tinha o padrao
        // ligado das v6-v8; depois vale a escolha em Configurar.
        run {
            val prefs = LauncherPrefs.prefs(this)
            if (!prefs.getBoolean("v9_minimap_default_off", false)) {
                prefs.edit().putBoolean(LauncherPrefs.KEY_SHOW_MINIMAP, false)
                    .putBoolean("v9_minimap_default_off", true).apply()
            }
        }
        missionDest = LauncherPrefs.destination(this)
        // v10: sem botao de escolher missao. Rotas sao decididas
        // na tela START (mapa de pausa); o chip da home e so
        // informativo, nao clicavel.
        OfflineMap.migrateFromV4(this)
        setupGtaDock()
        setupStartMenu()
        setupGtaWebView()
        applyPrefs()

        updateClock()
        loadShortcuts()
        startSpeedIfPermitted()
        maybeAskLocationFirstTime()
        // Atualizacao: checagem discreta ao abrir (max. 1x/dia,
        // offline/sem release = silencio). Repo do Jean:
        // github.com/JeanVCN/gta-launcher
        handler.postDelayed({ Updater.checkOnLaunch(this) }, 2500L)
    }

    /**
     * v8: na v7 a permissao so era pedida pelo botao do painel
     * nao-GTA; quem abria direto no GTA nunca via o pedido, ficava
     * sem fix e a seta aparecia no centro padrao. Agora pede na
     * primeira abertura da v8, com explicacao em pt-BR.
     */
    private fun maybeAskLocationFirstTime() {
        if (hasLocationPermission()) return
        val prefs = LauncherPrefs.prefs(this)
        if (prefs.getBoolean("loc_asked_v8", false)) return
        prefs.edit().putBoolean("loc_asked_v8", true).apply()
        // v10: sem dialogo cinza do Android no fluxo GTA; pede
        // direto e o status no HUD explica se negar.
        setGpsStatus("Permita a localização p/ a seta ficar na sua rua")
        requestLocationPermission()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Rotacao sem recriar a activity (configChanges no Manifest):
        // tema/missao/WebView preservados, so o layout se adapta.
        applyPrefs()
        scheduleMapResize()
    }

    /**
     * v6: o mapa em retrato ficava so em meia tela. Causa provavel:
     * configChanges nao recria a activity e o WebView (com
     * useWideViewPort/loadWithOverviewMode ligados na v5) mantinha o
     * viewport/canvas nas dimensoes da paisagem; o unico resize era
     * 150 ms apos girar, antes do layout novo assentar. Agora o
     * resize e pedido em varias passadas apos o layout mudar, e o
     * JS tambem escuta resize/orientationchange/ResizeObserver.
     */
    private fun scheduleMapResize() {
        val web = gtaWebView ?: return
        val js = "if(window.onResizeMap){window.onResizeMap();}"
        web.post { web.evaluateJavascript(js, null) }
        handler.postDelayed({ web.evaluateJavascript(js, null) }, 150L)
        handler.postDelayed({ web.evaluateJavascript(js, null) }, 400L)
    }

    private fun isPortrait(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /**
     * Responsivo celular + central:
     * - Paisagem (central 1024x600): painel esquerdo, dock lateral,
     *   alvos grandes para uso no carro.
     * - Retrato (celular): painel compacto em cima, grade embaixo;
     *   no GTA, dock vira barra inferior (uma mao) e HUD/missao
     *   encolhem para nao sobrepor o mapa.
     */
    private fun applyResponsiveLayout() {
        val portrait = isPortrait()
        // v6: mapa e containers sempre tela cheia explicitos, nas
        // duas orientacoes (nada de altura herdada da paisagem).
        listOf(R.id.frameRoot, R.id.gtaLayout).forEach { id ->
            findViewById<View>(id).layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT)
        }
        findViewById<WebView>(R.id.gtaWebView).layoutParams =
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT)
        // Painel retrato compacto: o espaco elastico so existe na
        // paisagem; no retrato ele esmagaria a grade de atalhos.
        findViewById<View>(R.id.panelSpacer).apply {
            visibility = if (portrait) View.GONE else View.VISIBLE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                if (portrait) 0 else 0, if (portrait) 0f else 1f)
        }
        val root = findViewById<LinearLayout>(R.id.rootLayout)
        val panel = findViewById<LinearLayout>(R.id.leftPanel)
        val divider = findViewById<View>(R.id.divider)
        val scroll = findViewById<ScrollView>(R.id.scrollShortcuts)
        root.orientation = if (portrait) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        root.setPadding(dp(if (portrait) 12 else 16), dp(12), dp(if (portrait) 12 else 16), dp(12))
        panel.layoutParams = if (portrait)
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT)
        else
            LinearLayout.LayoutParams(dp(300), LinearLayout.LayoutParams.MATCH_PARENT)
        divider.layoutParams = if (portrait)
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { topMargin = dp(10); bottomMargin = dp(10) }
        else
            LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
                .apply { marginStart = dp(12); marginEnd = dp(12) }
        scroll.layoutParams = if (portrait)
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        else
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        tvClock.textSize = if (portrait) 46f else 72f
        tvSpeed.textSize = if (portrait) 42f else 64f
        findViewById<Button>(R.id.btnSettings).layoutParams =
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(if (portrait) 56 else 72)
            ).apply { topMargin = dp(12) }

        // v9: sem dock na home GTA (minimalista, so START).
        findViewById<LinearLayout>(R.id.gtaDock).visibility = View.GONE
        val dock = findViewById<LinearLayout>(R.id.gtaDock)
        dock.orientation = if (portrait) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        dock.layoutParams = FrameLayout.LayoutParams(
            if (portrait) FrameLayout.LayoutParams.MATCH_PARENT else dp(112),
            if (portrait) dp(78) else FrameLayout.LayoutParams.MATCH_PARENT,
            if (portrait) Gravity.BOTTOM else Gravity.START
        )
        val dockIds = listOf(R.id.btnDockMaps, R.id.btnDockMusic, R.id.btnDockVideo,
            R.id.btnDockPhone, R.id.btnGtaAllApps, R.id.btnGtaSettings)
        dockIds.forEach { id ->
            findViewById<Button>(id).apply {
                layoutParams = if (portrait)
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                else
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
                textSize = if (portrait) 12f else 14f
                setPadding(dp(2), dp(2), dp(2), dp(2))
            }
        }
        val mission = findViewById<TextView>(R.id.tvMission)
        mission.textSize = 13f
        mission.typeface = condensedBold()
        mission.background = chipBg(0xD9000000.toInt())
        mission.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START
        ).apply {
            bottomMargin = dp(12); marginStart = dp(12)
        }
        // v10 tela START: lista a direita na paisagem; no retrato
        // vira folha inferior compacta com rolagem.
        val side = findViewById<LinearLayout>(R.id.pauseSide)
        side.layoutParams = if (portrait)
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(300),
                Gravity.BOTTOM).apply { bottomMargin = dp(48) }
        else
            FrameLayout.LayoutParams(dp(300),
                FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END)
        side.setPadding(dp(6), dp(if (portrait) 4 else 68), dp(10),
            dp(if (portrait) 4 else 64))
        findViewById<View>(R.id.tvPauseLocation).visibility =
            if (portrait) View.GONE else View.VISIBLE
        findViewById<LinearLayout>(R.id.poiCard).layoutParams =
            FrameLayout.LayoutParams(
                if (portrait) FrameLayout.LayoutParams.MATCH_PARENT else dp(300),
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START).apply {
                marginStart = dp(12); marginEnd = dp(12)
                bottomMargin = dp(if (portrait) 356 else 92)
            }
        findViewById<TextView>(R.id.tvGtaClock).typeface = condensedBold()
        findViewById<TextView>(R.id.tvGtaSpeed).typeface = condensedBold()
        findViewById<Button>(R.id.btnStart).typeface = condensedBold()
        findViewById<LinearLayout>(R.id.gtaHud).layoutParams =
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                val m = dp(if (portrait) 10 else 14)
                setMargins(m, m, m, m)
            }
        findViewById<TextView>(R.id.tvGtaClock).textSize = if (portrait) 26f else 34f
        findViewById<TextView>(R.id.tvGtaSpeed).textSize = if (portrait) 19f else 24f
        findViewById<TextView>(R.id.tvGtaGpsStatus).textSize = if (portrait) 11f else 12f
        val ph = findViewById<TextView>(R.id.gtaPlaceholder)
        val pad = dp(if (portrait) 28 else 140)
        ph.setPadding(pad, pad, pad, pad)
    }

    override fun onStart() {
        super.onStart()
        handler.post(clockTick)
    }

    override fun onResume() {
        super.onResume()
        // v24: nome da faixa no mini player.
        // v36: toque abre a Musica BT (antes, sem faixa, abria
        // as configuracoes de notificacao e a central mostrava
        // um seletor de launcher). Toque longo abre o acesso a
        // notificacoes, p/ liberar o nome da faixa. Os botoes
        // anterior/play/proxima sao filhos com clique proprio
        // e nao disparam o clique do pai.
        val tvTrack = findViewById<android.widget.TextView>(R.id.tvTrack)
        tvTrack.text = TrackListener.track?.let { "♪ $it" } ?: "♪ —"
        val miniPlayer = findViewById<android.view.View>(R.id.miniPlayer)
        miniPlayer.setOnClickListener { launchBtMusic() }
        miniPlayer.setOnLongClickListener {
            Toast.makeText(this,
                "Acesso a notificações: libere o Car Launcher " +
                "para o nome da faixa aparecer no mini player.",
                Toast.LENGTH_LONG).show()
            try {
                startActivity(
                    android.content.Intent(
                        "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"
                    )
                )
            } catch (_: Exception) {
            }
            true
        }
        gtaWebView?.onResume()
        injectHome()
        // Rele tema/toggles salvos nas Configuracoes e reaplica sem reiniciar.
        applyPrefs()
        scheduleMapResize()
        // Home pressionado volta para esta activity (singleTask).
        // Recarrega atalhos caso um app tenha sido instalado/removido.
        loadShortcuts()
        startSpeedIfPermitted()
    }

    override fun onPause() {
        gtaWebView?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        gtaWebView?.destroy()
        gtaWebView = null
        super.onDestroy()
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(clockTick)
        stopSpeed()
    }

    private fun rounded(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 24f
        setColor(color)
    }

    // v10 visual GTA: chips pretos quase retos, fonte condensada.
    private fun chipBg(color: Int, stroke: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 4f
            setColor(color)
            if (stroke != 0) setStroke(dp(1), stroke)
        }

    private fun condensedBold(): Typeface =
        Typeface.create("sans-serif-condensed", Typeface.BOLD)

    private fun chipState(normal: Int, pressed: Int) =
        android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), chipBg(pressed))
            addState(intArrayOf(android.R.attr.state_focused), chipBg(pressed))
            addState(intArrayOf(), chipBg(normal))
        }

    private fun applyPrefs() {
        applyResponsiveLayout()
        val pal = LauncherPrefs.currentPalette(this)
        palette = pal
        findViewById<View>(R.id.rootLayout).setBackgroundColor(pal.bg)
        findViewById<View>(R.id.leftPanel).background = rounded(pal.panel)
        findViewById<View>(R.id.divider).setBackgroundColor(pal.cell)
        tvClock.setTextColor(pal.text)
        tvDate.setTextColor(pal.muted)
        tvSpeed.setTextColor(pal.text)
        findViewById<TextView>(R.id.tvSpeedLabel).setTextColor(pal.accent)
        findViewById<TextView>(R.id.tvKmh).setTextColor(pal.muted)
        findViewById<TextView>(R.id.tvFooter).setTextColor(pal.muted)
        findViewById<View>(R.id.clockContainer).visibility =
            if (LauncherPrefs.showClock(this)) View.VISIBLE else View.GONE
        findViewById<View>(R.id.speedContainer).visibility =
            if (LauncherPrefs.showSpeed(this)) View.VISIBLE else View.GONE
        grid.columnCount = if (LauncherPrefs.iconSize(this) == "grande") 3 else 4
        listOf(R.id.btnAllApps, R.id.btnSettings).forEach { id ->
            findViewById<Button>(id).apply {
                background = rounded(pal.accent)
                setTextColor(0xFFFFFFFF.toInt())
            }
        }

        // Tema GTA: mapa tela cheia + HUD + dock; outros temas: layout v2.
        val isGta = LauncherPrefs.themeId(this) == LauncherPrefs.THEME_GTA
        findViewById<View>(R.id.gtaLayout).visibility = if (isGta) View.VISIBLE else View.GONE
        findViewById<View>(R.id.rootLayout).visibility = if (isGta) View.GONE else View.VISIBLE
        if (isGta) {
            updateMissionBar()
            findViewById<TextView>(R.id.tvGtaClock).visibility =
                if (LauncherPrefs.showClock(this)) View.VISIBLE else View.GONE
            findViewById<TextView>(R.id.tvGtaSpeed).visibility =
                if (LauncherPrefs.showSpeed(this)) View.VISIBLE else View.GONE
            listOf(R.id.btnDockMaps, R.id.btnDockMusic, R.id.btnDockVideo,
                R.id.btnDockPhone, R.id.btnGtaAllApps, R.id.btnGtaSettings).forEach { id ->
                findViewById<Button>(id).apply {
                    background = rounded(pal.cell)
                    setTextColor(pal.text)
                }
            }
            loadGtaMapIfNeeded()
        }
    }

    // ---------- Tema GTA: Google Maps em WebView ----------

    private fun setupGtaDock() {
        findViewById<Button>(R.id.btnDockMaps).setOnClickListener {
            launchFirstPackage(listOf("com.google.android.apps.maps"))
        }
        findViewById<Button>(R.id.btnDockMusic).setOnClickListener {
            launchBtMusic()
        }
        findViewById<Button>(R.id.btnDockVideo).setOnClickListener {
            launchFirstPackage(listOf("com.google.android.youtube"))
        }
        findViewById<Button>(R.id.btnDockPhone).setOnClickListener {
            launchBtPhone()
        }
        findViewById<Button>(R.id.btnGtaAllApps).setOnClickListener { openAllApps() }
        findViewById<Button>(R.id.btnGtaSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    private fun launchFirstPackage(packages: List<String>) {
        for (pkg in packages) {
            if (packageManager.getLaunchIntentForPackage(pkg) != null) {
                launchPackage(pkg)
                return
            }
        }
        Toast.makeText(this, "App nao encontrado neste aparelho", Toast.LENGTH_SHORT).show()
        openAllApps()
    }

    /**
     * v16: MÚSICA/TELEFONE do START têm que abrir os apps BT da
     * central (Música BT / Telefone BT), não o Spotify/discador
     * do celular — o Jean toca Spotify no celular e ouve pela
     * fonte Bluetooth da multimídia. A descoberta mora em
     * BtApps (v33: todas as activities exportadas, nao so as
     * de launcher); Spotify/discador só como último recurso.
     */
    private fun launchBtMusic() {
        // v33: busca ampla (BtApps) — o app BT da central pode
        // nao ter icone de launcher nem "bt" no rotulo.
        val bt = BtApps.best(this, music = true)
        if (bt != null && BtApps.launch(this, bt)) return
        // v34: sem cair em Spotify/Configuracoes (Jean confirmou:
        // nao e pra abrir pelo Spotify).
        Toast.makeText(this,
            "App de Música BT não identificado nesta central.",
            Toast.LENGTH_LONG).show()
    }

    private fun launchBtPhone() {
        val bt = BtApps.best(this, music = false)
        if (bt != null && BtApps.launch(this, bt)) return
        launchFirstPackage(listOf(
            "com.google.android.dialer", "com.android.dialer",
            "com.samsung.android.dialer", "com.whatsapp"))
    }

    /** v33: entrega o JSON da rota (ou null) ao registry do JS. */
    private fun routeDone(web: WebView, cbId: Int, json: String?) {
        val arg = if (json == null) "null" else JSONObject.quote(json)
        web.evaluateJavascript(
            "window.__routeDone&&window.__routeDone($cbId,$arg)", null)
    }

    private fun setupGtaWebView() {
        val web = findViewById<WebView>(R.id.gtaWebView) ?: return
        gtaWebView = web
        // Qualquer mudanca real de tamanho (girar, voltar das
        // configuracoes, abrir ja em retrato) pede resize do mapa.
        web.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, orr, ob ->
            if ((r - l) != (orr - ol) || (b - t) != (ob - ot)) {
                scheduleMapResize()
            }
        }
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setGeolocationEnabled(true)
            cacheMode = WebSettings.LOAD_DEFAULT
            // v6: pagina de app em tela cheia, nao pagina web larga.
            // useWideViewPort/loadWithOverviewMode faziam o canvas
            // manter o tamanho da paisagem ao girar p/ retrato
            // (mapa so em meia tela). Viewport = tamanho da tela.
            loadWithOverviewMode = false
            useWideViewPort = false
            textZoom = 100
        }
        // v9: toque num blip de comercio no mapa chama o Android
        // para mostrar o cartao do ponto (nome/categoria/distancia).
        web.addJavascriptInterface(object {
            @JavascriptInterface
            fun onPoiTap(index: Int) {
                handler.post { showPoiCard(index) }
            }
            @JavascriptInterface
            fun onMapTap(lat: Double, lng: Double) {
                handler.post { showCustomWaypointCard(lat, lng) }
            }
            @JavascriptInterface
            fun onLongPress(lat: Double, lng: Double) {
                handler.post { showHomeDialog(lat, lng) }
            }
        }, "AndroidPoi")
        // v16: diagnostico do mapa (WebGL, erros, renderizou ou
        // nao) guardado p/ mostrar em Configurar e decidir a
        // queda automatica p/ o mapa leve.
        web.addJavascriptInterface(object {
            @JavascriptInterface
            fun report(json: String) {
                handler.post {
                    LauncherPrefs.prefs(this@MainActivity).edit()
                        .putString(LauncherPrefs.KEY_DIAG_REPORT, json)
                        .putLong(LauncherPrefs.KEY_DIAG_AT,
                            System.currentTimeMillis()).apply()
                    if (json.contains("\"event\":\"rendered\"")) {
                        mapRendered = true
                        glTimeout?.let { handler.removeCallbacks(it) }
                    }
                }
            }
        }, "AndroidDiag")
        // v33: busca da rota OSRM pelo Kotlin. O fetch dentro do
        // WebView antigo da central falhava e a rota ficava reta
        // mesmo com internet; HttpURLConnection nao depende do
        // WebView. So aceita a URL do OSRM (nada de proxy geral).
        web.addJavascriptInterface(object {
            @JavascriptInterface
            fun fetch(url: String, cbId: Int) {
                if (!url.startsWith(
                        "https://router.project-osrm.org/route/")) {
                    handler.post { routeDone(web, cbId, null) }
                    return
                }
                Thread {
                    // v35: na central (Android 8.1) o HTTPS do OSRM
                    // morre no handshake SSL mesmo com a data certa
                    // (pilha TLS/CA antiga; o GitHub passa). Tenta
                    // HTTPS e, se for falha SSL, repete a MESMA
                    // busca em http:// no mesmo host — o OSRM
                    // publico responde HTTP puro. Cleartext liberado
                    // so p/ router.project-osrm.org (network
                    // security config). Linha reta so se os dois
                    // falharem.
                    fun attempt(u: String): Triple<String?, String, Boolean> {
                        return try {
                            val conn = URL(u).openConnection()
                                as HttpURLConnection
                            conn.connectTimeout = 6000
                            conn.readTimeout = 6000
                            conn.setRequestProperty("User-Agent",
                                "GTA-Launcher/3.5 (Android; rota OSRM)")
                            val code = conn.responseCode
                            val result = if (code == 200) {
                                val b = conn.inputStream
                                    .bufferedReader().use { it.readText() }
                                Triple(b, "OK HTTP 200, ${b.length} bytes",
                                    false)
                            } else {
                                Triple(null, "HTTP $code", false)
                            }
                            conn.disconnect()
                            result
                        } catch (e: Exception) {
                            Triple(null,
                                "excecao ${e.javaClass.simpleName}: " +
                                    (e.message ?: "sem mensagem"),
                                e is SSLException)
                        }
                    }
                    val first = attempt(url)
                    var body = first.first
                    var diag = first.second
                    if (body == null && first.third) {
                        val httpUrl = "http://" +
                            url.removePrefix("https://")
                        val second = attempt(httpUrl)
                        body = second.first
                        diag = if (body != null)
                            "OK HTTP 200 via http (fallback apos SSL), " +
                                "${body.length} bytes"
                        else
                            "https: ${first.second}; " +
                                "http fallback: ${second.second}"
                    }
                    // v34: guarda o resultado p/ o diagnostico
                    // mostrar por que a rota ficou reta.
                    try {
                        LauncherPrefs.prefs(this@MainActivity).edit()
                            .putString(LauncherPrefs.KEY_OSRM_LAST, diag)
                            .putLong(LauncherPrefs.KEY_OSRM_AT,
                                System.currentTimeMillis()).apply()
                    } catch (_: Exception) { }
                    handler.post {
                        routeDone(web, cbId, body)
                        // v34: rota reta pode ser data errada da
                        // central quebrando o HTTPS do OSRM.
                        if (body == null) ClockCheck.warnOnce(
                            this@MainActivity, "rota")
                    }
                }.start()
            }
        }, "AndroidRoute")
        web.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(
                origin: String?, callback: GeolocationPermissions.Callback?
            ) {
                // Localizacao ja e pedida pelo velocimetro; o mapa usa a
                // posicao que o Android entrega ao launcher.
                callback?.invoke(origin, true, false)
            }
        }
        web.webViewClient = object : WebViewClient() {
            // v12: link nenhum navega dentro do launcher. Tocar no
            // credito "OpenStreetMap" do mapa abria a wiki do OSM
            // por cima da tela (print do Jean). Atribuicao continua
            // visivel, mas clique em link externo e ignorado.
            override fun shouldOverrideUrlLoading(
                view: WebView?, request: WebResourceRequest?
            ): Boolean {
                val host = request?.url?.host
                return host != null && host != "launcher.local"
            }
            override fun shouldInterceptRequest(
                view: WebView?, request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url ?: return null
                // Assets locais do mapa offline (MapLibre + PMTiles +
                // fontes): tudo embutido no APK, zero rede. O arquivo
                // cianorte.pmtiles e servido inteiro (3 MB) e o JS le
                // dele via FileSource, sem range request.
                if (url.host == "launcher.local") {
                    val path = url.path ?: return null
                    val asset = when {
                        path == "/maplibre-gl.js" ->
                            "map/maplibre-gl.js" to "application/javascript"
                        path == "/maplibre-gl.css" ->
                            "map/maplibre-gl.css" to "text/css"
                        path == "/pmtiles.js" ->
                            "map/pmtiles.js" to "application/javascript"
                        path == "/cianorte.pmtiles" ->
                            OfflineMap.ASSET_NAME to "application/octet-stream"
                        path == "/pois.json" ->
                            "pois.json" to "application/json"
                        path == "/road-graph.json" ->
                            "road-graph.json" to "application/json"
                        path.startsWith("/tiles/") ->
                            return tileResponse(path)
                        path.startsWith("/fonts/") -> {
                            // /fonts/Noto Sans Regular/0-255.pbf
                            val range = path.substringAfterLast('/')
                            if (range == "0-255.pbf" || range == "256-511.pbf")
                                "fonts/NotoSansRegular/$range" to
                                    "application/x-protobuf"
                            else null
                        }
                        else -> null
                    }
                    if (asset != null) {
                        return try {
                            WebResourceResponse(asset.second, "UTF-8",
                                assets.open(asset.first))
                        } catch (_: Exception) { null }
                    }
                    // Faixa de fonte nao embutida: 404 limpo, o MapLibre
                    // segue sem aquele rotulo, sem travar o mapa.
                    return WebResourceResponse(
                        "text/plain", "UTF-8", 404, "Not Found",
                        emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }
                return null
            }
            override fun onReceivedError(
                view: WebView?, request: WebResourceRequest?, error: WebResourceError?
            ) {
                // Sem texto de status no HUD (pedido do Jean na v7):
                // informacao do mapa offline fica so em Configurar.
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                scheduleMapResize()
                // Ponte JS: repete o envio algumas vezes ate a
                // pagina/mapa estarem prontos (evaluateJavascript
                // antes do JS existir e descartado em silencio).
                pushLocationToMap()
                pushMissionToMap()
                handler.postDelayed({ pushLocationToMap(); pushMissionToMap() }, 600L)
                handler.postDelayed({ pushLocationToMap(); pushMissionToMap() }, 1800L)
            }
        }
    }

    /** v16: tile pre-renderizado do mapa leve, de assets/tiles.zip. */
    private fun tileResponse(path: String): WebResourceResponse {
        val empty = WebResourceResponse("text/plain", "UTF-8", 404,
            "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        return try {
            val zip = tilesZip ?: run {
                val tmp = java.io.File(cacheDir, "tiles.zip")
                if (!tmp.exists() || tmp.length() == 0L) {
                    assets.open("tiles.zip").use { input ->
                        tmp.outputStream().use { input.copyTo(it) }
                    }
                }
                java.util.zip.ZipFile(tmp).also { tilesZip = it }
            }
            val entry = zip.getEntry(path.removePrefix("/tiles/"))
                ?: return empty
            WebResourceResponse("image/webp", null,
                zip.getInputStream(entry))
        } catch (_: Exception) { empty }
    }

    private fun loadGtaMapIfNeeded() {
        val web = gtaWebView ?: return
        val placeholder = findViewById<TextView>(R.id.gtaPlaceholder)
        val key = LauncherPrefs.mapsApiKey(this)
        val useGoogle = key.isNotEmpty() && key.matches(Regex("[A-Za-z0-9_\\-]{10,}"))
        // Padrao GRATIS e OFFLINE: PMTiles de Cianorte embutido no
        // APK (MapLibre), sem chave e sem internet.
        // Google Maps so entra se o Jean colar a chave dele (opcional,
        // exige conta de faturamento no Google). Velocidade/GPS nao
        // usa chave nenhuma: vem do Android (LocationManager).
        placeholder.visibility = View.GONE
        web.visibility = View.VISIBLE
        val minimap = LauncherPrefs.showMinimap(this)
        val pois = LauncherPrefs.showPois(this)
        // v16: mapa leve (tiles pre-renderizados no mesmo estilo
        // GTA, canvas 2D) quando ligado em Configurar ou quando
        // o WebGL ja falhou neste aparelho. Google opcional segue
        // como estava.
        val lite = !useGoogle && LauncherPrefs.useLiteMap(this)
        val sourceId = when {
            useGoogle -> "google:$key"
            lite -> "lite-v17-pois:$pois"
            else -> "pmtiles-v17-mini:$minimap-pois:$pois"
        }
        if (loadedMapsKey == sourceId) return
        loadedMapsKey = sourceId
        mapRendered = false
        glTimeout?.let { handler.removeCallbacks(it) }
        if (!useGoogle && !lite) {
            // Se o MapLibre nao desenhar em 9 s, assume central
            // fraca, grava a falha e recarrega no mapa leve.
            val timeout = Runnable {
                if (!mapRendered && loadedMapsKey == sourceId) {
                    LauncherPrefs.prefs(this).edit()
                        .putBoolean(LauncherPrefs.KEY_MAP_GL_FAILED, true)
                        .apply()
                    loadedMapsKey = null
                    loadGtaMapIfNeeded()
                }
            }
            glTimeout = timeout
            handler.postDelayed(timeout, 9000L)
        }
        web.loadDataWithBaseURL(
            if (useGoogle) "https://maps.googleapis.com/" else "https://launcher.local/",
            if (lite) LiteMap.html(pois)
            else gtaMapHtml(if (useGoogle) key else "", minimap, pois),
            "text/html", "UTF-8", null)
    }

    private fun pushLocationToMap() {
        val web = gtaWebView ?: return
        if (loadedMapsKey == null) return
        val lat = lastLat
        val lng = lastLng
        if (!hasRealFix || lat == null || lng == null) {
            // Sem posicao real: mapa centrado em Cianorte, SEM seta.
            web.evaluateJavascript(
                "if(window.clearPos){window.clearPos();}", null)
            return
        }
        val heading = lastHeading ?: -1f
        web.evaluateJavascript(
            "if(window.updatePos){window.updatePos($lat,$lng,$heading,$lastSpeedMps);}", null)
    }

    private fun gtaMapHtml(key: String, minimap: Boolean, pois: Boolean): String {
        if (key.isEmpty()) return gtaOsmHtml(minimap, pois)
        // Mapa REAL do Google com estilo escuro tipo GTA: terra escura,
        // agua azul-petroleo, ruas apagadas, vias principais roxas,
        // sem POI/transito. Marcador = seta do jogador.
        return """
<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,height=device-height,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover">
<style>html,body{width:100%;height:100%;margin:0;overflow:hidden;background:#10101A}#map{position:fixed;top:0;right:0;bottom:0;left:0;width:100%;height:100%}</style>
<script src="https://maps.googleapis.com/maps/api/js?key=__KEY__&callback=initMap" async defer></script>
</head><body><div id="map"></div><script>
var map=null, marker=null;
var gtaStyle=[
 {elementType:'geometry',stylers:[{color:'#171722'}]},
 {elementType:'labels.text.fill',stylers:[{color:'#8E8EA8'}]},
 {elementType:'labels.text.stroke',stylers:[{color:'#10101A'}]},
 {featureType:'poi',stylers:[{visibility:'off'}]},
 {featureType:'transit',stylers:[{visibility:'off'}]},
 {featureType:'water',elementType:'geometry',stylers:[{color:'#0B2A3A'}]},
 {featureType:'landscape',elementType:'geometry',stylers:[{color:'#1B1B28'}]},
 {featureType:'road',elementType:'geometry',stylers:[{color:'#2E2E42'}]},
 {featureType:'road',elementType:'geometry.stroke',stylers:[{color:'#10101A'}]},
 {featureType:'road.highway',elementType:'geometry',stylers:[{color:'#5B3A8E'}]},
 {featureType:'road.arterial',elementType:'geometry',stylers:[{color:'#3D3D5C'}]},
 {featureType:'administrative',elementType:'geometry.stroke',stylers:[{color:'#3A3A55'}]}
];
function arrowIcon(rot){return{path:google.maps.SymbolPath.FORWARD_CLOSED_ARROW,
 scale:7,fillColor:'#A855F7',fillOpacity:1,strokeColor:'#FFFFFF',strokeWeight:2,rotation:rot};}
function initMap(){
 map=new google.maps.Map(document.getElementById('map'),{
  center:{lat:-23.66,lng:-52.61},zoom:16,styles:gtaStyle,
  disableDefaultUI:true,gestureHandling:'greedy',backgroundColor:'#10101A'});
 map.addListener('dragstart',function(){followMode=false;});
 // Sem marcador ate chegar posicao real (nada de seta no centro).
 if(window._pending)updatePos(window._pending[0],window._pending[1],window._pending[2],window._pending[3]);
 if(window._pendingDest)setDest(window._pendingDest[0],window._pendingDest[1]);
}
window.onResizeMap=function(){if(map&&window.google)google.maps.event.trigger(map,'resize');};
window.addEventListener('resize',function(){setTimeout(window.onResizeMap,120);});
var destMarker=null, menuOpen=false, savedZoom=16, followMode=true;
window.setDest=function(lat,lng){
 if(!map||!window.google){window._pendingDest=[lat,lng];return;}
 if(!destMarker)destMarker=new google.maps.Marker({map:map});
 destMarker.setMap(map); destMarker.setPosition({lat:lat,lng:lng});
};
window.clearDest=function(){if(destMarker)destMarker.setMap(null);};
window.setPauseMode=function(on){};
window.setPoiFilter=function(cat){};
window.menuZoomOut=function(){menuOpen=true;
 if(map){savedZoom=map.getZoom(); map.setZoom(11);}};
window.menuZoomBack=function(){menuOpen=false;
 if(map)map.setZoom(savedZoom||16);};
window.clearPos=function(){disp=null;anim=null;
 if(animRaf)cancelAnimationFrame(animRaf);animRaf=0;
 if(marker)marker.setMap(null);};
// v15: mesma interpolacao do mapa offline (fix ~1/s nao pula).
var disp=null,anim=null,animRaf=0,lastFixT=0,dispHeading=-1;
function gStep(now){animRaf=0;if(!anim||!disp)return;
 var t=(now-anim.t0)/anim.dur;
 if(t<1){disp={lat:anim.from.lat+(anim.to.lat-anim.from.lat)*t,
   lng:anim.from.lng+(anim.to.lng-anim.from.lng)*t};
  if(anim.heading>=0){var d=((anim.heading-dispHeading+540)%360)-180;
   dispHeading=dispHeading<0?anim.heading:(dispHeading+d*0.18+360)%360;}
  marker.setPosition(disp);marker.setIcon(arrowIcon(dispHeading>=0?dispHeading:0));
  if(!menuOpen&&followMode)map.panTo(disp);
  animRaf=requestAnimationFrame(gStep);return;}
 disp=anim.to;marker.setPosition(disp);
 if(!menuOpen&&followMode)map.panTo(disp);}
window.updatePos=function(lat,lng,heading,speed){
 if(!map){window._pending=[lat,lng,heading,speed];return;}
 var pos={lat:lat,lng:lng};
 if(!marker)marker=new google.maps.Marker({map:map,position:pos,icon:arrowIcon(0)});
 marker.setMap(map);
 var now=performance.now(),gap=lastFixT?now-lastFixT:1000;lastFixT=now;
 if(!disp){disp=pos;dispHeading=heading>=0?heading:-1;
  marker.setPosition(pos);marker.setIcon(arrowIcon(dispHeading>=0?dispHeading:0));
  if(!menuOpen&&followMode)map.panTo(pos);return;}
 anim={from:disp,to:pos,t0:now,dur:Math.max(400,Math.min(1500,gap)),
  heading:heading};
 if(!animRaf)animRaf=requestAnimationFrame(gStep);
};
</script></body></html>
""".trimIndent().replace("__KEY__", key)
    }


    private fun gtaOsmHtml(minimap: Boolean, pois: Boolean): String {
        // Mapa REAL, GRATIS e OFFLINE: MapLibre GL JS + PMTiles
        // vetorial de Cianorte embutido no APK (dados OpenStreetMap
        // via Protomaps). Sem chave, sem internet, sem download de
        // tiles. Estilo escuro tipo GTA, seta roxa do jogador,
        // waypoint roxo com linha tracejada (placeholder de rota) e
        // atribuicao OSM/Protomaps visivel, como a licenca pede.
        // O arquivo .pmtiles (3 MB) e buscado uma vez dos assets
        // locais e lido pelo FileSource do pmtiles.js.
        return """
<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,height=device-height,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover">
<link rel="stylesheet" href="https://launcher.local/maplibre-gl.css">
<script src="https://launcher.local/maplibre-gl.js"></script>
<script src="https://launcher.local/pmtiles.js"></script>
<style>
 html,body{width:100%;height:100%;margin:0;overflow:hidden;background:#10101A}
 #map{position:fixed;top:0;right:0;bottom:0;left:0;width:100%;height:100%}
 .maplibregl-canvas{display:block}
 /* Mini mapa GTA: radar circular do ladinho, canto inferior
    esquerdo. Paisagem: ao lado do dock lateral (112dp).
    Retrato: lado esquerdo, acima do dock inferior (78dp). */
 #minimap-wrap{position:fixed;z-index:5;border-radius:50%;overflow:hidden;
  border:3px solid rgba(255,255,255,.85);background:#10101A;
  box-shadow:0 2px 14px rgba(0,0,0,.65)}
 #minimap{width:100%;height:100%}
 #minimap .maplibregl-ctrl{display:none}
 #mini-arrow{position:absolute;left:50%;top:50%;display:none;transform:translate(-50%,-54%);
  color:#FFFFFF;font-size:26px;line-height:26px;pointer-events:none;
  text-shadow:0 0 3px #000,1px 0 0 #000,-1px 0 0 #000,0 1px 0 #000;z-index:6}
 @media (orientation:landscape){
  #minimap-wrap{left:12px;bottom:14px;width:148px;height:148px}}
 @media (orientation:portrait){
  #minimap-wrap{left:12px;bottom:14px;width:150px;height:150px}
  .maplibregl-ctrl-bottom-right{bottom:70px}}
 .maplibregl-ctrl-attrib{background:rgba(10,10,16,.75)!important;color:#B8B8CC;font-size:10px;pointer-events:none}
 .maplibregl-ctrl-attrib a{color:#C9A7FF}
 .player-arrow{width:38px;height:38px;pointer-events:none;
  filter:drop-shadow(0 1px 2px rgba(0,0,0,.8))}
 #erro{color:#fff;font-family:sans-serif;padding:24px;display:none}
</style></head><body><div id="map"></div>
<div id="minimap-wrap" style="display:none"><div id="minimap"></div><div id="mini-arrow">▲</div><div id="mini-search" style="position:absolute;left:50%;top:50%;transform:translate(-50%,-50%);color:#9AA7B4;font-size:30px;font-family:sans-serif;text-shadow:0 0 4px #000">?</div></div>
<div id="erro"></div>
<button id="btn-recenter" style="display:none;position:fixed;right:14px;bottom:84px;z-index:7;width:52px;height:52px;border-radius:50%;border:2px solid rgba(255,255,255,.85);background:rgba(10,10,16,.88);color:#A855F7;font-size:26px;line-height:1;box-shadow:0 2px 14px rgba(0,0,0,.65)">◎</button>
<script>
function diag(o){try{if(window.AndroidDiag)AndroidDiag.report(JSON.stringify(o));}catch(e){}}
window.onerror=function(m,s,l){diag({mode:'gl',event:'js-error',msg:String(m)+' @'+l});};
var map=null, marker=null, dest=null, minimap=null, lastPos=null, lastHeading=-1;
// v11: seguir o jogador e o padrao, mas arrastar/zoom manual
// desliga o follow e o mapa fica livre pra explorar; so volta
// a seguir no botao de recentrar (ou ao fechar o menu START).
var followMode=true;
var SHOW_MINIMAP=__MINIMAP__;
var SHOW_POIS=__POIS__;
__ROUTE_JS__
var routeCoords=null,routeAt=0,routeFrom=null;
function refreshRoute(force){
 if(!dest||!lastPos){routeCoords=null;return;}
 var now=Date.now();
 if(!force&&routeCoords&&now-routeAt<4000)return;
 if(!force&&routeFrom&&distM(routeFrom,lastPos)<40&&now-routeAt<15000)return;
 routeAt=now;routeFrom=lastPos.slice();
 var from=lastPos.slice(),to=dest.slice();
 RouteCalc.compute(from,to,function(coords){
  if(dest&&dest[0]===to[0]&&dest[1]===to[1]){
   routeCoords=coords;
   if(map){var src=map.getSource('route');
    if(src)src.setData(routeData(lastPos));}
   syncMinimap();
  }
 });
}
var SRC='pmtiles://cianorte.pmtiles';
function gtaStyle(withLabels,mini){
 var styleSources={protomaps:{type:'vector',
   tiles:[SRC+'/{z}/{x}/{y}'],minzoom:0,maxzoom:15,
   bounds:[-52.76,-23.80,-52.46,-23.52],
   attribution:'© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors · Protomaps'},
   route:{type:'geojson',data:{type:'FeatureCollection',features:[]}},
   pois:{type:'geojson',data:{type:'FeatureCollection',features:[]}}};
 var layers=[
   {id:'bg',type:'background',paint:{'background-color':'#0E0E13'}},
   {id:'earth',type:'fill',source:'protomaps','source-layer':'earth',
    paint:{'fill-color':'#14141B'}},
   {id:'landuse',type:'fill',source:'protomaps','source-layer':'landuse',
    paint:{'fill-color':['match',['get','kind'],
      ['park','forest','wood','grass','meadow'],'#182A1C',
      ['hospital','school','university'],'#1E1E30','#1A1A28'],
     'fill-opacity':0.85}},
   {id:'water',type:'fill',source:'protomaps','source-layer':'water',
    paint:{'fill-color':'#14313F'}},
   {id:'buildings',type:'fill',source:'protomaps','source-layer':'buildings',
    minzoom:13,paint:{'fill-color':mini?'#1C1C26':'#20202C',
     'fill-opacity':mini?0.35:0.9}},
   {id:'roads-minor',type:'line',source:'protomaps','source-layer':'roads',
    filter:['in',['get','kind'],['literal',['minor_road','path']]],
    layout:{'line-cap':'round','line-join':'round'},
    paint:{'line-color':mini?'#7A7A92':'#3D3D4E',
     'line-width':mini?['interpolate',['linear'],['zoom'],13,1.6,15,4.5]
       :['interpolate',['linear'],['zoom'],10,0.6,15,3.5]}},
   {id:'roads-major',type:'line',source:'protomaps','source-layer':'roads',
    filter:['==',['get','kind'],'major_road'],
    layout:{'line-cap':'round','line-join':'round'},
    paint:{'line-color':mini?'#A8A8C0':'#62627E',
     'line-width':mini?['interpolate',['linear'],['zoom'],13,2.6,15,8]
       :['interpolate',['linear'],['zoom'],10,1.2,15,7]}},
   {id:'roads-highway',type:'line',source:'protomaps','source-layer':'roads',
    filter:['==',['get','kind'],'highway'],
    layout:{'line-cap':'round','line-join':'round'},
    paint:{'line-color':mini?'#B26BFF':'#8B5CF6',
     'line-width':mini?['interpolate',['linear'],['zoom'],13,3.4,15,10]
       :['interpolate',['linear'],['zoom'],10,1.8,15,10]}},
   {id:'boundaries',type:'line',source:'protomaps','source-layer':'boundaries',
    paint:{'line-color':'#3A3A55','line-width':1,'line-dasharray':[3,2]}},
   // v11: rota CONTINUA estilo GTA (a tracejada da v10 ficou
   // estranha): contorno escuro por baixo, roxo solido por cima.
   {id:'route-casing',type:'line',source:'route',
    layout:{'line-cap':'round','line-join':'round'},
    paint:{'line-color':'#1E1033','line-width':8,'line-opacity':0.85}},
   {id:'route',type:'line',source:'route',
    layout:{'line-cap':'round','line-join':'round'},
    paint:{'line-color':'#A855F7','line-width':5}},
   {id:'waypoint',type:'circle',source:'route',
    filter:['==',['geometry-type'],'Point'],
    paint:{'circle-radius':7,'circle-color':'#A855F7',
     'circle-stroke-color':'#FFFFFF','circle-stroke-width':3}},
  ];
 if(SHOW_POIS){
  // Blips de comercio estilo GTA: icone redondo colorido por
  // categoria, gerado em canvas (sem rede/emoji). Mapa principal:
  // categorias principais aparecem de longe, o resto so de perto,
  // para nao poluir. Mini mapa: bolinhas coloridas menores.
  if(mini){
   layers.push({id:'poi-blips',type:'circle',source:'pois',
    paint:{'circle-radius':3.5,'circle-color':['get','color'],
     'circle-stroke-color':'#FFFFFF','circle-stroke-width':1.2}});
  }else{
   // v10: blips PEQUENOS estilo referencias GTA (icone ~20px,
   // nao circulo gigante com letra). Colisao ligada: em area
   // densa o MapLibre esconde os menos prioritarios em vez de
   // empilhar um em cima do outro.
   var blipSize=['interpolate',['linear'],['zoom'],11.5,0.42,15,0.58,17,0.72];
   layers.push({id:'poi-blips-major',type:'symbol',source:'pois',minzoom:11.5,
    filter:['in',['get','cat'],['literal',['mercado','posto','saude','banco','restaurante','farmacia']]],
    layout:{'icon-image':['get','icon'],'icon-size':blipSize,
     'symbol-sort-key':['get','prio'],
     'icon-allow-overlap':false,'icon-ignore-placement':false}});
   layers.push({id:'poi-blips',type:'symbol',source:'pois',minzoom:13.5,
    filter:['!',['in',['get','cat'],['literal',['mercado','posto','saude','banco','restaurante','farmacia']]]],
    layout:{'icon-image':['get','icon'],'icon-size':blipSize,
     'symbol-sort-key':['get','prio'],
     'icon-allow-overlap':false,'icon-ignore-placement':false}});
  }
 }
 if(withLabels){
  // v8: rotulos de rua tambem no mini mapa (zoom ~14,8, nomes
  // pequenos). Nada de minzoom invalido: camada omitida ou
  // minzoom normal, nunca 99 (bug do radar preto na v6).
  layers.push(
   {id:'road-labels',type:'symbol',source:'protomaps','source-layer':'roads',
    minzoom:mini?14:13,filter:['has','name'],
    layout:{'symbol-placement':'line','text-field':['get','name'],
     'text-font':['Noto Sans Regular'],'text-size':mini?10:11,'text-max-angle':30},
    paint:{'text-color':mini?'#D8D8EE':'#B8B8CC','text-halo-color':'#10101A','text-halo-width':1.4}});
 }
 if(withLabels&&!mini){
  layers.push(
   {id:'place-labels',type:'symbol',source:'protomaps','source-layer':'places',
    minzoom:0,filter:['has','name'],
    layout:{'text-field':['coalesce',['get','name:pt'],['get','name']],
     'text-font':['Noto Sans Regular'],
     'text-size':['match',['get','kind'],['city','town'],17,['village','suburb'],13,11]},
    paint:{'text-color':'#E8E8F5','text-halo-color':'#10101A','text-halo-width':1.4}});
 }
 return {version:8,
  glyphs:'https://launcher.local/fonts/{fontstack}/{range}.pbf',
  sources:styleSources,layers:layers};
}
function routeData(pos){
 var feats=[];
 if(dest){
  if(pos)feats.push({type:'Feature',geometry:{type:'LineString',
   coordinates:(routeCoords&&routeCoords.length>1)?routeCoords:[pos,dest]}});
  feats.push({type:'Feature',geometry:{type:'Point',coordinates:dest}});
 }
 return {type:'FeatureCollection',features:feats};
}
var CAT_STYLE={
 mercado:'#22C55E',posto:'#F97316',restaurante:'#EF4444',
 farmacia:'#EC4899',banco:'#EAB308',bar:'#A855F7',
 loja:'#38BDF8',saude:'#F43F5E',escola:'#60A5FA',
 igreja:'#E7E5E4',parque:'#4ADE80',academia:'#2DD4BF',
 servicos:'#94A3B8',barbearia:'#F472B6',oficina:'#FACC15',casa:'#4ADE80'};
var CAT_PRIO={posto:1,mercado:2,farmacia:3,saude:4,restaurante:5,banco:6,
 loja:7,bar:8,escola:9,igreja:10,parque:11,academia:12,servicos:13,barbearia:14,oficina:15,casa:0};
// v14 (conceito aprovado pelo Jean): blip QUADRADINHO colorido
// estilo GTA, glifo branco por cima (carrinho, bomba, cruz,
// garfo...), legivel em ~20px, sem rede/emoji.
function blipImage(cat){
 var c=document.createElement('canvas'); c.width=48; c.height=48;
 var g=c.getContext('2d'); var col=CAT_STYLE[cat]||'#38BDF8';
 g.beginPath();
 if(g.roundRect)g.roundRect(7,7,34,34,7); else g.rect(7,7,34,34);
 g.fillStyle=col; g.fill();
 g.lineWidth=2.5; g.strokeStyle='rgba(0,0,0,0.85)'; g.stroke();
 g.strokeStyle='#FFFFFF'; g.fillStyle='#FFFFFF'; g.lineWidth=2.6;
 g.lineCap='round'; g.lineJoin='round';
 function line(x1,y1,x2,y2){g.beginPath();g.moveTo(x1,y1);g.lineTo(x2,y2);g.stroke();}
 function rect(x,y,w,h,fill){g.beginPath();g.rect(x,y,w,h);fill?g.fill():g.stroke();}
 function circ(x,y,r,fill){g.beginPath();g.arc(x,y,r,0,Math.PI*2);fill?g.fill():g.stroke();}
 if(cat==='mercado'){line(15,17,18,17);line(18,17,20,28);line(20,28,33,28);
  line(19,21,33,21);line(33,21,32,28);circ(21,32,2,true);circ(31,32,2,true);}
 else if(cat==='posto'){rect(17,15,11,18);rect(19,18,7,6,true);
  line(28,19,32,23);line(32,23,32,31);}
 else if(cat==='restaurante'){line(19,15,19,33);line(16,15,16,21);
  line(22,15,22,21);line(16,21,22,21);line(30,15,30,33);
  g.beginPath();g.arc(30,19,4,Math.PI,0);g.stroke();}
 else if(cat==='farmacia'||cat==='saude'){rect(21,15,6,18,true);rect(15,21,18,6,true);}
 else if(cat==='banco'){line(14,19,24,13);line(24,13,34,19);
  line(17,22,17,30);line(24,22,24,30);line(31,22,31,30);line(14,33,34,33);}
 else if(cat==='bar'){rect(17,18,13,15);g.beginPath();g.arc(33,25,4,-1.2,1.2);g.stroke();
  circ(20,16,3,true);circ(26,15,3,true);}
 else if(cat==='loja'){line(17,20,31,20);line(18,20,19,33);line(30,20,29,33);
  line(19,33,29,33);g.beginPath();g.arc(24,20,4,Math.PI,0);g.stroke();}
 else if(cat==='escola'){g.beginPath();g.moveTo(24,16);g.lineTo(35,21);
  g.lineTo(24,26);g.lineTo(13,21);g.closePath();g.fill();
  line(18,24,18,31);g.beginPath();g.arc(24,31,6,0,Math.PI);g.stroke();}
 else if(cat==='igreja'){line(24,12,24,20);line(20,16,28,16);
  line(16,24,24,18);line(24,18,32,24);rect(18,24,12,10);}
 else if(cat==='parque'){circ(24,19,7,true);line(24,25,24,34);}
 else if(cat==='academia'){line(14,24,34,24);rect(14,18,4,12,true);
  rect(30,18,4,12,true);rect(19,20,3,8,true);rect(26,20,3,8,true);}
 else{ // servicos: estrela/escudo
  g.beginPath();for(var i=0;i<10;i++){var a=-Math.PI/2+i*Math.PI/5;
   var r=i%2?4.5:10;var x=24+Math.cos(a)*r,y=24+Math.sin(a)*r;
   i?g.lineTo(x,y):g.moveTo(x,y);}g.closePath();g.fill();}
 return g.getImageData(0,0,48,48);
}
function loadPois(targetMap){
 if(!SHOW_POIS||!targetMap)return;
 fetch('https://launcher.local/pois.json').then(function(r){return r.json();})
 .then(function(j){
  var feats=j.pois.map(function(p,i){
   var st=CAT_STYLE[p.cat]||'#38BDF8';
   return {type:'Feature',
    geometry:{type:'Point',coordinates:[p.lng,p.lat]},
    properties:{idx:i,cat:p.cat,icon:'blip-'+p.cat,color:st,prio:CAT_PRIO[p.cat]||9}};
  });
  function apply(){
   Object.keys(CAT_STYLE).forEach(function(cat){
    var id='blip-'+cat;
    if(!targetMap.hasImage(id))
     targetMap.addImage(id,blipImage(cat));
   });
   var src=targetMap.getSource('pois');
   if(src)src.setData({type:'FeatureCollection',features:feats});
  }
  if(targetMap.loaded())apply(); else targetMap.on('load',apply);
 }).catch(function(e){console.log('pois: '+e.message);});
}
function initMap(){
 try{
  var c=document.createElement('canvas');
  var gl=c.getContext('webgl2')||c.getContext('webgl')||
   c.getContext('experimental-webgl');
  var dbg=gl&&gl.getExtension('WEBGL_debug_renderer_info');
  diag({mode:'gl',event:'webgl',ok:!!gl,
   version:gl?gl.getParameter(gl.VERSION):null,
   renderer:gl?(dbg?gl.getParameter(dbg.UNMASKED_RENDERER_WEBGL)
    :gl.getParameter(gl.RENDERER)):null,
   ua:navigator.userAgent});
 }catch(e){diag({mode:'gl',event:'webgl',ok:false,msg:String(e)});}
 var protocol=new pmtiles.Protocol();
 maplibregl.addProtocol('pmtiles',protocol.tile);
 fetch('https://launcher.local/cianorte.pmtiles')
  .then(function(r){if(!r.ok)throw new Error('pmtiles '+r.status);return r.blob();})
  .then(function(blob){diag({mode:'gl',event:'pmtiles',bytes:blob.size});
   return blob;})
  .then(function(blob){
   var file=new File([blob],'cianorte.pmtiles');
   protocol.add(new pmtiles.PMTiles(new pmtiles.FileSource(file)));
   map=new maplibregl.Map({container:'map',style:gtaStyle(true,false),
    center:[-52.61,-23.66],zoom:15,minZoom:10,maxZoom:17,
    maxBounds:[[-52.85,-23.89],[-52.37,-23.43]],
    antialias:false,pixelRatio:1,fadeDuration:0,
    failIfMajorPerformanceCaveat:false,
    attributionControl:false});
   map.on('error',function(e){diag({mode:'gl',event:'map-error',
    msg:String(e&&e.error&&e.error.message||e)});});
   map.on('idle',function(){diag({mode:'gl',event:'rendered',
    tiles:map.areTilesLoaded()});});
   var el=document.createElement('div');
   el.className='player-arrow';
   // v14: chevron branco com contorno preto, seta do jogador GTA.
   el.innerHTML='<svg width="38" height="38" viewBox="0 0 38 38">'
    +'<path d="M19 3 L33 32 L19 25 L5 32 Z" fill="#FFFFFF" '
    +'stroke="#000000" stroke-width="2.5" stroke-linejoin="round"/></svg>';
   el.style.display='none'; // sem fix real, sem seta (v8)
   marker=new maplibregl.Marker({element:el,rotationAlignment:'map'})
    .setLngLat([-52.61,-23.66]).addTo(map);
   map.on('load',function(){window.onResizeMap();});
   // v11: gesto manual no mapa = explorar livre. O GPS continua
   // atualizando a seta, mas nao puxa a camera de volta.
   function userMoved(){if(followMode){followMode=false;
    document.getElementById('btn-recenter').style.display='block';}}
   map.on('dragstart',userMoved);
   map.on('zoomstart',function(e){if(e.originalEvent)userMoved();});
   map.on('rotatestart',function(e){if(e.originalEvent)userMoved();});
   document.getElementById('btn-recenter').addEventListener('click',function(){
    followMode=true; this.style.display='none';
    if(dispPos||lastPos)map.easeTo({center:dispPos||lastPos,zoom:15,duration:700});
   });
   loadPois(map);
   map.on('click',function(e){
    var f=map.queryRenderedFeatures(e.point,
     {layers:['poi-blips-major','poi-blips']});
    if(f.length&&window.AndroidPoi){
     AndroidPoi.onPoiTap(f[0].properties.idx); return;}
    if(pauseMode&&window.AndroidPoi&&AndroidPoi.onMapTap)
     AndroidPoi.onMapTap(e.lngLat.lat,e.lngLat.lng);
   });
   if(SHOW_MINIMAP){
    // Segundo MapLibre pequeno, mesmo PMTiles embutido (mesmo
    // protocolo/arquivo ja carregado, sem rede nem 2o download).
    // Sem rotulos, zoom mais perto, gira com o rumo do GPS e a
    // seta do jogador fica fixa no centro, estilo radar GTA.
    document.getElementById('minimap-wrap').style.display='block';
    minimap=new maplibregl.Map({container:'minimap',style:gtaStyle(true,true),
     center:[-52.61,-23.66],zoom:14.8,minZoom:13,maxZoom:17,
     interactive:false,attributionControl:false,pixelRatio:1,
     fadeDuration:0,maxBounds:[[-52.85,-23.89],[-52.37,-23.43]]});
    minimap.on('load',function(){syncMinimap();window.onResizeMap();});
    loadPois(minimap);
    minimap.on('error',function(e){console.log('minimap error: '+(e&&e.error&&e.error.message));});
   }
   if(window._pending)updatePos(window._pending[0],window._pending[1],window._pending[2],window._pending[3]);
  })
  .catch(function(e){
   diag({mode:'gl',event:'init-error',msg:String(e&&e.message||e)});
   var d=document.getElementById('erro'); d.style.display='block';
   d.textContent='Nao consegui abrir o mapa offline embutido: '+e.message;
  });
}
function syncMinimap(){
 if(!minimap)return;
 // v8: zoom 14,8 (varias ruas/quadras legiveis; 16 era perto
 // demais, so predio apagado). Sem fix: centro de Cianorte,
 // '?' cinza, nenhuma seta fingindo ser o jogador.
 var pos=dispPos||lastPos||[-52.61,-23.66];
 minimap.jumpTo({center:pos,zoom:14.8,
  bearing:(lastPos&&dispHeading>=0)?dispHeading:0});
 var src=minimap.getSource('route');
 if(src)src.setData(routeData(dispPos||lastPos));
}
window.onResizeMap=function(){
 // Resize em varias passadas: ao girar, o layout Android e o
 // viewport do WebView assentam em momentos diferentes.
 [0,60,180,420].forEach(function(ms){setTimeout(function(){
  if(map)map.resize();
  if(minimap)minimap.resize();
 },ms);});
};
window.addEventListener('resize',window.onResizeMap);
window.addEventListener('orientationchange',window.onResizeMap);
if(window.ResizeObserver){
 new ResizeObserver(function(){if(map)map.resize();})
  .observe(document.getElementById('map'));
}
window.setDest=function(lat,lng){
 dest=[lng,lat];routeCoords=null;refreshRoute(true);
 if(map){var src=map.getSource('route');
  if(src)src.setData(routeData(lastPos));}
 syncMinimap();
};
window.clearDest=function(){
 dest=null;routeCoords=null;
 if(map){var src=map.getSource('route');
  if(src)src.setData(routeData(lastPos));}
 syncMinimap();
};
var menuOpen=false, savedView=null, pauseMode=false;
window.setPauseMode=function(on){pauseMode=!!on;};
window.setPoiFilter=function(cat){
 if(!map)return;
 var major=['mercado','posto','saude','banco','restaurante','farmacia'];
 try{
  if(!cat){
   map.setFilter('poi-blips-major',
    ['in',['get','cat'],['literal',major]]);
   map.setFilter('poi-blips',
    ['!',['in',['get','cat'],['literal',major]]]);
  }else{
   map.setFilter('poi-blips-major',['==',['get','cat'],cat]);
   map.setFilter('poi-blips',['==',['get','cat'],cat]);
  }
 }catch(e){}
};
window.menuZoomOut=function(){
 menuOpen=true;
 if(!map)return;
 savedView={center:map.getCenter(),zoom:map.getZoom()};
 map.easeTo({center:lastPos||[-52.61,-23.66],zoom:11.5,duration:900});
};
window.menuZoomBack=function(){
 menuOpen=false;
 followMode=true;
 document.getElementById('btn-recenter').style.display='none';
 if(!map)return;
 if(dispPos||lastPos)map.easeTo({center:dispPos||lastPos,zoom:15,duration:900});
 else if(savedView)map.easeTo({center:savedView.center,zoom:savedView.zoom,duration:900});
};
// ---- v15: movimento fluido da seta ----
// GPS entrega ~1 fix/s; antes a seta teleportava entre fixes
// ("pulinhos" no teste de moto do Jean). Agora cada fix vira um
// trecho animado (requestAnimationFrame, velocidade constante)
// a partir da posicao exibida, com rumo suavizado pelo menor
// angulo e dead-reckoning curto (max. 2,5 s) entre fixes usando
// velocidade+rumo do fix. Parado nao deriva; sem fix, sem seta.
var dispPos=null, dispHeading=-1, anim=null, animRaf=0, lastFixT=0;
var lastRouteT=0;
function angLerp(a,b,t){var d=((b-a+540)%360)-180;return (a+d*t+360)%360;}
function distM(a,b){var dx=(b[0]-a[0])*111320*Math.cos(a[1]*Math.PI/180);
 var dy=(b[1]-a[1])*110540;return Math.sqrt(dx*dx+dy*dy);}
function renderDisp(now){
 if(!map||!dispPos)return;
 if(marker){if(marker.getElement())marker.getElement().style.display='block';
  marker.setLngLat(dispPos);
  marker.setRotation(dispHeading>=0?dispHeading:0);}
 if(!menuOpen&&followMode)map.jumpTo({center:dispPos});
 // Rota/minimapa a ~10 Hz bastam e poupam a central fraca.
 if(now-lastRouteT>100){lastRouteT=now;
  var src=map.getSource('route');
  if(src)src.setData(routeData(dispPos));
  syncMinimap();}
}
function animStep(now){
 animRaf=0;
 if(!anim||!dispPos)return;
 var t=(now-anim.t0)/anim.dur;
 if(t<1){
  dispPos=[anim.from[0]+(anim.to[0]-anim.from[0])*t,
           anim.from[1]+(anim.to[1]-anim.from[1])*t];
  if(anim.heading>=0)
   dispHeading=dispHeading<0?anim.heading:angLerp(dispHeading,anim.heading,0.18);
  renderDisp(now);
  animRaf=requestAnimationFrame(animStep);
  return;
 }
 dispPos=anim.to.slice();
 if(anim.heading>=0)dispHeading=angLerp(
  dispHeading<0?anim.heading:dispHeading,anim.heading,0.35);
 // Dead-reckoning: segue na velocidade/rumo do fix por ate
 // 2,5 s esperando o proximo; o fix seguinte corrige o rumo
 // a partir de onde a seta esta (sem salto). Parado: nada.
 var extra=now-(anim.t0+anim.dur);
 if(anim.speed>1.5&&anim.heading>=0&&extra<2500){
  var d=anim.speed*Math.min(extra,2500)/1000;
  var r=anim.heading*Math.PI/180;
  dispPos=[anim.to[0]+d*Math.sin(r)/(111320*Math.cos(anim.to[1]*Math.PI/180)),
           anim.to[1]+d*Math.cos(r)/110540];
  renderDisp(now);
  animRaf=requestAnimationFrame(animStep);
  return;
 }
 renderDisp(now);
}
window.clearPos=function(){
 lastPos=null; lastHeading=-1; dispPos=null; dispHeading=-1;
 anim=null; if(animRaf)cancelAnimationFrame(animRaf); animRaf=0;
 var a=document.getElementById('mini-arrow'); if(a)a.style.display='none';
 var q=document.getElementById('mini-search'); if(q)q.style.display='block';
 if(marker&&marker.getElement())marker.getElement().style.display='none';
 if(map){var src=map.getSource('route');
  if(src)src.setData(routeData(null));}
 syncMinimap();
};
window.updatePos=function(lat,lng,heading,speed){
 lastPos=[lng,lat]; lastHeading=(heading==null?-1:heading);
 if(dest)refreshRoute(false);
 if(!map){window._pending=[lat,lng,heading,speed];return;}
 var pos=[lng,lat];
 var a=document.getElementById('mini-arrow'); if(a)a.style.display='block';
 var q=document.getElementById('mini-search'); if(q)q.style.display='none';
 var now=performance.now();
 var gap=lastFixT?now-lastFixT:1000; lastFixT=now;
 // Primeiro fix ou salto grande (saiu de tunel/garagem): encaixa
 // direto, sem deslizar pela cidade. Senao, trecho animado com
 // duracao = intervalo entre fixes (limitado), partindo de onde
 // a seta esta agora (inclui dead-reckoning) -> sem pulinho.
 if(!dispPos||distM(dispPos,pos)>300){
  dispPos=pos.slice();
  if(lastHeading>=0)dispHeading=lastHeading;
  anim={from:pos,to:pos,t0:now,dur:1,heading:lastHeading,
   speed:speed||0};
  renderDisp(now); syncMinimap();
 }else{
  anim={from:dispPos.slice(),to:pos,t0:now,
   dur:Math.max(400,Math.min(1500,gap)),
   heading:lastHeading,speed:speed||0};
  if(!animRaf)animRaf=requestAnimationFrame(animStep);
 }
};
initMap();
</script></body></html>
""".trimIndent().replace("__MINIMAP__", minimap.toString())
            .replace("__POIS__", pois.toString())
            .replace("__ROUTE_JS__", RouteGraph.JS)
    }

    // ---------- v9: START / menu pausa GTA + missao + blips ----------

    private var pauseMenuOpen = false
    // v10: filtro da lista da tela START (null=categorias,
    // "__near"=mais perto, senao categoria).
    private var pauseFilter: String? = null
    private var poiCardPoi: Pois.Poi? = null
    private var poiCardCustom: Pair<Double, Double>? = null

    private fun setupStartMenu() {
        // v23: mini player da home — media keys, sem abrir app.
        // v36: na central pause/proxima nao faziam nada: a
        // reproducao BT (A2DP) mora no celular/stack do
        // fabricante e a media key local nao chega la. Tentativas
        // em camadas, tudo defensivo:
        // 1) sessao de midia ativa (TrackListener) via
        //    transportControls — caminho certo quando existe;
        // 2) dispatchMediaKeyEvent (celular/Spotify local);
        // 3) broadcast ACTION_MEDIA_BUTTON direto pro pacote do
        //    app BT da central (BtApps), em segundo plano.
        // Melhor esforco em stack fechado: se nenhum pegar, o
        // teste do Jean diz.
        fun miniKey(code: Int) {
            val controller = TrackListener.controller
            if (controller != null) {
                try {
                    val tc = controller.transportControls
                    when (code) {
                        android.view.KeyEvent.KEYCODE_MEDIA_NEXT ->
                            tc.skipToNext()
                        android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS ->
                            tc.skipToPrevious()
                        else -> {
                            val playing = controller.playbackState?.state ==
                                android.media.session.PlaybackState.STATE_PLAYING
                            if (playing) tc.pause() else tc.play()
                        }
                    }
                    return
                } catch (_: Exception) {
                }
            }
            try {
                val am = getSystemService(AUDIO_SERVICE)
                    as android.media.AudioManager
                am.dispatchMediaKeyEvent(android.view.KeyEvent(
                    android.view.KeyEvent.ACTION_DOWN, code))
                am.dispatchMediaKeyEvent(android.view.KeyEvent(
                    android.view.KeyEvent.ACTION_UP, code))
            } catch (_: Exception) {
            }
            Thread {
                try {
                    val pkg = BtApps.best(this, music = true)?.pkg
                    if (pkg != null) {
                        for (action in listOf(
                            android.view.KeyEvent.ACTION_DOWN,
                            android.view.KeyEvent.ACTION_UP)) {
                            val intent = Intent(
                                Intent.ACTION_MEDIA_BUTTON).apply {
                                setPackage(pkg)
                                putExtra(Intent.EXTRA_KEY_EVENT,
                                    android.view.KeyEvent(action, code))
                            }
                            sendBroadcast(intent)
                        }
                    }
                } catch (_: Exception) {
                }
            }.start()
        }
        findViewById<Button>(R.id.btnMiniPrev).setOnClickListener {
            miniKey(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }
        findViewById<Button>(R.id.btnMiniPlay).setOnClickListener {
            miniKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        }
        findViewById<Button>(R.id.btnMiniNext).setOnClickListener {
            miniKey(android.view.KeyEvent.KEYCODE_MEDIA_NEXT)
        }
        findViewById<Button>(R.id.btnStart).apply {
            background = chipState(0xD9000000.toInt(), 0xFF7C3AED.toInt())
            typeface = condensedBold()
            setOnClickListener {
                if (pauseMenuOpen) closePauseMenu() else openPauseMenu()
            }
        }
        findViewById<Button>(R.id.btnPauseBack).apply {
            typeface = condensedBold()
            setOnClickListener { closePauseMenu() }
        }
        // Abas do topo estilo menu de pausa GTA V: MAPA selecionada
        // (branco/preto), demais chips pretos com texto branco.
        val tabs = listOf(
            R.id.btnMenuMapa to { closePauseMenu() },
            R.id.btnMenuApps to { closePauseMenu(); openAllApps() },
            R.id.btnMenuRadio to {
                closePauseMenu()
                startActivity(Intent(this, RadioActivity::class.java))
            },
            R.id.btnMenuTelefone to {
                closePauseMenu(); launchBtPhone()
            },
            R.id.btnMenuYoutube to {
                closePauseMenu()
                launchFirstPackage(listOf("com.google.android.youtube"))
            },
            R.id.btnMenuConfigurar to {
                closePauseMenu()
                startActivity(Intent(this, SettingsActivity::class.java))
            },
            R.id.btnMenuAtualizar to {
                closePauseMenu(); Updater.check(this, manual = true)
            }
        )
        for ((id, action) in tabs) {
            findViewById<Button>(id).apply {
                typeface = condensedBold()
                val selected = id == R.id.btnMenuMapa
                setTextColor(if (selected) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
                background = chipState(
                    if (selected) 0xFFFFFFFF.toInt() else 0xD9000000.toInt(),
                    0xFF7C3AED.toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)
                ).apply { marginEnd = dp(6) }
                setOnClickListener { action() }
            }
        }
        // Cartao do blip (preto GTA, sem dialogo cinza).
        findViewById<TextView>(R.id.tvPoiName).typeface = condensedBold()
        findViewById<Button>(R.id.btnPoiMission).apply {
            typeface = condensedBold()
            background = chipState(0xFF7C3AED.toInt(), 0xFF9D5CFF.toInt())
            setOnClickListener {
                val poi = poiCardPoi
                val custom = poiCardCustom
                hidePoiCard()
                when {
                    poi != null -> setMission(poi)
                    custom != null -> setMissionDest(
                        "Ponto no mapa", "custom", custom.first, custom.second)
                }
                if (pauseMenuOpen) closePauseMenu()
            }
        }
        findViewById<Button>(R.id.btnPoiClose).apply {
            typeface = condensedBold()
            background = chipState(0xFF26262E.toInt(), 0xFF3A3A46.toInt())
            setOnClickListener { hidePoiCard() }
        }
        findViewById<LinearLayout>(R.id.poiCard).background =
            chipBg(0xE6000000.toInt(), 0xFF3A3A46.toInt())
    }

    private fun openPauseMenu() {
        pauseMenuOpen = true
        pauseFilter = null
        hidePoiCard()
        buildPauseList()
        findViewById<View>(R.id.gtaPauseMenu).visibility = View.VISIBLE
        // v16: sem sobreposicao na tela START (foto na central:
        // engrenagem sobre o chip CIANORTE, HUD sobre a lista).
        findViewById<View>(R.id.gtaHud).visibility = View.GONE
        findViewById<View>(R.id.tvMission).visibility = View.GONE
        // v30: player e da home; no START vazava atras das abas.
        findViewById<View>(R.id.miniPlayer).visibility = View.GONE
        // Mapa afasta para Cianorte inteira atras das abas/lista,
        // igual tela de mapa do menu de pausa do GTA V.
        gtaWebView?.evaluateJavascript(
            "if(window.setPauseMode){window.setPauseMode(true);}" +
            "if(window.setPoiFilter){window.setPoiFilter('');}" +
            "if(window.menuZoomOut){window.menuZoomOut();}", null)
    }

    private fun closePauseMenu() {
        if (!pauseMenuOpen) return
        pauseMenuOpen = false
        pauseFilter = null
        hidePoiCard()
        findViewById<View>(R.id.gtaPauseMenu).visibility = View.GONE
        findViewById<View>(R.id.gtaHud).visibility = View.VISIBLE
        findViewById<View>(R.id.miniPlayer).visibility = View.VISIBLE
        updateMissionBar()
        gtaWebView?.evaluateJavascript(
            "if(window.setPauseMode){window.setPauseMode(false);}" +
            "if(window.setPoiFilter){window.setPoiFilter('');}" +
            "if(window.menuZoomBack){window.menuZoomBack();}", null)
    }

    /** Chip preto da lista da direita, estilo GTA V. */
    private fun pauseChip(
        icon: String, iconColor: Int, label: String, right: String,
        accent: Boolean = false, onClick: () -> Unit
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            minimumHeight = dp(52)
            isClickable = true; isFocusable = true
            background = chipState(
                if (accent) 0xE62A1450.toInt() else 0xD9000000.toInt(),
                0xFF7C3AED.toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
            setOnClickListener { onClick() }
        }
        // v14: icone em quadradinho colorido igual ao blip do
        // mapa, nome e distancia empilhados em duas linhas.
        row.addView(TextView(this).apply {
            text = icon; textSize = 15f; gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt()); typeface = condensedBold()
            background = chipBg(iconColor)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
                .apply { marginEnd = dp(10) }
        })
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(TextView(this).apply {
            text = label; textSize = 15f; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(0xFFFFFFFF.toInt()); typeface = condensedBold()
        })
        if (right.isNotEmpty()) texts.addView(TextView(this).apply {
            text = right; textSize = 12f
            setTextColor(0xFFB8B8CC.toInt()); typeface = condensedBold()
        })
        row.addView(texts)
        return row
    }

    private fun catIcon(cat: String): String = when (cat) {
        "mercado" -> "🛒"; "posto" -> "⛽"; "restaurante" -> "🍔"
        "farmacia" -> "✚"; "banco" -> "＄"; "bar" -> "🍺"
        "loja" -> "🛍"; "saude" -> "♥"; "escola" -> "🎓"
        "igreja" -> "✝"; "parque" -> "🌳"; "academia" -> "🏋"
        else -> "★"
    }

    private fun catColor(cat: String): Int = try {
        Color.parseColor(
            Pois.CATEGORIES.firstOrNull { it.first == cat }?.third ?: "#38BDF8")
    } catch (_: Exception) { 0xFF38BDF8.toInt() }

    /**
     * Lista da tela START: categorias -> lugares mais perto ->
     * tocar marca a rota e volta para a home. E aqui que as rotas
     * sao decididas (sem botao de missao na home, pedido do Jean).
     */
    private fun buildPauseList() {
        val list = findViewById<LinearLayout>(R.id.pauseList) ?: return
        val title = findViewById<TextView>(R.id.tvPauseListTitle)
        title.typeface = condensedBold()
        title.background = chipBg(0xD9000000.toInt())
        list.removeAllViews()
        val pois = Pois.load(this)
        val filter = pauseFilter
        if (filter == null) {
            title.text = "LOCAIS"
            missionDest?.let { dest ->
                list.addView(pauseChip("✕", 0xFFF43F5E.toInt(),
                    "Cancelar rota", dest.name, accent = true) {
                    cancelMission(); buildPauseList()
                })
            }
            if (pois.isNotEmpty()) {
                list.addView(pauseChip("◎", 0xFF7CFC90.toInt(),
                    "Mais perto de mim", "") {
                    pauseFilter = "__near"; buildPauseList()
                })
                for ((cat, label, _) in Pois.CATEGORIES) {
                    val inCat = pois.filter { it.cat == cat }
                    if (inCat.isEmpty()) continue
                    val nearest = inCat.mapNotNull { poiDistance(it) }.minOrNull()
                    list.addView(pauseChip(catIcon(cat), catColor(cat),
                        label, if (nearest != null)
                            Pois.formatDistance(nearest) else "${inCat.size}") {
                        pauseFilter = cat
                        gtaWebView?.evaluateJavascript(
                            "if(window.setPoiFilter){window.setPoiFilter('$cat');}",
                            null)
                        buildPauseList()
                    })
                }
            } else {
                list.addView(pauseChip("!", 0xFFFFB703.toInt(),
                    "Sem locais no mapa offline", "") {})
            }
        } else {
            val inCat = if (filter == "__near") pois
                else pois.filter { it.cat == filter }
            title.text = if (filter == "__near") "MAIS PERTO"
                else Pois.categoryLabel(filter).uppercase(Locale("pt", "BR"))
            list.addView(pauseChip("‹", 0xFFFFFFFF.toInt(),
                "Categorias", "", accent = true) {
                pauseFilter = null
                gtaWebView?.evaluateJavascript(
                    "if(window.setPoiFilter){window.setPoiFilter('');}", null)
                buildPauseList()
            })
            val sorted = inCat.sortedBy { poiDistance(it) ?: Double.MAX_VALUE }
                .take(15)
            for (poi in sorted) {
                list.addView(pauseChip(catIcon(poi.cat), catColor(poi.cat),
                    poi.displayName,
                    Pois.formatDistance(poiDistance(poi))) {
                    setMission(poi); closePauseMenu()
                })
            }
        }
        findViewById<ScrollView>(R.id.pauseListScroll)?.scrollTo(0, 0)
    }

    private fun missionDistance(): Double? {
        val dest = missionDest ?: return null
        val lat = lastLat; val lng = lastLng
        if (!hasRealFix || lat == null || lng == null) return null
        return Pois.distanceMeters(lat, lng, dest.lat, dest.lng)
    }

    /**
     * v10: chip discreto na home (sem botao de missao). So aparece
     * com rota ativa: "2,8 km • Auto Posto Ipiranga".
     */
    private fun updateMissionBar() {
        val chip = findViewById<TextView>(R.id.tvMission) ?: return
        val dest = missionDest
        when {
            System.currentTimeMillis() < missionDoneUntilMs -> {
                chip.visibility = View.VISIBLE
                chip.text = "MISSÃO CONCLUÍDA"
            }
            dest != null -> {
                chip.visibility = View.VISIBLE
                val d = missionDistance()
                chip.text = if (d != null)
                    "${Pois.formatDistance(d)}  •  ${dest.name}"
                else dest.name
            }
            else -> chip.visibility = View.GONE
        }
    }

    private fun pushMissionToMap() {
        val web = gtaWebView ?: return
        if (loadedMapsKey == null) return
        val dest = missionDest
        if (dest == null) {
            web.evaluateJavascript("if(window.clearDest){window.clearDest();}", null)
        } else {
            web.evaluateJavascript(
                "if(window.setDest){window.setDest(${dest.lat},${dest.lng});}", null)
        }
    }

    private fun setMission(poi: Pois.Poi) =
        setMissionDest(poi.displayName, poi.cat, poi.lat, poi.lng)

    private fun setMissionDest(name: String, cat: String, lat: Double, lng: Double) {
        missionDest = LauncherPrefs.Destination(name, cat, lat, lng)
        missionArrivedShown = false
        missionDoneUntilMs = 0L
        LauncherPrefs.setDestination(this, missionDest)
        pushMissionToMap()
        updateMissionBar()
    }

    private fun cancelMission() {
        missionDest = null
        missionArrivedShown = false
        LauncherPrefs.setDestination(this, null)
        pushMissionToMap()
        updateMissionBar()
    }

    private fun checkMissionArrival() {
        val dest = missionDest ?: return
        if (missionArrivedShown) return
        val d = missionDistance() ?: return
        if (d <= 50.0) {
            missionArrivedShown = true
            missionDoneUntilMs = System.currentTimeMillis() + 8000L
            val name = dest.name
            missionDest = null
            LauncherPrefs.setDestination(this, null)
            pushMissionToMap()
            updateMissionBar()
            handler.postDelayed({ updateMissionBar() }, 8200L)
            // Sem dialogo cinza: aviso curto + chip na home.
            Toast.makeText(this, "Missão concluída: $name",
                Toast.LENGTH_LONG).show()
        }
    }

    private fun poiDistance(poi: Pois.Poi): Double? {
        val lat = lastLat; val lng = lastLng
        if (!hasRealFix || lat == null || lng == null) return null
        return Pois.distanceMeters(lat, lng, poi.lat, poi.lng)
    }

    private fun hidePoiCard() {
        poiCardPoi = null; poiCardCustom = null
        findViewById<View>(R.id.poiCard)?.visibility = View.GONE
    }

    /**
     * Toque num blip. v14 (decisao do Jean): na home abre o
     * cartao com MARCAR DESTINO (confirmacao, sem tracar direto
     * dirigindo); no menu START marca a rota direto e volta,
     * igual ao mapa de pausa do GTA.
     */
    private fun showPoiCard(index: Int) {
        val poi = Pois.load(this).getOrNull(index) ?: return
        if (pauseMenuOpen) {
            setMission(poi); closePauseMenu(); return
        }
        poiCardPoi = poi; poiCardCustom = null
        findViewById<TextView>(R.id.tvPoiName).text = poi.displayName
        val dist = poiDistance(poi)
        findViewById<TextView>(R.id.tvPoiInfo).text =
            Pois.categoryLabel(poi.cat) + "  •  " +
            if (dist != null) Pois.formatDistance(dist) else "-- (sem GPS)"
        findViewById<View>(R.id.poiCard).visibility = View.VISIBLE
    }

    /** Toque em ponto vazio do mapa de pausa: destino livre. */
    // v29: casinha do CJ salva SO no aparelho (prefs locais),
    // nunca no repositorio/APK publico.
    private fun showHomeDialog(lat: Double, lng: Double) {
        android.app.AlertDialog.Builder(this)
            .setTitle("Safehouse")
            .setMessage("Salvar este ponto como sua casa? Fica só neste aparelho.")
            .setPositiveButton("Salvar casa") { _, _ ->
                LauncherPrefs.prefs(this).edit()
                    .putFloat("home_lat", lat.toFloat())
                    .putFloat("home_lng", lng.toFloat()).apply()
                injectHome()
            }
            .setNeutralButton("Remover casa") { _, _ ->
                LauncherPrefs.prefs(this).edit()
                    .remove("home_lat").remove("home_lng").apply()
                injectHome()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun injectHome() {
        val p = LauncherPrefs.prefs(this)
        val lat = p.getFloat("home_lat", 0f)
        val lng = p.getFloat("home_lng", 0f)
        gtaWebView?.evaluateJavascript(
            if (lat != 0f) "window.setHome&&setHome($lat,$lng)"
            else "window.setHome&&setHome(0,0)", null
        )
    }

    private fun showCustomWaypointCard(lat: Double, lng: Double) {
        poiCardPoi = null; poiCardCustom = lat to lng
        findViewById<TextView>(R.id.tvPoiName).text = "Ponto no mapa"
        val d = if (hasRealFix && lastLat != null && lastLng != null)
            Pois.distanceMeters(lastLat!!, lastLng!!, lat, lng) else null
        findViewById<TextView>(R.id.tvPoiInfo).text =
            "Destino livre  •  " +
            if (d != null) Pois.formatDistance(d) else "-- (sem GPS)"
        findViewById<View>(R.id.poiCard).visibility = View.VISIBLE
    }

    private fun updateClock() {
        val now = Date()
        val locale = Locale("pt", "BR")
        tvClock.text = SimpleDateFormat("HH:mm", locale).format(now)
        findViewById<TextView>(R.id.tvGtaClock)?.text = tvClock.text
        tvDate.text = SimpleDateFormat("EEEE, dd/MM/yyyy", locale).format(now)
            .replaceFirstChar { it.titlecase(locale) }
    }

    // ---------- Velocimetro GPS ----------

    private fun hasLocationPermission(): Boolean {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun requestLocationPermission() {
        requestPermissions(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ),
            REQ_LOCATION
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCATION) {
            if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) {
                startSpeedIfPermitted()
            } else {
                btnLocation.visibility = View.VISIBLE
                tvSpeedHint.text = "Localização negada — ative em Configurar"
                setGpsStatus("Localização negada — ative em Configurar")
                pushLocationToMap()
            }
        }
    }

    private fun startSpeedIfPermitted() {
        if (!hasLocationPermission()) {
            btnLocation.visibility = View.VISIBLE
            tvSpeedHint.text = "Localização negada — ative em Configurar"
            setGpsStatus("Localização negada — ative em Configurar")
            pushLocationToMap()
            return
        }
        btnLocation.visibility = View.GONE
        val lm = locationManager ?: return
        try {
            lm.removeUpdates(locationListener)
            // v8: GPS *e* rede ao mesmo tempo. Na v7 era so o
            // primeiro provedor (GPS); dentro de casa ele nao fixa
            // e a rede nunca era ouvida -> "-- km/h" e seta falsa.
            val providers = mutableListOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER)
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                providers += LocationManager.FUSED_PROVIDER
            }
            var started = false
            for (provider in providers) {
                try {
                    lm.requestLocationUpdates(
                        provider, 500L, 0f, locationListener,
                        Looper.getMainLooper())
                    started = true
                } catch (_: Exception) {
                    // Provider inexistente nesta central; segue.
                }
            }
            if (!started) {
                tvSpeedHint.text = "Nenhum provedor de localização disponível"
                setGpsStatus("Sem provedor de localização")
                return
            }
            if (!hasRealFix) setGpsStatus("Buscando GPS…")
            // Fix imediato (Android 11+): pede a posicao atual a
            // GPS e rede de uma vez, sem esperar o ciclo de updates.
            // Dentro de casa quem responde e a rede (Wi-Fi/celula).
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                for (provider in providers) {
                    try {
                        lm.getCurrentLocation(
                            provider, null,
                            { r -> handler.post(r) },
                            { loc ->
                                if (loc != null) {
                                    locationListener.onLocationChanged(loc)
                                }
                            })
                    } catch (_: Exception) { /* provider ausente */ }
                }
            }
            // Ultima posicao conhecida SO se for recente (<=5 min):
            // posicao velha de outro lugar e tao falsa quanto o
            // centro padrao. Recente entra como posicao real,
            // marcada como ultima conhecida ate o fix novo chegar.
            val candidates = providers.mapNotNull { provider ->
                try { lm.getLastKnownLocation(provider) }
                catch (_: Exception) { null }
            }
            val last = candidates
                .filter {
                    System.currentTimeMillis() - it.time <= 5 * 60_000L
                }
                .maxByOrNull { it.time }
            if (last != null && !hasRealFix) {
                hasRealFix = true
                lastFixAtMs = last.time
                lastLat = last.latitude
                lastLng = last.longitude
                lastHeading = if (last.hasBearing()) last.bearing else null
                val kmh = if (last.hasSpeed())
                    Math.round(last.speed * 3.6f) else 0
                tvSpeed.text = kmh.toString()
                findViewById<TextView>(R.id.tvGtaSpeed)?.text = "$kmh km/h"
                val acc = if (last.hasAccuracy())
                    " ±${Math.round(last.accuracy)} m" else ""
                setGpsStatus("Última posição conhecida$acc")
                pushLocationToMap()
            } else if (!hasRealFix) {
                pushLocationToMap()
            }
        } catch (_: SecurityException) {
            btnLocation.visibility = View.VISIBLE
            tvSpeedHint.text = "Localização negada — ative em Configurar"
            setGpsStatus("Localização negada — ative em Configurar")
            pushLocationToMap()
        }
    }

    private fun stopSpeed() {
        try {
            locationManager?.removeUpdates(locationListener)
        } catch (_: Exception) {
            // Ignora: activity encerrando.
        }
    }

    // ---------- Atalhos ----------

    private data class Shortcut(
        val label: String,
        val packageName: String,
        val icon: Drawable?
    )

    /**
     * Apps fixos primeiro (pacotes mais comuns em centrais genericas e Google).
     * Se um pacote nao existir na central, ele simplesmente nao entra na grade.
     * Para descobrir os pacotes dos apps fechados da SUA central:
     *   adb shell pm list packages
     * e confira a lista completa em "TODOS OS APPS".
     */
    private val pinnedPackages = listOf(
        "com.google.android.apps.maps",       // Maps
        "com.spotify.music",                    // Spotify
        "com.google.android.youtube",           // YouTube
        "com.android.chrome",                   // Chrome
        "com.whatsapp",                         // WhatsApp
        "com.google.android.apps.maps",       // (duplicado removido na montagem)
        "com.android.providers.media",          // placeholder ignorado se nao for launcher
        "com.android.settings"                  // Configuracoes
    )

    private fun loadShortcuts() {
        grid.removeAllViews()
        val pm = packageManager

        val seen = mutableSetOf<String>()
        val shortcuts = mutableListOf<Shortcut>()

        fun addFromPackage(pkg: String) {
            if (!seen.add(pkg)) return
            // Protecao: pacote/componente estranho nao pode derrubar o launcher
            // (importante no teste no celular, com muitos apps instalados).
            try {
                val intent = pm.getLaunchIntentForPackage(pkg) ?: return
                val label = intent.component?.let {
                    pm.getActivityInfo(it, 0).loadLabel(pm).toString()
                } ?: pkg
                shortcuts += Shortcut(label, pkg, pm.getApplicationIcon(pkg))
            } catch (_: Exception) {
                // Ignora este atalho e segue montando a grade.
            }
        }

        // 1) Fixos conhecidos
        pinnedPackages.forEach(::addFromPackage)

        // 2) Todos os apps com icone de launcher, em ordem alfabetica
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(launcherIntent, 0)
            .sortedBy { it.loadLabel(pm).toString().lowercase(Locale.getDefault()) }
        for (info in resolved) {
            val pkg = info.activityInfo.packageName
            if (!seen.add(pkg)) continue
            // Nao mostra o proprio launcher na propria grade.
            if (pkg == packageName) continue
            shortcuts += Shortcut(info.loadLabel(pm).toString(), pkg, info.loadIcon(pm))
        }

        shortcuts.forEach { sc -> grid.addView(shortcutCell(sc)) }
    }

    private fun shortcutCell(sc: Shortcut): View {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(16, 20, 16, 16)
            val params = GridLayout.LayoutParams().apply {
                width = 0
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(6, 6, 6, 6)
            }
            layoutParams = params
            background = rounded(palette?.cell ?: 0xFF1A2433.toInt())
            isClickable = true
            isFocusable = true
            setOnClickListener { launchPackage(sc.packageName) }
        }

        val icon = ImageView(this).apply {
            setImageDrawable(sc.icon)
            val iconPx = dp(if (LauncherPrefs.iconSize(this@MainActivity) == "grande") 76 else 56)
            layoutParams = LinearLayout.LayoutParams(iconPx, iconPx)
        }
        val label = TextView(this).apply {
            text = sc.label
            setTextColor(palette?.text ?: 0xFFFFFFFF.toInt())
            textSize = if (LauncherPrefs.iconSize(this@MainActivity) == "grande") 16f else 14f
            gravity = Gravity.CENTER
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 8 }
        }
        cell.addView(icon)
        cell.addView(label)
        return cell
    }

    private fun launchPackage(pkg: String) {
        val intent = packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            Toast.makeText(this, "App nao abre por aqui: $pkg", Toast.LENGTH_SHORT).show()
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Nao consegui abrir: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openAllApps() {
        // v17: grade propria. O seletor do sistema escondia os
        // apps fechados da central (Musica BT nao aparecia).
        startActivity(Intent(this, AppsActivity::class.java))
    }

    private companion object {
        const val REQ_LOCATION = 42
    }
}
