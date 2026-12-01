package com.yogi.map

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.location.Location
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import java.io.File
import java.util.Locale
import kotlin.math.sqrt

/** One measured position: averaged GPS fix (n samples, sd = spread in metres) or a crosshair point (n = 0). */
class SPt(val lat: Double, val lon: Double, val alt: Double, val acc: Double, val n: Int, val sd: Double = Double.NaN)

/** A surveyed feature: point (0), line (1) or area (2), with attributes. */
class Feature(
    val id: Long, var layer: String, val type: Int, var name: String, var code: String, var desc: String,
    val pts: ArrayList<SPt>, var time: Long, var photo: String = ""
)

class SLayer(var name: String, val type: Int, var color: Int)

object Survey {
    val types = arrayOf("Point", "Line", "Area")
    val features = ArrayList<Feature>()
    val layers = ArrayList<SLayer>()
    private lateinit var file: File

    fun init(ctx: Context) {
        if (::file.isInitialized) return
        file = File(ctx.filesDir, "survey.json")
        load()
    }

    private fun load() {
        features.clear(); layers.clear()
        try {
            val o = JSONObject(file.readText())
            val la = o.optJSONArray("layers") ?: JSONArray()
            for (i in 0 until la.length()) { val l = la.getJSONObject(i); layers.add(SLayer(l.getString("name"), l.getInt("type"), l.getInt("color"))) }
            val fa = o.optJSONArray("features") ?: JSONArray()
            for (i in 0 until fa.length()) {
                val f = fa.getJSONObject(i)
                val pa = f.getJSONArray("pts")
                val pts = ArrayList<SPt>()
                for (j in 0 until pa.length()) {
                    val p = pa.getJSONArray(j)
                    pts.add(SPt(p.getDouble(0), p.getDouble(1), p.optDouble(2, Double.NaN), p.optDouble(3, Double.NaN), p.optInt(4, 0), p.optDouble(5, Double.NaN)))
                }
                features.add(Feature(f.getLong("id"), f.optString("layer"), f.optInt("type"), f.optString("name"), f.optString("code"),
                    f.optString("desc"), pts, f.optLong("time"), f.optString("photo")))
            }
        } catch (_: Exception) {}
        if (layers.isEmpty()) {
            layers.add(SLayer("Points", 0, 0xFFFF3B30.toInt()))
            layers.add(SLayer("Lines", 1, 0xFF007AFF.toInt()))
            layers.add(SLayer("Areas", 2, 0xFF34C759.toInt()))
        }
    }

    private fun num(v: Double): Any = if (v.isNaN()) JSONObject.NULL else v

