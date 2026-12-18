package com.yogi.map

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.atan
import kotlin.math.tan

// ================================================================ coordinate converter

/** Every coordinate format for one point, as (label, text). */
fun allFormats(lat: Double, lon: Double): List<Pair<String, String>> {
    val out = ArrayList<Pair<String, String>>()
    out.add("Decimal degrees" to Geo.dec(lat, lon))
    out.add("Deg Min Sec" to Geo.dms(lat, lon))
    out.add("Deg Decimal min" to Geo.ddm(lat, lon))
    out.add("UTM (WGS84)" to Geo.utm(lat, lon))
    out.add("MGRS" to Geo.mgrs(lat, lon))
    val cm = Geo.mutmCm(lon)
    val m = Geo.mutmXY(lat, lon, cm)
    out.add("Nepal MUTM" to String.format(Locale.US, "CM %d°E\n%.2f E   %.2f N", cm, m[0], m[1]))
    out.add("Nepal lat/lon (Nagarkot)" to Geo.nepalGeo(lat, lon))
    val w = Geo.mercator(lat, lon)
    out.add("Web Mercator (EPSG:3857)" to String.format(Locale.US, "%.2f, %.2f", w[0], w[1]))
    out.add("Plus code" to Geo.plusCode(lat, lon))
    return out
}

