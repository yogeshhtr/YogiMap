package com.yogi.map

import android.app.DatePickerDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import org.json.JSONObject
import org.osmdroid.views.overlay.Overlay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Open satellite layers (NASA GIBS and others) that can be laid over any base map. */
object Sat {
    /** time: 0 = none, 1 = pick a day, 2 = always latest. */
    class Layer(val id: String, val title: String, val about: String, val gibs: String, val level: Int, val ext: String,
                val time: Int, val credit: String, val url: String = "")

    private const val N = "NASA EOSDIS GIBS"
    val layers = listOf(
        Layer("modis", "True colour — MODIS Terra", "Yesterday's photo of the Earth from space (250 m). Clouds, smoke, dust, snow, floods.", "MODIS_Terra_CorrectedReflectance_TrueColor", 9, "jpg", 1, "$N · MODIS Terra"),
        Layer("viirs", "True colour — VIIRS NOAA-20", "Daily photo, another satellite and time of day (375 m)", "VIIRS_NOAA20_CorrectedReflectance_TrueColor", 9, "jpg", 1, "$N · VIIRS NOAA-20"),
        Layer("flood", "Flood water (3 days)", "Water outside normal rivers and lakes, from MODIS (250 m)", "MODIS_Combined_Flood_3-Day", 9, "png", 1, "$N · MODIS NRT Global Flood Product"),
        Layer("opera", "Water through clouds — radar", "Sentinel-1 radar surface water, 30 m (NASA OPERA DSWx)", "OPERA_L3_Dynamic_Surface_Water_Extent-Sentinel-1", 12, "png", 2, "$N · NASA/JPL OPERA DSWx-S1"),
        Layer("ndvi", "Vegetation health (NDVI)", "Green = healthy plants, brown = bare or dry (8-day, 250 m)", "MODIS_Terra_NDVI_8Day", 9, "png", 2, "$N · MODIS NDVI"),
        Layer("snow", "Snow cover", "Daily snow on the ground (500 m)", "MODIS_Terra_NDSI_Snow_Cover", 8, "png", 1, "$N · MODIS NDSI Snow Cover"),
        Layer("lst", "Ground temperature (day)", "Land surface temperature (1 km)", "MODIS_Terra_Land_Surface_Temp_Day", 7, "png", 1, "$N · MODIS Land Surface Temperature"),
        Layer("aod", "Haze, smoke and dust", "Aerosol optical depth (10 km)", "MODIS_Terra_Aerosol", 6, "png", 1, "$N · MODIS Aerosol"),
        Layer("landcover", "Land cover", "Forest, crops, grass, city, water… (MODIS IGBP, yearly, 500 m)", "MODIS_Combined_L3_IGBP_Land_Cover_Type_Annual", 8, "png", 2, "$N · MODIS Land Cover Type"),
        Layer("built", "Built-up areas", "Towns and villages mapped from Landsat (30 m)", "Landsat_Human_Built-up_And_Settlement_Extent", 12, "png", 0, "$N · Landsat GMIS/HBASE (SEDAC)"),
        Layer("pop", "Population density 2020", "People per km² (GPW v4)", "GPW_Population_Density_2020", 7, "png", 0, "$N · CIESIN GPW v4"),
        Layer("water", "Surface water 1984–2021", "How often each place was water in 38 years of Landsat (JRC)", "", 13, "png", 0,
            "EC JRC / Google Global Surface Water", "https://storage.googleapis.com/global-surface-water/tiles2021/occurrence/{z}/{x}/{y}.png"),
        Layer("lights", "Night lights", "City lights at night (VIIRS Black Marble 2016)", "VIIRS_Black_Marble", 8, "png", 0, "$N · Black Marble")
    )

    private val df = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    fun yesterday(): String = synchronized(df) { df.format(Date(System.currentTimeMillis() - 86_400_000L)) }
    var date: String = yesterday()
    fun shift(days: Int) {
        val d = synchronized(df) { df.parse(date) } ?: Date()
        val n = Date(d.time + days * 86_400_000L)
        if (n.time <= System.currentTimeMillis()) date = synchronized(df) { df.format(n) }
    }

    fun source(l: Layer): UrlTiles {
        val t = when (l.time) { 1 -> date; 2 -> "default"; else -> "default" }
        val url = if (l.url.isNotEmpty()) l.url else Styles.gibs(l.gibs, l.level, l.ext, t)
        return UrlTiles("sat-${l.id}-${if (l.time == 1) date else "x"}", 0, l.level, "." + l.ext, url, emptyList(), l.credit)
    }

    var active: Layer? = null
    var alpha = 1f

