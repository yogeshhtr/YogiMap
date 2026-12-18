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
        c.addView(label("${Brand.name} needs your location to show where you are, your coordinates and height, and to record routes. It stays on your phone.", 15f, C.SUB).lin(t = dp(6)))
        c.addView(button("Allow location") { askLocation() }.lin(t = dp(10)))
        b.addView(c)
        return@panel
    }
    val c = card()
    val (r1, vDec) = kv("Lat, Lon", "waiting for GPS…", true)
    val (r2, vDms) = kv("DMS", "–")
    val (r3, vUtm) = kv("UTM", "–")
    val (r4, vPlus) = kv("Plus code", "–")
    val (rMg, vMg) = kv("MGRS", "–")
    val (rMu, vMu) = kv("Nepal MUTM", "–")
    val (r5, vAlt) = kv("Altitude", "–", true)
    val (r6, vAcc) = kv("Accuracy", "–")
    val (r7, vSpd) = kv("Speed", "–")
    val (r8, vBrg) = kv("Heading", "–")
    val (r9, vSat) = kv("Satellites", "–")
    val (r10, vSys) = kv("Systems", "–")
    val (r11, vFix) = kv("Fix", "–")
    for (r in listOf(r1, r2, r3, rMg, rMu, r4)) c.addView(r)
    c.addView(divider())
    for (r in listOf(r5, r6, r7, r8)) c.addView(r)
    c.addView(divider())
    for (r in listOf(r9, r10, r11)) c.addView(r)
    b.addView(c)
    val acts = card()
    acts.addView(button("📍 Save point in " + Projects.current().name) { quickPoint() }.lin(b = dp(6)))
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
            vMg.text = Geo.mgrs(l.latitude, l.longitude)
            val showMu = Geo.showMutm(l.latitude, l.longitude)
            rMu.visibility = if (showMu) android.view.View.VISIBLE else android.view.View.GONE
            if (showMu) vMu.text = Geo.mutm(l.latitude, l.longitude)
            vAlt.text = if (!l.hasAltitude()) "–" else {
                String.format(Locale.US, "%.0f m %s", Fix.alt(l), Fix.altKind(l))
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
        k.addView(kv("MGRS", Geo.mgrs(lat, lon)).first)
        if (Geo.showMutm(lat, lon)) k.addView(kv("Nepal MUTM", Geo.mutm(lat, lon)).first)
        k.addView(kv("Plus code", Geo.plusCode(lat, lon)).first)
        if (saved != null && !saved.alt.isNaN()) k.addView(kv("GPS height", String.format(Locale.US, "%.0f m", saved.alt)).first)
        val (er, ev) = kv("Ground (terrain model)", "checking…")
        k.addView(er)
        b.addView(k)

        val a = card()
        a.addView(button("➕ Add to project: " + Projects.current().name) {
            attributesDialog(null, 0, arrayListOf(SPt(lat, lon, saved?.alt ?: Double.NaN, Double.NaN, 0)), saved?.name ?: "")
        }.lin(b = dp(6)))
        a.addView(buttons(
            (if (saved == null) "⭐ Save" else "✎ Edit") to { editPoint(saved, lat, lon, saved?.alt ?: Double.NaN) },
            "🧭 Route" to { routePanel(lat, lon, saved?.name ?: title) }))
        a.addView(buttons("💧 Catchment here" to { catchmentPanel(lat, lon) }, "🌦 Weather" to { weatherPanel(lat, lon) }).lin(t = dp(6)))
        a.addView(buttons("🌊 River flow" to { riverPanel(lat, lon) }, "🌍 3D here" to { openEarth(lat, lon, 14.0) }).lin(t = dp(6)))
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
                .setPositiveButton("Delete") { _, _ -> Db.deletePoint(saved); refreshPoints(); showTab(MainActivity.T_PLACES) }
                .setNegativeButton("Cancel", null).show()
        }, textColor = C.RED).lin(t = dp(6)))
        b.addView(a)

        bg {
            val s = try { Net.reverse(lat, lon) } catch (_: Exception) { null }
            ui { addr.text = s ?: "Address not available (offline?)" }
            ui { terrainLine(lat, lon) { t -> ev.text = t } }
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
        f.postDelayed({ (getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(f, InputMethodManager.SHOW_IMPLICIT) }, 200)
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
        var group = ""
        Styles.all.forEachIndexed { i, s ->
            if (s.group != group) {
                group = s.group
                b.addView(label(group.uppercase(java.util.Locale.US), 13f, C.SUB, true).lin(l = dp(18), t = dp(10), b = dp(4)))
            }
            val sel = i == styleIndex()
            val row = hbox().apply {
                background = ripple(if (sel) 0xFFE5F0FF.toInt() else C.CARD, 12f)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                val v = vbox()
                v.addView(label((if (sel) "✓ " else "") + s.title, 17f, if (sel) C.ACCENT else C.TEXT, true))
                v.addView(label(s.about, 14f, C.SUB))
                addView(v.lin(0, WRAP, 1f))
                if (s.group == "My layers") addView(label("✕", 18f, C.SUB, true).apply {
                    setPadding(dp(10), dp(4), dp(4), dp(4))
                    setOnClickListener {
                        android.app.AlertDialog.Builder(this@layersPanel).setTitle("Remove \"${s.title}\"?")
                            .setPositiveButton("Remove") { _, _ -> if (i == styleIndex()) applyStyle(0); Custom.remove(s.title); applyStyle(styleIndex()); layersPanel() }
                            .setNegativeButton("Cancel", null).show()
                    }
                })
                setOnClickListener { applyStyle(i); layersPanel() }
            }
            b.addView(row.lin(l = dp(12), r = dp(12), b = dp(6)))
        }
        val c = card()
        c.addView(label("ON TOP OF THE MAP", 13f, C.SUB, true))
        fun toggle(t: String, on: Boolean, f: (Boolean) -> Unit) {
            val r = hbox()
            r.addView(label(t, 16f).lin(0, WRAP, 1f))
            r.addView(chip(if (on) "On" else "Off", on) { f(!on); layersPanel() })
            c.addView(r.lin(t = dp(6)))
        }
        for (o in Styles.overlays) toggle(o.title, overlayOn(o.id)) { setOverlay(o.id, it) }
        toggle("📐 Survey features", Store.bool("showSurvey", true)) { Store.setBool("showSurvey", it); map.invalidate() }
        toggle("🏷 Survey names", Store.bool("labels", true)) { Store.setBool("labels", it); map.invalidate() }
        toggle("⭐ My places", Store.bool("showPts", true)) { Store.setBool("showPts", it); refreshPoints() }
        toggle("🔄 Turn map with two fingers", Store.bool("rotate", true)) { Store.setBool("rotate", it); restartRotate(it) }
        b.addView(c)
        val fc = card()
        fc.addView(label("MY FILES (KML / KMZ)", 13f, C.SUB, true))
        for (l in KmlLayers.list) {
            val r = hbox()
            r.addView(label("📄 " + l.name, 16f, C.ACCENT, true).apply { setOnClickListener { kmlPanel(l); zoomKml(l) } }.lin(0, WRAP, 1f))
            r.addView(chip(if (l.shown) "On" else "Off", l.shown) { l.shown = !l.shown; KmlLayers.save(); rebuildOverlays(); layersPanel() })
            fc.addView(r.lin(t = dp(6)))
        }
        fc.addView(button("📂 Open KML / KMZ file") { importFile() }.lin(t = dp(8)))
        b.addView(fc)
        val ec = card()
        ec.addView(label("3D EARTH", 13f, C.SUB, true))
        ec.addView(label("A turning globe with real mountains in 3D, satellite pictures and your survey — like Google Earth, from open data.", 14f, C.SUB).lin(t = dp(4)))
        ec.addView(button("🌍 Open 3D Earth here") { openEarth() }.lin(t = dp(8)))
        b.addView(ec)
        val kc = card()
        kc.addView(label("MY LAYERS (LIKE QGIS QUICKMAPSERVICES)", 13f, C.SUB, true))
        kc.addView(label("Add any XYZ tile layer you use in QGIS: paste its URL, or import the file from QGIS → Browser → XYZ Tiles → right-click → Save Connections.", 14f, C.SUB).lin(t = dp(4)))
        kc.addView(button("🔍 Search QuickMapServices (NextGIS)") { qmsPanel() }.lin(t = dp(8)))
        kc.addView(buttons("＋ Add XYZ URL" to { addLayerDialog() }, "📥 Import from QGIS" to { importFile("layers") }).lin(t = dp(8)))
        kc.addView(label("You are responsible for following the terms of layers you add yourself. Some providers (e.g. Google, Bing) do not allow their tiles in other apps.", 12f, C.SUB).lin(t = dp(8)))
        b.addView(kc)
    }
}