fun MainActivity.converterPanel(): Unit = panel("Coordinate converter", sub = true) { b ->
    var mode = Store.int("convMode", 0)   // 0 lat/lon, 1 UTM, 2 Nepal MUTM
    val inCard = card()
    val outCard = card()
    var lat = Double.NaN; var lon = Double.NaN

    fun showResult() {
        outCard.removeAllViews()
        if (lat.isNaN()) { outCard.addView(label("Enter a position above, then press Convert.", 15f, C.SUB)); return }
        outCard.addView(label("RESULT · tap a line to copy it", 13f, C.SUB, true))
        for ((k, v) in allFormats(lat, lon)) {
            val (row, tv) = kv(k, v)
            tv.setTextIsSelectable(false)
            row.setOnClickListener { copy(v.replace('\n', ' ')) }
            tv.setOnClickListener { copy(v.replace('\n', ' ')) }
            outCard.addView(row)
            outCard.addView(divider())
        }
        val fm = fromMe(lat, lon)
        if (fm.isNotEmpty()) outCard.addView(label("📏 $fm", 14f, C.SUB).lin(t = dp(4)))
        val la = lat; val lo = lon
        outCard.addView(buttons("🗺 Show on map" to { goTo(la, lo, 17.0); showPoint(la, lo, "Converted point") },
            "⭐ Save" to { editPoint(null, la, lo, Double.NaN) }).lin(t = dp(8)))
        outCard.addView(buttons("📋 Copy all" to { copy(allFormats(la, lo).joinToString("\n") { it.first + ": " + it.second.replace('\n', ' ') }) },
            "↗ Share" to { shareText(allFormats(la, lo).joinToString("\n") { it.first + ": " + it.second.replace('\n', ' ') }) }).lin(t = dp(6)))
    }

    fun drawInput() {
        inCard.removeAllViews()
        val chips = hbox()
        listOf("Lat / Lon", "UTM", "Nepal MUTM").forEachIndexed { i, s -> chips.addView(chip(s, i == mode) { mode = i; Store.setInt("convMode", i); drawInput() }) }
        inCard.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        val num = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val here = loc
        val src = if (here != null) doubleArrayOf(here.latitude, here.longitude) else doubleArrayOf(map.mapCenter.latitude, map.mapCenter.longitude)
        when (mode) {
            0 -> {
                val f = field("27.7172, 85.3240  or  27°43'02\"N 85°19'26\"E")
                inCard.addView(f.lin(t = dp(6)))
                inCard.addView(label("Decimal, DMS or degrees-minutes. S and W (or minus) for south and west.", 13f, C.SUB).lin(t = dp(4)))
                inCard.addView(button("Convert") {
                    val r = Geo.parseLatLon(f.text.toString())
                    if (r == null) toast("Could not read that position") else { lat = r[0]; lon = r[1]; showResult() }
                }.lin(t = dp(8)))
            }
            1 -> {
                val z = field("Zone, e.g. 45N", "${Geo.utmZone(src[0], src[1])}${if (src[0] < 0) "S" else "N"}")
                val e = field("Easting (m)"); val n = field("Northing (m)")
                e.inputType = num; n.inputType = num
                inCard.addView(z.lin(t = dp(6))); inCard.addView(e.lin(t = dp(6))); inCard.addView(n.lin(t = dp(6)))
                inCard.addView(button("Convert") {
                    val zs = z.text.toString().trim().uppercase(Locale.US)
                    val zone = zs.takeWhile { it.isDigit() }.toIntOrNull()
                    val ev = e.text.toString().replace(',', '.').trim().toDoubleOrNull()
                    val nv = n.text.toString().replace(',', '.').trim().toDoubleOrNull()
                    if (zone == null || zone !in 1..60 || ev == null || nv == null) toast("Please check zone, easting and northing")
                    else { val r = Geo.utmToLatLon(zone, zs.endsWith("S"), ev, nv); lat = r[0]; lon = r[1]; showResult() }
                }.lin(t = dp(8)))
            }
            else -> {
                var cm = Store.int("convCm", Geo.mutmCm(src[1]))
                val cms = hbox()
                fun drawCm() {
                    cms.removeAllViews()
                    for (c in listOf(81, 84, 87)) cms.addView(chip("CM $c°E", c == cm) { cm = c; Store.setInt("convCm", c); drawCm() })
                }
                drawCm()
                inCard.addView(cms.lin(t = dp(6)))
                val e = field("Easting (m), e.g. 630777.91"); val n = field("Northing (m), e.g. 3067220.87")
                e.inputType = num; n.inputType = num
                inCard.addView(e.lin(t = dp(6))); inCard.addView(n.lin(t = dp(6)))
                inCard.addView(label("Nepal Modified UTM: Everest 1830 ellipsoid, Nagarkot datum, scale 0.9999, false easting 500 000 m. West Nepal CM 81°, central 84°, east 87°. Datum shift EPSG:6208 (±0.3 m).", 13f, C.SUB).lin(t = dp(4)))
                inCard.addView(button("Convert") {
                    val ev = e.text.toString().replace(',', '.').trim().toDoubleOrNull()
                    val nv = n.text.toString().replace(',', '.').trim().toDoubleOrNull()
                    if (ev == null || nv == null) toast("Please check easting and northing")
                    else { val r = Geo.mutmToWgs(cm, ev, nv); lat = r[0]; lon = r[1]; showResult() }
                }.lin(t = dp(8)))
            }
        }
        inCard.addView(buttons("📍 My GPS" to {
            val l = loc; if (l == null) toast("No GPS yet") else { lat = l.latitude; lon = l.longitude; showResult() }
        }, "✛ Map centre" to { val c = map.mapCenter; lat = c.latitude; lon = c.longitude; showResult() }).lin(t = dp(6)))
    }
    drawInput()
    showResult()
    b.addView(inCard)
    b.addView(outCard)
}

// ================================================================ unit converter

private class Unit2(val name: String, val factor: Double)

private val lengthUnits = listOf(
    Unit2("mm", 0.001), Unit2("cm", 0.01), Unit2("m", 1.0), Unit2("km", 1000.0),
    Unit2("inch", 0.0254), Unit2("foot", 0.3048), Unit2("US survey ft", 1200.0 / 3937), Unit2("yard", 0.9144),
    Unit2("mile", 1609.344), Unit2("nautical mile", 1852.0), Unit2("chain", 20.1168), Unit2("haat (18 in)", 0.4572))

private val areaUnits = listOf(
    Unit2("m²", 1.0), Unit2("ft²", 0.09290304), Unit2("yd²", 0.83612736), Unit2("hectare", 10000.0), Unit2("km²", 1e6),
    Unit2("acre", 4046.8564224),
    Unit2("ropani", 508.737), Unit2("aana", 31.796), Unit2("paisa", 7.949), Unit2("daam", 1.987),
    Unit2("bigha", 6772.63), Unit2("kattha", 338.63), Unit2("dhur", 16.93))