    // ---- simple sun position (NOAA approximation), degrees
    fun sun(lat: Double, lon: Double, ms: Long): DoubleArray {
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = ms }
        val doy = c.get(Calendar.DAY_OF_YEAR)
        val hour = c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60.0 + c.get(Calendar.SECOND) / 3600.0
        val g = 2 * Math.PI / 365 * (doy - 1 + (hour - 12) / 24)
        val eqt = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
        val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) - 0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val tst = hour * 60 + eqt + 4 * lon
        val ha = Math.toRadians(tst / 4 - 180)
        val la = Math.toRadians(lat)
        val cz = (sin(la) * sin(decl) + cos(la) * cos(decl) * cos(ha)).coerceIn(-1.0, 1.0)
        val zen = acos(cz)
        val elev = 90 - Math.toDegrees(zen)
        var az = Math.toDegrees(acos(((sin(la) * cz - sin(decl)) / (cos(la) * sin(zen))).coerceIn(-1.0, 1.0)))
        az = if (ha > 0) (az + 180) % 360 else (540 - az) % 360
        // sunrise/sunset hour angle (with refraction, -0.833°)
        val cosH = (cos(Math.toRadians(90.833)) / (cos(la) * cos(decl)) - tan(la) * tan(decl))
        val sunriseMin = if (cosH in -1.0..1.0) 720 - 4 * (lon + Math.toDegrees(acos(cosH))) - eqt else Double.NaN
        val sunsetMin = if (cosH in -1.0..1.0) 720 - 4 * (lon - Math.toDegrees(acos(cosH))) - eqt else Double.NaN
        val noonMin = 720 - 4 * lon - eqt
        return doubleArrayOf(elev, az, sunriseMin, sunsetMin, noonMin)
    }
    private fun tan(v: Double) = kotlin.math.tan(v)
}

// ================================================================ the Satellite tab
fun MainActivity.satellitePanel(): Unit = panel("Satellite") { b ->
    // -- picture layers
    val lc = card()
    lc.addView(label("SATELLITE PICTURES ON THE MAP", 13f, C.SUB, true))
    val act = Sat.active
    if (act != null) {
        lc.addView(label("Showing: " + act.title + (if (act.time == 1) " · " + Sat.date else ""), 16f, C.ACCENT, true).lin(t = dp(4)))
        if (act.time == 1) lc.addView(buttons("◀ Day before" to { Sat.shift(-1); applySat(); satellitePanel() },
            "📅 Pick" to {
                val c = Calendar.getInstance()
                DatePickerDialog(this, { _, y, m, d ->
                    Sat.date = String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d); applySat(); satellitePanel()
                }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH) - 1).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
            },
            "Next ▶" to { Sat.shift(1); applySat(); satellitePanel() }).lin(t = dp(6)))
        val op = hbox()
        for ((t, a) in listOf("Solid" to 1f, "70 %" to 0.7f, "45 %" to 0.45f)) op.addView(chip(t, abs(Sat.alpha - a) < 0.01f) { Sat.alpha = a; applySat(); satellitePanel() })
        op.addView(chip("✕ Remove", false) { Sat.active = null; setSatLayer(null, ""); satellitePanel() })
        lc.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(op) }.lin(t = dp(6)))
        lc.addView(label(act.about, 13f, C.SUB).lin(t = dp(2)))
    }
    for (l in Sat.layers) {
        val sel = l === act
        val row = vbox().apply {
            background = ripple(if (sel) 0xFFE5F0FF.toInt() else C.CARD2, 10f)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            addView(label((if (sel) "✓ " else "") + l.title, 16f, if (sel) C.ACCENT else C.TEXT, true))
            if (!sel) addView(label(l.about, 13f, C.SUB))
            setOnClickListener { Sat.active = l; applySat(); if (map.zoomLevelDouble > l.level + 3) map.controller.setZoom((l.level + 2).toDouble()); satellitePanel() }
        }
        lc.addView(row.lin(t = dp(6)))
    }
    lc.addView(label("Daily pictures come about 3–5 hours after the satellite passes. Coarse layers look blurry when zoomed in — zoom out.", 12f, C.SUB).lin(t = dp(6)))
    b.addView(lc)

    // -- compare years
    val yc = card()
    yc.addView(label("COMPARE YEARS · CHANGE DETECTION", 13f, C.SUB, true))
    yc.addView(label("Cloud-free Sentinel-2 pictures (10 m) for each year. Flip between two years, or let the app mark what changed (new roads, buildings, landslides, lost forest, river shifts).", 13f, C.SUB).lin(t = dp(4)))
    val ya = Store.int("yearA", 2018); val yb = Store.int("yearB", 2024)
    val rowA = hbox(); val rowB = hbox()
    for (y in Styles.s2Years) {
        rowA.addView(chip("$y", y == ya) { Store.setInt("yearA", y); satellitePanel() })
        rowB.addView(chip("$y", y == yb) { Store.setInt("yearB", y); satellitePanel() })
    }
    yc.addView(label("Year A", 13f, C.SUB).lin(t = dp(6)))
    yc.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(rowA) })
    yc.addView(label("Year B", 13f, C.SUB))
    yc.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(rowB) })
    yc.addView(buttons("Show $ya" to { Sat.active = null; setSatLayer(Styles.s2Source(ya), Styles.s2Credit(ya)) },
        "Show $yb" to { Sat.active = null; setSatLayer(Styles.s2Source(yb), Styles.s2Credit(yb)) }).lin(t = dp(8)))
    val chStatus = label("", 14f, C.SUB)
    yc.addView(buttons("🔎 Find changes here" to { changeDetect(ya, yb, chStatus) }, "✕ Clear" to { setTemp("analysis", null); setSatLayer(null, ""); chStatus.text = "" }).lin(t = dp(6)))
    yc.addView(chStatus.lin(t = dp(4)))
    b.addView(yc)

    // -- data for a place
    val pc = card()
    pc.addView(label("DATA FOR A PLACE", 13f, C.SUB, true))
    var useMe = Store.bool("satUseMe", true) && loc != null
    val where = hbox()
    fun drawWhere() {
        where.removeAllViews()
        if (loc != null) where.addView(chip("📍 My location", useMe) { useMe = true; Store.setBool("satUseMe", true); drawWhere() })
        where.addView(chip("✛ Map centre", !useMe) { useMe = false; Store.setBool("satUseMe", false); drawWhere() })
    }
    drawWhere()
    pc.addView(where.lin(t = dp(4)))
    fun here(): DoubleArray { val l = loc; if (useMe && l != null) return doubleArrayOf(l.latitude, l.longitude); val c = map.mapCenter; return doubleArrayOf(c.latitude, c.longitude) }
    pc.addView(buttons("🌦 Weather" to { val p = here(); weatherPanel(p[0], p[1]) }, "🌊 River flow" to { val p = here(); riverPanel(p[0], p[1]) }).lin(t = dp(6)))
    pc.addView(buttons("🌧 Rainfall history" to { val p = here(); rainPanel(p[0], p[1]) }, "😷 Air quality" to { val p = here(); airPanel(p[0], p[1]) }).lin(t = dp(6)))
    pc.addView(buttons("☀ Sun & daylight" to { val p = here(); sunPanel(p[0], p[1]) }, "⛰ Terrain here" to { val p = here(); showPoint(p[0], p[1], "Terrain") }).lin(t = dp(6)))
    b.addView(pc)

    // -- terrain analysis
    val tc = card()
    tc.addView(label("TERRAIN ANALYSIS (30 m ELEVATION MODEL)", 13f, C.SUB, true))
    tc.addView(buttons("💧 Catchment" to { val p = here(); catchmentPanel(p[0], p[1]) }, "📈 Profile" to { profileChooser() }).lin(t = dp(6)))
    tc.addView(buttons("🏞 Volume / capacity" to { volumePanel() }, "👁 Line of sight" to { losPanel() }).lin(t = dp(6)))
    tc.addView(label("Catchment uses the selected place as the outlet: put the crosshair or yourself on the river.", 12f, C.SUB).lin(t = dp(6)))
    b.addView(tc)

    // -- hazards and space
    val hc = card()
    hc.addView(label("HAZARDS AND SPACE", 13f, C.SUB, true))
    hc.addView(buttons("🌋 Earthquakes" to { quakesPanel() }, "🔥 Fires, storms, floods" to { eventsPanel() }).lin(t = dp(6)))
    hc.addView(if (Brand.htr) button("🌍 3D Earth", C.CARD2, C.ACCENT) { openEarth() }.lin(t = dp(6)) else buttons("🛰 Where is the ISS?" to { issPanel() }, "🌍 3D Earth" to { openEarth() }).lin(t = dp(6)))
    b.addView(hc)
}

