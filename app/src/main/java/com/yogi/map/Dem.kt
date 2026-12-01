package com.yogi.map

import android.content.Context
import android.graphics.BitmapFactory
import java.io.File
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Elevation model from the open AWS Terrain Tiles (Mapzen "terrarium" PNG tiles; SRTM 30 m and others).
 * Tiles are cached on the phone, so analyses work again offline in areas already used.
 */
object Dem {
    private const val URL = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/%d/%d/%d.png"
    const val CREDIT = "Terrain: AWS Terrain Tiles (Mapzen) — SRTM, GMTED2010, ETOPO1 and others"
    private lateinit var dir: File
    private val mem = object : LinkedHashMap<String, FloatArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>?) = size > 40
    }

    fun init(ctx: Context) { if (!::dir.isInitialized) { dir = File(ctx.cacheDir, "dem"); dir.mkdirs() } }

    /** 256×256 elevations (m) for one tile, or null when offline and not cached. Call off the main thread. */
    fun tile(z: Int, x: Int, y: Int): FloatArray? {
        val n = 1 shl z
        val xx = ((x % n) + n) % n
        if (y < 0 || y >= n) return null
        val key = "$z/$xx/$y"
        synchronized(mem) { mem[key]?.let { return it } }
        val f = File(dir, "${z}_${xx}_$y.png")
        var bytes: ByteArray? = if (f.exists() && f.length() > 0) f.readBytes() else null
        if (bytes == null) {
            bytes = try { Net.bytes(String.format(java.util.Locale.US, URL, z, xx, y)) } catch (_: Exception) { null } ?: return null
            try { f.writeBytes(bytes) } catch (_: Exception) {}
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val px = IntArray(256 * 256)
        bmp.getPixels(px, 0, 256, 0, 0, 256, 256)
        bmp.recycle()
        val e = FloatArray(256 * 256)
        for (i in px.indices) {
            val c = px[i]
            e[i] = (((c shr 16) and 0xFF) * 256f + ((c shr 8) and 0xFF) + (c and 0xFF) / 256f) - 32768f
        }
        synchronized(mem) { mem[key] = e }
        return e
    }

    // ---- Web Mercator pixel space at zoom z
    fun gx(lon: Double, z: Int) = (lon + 180) / 360 * 256.0 * (1 shl z)
    fun gy(lat: Double, z: Int): Double {
        val r = Math.toRadians(lat.coerceIn(-85.05, 85.05))
        return (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * 256.0 * (1 shl z)
    }
    fun lonOf(gx: Double, z: Int) = gx / (256.0 * (1 shl z)) * 360 - 180
    fun latOf(gy: Double, z: Int): Double {
        val n = PI - 2 * PI * gy / (256.0 * (1 shl z))
        return Math.toDegrees(atan(0.5 * (exp(n) - exp(-n))))
    }
    /** Ground size of one pixel in metres. */
    fun cell(lat: Double, z: Int) = 156543.03392 * cos(Math.toRadians(lat)) / (1 shl z)

    private fun raw(ix: Int, iy: Int, z: Int): Float? {
        val t = tile(z, (ix).floorDiv(256), (iy).floorDiv(256)) ?: return null
        return t[(iy).mod(256) * 256 + (ix).mod(256)]
    }

    /** Bilinear elevation at a point (m), or null. Call off the main thread. */
    fun elevation(lat: Double, lon: Double, z: Int = 13): Double? {
        val x = gx(lon, z) - 0.5; val y = gy(lat, z) - 0.5
        val x0 = Math.floor(x).toInt(); val y0 = Math.floor(y).toInt()
        val fx = x - x0; val fy = y - y0
        val a = raw(x0, y0, z) ?: return null; val b = raw(x0 + 1, y0, z) ?: return null
        val c = raw(x0, y0 + 1, z) ?: return null; val d = raw(x0 + 1, y0 + 1, z) ?: return null
        return (a * (1 - fx) * (1 - fy) + b * fx * (1 - fy) + c * (1 - fx) * fy + d * fx * fy)
    }

    /** Slope (degrees) and aspect (degrees from north, direction the slope faces) by Horn's method. */
    fun slopeAspect(lat: Double, lon: Double, z: Int = 13): DoubleArray? {
        val ix = gx(lon, z).toInt(); val iy = gy(lat, z).toInt()
        val v = Array(3) { r -> DoubleArray(3) { c -> raw(ix + c - 1, iy + r - 1, z)?.toDouble() ?: return null } }
        val s = cell(lat, z)
        val dzdx = ((v[0][2] + 2 * v[1][2] + v[2][2]) - (v[0][0] + 2 * v[1][0] + v[2][0])) / (8 * s)
        val dzdy = ((v[2][0] + 2 * v[2][1] + v[2][2]) - (v[0][0] + 2 * v[0][1] + v[0][2])) / (8 * s)   // +y is south
        val slope = Math.toDegrees(atan(sqrt(dzdx * dzdx + dzdy * dzdy)))
        val aspect = (Math.toDegrees(Math.atan2(-dzdx, dzdy)) + 360) % 360
        return doubleArrayOf(slope, aspect)
    }

    class PP(val d: Double, val e: Double, val lat: Double, val lon: Double)

    /** Elevation profile along a path of (lat, lon), n samples. */
    fun profile(path: List<DoubleArray>, n: Int = 300, z: Int = 13): List<PP> {
        if (path.size < 2) return emptyList()
        val seg = DoubleArray(path.size)
        for (i in 1 until path.size) seg[i] = seg[i - 1] + Geo.distance(path[i - 1][0], path[i - 1][1], path[i][0], path[i][1])
        val total = seg.last()
        val out = ArrayList<PP>()
        var k = 1
        for (i in 0 until n) {
            val d = total * i / (n - 1)
            while (k < path.size - 1 && seg[k] < d) k++
            val t = if (seg[k] - seg[k - 1] > 0) (d - seg[k - 1]) / (seg[k] - seg[k - 1]) else 0.0
            val la = path[k - 1][0] + (path[k][0] - path[k - 1][0]) * t
            val lo = path[k - 1][1] + (path[k][1] - path[k - 1][1]) * t
            val e = elevation(la, lo, z) ?: continue
            out.add(PP(d, e, la, lo))
        }
        return out
    }

    /** A block of elevations in pixel space at zoom z. */
    class Grid(val z: Int, val x0: Int, val y0: Int, val w: Int, val h: Int, val e: FloatArray) {
        fun lat(r: Int) = latOf(y0 + r + 0.5, z)
        fun lon(c: Int) = lonOf(x0 + c + 0.5, z)
        val cellM: Double get() = cell(lat(h / 2), z)
    }

    /** Elevations for a box. progress(done, total) is called per tile. Null if a tile is missing (offline). */
    fun grid(north: Double, south: Double, east: Double, west: Double, z: Int, progress: (Int, Int) -> Unit = { _, _ -> }): Grid? {
        val x0 = gx(west, z).toInt(); val x1 = gx(east, z).toInt()
        val y0 = gy(north, z).toInt(); val y1 = gy(south, z).toInt()
        val w = x1 - x0 + 1; val h = y1 - y0 + 1
        if (w < 3 || h < 3 || w.toLong() * h > 4_000_000L) return null
        val e = FloatArray(w * h)
        val tx0 = (x0).floorDiv(256); val tx1 = (x1).floorDiv(256)
        val ty0 = (y0).floorDiv(256); val ty1 = (y1).floorDiv(256)
        val total = (tx1 - tx0 + 1) * (ty1 - ty0 + 1)
        var done = 0
        for (ty in ty0..ty1) for (tx in tx0..tx1) {
            val t = tile(z, tx, ty) ?: return null
            done++; progress(done, total)
            val cx0 = max(x0, tx * 256); val cx1 = min(x1, tx * 256 + 255)
            val cy0 = max(y0, ty * 256); val cy1 = min(y1, ty * 256 + 255)
            for (gyy in cy0..cy1) {
                val src = (gyy - ty * 256) * 256
                val dst = (gyy - y0) * w
                for (gxx in cx0..cx1) e[dst + gxx - x0] = t[src + gxx - tx * 256]
            }
        }
        return Grid(z, x0, y0, w, h, e)
    }
}

/** A binary min-heap of cell indices keyed by elevation (for priority-flood). */
private class Heap(cap: Int) {
    private var k = FloatArray(cap); private var v = IntArray(cap); var size = 0
    fun push(key: Float, idx: Int) {
        if (size == k.size) { k = k.copyOf(size * 2); v = v.copyOf(size * 2) }
        var i = size++
        k[i] = key; v[i] = idx
        while (i > 0) { val p = (i - 1) / 2; if (k[p] <= k[i]) break; swap(i, p); i = p }
    }
    fun popIdx(): Int {
        val top = v[0]
        size--
        k[0] = k[size]; v[0] = v[size]
        var i = 0
        while (true) {
            val l = 2 * i + 1; val r = l + 1; var m = i
            if (l < size && k[l] < k[m]) m = l
            if (r < size && k[r] < k[m]) m = r
            if (m == i) break
            swap(i, m); i = m
        }
        return top
    }
    private fun swap(a: Int, b: Int) { val tk = k[a]; k[a] = k[b]; k[b] = tk; val tv = v[a]; v[a] = v[b]; v[b] = tv }
}

/** Watershed (catchment) delineation: priority-flood depression filling, D8 flow, upstream area. */
object Hydro {
    private val DX = intArrayOf(1, 1, 0, -1, -1, -1, 0, 1)
    private val DY = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1)

    class Result(
        val g: Dem.Grid, val mask: BooleanArray, val stream: BooleanArray, val outlet: Int,
        val areaKm2: Double, val minE: Double, val maxE: Double, val meanE: Double, val meanSlope: Double,
        val longestM: Double, val touchesEdge: Boolean, val outline: List<DoubleArray>, val streamCells: Int
    )

    fun delineate(g: Dem.Grid, lat: Double, lon: Double, step: (String) -> Unit): Result? {
        val w = g.w; val h = g.h; val n = w * h
        val cm = g.cellM
        // 1. priority-flood fill with a tiny gradient so every cell drains to the edge
        step("Filling sinks…")
        val f = g.e.copyOf()
        val seen = BooleanArray(n)
        val heap = Heap(4 * (w + h) + 16)
        for (c in 0 until w) { push(heap, f, seen, c); push(heap, f, seen, (h - 1) * w + c) }
        for (r in 1 until h - 1) { push(heap, f, seen, r * w); push(heap, f, seen, r * w + w - 1) }
        while (heap.size > 0) {
            val i = heap.popIdx()
            val x = i % w; val y = i / w
            for (d in 0 until 8) {
                val nx = x + DX[d]; val ny = y + DY[d]
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                val j = ny * w + nx
                if (seen[j]) continue
                seen[j] = true
                val minE = Math.nextUp(f[i])
                if (f[j] < minE) f[j] = minE
                heap.push(f[j], j)
            }
        }
        // 2. D8 flow directions (steepest drop)
        step("Finding flow directions…")
        val dir = ByteArray(n) { -1 }
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            var best = 0.0; var bd = -1
            for (d in 0 until 8) {
                val nx = x + DX[d]; val ny = y + DY[d]
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                val drop = (f[i] - f[ny * w + nx]) / (if (d % 2 == 1) 1.41421356 else 1.0)
                if (drop > best) { best = drop; bd = d }
            }
            dir[i] = bd.toByte()
        }
        // 3. flow accumulation (cells upstream, including itself)
        step("Adding up the water…")
        val indeg = ByteArray(n)
        for (i in 0 until n) { val d = dir[i].toInt(); if (d >= 0) { val j = i + DY[d] * w + DX[d]; indeg[j]++ } }
        val acc = IntArray(n) { 1 }
        val q = IntArray(n); var qh = 0; var qt = 0
        for (i in 0 until n) if (indeg[i].toInt() == 0) q[qt++] = i
        while (qh < qt) {
            val i = q[qh++]
            val d = dir[i].toInt()
            if (d < 0) continue
            val j = i + DY[d] * w + DX[d]
            acc[j] += acc[i]
            indeg[j]--
            if (indeg[j].toInt() == 0) q[qt++] = j
        }
        // 4. snap the outlet to the biggest stream within ~150 m
        val ox = (Dem.gx(lon, g.z) - g.x0).toInt(); val oy = (Dem.gy(lat, g.z) - g.y0).toInt()
        if (ox < 1 || oy < 1 || ox >= w - 1 || oy >= h - 1) return null
        val rad = max(2, (150 / cm).toInt())
        var outlet = oy * w + ox
        for (yy in max(0, oy - rad)..min(h - 1, oy + rad)) for (xx in max(0, ox - rad)..min(w - 1, ox + rad)) {
            val j = yy * w + xx
            if ((xx - ox) * (xx - ox) + (yy - oy) * (yy - oy) <= rad * rad && acc[j] > acc[outlet]) outlet = j
        }
        // 5. everything that drains to the outlet; flow length to the outlet
        step("Tracing the catchment…")
        val mask = BooleanArray(n)
        val len = FloatArray(n)
        qh = 0; qt = 0
        q[qt++] = outlet; mask[outlet] = true
        var edge = false
        while (qh < qt) {
            val i = q[qh++]
            val x = i % w; val y = i / w
            if (x == 0 || y == 0 || x == w - 1 || y == h - 1) edge = true
            for (d in 0 until 8) {
                val nx = x + DX[d]; val ny = y + DY[d]
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                val j = ny * w + nx
                if (mask[j]) continue
                val dj = dir[j].toInt()
                if (dj >= 0 && nx + DX[dj] == x && ny + DY[dj] == y) {
                    mask[j] = true
                    len[j] = len[i] + (cm * (if (dj % 2 == 1) 1.41421356 else 1.0)).toFloat()
                    q[qt++] = j
                }
            }
        }
        val count = qt
        // 6. statistics
        var sumE = 0.0; var mn = Double.MAX_VALUE; var mx = -Double.MAX_VALUE; var longest = 0.0; var sumS = 0.0; var ns = 0
        val streamThresh = max(50, (1_000_000 / (cm * cm)).toInt())   // about 1 km² draining area
        val stream = BooleanArray(n)
        var streamCells = 0
        for (k in 0 until count) {
            val i = q[k]
            val e = g.e[i].toDouble()
            sumE += e; if (e < mn) mn = e; if (e > mx) mx = e
            if (len[i] > longest) longest = len[i].toDouble()
            val x = i % w; val y = i / w
            if (x in 1 until w - 1 && y in 1 until h - 1) {
                val dzdx = (g.e[i + 1] - g.e[i - 1]) / (2 * cm); val dzdy = (g.e[i + w] - g.e[i - w]) / (2 * cm)
                sumS += Math.toDegrees(atan(sqrt(dzdx * dzdx + dzdy * dzdy))); ns++
            }
            if (acc[i] >= streamThresh) { stream[i] = true; streamCells++ }
        }
        val area = count * cm * cm / 1e6
        step("Drawing the boundary…")
        val outline = trace(mask, w, h).map { p -> doubleArrayOf(Dem.latOf(g.y0 + p[1], g.z), Dem.lonOf(g.x0 + p[0], g.z)) }
        return Result(g, mask, stream, outlet, area, mn, mx, sumE / count, if (ns > 0) sumS / ns else 0.0, longest, edge, outline, streamCells)
    }

    private fun push(heap: Heap, f: FloatArray, seen: BooleanArray, i: Int) { if (!seen[i]) { seen[i] = true; heap.push(f[i], i) } }

    /** Outline of the mask as pixel-corner coordinates (walks the cell edges clockwise). */
    private fun trace(mask: BooleanArray, w: Int, h: Int): List<DoubleArray> {
        fun inside(x: Int, y: Int) = x in 0 until w && y in 0 until h && mask[y * w + x]
        var sx = -1; var sy = -1
        loop@ for (y in 0 until h) for (x in 0 until w) if (mask[y * w + x]) { sx = x; sy = y; break@loop }
        if (sx < 0) return emptyList()
        // walk along vertex grid; start at top-left corner of the first cell, heading east
        val out = ArrayList<DoubleArray>()
        var x = sx; var y = sy; var dx = 1; var dy = 0
        val limit = 4 * (w + h) * 50
        var steps = 0
        out.add(doubleArrayOf(x.toDouble(), y.toDouble()))
        x += dx; y += dy
        while (steps < limit) {
            // the four cells around vertex (x, y); walk with the region on the right-hand side
            val tl = inside(x - 1, y - 1); val tr = inside(x, y - 1); val bl = inside(x - 1, y); val br = inside(x, y)
            when {
                dx == 1 -> { if (tr) { dx = 0; dy = -1 } else if (!br) { dx = 0; dy = 1 } }
                dx == -1 -> { if (bl) { dx = 0; dy = 1 } else if (!tl) { dx = 0; dy = -1 } }
                dy == 1 -> { if (br) { dx = 1; dy = 0 } else if (!bl) { dx = -1; dy = 0 } }
                else -> { if (tl) { dx = -1; dy = 0 } else if (!tr) { dx = 1; dy = 0 } }
            }
            if (x == sx && y == sy && dx == 1 && dy == 0) break
            out.add(doubleArrayOf(x.toDouble(), y.toDouble()))
            x += dx; y += dy
            steps++
        }
        // drop points on straight runs
        val simple = ArrayList<DoubleArray>()
        for (i in out.indices) {
            val a = out[(i - 1 + out.size) % out.size]; val b = out[i]; val c = out[(i + 1) % out.size]
            if ((b[0] - a[0]) * (c[1] - b[1]) != (b[1] - a[1]) * (c[0] - b[0])) simple.add(b)
        }
        return simple
    }

    /** Kirpich time of concentration, minutes. */
    fun kirpich(lengthM: Double, dropM: Double): Double {
        val s = max(dropM / max(lengthM, 1.0), 0.0005)
        return 0.0195 * Math.pow(lengthM, 0.77) * Math.pow(s, -0.385)
    }
}