private val angleUnits = listOf(
    Unit2("degree", 1.0), Unit2("arc-minute", 1.0 / 60), Unit2("arc-second", 1.0 / 3600),
    Unit2("gon / grad", 0.9), Unit2("mil (6400)", 360.0 / 6400), Unit2("radian", 180 / Math.PI))

fun MainActivity.unitsPanel(): Unit = panel("Unit converter", sub = true) { b ->
    var cat = Store.int("unitCat", 0)
    val c = card()
    val out = vbox()
    val chips = hbox()
    val f = field("Value", Store.str("unitVal", "1"))
    f.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
    val fromRow = hbox()
    var from = Store.int("unitFrom$cat", 0)

    fun units(): List<Unit2> = when (cat) { 0 -> lengthUnits; 1 -> areaUnits; else -> angleUnits }

    fun compute() {
        out.removeAllViews()
        val v = f.text.toString().replace(',', '.').trim().toDoubleOrNull()
        Store.setStr("unitVal", f.text.toString())
        if (v == null) { out.addView(label("Type a number", 15f, C.SUB)); return }
        if (cat == 3) {
            // slope: from 0 %, 1 degrees, 2 ratio 1:n, 3 per mille
            val t = when (from) { 0 -> v / 100; 1 -> tan(Math.toRadians(v)); 2 -> if (v != 0.0) 1 / v else Double.NaN; else -> v / 1000 }
            val rows = listOf(
                "Percent" to String.format(Locale.US, "%.4f %%", t * 100),
                "Degrees" to String.format(Locale.US, "%.4f°", Math.toDegrees(atan(t))),
                "Ratio (V:H)" to (if (t != 0.0) String.format(Locale.US, "1 : %.3f", 1 / t) else "flat"),
                "Per mille" to String.format(Locale.US, "%.3f ‰", t * 1000),
                "Rise per 100 m" to String.format(Locale.US, "%.3f m", t * 100))
            for ((k, s) in rows) { val (r, tv) = kv(k, s); r.setOnClickListener { copy(tv.text.toString()) }; out.addView(r) }
            return
        }
        val base = v * units()[from.coerceIn(0, units().size - 1)].factor
        for (u in units()) {
            val x = base / u.factor
            val s = if (Math.abs(x) >= 1e6 || (Math.abs(x) < 1e-3 && x != 0.0)) String.format(Locale.US, "%.6e", x) else String.format(Locale.US, "%,.6f", x).trimEnd('0').trimEnd('.')
            val (r, tv) = kv(u.name, s)
            r.setOnClickListener { copy(tv.text.toString()) }
            out.addView(r)
        }
        if (cat == 1) {
            // ropani-aana-paisa-daam breakdown (hill system) and bigha-kattha-dhur (Terai)
            val daam = base / (508.737 / 256)
            val ro = (daam / 256).toInt(); val aa = ((daam % 256) / 16).toInt(); val pa = ((daam % 16) / 4).toInt(); val da = daam % 4
            val dhur = base / (6772.63 / 400)
            val bi = (dhur / 400).toInt(); val ka = ((dhur % 400) / 20).toInt(); val dh = dhur % 20
            out.addView(divider())
            out.addView(kv("Hill (R-A-P-D)", String.format(Locale.US, "%d-%d-%d-%.2f", ro, aa, pa, da)).first)
            out.addView(kv("Terai (B-K-D)", String.format(Locale.US, "%d-%d-%.2f", bi, ka, dh)).first)
        }
    }

    fun drawFrom() {
        fromRow.removeAllViews()
        val names = if (cat == 3) listOf("%", "degrees", "1 : n", "‰") else units().map { it.name }
        names.forEachIndexed { i, n -> fromRow.addView(chip(n, i == from) { from = i; Store.setInt("unitFrom$cat", i); drawFrom(); compute() }) }
    }

    fun drawCats() {
        chips.removeAllViews()
        listOf("📏 Length", "⬛ Area", "📐 Angle", "⛰ Slope").forEachIndexed { i, s ->
            chips.addView(chip(s, i == cat) { cat = i; Store.setInt("unitCat", i); from = Store.int("unitFrom$i", 0); drawCats(); drawFrom(); compute() })
        }
    }
    drawCats(); drawFrom()
    c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
    c.addView(f.lin(t = dp(8)))
    c.addView(label("From", 13f, C.SUB).lin(t = dp(8)))
    c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(fromRow) })
    b.addView(c)
    val oc = card()
    oc.addView(label("RESULT · tap a line to copy", 13f, C.SUB, true))
    oc.addView(out)
    oc.addView(label("Nepal land: 1 ropani = 16 aana = 64 paisa = 256 daam = 508.74 m² (5476 ft²). 1 bigha = 20 kattha = 400 dhur = 6772.63 m².", 12f, C.SUB).lin(t = dp(8)))
    b.addView(oc)
    f.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) { compute() }
    })
    compute()
}