fun MainActivity.applySat() {
    val l = Sat.active ?: return
    setSatLayer(Sat.source(l), l.credit + (if (l.time == 1) " " + Sat.date else ""), Sat.alpha)
}

fun MainActivity.profileChooser() {
    val names = ArrayList<String>(); val paths = ArrayList<List<DoubleArray>>()
    if (measurePts.size >= 2) { names.add("📏 Current measurement"); paths.add(measurePts.map { doubleArrayOf(it.latitude, it.longitude) }) }
    for (f in Survey.features) if (f.type >= 1) { names.add("📐 " + f.name); paths.add(f.pts.map { doubleArrayOf(it.lat, it.lon) }) }
    for (t in Db.tracks.take(30)) { names.add("🥾 " + t.name); paths.add(Db.trackPoints(t.id).map { doubleArrayOf(it.lat, it.lon) }) }
    val l = loc; val c = map.mapCenter
    if (l != null) { names.add("📍 Me → map centre"); paths.add(listOf(doubleArrayOf(l.latitude, l.longitude), doubleArrayOf(c.latitude, c.longitude))) }
    if (names.isEmpty()) { toast("Draw a line in Survey or Measure first"); return }
    android.app.AlertDialog.Builder(this).setTitle("Profile of")
        .setItems(names.toTypedArray()) { _, w -> profilePanel(names[w].drop(2).trim(), paths[w]) }
        .setNegativeButton("Cancel", null).show()
}