    fun save() {
        val la = JSONArray()
        for (l in layers) la.put(JSONObject().put("name", l.name).put("type", l.type).put("color", l.color))
        val fa = JSONArray()
        for (f in features) {
            val pa = JSONArray()
            for (p in f.pts) pa.put(JSONArray().put(p.lat).put(p.lon).put(num(p.alt)).put(num(p.acc)).put(p.n).put(num(p.sd)))
            fa.put(JSONObject().put("id", f.id).put("layer", f.layer).put("type", f.type).put("name", f.name).put("code", f.code)
                .put("desc", f.desc).put("pts", pa).put("time", f.time).put("photo", f.photo))
        }
        val tmp = File(file.parentFile, "survey.json.tmp")
        tmp.writeText(JSONObject().put("layers", la).put("features", fa).toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    fun layer(name: String, type: Int): SLayer = layers.firstOrNull { it.name == name && it.type == type }
        ?: layers.firstOrNull { it.type == type } ?: SLayer(name, type, C.ORANGE).also { layers.add(it) }

    fun color(f: Feature) = layer(f.layer, f.type).color

    /** Next automatic name: P001, L001, A001 … */
    fun nextName(type: Int): String {
        val prefix = "PLA"[type]
        var n = 1
        for (f in features) if (f.type == type) {
            val v = f.name.drop(1).toIntOrNull()
            if (f.name.firstOrNull() == prefix && v != null && v >= n) n = v + 1
        }
        return String.format(Locale.US, "%c%03d", prefix, n)
    }

    fun length(f: Feature): Double {
        val p = f.pts.map { doubleArrayOf(it.lat, it.lon) }
        return Geo.pathLength(if (f.type == 2 && p.size > 2) p + listOf(p[0]) else p)
    }

    fun area(f: Feature): Double = if (f.type == 2) Geo.area(f.pts.map { doubleArrayOf(it.lat, it.lon) }) else 0.0

    /** Pole / antenna height subtracted from GPS heights. */
    val pole: Double get() = Store.int("pole_cm", 0) / 100.0
}

/** Running weighted average of GPS fixes (weight 1/accuracy²). */
class Averager {
    var n = 0
    private var sw = 0.0
    private var sLat = 0.0; private var sLon = 0.0
    private var swAlt = 0.0; private var sAlt = 0.0
    private val all = ArrayList<DoubleArray>()
    var bestAcc = Double.NaN

    fun add(l: Location) {
        val acc = if (l.hasAccuracy() && l.accuracy > 0) l.accuracy.toDouble() else 10.0
        val w = 1 / (acc * acc)
        sw += w; sLat += l.latitude * w; sLon += l.longitude * w
        val alt = Fix.alt(l)
        if (!alt.isNaN()) {
            val va = if (android.os.Build.VERSION.SDK_INT >= 26 && l.hasVerticalAccuracy() && l.verticalAccuracyMeters > 0) l.verticalAccuracyMeters.toDouble() else acc * 1.5
            swAlt += 1 / (va * va); sAlt += alt / (va * va)
        }
        all.add(doubleArrayOf(l.latitude, l.longitude))
        if (bestAcc.isNaN() || acc < bestAcc) bestAcc = acc
        n++
    }

    fun lat() = sLat / sw
    fun lon() = sLon / sw
    fun alt() = if (swAlt > 0) sAlt / swAlt - Survey.pole else Double.NaN
    /** Expected horizontal accuracy of the average, metres. */
    fun acc() = if (sw > 0) 1 / sqrt(sw) else Double.NaN

    /** Spread of the fixes around the average (2-D standard deviation), metres. */
    fun sd(): Double {
        if (n < 2) return Double.NaN
        val la = lat(); val lo = lon()
        var s = 0.0
        for (p in all) { val d = Geo.distance(la, lo, p[0], p[1]); s += d * d }
        return sqrt(s / (n - 1))
    }

    fun result() = SPt(lat(), lon(), alt(), acc(), n, sd())
}

object Fix {
    /** Height above sea level when the phone gives it (Android 14+), else GPS (ellipsoid) height. */
    fun alt(l: Location): Double = when {
        android.os.Build.VERSION.SDK_INT >= 34 && l.hasMslAltitude() -> l.mslAltitudeMeters
        l.hasAltitude() -> l.altitude
        else -> Double.NaN
    }
    fun altKind(l: Location?): String = if (l != null && android.os.Build.VERSION.SDK_INT >= 34 && l.hasMslAltitude()) "above sea level" else "GPS (ellipsoid)"
}

/** Draws all survey features with name labels; tapping one opens it. */
class SurveyOverlay(private val act: MainActivity) : Overlay() {
    private val pt = Point()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val gp = GeoPoint(0.0, 0.0)
    var draft: Feature? = null

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow || !Store.bool("showSurvey", true)) return
        val pj = map.projection
        val d = map.context.resources.displayMetrics.density
        val labels = Store.bool("labels", true) && map.zoomLevelDouble >= 15
        t.textSize = 12 * d * textScale; t.isFakeBoldText = true
        val list = if (draft != null) Survey.features + draft!! else Survey.features
        val bb = map.boundingBox
        val padLat = (bb.latNorth - bb.latSouth) * 0.1; val padLon = (bb.lonEast - bb.lonWest) * 0.1
        for (f in list) {
            if (f.pts.isEmpty()) continue
            // skip features completely outside the screen
            var n = -90.0; var s = 90.0; var e = -180.0; var w = 180.0
            for (q in f.pts) { if (q.lat > n) n = q.lat; if (q.lat < s) s = q.lat; if (q.lon > e) e = q.lon; if (q.lon < w) w = q.lon }
            if (s > bb.latNorth + padLat || n < bb.latSouth - padLat || w > bb.lonEast + padLon || e < bb.lonWest - padLon) continue
            val col = if (f === draft) C.ORANGE else Survey.color(f)
            var lx = 0f; var ly = 0f
            if (f.type == 0 || f.pts.size == 1) {
                gp.setCoords(f.pts[0].lat, f.pts[0].lon); pj.toPixels(gp, pt)
                p.style = Paint.Style.FILL; p.color = 0xFFFFFFFF.toInt(); c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), 7 * d, p)
                p.color = col; c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), 5 * d, p)
                lx = pt.x.toFloat(); ly = pt.y.toFloat()
            } else {
                path.reset()
                f.pts.forEachIndexed { i, s ->
                    gp.setCoords(s.lat, s.lon); pj.toPixels(gp, pt)
                    if (i == 0) path.moveTo(pt.x.toFloat(), pt.y.toFloat()) else path.lineTo(pt.x.toFloat(), pt.y.toFloat())
                    lx += pt.x; ly += pt.y
                }
                lx /= f.pts.size; ly /= f.pts.size
                if (f.type == 2) {
                    path.close()
                    p.style = Paint.Style.FILL; p.color = (col and 0x00FFFFFF) or 0x40000000
                    c.drawPath(path, p)
                }
                p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f * d; p.color = col
                p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND
                c.drawPath(path, p)
                if (f === draft || map.zoomLevelDouble >= 17) for (s in f.pts) {
                    gp.setCoords(s.lat, s.lon); pj.toPixels(gp, pt)
                    p.style = Paint.Style.FILL; p.color = 0xFFFFFFFF.toInt(); c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), 4 * d, p)
                    p.color = col; c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), 2.5f * d, p)
                }
            }
            if (labels && f.name.isNotBlank()) {
                c.save()
                c.rotate(-map.mapOrientation, lx, ly)
                t.style = Paint.Style.STROKE; t.strokeWidth = 3 * d; t.color = 0xEEFFFFFF.toInt()
                c.drawText(f.name, lx + 9 * d, ly - 7 * d, t)
                t.style = Paint.Style.FILL; t.color = C.TEXT
                c.drawText(f.name, lx + 9 * d, ly - 7 * d, t)
                c.restore()
            }
        }
    }

    override fun onSingleTapConfirmed(e: MotionEvent, map: MapView): Boolean {
        if (act.capturing || act.measuring || !Store.bool("showSurvey", true)) return false
        val g = map.projection.fromPixels(e.x.toInt(), e.y.toInt())
        val tol = 26.0 / map.projection.metersToPixels(1f) * map.context.resources.displayMetrics.density
        var best: Feature? = null; var bd = tol
        for (f in Survey.features) for (s in f.pts) {
            val dd = Geo.distance(g.latitude, g.longitude, s.lat, s.lon)
            if (dd < bd) { bd = dd; best = f }
        }
        val b = best ?: return false
        act.featurePanel(b)
        return true
    }
}

