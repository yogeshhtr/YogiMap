package com.yogi.map

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polygon
import java.io.File
import java.util.Locale

// ---------------------------------------------------------------- GPS (SW Maps-like info)
fun MainActivity.gpsPanel(): Unit = panel("My position") { b ->
    if (!hasLoc()) {
        val c = card(0xFFFFF4E5.toInt())
        c.addView(label("Allow location", 18f, C.TEXT, true))
        c.addView(label("Yogi Map needs your location to show where you are, your coordinates and height, and to record routes. It stays on your phone.", 15f, C.SUB).lin(t = dp(6)))
        c.addView(button("Allow location") { askLocation() }.lin(t = dp(10)))
        b.addView(c)
        return@panel
    }
    val c = card()
    val (r1, vDec) = kv("Lat, Lon", "waiting for GPS…", true)
    val (r2, vDms) = kv("DMS", "–")
    val (r3, vUtm) = kv("UTM", "–")
    val (r4, vPlus) = kv("Plus code", "–")
    val (r5, vAlt) = kv("Altitude", "–", true)
    val (r6, vAcc) = kv("Accuracy", "–")
    val (r7, vSpd) = kv("Speed", "–")
    val (r8, vBrg) = kv("Heading", "–")
    val (r9, vSat) = kv("Satellites", "–")
    val (r10, vSys) = kv("Systems", "–")
    val (r11, vFix) = kv("Fix", "–")
    for (r in listOf(r1, r2, r3, r4)) c.addView(r)
    c.addView(divider())
    for (r in listOf(r5, r6, r7, r8)) c.addView(r)
    c.addView(divider())
    for (r in listOf(r9, r10, r11)) c.addView(r)
    b.addView(c)
    val acts = card()
    acts.addView(buttons(
        "⭐ Save here" to { val l = loc; if (l == null) toast("No GPS fix yet") else editPoint(null, l.latitude, l.longitude, if (l.hasAltitude()) l.altitude else Double.NaN) },
        "📋 Copy" to { loc?.let { copy(Geo.describe("", it.latitude, it.longitude, if (it.hasAltitude()) it.altitude else null)) } },
        "↗ Share" to { loc?.let { shareText("My location\n" + Geo.describe("", it.latitude, it.longitude, if (it.hasAltitude()) it.altitude else null)) } }))
    acts.addView(buttons("➤ Show on map" to { loc?.let { goTo(it.latitude, it.longitude, 17.0); follow = true } }).lin(t = dp(6)))
    acts.addView(label("Tip: tap or long-press anywhere on the map to see that point's coordinates and ground height.", 14f, C.SUB).lin(t = dp(8)))
    b.addView(acts)

    live = {
        val l = loc
        if (l != null) {
            vDec.text = Geo.dec(l.latitude, l.longitude)
            vDms.text = Geo.dms(l.latitude, l.longitude)
            vUtm.text = Geo.utm(l.latitude, l.longitude)
            vPlus.text = Geo.plusCode(l.latitude, l.longitude)
            vAlt.text = if (!l.hasAltitude()) "–" else {
                val msl = if (Build.VERSION.SDK_INT >= 34 && l.hasMslAltitude()) String.format(Locale.US, "%.0f m above sea", l.mslAltitudeMeters) else null
                msl ?: String.format(Locale.US, "%.0f m (GPS)", l.altitude)
            }
            val vacc = if (Build.VERSION.SDK_INT >= 26 && l.hasVerticalAccuracy()) String.format(Locale.US, " · height ±%.0f m", l.verticalAccuracyMeters) else ""
            vAcc.text = if (l.hasAccuracy()) String.format(Locale.US, "±%.0f m%s", l.accuracy, vacc) else "–"
            vSpd.text = if (l.hasSpeed()) String.format(Locale.US, "%.1f km/h", l.speed * 3.6) else "–"
            vBrg.text = when {
                l.hasBearing() && l.hasSpeed() && l.speed > 0.7f -> String.format(Locale.US, "%.0f° %s (moving)", l.bearing, Geo.compass(l.bearing.toDouble()))
                !heading.isNaN() -> String.format(Locale.US, "%.0f° %s (compass)", heading, Geo.compass(heading.toDouble()))
                else -> "–"
            }
            val age = (System.currentTimeMillis() - l.time) / 1000
            vFix.text = (if (l.provider == "gps") "GPS" else "Network") + (if (age > 5) " · ${age}s old" else " · live")
        }
        vSat.text = if (Build.VERSION.SDK_INT < 24) "needs Android 7" else if (satView == 0) "searching…" else "$satUsed used of $satView in view"
        vSys.text = satText.ifBlank { "–" }
    }
    live?.invoke()
}