// ================================================================ COGO inverse: distance and bearing between two points

private class Pick(val name: String, val lat: Double, val lon: Double, val alt: Double)

private fun MainActivity.pickList(): List<Pick> {
    val out = ArrayList<Pick>()
    val l = loc
    if (l != null) out.add(Pick("📍 My GPS position", l.latitude, l.longitude, Fix.alt(l)))
    val c = map.mapCenter
    out.add(Pick("✛ Map centre (crosshair)", c.latitude, c.longitude, Double.NaN))
    for (f in Survey.features) if (f.type == 0) out.add(Pick("📐 " + f.name, f.pts[0].lat, f.pts[0].lon, f.pts[0].alt))
    for (p in Db.points) out.add(Pick("⭐ " + p.name, p.lat, p.lon, p.alt))
    return out
}

fun MainActivity.cogoPanel() {
    var a: Pick? = null
    var b2: Pick? = null
    panel("Point to point (inverse)", sub = true) { b ->
        val c = card()
        val btnA = button("A: choose…", C.CARD2, C.ACCENT) {}
        val btnB = button("B: choose…", C.CARD2, C.ACCENT) {}
        val out = vbox()
        fun calc() {
            out.removeAllViews()
            val p = a; val q = b2
            btnA.text = "A: " + (p?.name ?: "choose…")
            btnB.text = "B: " + (q?.name ?: "choose…")
            if (p == null || q == null) return
            val d = Geo.distance(p.lat, p.lon, q.lat, q.lon)
            val brg = Geo.bearing(p.lat, p.lon, q.lat, q.lon)
            val back = Geo.bearing(q.lat, q.lon, p.lat, p.lon)
            val zone = Geo.utmZone(p.lat, p.lon)
            val pa = Geo.utmXY(p.lat, p.lon, zone, p.lat < 0); val pb = Geo.utmXY(q.lat, q.lon, zone, p.lat < 0)
            val de = pb[0] - pa[0]; val dn = pb[1] - pa[1]
            val grid = Math.sqrt(de * de + dn * dn)
            val gridBrg = (Math.toDegrees(Math.atan2(de, dn)) + 360) % 360
            val rows = ArrayList<Pair<String, String>>()
            rows.add("Distance (ellipsoid)" to String.format(Locale.US, "%.3f m", d))
            rows.add("Grid distance (UTM $zone)" to String.format(Locale.US, "%.3f m", grid))
            rows.add("Bearing A→B (true)" to String.format(Locale.US, "%.4f°  %s", brg, dmsAngle(brg)))
            rows.add("Back bearing B→A" to String.format(Locale.US, "%.4f°  %s", back, dmsAngle(back)))
            rows.add("Grid bearing (UTM)" to String.format(Locale.US, "%.4f°", gridBrg))
            rows.add("ΔE / ΔN (UTM)" to String.format(Locale.US, "%+.3f / %+.3f m", de, dn))
            if (Geo.inNepal(p.lat, p.lon) || Store.int("mutmShow", 0) == 1) {
                val cm = Geo.mutmCm(p.lon)
                val ma = Geo.mutmXY(p.lat, p.lon, cm); val mb = Geo.mutmXY(q.lat, q.lon, cm)
                rows.add("ΔE / ΔN (MUTM $cm°)" to String.format(Locale.US, "%+.3f / %+.3f m", mb[0] - ma[0], mb[1] - ma[1]))
            }
            if (!p.alt.isNaN() && !q.alt.isNaN()) {
                val dh = q.alt - p.alt
                rows.add("Height difference" to String.format(Locale.US, "%+.2f m", dh))
                rows.add("Slope" to String.format(Locale.US, "%.2f %%  (%.2f°)", dh / d * 100, Math.toDegrees(Math.atan2(dh, d))))
                rows.add("Slope distance" to String.format(Locale.US, "%.3f m", Math.sqrt(d * d + dh * dh)))
            }
            for ((k, v) in rows) { val (r, _) = kv(k, v); r.setOnClickListener { copy(v) }; out.addView(r) }
            val pts = listOf(org.osmdroid.util.GeoPoint(p.lat, p.lon), org.osmdroid.util.GeoPoint(q.lat, q.lon))
            setTemp("measure", listOf(line(pts, C.PURPLE, 4f)))
            out.addView(buttons("📋 Copy" to { copy(rows.joinToString("\n") { it.first + ": " + it.second }) },
                "🗺 Show" to { zoomTo(pts) }).lin(t = dp(8)))
        }
        fun choose(setA: Boolean) {
            val list = pickList()
            android.app.AlertDialog.Builder(this).setTitle(if (setA) "Point A" else "Point B")
                .setItems(list.map { it.name }.toTypedArray()) { _, w -> if (setA) a = list[w] else b2 = list[w]; calc() }
                .setNegativeButton("Cancel", null).show()
        }
        btnA.setOnClickListener { choose(true) }
        btnB.setOnClickListener { choose(false) }
        c.addView(btnA); c.addView(btnB.lin(t = dp(6)))
        c.addView(out.lin(t = dp(8)))
        c.addView(label("Distances are on the WGS84 ellipsoid (Vincenty). Grid values are plane UTM coordinates, as AutoCAD uses them.", 12f, C.SUB).lin(t = dp(8)))
        b.addView(c)
        calc()
        onLeave = { setTemp("measure", null) }
    }
}

