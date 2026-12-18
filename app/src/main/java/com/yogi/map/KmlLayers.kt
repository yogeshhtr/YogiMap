package com.yogi.map

import android.app.AlertDialog
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.view.MotionEvent
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import java.io.File
import java.util.Locale
import java.util.zip.CRC32

/** A KML/KMZ file opened in Yogi Map. color 0 = the file's own colours. */
class KLayer(val id: String, val name: String, var shown: Boolean, var color: Int) {
    @Volatile var doc: KDoc? = null
    @Volatile var pictures: List<Overlay> = emptyList()
}

/** The opened KML/KMZ files. The original file is kept, and read again when the app starts. */
object KmlLayers {
    val list = ArrayList<KLayer>()
    private lateinit var dir: File

    fun init(ctx: Context) {
        if (::dir.isInitialized) return
        dir = File(ctx.filesDir, "layers"); dir.mkdirs()
        try {
            val a = JSONArray(File(dir, "layers.json").readText())
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); list.add(KLayer(o.getString("id"), o.getString("name"), o.optBoolean("shown", true), o.optInt("color"))) }
        } catch (_: Exception) {}
    }

    fun save() {
        val a = JSONArray()
        for (l in list) a.put(JSONObject().put("id", l.id).put("name", l.name).put("shown", l.shown).put("color", l.color))
        try { File(dir, "layers.json").writeText(a.toString()) } catch (_: Exception) {}
    }

    private fun file(l: KLayer) = File(dir, l.id + ".dat")

    fun idOf(b: ByteArray): String { val c = CRC32(); c.update(b); return java.lang.Long.toHexString(c.value) + "-" + b.size }

    /** Reads a saved layer. Call off the main thread. */
    fun load(l: KLayer) {
        if (l.doc != null) return
        val d = try { Kml.open(file(l).readBytes()) } catch (_: Throwable) { return }
        l.pictures = pictures(d); l.doc = d
    }

    /** Decodes ground pictures, at most about 2000 px. */
    fun pictures(d: KDoc): List<Overlay> = d.images.mapNotNull { im ->
        try {
            val b = d.picture(im.href) ?: return@mapNotNull null
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(b, 0, b.size, o)
            var s = 1
            while (maxOf(o.outWidth, o.outHeight) / s > 2048) s *= 2
            val bmp = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s }) ?: return@mapNotNull null
            BitmapOverlay(bmp, im.north, im.west, im.south, im.east, im.rotation.toFloat())
        } catch (_: Throwable) { null }
    }

    fun write(id: String, b: ByteArray) { File(dir, "$id.dat").writeBytes(b) }

    fun remove(l: KLayer) { list.remove(l); file(l).delete(); save() }

    fun features(): List<XF> = list.filter { it.shown }.flatMap { l ->
        (l.doc?.items ?: emptyList()).map { XF(itemName(it), "", it.folder.ifBlank { l.name }, it.desc, it.type, points(it), 0L) }
    }

    fun itemName(i: KItem) = i.name.ifBlank { i.folder.ifBlank { Survey.types[i.type] } }

    fun points(i: KItem): List<SPt> {
        val p = i.lat.indices.map { SPt(i.lat[it], i.lon[it], if (i.alt[it] == 0.0) Double.NaN else i.alt[it], Double.NaN, 0) }
        // areas are closed by themselves: drop the repeated last corner
        return if (i.type == 2 && p.size > 3 && p.first().lat == p.last().lat && p.first().lon == p.last().lon) p.dropLast(1) else p
    }
}

