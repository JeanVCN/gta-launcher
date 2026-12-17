package com.jeanvitor.carlauncher

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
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
import java.io.ByteArrayInputStream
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
    // v8: so existe seta do jogador com posicao REAL. Sem fix,
    // nada de seta roxa no centro padrao de Cianorte (parecia um
    // endereco aleatorio no print da v7).
    private var hasRealFix = false
    private var lastFixAtMs = 0L
    private var gpsStatusText = "Buscando GPS…" 

    private val handler = Handler(Looper.getMainLooper())
    private var locationManager: LocationManager? = null

    private val clockTick = object : Runnable {
        override fun run() {
            updateClock()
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
            val kmh = if (location.hasSpeed())
                Math.round(location.speed * 3.6f) else 0
            tvSpeed.text = kmh.toString()
            tvSpeedHint.text = ""
            findViewById<TextView>(R.id.tvGtaSpeed)?.text = "$kmh km/h"
            val acc = if (location.hasAccuracy())
                " ±${Math.round(location.accuracy)} m" else ""
            setGpsStatus(
                if (location.provider == LocationManager.GPS_PROVIDER)
                    "GPS$acc" else "Localização$acc")
            pushLocationToMap()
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
        OfflineMap.migrateFromV4(this)
        setupGtaDock()
        setupGtaWebView()
        applyPrefs()

        updateClock()
        loadShortcuts()
        startSpeedIfPermitted()
        maybeAskLocationFirstTime()
        // Atualizacao: checagem discreta ao abrir (max. 1x/dia,
        // offline/sem release = silencio). Repo do Jean:
        // github.com/JeanVCN/gta-launcher-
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
        AlertDialog.Builder(this)
            .setTitle("Localização do launcher")
            .setMessage(
                "Para a seta do mapa ficar na sua rua de verdade e o " +
                "velocímetro funcionar, o launcher precisa da sua " +
                "localização (GPS). Sem permissão, o mapa abre em " +
                "Cianorte sem seta nenhuma — nada de posição inventada. " +
                "Dá para mudar depois em ⚙ Configurar → Localização.")
            .setPositiveButton("Permitir") { _, _ -> requestLocationPermission() }
            .setNegativeButton("Agora não") { _, _ ->
                setGpsStatus("Localização negada — ative em Configurar")
                tvSpeedHint.text = "Localização negada — ative em Configurar"
            }
            .show()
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

        // GTA: dock lateral (paisagem) x barra inferior (retrato)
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
        mission.textSize = if (portrait) 16f else 20f
        mission.gravity = Gravity.CENTER
        // Mini mapa circular do ladinho (canto inferior esquerdo,
        // ao lado do dock na paisagem / acima do dock no retrato):
        // a missao comeca depois dele para nunca ficar coberta.
        val minimap = LauncherPrefs.showMinimap(this)
        // Largura = espaco restante apos o mini mapa (MATCH_PARENT
        // com margens): o texto inteiro sempre cabe, sem cortar na
        // direita como acontecia com WRAP_CONTENT centralizado.
        mission.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START
        ).apply {
            bottomMargin = dp(if (portrait) 92 else 18)
            marginStart = dp(when {
                portrait && minimap -> 176
                portrait -> 12
                // dock 112 + respiro 12 + mini mapa 148 + respiro 12
                minimap -> 284
                else -> 120
            })
            marginEnd = dp(12)
        }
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
        gtaWebView?.onResume()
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
            findViewById<TextView>(R.id.tvMission).text = LauncherPrefs.missionText(this)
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
            launchFirstPackage(listOf("com.spotify.music", "com.google.android.apps.youtube.music"))
        }
        findViewById<Button>(R.id.btnDockVideo).setOnClickListener {
            launchFirstPackage(listOf("com.google.android.youtube"))
        }
        findViewById<Button>(R.id.btnDockPhone).setOnClickListener {
            launchFirstPackage(listOf(
                "com.google.android.dialer", "com.android.dialer",
                "com.samsung.android.dialer", "com.whatsapp"))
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
                handler.postDelayed({ pushLocationToMap() }, 600L)
                handler.postDelayed({ pushLocationToMap() }, 1800L)
            }
        }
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
        val sourceId = if (useGoogle) "google:$key" else "pmtiles-v8-mini:$minimap"
        if (loadedMapsKey == sourceId) return
        loadedMapsKey = sourceId
        web.loadDataWithBaseURL(
            if (useGoogle) "https://maps.googleapis.com/" else "https://launcher.local/",
            gtaMapHtml(if (useGoogle) key else "", minimap), "text/html", "UTF-8", null)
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
            "if(window.updatePos){window.updatePos($lat,$lng,$heading);}", null)
    }

    private fun gtaMapHtml(key: String, minimap: Boolean): String {
        if (key.isEmpty()) return gtaOsmHtml(minimap)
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
 // Sem marcador ate chegar posicao real (nada de seta no centro).
 if(window._pending)updatePos(window._pending[0],window._pending[1],window._pending[2]);
}
window.onResizeMap=function(){if(map&&window.google)google.maps.event.trigger(map,'resize');};
window.addEventListener('resize',function(){setTimeout(window.onResizeMap,120);});
window.clearPos=function(){if(marker)marker.setMap(null);};
window.updatePos=function(lat,lng,heading){
 if(!map){window._pending=[lat,lng,heading];return;}
 var pos={lat:lat,lng:lng};
 if(!marker)marker=new google.maps.Marker({map:map,position:pos,icon:arrowIcon(0)});
 marker.setMap(map); marker.setPosition(pos);
 marker.setIcon(arrowIcon(heading>=0?heading:0)); map.panTo(pos);
};
</script></body></html>
""".trimIndent().replace("__KEY__", key)
    }


    private fun gtaOsmHtml(minimap: Boolean): String {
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
  color:#A855F7;font-size:26px;line-height:26px;pointer-events:none;
  text-shadow:0 0 4px #fff,0 0 8px #A855F7;z-index:6}
 @media (orientation:landscape){
  #minimap-wrap{left:124px;bottom:16px;width:148px;height:148px}}
 @media (orientation:portrait){
  #minimap-wrap{left:12px;bottom:92px;width:150px;height:150px}
  .maplibregl-ctrl-bottom-right{bottom:84px}}
 .maplibregl-ctrl-attrib{background:rgba(10,10,16,.75)!important;color:#B8B8CC;font-size:10px}
 .maplibregl-ctrl-attrib a{color:#C9A7FF}
 .player-arrow{color:#A855F7;font-size:34px;line-height:34px;text-align:center;
  text-shadow:0 0 4px #fff,0 0 8px #A855F7}
 #erro{color:#fff;font-family:sans-serif;padding:24px;display:none}
</style></head><body><div id="map"></div>
<div id="minimap-wrap" style="display:none"><div id="minimap"></div><div id="mini-arrow">▲</div><div id="mini-search" style="position:absolute;left:50%;top:50%;transform:translate(-50%,-50%);color:#9AA7B4;font-size:30px;font-family:sans-serif;text-shadow:0 0 4px #000">?</div></div>
<div id="erro"></div><script>
var map=null, marker=null, dest=null, minimap=null, lastPos=null, lastHeading=-1;
var SHOW_MINIMAP=__MINIMAP__;
var SRC='pmtiles://cianorte.pmtiles';
function gtaStyle(withLabels,mini){
 var styleSources={protomaps:{type:'vector',
   tiles:[SRC+'/{z}/{x}/{y}'],minzoom:0,maxzoom:15,
   bounds:[-52.76,-23.80,-52.46,-23.52],
   attribution:'© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors · Protomaps'},
   route:{type:'geojson',data:{type:'FeatureCollection',features:[]}}};
 var layers=[
   {id:'bg',type:'background',paint:{'background-color':'#10101A'}},
   {id:'earth',type:'fill',source:'protomaps','source-layer':'earth',
    paint:{'fill-color':'#171722'}},
   {id:'landuse',type:'fill',source:'protomaps','source-layer':'landuse',
    paint:{'fill-color':['match',['get','kind'],
      ['park','forest','wood','grass','meadow'],'#14231A',
      ['hospital','school','university'],'#1E1E30','#1A1A28'],
     'fill-opacity':0.85}},
   {id:'water',type:'fill',source:'protomaps','source-layer':'water',
    paint:{'fill-color':'#0B2A3A'}},
   {id:'buildings',type:'fill',source:'protomaps','source-layer':'buildings',
    minzoom:13,paint:{'fill-color':mini?'#1C1C2E':'#23233A',
     'fill-opacity':mini?0.35:0.9}},
   {id:'roads-minor',type:'line',source:'protomaps','source-layer':'roads',
    filter:['in',['get','kind'],['literal',['minor_road','path']]],
    layout:{'line-cap':'round','line-join':'round'},
    paint:{'line-color':mini?'#62628A':'#33334D',
     'line-width':mini?['interpolate',['linear'],['zoom'],13,1.6,15,4.5]
       :['interpolate',['linear'],['zoom'],10,0.6,15,3.5]}},
   {id:'roads-major',type:'line',source:'protomaps','source-layer':'roads',
    filter:['==',['get','kind'],'major_road'],
    layout:{'line-cap':'round','line-join':'round'},
    paint:{'line-color':mini?'#9A9AC4':'#4C4C6E',
     'line-width':mini?['interpolate',['linear'],['zoom'],13,2.6,15,8]
       :['interpolate',['linear'],['zoom'],10,1.2,15,7]}},
   {id:'roads-highway',type:'line',source:'protomaps','source-layer':'roads',
    filter:['==',['get','kind'],'highway'],
    layout:{'line-cap':'round','line-join':'round'},
    paint:{'line-color':mini?'#B26BFF':'#7C3AED',
     'line-width':mini?['interpolate',['linear'],['zoom'],13,3.4,15,10]
       :['interpolate',['linear'],['zoom'],10,1.8,15,10]}},
   {id:'boundaries',type:'line',source:'protomaps','source-layer':'boundaries',
    paint:{'line-color':'#3A3A55','line-width':1,'line-dasharray':[3,2]}},
   {id:'route',type:'line',source:'route',
    layout:{'line-cap':'round'},
    paint:{'line-color':'#A855F7','line-width':5,'line-dasharray':[2,1.6]}},
   {id:'waypoint',type:'circle',source:'route',
    filter:['==',['geometry-type'],'Point'],
    paint:{'circle-radius':9,'circle-color':'#A855F7',
     'circle-stroke-color':'#FFFFFF','circle-stroke-width':3}},
  ];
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
 if(pos&&dest){
  feats.push({type:'Feature',geometry:{type:'LineString',coordinates:[pos,dest]}});
  feats.push({type:'Feature',geometry:{type:'Point',coordinates:dest}});
 }
 return {type:'FeatureCollection',features:feats};
}
function initMap(){
 var protocol=new pmtiles.Protocol();
 maplibregl.addProtocol('pmtiles',protocol.tile);
 fetch('https://launcher.local/cianorte.pmtiles')
  .then(function(r){if(!r.ok)throw new Error('pmtiles '+r.status);return r.blob();})
  .then(function(blob){
   var file=new File([blob],'cianorte.pmtiles');
   protocol.add(new pmtiles.PMTiles(new pmtiles.FileSource(file)));
   map=new maplibregl.Map({container:'map',style:gtaStyle(true,false),
    center:[-52.61,-23.66],zoom:14,minZoom:10,maxZoom:17,
    maxBounds:[[-52.85,-23.89],[-52.37,-23.43]],
    attributionControl:{compact:true}});
   var el=document.createElement('div');
   el.className='player-arrow'; el.textContent='▲';
   el.style.display='none'; // sem fix real, sem seta (v8)
   marker=new maplibregl.Marker({element:el,rotationAlignment:'map'})
    .setLngLat([-52.61,-23.66]).addTo(map);
   map.on('load',function(){window.onResizeMap();});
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
    minimap.on('error',function(e){console.log('minimap error: '+(e&&e.error&&e.error.message));});
   }
   if(window._pending)updatePos(window._pending[0],window._pending[1],window._pending[2]);
  })
  .catch(function(e){
   var d=document.getElementById('erro'); d.style.display='block';
   d.textContent='Nao consegui abrir o mapa offline embutido: '+e.message;
  });
}
function syncMinimap(){
 if(!minimap)return;
 // v8: zoom 14,8 (varias ruas/quadras legiveis; 16 era perto
 // demais, so predio apagado). Sem fix: centro de Cianorte,
 // '?' cinza, nenhuma seta fingindo ser o jogador.
 var pos=lastPos||[-52.61,-23.66];
 minimap.jumpTo({center:pos,zoom:14.8,
  bearing:(lastPos&&lastHeading>=0)?lastHeading:0});
 var src=minimap.getSource('route');
 if(src)src.setData(routeData(lastPos));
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
window.clearPos=function(){
 lastPos=null; lastHeading=-1;
 var a=document.getElementById('mini-arrow'); if(a)a.style.display='none';
 var q=document.getElementById('mini-search'); if(q)q.style.display='block';
 if(marker&&marker.getElement())marker.getElement().style.display='none';
 if(map){var src=map.getSource('route');
  if(src)src.setData(routeData(null));}
 syncMinimap();
};
window.updatePos=function(lat,lng,heading){
 lastPos=[lng,lat]; lastHeading=(heading==null?-1:heading);
 if(!map){window._pending=[lat,lng,heading];return;}
 var pos=[lng,lat];
 if(marker.getElement())marker.getElement().style.display='block';
 marker.setLngLat(pos);
 marker.setRotation(lastHeading>=0?lastHeading:0);
 var a=document.getElementById('mini-arrow'); if(a)a.style.display='block';
 var q=document.getElementById('mini-search'); if(q)q.style.display='none';
 // Sem destino real definido, sem waypoint/rota inventados.
 var src=map.getSource('route');
 if(src)src.setData(routeData(pos));
 map.panTo(pos);
 syncMinimap();
};
initMap();
</script></body></html>
""".trimIndent().replace("__MINIMAP__", minimap.toString())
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
                        provider, 1000L, 0f, locationListener,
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
        // Abre a lista completa de apps do sistema como seletor.
        // Em centrais genericas isso costuma mostrar tambem os apps
        // fechados (radio, BT, AV) que nao aparecem como launcher normal.
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Seletor de apps nao disponivel nesta central", Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val REQ_LOCATION = 42
    }
}
