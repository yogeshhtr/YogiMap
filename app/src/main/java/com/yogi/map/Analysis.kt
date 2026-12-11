package com.yogi.map

import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polygon
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A picture laid on the map between two corners (catchments, change maps). */
class BitmapOverlay(private val bmp: Bitmap, private val north: Double, private val west: Double,
                    private val south: Double, private val east: Double,
                    /** Degrees anticlockwise, as in KML. */ private val turn: Float = 0f) : Overlay() {
    private val p1 = Point(); private val p2 = Point()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val r = RectF()
    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        val pj = map.projection
        pj.toPixels(GeoPoint(north, west), p1); pj.toPixels(GeoPoint(south, east), p2)
        r.set(p1.x.toFloat(), p1.y.toFloat(), p2.x.toFloat(), p2.y.toFloat())
        if (turn == 0f) c.drawBitmap(bmp, null, r, paint)
        else { c.save(); c.rotate(-turn, r.centerX(), r.centerY()); c.drawBitmap(bmp, null, r, paint); c.restore() }
    }
}

/** Terrain profile with an optional sight line and Fresnel zone. */
class ProfileView(ctx: Context) : View(ctx) {
    var d = DoubleArray(0)
    var e = DoubleArray(0)
    /** Sight line heights (same length as d), or empty. */
    var sight = DoubleArray(0)
    var fresnel = DoubleArray(0)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.SUB }

    override fun onDraw(c: Canvas) {
        if (d.size < 2) return
        val den = resources.displayMetrics.density
        val all = e.toList() + sight.toList() + sight.indices.map { sight[it] - (fresnel.getOrNull(it) ?: 0.0) }
        val lo = all.minOrNull()!!; val hi = all.maxOrNull()!!
        val span = max(hi - lo, 10.0)
        val top = 18 * den; val bottom = height - 16 * den
        val dmax = d.last()
        fun x(v: Double) = (v / dmax * width).toFloat()
        fun y(v: Double) = (bottom - (v - lo) / span * (bottom - top)).toFloat()
        val path = Path()
        path.moveTo(0f, bottom)
        for (i in d.indices) path.lineTo(x(d[i]), y(e[i]))
        path.lineTo(width.toFloat(), bottom); path.close()
        p.style = Paint.Style.FILL; p.color = 0x5534C759
        c.drawPath(path, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2 * den; p.color = 0xFF2E7D32.toInt()
        val line = Path()
        for (i in d.indices) if (i == 0) line.moveTo(x(d[i]), y(e[i])) else line.lineTo(x(d[i]), y(e[i]))
        c.drawPath(line, p)
        if (sight.size == d.size) {
            if (fresnel.size == d.size) {
                p.color = 0x55FF9500; p.strokeWidth = 1.5f * den
                val fz = Path()
                for (i in d.indices) if (i == 0) fz.moveTo(x(d[i]), y(sight[i] - fresnel[i])) else fz.lineTo(x(d[i]), y(sight[i] - fresnel[i]))
                c.drawPath(fz, p)
            }
            p.color = C.ACCENT; p.strokeWidth = 2 * den
            c.drawLine(x(d[0]), y(sight[0]), x(d.last()), y(sight.last()), p)
        }
        t.textSize = 11 * den * textScale
        c.drawText(String.format(Locale.US, "%.0f m", hi), 4 * den, 12 * den, t)
        c.drawText(String.format(Locale.US, "%.0f m", lo), 4 * den, height - 3 * den, t)
        val dl = distText(dmax)
        c.drawText(dl, width - t.measureText(dl) - 4 * den, height - 3 * den, t)
    }
}

// ---------------------------------------------------------------- terrain at a point (used in point panels)
fun MainActivity.terrainLine(lat: Double, lon: Double, done: (String) -> Unit) {
    bg {
        val e = Dem.elevation(lat, lon)
        val sa = Dem.slopeAspect(lat, lon)
        val txt = if (e == null) null else String.format(Locale.US, "%.0f m", e) +
            (if (sa != null) String.format(Locale.US, " · slope %.0f° facing %s", sa[0], Geo.compass(sa[1])) else "")
        val fallback = if (txt == null) Net.elevation(lat, lon)?.let { String.format(Locale.US, "%.0f m above sea", it) } else null
        ui { done(txt ?: fallback ?: "not available (offline?)") }
    }
}