// ---------------------------------------------------------------- a point on the map
fun MainActivity.showPoint(lat: Double, lon: Double, title: String, saved: Pt? = null) {
    if (saved == null) setTemp("pin", listOf(marker(lat, lon, Pins.pin(this, C.RED)) {}))
    else setTemp("pin", null)
    openSheet()
    panel(saved?.name ?: title, sub = true) { b ->
        val c = card()
        val addr = label("Looking up the address…", 15f, C.SUB)
        c.addView(addr)
        val fm = fromMe(lat, lon)
        if (fm.isNotEmpty()) c.addView(label("📏 $fm", 15f, C.TEXT).lin(t = dp(4)))
        if (saved != null && saved.note.isNotBlank()) c.addView(label(saved.note, 16f, C.TEXT).lin(t = dp(8)))
        if (saved != null) c.addView(label(Cat.name(saved.cat) + " · saved " + dateTime(saved.time), 13f, Cat.color(saved.cat), true).lin(t = dp(6)))
        b.addView(c)
        if (saved != null && saved.photo.isNotBlank()) Photos.show(this, b, saved.photo)

        val k = card()
        k.addView(kv("Lat, Lon", Geo.dec(lat, lon), true).first)
        k.addView(kv("DMS", Geo.dms(lat, lon)).first)
        k.addView(kv("UTM", Geo.utm(lat, lon)).first)
        k.addView(kv("Plus code", Geo.plusCode(lat, lon)).first)
        if (saved != null && !saved.alt.isNaN()) k.addView(kv("GPS height", String.format(Locale.US, "%.0f m", saved.alt)).first)
        val (er, ev) = kv("Ground height", "checking…")
        k.addView(er)
        b.addView(k)

        val a = card()
        a.addView(buttons(
            (if (saved == null) "⭐ Save" else "✎ Edit") to { editPoint(saved, lat, lon, saved?.alt ?: Double.NaN) },
            "🧭 Route" to { routePanel(lat, lon, saved?.name ?: title) }))
        a.addView(buttons(
            "📋 Copy" to { copy(Geo.describe(saved?.name ?: "", lat, lon, saved?.alt?.takeIf { !it.isNaN() })) },
            "↗ Share" to { shareText(Geo.describe(saved?.name ?: "", lat, lon, saved?.alt?.takeIf { !it.isNaN() })) }).lin(t = dp(6)))
        a.addView(buttons(
            "🌍 Open in other map app" to {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Geo.geoUri(lat, lon, saved?.name ?: "")))) }
                catch (_: Exception) { toast("No other map app installed") }
            }).lin(t = dp(6)))
        if (saved != null) a.addView(buttons("🗑 Delete" to {
            android.app.AlertDialog.Builder(this).setTitle("Delete \"${saved.name}\"?")
                .setPositiveButton("Delete") { _, _ -> Db.deletePoint(saved); refreshPoints(); showTab(1) }
                .setNegativeButton("Cancel", null).show()
        }, textColor = C.RED).lin(t = dp(6)))
        b.addView(a)

        bg {
            val s = try { Net.reverse(lat, lon) } catch (_: Exception) { null }
            ui { addr.text = s ?: "Address not available (offline?)" }
            val e = Net.elevation(lat, lon)
            ui { ev.text = if (e == null) "not available (offline?)" else String.format(Locale.US, "%.0f m above sea", e) }
        }
    }
}

