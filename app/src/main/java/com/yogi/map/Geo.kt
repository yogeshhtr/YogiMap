package com.yogi.map

import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Coordinates, distances, areas and coordinate formats (decimal, DMS, UTM, plus code). */
object Geo {
    const val R = 6371008.8

    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
        val dp = p2 - p1; val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * R * atan2(sqrt(a), sqrt(1 - a))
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

    /** Area in m² of a closed polygon on the earth's sphere. */
    fun area(pts: List<DoubleArray>): Double {
        if (pts.size < 3) return 0.0
        var s = 0.0
        for (i in pts.indices) {
            val a = pts[i]; val b = pts[(i + 1) % pts.size]
            s += Math.toRadians(b[1] - a[1]) * (2 + sin(Math.toRadians(a[0])) + sin(Math.toRadians(b[0])))
        }
        return abs(s * R * R / 2)
    }

    fun compass(deg: Double): String {
        val names = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        return names[(((deg % 360) + 360) % 360 / 45 + 0.5).toInt() % 8]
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

    /** "45R 334567 E 3065432 N" (WGS84). */
    fun utm(lat: Double, lon: Double): String {
        if (lat < -80 || lat > 84) return "outside UTM (polar)"
        var zone = floor((lon + 180) / 6).toInt() + 1
        if (zone > 60) zone = 60
        if (lat >= 56 && lat < 64 && lon >= 3 && lon < 12) zone = 32
        if (lat >= 72) {
            if (lon >= 0 && lon < 9) zone = 31
            else if (lon >= 9 && lon < 21) zone = 33
            else if (lon >= 21 && lon < 33) zone = 35
            else if (lon >= 33 && lon < 42) zone = 37
        }
        val a = 6378137.0
        val f = 1 / 298.257223563
        val k0 = 0.9996
        val e2 = f * (2 - f)
        val ep2 = e2 / (1 - e2)
        val lon0 = Math.toRadians((zone - 1) * 6 - 180 + 3.0)
        val phi = Math.toRadians(lat)
        val n = a / sqrt(1 - e2 * sin(phi) * sin(phi))
        val t = tan(phi) * tan(phi)
        val c = ep2 * cos(phi) * cos(phi)
        val aa = cos(phi) * (Math.toRadians(lon) - lon0)
        val m = a * ((1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2 * e2 * e2 / 256) * phi -
                (3 * e2 / 8 + 3 * e2 * e2 / 32 + 45 * e2 * e2 * e2 / 1024) * sin(2 * phi) +
                (15 * e2 * e2 / 256 + 45 * e2 * e2 * e2 / 1024) * sin(4 * phi) -
                (35 * e2 * e2 * e2 / 3072) * sin(6 * phi))
        val x = k0 * n * (aa + (1 - t + c) * aa * aa * aa / 6 +
                (5 - 18 * t + t * t + 72 * c - 58 * ep2) * aa * aa * aa * aa * aa / 120) + 500000
        var y = k0 * (m + n * tan(phi) * (aa * aa / 2 + (5 - t + 9 * c + 4 * c * c) * aa * aa * aa * aa / 24 +
                (61 - 58 * t + t * t + 600 * c - 330 * ep2) * aa * aa * aa * aa * aa * aa / 720))
        if (lat < 0) y += 10_000_000
        val bands = "CDEFGHJKLMNPQRSTUVWXX"
        val band = bands[((lat + 80) / 8).toInt().coerceIn(0, 20)]
        return String.format(Locale.US, "%d%c %.0f E  %.0f N", zone, band, x, y)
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
        sb.append("Plus code ").append(plusCode(lat, lon)).append('\n')
        if (alt != null && !alt.isNaN()) sb.append(String.format(Locale.US, "Elevation %.0f m\n", alt))
        sb.append(osmLink(lat, lon))
        return sb.toString()
    }
}