// ---------------------------------------------------------------- elevation profile
fun MainActivity.profilePanel(title: String, path: List<DoubleArray>) {
    if (path.size < 2) { toast("Need at least 2 points"); return }
    openSheet()
    panel("Profile: $title", sub = true) { b ->
        val c = card()
        val status = label("Reading the terrain…", 15f, C.SUB)
        c.addView(status)
        val pv = ProfileView(this)
        c.addView(pv, LinearLayout.LayoutParams(MATCH, dp(180)))
        val stats = vbox()
        c.addView(stats)
        c.addView(label(Dem.CREDIT + ". Accuracy about ±10–16 m vertically; fine for planning, not for levelling.", 12f, C.SUB).lin(t = dp(6)))
        b.addView(c)
        bg {
            val pr = Dem.profile(path, 400)
            ui {
                if (pr.size < 2) { status.text = "No terrain data (offline?)"; return@ui }
                status.text = "Length " + distText(pr.last().d)
                pv.d = pr.map { it.d }.toDoubleArray(); pv.e = pr.map { it.e }.toDoubleArray(); pv.invalidate()
                var up = 0.0; var down = 0.0; var maxS = 0.0
                for (i in 1 until pr.size) {
                    val dh = pr[i].e - pr[i - 1].e; val dd = pr[i].d - pr[i - 1].d
                    if (dh > 0) up += dh else down -= dh
                    if (dd > 0) maxS = max(maxS, Math.abs(dh / dd))
                }
                val lo = pr.minOf { it.e }; val hi = pr.maxOf { it.e }
                stats.addView(kv("Start → end", String.format(Locale.US, "%.0f m → %.0f m (%+.0f m)", pr.first().e, pr.last().e, pr.last().e - pr.first().e)).first)
                stats.addView(kv("Lowest · highest", String.format(Locale.US, "%.0f m · %.0f m", lo, hi)).first)
                stats.addView(kv("Total climb / descent", String.format(Locale.US, "↗ %.0f m  ↘ %.0f m", up, down)).first)
                stats.addView(kv("Average gradient", String.format(Locale.US, "%.1f %%", (pr.last().e - pr.first().e) / pr.last().d * 100)).first)
                stats.addView(kv("Steepest part", String.format(Locale.US, "%.0f %% (%.0f°)", maxS * 100, Math.toDegrees(Math.atan(maxS)))).first)
                stats.addView(buttons("💾 Save CSV" to {
                    val sb = StringBuilder("distance_m,elevation_m,latitude,longitude\n")
                    for (q in pr) sb.append(String.format(Locale.US, "%.1f,%.1f,%.7f,%.7f\n", q.d, q.e, q.lat, q.lon))
                    exportFile("profile-${dayKey()}.csv", "text/csv", sb.toString())
                }).lin(t = dp(8)))
            }
        }
    }
}

