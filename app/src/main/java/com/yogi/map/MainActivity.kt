package com.yogi.map

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration as AndroidConfig
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.ScaleBarOverlay
import org.osmdroid.views.overlay.TilesOverlay
import org.osmdroid.views.overlay.gestures.RotationGestureOverlay
import java.io.File
import java.util.Locale

/**
 * Yogi Map: a full-screen open map with floating round buttons and a rounded sheet
 * (a bottom sheet on phones, a side panel on tablets and in landscape).
 */
class MainActivity : AppCompatActivity(), LocationListener, SensorEventListener {
    lateinit var map: MapView
    val me = MeOverlay()
    lateinit var surveyOverlay: SurveyOverlay
    private lateinit var kmlOverlay: KmlOverlay
    private lateinit var root: FrameLayout
    private lateinit var sheet: LinearLayout
    lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var tabRow: LinearLayout
    private lateinit var credit: TextView
    private lateinit var recBanner: TextView
    private lateinit var compassBtn: TextView
    private lateinit var locBtn: TextView
    private lateinit var searchBar: View
    private lateinit var rightCol: LinearLayout
    private lateinit var zoomCol: LinearLayout
    private lateinit var crosshair: CrosshairView
    private lateinit var lm: LocationManager
    private lateinit var sm: SensorManager

    var loc: Location? = null
    var follow = false
    var headingUp = false
    /** True heading (degrees from true north), NaN without a compass. */
    var heading = Float.NaN
    var magHeading = Float.NaN
    var declination = 0f
    var headingAcc = -1
    var satUsed = 0
    var satView = 0
    var satText = ""
    private var gnssCb: Any? = null
    private var nmeaCb: Any? = null
    var tab = 0
    var sheetState = 1
    private var sheetAnim: ValueAnimator? = null

    /** Refreshes the open panel once a second (live GPS numbers, recording). */
    var live: (() -> Unit)? = null
    /** What Back (and the ‹ button) does in a sub panel. */
    var back: (() -> Unit)? = null
    /** Runs when the current panel is left (e.g. stop measuring). */
    var onLeave: (() -> Unit)? = null
    /** Gets every GPS fix (survey averaging). */
    var gpsHook: ((Location) -> Unit)? = null
    var autoHook: ((Location) -> Unit)? = null
    /** Map taps go here while drawing a survey line or area. */
    var captureTap: ((GeoPoint) -> Unit)? = null
    /** Set while the person is choosing a point on the map. */
    var pickTap: ((Pick) -> Unit)? = null
    private var pickBanner: View? = null
    private var pickSheet = 1
    var capturing = false
    /** Keeps the screen on (following a layout, recording a voice note). */
    var keepOn = false
    /** Name, lat, lon of the compass target. */
    var compassTarget: Triple<String, Double, Double>? = null

    // map layers
    private lateinit var events: MapEventsOverlay
    private lateinit var scale: ScaleBarOverlay
    private lateinit var rotation: RotationGestureOverlay
    private val tileOverlays = LinkedHashMap<String, TilesOverlay>()
    private var labelOverlay: TilesOverlay? = null
    private val trackLines = ArrayList<Overlay>()
    private val pointMarkers = ArrayList<Overlay>()
    private val temp = LinkedHashMap<String, List<Overlay>>()
    private var liveLine: Polyline? = null
    private var liveCount = -1

    // measuring
    var measuring = false
    val measurePts = ArrayList<GeoPoint>()
    var measureChanged: (() -> Unit)? = null

    // activity results
    var pendingBytes: ByteArray = ByteArray(0)
    var photoTarget: ((String) -> Unit)? = null
    var cameraFile: File? = null
    private var pendingKind = 0