// ---------------------------------------------------------------- search
fun MainActivity.searchPanel(initial: String) {
    setSheet(2)
    panel("Search", sub = true) { b ->
        val f = field("Place, address, or 27.7172, 85.3240", initial)
        f.imeOptions = EditorInfo.IME_ACTION_SEARCH
        val res = vbox()
        val status = label("Search uses OpenStreetMap Nominatim. Type the whole name, then press Search.", 14f, C.SUB)
        var busy = false
        fun run() {
            val q = f.text.toString().trim()
            if (q.isEmpty() || busy) return
            (getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(f.windowToken, 0)
            // coordinates typed in?
            val m = Regex("^(-?\\d{1,2}(?:\\.\\d+)?)\\s*[, ]\\s*(-?\\d{1,3}(?:\\.\\d+)?)$").find(q)
            if (m != null) {
                val la = m.groupValues[1].toDouble(); val lo = m.groupValues[2].toDouble()
                if (la in -90.0..90.0 && lo in -180.0..180.0) { goTo(la, lo, 16.0); showPoint(la, lo, "Coordinates"); return }
            }
            busy = true
            status.text = "Searching…"
            res.removeAllViews()
            val bb = map.boundingBox
            bg {
                val list = try { Net.search(q, bb.lonWest, bb.latSouth, bb.lonEast, bb.latNorth) } catch (_: Exception) { null }
                ui {
                    busy = false
                    if (list == null) { status.text = "Search failed. Are you online?"; return@ui }
                    status.text = if (list.isEmpty()) "Nothing found for \"$q\"" else "${list.size} results · data © OpenStreetMap contributors"
                    val pins = ArrayList<Overlay>()
                    list.forEachIndexed { i, p ->
                        val row = vbox().apply {
                            background = ripple(C.CARD, 12f)
                            setPadding(dp(14), dp(10), dp(14), dp(10))
                            addView(label("${i + 1}. ${p.name}", 17f, C.TEXT, true))
                            addView(label(p.detail, 13f, C.SUB).apply { maxLines = 2 })
                            val fm = fromMe(p.lat, p.lon)
                            if (fm.isNotEmpty()) addView(label(fm, 13f, C.ACCENT))
                            setOnClickListener { goTo(p.lat, p.lon, 16.0); setSheet(1); showPoint(p.lat, p.lon, p.name) }
                        }
                        res.addView(row.lin(l = dp(12), r = dp(12), b = dp(6)))
                        pins.add(marker(p.lat, p.lon, Pins.pin(this@searchPanel, C.PURPLE, text = "${i + 1}")) { showPoint(p.lat, p.lon, p.name) })
                    }
                    setTemp("search", pins)
                    if (list.isNotEmpty()) zoomTo(list.map { GeoPoint(it.lat, it.lon) })
                }
            }
        }
        f.setOnEditorActionListener { _, _, _ -> run(); true }
        val r = hbox()
        r.addView(f.lin(0, WRAP, 1f))
        r.addView(button("Search") { run() }.lin(WRAP, WRAP, l = dp(8)))
        b.addView(r.lin(l = dp(12), r = dp(12), t = dp(4)))
        b.addView(status.lin(l = dp(16), r = dp(16), t = dp(6), b = dp(6)))
        if (hasTemp("search")) b.addView(buttons("Clear results from map" to { setTemp("search", null); res.removeAllViews() }).lin(l = dp(12), r = dp(12), b = dp(6)))
        b.addView(res)
        f.requestFocus()
        f.postDelayed({ (getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(f, 0) }, 200)
        if (initial.isNotEmpty()) run()
    }
}

// ---------------------------------------------------------------- route (OSRM demo servers)
fun MainActivity.routePanel(lat: Double, lon: Double, name: String) {
    val profiles = listOf("foot" to "🚶 Walk", "bike" to "🚴 Cycle", "car" to "🚗 Car")
    var prof = Store.int("routeProf", 0)
    panel("Route to $name", sub = true) { b ->
        val c = card()
        val l = loc
        val fromLat: Double; val fromLon: Double
        if (l != null) { fromLat = l.latitude; fromLon = l.longitude; c.addView(label("From your location", 15f, C.SUB)) }
        else { val m = map.mapCenter; fromLat = m.latitude; fromLon = m.longitude; c.addView(label("No GPS yet — from the middle of the map", 15f, C.ORANGE)) }
        c.addView(label("Straight line: " + distText(Geo.distance(fromLat, fromLon, lat, lon)), 15f, C.TEXT).lin(t = dp(4)))
        val chips = hbox()
        val result = label("", 20f, C.TEXT, true)
        val sub = label("", 14f, C.SUB)
        fun go() {
            chips.removeAllViews()
            profiles.forEachIndexed { i, p -> chips.addView(chip(p.second, i == prof) { prof = i; Store.setInt("routeProf", i); go() }) }
            result.text = "Finding a route…"; sub.text = ""
            bg {
                val r = try { Net.route(profiles[prof].first, fromLat, fromLon, lat, lon) } catch (_: Exception) { null }
                ui {
                    if (r == null) { result.text = "No route found"; sub.text = "The free route server may be busy, or you are offline. Try again later."; setTemp("route", null); return@ui }
                    val pts = r.pts.map { GeoPoint(it[0], it[1]) }
                    setTemp("route", listOf(line(pts, 0xCC007AFF.toInt(), 7f)))
                    zoomTo(pts)
                    result.text = distText(r.meters) + " · " + durText((r.seconds * 1000).toLong())
                    sub.text = "Time is the server's estimate."
                }
            }
        }
        c.addView(chips.lin(t = dp(8)))
        c.addView(result.lin(t = dp(6)))
        c.addView(sub)
        c.addView(buttons("Clear route" to { setTemp("route", null); back?.invoke() }).lin(t = dp(8)))
        c.addView(label("Routes come from the free FOSSGIS OSRM demo servers (routing.openstreetmap.de), data © OpenStreetMap contributors. They are demo servers: they can be slow or down, and are not for turn-by-turn navigation.", 12f, C.SUB).lin(t = dp(8)))
        b.addView(c)
        go()
    }
}

// ---------------------------------------------------------------- map styles and layers
fun MainActivity.layersPanel() {
    openSheet()
    panel("Maps", sub = true) { b ->
        Styles.all.forEachIndexed { i, s ->
            val sel = i == styleIndex()
            val row = vbox().apply {
                background = ripple(if (sel) 0xFFE5F0FF.toInt() else C.CARD, 12f)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                addView(label((if (sel) "✓ " else "") + s.title, 17f, if (sel) C.ACCENT else C.TEXT, true))
                addView(label(s.about, 14f, C.SUB))
                setOnClickListener { applyStyle(i); layersPanel() }
            }
            b.addView(row.lin(l = dp(12), r = dp(12), b = dp(6)))
        }
        val c = card()
        c.addView(label("ON THE MAP", 13f, C.SUB, true))
        fun toggle(t: String, on: Boolean, f: (Boolean) -> Unit) {
            val r = hbox()
            r.addView(label(t, 16f).lin(0, WRAP, 1f))
            r.addView(chip(if (on) "On" else "Off", on) { f(!on); layersPanel() })
            c.addView(r.lin(t = dp(6)))
        }
        toggle("🥾 Hiking routes", Store.bool("trails", false)) { setTrails(it) }
        toggle("⭐ My places", Store.bool("showPts", true)) { Store.setBool("showPts", it); refreshPoints() }
        toggle("🔄 Turn map with two fingers", Store.bool("rotate", true)) { Store.setBool("rotate", it); restartRotate(it) }
        b.addView(c)
        val gc = card()
        gc.addView(label("GOOGLE MAPS", 13f, C.SUB, true))
        gc.addView(label(if (Google.hasKey()) "Your Google API key is set. Pick a Google map above."
            else "Google maps (roadmap, satellite, hybrid, terrain) work with your own free Google API key, through Google's official Map Tiles API.", 14f, C.SUB).lin(t = dp(4)))
        gc.addView(buttons((if (Google.hasKey()) "Change Google key" else "Add Google key") to { googleKeyDialog(-1) }).lin(t = dp(8)))
        b.addView(gc)
    }
}

fun MainActivity.restartRotate(on: Boolean) {
    for (o in map.overlays) if (o is org.osmdroid.views.overlay.gestures.RotationGestureOverlay) o.isEnabled = on
    if (!on) { map.mapOrientation = 0f; map.invalidate() }
}

// ---------------------------------------------------------------- tools
fun MainActivity.toolsPanel(): Unit = panel("Tools") { b ->
    fun tool(icon: String, t: String, s: String, f: () -> Unit) {
        val row = hbox().apply {
            background = ripple(C.CARD, 12f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addView(label(icon, 26f).lin(WRAP, WRAP, r = dp(12)))
            val v = vbox()
            v.addView(label(t, 17f, C.TEXT, true)); v.addView(label(s, 14f, C.SUB))
            addView(v.lin(0, WRAP, 1f))
            setOnClickListener { f() }
        }
        b.addView(row.lin(l = dp(12), r = dp(12), b = dp(6)))
    }
    tool("📏", "Measure distance and area", "Tap points on the map: length, area, ropani") { measurePanel() }
    tool("🔍", "Search places", "Find a town, shop, temple, address") { searchPanel("") }
    tool("🎯", "Go to coordinates", "Type latitude and longitude") { gotoPanel() }
    tool("🧭", "Route", "Long-press a place, then tap Route") { toast("Long-press the place you want to go to, then tap 🧭 Route") }
    tool("🗺", "Map styles", "Standard, terrain, cycle, satellite…") { layersPanel() }
    tool("📥", "Import GPX / KML / CSV", "Places and tracks from other apps") { importFile() }
    tool("📤", "Export everything", "All places and tracks as GPX or KML") { exportAll() }
    tool("🌍", "Open this view in another app", "Google Maps, Google Earth, Maps.me…") {
        val c = map.mapCenter
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Geo.geoUri(c.latitude, c.longitude) + "&z=" + map.zoomLevelDouble.toInt()))) }
        catch (_: Exception) { toast("No other map app installed") }
    }
}