// ---------------------------------------------------------------- catchment (watershed)
fun MainActivity.catchmentPanel(lat: Double, lon: Double) {
    openSheet()
    var size = Store.int("catchSize", 1)
    val sizes = listOf(Triple("Small (16 km)", 8.0, 13), Triple("Medium (40 km)", 20.0, 12), Triple("Large (100 km)", 50.0, 11), Triple("Very large (240 km)", 120.0, 10))
    panel("Catchment", sub = true) { b ->
        val c = card()
        c.addView(label("Finds all the land that drains to this point (the river's catchment), from the terrain model.", 14f, C.SUB))
        c.addView(kv("Outlet", Geo.dec(lat, lon)).first)
        val chips = hbox()
        fun drawChips() { chips.removeAllViews(); sizes.forEachIndexed { i, s -> chips.addView(chip(s.first, i == size) { size = i; Store.setInt("catchSize", i); drawChips() }) } }
        drawChips()
        c.addView(label("Search window (choose bigger for big rivers)", 13f, C.SUB).lin(t = dp(8)))
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        val status = label("", 15f, C.TEXT, true)
        val out = vbox()
        c.addView(button("💧 Find catchment") {
            status.text = "Downloading terrain…"
            out.removeAllViews()
            setTemp("analysis", null)
            val (_, halfKm, z) = sizes[size]
            val dLat = halfKm / 111.32; val dLon = halfKm / (111.32 * Math.cos(Math.toRadians(lat)))
            bg {
                var res: Hydro.Result? = null
                var err = ""
                try {
                    val g = Dem.grid(lat + dLat, lat - dLat, lon + dLon, lon - dLon, z) { d, t -> ui { status.text = "Downloading terrain… $d / $t" } }
                    if (g == null) err = "Could not get the terrain (offline?)"
                    else res = Hydro.delineate(g, lat, lon) { s -> ui { status.text = s } }
                } catch (e: OutOfMemoryError) { err = "Not enough memory — try a smaller window" } catch (e: Exception) { err = e.message ?: "failed" }
                val r = res
                ui {
                    if (r == null) { status.text = err.ifBlank { "Point is too close to the window edge" }; return@ui }
                    showCatchment(r, out)
                    status.text = if (r.touchesEdge) "⚠ The catchment reaches the window edge — choose a bigger window" else "✓ Done"
                }
            }
        }.lin(t = dp(10)))
        c.addView(status.lin(t = dp(8)))
        c.addView(out)
        c.addView(label(Dem.CREDIT + ". D8 flow on a depression-filled DEM (priority-flood). Check results against maps for flat or urban areas.", 12f, C.SUB).lin(t = dp(8)))
        b.addView(c)
        onLeave = { }
    }
}

private fun MainActivity.showCatchment(r: Hydro.Result, out: LinearLayout) {
    val g = r.g
    // picture: catchment tinted blue, streams dark blue
    val step = max(1, max(g.w, g.h) / 1400)
    val bw = (g.w + step - 1) / step; val bh = (g.h + step - 1) / step
    val px = IntArray(bw * bh)
    for (y in 0 until bh) for (x in 0 until bw) {
        val i = min(g.h - 1, y * step) * g.w + min(g.w - 1, x * step)
        px[y * bw + x] = if (r.stream[i]) 0xFF0A4FD6.toInt() else if (r.mask[i]) 0x4D2F80ED else 0
    }
    val bmp = Bitmap.createBitmap(px, bw, bh, Bitmap.Config.ARGB_8888)
    val north = Dem.latOf(g.y0.toDouble(), g.z); val south = Dem.latOf((g.y0 + g.h).toDouble(), g.z)
    val west = Dem.lonOf(g.x0.toDouble(), g.z); val east = Dem.lonOf((g.x0 + g.w).toDouble(), g.z)
    val ov = ArrayList<Overlay>()
    ov.add(BitmapOverlay(bmp, north, west, south, east))
    if (r.outline.size > 2) {
        val pg = Polygon()
        pg.setPoints(r.outline.map { GeoPoint(it[0], it[1]) })
        pg.fillPaint.color = 0
        pg.outlinePaint.color = 0xFF0A4FD6.toInt(); pg.outlinePaint.strokeWidth = dpf(2.5f)
        ov.add(pg)
    }
    val olat = g.lat(r.outlet / g.w); val olon = g.lon(r.outlet % g.w)
    ov.add(marker(olat, olon, Pins.pin(this, C.RED, small = true), bottom = false) {})
    setTemp("analysis", ov)
    zoomTo(r.outline.map { GeoPoint(it[0], it[1]) })
    val tc = Hydro.kirpich(r.longestM, r.maxE - r.minE)
    val rows = listOf(
        "Catchment area" to String.format(Locale.US, "%.2f km²", r.areaKm2),
        "Outlet (snapped to stream)" to Geo.dec(olat, olon),
        "Outlet elevation" to String.format(Locale.US, "%.0f m", g.e[r.outlet].toDouble()),
        "Highest / mean point" to String.format(Locale.US, "%.0f m / %.0f m", r.maxE, r.meanE),
        "Mean slope" to String.format(Locale.US, "%.1f°", r.meanSlope),
        "Longest flow path" to distText(r.longestM),
        "Time of concentration (Kirpich)" to String.format(Locale.US, "%.0f min (%.1f h)", tc, tc / 60),
        "Grid cell" to String.format(Locale.US, "%.0f m (zoom %d)", g.cellM, g.z))
    for ((k, v) in rows) { val (row, _) = kv(k, v); row.setOnClickListener { copy(v) }; out.addView(row) }
    out.addView(buttons("📐 Save as survey area" to {
        if (r.outline.size < 3) toast("No outline")
        else {
            val pts = ArrayList(r.outline.map { SPt(it[0], it[1], Double.NaN, Double.NaN, 0) })
            val f = Feature(Db.newId(), Survey.layer("Catchments", 2).name, 2, "Catchment " + Survey.nextName(2), "CATCHMENT",
                String.format(Locale.US, "%.2f km², outlet %s, from DEM", r.areaKm2, Geo.dec(olat, olon)), pts, System.currentTimeMillis())
            Survey.features.add(f); Survey.save(); map.invalidate(); toast("Saved — export it from Survey")
        }
    }, "🌧 Rainfall here" to { rainPanel(olat, olon) }).lin(t = dp(8)))
    out.addView(buttons("🌊 River flow forecast" to { riverPanel(olat, olon) }, "✕ Clear" to { setTemp("analysis", null) }).lin(t = dp(6)))
}