// ================================================================ panels

fun MainActivity.surveyPanel(): Unit = panel("Survey") { b ->
    val top = card()
    top.addView(label("Collect points, lines and areas for GIS and AutoCAD", 14f, C.SUB))
    top.addView(buttons("📍 GPS point" to { averagePanel(null) }, "✛ Crosshair point" to { crosshairPoint() },
        color = C.ACCENT, textColor = 0xFFFFFFFF.toInt()).lin(t = dp(8)))
    top.addView(buttons("〰 Line" to { capturePanel(1) }, "⬠ Area" to { capturePanel(2) }).lin(t = dp(6)))
    top.addView(buttons("📤 Export" to { exportDialog() }, "🗂 Layers" to { layersEditPanel() }).lin(t = dp(6)))
    top.addView(buttons("🌍 3D Earth" to { openEarth() }, "🌏 Google Earth app" to { openInGoogleEarth() }).lin(t = dp(6)))
    b.addView(top)

    val st = card()
    val (r1, v1) = kv("GPS now", "–")
    st.addView(r1)
    st.addView(kv("Pole / antenna height", String.format(Locale.US, "%.2f m", Survey.pole)).first.apply {
        setOnClickListener { poleDialog() }
    })
    b.addView(st)
    live = {
        val l = loc
        v1.text = if (l == null) "no fix" else String.format(Locale.US, "±%.1f m · %d sats", l.accuracy, satUsed)
    }
    live?.invoke()

    if (Survey.features.isEmpty()) {
        b.addView(label("Nothing surveyed yet.\n\n📍 GPS point stands still and averages many GPS readings for the best accuracy.\n✛ Crosshair point uses the centre of the map.\nLines and areas take their corners from GPS, the crosshair, or a walk.", 15f, C.SUB)
            .lin(l = dp(18), r = dp(18), t = dp(8)))
        return@panel
    }
    for (type in 0..2) {
        val list = Survey.features.filter { it.type == type }
        if (list.isEmpty()) continue
        b.addView(label(Survey.types[type].uppercase(Locale.US) + "S · ${list.size}", 13f, C.SUB, true).lin(l = dp(18), t = dp(10), b = dp(4)))
        for (f in list.sortedByDescending { it.time }.take(300)) {
            val row = hbox().apply {
                background = ripple(C.CARD, 12f)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                addView(View(this@surveyPanel).apply { background = rounded(Survey.color(f), dpf(if (type == 0) 8f else 3f)) },
                    LinearLayout.LayoutParams(dp(16), dp(16)).also { it.rightMargin = dp(12) })
                val v = vbox()
                v.addView(label(f.name + (if (f.code.isNotBlank()) "  · ${f.code}" else ""), 17f, C.TEXT, true))
                v.addView(label(f.layer + " · " + featureSummary(f), 14f, C.SUB).apply { maxLines = 2 })
                addView(v.lin(0, WRAP, 1f))
                setOnClickListener { featurePanel(f) }
            }
            b.addView(row.lin(l = dp(12), r = dp(12), b = dp(6)))
        }
    }
}