fun MainActivity.exportAll() {
    val tr = Db.tracks.map { it to Db.trackPoints(it.id) }
    android.app.AlertDialog.Builder(this).setTitle("Export all places and tracks")
        .setItems(arrayOf("GPX (most apps)", "KML (Google Earth)", "CSV (places, for Excel)")) { _, w ->
            val d = dayKey()
            when (w) {
                0 -> exportFile("YogiMap-$d.gpx", "application/gpx+xml", Files.gpx(Db.points, tr))
                1 -> exportFile("YogiMap-$d.kml", "application/vnd.google-earth.kml+xml", Files.kml(Db.points, tr))
                else -> exportFile("YogiMap-places-$d.csv", "text/csv", Files.csv(Db.points))
            }
        }.show()
}

fun MainActivity.gotoPanel(): Unit = panel("Go to coordinates", sub = true) { b ->
    val c = card()
    val la = field("Latitude, e.g. 27.7172")
    val lo = field("Longitude, e.g. 85.3240")
    la.inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
    lo.inputType = la.inputType
    c.addView(la); c.addView(lo.lin(t = dp(8)))
    c.addView(button("Go") {
        val a = la.text.toString().trim().replace(',', '.').toDoubleOrNull()
        val o = lo.text.toString().trim().replace(',', '.').toDoubleOrNull()
        if (a == null || o == null || a !in -90.0..90.0 || o !in -180.0..180.0) toast("Please check the numbers")
        else { goTo(a, o, 16.0); showPoint(a, o, "Coordinates") }
    }.lin(t = dp(10)))
    c.addView(label("South latitudes and west longitudes are negative.", 13f, C.SUB).lin(t = dp(6)))
    b.addView(c)
}

