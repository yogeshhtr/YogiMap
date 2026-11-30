package com.yogi.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/** A tile layer from a URL template with {z} {x} {y}. Only sources whose terms allow use in apps. */
class UrlTiles(
    name: String, minZ: Int, maxZ: Int, ext: String,
    private val template: String, private val subs: List<String>, copyright: String,
    /** Google Map Tiles API map type (official API, needs the user's own key), or null. */
    val google: String? = null
) : OnlineTileSourceBase(name, minZ, maxZ, 256, ext, arrayOf(template), copyright) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val z = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        if (google != null) return "https://tile.googleapis.com/v1/2dtiles/$z/$x/$y?session=" + Google.token(google) + "&key=" + Google.key()
        val s = if (subs.isEmpty()) "" else subs[((x + y) and 0x7fffffff) % subs.size]
        return template.replace("{s}", s).replace("{z}", z.toString()).replace("{x}", x.toString()).replace("{y}", y.toString())
    }
}

class MapStyle(val title: String, val about: String, val source: UrlTiles, val credit: String)

object Styles {
    val all: List<MapStyle> = listOf(
        MapStyle("Standard", "OpenStreetMap", UrlTiles("osm", 0, 19, ".png",
            "https://tile.openstreetmap.org/{z}/{x}/{y}.png", emptyList(), "© OpenStreetMap contributors"),
            "© OpenStreetMap contributors"),
        MapStyle("Terrain", "OpenTopoMap · contours and heights", UrlTiles("opentopo", 0, 17, ".png",
            "https://{s}.tile.opentopomap.org/{z}/{x}/{y}.png", listOf("a", "b", "c"), "© OpenStreetMap contributors, SRTM · style © OpenTopoMap (CC-BY-SA)"),
            "Map data © OpenStreetMap contributors, SRTM · Style © OpenTopoMap (CC-BY-SA)"),
        MapStyle("Cycle", "CyclOSM · cycling and trails", UrlTiles("cyclosm", 0, 20, ".png",
            "https://{s}.tile-cyclosm.openstreetmap.fr/cyclosm/{z}/{x}/{y}.png", listOf("a", "b", "c"), "© OpenStreetMap contributors · CyclOSM"),
            "© OpenStreetMap contributors · Style: CyclOSM, tiles by OpenStreetMap France"),
        MapStyle("Humanitarian", "HOT style · clear and simple", UrlTiles("hot", 0, 19, ".png",
            "https://{s}.tile.openstreetmap.fr/hot/{z}/{x}/{y}.png", listOf("a", "b"), "© OpenStreetMap contributors · HOT"),
            "© OpenStreetMap contributors · Style: Humanitarian OSM Team, tiles by OpenStreetMap France"),
        MapStyle("Satellite", "Sentinel-2 cloudless · 10 m imagery", UrlTiles("s2cloudless2020", 0, 15, ".jpg",
            "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2020_3857/default/g/{z}/{y}/{x}.jpg", emptyList(),
            "Sentinel-2 cloudless by EOX IT Services GmbH (Copernicus Sentinel data 2020)"),
            "Sentinel-2 cloudless – https://s2maps.eu by EOX IT Services GmbH (Contains modified Copernicus Sentinel data 2020)"),
        MapStyle("Google Roadmap", "Google Maps · needs your own API key", UrlTiles("google-roadmap", 0, 21, ".png", "google", emptyList(), "Google", "roadmap"), "Google Maps"),
        MapStyle("Google Satellite", "Google satellite photos · needs your own API key", UrlTiles("google-satellite", 0, 21, ".jpg", "google", emptyList(), "Google", "satellite"), "Google Maps"),
        MapStyle("Google Hybrid", "Satellite with roads and names · needs your own API key", UrlTiles("google-hybrid", 0, 21, ".jpg", "google", emptyList(), "Google", "hybrid"), "Google Maps"),
        MapStyle("Google Terrain", "Hills and contours · needs your own API key", UrlTiles("google-terrain", 0, 21, ".png", "google", emptyList(), "Google", "terrain"), "Google Maps")
    )

    val trails = UrlTiles("wmt-hiking", 0, 18, ".png",
        "https://tile.waymarkedtrails.org/hiking/{z}/{x}/{y}.png", emptyList(), "Trails © waymarkedtrails.org (CC-BY-SA)")
    const val trailsCredit = "Hiking routes: waymarkedtrails.org (CC-BY-SA)"
}

