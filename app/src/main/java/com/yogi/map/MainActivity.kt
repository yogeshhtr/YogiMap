package com.yogi.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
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
 * Yogi Map: a full-screen open map with floating round buttons and a rounded bottom sheet
 * (GPS · Places · Tracks · Health · Tools · Settings), in the spirit of Apple Maps.
 */
class MainActivity : AppCompatActivity(), LocationListener, SensorEventListener {
    lateinit var map: MapView
    val me = MeOverlay()
    private lateinit var root: FrameLayout
    private lateinit var sheet: LinearLayout
    lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var tabRow: LinearLayout
    private lateinit var credit: TextView
    private lateinit var recBanner: TextView
    private lateinit var compassBtn: TextView
    private lateinit var locBtn: TextView
    private lateinit var lm: LocationManager
    private lateinit var sm: SensorManager

    var loc: Location? = null
    var follow = false
    var heading = Float.NaN
    var satUsed = 0
    var satView = 0
    var satText = ""
    private var gnssCb: Any? = null
    var tab = 0
    var sheetState = 1

    /** Refreshes the open panel once a second (live GPS numbers, recording). */
    var live: (() -> Unit)? = null
    /** What Back (and the ‹ button) does in a sub panel. */
    var back: (() -> Unit)? = null
    /** Runs when the current panel is left (e.g. stop measuring). */
    var onLeave: (() -> Unit)? = null