// ---------------------------------------------------------------- volume / reservoir capacity
fun MainActivity.volumePanel() {
    val areas = Survey.features.filter { it.type == 2 && it.pts.size >= 3 }
    if (areas.isEmpty()) { toast("First draw an area in Survey (or save a catchment)"); return }
    AlertDialog.Builder(this).setTitle("Volume of which area?")
        .setItems(areas.map { it.name + " · " + areaText(Survey.area(it)) }.toTypedArray()) { _, w -> volumeFor(areas[w]) }
        .setNegativeButton("Cancel", null).show()
}

private fun MainActivity.volumeFor(f: Feature) {
    openSheet()
    panel("Volume: ${f.name}", sub = true) { b ->
        val c = card()
        val status = label("Reading the terrain…", 15f, C.SUB)
        c.addView(status)
        val out = vbox()
        c.addView(out)
        c.addView(label(Dem.CREDIT + ". Volumes from a 30 m satellite DEM are estimates (±15–30 %); use for feasibility, not for payment quantities.", 12f, C.SUB).lin(t = dp(8)))
        b.addView(c)
        bg {
            val lats = f.pts.map { it.lat }; val lons = f.pts.map { it.lon }
            var z = 15
            var g: Dem.Grid? = null
            while (z >= 10) {
                val wpx = Dem.gx(lons.max(), z) - Dem.gx(lons.min(), z); val hpx = Dem.gy(lats.min(), z) - Dem.gy(lats.max(), z)
                if (wpx * hpx < 2_000_000) { g = Dem.grid(lats.max(), lats.min(), lons.max(), lons.min(), z) { d, t -> ui { status.text = "Downloading terrain… $d / $t" } }; break }
                z--
            }
            val gg = g
            if (gg == null) { ui { status.text = "Could not get the terrain (offline or area too big)" }; return@bg }
            // cells inside the polygon (pixel space)
            val poly = f.pts.map { doubleArrayOf(Dem.gx(it.lon, gg.z) - gg.x0, Dem.gy(it.lat, gg.z) - gg.y0) }
            val elev = ArrayList<Float>()
            for (y in 0 until gg.h) for (x in 0 until gg.w) if (inPoly(x + 0.5, y + 0.5, poly)) elev.add(gg.e[y * gg.w + x])
            if (elev.isEmpty()) { ui { status.text = "The area is smaller than one terrain cell" }; return@bg }
            val cellA = gg.cellM * gg.cellM
            val sorted = elev.sorted()
            val mn = sorted.first().toDouble(); val mx = sorted.last().toDouble()
            val levels = 12
            val table = ArrayList<DoubleArray>()   // level, area m², volume m³
            for (k in 0..levels) {
                val lv = mn + (mx - mn) * k / levels
                var a = 0.0; var v = 0.0
                for (e in sorted) { if (e < lv) { a += cellA; v += (lv - e) * cellA } else break }
                table.add(doubleArrayOf(lv, a, v))
            }
            ui {
                status.text = String.format(Locale.US, "%d cells of %.0f m · area %s", elev.size, gg.cellM, areaText(elev.size * cellA))
                out.addView(kv("Lowest / mean / highest", String.format(Locale.US, "%.1f / %.1f / %.1f m", mn, sorted.map { it.toDouble() }.average(), mx)).first)
                out.addView(label("CUT / FILL TO A LEVEL", 13f, C.SUB, true).lin(t = dp(10)))
                val lvf = field("Design level (m)", String.format(Locale.US, "%.1f", (mn + mx) / 2))
                lvf.inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                val res = label("", 16f, C.TEXT, true)
                fun cutFill() {
                    val lv = lvf.text.toString().replace(',', '.').toDoubleOrNull() ?: return
                    var cut = 0.0; var fill = 0.0
                    for (e in sorted) if (e > lv) cut += (e - lv) * cellA else fill += (lv - e) * cellA
                    res.text = String.format(Locale.US, "Cut %,.0f m³ · Fill %,.0f m³\nWater stored below %.1f m: %,.0f m³", cut, fill, lv, fill)
                }
                out.addView(lvf.lin(t = dp(4)))
                out.addView(button("Calculate") { cutFill() }.lin(t = dp(6)))
                out.addView(res.lin(t = dp(6)))
                cutFill()
                out.addView(label("AREA – CAPACITY CURVE", 13f, C.SUB, true).lin(t = dp(12)))
                out.addView(LineView(this).apply { values = table.map { it[2] / 1e6 }.toDoubleArray(); color = C.ACCENT },
                    LinearLayout.LayoutParams(MATCH, dp(120)))
                for (row in table) out.addView(kv(String.format(Locale.US, "%.1f m", row[0]),
                    String.format(Locale.US, "%s · %,.0f m³", areaText(row[1]).substringBefore("  ("), row[2])).first)
                out.addView(buttons("💾 Save curve CSV" to {
                    val sb = StringBuilder("level_m,area_m2,volume_m3\n")
                    for (row in table) sb.append(String.format(Locale.US, "%.2f,%.1f,%.1f\n", row[0], row[1], row[2]))
                    exportFile("capacity-${f.name}.csv", "text/csv", sb.toString())
                }).lin(t = dp(8)))
            }
        }
    }
}