fun MainActivity.measurePanel() {
    panel("Measure", sub = true) { b ->
        measuring = true
        measurePts.clear()
        val c = card()
        val total = label("Tap on the map to add points", 20f, C.TEXT, true)
        val ar = label("", 16f, C.TEXT)
        val ne = label("", 14f, C.SUB)
        c.addView(total); c.addView(ar.lin(t = dp(4))); c.addView(ne)
        c.addView(buttons(
            "↶ Undo" to { if (measurePts.isNotEmpty()) { measurePts.removeAt(measurePts.size - 1); measureChanged?.invoke() } },
            "Clear" to { measurePts.clear(); measureChanged?.invoke() },
            "⭐ Save" to {
                if (measurePts.size < 2) toast("Add at least 2 points")
                else {
                    val pts = measurePts.map { TP(it.latitude, it.longitude, Double.NaN, System.currentTimeMillis()) }
                    val closed = if (measurePts.size >= 3) pts + pts[0] else pts
                    Db.addTrack("Measured " + dateTime(System.currentTimeMillis()), 0, closed)
                    refreshTracks(); toast("Saved under Tracks")
                }
            }).lin(t = dp(10)))
        c.addView(label("Pinch to zoom in for more exact points. With 3 or more points the area inside is shown.", 13f, C.SUB).lin(t = dp(8)))
        b.addView(c)
        measureChanged = {
            val pts = measurePts.map { doubleArrayOf(it.latitude, it.longitude) }
            val ov = ArrayList<Overlay>()
            if (measurePts.size >= 3) {
                val pg = Polygon()
                pg.setPoints(ArrayList(measurePts))
                pg.fillPaint.color = 0x33FF9500
                pg.outlinePaint.color = C.ORANGE
                pg.outlinePaint.strokeWidth = dpf(3f)
                ov.add(pg)
            }
            if (measurePts.size >= 2) ov.add(line(measurePts.toList(), C.ORANGE, 4f))
            measurePts.forEachIndexed { i, p -> ov.add(marker(p.latitude, p.longitude, Pins.pin(this, if (i == 0) C.RED else C.ORANGE, true), bottom = false) {}) }
            setTemp("measure", ov)
            if (pts.size < 2) { total.text = if (pts.isEmpty()) "Tap on the map to add points" else "1 point · add more"; ar.text = ""; ne.text = "" }
            else {
                total.text = "Length " + distText(Geo.pathLength(pts)) + "  (${pts.size} points)"
                if (pts.size >= 3) {
                    val a = Geo.area(pts)
                    ar.text = "Area " + areaText(a) + "\nAround the edge " + distText(Geo.pathLength(pts + listOf(pts[0])))
                    ne.text = areaNepal(a)
                } else { ar.text = ""; ne.text = "" }
            }
        }
        onLeave = { measuring = false; measureChanged = null; setTemp("measure", null) }
    }
}

