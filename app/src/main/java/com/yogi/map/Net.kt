package com.yogi.map

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

class Place(val name: String, val detail: String, val lat: Double, val lon: Double)
class Route(val pts: List<DoubleArray>, val meters: Double, val seconds: Double)

/**
 * Free open services, used gently:
 *  - Nominatim (OpenStreetMap search): at most 1 request a second, only when the person searches or taps.
 *  - OpenTopoData / Open-Elevation: ground height of a tapped point.
 *  - FOSSGIS OSRM demo servers: routes (demo servers, may be slow or busy).
 */
object Net {
    const val UA = "YogiMap/1.0 (Android map app)"

    fun get(url: String, timeoutMs: Int = 15000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept-Language", Locale.getDefault().language + ",en;q=0.8")
        try {
            val code = c.responseCode
            if (code !in 200..299) throw RuntimeException("HTTP $code")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    /** POST a JSON body; returns the response text or throws with the server's message. */
    fun post(url: String, json: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 15000
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Content-Type", "application/json")
        try {
            c.outputStream.use { it.write(json.toByteArray()) }
            val code = c.responseCode
            if (code !in 200..299) {
                val err = try { c.errorStream?.bufferedReader()?.use { it.readText() } ?: "" } catch (_: Exception) { "" }
                val msg = try { JSONObject(err).getJSONObject("error").optString("message") } catch (_: Exception) { "" }
                throw RuntimeException(msg.ifBlank { "HTTP $code" })
            }
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    /** Raw bytes (map tiles, terrain tiles). */
    fun bytes(url: String, timeoutMs: Int = 20000): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
        c.setRequestProperty("User-Agent", UA)
        try {
            if (c.responseCode !in 200..299) throw RuntimeException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    private val gates = HashMap<String, Long>()
    /** Waits so that one service gets at most one request a second. */
    private fun gate(name: String) {
        synchronized(gates) {
            val wait = (gates[name] ?: 0L) + 1100 - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            gates[name] = System.currentTimeMillis()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Place search, biased (not limited) to the area on screen. */
    fun search(q: String, west: Double, south: Double, east: Double, north: Double): List<Place> {
        gate("nominatim")
        val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=15&q=" + enc(q) +
            String.format(Locale.US, "&viewbox=%.5f,%.5f,%.5f,%.5f", west, north, east, south)
        val a = JSONArray(get(url))
        val out = ArrayList<Place>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val full = o.optString("display_name")
            val name = o.optString("name").ifBlank { full.substringBefore(',') }
            out.add(Place(name, full, o.getString("lat").toDouble(), o.getString("lon").toDouble()))
        }
        return out
    }

    private val revCache = HashMap<String, String>()
    fun reverse(lat: Double, lon: Double): String? {
        val k = String.format(Locale.US, "%.4f,%.4f", lat, lon)
        synchronized(revCache) { revCache[k]?.let { return it } }
        gate("nominatim")
        val o = JSONObject(get(String.format(Locale.US, "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=18&lat=%.6f&lon=%.6f", lat, lon)))
        val s = o.optString("display_name").ifBlank { return null }
        synchronized(revCache) { revCache[k] = s }
        return s
    }

    private val eleCache = HashMap<String, Double>()
    /** Ground elevation in metres (SRTM / ASTER based), or null if offline / failed. */
    fun elevation(lat: Double, lon: Double): Double? {
        val k = String.format(Locale.US, "%.4f,%.4f", lat, lon)
        synchronized(eleCache) { eleCache[k]?.let { return it } }
        var v: Double? = null
        try {
            gate("opentopodata")
            val o = JSONObject(get(String.format(Locale.US, "https://api.opentopodata.org/v1/mapzen?locations=%.6f,%.6f", lat, lon), 10000))
            val r = o.getJSONArray("results").getJSONObject(0)
            if (!r.isNull("elevation")) v = r.getDouble("elevation")
        } catch (_: Exception) {}
        if (v == null) try {
            gate("openelevation")
            val o = JSONObject(get(String.format(Locale.US, "https://api.open-elevation.com/api/v1/lookup?locations=%.6f,%.6f", lat, lon), 10000))
            v = o.getJSONArray("results").getJSONObject(0).getDouble("elevation")
        } catch (_: Exception) {}
        if (v != null) synchronized(eleCache) { eleCache[k] = v }
        return v
    }

    /** profile: car / bike / foot. */
    fun route(profile: String, fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): Route? {
        gate("osrm")
        val url = String.format(Locale.US, "https://routing.openstreetmap.de/routed-%s/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson",
            profile, fromLon, fromLat, toLon, toLat)
        val o = JSONObject(get(url, 25000))
        if (o.optString("code") != "Ok") return null
        val r = o.getJSONArray("routes").getJSONObject(0)
        val c = r.getJSONObject("geometry").getJSONArray("coordinates")
        val pts = ArrayList<DoubleArray>()
        for (i in 0 until c.length()) { val p = c.getJSONArray(i); pts.add(doubleArrayOf(p.getDouble(1), p.getDouble(0))) }
        return Route(pts, r.optDouble("distance"), r.optDouble("duration"))
    }
}