private fun inPoly(x: Double, y: Double, p: List<DoubleArray>): Boolean {
    var inside = false
    var j = p.size - 1
    for (i in p.indices) {
        if ((p[i][1] > y) != (p[j][1] > y) && x < (p[j][0] - p[i][0]) * (y - p[i][1]) / (p[j][1] - p[i][1]) + p[i][0]) inside = !inside
        j = i
    }
    return inside
}

// ---------------------------------------------------------------- line of sight / radio link
fun MainActivity.losPanel() {
    openSheet()
    panel("Line of sight", sub = true) { b ->
        val c = card()
        c.addView(label("Can A see B over the terrain? Includes the Earth's curvature (k = 4/3) and, for radio links, the Fresnel zone.", 14f, C.SUB))
        var a: Triple<String, Double, Double>? = null
        var bb: Triple<String, Double, Double>? = null
        val btnA = button("A: choose…", C.CARD2, C.ACCENT) {}
        val btnB = button("B: choose…", C.CARD2, C.ACCENT) {}
        val ha = field("Height above ground at A (m)", Store.str("losHa", "2")); val hb = field("Height at B (m)", Store.str("losHb", "2"))
        val fq = field("Radio frequency MHz (optional)", Store.str("losF", ""))
        val num = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        ha.inputType = num; hb.inputType = num; fq.inputType = num
        val pv = ProfileView(this)
        val res = vbox()
        fun pick(setA: Boolean) {
            val list = ArrayList<Triple<String, Double, Double>>()
            loc?.let { list.add(Triple("📍 My GPS position", it.latitude, it.longitude)) }
            val m = map.mapCenter; list.add(Triple("✛ Map centre", m.latitude, m.longitude))
            for (f in Survey.features) if (f.type == 0) list.add(Triple("📐 " + f.name, f.pts[0].lat, f.pts[0].lon))
            for (p in Db.points) list.add(Triple("⭐ " + p.name, p.lat, p.lon))
            AlertDialog.Builder(this).setTitle(if (setA) "Point A" else "Point B").setItems(list.map { it.first }.toTypedArray()) { _, w ->
                if (setA) { a = list[w]; btnA.text = "A: " + list[w].first } else { bb = list[w]; btnB.text = "B: " + list[w].first }
            }.setNegativeButton("Cancel", null).show()
        }
        btnA.setOnClickListener { pick(true) }; btnB.setOnClickListener { pick(false) }
        c.addView(btnA); c.addView(btnB.lin(t = dp(6)))
        c.addView(ha.lin(t = dp(8))); c.addView(hb.lin(t = dp(6))); c.addView(fq.lin(t = dp(6)))
        c.addView(button("Check") {
            val pa = a; val pb = bb
            if (pa == null || pb == null) { toast("Choose A and B"); return@button }
            Store.setStr("losHa", ha.text.toString()); Store.setStr("losHb", hb.text.toString()); Store.setStr("losF", fq.text.toString())
            val hA = ha.text.toString().toDoubleOrNull() ?: 2.0; val hB = hb.text.toString().toDoubleOrNull() ?: 2.0
            val fMHz = fq.text.toString().toDoubleOrNull()
            res.removeAllViews(); res.addView(label("Reading the terrain…", 14f, C.SUB))
            bg {
                val pr = Dem.profile(listOf(doubleArrayOf(pa.second, pa.third), doubleArrayOf(pb.second, pb.third)), 300)
                ui {
                    res.removeAllViews()
                    if (pr.size < 2) { res.addView(label("No terrain data (offline?)", 14f, C.RED)); return@ui }
                    val dist = pr.last().d
                    val k = 4.0 / 3; val re = 6371000.0 * k
                    val e = DoubleArray(pr.size) { i -> pr[i].e + pr[i].d * (dist - pr[i].d) / (2 * re) }   // bulge
                    val z0 = pr.first().e + hA; val z1 = pr.last().e + hB
                    val s = DoubleArray(pr.size) { i -> z0 + (z1 - z0) * pr[i].d / dist }
                    val fr = DoubleArray(pr.size) { i ->
                        if (fMHz == null || fMHz <= 0) 0.0 else 17.32 * sqrt((pr[i].d / 1000) * ((dist - pr[i].d) / 1000) / ((fMHz / 1000) * (dist / 1000)))
                    }
                    var minClear = Double.MAX_VALUE; var at = 0.0; var fresnelOk = true
                    for (i in 1 until pr.size - 1) {
                        val cl = s[i] - e[i]
                        if (cl < minClear) { minClear = cl; at = pr[i].d }
                        if (fMHz != null && cl < 0.6 * fr[i]) fresnelOk = false
                    }
                    pv.d = pr.map { it.d }.toDoubleArray(); pv.e = e; pv.sight = s; pv.fresnel = if (fMHz != null) fr.map { it * 0.6 }.toDoubleArray() else DoubleArray(0)
                    pv.invalidate()
                    val clear = minClear > 0
                    res.addView(label(if (clear) "✅ A can see B" else "⛔ Blocked by terrain", 20f, if (clear) C.GREEN else C.RED, true))
                    res.addView(kv("Distance", distText(dist)).first)
                    res.addView(kv("Smallest clearance", String.format(Locale.US, "%.1f m at %s from A", minClear, distText(at))).first)
                    res.addView(kv("Bearing A → B", String.format(Locale.US, "%.1f°", Geo.bearing(pa.second, pa.third, pb.second, pb.third))).first)
                    res.addView(kv("Vertical angle A → B", String.format(Locale.US, "%+.2f°", Math.toDegrees(Math.atan2(z1 - z0, dist)))).first)
                    if (fMHz != null) res.addView(kv("60 % Fresnel zone", if (fresnelOk) "clear ✓" else "obstructed ✕").first)
                    setTemp("analysis", listOf(line(listOf(GeoPoint(pa.second, pa.third), GeoPoint(pb.second, pb.third)), if (clear) C.GREEN else C.RED, 4f)))
                }
            }
        }.lin(t = dp(10)))
        c.addView(pv, LinearLayout.LayoutParams(MATCH, dp(170)).also { it.topMargin = dp(8) })
        c.addView(res)
        c.addView(label(Dem.CREDIT + ". Trees and buildings are not in the terrain model.", 12f, C.SUB).lin(t = dp(8)))
        b.addView(c)
        onLeave = { setTemp("analysis", null) }
    }
}