// ---------------------------------------------------------------- settings
fun MainActivity.settingsPanel(): Unit = panel("Settings") { b ->
    val c = card()
    fun row(t: String, opts: List<String>, sel: Int, f: (Int) -> Unit) {
        c.addView(label(t, 15f, C.SUB).lin(t = dp(8)))
        val r = hbox()
        opts.forEachIndexed { i, o -> r.addView(chip(o, i == sel) { f(i); settingsPanel() }) }
        c.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) })
    }
    row("Text size", listOf("Normal", "Large", "Extra large"), Store.int("text", 1)) { Store.setInt("text", it); showTab(5) }
    row("Keep screen on while recording", listOf("No", "Yes"), if (Store.bool("screenOn", false)) 1 else 0) { Store.setBool("screenOn", it == 1) }
    val sizes = listOf(200, 500, 1000, 2000)
    row("Offline map storage (areas you have viewed)", sizes.map { if (it < 1000) "$it MB" else "${it / 1000} GB" },
        sizes.indexOf(Store.int("cacheMb", 500)).coerceAtLeast(0)) { Store.setInt("cacheMb", sizes[it]); toast("Used next time Yogi Map starts") }
    b.addView(c)

    val oc = card()
    oc.addView(label("OFFLINE MAPS", 13f, C.SUB, true))
    val used = label("Measuring…", 15f)
    oc.addView(used.lin(t = dp(4)))
    oc.addView(label("Every map area you look at is kept on the phone, so it still shows without internet. To prepare for a trip, look over the area at the zoom levels you need while on Wi-Fi.", 14f, C.SUB).lin(t = dp(4)))
    oc.addView(buttons("Clear saved map pictures" to {
        android.app.AlertDialog.Builder(this).setTitle("Clear saved map pictures?").setMessage("Your places and tracks are not touched.")
            .setPositiveButton("Clear") { _, _ ->
                try { org.osmdroid.tileprovider.modules.SqlTileWriter().purgeCache() } catch (_: Exception) {}
                toast("Cleared"); settingsPanel()
            }.setNegativeButton("Cancel", null).show()
    }).lin(t = dp(8)))
    b.addView(oc)
    bg {
        val n = File(filesDir, "osmdroid").walkTopDown().filter { it.isFile }.sumOf { it.length() }
        ui { used.text = "Saved map pictures: " + size(n) }
    }

    val dc = card()
    dc.addView(label("YOUR DATA", 13f, C.SUB, true))
    dc.addView(label("${Db.points.size} places · ${Db.tracks.size} tracks. Everything stays on this phone.", 15f).lin(t = dp(4)))
    dc.addView(buttons("📤 Export" to { exportAll() }, "📥 Import" to { importFile() }).lin(t = dp(8)))
    b.addView(dc)

    val ac = card()
    ac.addView(label("MAP DATA AND THANKS", 13f, C.SUB, true))
    ac.addView(label(
        "• Map data © OpenStreetMap contributors (ODbL)\n" +
        "• Terrain: OpenTopoMap (CC-BY-SA), SRTM\n" +
        "• Cycle: CyclOSM, Humanitarian: HOT — tiles by OpenStreetMap France\n" +
        "• Satellite: Sentinel-2 cloudless – s2maps.eu by EOX IT Services GmbH (contains modified Copernicus Sentinel data 2020)\n" +
        "• Hiking routes: waymarkedtrails.org\n" +
        "• Search: Nominatim / OpenStreetMap\n" +
        "• Ground height: OpenTopoData, Open-Elevation\n" +
        "• Routes: FOSSGIS OSRM demo servers\n" +
        "• Google layers: Google Maps Platform Map Tiles API, with your own key\n" +
        "• Map engine: osmdroid (Apache 2.0)", 13f, C.SUB).lin(t = dp(4)))
    ac.addView(label("Yogi Map " + try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "" }, 13f, C.SUB).apply { gravity = Gravity.END }.lin(t = dp(6)))
    b.addView(ac)
}