fun featureSummary(f: Feature): String = when (f.type) {
    0 -> { val p = f.pts[0]; (if (p.n > 0) String.format(Locale.US, "±%.1f m, %d readings", p.acc, p.n) else "crosshair") + (if (!p.alt.isNaN()) String.format(Locale.US, " · %.1f m", p.alt) else "") }
    1 -> distText(Survey.length(f)) + " · ${f.pts.size} corners"
    else -> areaText(Survey.area(f)) + " · ${f.pts.size} corners"
}

fun MainActivity.poleDialog() {
    val f = field("Height in cm", Store.int("pole_cm", 0).toString())
    f.inputType = android.text.InputType.TYPE_CLASS_NUMBER
    AlertDialog.Builder(this).setTitle("Pole / antenna height")
        .setMessage("Height of the phone above the ground point, in centimetres. It is taken off every GPS height you survey.")
        .setView(f).setPositiveButton("Save") { _, _ -> Store.setInt("pole_cm", f.text.toString().toIntOrNull()?.coerceIn(0, 1000) ?: 0); showTab(MainActivity.T_SURVEY) }
        .setNegativeButton("Cancel", null).show()
}

/** Stand still and average GPS readings. For a line/area corner, [onDone] gets the result instead of saving a point. */
fun MainActivity.averagePanel(onDone: ((SPt) -> Unit)?) {
    if (!hasLoc()) { askLocation(); return }
    openSheet()
    val av = Averager()
    var running = true
    val maxAcc = Store.int("maxAcc", 20).toFloat()
    var rejected = 0
    val startMs = System.currentTimeMillis()
    panel(if (onDone == null) "GPS point" else "GPS corner", sub = true) { b ->
        val c = card()
        val big = label("Hold still…", 26f, C.TEXT, true)
        c.addView(big)
        val (r1, vN) = kv("Readings", "0")
        val (r2, vAcc) = kv("Accuracy of average", "–", true)
        val (r3, vSd) = kv("Spread of readings", "–")
        val (r4, vPos) = kv("Lat, Lon", "–")
        val (r5, vUtm) = kv("UTM", "–")
        val (r6, vAlt) = kv("Height", "–")
        for (r in listOf(r1, r2, r3, r4, r5, r6)) c.addView(r)
        val chips = hbox()
        fun drawChips() {
            chips.removeAllViews()
            for (s in listOf(5, 15, 30, 60, 0)) chips.addView(chip(if (s == 0) "Until I stop" else "${s}s", Store.int("avgSec", 15) == s) { Store.setInt("avgSec", s); drawChips() })
        }
        drawChips()
        c.addView(label("Average for", 14f, C.SUB).lin(t = dp(8)))
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        c.addView(label("Readings worse than ±${maxAcc.toInt()} m are ignored (change in ⚙).", 13f, C.SUB).lin(t = dp(4)))
        fun finish() {
            if (!running) return
            if (av.n == 0) { toast("No good GPS readings yet"); return }
            running = false
            gpsHook = null
            val r = av.result()
            if (onDone != null) { onDone(r); return }
            attributesDialog(null, 0, arrayListOf(r))
        }
        c.addView(buttons("✓ Use this" to { finish() }, "Cancel" to { running = false; gpsHook = null; back?.invoke() }).lin(t = dp(10)))
        b.addView(c)
        gpsHook = { l ->
            if (running) {
                if (l.hasAccuracy() && l.accuracy > maxAcc) rejected++ else av.add(l)
            }
        }
        onLeave = { gpsHook = null; running = false }
        live = {
            if (running) {
                val secs = (System.currentTimeMillis() - startMs) / 1000
                vN.text = "${av.n}" + (if (rejected > 0) " (+$rejected too poor)" else "")
                if (av.n > 0) {
                    vAcc.text = String.format(Locale.US, "±%.2f m", av.acc())
                    vSd.text = if (av.sd().isNaN()) "–" else String.format(Locale.US, "%.2f m", av.sd())
                    vPos.text = Geo.dec(av.lat(), av.lon())
                    vUtm.text = Geo.utm(av.lat(), av.lon())
                    vAlt.text = if (av.alt().isNaN()) "–" else String.format(Locale.US, "%.2f m %s", av.alt(), Fix.altKind(loc))
                }
                val t = Store.int("avgSec", 15)
                big.text = if (t == 0) "⏱ ${secs}s" else "⏱ ${secs}s of ${t}s"
                if (t in 1..secs.toInt() && av.n >= 3) finish()
            }
        }
    }
}