fun MainActivity.restartRotate(on: Boolean) {
    for (o in map.overlays) if (o is org.osmdroid.views.overlay.gestures.RotationGestureOverlay) o.isEnabled = on
    if (!on) { map.mapOrientation = 0f; map.invalidate() }
}

/** Add an XYZ tile layer by URL, as in QGIS "XYZ Tiles". */
fun MainActivity.addLayerDialog() {
    val col = vbox().apply { setPadding(dp(20), dp(8), dp(20), dp(8)) }
    val name = field("Name, e.g. My survey basemap")
    val url = field("https://…/{z}/{x}/{y}.png")
    val maxz = field("Max zoom (default 19)", "19")
    maxz.inputType = android.text.InputType.TYPE_CLASS_NUMBER
    col.addView(name); col.addView(url.lin(t = dp(8))); col.addView(maxz.lin(t = dp(8)))
    col.addView(label("Supported: {z} {x} {y}, {-y} for TMS, {q} for quadkey, {s} for a/b/c sub-domains.", 13f, C.SUB).lin(t = dp(8)))
    android.app.AlertDialog.Builder(this).setTitle("Add map layer")
        .setView(android.widget.ScrollView(this).apply { addView(col) })
        .setPositiveButton("Add") { _, _ ->
            val n = name.text.toString().trim().ifBlank { "My layer" }
            if (Custom.add(n, url.text.toString(), maxz.text.toString().toIntOrNull() ?: 19)) {
                applyStyle(Styles.all.indexOfFirst { it.title == n }); toast("Added")
            } else toast("The URL must start with http and contain {z}")
            if (back != null) layersPanel()
        }
        .setNegativeButton("Cancel", null).show()
}

