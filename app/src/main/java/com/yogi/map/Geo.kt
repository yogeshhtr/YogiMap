package com.yogi.map

import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Coordinates, distances, areas and coordinate formats.
 * Distances use Vincenty's formula on the WGS84 ellipsoid (mm accuracy); areas are computed in UTM
 * and corrected for the UTM scale factor, so they match GIS / AutoCAD results.
 */
object Geo {
    const val R = 6371008.8
    private const val A = 6378137.0
    private const val F = 1 / 298.257223563
    private const val B = A * (1 - F)

    private fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
        val dp = p2 - p1; val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * R * atan2(sqrt(a), sqrt(1 - a))
    }

    /** Ellipsoidal distance in metres (Vincenty inverse); falls back to the sphere if it does not converge. */
    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (lat1 == lat2 && lon1 == lon2) return 0.0
        val l = Math.toRadians(lon2 - lon1)
        val u1 = atan((1 - F) * tan(Math.toRadians(lat1)))
        val u2 = atan((1 - F) * tan(Math.toRadians(lat2)))
        val sinU1 = sin(u1); val cosU1 = cos(u1); val sinU2 = sin(u2); val cosU2 = cos(u2)
        var lambda = l
        var iter = 0
        var sinSigma: Double; var cosSigma: Double; var sigma: Double; var cosSqAlpha: Double; var cos2SigmaM: Double
        do {
            val sinL = sin(lambda); val cosL = cos(lambda)
            sinSigma = sqrt((cosU2 * sinL) * (cosU2 * sinL) + (cosU1 * sinU2 - sinU1 * cosU2 * cosL) * (cosU1 * sinU2 - sinU1 * cosU2 * cosL))
            if (sinSigma == 0.0) return 0.0
            cosSigma = sinU1 * sinU2 + cosU1 * cosU2 * cosL
            sigma = atan2(sinSigma, cosSigma)
            val sinAlpha = cosU1 * cosU2 * sinL / sinSigma
            cosSqAlpha = 1 - sinAlpha * sinAlpha
            cos2SigmaM = if (cosSqAlpha != 0.0) cosSigma - 2 * sinU1 * sinU2 / cosSqAlpha else 0.0
            val c = F / 16 * cosSqAlpha * (4 + F * (4 - 3 * cosSqAlpha))
            val prev = lambda
            lambda = l + (1 - c) * F * sinAlpha * (sigma + c * sinSigma * (cos2SigmaM + c * cosSigma * (-1 + 2 * cos2SigmaM * cos2SigmaM)))
            if (abs(lambda - prev) < 1e-12) break
        } while (++iter < 100)
        if (iter >= 100) return haversine(lat1, lon1, lat2, lon2)
        val uSq = cosSqAlpha * (A * A - B * B) / (B * B)
        val aa = 1 + uSq / 16384 * (4096 + uSq * (-768 + uSq * (320 - 175 * uSq)))
        val bb = uSq / 1024 * (256 + uSq * (-128 + uSq * (74 - 47 * uSq)))
        val dSigma = bb * sinSigma * (cos2SigmaM + bb / 4 * (cosSigma * (-1 + 2 * cos2SigmaM * cos2SigmaM) -
                bb / 6 * cos2SigmaM * (-3 + 4 * sinSigma * sinSigma) * (-3 + 4 * cos2SigmaM * cos2SigmaM)))
        return B * aa * (sigma - dSigma)
    }

    /** Initial compass bearing 0..360 from point 1 to point 2. */
    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    /** Length of a path of (lat, lon) pairs. */
    fun pathLength(pts: List<DoubleArray>): Double {
        var d = 0.0
        for (i in 1 until pts.size) d += distance(pts[i - 1][0], pts[i - 1][1], pts[i][0], pts[i][1])
        return d
    }

    /** Area in m² of a closed polygon on the ellipsoid (UTM, scale-factor corrected; sphere for huge areas). */
    fun area(pts: List<DoubleArray>): Double {
        if (pts.size < 3) return 0.0
        val minLon = pts.minOf { it[1] }; val maxLon = pts.maxOf { it[1] }
        if (maxLon - minLon < 6) {
            val cLat = pts.sumOf { it[0] } / pts.size; val cLon = pts.sumOf { it[1] } / pts.size
            val zone = utmZone(cLat, cLon)
            val south = cLat < 0
            val xy = pts.map { utmXY(it[0], it[1], zone, south) }
            var s = 0.0
            for (i in xy.indices) { val a = xy[i]; val b = xy[(i + 1) % xy.size]; s += a[0] * b[1] - b[0] * a[1] }
            val cx = xy.sumOf { it[0] } / xy.size - 500000
            val k = 0.9996 * (1 + cx * cx / (2 * R * R))   // UTM scale factor near the polygon
            return abs(s) / 2 / (k * k)
        }
        var s = 0.0
        for (i in pts.indices) {
            val a = pts[i]; val b = pts[(i + 1) % pts.size]
            s += Math.toRadians(b[1] - a[1]) * (2 + sin(Math.toRadians(a[0])) + sin(Math.toRadians(b[0])))
        }
        return abs(s * R * R / 2)
    }

    fun compass(deg: Double): String {
        val names = arrayOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
        return names[(((deg % 360) + 360) % 360 / 22.5 + 0.5).toInt() % 16]
    }

    fun dec(lat: Double, lon: Double): String = String.format(Locale.US, "%.6f, %.6f", lat, lon)

    private fun dms1(v: Double, pos: Char, neg: Char): String {
        val a = abs(v)
        var d = a.toInt()
        var m = ((a - d) * 60).toInt()
        var s = ((a - d) * 60 - m) * 60
        if (s >= 59.995) { s = 0.0; m++ }
        if (m >= 60) { m = 0; d++ }
        return String.format(Locale.US, "%d°%02d′%05.2f″%c", d, m, s, if (v >= 0) pos else neg)
    }

    fun dms(lat: Double, lon: Double): String = dms1(lat, 'N', 'S') + "  " + dms1(lon, 'E', 'W')

    fun utmZone(lat: Double, lon: Double): Int {
        var zone = floor((lon + 180) / 6).toInt() + 1
        if (zone > 60) zone = 60
        if (zone < 1) zone = 1
        if (lat >= 56 && lat < 64 && lon >= 3 && lon < 12) zone = 32
        if (lat >= 72) {
            if (lon >= 0 && lon < 9) zone = 31
            else if (lon >= 9 && lon < 21) zone = 33
            else if (lon >= 21 && lon < 33) zone = 35
            else if (lon >= 33 && lon < 42) zone = 37
        }
        return zone
    }

    /** UTM easting/northing (WGS84) in a given zone, so a whole job can share one zone. */
    fun utmXY(lat: Double, lon: Double, zone: Int, south: Boolean): DoubleArray {
        val k0 = 0.9996
        val e2 = F * (2 - F)
        val ep2 = e2 / (1 - e2)
        val lon0 = Math.toRadians((zone - 1) * 6 - 180 + 3.0)
        val phi = Math.toRadians(lat)
        val n = A / sqrt(1 - e2 * sin(phi) * sin(phi))
        val t = tan(phi) * tan(phi)
        val c = ep2 * cos(phi) * cos(phi)
        val aa = cos(phi) * (Math.toRadians(lon) - lon0)
        val m = A * ((1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2 * e2 * e2 / 256) * phi -
                (3 * e2 / 8 + 3 * e2 * e2 / 32 + 45 * e2 * e2 * e2 / 1024) * sin(2 * phi) +
                (15 * e2 * e2 / 256 + 45 * e2 * e2 * e2 / 1024) * sin(4 * phi) -
                (35 * e2 * e2 * e2 / 3072) * sin(6 * phi))
        val x = k0 * n * (aa + (1 - t + c) * aa * aa * aa / 6 +
                (5 - 18 * t + t * t + 72 * c - 58 * ep2) * aa * aa * aa * aa * aa / 120) + 500000
        var y = k0 * (m + n * tan(phi) * (aa * aa / 2 + (5 - t + 9 * c + 4 * c * c) * aa * aa * aa * aa / 24 +
                (61 - 58 * t + t * t + 600 * c - 330 * ep2) * aa * aa * aa * aa * aa * aa / 720))
        if (south) y += 10_000_000
        return doubleArrayOf(x, y)
    }

    /** UTM (WGS84) back to latitude, longitude. */
    fun utmToLatLon(zone: Int, south: Boolean, e: Double, n: Double): DoubleArray {
        val k0 = 0.9996
        val e2 = F * (2 - F)
        val ep2 = e2 / (1 - e2)
        val e1 = (1 - sqrt(1 - e2)) / (1 + sqrt(1 - e2))
        val x = e - 500000
        val y = if (south) n - 10_000_000 else n
        val mu = y / k0 / (A * (1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2 * e2 * e2 / 256))
        val phi1 = mu + (3 * e1 / 2 - 27 * e1 * e1 * e1 / 32) * sin(2 * mu) + (21 * e1 * e1 / 16 - 55 * e1 * e1 * e1 * e1 / 32) * sin(4 * mu) +
                (151 * e1 * e1 * e1 / 96) * sin(6 * mu) + (1097 * e1 * e1 * e1 * e1 / 512) * sin(8 * mu)
        val s1 = sin(phi1); val c1 = cos(phi1); val t1 = tan(phi1) * tan(phi1)
        val n1 = A / sqrt(1 - e2 * s1 * s1)
        val cc = ep2 * c1 * c1
        val r1 = A * (1 - e2) / Math.pow(1 - e2 * s1 * s1, 1.5)
        val d = x / (n1 * k0)
        val lat = phi1 - (n1 * tan(phi1) / r1) * (d * d / 2 - (5 + 3 * t1 + 10 * cc - 4 * cc * cc - 9 * ep2) * d * d * d * d / 24 +
                (61 + 90 * t1 + 298 * cc + 45 * t1 * t1 - 252 * ep2 - 3 * cc * cc) * d * d * d * d * d * d / 720)
        val lon = ((zone - 1) * 6 - 180 + 3.0) + Math.toDegrees((d - (1 + 2 * t1 + cc) * d * d * d / 6 +
                (5 - 2 * cc + 28 * t1 - 3 * cc * cc + 8 * ep2 + 24 * t1 * t1) * d * d * d * d * d / 120) / c1)
        return doubleArrayOf(Math.toDegrees(lat), lon)
    }

    /** "45R 334567.12 E  3065432.45 N" (WGS84). */
    fun utm(lat: Double, lon: Double): String {
        if (lat < -80 || lat > 84) return "outside UTM (polar)"
        val zone = utmZone(lat, lon)
        val xy = utmXY(lat, lon, zone, lat < 0)
        val bands = "CDEFGHJKLMNPQRSTUVWXX"
        val band = bands[((lat + 80) / 8).toInt().coerceIn(0, 20)]
        return String.format(Locale.US, "%d%c %.2f E  %.2f N", zone, band, xy[0], xy[1])
    }

    // ------------------------------------------------------------ any Transverse Mercator, any ellipsoid
    class Ell(val a: Double, val f: Double)
    val WGS84 = Ell(A, F)
    /** Everest 1830 (1937 Adjustment), used by Nepal's Nagarkot datum (EPSG:7015). */
    val EVEREST = Ell(6377276.345, 1 / 300.8017)

    fun tmXY(lat: Double, lon: Double, el: Ell, lon0: Double, k0: Double, fe: Double, fn: Double): DoubleArray {
        val a = el.a; val e2 = el.f * (2 - el.f); val ep2 = e2 / (1 - e2)
        val phi = Math.toRadians(lat)
        val n = a / sqrt(1 - e2 * sin(phi) * sin(phi))
        val t = tan(phi) * tan(phi)
        val c = ep2 * cos(phi) * cos(phi)
        val aa = cos(phi) * Math.toRadians(lon - lon0)
        val m = a * ((1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2 * e2 * e2 / 256) * phi -
                (3 * e2 / 8 + 3 * e2 * e2 / 32 + 45 * e2 * e2 * e2 / 1024) * sin(2 * phi) +
                (15 * e2 * e2 / 256 + 45 * e2 * e2 * e2 / 1024) * sin(4 * phi) -
                (35 * e2 * e2 * e2 / 3072) * sin(6 * phi))
        val x = k0 * n * (aa + (1 - t + c) * aa * aa * aa / 6 + (5 - 18 * t + t * t + 72 * c - 58 * ep2) * aa * aa * aa * aa * aa / 120) + fe
        val y = k0 * (m + n * tan(phi) * (aa * aa / 2 + (5 - t + 9 * c + 4 * c * c) * aa * aa * aa * aa / 24 +
                (61 - 58 * t + t * t + 600 * c - 330 * ep2) * aa * aa * aa * aa * aa * aa / 720)) + fn
        return doubleArrayOf(x, y)
    }

    fun tmInv(xIn: Double, yIn: Double, el: Ell, lon0: Double, k0: Double, fe: Double, fn: Double): DoubleArray {
        val a = el.a; val e2 = el.f * (2 - el.f); val ep2 = e2 / (1 - e2)
        val e1 = (1 - sqrt(1 - e2)) / (1 + sqrt(1 - e2))
        val x = xIn - fe; val y = yIn - fn
        val mu = y / k0 / (a * (1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2 * e2 * e2 / 256))
        val p1 = mu + (3 * e1 / 2 - 27 * e1 * e1 * e1 / 32) * sin(2 * mu) + (21 * e1 * e1 / 16 - 55 * e1 * e1 * e1 * e1 / 32) * sin(4 * mu) +
                (151 * e1 * e1 * e1 / 96) * sin(6 * mu) + (1097 * e1 * e1 * e1 * e1 / 512) * sin(8 * mu)
        val s1 = sin(p1); val c1 = cos(p1); val t1 = tan(p1) * tan(p1)
        val n1 = a / sqrt(1 - e2 * s1 * s1)
        val cc = ep2 * c1 * c1
        val r1 = a * (1 - e2) / Math.pow(1 - e2 * s1 * s1, 1.5)
        val d = x / (n1 * k0)
        val lat = p1 - (n1 * tan(p1) / r1) * (d * d / 2 - (5 + 3 * t1 + 10 * cc - 4 * cc * cc - 9 * ep2) * d * d * d * d / 24 +
                (61 + 90 * t1 + 298 * cc + 45 * t1 * t1 - 252 * ep2 - 3 * cc * cc) * d * d * d * d * d * d / 720)
        val lon = lon0 + Math.toDegrees((d - (1 + 2 * t1 + cc) * d * d * d / 6 +
                (5 - 2 * cc + 28 * t1 - 3 * cc * cc + 8 * ep2 + 24 * t1 * t1) * d * d * d * d * d / 120) / c1)
        return doubleArrayOf(Math.toDegrees(lat), lon)
    }

    private fun ecef(lat: Double, lon: Double, el: Ell): DoubleArray {
        val e2 = el.f * (2 - el.f); val p = Math.toRadians(lat); val l = Math.toRadians(lon)
        val n = el.a / sqrt(1 - e2 * sin(p) * sin(p))
        return doubleArrayOf(n * cos(p) * cos(l), n * cos(p) * sin(l), n * (1 - e2) * sin(p))
    }

    private fun geodetic(x: Double, y: Double, z: Double, el: Ell): DoubleArray {
        val e2 = el.f * (2 - el.f)
        val lon = atan2(y, x); val p = sqrt(x * x + y * y)
        var lat = atan2(z, p * (1 - e2))
        repeat(10) {
            val n = el.a / sqrt(1 - e2 * sin(lat) * sin(lat))
            val h = p / cos(lat) - n
            lat = atan2(z, p * (1 - e2 * n / (n + h)))
        }
        return doubleArrayOf(Math.toDegrees(lat), Math.toDegrees(lon))
    }

    // ------------------------------------------------------------ Nepal: Nagarkot datum (Nepal 1981, EPSG:6207) and MUTM
    /** EPSG:6208 Nepal 1981 → WGS 84 geocentric translations (accuracy about 0.3 m). */
    private const val NX = 293.17
    private const val NY = 726.18
    private const val NZ = 245.36

    fun wgsToNepal(lat: Double, lon: Double): DoubleArray {
        val c = ecef(lat, lon, WGS84); return geodetic(c[0] - NX, c[1] - NY, c[2] - NZ, EVEREST)
    }

    fun nepalToWgs(lat: Double, lon: Double): DoubleArray {
        val c = ecef(lat, lon, EVEREST); return geodetic(c[0] + NX, c[1] + NY, c[2] + NZ, WGS84)
    }

    /** Nepal's Modified UTM uses 3° zones with central meridians 81°, 84° and 87° E. */
    fun mutmCm(lon: Double): Int = if (lon < 82.5) 81 else if (lon < 85.5) 84 else 87

    /** WGS84 → Nepal MUTM (Everest 1830, Nagarkot datum, k = 0.9999, FE 500 000 m). */
    fun mutmXY(lat: Double, lon: Double, cm: Int): DoubleArray {
        val n = wgsToNepal(lat, lon)
        return tmXY(n[0], n[1], EVEREST, cm.toDouble(), 0.9999, 500000.0, 0.0)
    }

    fun mutmToWgs(cm: Int, e: Double, n: Double): DoubleArray {
        val g = tmInv(e, n, EVEREST, cm.toDouble(), 0.9999, 500000.0, 0.0)
        return nepalToWgs(g[0], g[1])
    }

    fun inNepal(lat: Double, lon: Double) = lat in 26.2..30.6 && lon in 80.0..88.3

    fun mutm(lat: Double, lon: Double, cmIn: Int = 0): String {
        val cm = if (cmIn > 0) cmIn else mutmCm(lon)
        val xy = mutmXY(lat, lon, cm)
        return String.format(Locale.US, "%d°E  %.2f E  %.2f N", cm, xy[0], xy[1])
    }

    /** Show Nepal MUTM rows? Setting: 0 auto (inside Nepal), 1 always, 2 never. */
    fun showMutm(lat: Double, lon: Double) = when (Store.int("mutmShow", 0)) { 1 -> true; 2 -> false; else -> inNepal(lat, lon) }

    fun nepalGeo(lat: Double, lon: Double): String {
        val n = wgsToNepal(lat, lon); return dms(n[0], n[1])
    }

    // ------------------------------------------------------------ more formats
    /** Degrees and decimal minutes: 27°43.0320′N 85°19.4400′E */
    fun ddm(lat: Double, lon: Double): String {
        fun one(v: Double, pos: Char, neg: Char): String {
            val a = abs(v); val d = a.toInt(); val m = (a - d) * 60
            return String.format(Locale.US, "%d°%07.4f′%c", d, m, if (v >= 0) pos else neg)
        }
        return one(lat, 'N', 'S') + "  " + one(lon, 'E', 'W')
    }

    /** Military Grid Reference System, 1 m: "45R UL 34769 67000". */
    fun mgrs(lat: Double, lon: Double): String {
        if (lat < -80 || lat > 84) return "outside MGRS UTM area"
        val zone = utmZone(lat, lon)
        val xy = utmXY(lat, lon, zone, lat < 0)
        val band = "CDEFGHJKLMNPQRSTUVWXX"[((lat + 80) / 8).toInt().coerceIn(0, 20)]
        val sets = arrayOf("ABCDEFGH", "JKLMNPQR", "STUVWXYZ")
        val col = sets[(zone - 1) % 3][((xy[0] / 100000).toInt() - 1).coerceIn(0, 7)]
        var ri = (xy[1] / 100000).toInt() % 20
        if (zone % 2 == 0) ri = (ri + 5) % 20
        val row = "ABCDEFGHJKLMNPQRSTUV"[ri]
        return String.format(Locale.US, "%d%c %c%c %05d %05d", zone, band, col, row, (xy[0] % 100000).toInt(), (xy[1] % 100000).toInt())
    }

    /** Web Mercator (EPSG:3857) metres. */
    fun mercator(lat: Double, lon: Double): DoubleArray =
        doubleArrayOf(A * Math.toRadians(lon), A * Math.log(tan(Math.PI / 4 + Math.toRadians(lat.coerceIn(-85.0511, 85.0511)) / 2)))

    /** Reads "27.7172, 85.324", "27°43'2\"N 85°19'26\"E", "27 43 2 N 85 19 26 E" or "N27.7 E85.3". */
    fun parseLatLon(text: String): DoubleArray? {
        val t = text.trim().uppercase(Locale.US).replace('′', '\'').replace('″', '"').replace("''", "\"")
        val hemis = Regex("[NSEW]").findAll(t).toList()
        val halves: List<String> = if (hemis.size >= 2) {
            val firstEnd = if (t.indexOfFirst { it in "NSEW" } == 0 || Regex("^[NSEW]").containsMatchIn(t)) {
                hemis[1].range.first
            } else hemis[0].range.last + 1
            listOf(t.substring(0, firstEnd), t.substring(firstEnd))
        } else {
            val parts = t.split(Regex("[,;]"))
            if (parts.size == 2) parts else {
                val nums = Regex("-?\\d+(\\.\\d+)?").findAll(t).map { it.value }.toList()
                if (nums.size == 2) nums else if (nums.size == 4) listOf(nums[0] + " " + nums[1], nums[2] + " " + nums[3])
                else if (nums.size == 6) listOf(nums.subList(0, 3).joinToString(" "), nums.subList(3, 6).joinToString(" ")) else return null
            }
        }
        fun one(s: String): Double? {
            val nums = Regex("-?\\d+(\\.\\d+)?").findAll(s).map { it.value.toDouble() }.toList()
            if (nums.isEmpty()) return null
            var v = abs(nums[0]) + (nums.getOrNull(1) ?: 0.0) / 60 + (nums.getOrNull(2) ?: 0.0) / 3600
            if (nums[0] < 0 || s.contains('S') || s.contains('W')) v = -v
            return v
        }
        var a = one(halves[0]) ?: return null
        var b = one(halves[1]) ?: return null
        if (halves[0].contains('E') || halves[0].contains('W')) { val tmp = a; a = b; b = tmp }
        if (a !in -90.0..90.0 || b !in -180.0..180.0) return null
        return doubleArrayOf(a, b)
    }

    /** Open Location Code ("plus code"), 10 digits, about 14 m. */
    fun plusCode(lat: Double, lon: Double): String {
        val alpha = "23456789CFGHJMPQRVWX"
        var la = floor((lat.coerceIn(-90.0, 89.99999) + 90) * 8000).toLong()
        var lo = floor((((lon + 180) % 360 + 360) % 360) * 8000).toLong()
        val ld = IntArray(5); val od = IntArray(5)
        for (i in 4 downTo 0) { ld[i] = (la % 20).toInt(); la /= 20; od[i] = (lo % 20).toInt(); lo /= 20 }
        val sb = StringBuilder()
        for (i in 0 until 5) {
            if (i == 4) sb.append('+')
            sb.append(alpha[ld[i]]).append(alpha[od[i]])
        }
        return sb.toString()
    }

    fun osmLink(lat: Double, lon: Double, zoom: Int = 17): String =
        String.format(Locale.US, "https://www.openstreetmap.org/?mlat=%.6f&mlon=%.6f#map=%d/%.6f/%.6f", lat, lon, zoom, lat, lon)

    fun geoUri(lat: Double, lon: Double, name: String = ""): String {
        val q = String.format(Locale.US, "%.6f,%.6f", lat, lon)
        return if (name.isBlank()) "geo:$q?q=$q" else "geo:$q?q=$q(" + android.net.Uri.encode(name) + ")"
    }

    /** All formats as one text, for copy/share. */
    fun describe(name: String, lat: Double, lon: Double, alt: Double?): String {
        val sb = StringBuilder()
        if (name.isNotBlank()) sb.append(name).append('\n')
        sb.append(dec(lat, lon)).append('\n')
        sb.append(dms(lat, lon)).append('\n')
        sb.append("UTM ").append(utm(lat, lon)).append('\n')
        sb.append("MGRS ").append(mgrs(lat, lon)).append('\n')
        if (showMutm(lat, lon)) sb.append("Nepal MUTM ").append(mutm(lat, lon)).append(" (Nagarkot)\n")
        sb.append("Plus code ").append(plusCode(lat, lon)).append('\n')
        if (alt != null && !alt.isNaN()) sb.append(String.format(Locale.US, "Elevation %.1f m\n", alt))
        sb.append(osmLink(lat, lon))
        return sb.toString()
    }
}