/** Draws every shown KML/KMZ file. */
class KmlOverlay(private val act: MainActivity) : Overlay() {
    private val pt = Point()
    private val gp = GeoPoint(0.0, 0.0)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true }
    private val path = Path()
    private var seg = FloatArray(512)

    private fun pale(c: Int) = 0.299 * ((c shr 16) and 255) + 0.587 * ((c shr 8) and 255) + 0.114 * (c and 255) > 150

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        val pj = map.projection
        val den = map.context.resources.displayMetrics.density
        val bb = map.boundingBox
        val ph = (bb.latNorth - bb.latSouth) * 0.5; val pw = (bb.lonEast - bb.lonWest) * 0.5   // margin, also covers a turned map
        val labels = Store.bool("labels", true) && map.zoomLevelDouble >= 15
        t.textSize = 12 * den * textScale
        for (l in KmlLayers.list) {
            if (!l.shown) continue
            for (i in l.doc?.items ?: continue) {
                if (i.south > bb.latNorth + ph || i.north < bb.latSouth - ph || i.west > bb.lonEast + pw || i.east < bb.lonWest - pw) continue
                val col = if (l.color != 0) l.color else (i.color ?: 0xFFFF2D55.toInt()) or 0xFF000000.toInt()
                val casing = if (pale(col)) 0xCC000000.toInt() else 0xCCFFFFFF.toInt()   // edge so any colour shows on any map
                val n = i.lat.size
                if (i.type == 0) {
                    gp.setCoords(i.lat[0], i.lon[0]); pj.toPixels(gp, pt)
                    val x = pt.x.toFloat(); val y = pt.y.toFloat()
                    p.style = Paint.Style.FILL
                    p.color = casing; c.drawCircle(x, y, 6.5f * den, p)
                    p.color = col; c.drawCircle(x, y, 4.5f * den, p)
                    if (labels && i.name.isNotBlank()) {
                        c.save(); c.rotate(-map.mapOrientation, x, y)
                        t.style = Paint.Style.STROKE; t.strokeWidth = 3 * den; t.color = 0xEEFFFFFF.toInt(); c.drawText(i.name, x + 9 * den, y - 6 * den, t)
                        t.style = Paint.Style.FILL; t.color = C.TEXT; c.drawText(i.name, x + 9 * den, y - 6 * den, t)
                        c.restore()
                    }
                    continue
                }
                val segs = if (i.type == 2) n else n - 1
                if (seg.size < segs * 4) seg = FloatArray(segs * 4)
                path.rewind()
                var x0 = 0f; var y0 = 0f; var fx = 0f; var fy = 0f
                var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
                var k = 0
                for (j in 0 until n) {
                    gp.setCoords(i.lat[j], i.lon[j]); pj.toPixels(gp, pt)
                    val x = pt.x.toFloat(); val y = pt.y.toFloat()
                    if (j == 0) { fx = x; fy = y; path.moveTo(x, y) } else { seg[k++] = x0; seg[k++] = y0; seg[k++] = x; seg[k++] = y; path.lineTo(x, y) }
                    lo = minOf(lo, x, y); hi = maxOf(hi, x, y)
                    x0 = x; y0 = y
                }
                if (i.type == 2) {
                    seg[k++] = x0; seg[k++] = y0; seg[k++] = fx; seg[k++] = fy
                    path.close()
                    if (hi - lo < 8000) { p.style = Paint.Style.FILL; p.color = (col and 0x00FFFFFF) or 0x33000000; c.drawPath(path, p) }
                }
                p.style = Paint.Style.STROKE
                p.strokeWidth = 4.5f * den; p.color = casing; c.drawLines(seg, 0, k, p)
                p.strokeWidth = 2.5f * den; p.color = col; c.drawLines(seg, 0, k, p)
            }
        }
    }

    override fun onSingleTapConfirmed(e: MotionEvent, map: MapView): Boolean {
        if (act.pickTap == null && (act.capturing || act.measuring || act.hasTemp("pin"))) return false
        val g = map.projection.fromPixels(e.x.toInt(), e.y.toInt())
        val tol = 18.0 * map.context.resources.displayMetrics.density / map.projection.metersToPixels(1f)
        val my = 111320.0; val mx = 111320.0 * Math.cos(Math.toRadians(g.latitude))
        var best: KItem? = null; var bl: KLayer? = null; var bd = tol
        for (l in KmlLayers.list) if (l.shown) for (i in l.doc?.items ?: continue) {
            if (g.latitude > i.north + tol / my || g.latitude < i.south - tol / my || g.longitude > i.east + tol / mx || g.longitude < i.west - tol / mx) continue
            val n = i.lat.size
            for (j in 0 until n) {
                val ax = (i.lon[j] - g.longitude) * mx; val ay = (i.lat[j] - g.latitude) * my
                var d = Math.hypot(ax, ay)
                if (i.type == 0) d *= 0.5                                  // points are easier to hit than lines
                else if (j + 1 < n || i.type == 2) {
                    val q = (j + 1) % n
                    val dx = (i.lon[q] - i.lon[j]) * mx; val dy = (i.lat[q] - i.lat[j]) * my
                    val len = dx * dx + dy * dy
                    val s = if (len > 0) (-(ax * dx + ay * dy) / len).coerceIn(0.0, 1.0) else 0.0
                    d = Math.hypot(ax + s * dx, ay + s * dy)
                }
                if (d < bd) { bd = d; best = i; bl = l }
            }
        }
        val i = best ?: return false
        act.pickTap?.let { pick ->     // choosing a point: snap to the nearest corner of the drawing
            var k = 0; var kd = Double.MAX_VALUE
            for (j in i.lat.indices) { val d = Math.hypot((i.lon[j] - g.longitude) * mx, (i.lat[j] - g.latitude) * my); if (d < kd) { kd = d; k = j } }
            pick(Pick("📄 " + KmlLayers.itemName(i), i.lat[k], i.lon[k], if (i.alt[k] == 0.0) Double.NaN else i.alt[k]))
            return true
        }
        act.kmlItemPanel(bl ?: return false, i)
        return true
    }
}