// ---------------------------------------------------------------- change detection between two years
private fun MainActivity.changeDetect(ya: Int, yb: Int, status: android.widget.TextView) {
    val z = minOf(map.zoomLevelDouble.toInt(), 15)
    if (z < 10) { status.text = "Zoom in closer first (to a town or valley)"; return }
    val bb = map.boundingBox
    val x0 = (Dem.gx(bb.lonWest, z) / 256).toInt(); val x1 = (Dem.gx(bb.lonEast, z) / 256).toInt()
    val y0 = (Dem.gy(bb.latNorth, z) / 256).toInt(); val y1 = (Dem.gy(bb.latSouth, z) / 256).toInt()
    if ((x1 - x0 + 1) * (y1 - y0 + 1) > 36) { status.text = "Zoom in a little more"; return }
    status.text = "Comparing $ya and $yb…"
    bg {
        val w = (x1 - x0 + 1) * 256; val h = (y1 - y0 + 1) * 256
        val out = IntArray(w * h)
        var changed = 0L; var total = 0L
        fun tile(y: Int, tx: Int, ty: Int): IntArray? {
            val url = (if (y == 2016) "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless_3857/default/g/%d/%d/%d.jpg"
                else "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-${y}_3857/default/g/%d/%d/%d.jpg").let { String.format(Locale.US, it, z, ty, tx) }
            val bytes = try { Net.bytes(url) } catch (_: Exception) { return null }
            val bm = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val px = IntArray(256 * 256); bm.getPixels(px, 0, 256, 0, 0, 256, 256); bm.recycle(); return px
        }
        for (ty in y0..y1) for (tx in x0..x1) {
            val a = tile(ya, tx, ty); val c = tile(yb, tx, ty)
            if (a == null || c == null) { ui { status.text = "Could not download the pictures (offline?)" }; return@bg }
            // compare brightness-normalised colours and a vegetation index (green vs red)
            var ma = 0.0; var mc = 0.0
            for (i in a.indices) { ma += lum(a[i]); mc += lum(c[i]) }
            val gain = if (mc > 0) ma / mc else 1.0
            for (i in a.indices) {
                val pa = a[i]; val pc = c[i]
                val dr = ((pa shr 16) and 255) - ((pc shr 16) and 255) * gain
                val dg = ((pa shr 8) and 255) - ((pc shr 8) and 255) * gain
                val db = (pa and 255) - (pc and 255) * gain
                val diff = sqrt(dr * dr + dg * dg + db * db)
                val vegA = veg(pa); val vegC = veg(pc)
                val px = (ty - y0) * 256 + i / 256; val pxX = (tx - x0) * 256 + i % 256
                total++
                out[px * w + pxX] = when {
                    diff > 70 && vegA - vegC > 0.12 -> { changed++; 0xC0FF3B30.toInt() }     // green lost
                    diff > 70 && vegC - vegA > 0.12 -> { changed++; 0xC034C759.toInt() }     // green gained
                    diff > 85 -> { changed++; 0xC0FFCC00.toInt() }                          // other change
                    else -> 0
                }
            }
        }
        val bmp = Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        val north = Dem.latOf((y0 * 256).toDouble(), z); val south = Dem.latOf(((y1 + 1) * 256).toDouble(), z)
        val west = Dem.lonOf((x0 * 256).toDouble(), z); val east = Dem.lonOf(((x1 + 1) * 256).toDouble(), z)
        ui {
            setSatLayer(Styles.s2Source(yb), Styles.s2Credit(yb))
            setTemp("analysis", listOf<Overlay>(BitmapOverlay(bmp, north, west, south, east)))
            status.text = String.format(Locale.US, "%.1f %% of the view changed between %d and %d.\n🔴 vegetation lost · 🟢 vegetation gained · 🟡 other change (buildings, roads, water, landslides). Seasons and haze can also cause marks.",
                changed * 100.0 / total, ya, yb)
        }
    }
}

private fun lum(c: Int) = 0.299 * ((c shr 16) and 255) + 0.587 * ((c shr 8) and 255) + 0.114 * (c and 255)
private fun veg(c: Int): Double { val r = ((c shr 16) and 255).toDouble(); val g = ((c shr 8) and 255).toDouble(); return (g - r) / (g + r + 1) }

// ---------------------------------------------------------------- Open-Meteo based point reports
private fun MainActivity.dataPanel(title: String, lat: Double, lon: Double, url: String, credit: String, fill: (JSONObject, LinearLayout) -> Unit) {
    openSheet()
    panel(title, sub = true) { b ->
        val c = card()
        c.addView(label(Geo.dec(lat, lon), 13f, C.SUB))
        val status = label("Loading…", 15f, C.SUB)
        c.addView(status)
        val out = vbox()
        c.addView(out)
        c.addView(label(credit, 12f, C.SUB).lin(t = dp(8)))
        b.addView(c)
        bg {
            val o = try { JSONObject(Net.get(url)) } catch (e: Exception) { null }
            ui {
                if (o == null) { status.text = "Could not load (offline?)"; return@ui }
                status.text = ""
                try { fill(o, out) } catch (e: Exception) { status.text = "No data for this place" }
            }
        }
    }
}

private fun f1(v: Double) = String.format(Locale.US, "%.1f", v)