/** Asks for the person's own Google Maps Platform API key (kept only on this phone). */
fun MainActivity.googleKeyDialog(styleAfter: Int) {
    val col = vbox().apply { setPadding(dp(20), dp(8), dp(20), dp(8)) }
    col.addView(label("Google only allows its maps in apps through its official API, with a key. It is free for normal personal use (Google gives a monthly free amount; you need a Google Cloud account with billing turned on).\n\n" +
        "1. Open console.cloud.google.com and make a project\n" +
        "2. Turn on \"Map Tiles API\"\n" +
        "3. Credentials → Create API key (you can limit it to Map Tiles API)\n" +
        "4. Paste the key here\n\n" +
        "The key stays only on this phone.", 14f, C.SUB))
    val f = field("Google API key (AIza…)", Google.key())
    col.addView(f.lin(t = dp(10)))
    col.addView(button("Open Google Cloud console", C.CARD2, C.ACCENT) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://console.cloud.google.com/apis/library/tile.googleapis.com"))) } catch (_: Exception) {}
    }.lin(t = dp(8)))
    android.app.AlertDialog.Builder(this).setTitle("Google maps key")
        .setView(android.widget.ScrollView(this).apply { addView(col) })
        .setPositiveButton("Save") { _, _ ->
            Store.setStr("gkey", f.text.toString().trim())
            Google.forget()
            if (!Google.hasKey()) { toast("Key removed"); if (Styles.all[styleIndex()].source.google != null) applyStyle(0) }
            else applyStyle(if (styleAfter >= 0) styleAfter else Styles.all.indexOfFirst { it.source.google == "hybrid" })
            if (back != null) layersPanel()
        }
        .setNegativeButton("Cancel", null).show()
}