/** 123°45'06.7" */
fun dmsAngle(v: Double): String {
    val a = Math.abs(v); var d = a.toInt(); var m = ((a - d) * 60).toInt(); var s = ((a - d) * 60 - m) * 60
    if (s >= 59.95) { s = 0.0; m++ }
    if (m >= 60) { m = 0; d++ }
    return String.format(Locale.US, "%d°%02d′%04.1f″", d, m, s)
}


// ================================================================ hydropower: head, power and energy between intake and powerhouse

fun MainActivity.hydroPanel() {
    var a: Pick? = null
    var b2: Pick? = null
    panel("Head & power", sub = true) { b ->
        val c = card()
        c.addView(label("Pick the intake and the powerhouse (survey points, places, GPS or the crosshair). Missing heights come from the terrain model.", 14f, C.SUB))
        val btnA = button("Intake: choose…", C.CARD2, C.ACCENT) {}
        val btnB = button("Powerhouse: choose…", C.CARD2, C.ACCENT) {}
        val num = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        val q = field("Design flow Q (m³/s)", Store.str("hpQ", "")).apply { inputType = num }
        val eff = field("Overall efficiency (%)", Store.str("hpEff", "85")).apply { inputType = num }
        val loss = field("Head loss (% of gross head)", Store.str("hpLoss", "5")).apply { inputType = num }
        val pf = field("Plant factor (%)", Store.str("hpPf", "60")).apply { inputType = num }
        val out = vbox()
        fun calc() {
            out.removeAllViews()
            val p = a; val r = b2
            btnA.text = "Intake: " + (p?.name ?: "choose…"); btnB.text = "Powerhouse: " + (r?.name ?: "choose…")
            if (p == null || r == null) return
            out.addView(label("Reading heights…", 14f, C.SUB))
            bg {
                val za = if (!p.alt.isNaN()) p.alt else Dem.elevation(p.lat, p.lon) ?: Double.NaN
                val zb = if (!r.alt.isNaN()) r.alt else Dem.elevation(r.lat, r.lon) ?: Double.NaN
                ui {
                    out.removeAllViews()
                    if (za.isNaN() || zb.isNaN()) { out.addView(label("A height is missing and the terrain model could not be reached (offline?).", 14f, C.RED)); return@ui }
                    Store.setStr("hpQ", q.text.toString()); Store.setStr("hpEff", eff.text.toString()); Store.setStr("hpLoss", loss.text.toString()); Store.setStr("hpPf", pf.text.toString())
                    val hg = za - zb
                    val L = Geo.distance(p.lat, p.lon, r.lat, r.lon)
                    val rows = ArrayList<Pair<String, String>>()
                    rows.add("Intake level" to String.format(Locale.US, "%.1f m%s", za, if (p.alt.isNaN()) " (terrain model)" else ""))
                    rows.add("Powerhouse level" to String.format(Locale.US, "%.1f m%s", zb, if (r.alt.isNaN()) " (terrain model)" else ""))
                    rows.add("Gross head" to String.format(Locale.US, "%.1f m", hg))
                    rows.add("Straight distance" to distText(L))
                    if (hg > 0) rows.add("Length / head" to String.format(Locale.US, "%.1f", L / hg))
                    val qv = q.text.toString().replace(',', '.').toDoubleOrNull()
                    val e = (eff.text.toString().replace(',', '.').toDoubleOrNull() ?: 85.0) / 100
                    val hn = hg * (1 - (loss.text.toString().replace(',', '.').toDoubleOrNull() ?: 5.0) / 100)
                    val f = (pf.text.toString().replace(',', '.').toDoubleOrNull() ?: 60.0) / 100
                    if (qv != null && qv > 0 && hg > 0) {
                        val kw = 9.81 * qv * hn * e
                        rows.add("Net head" to String.format(Locale.US, "%.1f m", hn))
                        rows.add("Power P = 9.81·Q·Hn·η" to if (kw >= 1000) String.format(Locale.US, "%.2f MW", kw / 1000) else String.format(Locale.US, "%.0f kW", kw))
                        rows.add("Energy a year" to String.format(Locale.US, "%.2f GWh", kw * 8760 * f / 1e6))
                    } else if (hg <= 0) rows.add("Note" to "The powerhouse is not lower than the intake")
                    for ((k, v) in rows) { val (row, _) = kv(k, v, k.startsWith("Power") || k == "Gross head"); row.setOnClickListener { copy(v) }; out.addView(row) }
                    setTemp("measure", listOf(line(listOf(org.osmdroid.util.GeoPoint(p.lat, p.lon), org.osmdroid.util.GeoPoint(r.lat, r.lon)), C.ACCENT, 4f)))
                    out.addView(buttons("🌊 River flow at intake" to { riverPanel(p.lat, p.lon) }, "📈 Profile" to { profilePanel("intake to powerhouse", listOf(doubleArrayOf(p.lat, p.lon), doubleArrayOf(r.lat, r.lon))) }).lin(t = dp(8)))
                    out.addView(buttons("📋 Copy all" to { copy(rows.joinToString("\n") { it.first + ": " + it.second }) }).lin(t = dp(6)))
                }
            }
        }
        fun choose(intake: Boolean) {
            val list = pickList()
            android.app.AlertDialog.Builder(this).setTitle(if (intake) "Intake" else "Powerhouse")
                .setItems(list.map { it.name }.toTypedArray()) { _, w -> if (intake) a = list[w] else b2 = list[w]; calc() }
                .setNegativeButton("Cancel", null).show()
        }
        btnA.setOnClickListener { choose(true) }; btnB.setOnClickListener { choose(false) }
        c.addView(btnA.lin(t = dp(8))); c.addView(btnB.lin(t = dp(6)))
        c.addView(q.lin(t = dp(8))); c.addView(eff.lin(t = dp(6))); c.addView(loss.lin(t = dp(6))); c.addView(pf.lin(t = dp(6)))
        c.addView(button("Calculate") { calc() }.lin(t = dp(8)))
        c.addView(out.lin(t = dp(8)))
        c.addView(label("For a first look only: phone GPS heights are ±5–15 m and the terrain model ±10–16 m. Use a proper survey for design.", 12f, C.SUB).lin(t = dp(8)))
        b.addView(c)
        onLeave = { setTemp("measure", null) }
    }
}