// ================================================================ panels

/** Puts an opened KML/KMZ on the map and shows its panel (main thread). */
fun MainActivity.showKml(id: String, name: String, doc: KDoc, pics: List<Overlay>) {
    val l = KmlLayers.list.firstOrNull { it.id == id } ?: KLayer(id, name, true, 0).also { KmlLayers.list.add(it) }
    l.doc = doc; l.pictures = pics; l.shown = true
    KmlLayers.save()
    rebuildOverlays()
    kmlPanel(l)
    zoomKml(l)
}

fun MainActivity.zoomKml(l: KLayer) {
    val d = l.doc ?: return
    val c = ArrayList<GeoPoint>()
    for (i in d.items) { c.add(GeoPoint(i.north, i.east)); c.add(GeoPoint(i.south, i.west)) }
    for (i in d.images) { c.add(GeoPoint(i.north, i.east)); c.add(GeoPoint(i.south, i.west)) }
    zoomTo(c)
}

fun MainActivity.kmlPanel(l: KLayer) {
    openSheet()
    panel(l.name, sub = true) { b ->
        val c = card()
        val d = l.doc
        if (d == null) c.addView(label("This file could not be read. Remove it and open it again.", 15f, C.RED))
        else {
            c.addView(kv("Points · lines · areas", (0..2).joinToString(" · ") { t -> "${d.items.count { it.type == t }}" }, true).first)
            val len = d.items.filter { it.type == 1 }.sumOf { i -> Geo.pathLength(i.lat.indices.map { doubleArrayOf(i.lat[it], i.lon[it]) }) }
            if (len > 0) c.addView(kv("Total line length", distText(len)).first)
            if (d.images.isNotEmpty()) c.addView(kv("Pictures", "${l.pictures.size} of ${d.images.size}").first)
            if (d.warning != null) c.addView(label("⚠ ${d.warning}. Showing the rest.", 14f, C.ORANGE).lin(t = dp(6)))
            if (d.links > 0) c.addView(label("⚠ Parts of this file are links to the internet (network links), which are not shown.", 14f, C.ORANGE).lin(t = dp(6)))
        }
        c.addView(buttons("🔍 Zoom to it" to { zoomKml(l) }, (if (l.shown) "👁 Hide" else "👁 Show") to { l.shown = !l.shown; KmlLayers.save(); rebuildOverlays(); kmlPanel(l) }).lin(t = dp(8)))
        c.addView(buttons("📐 Copy to Survey" to { kmlToSurvey(l) }, "🗑 Remove" to {
            AlertDialog.Builder(this).setTitle("Remove ${l.name}?").setMessage("It is only removed from ${Brand.name}. Your original file is not touched.")
                .setPositiveButton("Remove") { _, _ -> KmlLayers.remove(l); rebuildOverlays(); layersPanel() }.setNegativeButton("Cancel", null).show()
        }).lin(t = dp(6)))
        c.addView(label("Colour", 14f, C.SUB).lin(t = dp(10)))
        val r = hbox()
        for ((n, col) in listOf("From file" to 0, "Red" to 0xFFFF3B30.toInt(), "Yellow" to 0xFFFFD60A.toInt(), "Blue" to 0xFF007AFF.toInt(), "Green" to 0xFF34C759.toInt(), "Pink" to 0xFFFF2D95.toInt()))
            r.addView(chip(n, l.color == col) { l.color = col; KmlLayers.save(); map.invalidate(); kmlPanel(l) })
        c.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) })
        c.addView(label("Tap any shape on the map to see its name and size. Copy to Survey lets you edit it and export it to AutoCAD, Shapefile or KMZ. Files stay in 🗺 Maps → My files.", 13f, C.SUB).lin(t = dp(6)))
        b.addView(c)
    }
}