fun MainActivity.weatherPanel(lat: Double, lon: Double) = dataPanel("Weather", lat, lon,
    String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,relative_humidity_2m,precipitation,weather_code,wind_speed_10m,wind_direction_10m&daily=temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max,wind_speed_10m_max&timezone=auto&forecast_days=7", lat, lon),
    "Weather data by Open-Meteo.com (CC BY 4.0), from national weather services' models.") { o, out ->
    val cur = o.getJSONObject("current")
    out.addView(label(f1(cur.getDouble("temperature_2m")) + " °C  " + weatherText(cur.optInt("weather_code")), 26f, C.TEXT, true))
    out.addView(kv("Humidity", "${cur.optInt("relative_humidity_2m")} %").first)
    out.addView(kv("Rain now", f1(cur.optDouble("precipitation")) + " mm").first)
    out.addView(kv("Wind", f1(cur.optDouble("wind_speed_10m")) + " km/h from " + Geo.compass(cur.optDouble("wind_direction_10m"))).first)
    val d = o.getJSONObject("daily")
    val t = d.getJSONArray("time"); val mx = d.getJSONArray("temperature_2m_max"); val mn = d.getJSONArray("temperature_2m_min")
    val pr = d.getJSONArray("precipitation_sum"); val pp = d.getJSONArray("precipitation_probability_max")
    out.addView(label("NEXT 7 DAYS · rain (mm)", 13f, C.SUB, true).lin(t = dp(10)))
    out.addView(BarsView(this).apply { values = DoubleArray(t.length()) { pr.optDouble(it, 0.0) }; labels = (0 until t.length()).map { t.getString(it).substring(8) }; color = C.ACCENT },
        LinearLayout.LayoutParams(MATCH, dp(110)))
    for (i in 0 until t.length()) out.addView(kv(t.getString(i).substring(5), String.format(Locale.US, "%.0f° / %.0f° · %.1f mm (%d %%)", mx.optDouble(i), mn.optDouble(i), pr.optDouble(i), pp.optInt(i))).first)
}

private fun weatherText(c: Int) = when (c) {
    0 -> "☀ clear"; 1, 2 -> "🌤 partly cloudy"; 3 -> "☁ cloudy"; 45, 48 -> "🌫 fog"
    in 51..57 -> "🌦 drizzle"; in 61..67 -> "🌧 rain"; in 71..77 -> "🌨 snow"; in 80..82 -> "🌧 showers"; in 85..86 -> "🌨 snow showers"
    in 95..99 -> "⛈ thunderstorm"; else -> ""
}

fun MainActivity.riverPanel(lat: Double, lon: Double) = dataPanel("River flow", lat, lon,
    String.format(Locale.US, "https://flood-api.open-meteo.com/v1/flood?latitude=%.4f&longitude=%.4f&daily=river_discharge,river_discharge_mean,river_discharge_max&past_days=30&forecast_days=30", lat, lon),
    "River discharge from GloFAS (Copernicus Emergency Management Service) via Open-Meteo, 5 km grid. It is for the nearest modelled river: check that it is the river you mean. Small streams are not modelled.") { o, out ->
    val d = o.getJSONObject("daily")
    val t = d.getJSONArray("time"); val q = d.getJSONArray("river_discharge")
    val qmean = d.optJSONArray("river_discharge_mean"); val qmax = d.optJSONArray("river_discharge_max")
    val today = dayKey()
    var ti = 0
    for (i in 0 until t.length()) if (t.getString(i) <= today) ti = i
    val now = q.optDouble(ti)
    out.addView(label(String.format(Locale.US, "%.1f m³/s today", now), 24f, C.TEXT, true))
    if (qmean != null) out.addView(kv("Normal for this time (ensemble mean)", String.format(Locale.US, "%.1f m³/s", qmean.optDouble(ti))).first)
    if (qmax != null) out.addView(kv("Highest forecast member today", String.format(Locale.US, "%.1f m³/s", qmax.optDouble(ti))).first)
    var peak = 0.0; var peakDay = ""
    for (i in ti until t.length()) if (q.optDouble(i, 0.0) > peak) { peak = q.optDouble(i); peakDay = t.getString(i) }
    out.addView(kv("Highest in the next 30 days", String.format(Locale.US, "%.1f m³/s on %s", peak, peakDay)).first)
    out.addView(label("PAST 30 DAYS AND NEXT 30 DAYS (m³/s)", 13f, C.SUB, true).lin(t = dp(10)))
    out.addView(LineView(this).apply { values = DoubleArray(t.length()) { q.optDouble(it, Double.NaN) }; color = C.ACCENT },
        LinearLayout.LayoutParams(MATCH, dp(130)))
    out.addView(buttons("💾 Save CSV" to {
        val sb = StringBuilder("date,discharge_m3s\n")
        for (i in 0 until t.length()) sb.append(t.getString(i)).append(',').append(q.optDouble(i)).append('\n')
        exportFile("river-flow-${dayKey()}.csv", "text/csv", sb.toString())
    }).lin(t = dp(8)))
}