    private val h = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() { tick(); h.postDelayed(this, 1000) }
    }

    companion object {
        const val REQ_LOC = 1
        const val REQ_TRACK = 2
        const val REQ_ACT = 3
        const val REQ_MIC = 4
        const val RES_EXPORT = 11
        const val RES_IMPORT = 12
        const val RES_CAMERA = 13
        const val RES_PICK = 14
        const val RES_VIDEO = 15
        const val RES_MEDIA = 16

        const val T_GPS = 0
        const val T_COMPASS = 1
        const val T_SAT = 2
        const val T_SURVEY = 3
        const val T_PLACES = 4
        const val T_TRACKS = 5
        const val T_HEALTH = 6
        const val T_TOOLS = 7
        const val T_SETTINGS = 8
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this); Db.init(this); Survey.init(this); Dem.init(this)
        TrackService.recover()
        lm = getSystemService(LOCATION_SERVICE) as LocationManager
        sm = getSystemService(SENSOR_SERVICE) as SensorManager

        val cfg = Configuration.getInstance()
        cfg.load(this, Store.prefs())
        cfg.userAgentValue = Net.UA
        cfg.osmdroidBasePath = File(filesDir, "osmdroid")
        cfg.osmdroidTileCache = File(filesDir, "osmdroid/tiles")
        val mb = Store.int("cacheMb", 500).toLong()
        cfg.tileFileSystemCacheMaxBytes = mb * 1024 * 1024
        cfg.tileFileSystemCacheTrimBytes = mb * 1024 * 1024 * 8 / 10
        // speed: more parallel tile downloads and disk reads, a bigger in-memory tile cache,
        // and keep saved tiles 30 days before asking the server again (instant maps, less data)
        cfg.tileDownloadThreads = 6.toShort()
        cfg.tileFileSystemThreads = 8.toShort()
        cfg.tileDownloadMaxQueueSize = 80.toShort()
        cfg.tileFileSystemMaxQueueSize = 80.toShort()
        cfg.cacheMapTileCount = 48.toShort()
        cfg.expirationOverrideDuration = 30L * 24 * 3600 * 1000
        cfg.isMapViewHardwareAccelerated = true

        window.statusBarColor = Color.WHITE
        window.navigationBarColor = Color.WHITE
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT >= 26) window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        else if (Build.VERSION.SDK_INT >= 23) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR

        buildUi()
        recoverDraft()
        Videos.next(applicationContext)      // finish videos left from last time
        tab = Store.int("tab3", if (Brand.htr) T_SURVEY else 0).coerceIn(0, T_SETTINGS)
        showTab(tab)
        if (savedInstanceState == null) handleIntent(intent)

        if (!hasLoc()) askLocation()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val b = back
                when {
                    pickTap != null -> cancelPick()
                    b != null -> b()
                    sheetState == 2 && !wide() -> setSheet(1)
                    else -> finish()
                }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onConfigurationChanged(newConfig: AndroidConfig) {
        super.onConfigurationChanged(newConfig)
        layoutChrome()
    }

    /** geo:lat,lon links from other apps. */
    private fun handleIntent(i: Intent?) {
        if (i == null || i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        @Suppress("DEPRECATION")
        val sent: Uri? = if (i.action == Intent.ACTION_SEND) i.getParcelableExtra(Intent.EXTRA_STREAM) else null
        val u = sent ?: i.data ?: return
        if (u.scheme == "content" || u.scheme == "file") { openDataFile(u); return }
        if (u.scheme != "geo") return
        val s = u.schemeSpecificPart ?: return
        var m = Regex("(-?\\d+\\.?\\d*)\\s*,\\s*(-?\\d+\\.?\\d*)").find(s.substringBefore('?'))
        if (m == null || (m.groupValues[1].toDouble() == 0.0 && m.groupValues[2].toDouble() == 0.0))
            m = Regex("q=(-?\\d+\\.?\\d*)\\s*,\\s*(-?\\d+\\.?\\d*)").find(Uri.decode(s))
        if (m != null) {
            val la = m.groupValues[1].toDouble(); val lo = m.groupValues[2].toDouble()
            map.post { goTo(la, lo, 16.0); showPoint(la, lo, "Shared place") }
        } else {
            val q = Uri.decode(s.substringAfter("q=", "")).trim()
            if (q.isNotEmpty()) map.post { searchPanel(q) }
        }
    }

    // ------------------------------------------------------------------ UI shell
    private fun fab(text: String, size: Float = 20f, onClick: () -> Unit): TextView =
        label(text, size, C.TEXT, true).apply {
            gravity = Gravity.CENTER
            background = ripple(Color.WHITE, 26f)
            elevation = dpf(4f)
            setOnClickListener { onClick() }
        }

    /** Phone in landscape, or a tablet: the sheet becomes a side panel. */
    fun wide(): Boolean {
        val c = resources.configuration
        return c.screenWidthDp >= 600 || c.screenWidthDp > c.screenHeightDp
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        root = FrameLayout(this)
        root.setBackgroundColor(C.BG)

        map = MapView(this)
        map.setMultiTouchControls(true)
        map.isTilesScaledToDpi = true
        map.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        map.setMinZoomLevel(2.0)
        map.controller.setZoom(Store.dbl("zoom", 12.0))
        map.controller.setCenter(GeoPoint(Store.dbl("lat", 27.7172), Store.dbl("lon", 85.3240)))
        map.mapOrientation = Store.dbl("rot", 0.0).toFloat()
        map.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_MOVE && (follow || headingUp)) { follow = false; headingUp = false; drawLocBtn() }
            false
        }
        root.addView(map, FrameLayout.LayoutParams(MATCH, MATCH))

        events = MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean { onMapTap(p, false); return true }
            override fun longPressHelper(p: GeoPoint): Boolean { onMapTap(p, true); return true }
        })
        scale = ScaleBarOverlay(map).apply {
            setCentred(false)
            setUnitsOfMeasure(ScaleBarOverlay.UnitsOfMeasure.metric)
        }
        rotation = RotationGestureOverlay(map).apply { isEnabled = Store.bool("rotate", true) }
        surveyOverlay = SurveyOverlay(this)
        kmlOverlay = KmlOverlay(this)
        KmlLayers.init(this)
        for (o in Styles.overlays) if (overlayOn(o.id)) tileOverlays[o.id] = makeTiles(o.source, o.id == "relief")
        refreshPoints(false)

        crosshair = CrosshairView(this).apply { visibility = View.GONE }
        root.addView(crosshair, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))

        // search bar
        searchBar = hbox().apply {
            background = ripple(Color.WHITE, 26f)
            elevation = dpf(5f)
            setPadding(dp(18), 0, dp(18), 0)
            addView(label("🔍  Search places or coordinates", 17f, C.SUB).apply { isSingleLine = true })
            setOnClickListener { searchPanel("") }
        }
        root.addView(searchBar)

        recBanner = label("", 15f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = ripple(C.RED, 18f)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            visibility = View.GONE
            elevation = dpf(5f)
            setOnClickListener { showTab(T_TRACKS) }
        }
        root.addView(recBanner)

        // right column: layers, compass, my location
        rightCol = vbox()
        rightCol.addView(fab("🗺") { layersPanel() }, LinearLayout.LayoutParams(dp(52), dp(52)).also { it.bottomMargin = dp(10) })
        compassBtn = fab("⬆N", 13f) {
            headingUp = false
            map.mapOrientation = 0f
            map.invalidate()
            drawLocBtn()
        }.apply { setTextColor(C.RED) }
        compassBtn.setOnLongClickListener { showTab(T_COMPASS); true }
        rightCol.addView(compassBtn, LinearLayout.LayoutParams(dp(52), dp(52)).also { it.bottomMargin = dp(10) })
        locBtn = fab("➢") { myLocation() }
        rightCol.addView(locBtn, LinearLayout.LayoutParams(dp(52), dp(52)).also { it.bottomMargin = dp(10) })
        // save a point of the open project where I stand
        rightCol.addView(fab("📍+", 16f) { quickPoint() }.apply { background = ripple(C.ACCENT, 26f); setTextColor(Color.WHITE) }, LinearLayout.LayoutParams(dp(52), dp(52)))
        root.addView(rightCol)

        // zoom
        zoomCol = vbox()
        zoomCol.addView(fab("＋", 22f) { map.controller.zoomIn() }, LinearLayout.LayoutParams(dp(52), dp(52)).also { it.bottomMargin = dp(10) })
        zoomCol.addView(fab("－", 22f) { map.controller.zoomOut() }, LinearLayout.LayoutParams(dp(52), dp(52)))
        root.addView(zoomCol)

        credit = label("", 10f, 0xFF333333.toInt()).apply {
            setBackgroundColor(0xB3FFFFFF.toInt())
            setPadding(dp(6), dp(2), dp(6), dp(2))
            maxLines = 2
        }
        root.addView(credit)

        // the sheet
        sheet = vbox().apply { elevation = dpf(12f) }
        val header = vbox().apply { setPadding(0, dp(8), 0, dp(4)) }
        header.addView(View(this).apply { background = rounded(0xFFC7C7CC.toInt(), dpf(3f)) },
            LinearLayout.LayoutParams(dp(40), dp(5)).also { it.gravity = Gravity.CENTER_HORIZONTAL; it.bottomMargin = dp(8) })
        tabRow = hbox().apply { setPadding(dp(12), 0, dp(12), 0) }
        header.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabRow) })
        sheet.addView(header)
        var downY = 0f; var downH = 0; var moved = false
        header.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = e.rawY; downH = sheet.height; moved = false; sheetAnim?.cancel() }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - downY
                    if (Math.abs(dy) > dp(8)) moved = true
                    if (moved && !wide()) sheetHeight((downH - dy).toInt().coerceIn(dp(120), (root.height * 0.92).toInt()))
                }
                MotionEvent.ACTION_UP -> {
                    if (wide()) setSheet(if (sheetState == 0) 2 else 0)
                    else if (!moved) setSheet(if (sheetState >= 2) 0 else sheetState + 1)
                    else {
                        val hh = sheet.height.toFloat() / root.height
                        setSheet(if (hh < 0.33f) 0 else if (hh < 0.7f) 1 else 2)
                    }
                }
            }
            true
        }
        scroll = ScrollView(this)
        body = vbox().apply { setPadding(0, dp(4), 0, dp(24)) }
        scroll.addView(body)
        sheet.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(sheet)
        setContentView(root)
        // when the keyboard opens or closes the screen height changes: refit the panel so the
        // text box being typed in stays visible above the keyboard
        root.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (oldBottom != 0 && bottom - top != oldBottom - oldTop) root.post { setSheet(sheetState, animate = false) }
        }

        applyStyle(styleIndex())
        rebuildOverlays()
        layoutChrome()
        refreshTracks()
        // opened KML/KMZ files are read again in the background
        val saved = ArrayList(KmlLayers.list)
        if (saved.isNotEmpty()) bg { for (k in saved) KmlLayers.load(k); ui { rebuildOverlays() } }
        drawCredit()
    }

    /** Places the floating parts for a phone (bottom sheet) or a wide screen (side panel). */
    private fun layoutChrome() {
        val w = wide()
        val sw = if (w) dp(minOf(420, (resources.configuration.screenWidthDp * 0.45).toInt())) else MATCH
        searchBar.layoutParams = FrameLayout.LayoutParams(sw, dp(52), Gravity.TOP or Gravity.START).also { it.setMargins(dp(12), dp(12), if (w) 0 else dp(12), 0) }
        rightCol.layoutParams = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).also { it.setMargins(0, if (w) dp(12) else dp(76), dp(12), 0) }
        zoomCol.layoutParams = if (w) FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).also { it.setMargins(0, 0, dp(12), dp(28)) }
            else FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START).also { it.setMargins(dp(12), dp(76), 0, 0) }
        recBanner.layoutParams = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).also { it.topMargin = if (w) dp(14) else dp(72) }
        credit.layoutParams = if (w) FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).also { it.rightMargin = dp(76) }
            else FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START)
        if (w) {
            sheet.background = rounded(C.BG, dpf(22f))
            sheet.layoutParams = FrameLayout.LayoutParams(sw, dp(300), Gravity.TOP or Gravity.START).also { it.setMargins(dp(12), dp(72), 0, dp(12)) }
            scale.setScaleBarOffset(sw + dp(24), dp(20))
        } else {
            sheet.background = rounded(C.BG, dpf(22f)).apply {
                setCornerRadii(floatArrayOf(dpf(22f), dpf(22f), dpf(22f), dpf(22f), 0f, 0f, 0f, 0f))
            }
            sheet.layoutParams = FrameLayout.LayoutParams(MATCH, dp(300), Gravity.BOTTOM)
            scale.setScaleBarOffset(dp(76), dp(84))
        }
        root.requestLayout()
        root.post { setSheet(if (w && sheetState == 1) 2 else Store.int("sheet", 1), animate = false) }
    }

    private val tabNames = listOf("📍 GPS", "🧭 Compass", "🛰 Satellite", "📐 Project", "⭐ Places", "🥾 Tracks", "❤ Health", "🛠 Tools", "⚙")

    private fun drawTabs() {
        tabRow.removeAllViews()
        tabNames.forEachIndexed { i, s -> if (!(Brand.htr && i == T_HEALTH)) tabRow.addView(chip(s, i == tab && back == null) { showTab(i) }) }
    }

    fun showTab(i0: Int) {
        val i = if (Brand.htr && i0 == T_HEALTH) T_SURVEY else i0
        tab = i
        Store.setInt("tab3", i)
        when (i) {
            T_GPS -> gpsPanel()
            T_COMPASS -> compassPanel()
            T_SAT -> satellitePanel()
            T_SURVEY -> surveyPanel()
            T_PLACES -> placesPanel()
            T_TRACKS -> tracksPanel()
            T_HEALTH -> healthPanel()
            T_TOOLS -> toolsPanel()
            else -> settingsPanel()
        }
    }

    /** Clears the sheet and builds a new panel in it. */
    fun panel(title: String?, sub: Boolean = false, build: (LinearLayout) -> Unit) {
        onLeave?.invoke(); onLeave = null
        live = null
        back = if (sub) ({ showTab(tab) }) else null
        drawTabs()
        body.removeAllViews()
        if (title != null) {
            val r = hbox().apply { setPadding(dp(14), dp(6), dp(10), dp(4)) }
            if (sub) r.addView(label("‹", 30f, C.ACCENT, true).apply {
                setPadding(0, 0, dp(12), dp(4)); setOnClickListener { back?.invoke() }
            })
            r.addView(label(title, 22f, C.TEXT, true).lin(0, WRAP, 1f))
            if (sub) r.addView(label("✕", 18f, C.SUB, true).apply {
                gravity = Gravity.CENTER; background = ripple(C.CARD2, 17f)
                setOnClickListener { back?.invoke() }
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
            body.addView(r)
        }
        build(body)
        scroll.scrollTo(0, 0)
    }

    fun sheetHeight(px: Int) {
        sheet.layoutParams.height = px
        sheet.requestLayout()
        if (!wide()) {
            (credit.layoutParams as FrameLayout.LayoutParams).bottomMargin = px
            credit.requestLayout()
        }
    }

    fun setSheet(state: Int, animate: Boolean = true) {
        sheetState = state.coerceIn(0, 2)
        Store.setInt("sheet", sheetState)
        val hh = root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val keyboard = isKeyboardUp()
        val target = (if (wide()) { if (sheetState == 0 && !keyboard) dp(118) else hh - dp(84) }
            else if (keyboard) hh - dp(8)   // typing: use all the room above the keyboard
            else when (sheetState) { 0 -> dp(150); 1 -> (hh * 0.46).toInt(); else -> (hh * 0.9).toInt() }).coerceAtMost(hh - dp(4))
        sheetAnim?.cancel()
        val from = sheet.layoutParams.height
        if (!animate || from <= 0 || from == target) { sheetHeight(target); return }
        sheetAnim = ValueAnimator.ofInt(from, target).apply {
            duration = 220
            addUpdateListener { sheetHeight(it.animatedValue as Int) }
            start()
        }
    }

    /** True while the on-screen keyboard takes part of the screen. */
    private fun isKeyboardUp(): Boolean {
        val r = android.graphics.Rect()
        root.getWindowVisibleDisplayFrame(r)
        val full = root.rootView.height
        return full > 0 && full - r.bottom > full * 0.15
    }

    /** Make sure the sheet is open enough to read. */
    fun openSheet() { if (sheetState == 0) setSheet(if (wide()) 2 else 1) }

    fun showCrosshair(on: Boolean) { crosshair.visibility = if (on) View.VISIBLE else View.GONE }

    // ------------------------------------------------------------------ map layers
    /** The chosen base map, remembered by name so the person's own layers keep their place. */
    fun styleIndex(): Int {
        val all = Styles.all
        val byName = all.indexOfFirst { it.title == Store.str("styleName") }
        return if (byName >= 0) byName else 0
    }

    fun applyStyle(i: Int) {
        val all = Styles.all
        val idx = i.coerceIn(0, all.size - 1)
        val s = all[idx]
        Store.setStr("styleName", s.title)
        map.setTileSource(s.source)
        map.setMaxZoomLevel(maxOf(s.source.maximumZoomLevel.toDouble(), 19.0))
        labelOverlay?.onDetach(map)
        labelOverlay = s.labels?.let { makeTiles(it, false) }
        rebuildOverlays()
        drawCredit()
    }

    // ---- satellite overlay (Satellite tab): one layer on top of the base map
    private var satOverlay: TilesOverlay? = null
    private var satCredit = ""

    fun setSatLayer(src: UrlTiles?, credit: String, alpha: Float = 1f) {
        satOverlay?.onDetach(map)
        satOverlay = src?.let { makeTiles(it, false, alpha) }
        satCredit = if (src == null) "" else credit
        rebuildOverlays(); drawCredit()
    }

    fun hasSatLayer() = satOverlay != null

    private fun makeTiles(src: UrlTiles, faint: Boolean, alpha: Float = 1f): TilesOverlay {
        val tp = MapTileProviderBasic(applicationContext, src)
        val a = if (faint) 0.35f else alpha
        return TilesOverlay(tp, this).apply {
            setLoadingBackgroundColor(Color.TRANSPARENT)
            setLoadingLineColor(Color.TRANSPARENT)
            if (a < 0.99f) setColorFilter(ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, a, 0f))))
        }
    }

    fun overlayOn(id: String) = Store.bool(if (id == "trails") "trails" else "ov_$id", false)

    fun setOverlay(id: String, on: Boolean) {
        Store.setBool(if (id == "trails") "trails" else "ov_$id", on)
        val o = Styles.overlays.first { it.id == id }
        if (on && !tileOverlays.containsKey(id)) tileOverlays[id] = makeTiles(o.source, id == "relief")
        if (!on) tileOverlays.remove(id)?.onDetach(map)
        rebuildOverlays(); drawCredit()
    }

    private fun drawCredit() {
        if (!::credit.isInitialized) return
        var s = Styles.all[styleIndex()].credit
        if (satCredit.isNotBlank()) s += " · " + satCredit
        for (o in Styles.overlays) if (tileOverlays.containsKey(o.id)) s += " · " + o.credit
        credit.text = s
    }

    fun rebuildOverlays() {
        val o = map.overlays
        o.clear()
        o.add(events)
        satOverlay?.let { o.add(it) }
        o.addAll(tileOverlays.values)
        labelOverlay?.let { o.add(it) }
        temp["analysis"]?.let { o.addAll(it) }
        for (k in KmlLayers.list) if (k.shown) o.addAll(k.pictures)
        o.add(kmlOverlay)
        o.addAll(trackLines)
        liveLine?.let { o.add(it) }
        temp["route"]?.let { o.addAll(it) }
        temp["measure"]?.let { o.addAll(it) }
        temp["layout"]?.let { o.addAll(it) }
        o.add(surveyOverlay)
        o.addAll(pointMarkers)
        temp["hazards"]?.let { o.addAll(it) }
        temp["iss"]?.let { o.addAll(it) }
        temp["search"]?.let { o.addAll(it) }
        temp["pin"]?.let { o.addAll(it) }
        o.add(me)
        o.add(scale)
        o.add(rotation)
        map.invalidate()
    }

    fun setTemp(key: String, items: List<Overlay>?) {
        if (items == null || items.isEmpty()) temp.remove(key) else temp[key] = items
        rebuildOverlays()
    }

    fun hasTemp(key: String) = temp.containsKey(key)

    fun marker(lat: Double, lon: Double, icon: android.graphics.drawable.Drawable, bottom: Boolean = true, title: String = "", onTap: () -> Unit): Marker {
        val m = Marker(map)
        m.position = GeoPoint(lat, lon)
        m.icon = icon
        m.title = title
        m.setAnchor(Marker.ANCHOR_CENTER, if (bottom) Marker.ANCHOR_BOTTOM else Marker.ANCHOR_CENTER)
        m.setInfoWindow(null)
        m.setOnMarkerClickListener { mk, _ -> val pk = pickTap; if (pk != null) pk(Pick("📍 " + mk.title.ifBlank { "Point" }, mk.position.latitude, mk.position.longitude, Double.NaN)) else onTap(); true }
        return m
    }

    fun line(pts: List<GeoPoint>, color: Int, widthDp: Float = 5f): Polyline {
        val l = Polyline()
        l.setPoints(pts)
        l.outlinePaint.color = color
        l.outlinePaint.strokeWidth = dpf(widthDp)
        l.outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
        l.outlinePaint.strokeJoin = android.graphics.Paint.Join.ROUND
        return l
    }

    fun refreshPoints(rebuild: Boolean = true) {
        pointMarkers.clear()
        if (Store.bool("showPts", true)) for (p in Db.points) {
            pointMarkers.add(marker(p.lat, p.lon, Pins.pin(this, Cat.color(p.cat)), title = p.name) { showPoint(p.lat, p.lon, p.name, p) })
        }
        if (rebuild) rebuildOverlays()
    }

    val kindColors = intArrayOf(0xFFFF2D55.toInt(), 0xFFFF9500.toInt(), 0xFFAF52DE.toInt(), 0xFF34C759.toInt(), 0xFF5856D6.toInt())

    private var trackGen = 0

    /** Reads shown tracks in the background, then draws them (keeps start-up and the UI smooth). */
    fun refreshTracks(@Suppress("UNUSED_PARAMETER") rebuild: Boolean = true) {
        val gen = ++trackGen
        val shown = Db.tracks.filter { it.shown }
        bg {
            val loaded = shown.map { t -> t to Db.trackPoints(t.id).map { GeoPoint(it.lat, it.lon) } }
            ui {
                if (gen != trackGen) return@ui
                trackLines.clear()
                for ((t, pts) in loaded) if (pts.size > 1) {
                    val l = line(pts, kindColors[t.kind.coerceIn(0, 4)], 4.5f)
                    l.setOnClickListener { _, _, _ -> trackDetail(t); true }
                    trackLines.add(l)
                }
                rebuildOverlays()
            }
        }
    }

    fun goTo(lat: Double, lon: Double, zoom: Double? = null) {
        follow = false; headingUp = false; drawLocBtn()
        map.controller.animateTo(GeoPoint(lat, lon), zoom ?: maxOf(map.zoomLevelDouble, 15.0), 600L)
    }

    fun zoomTo(pts: List<GeoPoint>) {
        if (pts.isEmpty()) return
        if (pts.size == 1) { goTo(pts[0].latitude, pts[0].longitude, maxOf(map.zoomLevelDouble, 17.0)); return }
        follow = false; headingUp = false; drawLocBtn()
        val bb = BoundingBox.fromGeoPointsSafe(pts)
        map.post { map.zoomToBoundingBox(bb.increaseByScale(1.3f), true, dp(40)) }
    }

    /** Lets the person tap a point on the map; tapping a saved point or a drawing snaps to it. */
    fun pickOnMap(what: String, done: (Pick) -> Unit) {
        cancelPick()
        pickSheet = sheetState
        setSheet(0)
        val bar = label("👆 Tap $what on the map      ✕", 17f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = ripple(C.ACCENT, 20f)
            elevation = dpf(8f)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setOnClickListener { cancelPick() }
        }
        root.addView(bar, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).also { it.topMargin = if (wide()) dp(14) else dp(72); it.leftMargin = dp(12); it.rightMargin = dp(12) })
        pickBanner = bar
        pickTap = { p ->
            cancelPick()
            setTemp("pin", listOf(marker(p.lat, p.lon, Pins.pin(this, C.ACCENT)) {}))
            done(p)
        }
    }

    fun cancelPick() {
        if (pickTap == null) return
        pickTap = null
        pickBanner?.let { root.removeView(it) }; pickBanner = null
        setSheet(maxOf(pickSheet, 1))
    }

    private fun onMapTap(p: GeoPoint, long: Boolean) {
        pickTap?.let { it(Pick("👆 Point on map", p.latitude, p.longitude, Double.NaN)); return }
        captureTap?.let { it(p); return }
        if (measuring) { measurePts.add(p); measureChanged?.invoke(); return }
        if (!long && hasTemp("pin")) { setTemp("pin", null); showTab(tab); return }
        showPoint(p.latitude, p.longitude, if (long) "Dropped pin" else "Point on map")
    }

    // ------------------------------------------------------------------ location
    fun hasLoc() = Build.VERSION.SDK_INT < 23 ||
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun askLocation() {
        if (Build.VERSION.SDK_INT >= 23) requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOC)
    }

    /** Tap: go to me and follow · again: map turns with me (heading up) · again: free map. */
    private fun myLocation() {
        if (!hasLoc()) { askLocation(); return }
        val l = loc
        when {
            !follow -> { follow = true; headingUp = false }
            !headingUp && !heading.isNaN() -> { headingUp = true; toast("Map turns with you") }
            else -> { follow = false; headingUp = false; map.mapOrientation = 0f }
        }
        drawLocBtn()
        if (l == null) { toast("Waiting for GPS… go near a window or outside"); return }
        if (follow) map.controller.animateTo(GeoPoint(l.latitude, l.longitude), maxOf(map.zoomLevelDouble, 16.0), 600L)
        map.invalidate()
    }

    private fun drawLocBtn() {
        if (!::locBtn.isInitialized) return
        locBtn.setTextColor(if (follow) C.ACCENT else C.TEXT)
        locBtn.text = if (headingUp) "🧭" else if (follow) "➤" else "➢"
    }

    @SuppressLint("MissingPermission")
    private fun startLocation() {
        if (!hasLoc()) return
        try { lm.removeUpdates(this) } catch (_: Exception) {}
        var best: Location? = null
        for (prov in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                if (lm.isProviderEnabled(prov)) lm.requestLocationUpdates(prov, if (prov == LocationManager.GPS_PROVIDER) 1000L else 5000L, 0f, this, Looper.getMainLooper())
                val l = lm.getLastKnownLocation(prov)
                if (l != null && (best == null || l.time > best.time)) best = l
            } catch (_: Exception) {}
        }
        if (loc == null && best != null) onLocationChanged(best)
        if (Build.VERSION.SDK_INT >= 24 && gnssCb == null) {
            try {
                val cb = object : GnssStatus.Callback() {
                    override fun onSatelliteStatusChanged(status: GnssStatus) {
                        val names = arrayOf("Other", "GPS", "SBAS", "GLONASS", "QZSS", "BeiDou", "Galileo", "NavIC")
                        val count = IntArray(names.size)
                        var used = 0
                        for (i in 0 until status.satelliteCount) {
                            if (status.usedInFix(i)) used++
                            count[status.getConstellationType(i).coerceIn(0, names.size - 1)]++
                        }
                        satUsed = used; satView = status.satelliteCount
                        satText = names.indices.filter { count[it] > 0 }.joinToString(" · ") { "${names[it]} ${count[it]}" }
                    }
                }
                lm.registerGnssStatusCallback(cb, Handler(Looper.getMainLooper()))
                gnssCb = cb
                // the GPS chip's own sea-level correction
                val nm = android.location.OnNmeaMessageListener { msg, _ -> try { Fix.nmea(msg) } catch (_: Exception) {} }
                lm.addNmeaListener(nm, Handler(Looper.getMainLooper()))
                nmeaCb = nm
            } catch (_: Exception) {}
        }
    }

    private fun stopLocation() {
        try { lm.removeUpdates(this) } catch (_: Exception) {}
        if (Build.VERSION.SDK_INT >= 24) (gnssCb as? GnssStatus.Callback)?.let { try { lm.unregisterGnssStatusCallback(it) } catch (_: Exception) {} }
        if (Build.VERSION.SDK_INT >= 24) (nmeaCb as? android.location.OnNmeaMessageListener)?.let { try { lm.removeNmeaListener(it) } catch (_: Exception) {} }
        gnssCb = null; nmeaCb = null
    }

    override fun onLocationChanged(l: Location) {
        val isGps = l.provider == LocationManager.GPS_PROVIDER
        if (isGps) try { gpsHook?.invoke(l) } catch (_: Exception) {}
        val cur = loc
        val better = cur == null || isGps || l.time - cur.time > 15_000 || (l.hasAccuracy() && l.accuracy <= cur.accuracy)
        if (!better) return
        val first = cur == null
        loc = l
        me.lat = l.latitude; me.lon = l.longitude; me.accuracy = if (l.hasAccuracy()) l.accuracy else 0f
        declination = GeomagneticField(l.latitude.toFloat(), l.longitude.toFloat(), l.altitude.toFloat(), System.currentTimeMillis()).declination
        if (follow || (first && !Store.bool("moved", false))) {
            map.controller.animateTo(GeoPoint(l.latitude, l.longitude), if (first) maxOf(map.zoomLevelDouble, 15.0) else map.zoomLevelDouble, 500L)
            if (first) Store.setBool("moved", true)
        }
        map.invalidate()
    }

    @Deprecated("old API") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) { startLocation() }
    override fun onProviderDisabled(provider: String) {}

    // ------------------------------------------------------------------ sensors
    private val rm = FloatArray(9)
    private val ori = FloatArray(3)
    private var lastHeadDraw = 0L
    private var lastHeadDrawn = 0f

    private fun startSensors() {
        sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        if (stepsAllowed()) sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    fun stepsAllowed() = Build.VERSION.SDK_INT < 29 ||
        checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    fun hasStepSensor() = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null
    fun hasCompass() = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null

    fun askSteps() {
        if (Build.VERSION.SDK_INT >= 29) requestPermissions(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION), REQ_ACT)
    }

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_STEP_COUNTER -> Health.onStepCounter(e.values[0].toLong())
            Sensor.TYPE_ROTATION_VECTOR -> {
                headingAcc = e.accuracy
                val v = if (e.values.size > 4) e.values.copyOf(4) else e.values
                SensorManager.getRotationMatrixFromVector(rm, v)
                SensorManager.getOrientation(rm, ori)
                @Suppress("DEPRECATION")
                val rot = windowManager.defaultDisplay.rotation
                var az = Math.toDegrees(ori[0].toDouble()).toFloat() + rot * 90f
                az = (az % 360 + 360) % 360
                magHeading = if (magHeading.isNaN()) az else {
                    var d = az - magHeading
                    if (d > 180) d -= 360; if (d < -180) d += 360
                    ((magHeading + d * 0.2f) % 360 + 360) % 360
                }
                heading = ((magHeading + declination) % 360 + 360) % 360
                me.heading = heading
                val now = System.currentTimeMillis()
                val turned = Math.abs(((heading - lastHeadDrawn + 540) % 360) - 180) > 1.5f
                if (now - lastHeadDraw > 120 && (turned || headingUp)) {
                    lastHeadDraw = now
                    lastHeadDrawn = heading
                    if (headingUp) { map.mapOrientation = -heading; compassBtn.rotation = -heading }
                    if (!me.lat.isNaN() || headingUp) map.invalidate()
                    compassLive?.invoke()
                }
            }
        }
    }

    /** Updates the compass panel ~8 times a second. */
    var compassLive: (() -> Unit)? = null

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_ROTATION_VECTOR) headingAcc = accuracy
    }

    // ------------------------------------------------------------------ lifecycle
    override fun onResume() {
        super.onResume()
        map.onResume()
        startLocation()
        startSensors()
        h.post(ticker)
    }

    override fun onPause() {
        Voice.stop()                         // Android mutes the microphone in the background
        Health.flush()
        h.removeCallbacks(ticker)
        stopLocation()
        sm.unregisterListener(this)
        val c = map.mapCenter
        Store.setDbl("lat", c.latitude); Store.setDbl("lon", c.longitude)
        Store.setDbl("zoom", map.zoomLevelDouble); Store.setDbl("rot", if (headingUp) 0.0 else map.mapOrientation.toDouble())
        map.onPause()
        super.onPause()
    }

    private fun tick() {
        if (!headingUp) compassBtn.rotation = map.mapOrientation
        val rec = TrackService.running
        if (rec) {
            recBanner.visibility = View.VISIBLE
            recBanner.text = (if (TrackService.paused) "⏸ " else "● ") + distText(TrackService.dist) + " · " + durText(TrackService.elapsed())
            val n = TrackService.pts.size
            if (n != liveCount) {
                liveCount = n
                val g = TrackService.pts.map { GeoPoint(it.lat, it.lon) }
                val ll = liveLine
                if (ll == null) { liveLine = line(g, C.RED, 5f); rebuildOverlays() } else { ll.setPoints(g); map.invalidate() }
            }
            if (Store.bool("screenOn", false)) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            recBanner.visibility = View.GONE
            if (liveLine != null) { liveLine = null; liveCount = -1; refreshTracks() }
            if (!capturing && !keepOn && gpsHook == null) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        try { live?.invoke() } catch (_: Exception) {}
    }

    // ------------------------------------------------------------------ tracking start
    fun startRecording(kind: Int) {
        pendingKind = kind
        val need = ArrayList<String>()
        if (!hasLoc()) { need.add(Manifest.permission.ACCESS_FINE_LOCATION); need.add(Manifest.permission.ACCESS_COARSE_LOCATION) }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS)
        if (!Brand.htr && Build.VERSION.SDK_INT >= 29 && !stepsAllowed() && hasStepSensor()) need.add(Manifest.permission.ACTIVITY_RECOGNITION)
        if (Build.VERSION.SDK_INT >= 23 && (!hasLoc() || (need.isNotEmpty() && !Store.bool("askedTrack", false)))) {
            Store.setBool("askedTrack", true)
            requestPermissions(need.toTypedArray(), REQ_TRACK)
            return
        }
        doStart()
    }

    private fun doStart() {
        if (!hasLoc()) { toast("Location permission is needed to record a route"); return }
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) toast("Please turn on Location (GPS) in quick settings")
        TrackService.start(this, pendingKind)
        follow = true; drawLocBtn()
        liveCount = -1
        tracksPanel()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQ_LOC -> { startLocation(); if (back == null) showTab(tab) }
            REQ_TRACK -> { startLocation(); startSensors(); doStart() }
            REQ_ACT -> { startSensors(); if (back == null) showTab(tab) }
            REQ_MIC -> toast(if (canRecord()) "Now tap 🎤 again" else "Voice notes need the microphone permission")
        }
    }

    // ------------------------------------------------------------------ files
    fun exportFile(name: String, mime: String, content: String) = exportBytes(name, mime, content.toByteArray())

    /** Makes a file in the background, then saves it where the person chooses, or sends it with another app. */
    fun exportTo(name: String, mime: String, share: Boolean, write: (java.io.OutputStream) -> Unit) {
        toast("Preparing $name…")
        bg {
            val dir = File(cacheDir, "share"); dir.mkdirs()
            dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 3_600_000) it.delete() }
            val f = File(dir, name)
            var err = ""
            try { f.outputStream().buffered().use { write(it) } } catch (e: Throwable) { err = e.message ?: e.javaClass.simpleName }
            val why = err
            ui {
                if (why.isNotEmpty()) { toast("Could not export: $why"); return@ui }
                fun send() = try {
                    val uri = androidx.core.content.FileProvider.getUriForFile(this, Brand.auth, f)
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Send $name"))
                } catch (e: Exception) { toast("Could not send: ${e.message}") }
                if (share) { send(); return@ui }
                Store.setStr("expFile", f.path)
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name), RES_EXPORT)
                } catch (_: Exception) { Store.setStr("expFile", ""); send() }
            }
        }
    }

    fun exportBytes(name: String, mime: String, bytes: ByteArray) {
        Store.setStr("expFile", "")
        pendingBytes = bytes
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name), RES_EXPORT)
        } catch (_: Exception) { shareBytes(name, mime, bytes) }
    }

    fun shareFile(name: String, mime: String, content: String) = shareBytes(name, mime, content.toByteArray())

    fun shareBytes(name: String, mime: String, bytes: ByteArray) {
        try {
            val dir = File(cacheDir, "share"); dir.mkdirs()
            val f = File(dir, name.replace(Regex("[^A-Za-z0-9._ -]"), "_"))
            f.writeBytes(bytes)
            val uri = androidx.core.content.FileProvider.getUriForFile(this, Brand.auth, f)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share $name"))
        } catch (e: Exception) { toast("Could not share: ${e.message}") }
    }

    /** What the next picked file is for: "data" (GPX/KML/CSV) or "layers" (QGIS XYZ connections). */
    var importKind = "data"

    fun importFile(kind: String = "data") {
        importKind = kind
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), RES_IMPORT)
        } catch (_: Exception) {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), RES_IMPORT)
            } catch (_: Exception) { toast("No file picker on this phone") }
        }
    }

    fun takePhoto(id: Long, done: (String) -> Unit) {
        try {
            val f = Db.photoFile("${id}_${System.currentTimeMillis()}.jpg")
            cameraFile = f
            photoTarget = done
            val uri = androidx.core.content.FileProvider.getUriForFile(this, Brand.auth, f)
            val i = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            @Suppress("DEPRECATION")
            startActivityForResult(i, RES_CAMERA)
        } catch (_: Exception) { toast("No camera app found") }
    }

    private fun canRecord() = Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** True when voice notes may be recorded; otherwise asks. */
    fun askMic(): Boolean {
        if (canRecord()) return true
        if (Build.VERSION.SDK_INT >= 23) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
        return false
    }

    /** Records a video with the phone's camera app. */
    fun takeVideo(id: Long, done: (String) -> Unit) {
        try {
            val f = Db.photoFile("${id}_${System.currentTimeMillis()}.mp4")
            cameraFile = f
            photoTarget = done
            val uri = androidx.core.content.FileProvider.getUriForFile(this, Brand.auth, f)
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
                .putExtra(android.provider.MediaStore.EXTRA_VIDEO_QUALITY, 1)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION), RES_VIDEO)
        } catch (_: Exception) { toast("No camera app found") }
    }

    /** Picks a photo or a video that is already on the phone. */
    fun pickMedia(id: Long, done: (String) -> Unit) {
        try {
            cameraFile = Db.photoFile("${id}_${System.currentTimeMillis()}")     // the ending is added when the kind is known
            photoTarget = done
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*")), RES_MEDIA)
        } catch (_: Exception) { toast("No gallery app found") }
    }

    /** Copies a picked or recorded file in, then hands it over. */
    private fun takeIn(u: Uri, f: File) {
        val done = photoTarget
        toast("Copying…")
        bg {
            try { contentResolver.openInputStream(u)?.use { inp -> f.outputStream().use { inp.copyTo(it) } }; Photos.added(this, f) } catch (_: Exception) {}
            ui { if (f.length() > 0) done?.invoke(f.name) else { f.delete(); toast("Could not read that file") } }
        }
    }

    fun pickPhoto(id: Long, done: (String) -> Unit) {
        try {
            cameraFile = Db.photoFile("${id}_${System.currentTimeMillis()}.jpg")
            photoTarget = done
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), RES_PICK)
        } catch (_: Exception) { toast("No gallery app found") }
    }

    @Deprecated("old API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            RES_EXPORT -> {
                val u = data?.data ?: return
                val big = Store.str("expFile")
                if (big.isNotEmpty()) {          // written to a file first (project exports)
                    Store.setStr("expFile", "")
                    bg {
                        val err = try { contentResolver.openOutputStream(u, "wt")!!.use { o -> File(big).inputStream().use { it.copyTo(o) } }; null } catch (e: Exception) { e.message ?: "unknown error" }
                        ui { toast(if (err == null) "Saved" else "Could not save: $err") }
                    }
                    return
                }
                try {
                    contentResolver.openOutputStream(u, "wt")?.use { it.write(pendingBytes) }
                    toast("Saved")
                } catch (e: Exception) { toast("Could not save: ${e.message}") }
                pendingBytes = ByteArray(0)
            }
            RES_IMPORT -> openDataFile(data?.data ?: return, importKind == "layers")
            RES_CAMERA -> {
                val f = cameraFile ?: return
                bg { Photos.shrink(f); ui { if (f.exists() && f.length() > 0) photoTarget?.invoke(f.name) } }
            }
            RES_VIDEO -> {
                val f = cameraFile ?: return
                val u = data?.data
                if (f.length() > 0) { Photos.added(this, f); photoTarget?.invoke(f.name) }
                else if (u != null) takeIn(u, f)          // some camera apps keep the video themselves
                else toast("The camera app gave no video")
            }
            RES_MEDIA -> {
                val u = data?.data ?: return
                val base = cameraFile ?: return
                val type = contentResolver.getType(u) ?: ""
                takeIn(u, File(base.path + (if (type.startsWith("video/")) ".mp4" else ".jpg")))
            }
            RES_PICK -> {
                val u = data?.data ?: return
                val f = cameraFile ?: return
                bg {
                    try {
                        contentResolver.openInputStream(u)?.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                        Photos.shrink(f)
                    } catch (_: Exception) {}
                    ui { if (f.exists() && f.length() > 0) photoTarget?.invoke(f.name) else toast("Could not read that picture") }
                }
            }
        }
    }

    private fun fileName(u: Uri): String {
        try {
            contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0)?.let { n -> if (n.isNotBlank()) return n }
            }
        } catch (_: Exception) {}
        return u.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "File"
    }

    /** Opens a KML, KMZ, GPX, CSV or QGIS layer file, from the file picker, a file manager or another app. */
    fun openDataFile(u: Uri, qgisLayers: Boolean = false) {
        toast("Opening…")
        bg {
            var show: (() -> Unit)? = null
            var err = ""
            try {
                val bytes = contentResolver.openInputStream(u)?.use { it.readBytes() } ?: throw java.io.IOException("The file could not be opened")
                if (bytes.isEmpty()) throw java.io.IOException("The file is empty. If it is on Google Drive, download it to the phone first.")
                if (Kml.isZip(bytes) || Kml.looksKml(bytes)) {
                    val doc = Kml.open(bytes)
                    val pics = KmlLayers.pictures(doc)
                    val id = KmlLayers.idOf(bytes)
                    val name = fileName(u)
                    KmlLayers.write(id, bytes)
                    show = { showKml(id, name, doc, pics) }
                } else {
                    val txt = Kml.decode(bytes)
                    val n = if (qgisLayers || txt.contains("<xyztiles", true)) Custom.import(txt) else 0
                    if (n > 0) show = { toast("Added $n map layers"); layersPanel() }
                    else {
                        val res = Files.parse(txt)
                        if (res.points.isEmpty() && res.tracks.isEmpty())
                            throw java.io.IOException("${Brand.name} opens KML, KMZ, GPX and CSV files. Nothing it knows was found in this one.")
                        show = { finishImport(res) }
                    }
                }
            } catch (e: OutOfMemoryError) { err = "The file is too big for this phone's memory." }
            catch (e: SecurityException) { err = "Android did not allow ${Brand.name} to read this file. Open it from the app instead: Tools → Open KML / KMZ." }
            catch (e: Throwable) { err = e.message ?: "The file could not be read" }
            val go = show; val why = err
            ui {
                if (isFinishing) return@ui
                if (go != null) go()
                else android.app.AlertDialog.Builder(this).setTitle("Could not open the file").setMessage(why).setPositiveButton("OK", null).show()
            }
        }
    }

    private fun finishImport(res: Files.Result?) {
        if (res == null || (res.points.isEmpty() && res.tracks.isEmpty())) { toast("Nothing found in that file (GPX, KML or CSV)"); return }
        for (p in res.points) { p.id = Db.newId(); if (p.time == 0L) p.time = System.currentTimeMillis(); Db.points.add(p) }
        Db.savePoints()
        var nt = 0
        for ((name, pts) in res.tracks) if (Db.addTrack(name, 0, pts) != null) nt++
        refreshPoints(false); refreshTracks()
        toast("Imported ${res.points.size} places and $nt tracks")
        val all = res.points.map { GeoPoint(it.lat, it.lon) } + res.tracks.flatMap { t -> t.second.map { GeoPoint(it.lat, it.lon) } }
        zoomTo(all)
        showTab(tab)
    }

    /** Text for the distance and direction from me to a point, or "". */
    fun fromMe(lat: Double, lon: Double): String {
        val l = loc ?: return ""
        val d = Geo.distance(l.latitude, l.longitude, lat, lon)
        if (d < 3) return "You are here"
        val b = Geo.bearing(l.latitude, l.longitude, lat, lon)
        return distText(d) + " " + Geo.compass(b) + String.format(Locale.US, " (%.0f°) from you", b)
    }
}