fun MainActivity.crosshairPoint() {
    openSheet()
    panel("Crosshair point", sub = true) { b ->
        showCrosshair(true)
        val c = card()
        val (r1, v1) = kv("Lat, Lon", "")
        val (r2, v2) = kv("UTM", "")
        c.addView(label("Move the map until the red cross is exactly on the spot. Zoom in for precision.", 15f, C.SUB))
        c.addView(r1); c.addView(r2)
        c.addView(buttons("✓ Save point here" to {
            val g = map.mapCenter
            attributesDialog(null, 0, arrayListOf(SPt(g.latitude, g.longitude, Double.NaN, Double.NaN, 0)))
        }, color = C.ACCENT, textColor = 0xFFFFFFFF.toInt()).lin(t = dp(10)))
        b.addView(c)
        live = { val g = map.mapCenter; v1.text = Geo.dec(g.latitude, g.longitude); v2.text = Geo.utm(g.latitude, g.longitude) }
        live?.invoke()
        onLeave = { showCrosshair(false) }
    }
}

/** Collect the corners of a line or an area. */
fun MainActivity.capturePanel(type: Int) {
    val draft = Feature(0, Survey.layers.firstOrNull { it.type == type }?.name ?: Survey.types[type], type, "", "", "", ArrayList(), System.currentTimeMillis())
    openSheet()
    var auto = false
    var lastAuto: SPt? = null
    val step = Store.int("autoStep", 5).toDouble()
    lateinit var redraw: () -> Unit
    fun add(p: SPt) { draft.pts.add(p); redraw() }
    panel("New " + Survey.types[type].lowercase(Locale.US), sub = true) { b ->
        surveyOverlay.draft = draft
        capturing = true
        showCrosshair(true)
        captureTap = { g -> add(SPt(g.latitude, g.longitude, Double.NaN, Double.NaN, 0)) }
        val c = card()
        val big = label("", 22f, C.TEXT, true)
        val sub = label("", 14f, C.SUB)
        c.addView(big); c.addView(sub)
        c.addView(label("Add corners with the crosshair (or tap the map), from GPS, or switch on Walk to record as you go.", 13f, C.SUB).lin(t = dp(4)))
        c.addView(buttons("✛ Crosshair" to { val g = map.mapCenter; add(SPt(g.latitude, g.longitude, Double.NaN, Double.NaN, 0)) },
            "📍 GPS corner" to {
                val l = loc
                if (l == null) toast("No GPS yet")
                else {
                    // a quick 5-reading average for each corner
                    val av = Averager(); var got = 0
                    toast("Hold still…")
                    gpsHook = { fx -> if (got < 5) { av.add(fx); got++; if (got == 5) { gpsHook = autoHook; add(av.result()) } } }
                }
            }, color = C.ACCENT, textColor = 0xFFFFFFFF.toInt()).lin(t = dp(8)))
        val autoBtn = button("🚶 Walk: off", C.CARD2, C.ACCENT) {}
        autoBtn.setOnClickListener {
            auto = !auto
            autoBtn.text = if (auto) "🚶 Walk: ON (every ${step.toInt()} m)" else "🚶 Walk: off"
            gpsHook = autoHook
        }
        c.addView(autoBtn.lin(t = dp(6)))
        c.addView(buttons("↶ Undo" to { if (draft.pts.isNotEmpty()) { draft.pts.removeAt(draft.pts.size - 1); redraw() } },
            "✓ Finish" to {
                if (draft.pts.size < (if (type == 2) 3 else 2)) toast("Add at least ${if (type == 2) 3 else 2} corners")
                else { val pts = ArrayList(draft.pts); attributesDialog(null, type, pts) }
            }).lin(t = dp(6)))
        b.addView(c)
        redraw = {
            big.text = if (type == 2) areaText(Geo.area(draft.pts.map { doubleArrayOf(it.lat, it.lon) })) else distText(Survey.length(draft))
            sub.text = "${draft.pts.size} corners" + (if (type == 2) " · edge " + distText(Survey.length(draft)) else "")
            map.invalidate()
        }
        autoHook = { l ->
            if (auto && (!l.hasAccuracy() || l.accuracy <= Store.int("maxAcc", 20))) {
                val s = SPt(l.latitude, l.longitude, Fix.alt(l) - Survey.pole, if (l.hasAccuracy()) l.accuracy.toDouble() else Double.NaN, 1)
                val la = lastAuto
                if (la == null || Geo.distance(la.lat, la.lon, s.lat, s.lon) >= step) { lastAuto = s; add(s) }
            }
        }
        gpsHook = autoHook
        redraw()
        onLeave = { capturing = false; captureTap = null; gpsHook = null; autoHook = null; surveyOverlay.draft = null; showCrosshair(false); map.invalidate() }
    }
}