fun MainActivity.rainPanel(lat: Double, lon: Double) {
    val end = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -7) }
    val start = (end.clone() as Calendar).apply { add(Calendar.YEAR, -1) }
    fun d(c: Calendar) = String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    dataPanel("Rainfall history", lat, lon,
        String.format(Locale.US, "https://archive-api.open-meteo.com/v1/archive?latitude=%.4f&longitude=%.4f&start_date=%s&end_date=%s&daily=precipitation_sum,temperature_2m_mean&timezone=auto", lat, lon, d(start), d(end)),
        "ERA5 reanalysis (Copernicus Climate Change Service) via Open-Meteo, about 25 km grid. Mountain rainfall can differ a lot locally.") { o, out ->
        val dd = o.getJSONObject("daily")
        val t = dd.getJSONArray("time"); val p = dd.getJSONArray("precipitation_sum"); val tm = dd.getJSONArray("temperature_2m_mean")
        val months = LinkedHashMap<String, Double>()
        var total = 0.0; var wet = 0; var maxDay = 0.0; var maxDate = ""; var tsum = 0.0; var tn = 0
        for (i in 0 until t.length()) {
            val v = p.optDouble(i, 0.0); val k = t.getString(i).substring(0, 7)
            months[k] = (months[k] ?: 0.0) + v
            total += v; if (v >= 1) wet++
            if (v > maxDay) { maxDay = v; maxDate = t.getString(i) }
            val tt = tm.optDouble(i); if (!tt.isNaN()) { tsum += tt; tn++ }
        }
        out.addView(label(String.format(Locale.US, "%.0f mm in the last 12 months", total), 24f, C.TEXT, true))
        out.addView(kv("Rainy days (≥ 1 mm)", "$wet").first)
        out.addView(kv("Wettest day", String.format(Locale.US, "%.0f mm on %s", maxDay, maxDate)).first)
        if (tn > 0) out.addView(kv("Mean temperature", String.format(Locale.US, "%.1f °C", tsum / tn)).first)
        out.addView(label("MONTHLY RAINFALL (mm)", 13f, C.SUB, true).lin(t = dp(10)))
        out.addView(BarsView(this).apply { values = months.values.toDoubleArray(); labels = months.keys.map { it.substring(5) }; color = C.ACCENT },
            LinearLayout.LayoutParams(MATCH, dp(130)))
        for ((k, v) in months) out.addView(kv(k, String.format(Locale.US, "%.0f mm", v)).first)
    }
}

fun MainActivity.airPanel(lat: Double, lon: Double) = dataPanel("Air quality", lat, lon,
    String.format(Locale.US, "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=%.4f&longitude=%.4f&current=us_aqi,pm2_5,pm10,nitrogen_dioxide,ozone,dust,uv_index", lat, lon),
    "Copernicus Atmosphere Monitoring Service (CAMS) forecasts via Open-Meteo, about 40 km grid. Not a street-level sensor.") { o, out ->
    val c = o.getJSONObject("current")
    val aqi = c.optInt("us_aqi")
    val (txt, col) = when {
        aqi <= 50 -> "Good" to C.GREEN; aqi <= 100 -> "Moderate" to 0xFFCCAA00.toInt(); aqi <= 150 -> "Unhealthy for sensitive people" to C.ORANGE
        aqi <= 200 -> "Unhealthy" to C.RED; else -> "Very unhealthy" to C.PURPLE
    }
    out.addView(label("AQI $aqi · $txt", 24f, col, true))
    out.addView(kv("PM2.5", f1(c.optDouble("pm2_5")) + " µg/m³").first)
    out.addView(kv("PM10", f1(c.optDouble("pm10")) + " µg/m³").first)
    out.addView(kv("NO₂", f1(c.optDouble("nitrogen_dioxide")) + " µg/m³").first)
    out.addView(kv("Ozone", f1(c.optDouble("ozone")) + " µg/m³").first)
    out.addView(kv("Dust", f1(c.optDouble("dust")) + " µg/m³").first)
    out.addView(kv("UV index", f1(c.optDouble("uv_index"))).first)
}

fun MainActivity.sunPanel(lat: Double, lon: Double) {
    openSheet()
    panel("Sun & daylight", sub = true) { b ->
        val c = card()
        val (r1, v1) = kv("Sun height now", ""); val (r2, v2) = kv("Sun direction now", ""); val (r3, v3) = kv("Shadow of a 1 m pole", "")
        c.addView(r1); c.addView(r2); c.addView(r3)
        val s = Sat.sun(lat, lon, System.currentTimeMillis())
        val tz = TimeZone.getDefault()
        fun hm(minUtc: Double): String {
            if (minUtc.isNaN()) return "–"
            val ms = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis + (minUtc * 60000).toLong()
            return SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = tz }.format(Date(ms))
        }
        c.addView(kv("Sunrise", hm(s[2])).first)
        c.addView(kv("Solar noon", hm(s[4])).first)
        c.addView(kv("Sunset", hm(s[3])).first)
        if (!s[2].isNaN()) c.addView(kv("Daylight", durText(((s[3] - s[2]) * 60000).toLong())).first)
        c.addView(label("Times in this phone's time zone. Sunrise and sunset are for a flat horizon — mountains make them later and earlier.", 12f, C.SUB).lin(t = dp(8)))
        b.addView(c)
        live = {
            val n = Sat.sun(lat, lon, System.currentTimeMillis())
            v1.text = String.format(Locale.US, "%.1f°", n[0])
            v2.text = String.format(Locale.US, "%.0f° %s", n[1], Geo.compass(n[1]))
            v3.text = if (n[0] > 0.5) String.format(Locale.US, "%.2f m towards %s", 1 / Math.tan(Math.toRadians(n[0])), Geo.compass((n[1] + 180) % 360)) else "sun is down"
        }
        live?.invoke()
    }
}