/** Blue "you are here" dot with accuracy circle and a heading cone, like Apple Maps. */
class MeOverlay : Overlay() {
    var lat = Double.NaN
    var lon = Double.NaN
    var accuracy = 0f
    var heading = Float.NaN
    private val pt = Point()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cone = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow || lat.isNaN()) return
        val pj = map.projection
        pj.toPixels(GeoPoint(lat, lon), pt)
        val d = map.context.resources.displayMetrics.density
        val accPx = pj.metersToPixels(accuracy)
        if (accPx > 12 * d) {
            fill.color = 0x22007AFF; fill.style = Paint.Style.FILL
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), accPx, fill)
            fill.color = 0x55007AFF; fill.style = Paint.Style.STROKE; fill.strokeWidth = d
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), accPx, fill)
        }
        if (!heading.isNaN()) {
            val r = 46 * d
            cone.shader = android.graphics.RadialGradient(pt.x.toFloat(), pt.y.toFloat(), r,
                0x99007AFF.toInt(), 0x00007AFF, android.graphics.Shader.TileMode.CLAMP)
            path.reset()
            path.moveTo(pt.x.toFloat(), pt.y.toFloat())
            path.arcTo(RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), heading - 90 - 30, 60f)
            path.close()
            c.drawPath(path, cone)
        }
        fill.style = Paint.Style.FILL
        fill.color = 0x40000000
        c.drawCircle(pt.x.toFloat(), pt.y.toFloat() + d, 10 * d, fill)
        fill.color = 0xFFFFFFFF.toInt()
        c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), 10 * d, fill)
        fill.color = C.ACCENT
        c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), 7 * d, fill)
    }
}

object Pins {
    private val cache = HashMap<String, Drawable>()

    /** A map pin in the given colour; small = a dot (for measure points and search results). */
    fun pin(ctx: Context, color: Int, small: Boolean = false, text: String = ""): Drawable {
        val key = "$color/$small/$text"
        cache[key]?.let { return it }
        val d = ctx.resources.displayMetrics.density
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val bmp: Bitmap
        if (small) {
            val s = (18 * d).toInt()
            bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            p.color = 0xFFFFFFFF.toInt(); c.drawCircle(s / 2f, s / 2f, s / 2f, p)
            p.color = color; c.drawCircle(s / 2f, s / 2f, s / 2f - 3 * d, p)
        } else {
            val w = (34 * d).toInt(); val h = (46 * d).toInt()
            bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val r = w / 2f - 2 * d
            val cx = w / 2f; val cy = r + 2 * d
            val path = Path().apply {
                moveTo(cx, h.toFloat() - d)
                lineTo(cx - r * 0.62f, cy + r * 0.78f)
                lineTo(cx + r * 0.62f, cy + r * 0.78f)
                close()
            }
            p.color = 0x33000000
            c.drawCircle(cx, cy + d, r, p)
            p.color = color
            c.drawPath(path, p)
            c.drawCircle(cx, cy, r, p)
            p.color = 0xFFFFFFFF.toInt()
            if (text.isEmpty()) c.drawCircle(cx, cy, r * 0.38f, p)
            else {
                p.textAlign = Paint.Align.CENTER; p.textSize = r * 0.95f; p.isFakeBoldText = true
                c.drawText(text, cx, cy + r * 0.34f, p)
            }
        }
        val dr = BitmapDrawable(ctx.resources, bmp)
        cache[key] = dr
        return dr
    }
}

/**
 * Google Maps layers through Google's official Map Tiles API (2D tiles), with the person's own API key.
 * A session token is made once per map type and reused until it expires (about two weeks).
 */
object Google {
    fun key(): String = Store.str("gkey").trim()
    fun hasKey() = key().length > 20

    private val tokens = HashMap<String, String>()

    fun token(type: String): String {
        synchronized(tokens) { tokens[type]?.let { return it } }
        val exp = Store.long("gx_$type", 0)
        val t = Store.str("gs_$type")
        if (t.isNotEmpty() && exp > System.currentTimeMillis() / 1000 + 3600 && Store.str("gk_$type") == key()) {
            synchronized(tokens) { tokens[type] = t }
            return t
        }
        return ""
    }

    /** Makes a session token if needed (network: call off the main thread). Returns an error text, or null when ready. */
    fun ensure(type: String): String? {
        if (!hasKey()) return "No Google API key"
        if (token(type).isNotEmpty()) return null
        val body = org.json.JSONObject()
        body.put("mapType", if (type == "hybrid") "satellite" else type)
        body.put("language", java.util.Locale.getDefault().toLanguageTag())
        body.put("region", java.util.Locale.getDefault().country.ifBlank { "NP" })
        if (type == "hybrid" || type == "terrain") body.put("layerTypes", org.json.JSONArray().put("layerRoadmap"))
        return try {
            val o = org.json.JSONObject(Net.post("https://tile.googleapis.com/v1/createSession?key=" + key(), body.toString()))
            val s = o.getString("session")
            Store.setStr("gs_$type", s)
            Store.setLong("gx_$type", o.optString("expiry", "0").toLongOrNull() ?: (System.currentTimeMillis() / 1000 + 86400))
            Store.setStr("gk_$type", key())
            synchronized(tokens) { tokens[type] = s }
            null
        } catch (e: Exception) { e.message ?: "failed" }
    }

    fun forget() { synchronized(tokens) { tokens.clear() } }

    /** Google's required copyright text for the area on screen. */
    fun copyright(type: String, zoom: Int, n: Double, s: Double, e: Double, w: Double): String? = try {
        val o = org.json.JSONObject(Net.get(String.format(java.util.Locale.US,
            "https://tile.googleapis.com/tile/v1/viewport?session=%s&key=%s&zoom=%d&north=%.5f&south=%.5f&east=%.5f&west=%.5f",
            token(type), key(), zoom, n, s, e, w)))
        o.optString("copyright").ifBlank { null }
    } catch (_: Exception) { null }
}