/** Name, code, layer, note and photo for a new or existing feature. */
fun MainActivity.attributesDialog(existing: Feature?, type: Int, pts: ArrayList<SPt>) {
    val id = existing?.id ?: Db.newId()
    var layer = existing?.layer ?: Store.str("lastLayer$type", Survey.layers.firstOrNull { it.type == type }?.name ?: Survey.types[type])
    var photo = existing?.photo ?: ""
    val col = vbox().apply { setPadding(dp(18), dp(8), dp(18), dp(8)) }
    val name = field("Name / ID", existing?.name ?: Survey.nextName(type))
    val code = field("Code (e.g. TREE, MH, BM, FENCE)", existing?.code ?: Store.str("lastCode$type"))
    val desc = field("Description / notes", existing?.desc ?: "", multi = true)
    col.addView(name); col.addView(code.lin(t = dp(8))); col.addView(desc.lin(t = dp(8)))
    col.addView(label("Layer", 14f, C.SUB).lin(t = dp(10)))
    val chips = hbox()
    fun drawChips() {
        chips.removeAllViews()
        for (l in Survey.layers.filter { it.type == type }) chips.addView(chip("● " + l.name, l.name == layer) { layer = l.name; drawChips() }.apply { if (l.name != layer) setTextColor(l.color) })
    }
    drawChips()
    col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
    val thumb = android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; visibility = View.GONE }
    col.addView(thumb, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(140)).also { it.topMargin = dp(8) })
    fun showThumb() {
        if (photo.isBlank()) { thumb.visibility = View.GONE; return }
        thumb.visibility = View.VISIBLE
        val f = Db.photoFile(photo)
        bg { val bm = Photos.thumb(f, 600); ui { thumb.setImageBitmap(bm) } }
    }
    showThumb()
    val setPhoto: (String) -> Unit = { n -> photo = n; showThumb() }
    col.addView(buttons("📷 Photo" to { takePhoto(id, setPhoto) }, "🖼 Gallery" to { pickPhoto(id, setPhoto) }).lin(t = dp(6)))
    AlertDialog.Builder(this).setTitle(if (existing == null) "Save " + Survey.types[type].lowercase(Locale.US) else "Edit " + (existing.name))
        .setView(ScrollView(this).apply { addView(col) })
        .setPositiveButton("Save") { _, _ ->
            Store.setStr("lastLayer$type", layer); Store.setStr("lastCode$type", code.text.toString().trim())
            val f = existing ?: Feature(id, layer, type, "", "", "", pts, System.currentTimeMillis()).also { Survey.features.add(it) }
            f.name = name.text.toString().trim().ifBlank { Survey.nextName(type) }
            f.code = code.text.toString().trim(); f.desc = desc.text.toString().trim(); f.layer = layer; f.photo = photo
            Survey.save()
            toast("Saved ${f.name}")
            map.invalidate()
            if (existing != null) featurePanel(f) else showTab(MainActivity.T_SURVEY)
        }
        .setNegativeButton("Cancel", null).show()
}