fun MainActivity.kmlItemPanel(l: KLayer, i: KItem) {
    openSheet()
    panel(KmlLayers.itemName(i), sub = true) { b ->
        val c = card()
        c.addView(label(listOf(l.name, i.folder).filter { it.isNotBlank() }.distinct().joinToString(" · "), 14f, C.SUB))
        if (i.desc.isNotBlank()) c.addView(label(i.desc, 16f).lin(t = dp(6)))
        val ring = i.lat.indices.map { doubleArrayOf(i.lat[it], i.lon[it]) }
        if (i.type == 0) {
            c.addView(kv("Lat, Lon", Geo.dec(i.lat[0], i.lon[0]), true).first)
            c.addView(kv("UTM", Geo.utm(i.lat[0], i.lon[0])).first)
            if (Geo.showMutm(i.lat[0], i.lon[0])) c.addView(kv("Nepal MUTM", Geo.mutm(i.lat[0], i.lon[0])).first)
            if (!i.alt[0].isNaN() && i.alt[0] != 0.0) c.addView(kv("Height in file", String.format(Locale.US, "%.2f m", i.alt[0])).first)
        } else {
            c.addView(kv(if (i.type == 2) "Perimeter" else "Length", distText(Geo.pathLength(if (i.type == 2) ring + listOf(ring[0]) else ring)), true).first)
            if (i.type == 2) { val a = Geo.area(ring); c.addView(kv("Area", areaText(a), true).first); c.addView(kv("Nepal units", areaNepal(a)).first) }
            c.addView(kv("Corners", "${i.lat.size}").first)
        }
        val mid = i.lat.size / 2
        c.addView(buttons("🧭 Route here" to { routePanel(i.lat[mid], i.lon[mid], KmlLayers.itemName(i)) },
            (if (i.type == 0) "⭐ Save place" else "📈 Profile") to { if (i.type == 0) editPoint(null, i.lat[0], i.lon[0], i.alt[0]) else profilePanel(KmlLayers.itemName(i), ring) }).lin(t = dp(8)))
        if (i.type > 0) c.addView(button("🎯 Follow this line (chainage, offset)") { layoutPanel(KmlLayers.itemName(i), ring) }.lin(t = dp(6)))
        else c.addView(button("➕ Add to project") { attributesDialog(null, 0, arrayListOf(KmlLayers.points(i)[0]), KmlLayers.itemName(i)) }.lin(t = dp(6)))
        c.addView(buttons("🗂 Whole file" to { kmlPanel(l) }).lin(t = dp(6)))
        b.addView(c)
    }
}

private fun MainActivity.kmlToSurvey(l: KLayer) {
    val items = l.doc?.items ?: return
    AlertDialog.Builder(this).setTitle("Copy ${items.size} shapes to Survey?")
        .setPositiveButton("Copy") { _, _ ->
            var id = maxOf(Db.newId(), (Survey.features.maxOfOrNull { it.id } ?: 0L) + 1)
            val base = l.name.substringBeforeLast('.')
            for (i in items) {
                val pts = ArrayList(KmlLayers.points(i))
                if (Survey.layers.none { it.name == base && it.type == i.type }) Survey.layers.add(SLayer(base, i.type, Cat.colors[Survey.layers.size % Cat.colors.size]))
                Survey.features.add(Feature(id++, base, i.type, KmlLayers.itemName(i), "", i.desc, pts, System.currentTimeMillis()))
            }
            Survey.save()
            l.shown = false; KmlLayers.save()      // the copy is drawn instead
            rebuildOverlays(); toast("Copied to Survey"); showTab(MainActivity.T_SURVEY)
        }.setNegativeButton("Cancel", null).show()
}