// ---------------------------------------------------------------- compass
fun MainActivity.compassPanel(): Unit = panel("Compass") { b ->
    if (!hasCompass()) {
        b.addView(label("This phone has no compass sensor. The heading is shown from GPS while you move.", 16f, C.SUB).lin(l = dp(18), r = dp(18), t = dp(8)))
    }
    val c = card()
    val dial = CompassView(this)
    c.addView(dial, LinearLayout.LayoutParams(MATCH, dp(280)))
    val big = label("–", 40f, C.TEXT, true).apply { gravity = Gravity.CENTER }
    c.addView(big)
    val small = label("", 15f, C.SUB).apply { gravity = Gravity.CENTER }
    c.addView(small)
    b.addView(c)
    var hold = false
    var magnetic = Store.bool("magnetic", false)
    val k = card()
    val (r1, vBack) = kv("Back bearing", "–")
    val (r2, vDecl) = kv("Magnetic declination", "–")
    val (r3, vAcc) = kv("Sensor accuracy", "–")
    val (r4, vTarget) = kv("Target", "none")
    for (r in listOf(r1, r2, r3, r4)) k.addView(r)
    val modeRow = hbox()
    fun drawMode() {
        modeRow.removeAllViews()
        modeRow.addView(chip("True north", !magnetic) { magnetic = false; Store.setBool("magnetic", false); drawMode() })
        modeRow.addView(chip("Magnetic north", magnetic) { magnetic = true; Store.setBool("magnetic", true); drawMode() })
    }
    drawMode()
    k.addView(modeRow.lin(t = dp(6)))
    val holdBtn = button("✋ Hold reading", C.CARD2, C.ACCENT) {}
    holdBtn.setOnClickListener { hold = !hold; holdBtn.text = if (hold) "▶ Release" else "✋ Hold reading" }
    k.addView(buttons("🎯 Choose target" to { chooseTarget() }, "✕ No target" to { compassTarget = null }).lin(t = dp(6)))
    k.addView(holdBtn.lin(t = dp(6)))
    k.addView(label("Hold the phone flat, away from metal, cars and power lines. If the accuracy is low, move the phone in a figure 8 a few times. To take a bearing, point the top of the phone at the object.", 13f, C.SUB).lin(t = dp(8)))
    b.addView(k)
    compassLive = {
        if (!hold) {
            var hd = if (magnetic) magHeading else heading
            val l = loc
            if (hd.isNaN() && l != null && l.hasBearing() && l.speed > 0.7f) hd = l.bearing
            dial.heading = if (hd.isNaN()) Float.NaN else hd
            val t = compassTarget
            if (t != null && l != null) {
                var tb = Geo.bearing(l.latitude, l.longitude, t.second, t.third).toFloat()
                if (magnetic) tb -= declination
                dial.target = ((tb % 360) + 360) % 360
                vTarget.text = t.first + " · " + distText(Geo.distance(l.latitude, l.longitude, t.second, t.third)) +
                    String.format(java.util.Locale.US, " at %.0f°", dial.target)
            } else { dial.target = Float.NaN; vTarget.text = if (t != null) t.first + " (waiting for GPS)" else "none" }
            if (!hd.isNaN()) {
                big.text = String.format(java.util.Locale.US, "%.0f° %s", hd, Geo.compass(hd.toDouble()))
                small.text = (if (magnetic) "magnetic north" else "true north") + String.format(java.util.Locale.US, " · %.0f mils", hd * 6400 / 360.0)
                vBack.text = String.format(java.util.Locale.US, "%.0f°", (hd + 180) % 360)
            }
            vDecl.text = String.format(java.util.Locale.US, "%.1f° %s", Math.abs(declination), if (declination >= 0) "E" else "W")
            vAcc.text = when (headingAcc) { 3 -> "High ✓"; 2 -> "Medium"; 1 -> "Low — move in a figure 8"; 0 -> "Unreliable — move in a figure 8"; else -> "–" }
            dial.invalidate()
        }
    }
    compassLive?.invoke()
    onLeave = { compassLive = null }
}