fun MainActivity.featurePanel(f: Feature) {
    openSheet()
    zoomTo(f.pts.map { GeoPoint(it.lat, it.lon) })
    panel(f.name, sub = true) { b ->
        val c = card()
        c.addView(label(Survey.types[f.type] + " · " + f.layer + (if (f.code.isNotBlank()) " · " + f.code else ""), 15f, Survey.color(f), true))
        if (f.desc.isNotBlank()) c.addView(label(f.desc, 16f).lin(t = dp(6)))
        c.addView(label(dateTime(f.time), 13f, C.SUB).lin(t = dp(4)))
        b.addView(c)
        if (f.photo.isNotBlank()) Photos.show(this, b, f.photo)
        val k = card()
        if (f.type == 0) {
            val p = f.pts[0]
            k.addView(kv("Lat, Lon", Geo.dec(p.lat, p.lon), true).first)
            k.addView(kv("DMS", Geo.dms(p.lat, p.lon)).first)
            k.addView(kv("UTM", Geo.utm(p.lat, p.lon)).first)
            k.addView(kv("MGRS", Geo.mgrs(p.lat, p.lon)).first)
            if (Geo.showMutm(p.lat, p.lon)) k.addView(kv("Nepal MUTM", Geo.mutm(p.lat, p.lon)).first)
            if (!p.alt.isNaN()) k.addView(kv("Height", String.format(Locale.US, "%.2f m", p.alt)).first)
            if (p.n > 0) {
                k.addView(kv("Accuracy", String.format(Locale.US, "±%.2f m", p.acc)).first)
                k.addView(kv("Readings", "${p.n}" + (if (!p.sd.isNaN()) String.format(Locale.US, " · spread %.2f m", p.sd) else "")).first)
            } else k.addView(kv("Method", "crosshair on map").first)
            val fm = fromMe(p.lat, p.lon)
            if (fm.isNotEmpty()) k.addView(kv("From you", fm).first)
        } else {
            k.addView(kv(if (f.type == 2) "Perimeter" else "Length", distText(Survey.length(f)), true).first)
            if (f.type == 2) {
                val a = Survey.area(f)
                k.addView(kv("Area", areaText(a), true).first)
                k.addView(kv("Nepal units", areaNepal(a)).first)
            }
            k.addView(kv("Corners", "${f.pts.size}").first)
            val alts = f.pts.map { it.alt }.filter { !it.isNaN() }
            if (alts.isNotEmpty()) k.addView(kv("Height range", String.format(Locale.US, "%.1f – %.1f m", alts.minOrNull(), alts.maxOrNull())).first)
        }
        b.addView(k)
        val a = card()
        a.addView(buttons("✎ Edit" to { attributesDialog(f, f.type, f.pts) }, "🔍 Zoom" to { zoomTo(f.pts.map { GeoPoint(it.lat, it.lon) }) }))
        a.addView(buttons("📋 Copy" to { copy(featureText(f)) }, "↗ Share" to { shareText(featureText(f)) }).lin(t = dp(6)))
        if (f.type == 0) a.addView(buttons("🧭 Navigate here" to { routePanel(f.pts[0].lat, f.pts[0].lon, f.name) },
            "🧭 Compass to it" to { compassTarget = Triple(f.name, f.pts[0].lat, f.pts[0].lon); showTab(MainActivity.T_COMPASS) }).lin(t = dp(6)))
        a.addView(buttons("🗑 Delete" to {
            AlertDialog.Builder(this).setTitle("Delete ${f.name}?")
                .setPositiveButton("Delete") { _, _ ->
                    Survey.features.remove(f); if (f.photo.isNotBlank()) Db.photoFile(f.photo).delete()
                    Survey.save(); map.invalidate(); showTab(MainActivity.T_SURVEY)
                }.setNegativeButton("Cancel", null).show()
        }, textColor = C.RED).lin(t = dp(6)))
        b.addView(a)
    }
}