    // map layers
    private lateinit var events: MapEventsOverlay
    private lateinit var scale: ScaleBarOverlay
    private lateinit var rotation: RotationGestureOverlay
    private var trails: TilesOverlay? = null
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
    var pendingExport: String = ""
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
        const val RES_EXPORT = 11
        const val RES_IMPORT = 12
        const val RES_CAMERA = 13
        const val RES_PICK = 14
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this); Db.init(this)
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

        window.statusBarColor = Color.WHITE
        window.navigationBarColor = Color.WHITE
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT >= 26) window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        else if (Build.VERSION.SDK_INT >= 23) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR

        buildUi()
        tab = Store.int("tab", 0).coerceIn(0, 5)
        showTab(tab)
        handleIntent(intent)

        if (!hasLoc()) askLocation()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val b = back
                when {
                    b != null -> b()
                    sheetState == 2 -> setSheet(1)
                    else -> finish()
                }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** geo:lat,lon links from other apps. */
    private fun handleIntent(i: Intent?) {
        val u = i?.data ?: return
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
            background = ripple(Color.WHITE, 25f)
            if (Build.VERSION.SDK_INT >= 21) elevation = dpf(4f)
            setOnClickListener { onClick() }
        }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        root = FrameLayout(this)
        root.setBackgroundColor(C.BG)

        map = MapView(this)
        map.setMultiTouchControls(true)
        map.isTilesScaledToDpi = true
        map.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        map.setMinZoomLevel(3.0)
        applyStyle(Store.int("style", 0))
        map.controller.setZoom(Store.dbl("zoom", 12.0))
        map.controller.setCenter(GeoPoint(Store.dbl("lat", 27.7172), Store.dbl("lon", 85.3240)))
        map.mapOrientation = Store.dbl("rot", 0.0).toFloat()
        map.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_MOVE && follow) { follow = false; drawLocBtn() }
            false
        }
        map.addMapListener(object : org.osmdroid.events.MapListener {
            override fun onScroll(event: org.osmdroid.events.ScrollEvent?): Boolean { updateGoogleCredit(); return false }
            override fun onZoom(event: org.osmdroid.events.ZoomEvent?): Boolean { updateGoogleCredit(); return false }
        })
        root.addView(map, FrameLayout.LayoutParams(MATCH, MATCH))

        events = MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean { onMapTap(p, false); return true }
            override fun longPressHelper(p: GeoPoint): Boolean { onMapTap(p, true); return true }
        })
        scale = ScaleBarOverlay(map).apply {
            setCentred(false)
            setUnitsOfMeasure(ScaleBarOverlay.UnitsOfMeasure.metric)
            setScaleBarOffset(dp(72), dp(84))
        }
        rotation = RotationGestureOverlay(map).apply { isEnabled = Store.bool("rotate", true) }
        if (Store.bool("trails", false)) makeTrails()
        refreshPoints(false); refreshTracks(false)
        rebuildOverlays()

        // search bar
        val search = hbox().apply {
            background = ripple(Color.WHITE, 26f)
            if (Build.VERSION.SDK_INT >= 21) elevation = dpf(5f)
            setPadding(dp(18), 0, dp(18), 0)
            addView(label("🔍  Search places or coordinates", 17f, C.SUB).apply { isSingleLine = true })
            setOnClickListener { searchPanel("") }
        }
        root.addView(search, FrameLayout.LayoutParams(MATCH, dp(52), Gravity.TOP).also { it.setMargins(dp(12), dp(12), dp(12), 0) })

        recBanner = label("", 15f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = ripple(C.RED, 18f)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            visibility = View.GONE
            setOnClickListener { showTab(2) }
        }
        root.addView(recBanner, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).also { it.topMargin = dp(72) })

        // right column: layers, compass, my location
        val rc = vbox()
        rc.addView(fab("🗺") { layersPanel() }, LinearLayout.LayoutParams(dp(50), dp(50)).also { it.bottomMargin = dp(10) })
        compassBtn = fab("⬆N", 13f) {
            map.mapOrientation = 0f
            map.invalidate()
        }.apply { setTextColor(C.RED) }
        rc.addView(compassBtn, LinearLayout.LayoutParams(dp(50), dp(50)).also { it.bottomMargin = dp(10) })
        locBtn = fab("➤") { myLocation() }
        rc.addView(locBtn, LinearLayout.LayoutParams(dp(50), dp(50)))
        root.addView(rc, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).also { it.setMargins(0, dp(76), dp(12), 0) })

        // left column: zoom
        val lc = vbox()
        lc.addView(fab("＋", 22f) { map.controller.zoomIn() }, LinearLayout.LayoutParams(dp(50), dp(50)).also { it.bottomMargin = dp(10) })
        lc.addView(fab("－", 22f) { map.controller.zoomOut() }, LinearLayout.LayoutParams(dp(50), dp(50)))
        root.addView(lc, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START).also { it.setMargins(dp(12), dp(76), 0, 0) })

        credit = label("", 10f, 0xFF333333.toInt()).apply {
            setBackgroundColor(0xB3FFFFFF.toInt())
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        root.addView(credit, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START))
        drawCredit()

        // bottom sheet
        sheet = vbox().apply {
            background = rounded(C.BG, dpf(22f)).apply {
                setCornerRadii(floatArrayOf(dpf(22f), dpf(22f), dpf(22f), dpf(22f), 0f, 0f, 0f, 0f))
            }
            if (Build.VERSION.SDK_INT >= 21) elevation = dpf(12f)
        }
        val header = vbox().apply { setPadding(0, dp(8), 0, dp(4)) }
        header.addView(View(this).apply { background = rounded(0xFFC7C7CC.toInt(), dpf(3f)) },
            LinearLayout.LayoutParams(dp(40), dp(5)).also { it.gravity = Gravity.CENTER_HORIZONTAL; it.bottomMargin = dp(8) })
        tabRow = hbox().apply { setPadding(dp(12), 0, dp(12), 0) }
        header.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabRow) })
        sheet.addView(header)
        var downY = 0f; var downH = 0; var moved = false
        header.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = e.rawY; downH = sheet.height; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - downY
                    if (Math.abs(dy) > dp(8)) moved = true
                    if (moved) sheetHeight((downH - dy).toInt().coerceIn(dp(120), (root.height * 0.92).toInt()))
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) setSheet(if (sheetState >= 2) 0 else sheetState + 1)
                    else {
                        val hh = sheet.height.toFloat() / root.height
                        setSheet(if (hh < 0.33f) 0 else if (hh < 0.7f) 1 else 2)
                    }
                }
            }
            true
        }
        scroll = ScrollView(this).apply { isFillViewport = false }
        body = vbox().apply { setPadding(0, dp(4), 0, dp(24)) }
        scroll.addView(body)
        sheet.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(sheet, FrameLayout.LayoutParams(MATCH, dp(300), Gravity.BOTTOM))
        setContentView(root)
        root.post { setSheet(Store.int("sheet", 1)) }
    }

    private val tabNames = listOf("📍 GPS", "⭐ Places", "🥾 Tracks", "❤ Health", "📏 Tools", "⚙")

    private fun drawTabs() {
        tabRow.removeAllViews()
        tabNames.forEachIndexed { i, s -> tabRow.addView(chip(s, i == tab && back == null) { showTab(i) }) }
    }

    fun showTab(i: Int) {
        tab = i
        Store.setInt("tab", i)
        when (i) {
            0 -> gpsPanel()
            1 -> placesPanel()
            2 -> tracksPanel()
            3 -> healthPanel()
            4 -> toolsPanel()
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
                gravity = Gravity.CENTER; background = ripple(C.CARD2, 16f)
                setOnClickListener { back?.invoke() }
            }, LinearLayout.LayoutParams(dp(34), dp(34)))
            body.addView(r)
        }
        build(body)
        scroll.scrollTo(0, 0)
    }

    fun sheetHeight(px: Int) {
        sheet.layoutParams.height = px
        sheet.requestLayout()
        (credit.layoutParams as FrameLayout.LayoutParams).bottomMargin = px
        credit.requestLayout()
    }

    fun setSheet(state: Int) {
        sheetState = state.coerceIn(0, 2)
        Store.setInt("sheet", sheetState)
        val hh = root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        sheetHeight(when (sheetState) { 0 -> dp(150); 1 -> (hh * 0.46).toInt(); else -> (hh * 0.9).toInt() })
    }

    /** Make sure the sheet is at least half open. */
    fun openSheet() { if (sheetState == 0) setSheet(1) }

    // ------------------------------------------------------------------ map layers
    fun applyStyle(i: Int) {
        val idx = i.coerceIn(0, Styles.all.size - 1)
        val s = Styles.all[idx]
        val g = s.source.google
        if (g != null && Google.token(g).isEmpty()) {
            // Google layers need a session made with the person's own key first
            if (!Google.hasKey()) { if (::credit.isInitialized) googleKeyDialog(idx) else applyStyle(0); return }
            if (::credit.isInitialized) toast("Connecting to Google…") else applyStyle(0)
            bg {
                val err = Google.ensure(g)
                ui { if (err == null) applyStyle(idx) else { toast("Google: $err"); if (styleIndex() == idx) applyStyle(0) } }
            }
            return
        }
        Store.setInt("style", idx)
        map.setTileSource(s.source)
        map.setMaxZoomLevel(s.source.maximumZoomLevel.toDouble())
        if (map.zoomLevelDouble > s.source.maximumZoomLevel) map.controller.setZoom(s.source.maximumZoomLevel.toDouble())
        if (::credit.isInitialized) { googleCopy = ""; drawCredit(); updateGoogleCredit() }
    }

    fun styleIndex() = Store.int("style", 0).coerceIn(0, Styles.all.size - 1)

    private var googleCopy = ""
    private var copyJob: Runnable? = null

    /** Google needs its copyright for the area on screen; asked again (gently) after the map moves. */
    fun updateGoogleCredit() {
        val g = Styles.all[styleIndex()].source.google ?: return
        copyJob?.let { h.removeCallbacks(it) }
        val r = Runnable {
            val bb = map.boundingBox
            val z = map.zoomLevelDouble.toInt()
            bg {
                val c = Google.copyright(g, z, bb.latNorth, bb.latSouth, bb.lonEast, bb.lonWest)
                if (c != null) ui { googleCopy = c; drawCredit() }
            }
        }
        copyJob = r
        h.postDelayed(r, 1500)
    }

    private fun drawCredit() {
        val st = Styles.all[styleIndex()]
        var s = if (st.source.google != null) "Google Maps" + (if (googleCopy.isNotBlank()) " · $googleCopy" else "") else st.credit
        if (trails != null) s += " · " + Styles.trailsCredit
        credit.text = s
    }

    private fun makeTrails() {
        val tp = MapTileProviderBasic(applicationContext, Styles.trails)
        trails = TilesOverlay(tp, this).apply {
            setLoadingBackgroundColor(Color.TRANSPARENT)
            setLoadingLineColor(Color.TRANSPARENT)
        }
    }

    fun setTrails(on: Boolean) {
        Store.setBool("trails", on)
        if (on && trails == null) makeTrails()
        if (!on) { trails?.onDetach(map); trails = null }
        rebuildOverlays(); drawCredit()
    }

    fun rebuildOverlays() {
        val o = map.overlays
        o.clear()
        o.add(events)
        trails?.let { o.add(it) }
        o.addAll(trackLines)
        liveLine?.let { o.add(it) }
        temp["route"]?.let { o.addAll(it) }
        temp["measure"]?.let { o.addAll(it) }
        o.addAll(pointMarkers)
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
        m.setOnMarkerClickListener { _, _ -> onTap(); true }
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

    fun refreshTracks(rebuild: Boolean = true) {
        trackLines.clear()
        for (t in Db.tracks) if (t.shown) {
            val pts = Db.trackPoints(t.id).map { GeoPoint(it.lat, it.lon) }
            if (pts.size > 1) {
                val l = line(pts, kindColors[t.kind.coerceIn(0, 4)], 4.5f)
                l.setOnClickListener { _, _, _ -> trackDetail(t); true }
                trackLines.add(l)
            }
        }
        if (rebuild) rebuildOverlays()
    }

    fun goTo(lat: Double, lon: Double, zoom: Double? = null) {
        follow = false; drawLocBtn()
        map.controller.animateTo(GeoPoint(lat, lon), zoom ?: maxOf(map.zoomLevelDouble, 15.0), 600L)
    }

    fun zoomTo(pts: List<GeoPoint>) {
        if (pts.isEmpty()) return
        if (pts.size == 1) { goTo(pts[0].latitude, pts[0].longitude, 16.0); return }
        follow = false; drawLocBtn()
        val bb = BoundingBox.fromGeoPointsSafe(pts)
        map.post { map.zoomToBoundingBox(bb.increaseByScale(1.25f), true, dp(40)) }
    }

    private fun onMapTap(p: GeoPoint, long: Boolean) {
        if (measuring) {
            measurePts.add(p); measureChanged?.invoke(); return
        }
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

    private fun myLocation() {
        if (!hasLoc()) { askLocation(); return }
        val l = loc
        if (l == null) { toast("Waiting for GPS… go near a window or outside"); follow = true; drawLocBtn(); return }
        follow = true
        drawLocBtn()
        map.controller.animateTo(GeoPoint(l.latitude, l.longitude), maxOf(map.zoomLevelDouble, 16.0), 600L)
    }

    private fun drawLocBtn() {
        if (!::locBtn.isInitialized) return
        locBtn.setTextColor(if (follow) C.ACCENT else C.TEXT)
        locBtn.text = if (follow) "➤" else "➢"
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
            } catch (_: Exception) {}
        }
    }

    private fun stopLocation() {
        try { lm.removeUpdates(this) } catch (_: Exception) {}
        if (Build.VERSION.SDK_INT >= 24) (gnssCb as? GnssStatus.Callback)?.let { try { lm.unregisterGnssStatusCallback(it) } catch (_: Exception) {} }
        gnssCb = null
    }

    override fun onLocationChanged(l: Location) {
        val cur = loc
        val isGps = l.provider == LocationManager.GPS_PROVIDER
        val better = cur == null || isGps || l.time - cur.time > 15_000 || (l.hasAccuracy() && l.accuracy <= cur.accuracy)
        if (!better) return
        val first = cur == null
        loc = l
        me.lat = l.latitude; me.lon = l.longitude; me.accuracy = if (l.hasAccuracy()) l.accuracy else 0f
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

    private fun startSensors() {
        sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        if (stepsAllowed()) sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    fun stepsAllowed() = Build.VERSION.SDK_INT < 29 ||
        checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    fun hasStepSensor() = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

    fun askSteps() {
        if (Build.VERSION.SDK_INT >= 29) requestPermissions(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION), REQ_ACT)
    }

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_STEP_COUNTER -> Health.onStepCounter(e.values[0].toLong())
            Sensor.TYPE_ROTATION_VECTOR -> {
                val v = if (e.values.size > 4) e.values.copyOf(4) else e.values
                SensorManager.getRotationMatrixFromVector(rm, v)
                SensorManager.getOrientation(rm, ori)
                @Suppress("DEPRECATION")
                val rot = windowManager.defaultDisplay.rotation
                var az = Math.toDegrees(ori[0].toDouble()).toFloat() + rot * 90f
                loc?.let { az += GeomagneticField(it.latitude.toFloat(), it.longitude.toFloat(), it.altitude.toFloat(), System.currentTimeMillis()).declination }
                az = (az % 360 + 360) % 360
                heading = if (heading.isNaN()) az else {
                    var d = az - heading
                    if (d > 180) d -= 360; if (d < -180) d += 360
                    ((heading + d * 0.2f) % 360 + 360) % 360
                }
                me.heading = heading
                val now = System.currentTimeMillis()
                if (now - lastHeadDraw > 150 && !me.lat.isNaN()) { lastHeadDraw = now; map.invalidate() }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // ------------------------------------------------------------------ lifecycle
    override fun onResume() {
        super.onResume()
        map.onResume()
        startLocation()
        startSensors()
        h.post(ticker)
        if (TrackService.running && Store.bool("screenOn", false)) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onPause() {
        h.removeCallbacks(ticker)
        stopLocation()
        sm.unregisterListener(this)
        val c = map.mapCenter
        Store.setDbl("lat", c.latitude); Store.setDbl("lon", c.longitude)
        Store.setDbl("zoom", map.zoomLevelDouble); Store.setDbl("rot", map.mapOrientation.toDouble())
        map.onPause()
        super.onPause()
    }

    private fun tick() {
        compassBtn.rotation = map.mapOrientation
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
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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
        if (Build.VERSION.SDK_INT >= 29 && !stepsAllowed() && hasStepSensor()) need.add(Manifest.permission.ACTIVITY_RECOGNITION)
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
        }
    }

    // ------------------------------------------------------------------ files
    fun exportFile(name: String, mime: String, content: String) {
        pendingExport = content
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name), RES_EXPORT)
        } catch (_: Exception) { shareFile(name, mime, content) }
    }

    fun shareFile(name: String, mime: String, content: String) {
        try {
            val dir = File(cacheDir, "share"); dir.mkdirs()
            val f = File(dir, name.replace(Regex("[^A-Za-z0-9._ -]"), "_"))
            f.writeText(content)
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "com.yogi.map.files", f)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share $name"))
        } catch (e: Exception) { toast("Could not share: ${e.message}") }
    }

    fun importFile() {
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
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "com.yogi.map.files", f)
            val i = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            @Suppress("DEPRECATION")
            startActivityForResult(i, RES_CAMERA)
        } catch (_: Exception) { toast("No camera app found") }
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
                try {
                    contentResolver.openOutputStream(u, "wt")?.use { it.write(pendingExport.toByteArray()) }
                    toast("Saved")
                } catch (e: Exception) { toast("Could not save: ${e.message}") }
                pendingExport = ""
            }
            RES_IMPORT -> {
                val u = data?.data ?: return
                bg {
                    val res = try {
                        val txt = contentResolver.openInputStream(u)?.use { s -> s.bufferedReader().readText() } ?: ""
                        Files.parse(txt)
                    } catch (e: Exception) { null }
                    ui { finishImport(res) }
                }
            }
            RES_CAMERA -> {
                val f = cameraFile ?: return
                bg { Photos.shrink(f); ui { if (f.exists() && f.length() > 0) photoTarget?.invoke(f.name) } }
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
        if (d < 5) return "You are here"
        val b = Geo.bearing(l.latitude, l.longitude, lat, lon)
        return distText(d) + " " + Geo.compass(b) + String.format(Locale.US, " (%.0f°) from you", b)
    }
}