fun MainActivity.chooseTarget() {
    val names = ArrayList<String>(); val tgts = ArrayList<Triple<String, Double, Double>>()
    for (p in Db.points) { names.add("⭐ " + p.name); tgts.add(Triple(p.name, p.lat, p.lon)) }
    for (f in Survey.features) if (f.type == 0) { names.add("📍 " + f.name); tgts.add(Triple(f.name, f.pts[0].lat, f.pts[0].lon)) }
    val c = map.mapCenter
    names.add(0, "✛ Centre of the map"); tgts.add(0, Triple("Map centre", c.latitude, c.longitude))
    android.app.AlertDialog.Builder(this).setTitle("Point the compass at")
        .setItems(names.toTypedArray()) { _, w -> compassTarget = tgts[w] }
        .setNegativeButton("Cancel", null).show()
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
    tool("📐", "Project (field survey)", "Points, photos, lines and tracks; export to KMZ, DXF, GIS") { showTab(MainActivity.T_SURVEY) }
    tool("🎯", "Follow layout", "Chainage and offset along a design line") { layoutChooser() }
    tool("⚡", "Head & power", "Gross head, power and yearly energy from two points") { hydroPanel() }
    tool("📏", "Measure distance and area", "Tap points on the map: length, area, ropani") { measurePanel() }
    tool("🧭", "Compass", "Bearing, back bearing, target, mils") { showTab(MainActivity.T_COMPASS) }
    tool("🔍", "Search places", "Find a town, shop, temple, address") { searchPanel("") }
    tool("🔁", "Coordinate converter", "Lat/Lon ⇄ DMS ⇄ UTM ⇄ MGRS ⇄ Nepal MUTM (Nagarkot)") { converterPanel() }
    tool("📐", "Point to point (inverse)", "Distance, bearing, ΔE ΔN, slope between two points") { cogoPanel() }
    tool("🧮", "Unit converter", "Length, area (ropani, bigha), angle, slope") { unitsPanel() }
    tool("🎯", "Go to coordinates", "Decimal degrees or UTM") { gotoPanel() }
    tool("🚗", "Route", "Long-press a place, then tap Route") { toast("Long-press the place you want to go to, then tap 🧭 Route") }
    tool("🗺", "Map styles", "OSM, topo, satellite, NASA, your own QGIS layers") { layersPanel() }
    tool("🔍", "QuickMapServices", "Search the NextGIS catalogue of map layers, as in QGIS") { qmsPanel() }
    tool("🌍", "3D Earth", "Globe with 3D mountains and satellite pictures") { openEarth() }
    tool("🛰", "Satellite data", "Daily images, floods, NDVI, weather, river flow, catchments") { showTab(MainActivity.T_SAT) }
    tool("📂", "Open KML / KMZ, GPX or CSV", "Drawings from Google Earth, AutoCAD, QGIS; places and tracks") { importFile() }
    tool("📤", "Export for GIS / AutoCAD", "Shapefile, DXF, GeoJSON, KML, CSV") { exportDialog() }
    tool("🌏", "Open in Google Earth app", "Your survey, places and tracks as KML") { openInGoogleEarth() }
    tool("💧", "Catchment (watershed)", "Area draining to the map centre, Tc, export") { val c = map.mapCenter; catchmentPanel(c.latitude, c.longitude) }
    tool("🏞", "Volume / reservoir capacity", "Cut/fill and area–capacity curve of a survey area") { volumePanel() }
    tool("👁", "Line of sight / radio link", "Visibility over terrain with Fresnel zone") { losPanel() }
    tool("📈", "Elevation profile", "Along a line, track or measurement") { profileChooser() }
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
                0 -> exportFile("${Brand.file}-$d.gpx", "application/gpx+xml", Files.gpx(Db.points, tr))
                1 -> exportFile("${Brand.file}-$d.kml", "application/vnd.google-earth.kml+xml", Files.kml(Db.points, tr))
                else -> exportFile("${Brand.file}-places-$d.csv", "text/csv", Files.csv(Db.points))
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
    val u = card()
    u.addView(label("UTM (WGS84)", 15f, C.SUB, true))
    val here = loc
    val zf = field("Zone, e.g. 45N", if (here != null) "${Geo.utmZone(here.latitude, here.longitude)}${if (here.latitude < 0) "S" else "N"}" else "45N")
    val ef = field("Easting (m), e.g. 334567.12")
    val nf = field("Northing (m), e.g. 3065432.45")
    ef.inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
    nf.inputType = ef.inputType
    u.addView(zf.lin(t = dp(6))); u.addView(ef.lin(t = dp(8))); u.addView(nf.lin(t = dp(8)))
    u.addView(button("Go to UTM point") {
        val zs = zf.text.toString().trim().uppercase(Locale.US)
        val zone = zs.takeWhile { it.isDigit() }.toIntOrNull()
        val south = zs.endsWith("S")
        val e = ef.text.toString().trim().replace(',', '.').toDoubleOrNull()
        val n = nf.text.toString().trim().replace(',', '.').toDoubleOrNull()
        if (zone == null || zone !in 1..60 || e == null || n == null || e !in 100000.0..900000.0 || n !in 0.0..10000000.0) toast("Please check zone, easting and northing")
        else { val ll = Geo.utmToLatLon(zone, south, e, n); goTo(ll[0], ll[1], 17.0); showPoint(ll[0], ll[1], "UTM point") }
    }.lin(t = dp(10)))
    u.addView(label("Zone letter: N for the northern half of the world, S for the southern. Nepal is 44N–45N, India 42N–47N.", 13f, C.SUB).lin(t = dp(6)))
    b.addView(u)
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
        c.addView(buttons("📈 Elevation profile" to { if (measurePts.size < 2) toast("Add at least 2 points") else { val pts = measurePts.map { doubleArrayOf(it.latitude, it.longitude) }; profilePanel("measured line", pts) } }).lin(t = dp(6)))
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
    fun section(title: String): LinearLayout { val c = card(); c.addView(label(title, 13f, C.SUB, true)); b.addView(c); return c }
    fun row(c: LinearLayout, t: String, opts: List<String>, sel: Int, f: (Int) -> Unit) {
        c.addView(label(t, 15f, C.SUB).lin(t = dp(8)))
        val r = hbox()
        opts.forEachIndexed { i, o -> r.addView(chip(o, i == sel) { f(i); settingsPanel() }) }
        c.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) })
    }
    val g = section("GENERAL")
    row(g, "Text size", listOf("Normal", "Large", "Extra large"), Store.int("text", 1)) { Store.setInt("text", it) }
    row(g, "Keep screen on while recording", listOf("No", "Yes"), if (Store.bool("screenOn", false)) 1 else 0) { Store.setBool("screenOn", it == 1) }

    val s = section("SURVEY ACCURACY")
    val accs = listOf(5, 10, 20, 50)
    row(s, "Show Nepal MUTM (Nagarkot) coordinates", listOf("Inside Nepal", "Always", "Never"), Store.int("mutmShow", 0)) { Store.setInt("mutmShow", it) }
    row(s, "Ignore GPS readings worse than", accs.map { "±$it m" }, accs.indexOf(Store.int("maxAcc", 20)).coerceAtLeast(0)) { Store.setInt("maxAcc", accs[it]) }
    val steps = listOf(2, 5, 10, 25)
    row(s, "Walk mode: a corner every", steps.map { "$it m" }, steps.indexOf(Store.int("autoStep", 5)).coerceAtLeast(0)) { Store.setInt("autoStep", steps[it]) }
    val th = listOf(5, 10, 25, 50)
    row(s, "Text height in DXF", th.map { String.format(java.util.Locale.US, "%.1f m", it / 10.0) }, th.indexOf(Store.int("dxfText", 10)).coerceAtLeast(0)) { Store.setInt("dxfText", th[it]) }
    s.addView(buttons(String.format(java.util.Locale.US, "Pole height: %.2f m", Survey.pole) to { poleDialog() }).lin(t = dp(8)))
    s.addView(label("For best results: let the GPS settle for a minute outdoors, average 30–60 s per point, and keep the phone still. Phone GPS is usually ±2–5 m; heights are less accurate than positions.", 13f, C.SUB).lin(t = dp(8)))

    val vq = section("VIDEOS ON POINTS")
    row(vq, "Make videos smaller after saving", listOf("Small (480p)", "Better (720p)", "Leave as recorded"), Videos.quality.coerceIn(0, 2)) { Store.setInt("videoQ", it) }
    vq.addView(label("About 8 MB a minute for Small and 16 MB for Better; phones often record 100 MB or more a minute. It runs while ${Brand.name} is open.", 13f, C.SUB).lin(t = dp(6)))

    val o = section("OFFLINE MAPS")
    val sizes = listOf(200, 500, 1000, 2000)
    row(o, "Storage for map areas you have viewed", sizes.map { if (it < 1000) "$it MB" else "${it / 1000} GB" },
        sizes.indexOf(Store.int("cacheMb", 500)).coerceAtLeast(0)) { Store.setInt("cacheMb", sizes[it]); toast("Used next time ${Brand.name} starts") }
    val used = label("Measuring…", 15f)
    o.addView(used.lin(t = dp(6)))
    o.addView(label("Every map area you look at is kept on the phone, so it shows without internet. Before a field trip, look over the area at the zoom levels you need while on Wi-Fi.", 14f, C.SUB).lin(t = dp(4)))
    o.addView(buttons("Clear saved map pictures" to {
        android.app.AlertDialog.Builder(this).setTitle("Clear saved map pictures?").setMessage("Your places, survey and tracks are not touched.")
            .setPositiveButton("Clear") { _, _ ->
                try { org.osmdroid.tileprovider.modules.SqlTileWriter().purgeCache() } catch (_: Exception) {}
                toast("Cleared"); settingsPanel()
            }.setNegativeButton("Cancel", null).show()
    }).lin(t = dp(8)))
    bg {
        val n = File(filesDir, "osmdroid").walkTopDown().filter { it.isFile }.sumOf { it.length() }
        ui { used.text = "Saved map pictures: " + size(n) }
    }


    val d = section("YOUR DATA")
    d.addView(label("${Survey.features.size} survey features · ${Db.points.size} places · ${Db.tracks.size} tracks. Everything stays on this phone.", 15f).lin(t = dp(4)))
    d.addView(buttons("📤 GIS / CAD" to { exportDialog() }, "📤 GPX" to { exportAll() }, "📥 Import" to { importFile() }).lin(t = dp(8)))

    val ab = section("ABOUT")
    ab.addView(label(Brand.name + " " + try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "" }, 20f, C.TEXT, true).lin(t = dp(4)))
    fun link(t: String, url: String) = label(t, 16f, C.ACCENT, true).apply {
        setPadding(0, dp(6), 0, dp(6))
        setOnClickListener { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {} }
    }
    if (Brand.htr) {
        ab.addView(label("Made for", 14f, C.SUB).lin(t = dp(8)))
        ab.addView(label(Brand.COMPANY, 16f, C.TEXT, true))
        ab.addView(link("🌐 htr.com.np", Brand.COMPANY_WEB))
    }
    ab.addView(label("Made by", 14f, C.SUB).lin(t = dp(8)))
    ab.addView(label(Brand.AUTHOR, 16f, C.TEXT, true))
    ab.addView(link("🌐 yogeshsn.com.np", Brand.AUTHOR_WEB))
    ab.addView(label("Field survey, layouts, GPS points with photos and videos, KMZ/DXF export, Nepal MUTM, catchments and terrain tools.", 13f, C.SUB).lin(t = dp(6)))

    val a = section("MAP DATA AND THANKS")
    a.addView(label(
        "• Map data © OpenStreetMap contributors (ODbL)\n" +
        "• Topographic: OpenTopoMap (CC-BY-SA), SRTM\n" +
        "• Cycle: CyclOSM, Humanitarian: HOT — tiles by OpenStreetMap France\n" +
        "• Satellite: Sentinel-2 cloudless – s2maps.eu by EOX IT Services GmbH (contains modified Copernicus Sentinel data 2023)\n" +
        "• NASA: imagery from NASA EOSDIS GIBS (Blue Marble, ASTER GDEM, VIIRS)\n" +
        "• USGS: The National Map (public domain)\n" +
        "• Hiking: waymarkedtrails.org · Railways: OpenRailwayMap\n" +
        "• Search: Nominatim / OpenStreetMap\n" +
        "• Ground height: OpenTopoData, Open-Elevation\n" +
        "• Routes: FOSSGIS OSRM demo servers\n" +
        "• Esri satellite: Powered by Esri. Source: Esri, Vantor, Earthstar Geographics, and the GIS User Community\n" +
        "• Satellite data: NASA GIBS / EONET, JRC Global Surface Water, USGS earthquakes\n" +
        "• Weather, river flow, air quality, rainfall: Open-Meteo (CC BY 4.0), GloFAS / Copernicus\n" +
        "• Terrain (3D and analysis): AWS Terrain Tiles (Mapzen; SRTM, GMTED, ETOPO1 and others)\n" +
        "• 3D Earth: MapLibre GL JS (BSD)\n" +
        "• Map engine: osmdroid (Apache 2.0)", 13f, C.SUB).lin(t = dp(4)))
}