fun featureText(f: Feature): String {
    val sb = StringBuilder(f.name)
    if (f.code.isNotBlank()) sb.append(" (").append(f.code).append(')')
    sb.append('\n')
    for ((i, p) in f.pts.withIndex()) {
        if (f.pts.size > 1) sb.append(i + 1).append(": ")
        sb.append(Geo.dec(p.lat, p.lon)).append("  UTM ").append(Geo.utm(p.lat, p.lon))
        if (Geo.showMutm(p.lat, p.lon)) sb.append("  MUTM ").append(Geo.mutm(p.lat, p.lon))
        if (!p.alt.isNaN()) sb.append(String.format(Locale.US, "  H %.2f", p.alt))
        sb.append('\n')
    }
    if (f.type > 0) sb.append(featureSummary(f)).append('\n')
    if (f.desc.isNotBlank()) sb.append(f.desc).append('\n')
    return sb.toString()
}

fun MainActivity.layersEditPanel(): Unit = panel("Survey layers", sub = true) { b ->
    for (l in Survey.layers.toList()) {
        val row = hbox().apply {
            background = ripple(C.CARD, 12f)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            addView(View(this@layersEditPanel).apply { background = rounded(l.color, dpf(8f)) }, LinearLayout.LayoutParams(dp(18), dp(18)).also { it.rightMargin = dp(12) })
            addView(label(l.name, 17f, C.TEXT, true).lin(0, WRAP, 1f))
            addView(label(Survey.types[l.type] + " · " + Survey.features.count { it.layer == l.name && it.type == l.type }, 14f, C.SUB))
            setOnClickListener { editLayer(l) }
        }
        b.addView(row.lin(l = dp(12), r = dp(12), b = dp(6)))
    }
    val c = card()
    c.addView(label("Add a layer", 15f, C.SUB, true))
    c.addView(buttons("＋ Points" to { editLayer(SLayer("", 0, Cat.colors[Survey.layers.size % 8])) },
        "＋ Lines" to { editLayer(SLayer("", 1, Cat.colors[Survey.layers.size % 8])) },
        "＋ Areas" to { editLayer(SLayer("", 2, Cat.colors[Survey.layers.size % 8])) }).lin(t = dp(6)))
    c.addView(label("Layers become separate layers in AutoCAD (DXF) and separate shapefiles in GIS.", 13f, C.SUB).lin(t = dp(6)))
    b.addView(c)
}

private fun MainActivity.editLayer(l: SLayer) {
    val isNew = !Survey.layers.contains(l)
    val col = vbox().apply { setPadding(dp(18), dp(8), dp(18), dp(8)) }
    val f = field("Layer name, e.g. Trees, Road edge, Plot", l.name)
    col.addView(f)
    var color = l.color
    val row = LinearLayout(this)
    fun draw() {
        row.removeAllViews()
        for (cc in Cat.colors) row.addView(label(if (cc == color) "✓" else "", 15f, 0xFFFFFFFF.toInt(), true).apply {
            gravity = Gravity.CENTER; background = rounded(cc, dpf(16f)); setOnClickListener { color = cc; draw() }
        }, LinearLayout.LayoutParams(dp(32), dp(32)).also { it.rightMargin = dp(6) })
    }
    draw()
    col.addView(HorizontalScrollView(this).apply { addView(row) }.lin(t = dp(10)))
    val dlg = AlertDialog.Builder(this).setTitle(if (isNew) "New " + Survey.types[l.type].lowercase(Locale.US) + " layer" else "Edit layer")
        .setView(col)
        .setPositiveButton("Save") { _, _ ->
            val n = f.text.toString().trim().ifBlank { Survey.types[l.type] + "s " + (Survey.layers.size + 1) }
            for (ft in Survey.features) if (ft.layer == l.name && ft.type == l.type) ft.layer = n
            l.name = n; l.color = color
            if (isNew) Survey.layers.add(l)
            Survey.save(); map.invalidate(); layersEditPanel()
        }
        .setNegativeButton("Cancel", null)
    if (!isNew && Survey.features.none { it.layer == l.name && it.type == l.type } && Survey.layers.count { it.type == l.type } > 1)
        dlg.setNeutralButton("Delete") { _, _ -> Survey.layers.remove(l); Survey.save(); layersEditPanel() }
    dlg.show()
}