// ---------------------------------------------------------------- hazards
fun MainActivity.quakesPanel() {
    openSheet()
    panel("Earthquakes", sub = true) { b ->
        val c = card()
        var period = Store.int("eqPeriod", 1)
        val chips = hbox()
        val urls = listOf("https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/2.5_day.geojson",
            "https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/2.5_week.geojson",
            "https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/4.5_month.geojson")
        val status = label("Loading…", 14f, C.SUB)
        val list = vbox()
        fun load() {
            chips.removeAllViews()
            listOf("M2.5+ day", "M2.5+ week", "M4.5+ month").forEachIndexed { i, s -> chips.addView(chip(s, i == period) { period = i; Store.setInt("eqPeriod", i); load() }) }
            status.text = "Loading…"; list.removeAllViews()
            bg {
                val o = try { JSONObject(Net.get(urls[period])) } catch (_: Exception) { null }
                ui {
                    if (o == null) { status.text = "Could not load (offline?)"; return@ui }
                    val fs = o.getJSONArray("features")
                    val items = ArrayList<DoubleArray>(); val names = ArrayList<String>(); val times = ArrayList<Long>()
                    for (i in 0 until fs.length()) {
                        val f = fs.getJSONObject(i); val p = f.getJSONObject("properties"); val g = f.getJSONObject("geometry").getJSONArray("coordinates")
                        items.add(doubleArrayOf(g.getDouble(1), g.getDouble(0), p.optDouble("mag"), g.optDouble(2)))
                        names.add(p.optString("place")); times.add(p.optLong("time"))
                    }
                    val ov = ArrayList<Overlay>()
                    for (i in items.indices) {
                        val q = items[i]
                        val col = if (q[2] >= 6) C.RED else if (q[2] >= 4.5) C.ORANGE else 0xFFCCAA00.toInt()
                        ov.add(marker(q[0], q[1], Pins.pin(this@quakesPanel, col, small = true), bottom = false, title = names[i]) { showPoint(q[0], q[1], String.format(Locale.US, "M%.1f %s", q[2], names[i])) })
                    }
                    setTemp("hazards", ov)
                    val l = loc; val ref = if (l != null) doubleArrayOf(l.latitude, l.longitude) else doubleArrayOf(map.mapCenter.latitude, map.mapCenter.longitude)
                    val order = items.indices.sortedBy { Geo.distance(ref[0], ref[1], items[it][0], items[it][1]) }
                    status.text = "${items.size} earthquakes · nearest first · tap one"
                    for (i in order.take(25)) {
                        val q = items[i]
                        val row = vbox().apply {
                            background = ripple(C.CARD2, 10f); setPadding(dp(12), dp(8), dp(12), dp(8))
                            addView(label(String.format(Locale.US, "M%.1f  %s", q[2], names[i]), 16f, C.TEXT, true))
                            addView(label(dateTime(times[i]) + String.format(Locale.US, " · depth %.0f km · ", q[3]) + distText(Geo.distance(ref[0], ref[1], q[0], q[1])) + " away", 13f, C.SUB))
                            setOnClickListener { goTo(q[0], q[1], 8.0) }
                        }
                        list.addView(row.lin(t = dp(6)))
                    }
                }
            }
        }
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        c.addView(status.lin(t = dp(6)))
        c.addView(list)
        c.addView(buttons("✕ Remove from map" to { setTemp("hazards", null) }).lin(t = dp(8)))
        c.addView(label("Data: U.S. Geological Survey (public domain), updated every minute.", 12f, C.SUB).lin(t = dp(6)))
        b.addView(c)
        load()
    }
}

fun MainActivity.eventsPanel() {
    openSheet()
    panel("Natural events", sub = true) { b ->
        val c = card()
        val status = label("Loading…", 14f, C.SUB)
        val list = vbox()
        c.addView(status); c.addView(list)
        c.addView(buttons("✕ Remove from map" to { setTemp("hazards", null) }).lin(t = dp(8)))
        c.addView(label("NASA EONET (Earth Observatory Natural Event Tracker): open wildfires, severe storms, volcanoes, floods, landslides and more, last 30 days.", 12f, C.SUB).lin(t = dp(6)))
        b.addView(c)
        bg {
            val o = try { JSONObject(Net.get("https://eonet.gsfc.nasa.gov/api/v3/events?status=open&days=30&limit=300")) } catch (_: Exception) { null }
            ui {
                if (o == null) { status.text = "Could not load (offline?)"; return@ui }
                val ev = o.getJSONArray("events")
                class E(val title: String, val cat: String, val lat: Double, val lon: Double, val date: String)
                val es = ArrayList<E>()
                for (i in 0 until ev.length()) {
                    val e = ev.getJSONObject(i)
                    val geo = e.getJSONArray("geometry"); if (geo.length() == 0) continue
                    val last = geo.getJSONObject(geo.length() - 1)
                    val co = last.get("coordinates")
                    var la = Double.NaN; var lo = Double.NaN
                    if (co is org.json.JSONArray && co.length() >= 2 && co.opt(0) is Number) { lo = co.getDouble(0); la = co.getDouble(1) }
                    else if (co is org.json.JSONArray && co.length() > 0) {   // polygon: use first vertex
                        var a: Any? = co
                        while (a is org.json.JSONArray && a.length() > 0 && a.opt(0) is org.json.JSONArray) a = a.getJSONArray(0)
                        if (a is org.json.JSONArray && a.length() >= 2) { lo = a.getDouble(0); la = a.getDouble(1) }
                    }
                    if (la.isNaN()) continue
                    val cat = e.getJSONArray("categories").optJSONObject(0)?.optString("title") ?: ""
                    es.add(E(e.optString("title"), cat, la, lo, last.optString("date").take(10)))
                }
                fun icon(c: String) = when {
                    c.contains("fire", true) -> "🔥"; c.contains("storm", true) -> "🌀"; c.contains("volcan", true) -> "🌋"
                    c.contains("flood", true) -> "🌊"; c.contains("landslide", true) -> "⛰"; c.contains("ice", true) -> "🧊"; c.contains("dust", true) -> "🌫"; else -> "⚠"
                }
                val ov = ArrayList<Overlay>()
                for (e in es) ov.add(marker(e.lat, e.lon, Pins.pin(this@eventsPanel, if (e.cat.contains("fire", true)) C.RED else C.PURPLE, small = true), bottom = false, title = e.title) {
                    showPoint(e.lat, e.lon, icon(e.cat) + " " + e.title)
                })
                setTemp("hazards", ov)
                val l = loc; val ref = if (l != null) doubleArrayOf(l.latitude, l.longitude) else doubleArrayOf(map.mapCenter.latitude, map.mapCenter.longitude)
                status.text = "${es.size} open events · nearest first"
                for (e in es.sortedBy { Geo.distance(ref[0], ref[1], it.lat, it.lon) }.take(30)) {
                    val row = vbox().apply {
                        background = ripple(C.CARD2, 10f); setPadding(dp(12), dp(8), dp(12), dp(8))
                        addView(label(icon(e.cat) + " " + e.title, 16f, C.TEXT, true))
                        addView(label(e.cat + " · " + e.date + " · " + distText(Geo.distance(ref[0], ref[1], e.lat, e.lon)) + " away", 13f, C.SUB))
                        setOnClickListener { goTo(e.lat, e.lon, 7.0) }
                    }
                    list.addView(row.lin(t = dp(6)))
                }
            }
        }
    }
}

fun MainActivity.issPanel() {
    openSheet()
    panel("International Space Station", sub = true) { b ->
        val c = card()
        val (r1, v1) = kv("Position", "…"); val (r2, v2) = kv("Height", "…"); val (r3, v3) = kv("Speed", "…"); val (r4, v4) = kv("Distance from you", "…")
        for (r in listOf(r1, r2, r3, r4)) c.addView(r)
        var follow = true
        c.addView(buttons("🎯 Follow on map" to { follow = !follow; toast(if (follow) "Following the ISS" else "Not following") }, "✕ Remove" to { setTemp("iss", null); back?.invoke() }).lin(t = dp(8)))
        c.addView(label("Live position from wheretheiss.at, updated every 5 seconds. The ISS goes round the Earth every ~92 minutes.", 12f, C.SUB).lin(t = dp(6)))
        b.addView(c)
        var tick = 0
        fun fetch() {
            bg {
                val o = try { JSONObject(Net.get("https://api.wheretheiss.at/v1/satellites/25544")) } catch (_: Exception) { null } ?: return@bg
                val la = o.getDouble("latitude"); val lo = o.getDouble("longitude")
                ui {
                    v1.text = Geo.dec(la, lo); v2.text = String.format(Locale.US, "%.0f km", o.optDouble("altitude"))
                    v3.text = String.format(Locale.US, "%,.0f km/h", o.optDouble("velocity"))
                    val l = loc; v4.text = if (l != null) distText(Geo.distance(l.latitude, l.longitude, la, lo)) else "–"
                    setTemp("iss", listOf(marker(la, lo, Pins.pin(this@issPanel, C.ACCENT, text = "🛰"), title = "ISS") {}))
                    if (follow) map.controller.animateTo(org.osmdroid.util.GeoPoint(la, lo), minOf(map.zoomLevelDouble, 4.0), 800L)
                }
            }
        }
        fetch()
        live = { tick++; if (tick % 5 == 0) fetch() }
    }
}

