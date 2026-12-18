package com.yogi.map

import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.util.GeoPoint
import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A field project: its own points, lines, areas, layers, photos and recorded tracks. */
class Proj(val id: String, var name: String, val created: Long)

object Projects {
    val list = ArrayList<Proj>()
    var active = "main"
        private set
    private lateinit var dir: File

    fun init(ctx: Context) {
        if (::dir.isInitialized) return
        dir = ctx.filesDir
        File(dir, "projects").mkdirs()
        try {
            val o = JSONObject(File(dir, "projects.json").readText())
            val a = o.getJSONArray("list")
            for (i in 0 until a.length()) { val p = a.getJSONObject(i); list.add(Proj(p.getString("id"), p.getString("name"), p.optLong("created"))) }
            active = o.optString("active", "main")
        } catch (_: Exception) {}
        // points collected before projects existed stay in "main"
        if (list.none { it.id == "main" }) list.add(0, Proj("main", "My survey", System.currentTimeMillis()))
        if (list.none { it.id == active }) active = "main"
    }

    fun current(): Proj = list.first { it.id == active }
    fun file(p: Proj) = if (p.id == "main") File(dir, "survey.json") else File(File(dir, "projects"), p.id + ".json")

    fun save() {
        val a = JSONArray()
        for (p in list) a.put(JSONObject().put("id", p.id).put("name", p.name).put("created", p.created))
        val f = File(dir, "projects.json"); val tmp = File(dir, "projects.json.tmp")
        tmp.writeText(JSONObject().put("active", active).put("list", a).toString())
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    fun open(p: Proj) { active = p.id; save(); Survey.open(file(p)) }
    fun add(name: String): Proj { val p = Proj(java.lang.Long.toHexString(System.currentTimeMillis()), name, System.currentTimeMillis()); list.add(p); open(p); return p }

    /** Deletes the project that is open, with its photos. */
    fun deleteCurrent() {
        val p = current()
        for (f in Survey.features) for (n in Photos.names(f.photo)) Db.photoFile(n).delete()
        file(p).delete()
        if (p.id != "main") list.remove(p)
        open(list.first())
    }

    fun tracks(): List<Trk> = Db.tracks.filter { it.project == active }
}

/** Position along a line (road, canal, transmission line…): chainage and offset. Plain maths, tested in the build. */
object Layout {
    class At(val chainage: Double, val offset: Double, val lat: Double, val lon: Double, val total: Double)

    /** line = (lat, lon) corners. offset is positive to the right of the line, looking along it. */
    fun locate(line: List<DoubleArray>, lat: Double, lon: Double): At? {
        if (line.size < 2) return null
        val f = Math.toRadians(lat)
        val my = 111132.92 - 559.82 * Math.cos(2 * f) + 1.175 * Math.cos(4 * f)
        val mx = 111412.84 * Math.cos(f) - 93.5 * Math.cos(3 * f)
        var best = Double.MAX_VALUE
        var ch = 0.0; var off = 0.0; var bLat = 0.0; var bLon = 0.0
        var sum = 0.0
        for (i in 1 until line.size) {
            val a = line[i - 1]; val b = line[i]
            val len = Geo.distance(a[0], a[1], b[0], b[1])
            val dx = (b[1] - a[1]) * mx; val dy = (b[0] - a[0]) * my
            val px = (lon - a[1]) * mx; val py = (lat - a[0]) * my
            val l2 = dx * dx + dy * dy
            if (l2 > 0) {
                val t = ((px * dx + py * dy) / l2).coerceIn(0.0, 1.0)
                val d = Math.hypot(px - t * dx, py - t * dy)
                if (d < best) {
                    best = d
                    ch = sum + t * len
                    off = if (dx * py - dy * px > 0) -d else d
                    bLat = a[0] + (b[0] - a[0]) * t; bLon = a[1] + (b[1] - a[1]) * t
                }
            }
            sum += len
        }
        return if (best == Double.MAX_VALUE) null else At(ch, off, bLat, bLon, sum)
    }

    /** 1234.5 → "1+234.5" */
    fun text(m: Double): String { val t = Math.round(m * 10); return String.format(Locale.US, "%d+%03d.%d", t / 10000, t / 10 % 1000, t % 10) }
}

// ================================================================ the project tab

fun MainActivity.surveyPanel(): Unit = panel("Project") { b ->
    val top = card()
    val r = hbox()
    r.addView(label("📁 " + Projects.current().name, 20f, C.TEXT, true).apply { maxLines = 1 }.lin(0, WRAP, 1f))
    r.addView(chip("Change ▾", false) { projectsPanel() })
    top.addView(r)
    val count = { t: Int -> Survey.features.count { it.type == t } }
    val media = Photos.summary(Survey.features.flatMap { Photos.names(it.photo) })
    top.addView(label("${count(0)} points · ${count(1)} lines · ${count(2)} areas · ${Projects.tracks().size} tracks" + (if (media.isEmpty()) "" else " · $media"), 14f, C.SUB))
    top.addView(button("📍 Save point where I am") { quickPoint() }.lin(t = dp(10)))
    top.addView(buttons("✛ Point on map" to { crosshairPoint() }, "🎯 Follow layout" to { layoutChooser() }).lin(t = dp(6)))
    top.addView(buttons("〰 Line" to { capturePanel(1) }, "⬠ Area" to { capturePanel(2) },
        (if (TrackService.running) "● Track…" else "🥾 Track") to { if (TrackService.running) tracksPanel() else startRecording(0) }).lin(t = dp(6)))
    top.addView(buttons("📤 Export project" to { exportDialog() }, "🗂 Layers" to { layersEditPanel() }, color = C.CARD2).lin(t = dp(6)))
    val (g1, v1) = kv("GPS now", "–")
    top.addView(g1.apply { setPadding(0, dp(8), 0, 0) })
    top.addView(kv("Pole height (tap to change)", String.format(Locale.US, "%.2f m", Survey.pole)).first.apply { setOnClickListener { poleDialog() } })
    b.addView(top)
    live = {
        val l = loc
        v1.text = if (l == null) "no fix yet" else String.format(Locale.US, "±%.0f m · %d satellites", l.accuracy, satUsed) +
            (Fix.alt(l).let { if (it.isNaN()) "" else String.format(Locale.US, "\n%.1f m %s", it, Fix.altKind(l)) })
    }
    live?.invoke()

    if (Survey.features.isEmpty() && Projects.tracks().isEmpty()) {
        b.addView(label("This project is empty.\n\n• Tap 📍 (or the blue button on the map) to save where you stand: position, height and photos.\n• Tap any spot on the map, then ➕ Add to project.\n• 🥾 Track records your path. 🎯 Follow layout shows chainage and offset along a design line, such as one from a KML drawing.", 15f, C.SUB)
            .lin(l = dp(18), r = dp(18), t = dp(8)))
        return@panel
    }
    for (type in 0..2) {
        val list = Survey.features.filter { it.type == type }
        if (list.isEmpty()) continue
        b.addView(label(Survey.types[type].uppercase(Locale.US) + "S · ${list.size}", 13f, C.SUB, true).lin(l = dp(18), t = dp(10), b = dp(4)))
        for (f in list.sortedByDescending { it.time }.take(200)) {
            val row = hbox().apply {
                background = ripple(C.CARD, 12f)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                addView(View(this@surveyPanel).apply { background = rounded(Survey.color(f), dpf(if (type == 0) 8f else 3f)) },
                    LinearLayout.LayoutParams(dp(16), dp(16)).also { it.rightMargin = dp(12) })
                val v = vbox()
                val np = Photos.summary(Photos.names(f.photo))
                v.addView(label(f.name + (if (f.code.isNotBlank()) "  · ${f.code}" else "") + (if (np.isNotEmpty()) "  $np" else ""), 17f, C.TEXT, true))
                v.addView(label(f.layer + " · " + featureSummary(f), 14f, C.SUB).apply { maxLines = 2 })
                addView(v.lin(0, WRAP, 1f))
                setOnClickListener { featurePanel(f) }
            }
            b.addView(row.lin(l = dp(12), r = dp(12), b = dp(6)))
        }
    }
    val tr = Projects.tracks()
    if (tr.isNotEmpty()) {
        b.addView(label("TRACKS · ${tr.size}", 13f, C.SUB, true).lin(l = dp(18), t = dp(10), b = dp(4)))
        for (t in tr.take(100)) {
            val row = vbox().apply {
                background = ripple(C.CARD, 12f)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                addView(label("🥾 " + t.name, 17f, C.TEXT, true))
                addView(label(date(t.start) + " · " + distText(t.dist) + " · " + durText(t.end - t.start), 14f, C.SUB))
                setOnClickListener { trackDetail(t) }
            }
            b.addView(row.lin(l = dp(12), r = dp(12), b = dp(6)))
        }
    }
}

fun MainActivity.projectsPanel(): Unit = panel("Projects", sub = true) { b ->
    val c = card()
    c.addView(button("＋ New project") { nameDialog("New project", "") { Projects.add(it); projectOpened() } })
    b.addView(c)
    for (p in Projects.list) {
        val on = p.id == Projects.active
        val row = hbox().apply {
            background = ripple(if (on) 0xFFE5F0FF.toInt() else C.CARD, 12f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            val v = vbox()
            v.addView(label((if (on) "✓ " else "") + p.name, 18f, if (on) C.ACCENT else C.TEXT, true))
            v.addView(label("since " + date(p.created), 14f, C.SUB))
            addView(v.lin(0, WRAP, 1f))
            if (on) addView(chip("Rename", false) { nameDialog("Rename project", p.name) { p.name = it; Projects.save(); projectsPanel() } })
            setOnClickListener { if (!on) { Projects.open(p); projectOpened() } }
        }
        b.addView(row.lin(l = dp(12), r = dp(12), b = dp(6)))
    }
    val d = card()
    d.addView(buttons("🗑 Delete open project" to {
        AlertDialog.Builder(this).setTitle("Delete \"${Projects.current().name}\"?")
            .setMessage("Its ${Survey.features.size} points, lines and areas and their photos are deleted for good. Export it first if you need it. Recorded tracks are kept.")
            .setPositiveButton("Delete") { _, _ -> Projects.deleteCurrent(); projectOpened() }.setNegativeButton("Cancel", null).show()
    }, textColor = C.RED))
    b.addView(d)
}

private fun MainActivity.projectOpened() {
    toast("Project: " + Projects.current().name)
    map.invalidate()
    showTab(MainActivity.T_SURVEY)
    if (Survey.features.isNotEmpty()) zoomTo(Survey.features.flatMap { f -> f.pts.map { GeoPoint(it.lat, it.lon) } })
}

private fun MainActivity.nameDialog(title: String, value: String, done: (String) -> Unit) {
    val f = field("e.g. Dudhkoshi site visit", value)
    val box = vbox().apply { setPadding(dp(18), dp(8), dp(18), 0); addView(f) }
    AlertDialog.Builder(this).setTitle(title).setView(box)
        .setPositiveButton("OK") { _, _ -> val n = f.text.toString().trim(); if (n.isEmpty()) toast("Please give it a name") else done(n) }
        .setNegativeButton("Cancel", null).show()
}

/** The blue button on the map: save a point where I stand. */
fun MainActivity.quickPoint() {
    if (capturing) { toast("Finish the line or area first (✓ Finish)"); return }
    averagePanel(null, "New point · " + Projects.current().name)
}

// ================================================================ saving a point, line or area

/** Name, code, layer, note, photos, videos and voice notes for a new or existing feature. [after] (true = saved) replaces the usual next screen. */
fun MainActivity.attributesDialog(existing: Feature?, type: Int, pts: ArrayList<SPt>, note: String = "", after: ((Boolean) -> Unit)? = null) {
    val id = existing?.id ?: Db.newId()
    val lays = Survey.layers.filter { it.type == type }
    var layer = existing?.layer ?: Store.str("lastLayer$type").let { s -> if (lays.any { it.name == s }) s else lays.firstOrNull()?.name ?: Survey.types[type] }
    val photos = ArrayList(Photos.names(existing?.photo ?: ""))
    val added = ArrayList<String>()
    val col = vbox().apply { setPadding(dp(18), dp(8), dp(18), dp(8)) }
    if (type == 0) {
        val p = pts[0]
        col.addView(label(Geo.utm(p.lat, p.lon) + (if (p.alt.isNaN()) "" else String.format(Locale.US, "\nHeight %.1f m", p.alt)) + (if (p.n > 0) String.format(Locale.US, " · ±%.1f m", p.acc) else ""), 14f, C.SUB).lin(b = dp(8)))
    }
    val name = field("Name / number", existing?.name ?: Survey.nextName(type))
    val code = field("Code (optional), e.g. BM, TREE, ROCK", existing?.code ?: "")
    val desc = field("Notes (optional)", existing?.desc ?: note, multi = true)

    fun build(target: Feature): Feature {
        target.name = name.text.toString().trim().ifBlank { Survey.nextName(type) }
        target.code = code.text.toString().trim(); target.desc = desc.text.toString().trim()
        target.layer = layer; target.photo = photos.joinToString("|")
        return target
    }

    val thumbs = hbox()
    fun showThumbs() {
        thumbs.removeAllViews()
        for (n in photos.toList()) {
            val t = Photos.tile(this, n, 300)
            t.setOnClickListener { Photos.open(this, n) }
            t.setOnLongClickListener { photos.remove(n); showThumbs(); true }
            thumbs.addView(t, LinearLayout.LayoutParams(dp(104), dp(104)).also { it.rightMargin = dp(6) })
        }
    }
    showThumbs()
    val gotPhoto: (String) -> Unit = { n -> Store.setStr("pendFeature", ""); photos.add(n); added.add(n); showThumbs() }
    // some phones close this app while the camera is open: keep the point, so it is not lost
    fun keepSafe() {
        val f = build(Feature(id, layer, type, "", "", "", pts, existing?.time ?: System.currentTimeMillis()))
        Store.setStr("pendFeature", JSONObject().put("project", Projects.active).put("file", cameraFile?.name ?: "").put("f", Survey.json(f)).toString())
    }
    col.addView(buttons("📷 Photo" to { takePhoto(id, gotPhoto); keepSafe() }, "🎬 Video" to { takeVideo(id, gotPhoto); keepSafe() }, color = C.ACCENT, textColor = 0xFFFFFFFF.toInt()))
    val mic = button("🎤 Voice note", C.CARD2, C.ACCENT) {}
    fun micText() { mic.text = if (Voice.active) "⏹ Stop  " + durText(Voice.seconds() * 1000) else "🎤 Voice note"; if (Voice.active) mic.postDelayed({ micText() }, 500) }
    mic.setOnClickListener {
        if (Voice.active) Voice.stop()
        else if (askMic()) { if (Voice.start(this, Db.photoFile("${id}_${System.currentTimeMillis()}.m4a"), gotPhoto)) keepOn = true else toast("The microphone is busy or not available") }
        micText()
    }
    val more = hbox()
    more.addView(mic.lin(0, WRAP, 1f)); more.addView(button("🖼 Gallery", C.CARD2, C.ACCENT) { pickMedia(id, gotPhoto) }.lin(0, WRAP, 1f, l = dp(6)))
    col.addView(more.lin(t = dp(6)))
    col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(thumbs) }.lin(t = dp(6)))
    col.addView(label("Tap to open, hold to remove. Videos are made smaller after you save.", 12f, C.SUB))
    col.addView(name.lin(t = dp(8))); col.addView(code.lin(t = dp(8))); col.addView(desc.lin(t = dp(8)))
    col.addView(label("Layer", 14f, C.SUB).lin(t = dp(10)))
    val chips = hbox()
    fun drawChips() {
        chips.removeAllViews()
        for (l in lays) chips.addView(chip("● " + l.name, l.name == layer) { layer = l.name; drawChips() }.apply { if (l.name != layer) setTextColor(l.color) })
    }
    drawChips()
    col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })

    AlertDialog.Builder(this).setTitle(if (existing == null) "Save " + Survey.types[type].lowercase(Locale.US) + " in " + Projects.current().name else "Edit " + existing.name)
        .setView(ScrollView(this).apply { addView(col) })
        .setCancelable(false)      // a stray touch must not lose the point
        .setPositiveButton("Save") { _, _ ->
            Voice.stop(); keepOn = false
            Store.setStr("pendFeature", "")
            Store.setStr("lastLayer$type", layer)
            val before = Photos.names(existing?.photo ?: "")
            val f = build(existing ?: Feature(id, layer, type, "", "", "", pts, System.currentTimeMillis()))
            if (existing == null) Survey.features.add(f)
            try {
                Survey.save()
                for (n in before + added) if (n !in photos) Db.photoFile(n).delete()
                toast("Saved ${f.name}")
            } catch (e: Exception) { toast("Could not save: ${e.message}") }
            map.invalidate()
            fillHeight(f) { map.invalidate() }
            if (after != null) after(true) else if (existing != null) featurePanel(f) else showTab(MainActivity.T_SURVEY)
        }
        .setNegativeButton("Cancel") { _, _ ->
            Voice.stop(); keepOn = false
            Store.setStr("pendFeature", ""); for (n in added) Db.photoFile(n).delete()
            after?.invoke(false)
        }
        .show()
}

/** A point taken from the map has no GPS height: use the terrain model when it can be reached. */
fun MainActivity.fillHeight(f: Feature, done: () -> Unit) {
    if (f.type != 0 || !f.pts[0].alt.isNaN()) return
    val p = f.pts[0]
    bg {
        val h = Dem.elevation(p.lat, p.lon)
        ui {
            if (h != null && f in Survey.features) {
                f.pts[0] = SPt(p.lat, p.lon, h, p.acc, p.n, p.sd, 1)
                try { Survey.save() } catch (_: Exception) {}
            }
            done()
        }
    }
}

/** If Android closed the app while the camera was open, the point being saved is put back. */
fun MainActivity.recoverDraft() {
    val s = Store.str("pendFeature")
    if (s.isBlank()) return
    Store.setStr("pendFeature", "")
    try {
        val o = JSONObject(s)
        Projects.list.firstOrNull { it.id == o.optString("project") && it.id != Projects.active }?.let { Projects.open(it) }
        val f = Survey.parse(o.getJSONObject("f"))
        val ph = o.optString("file")
        if (ph.isNotBlank() && Db.photoFile(ph).length() > 0) {
            f.photo = (Photos.names(f.photo) + ph).joinToString("|")
            bg { Photos.added(this, Db.photoFile(ph)) }
        }
        val old = Survey.features.firstOrNull { it.id == f.id }
        if (old != null) old.photo = f.photo else Survey.features.add(f)
        Survey.save()
        toast("Kept your point ${f.name}")
    } catch (_: Exception) {}
}

// ================================================================ follow a layout line

fun MainActivity.layoutChooser() {
    val names = ArrayList<String>(); val lines = ArrayList<Pair<String, List<DoubleArray>>>()
    fun add(icon: String, name: String, pts: List<DoubleArray>) {
        if (pts.size < 2) return
        names.add("$icon $name · ${distText(Geo.pathLength(pts))}"); lines.add(name to pts)
    }
    for (f in Survey.features) if (f.type > 0) add("📐", f.name, f.pts.map { doubleArrayOf(it.lat, it.lon) })
    for (l in KmlLayers.list) if (l.shown) (l.doc?.items ?: emptyList()).filter { it.type > 0 }
        .map { i -> KmlLayers.itemName(i) to i.lat.indices.map { doubleArrayOf(i.lat[it], i.lon[it]) } }
        .sortedByDescending { Geo.pathLength(it.second) }.take(100).forEach { add("📄", it.first, it.second) }
    for (t in Projects.tracks().take(30)) add("🥾", t.name, Db.trackPoints(t.id).map { doubleArrayOf(it.lat, it.lon) })
    if (names.isEmpty()) {
        AlertDialog.Builder(this).setTitle("No line to follow yet").setMessage("Open a KML/KMZ drawing with the layout line (Tools → Open KML / KMZ), or draw a line in this project.").setPositiveButton("OK", null).show()
        return
    }
    AlertDialog.Builder(this).setTitle("Follow which line?").setItems(names.toTypedArray()) { _, w -> layoutPanel(lines[w].first, lines[w].second) }
        .setNegativeButton("Cancel", null).show()
}

/** Live chainage and offset along a line. */
fun MainActivity.layoutPanel(name: String, line0: List<DoubleArray>) {
    openSheet()
    var line = line0
    panel("Follow: $name", sub = true) { b ->
        val c = card()
        val big = label("Waiting for GPS…", 32f, C.TEXT, true)
        val side = label("", 22f, C.ACCENT, true)
        c.addView(label("Chainage (km+m)", 13f, C.SUB)); c.addView(big); c.addView(side)
        val (r1, vEnd) = kv("To the end", "–"); val (r2, vAcc) = kv("GPS accuracy", "–"); val (r3, vAlt) = kv("Height", "–")
        for (r in listOf(r1, r2, r3)) c.addView(r)
        c.addView(buttons("📍 Save point" to {
            averagePanel({ p ->
                val at = Layout.locate(line, p.lat, p.lon)
                attributesDialog(null, 0, arrayListOf(p), if (at == null) "" else "CH ${Layout.text(at.chainage)}, ${sideText(at.offset)}, $name") { layoutPanel(name, line) }   // carry on along the line
            }, "New point on $name")
        }, "⇄ Other end" to { line = line.reversed(); live?.invoke() }, color = C.ACCENT, textColor = 0xFFFFFFFF.toInt()).lin(t = dp(8)))
        c.addView(buttons("🗺 See whole line" to { zoomTo(line.map { GeoPoint(it[0], it[1]) }) }, "➤ Follow me" to {
            val l = loc; if (l == null) toast("No GPS yet") else { goTo(l.latitude, l.longitude, 18.0); follow = true }
        }).lin(t = dp(6)))
        c.addView(label("Chainage 0+000 is the line's first corner; ⇄ starts from the other end. Phone GPS is good to a few metres, so use this to find your way, not to set out construction.", 13f, C.SUB).lin(t = dp(8)))
        b.addView(c)
        live = {
            val l = loc
            val at = if (l == null) null else Layout.locate(line, l.latitude, l.longitude)
            if (l != null && at != null) {
                big.text = Layout.text(at.chainage)
                side.text = sideText(at.offset)
                vEnd.text = distText(at.total - at.chainage) + " of " + distText(at.total)
                vAcc.text = String.format(Locale.US, "±%.0f m", l.accuracy)
                val h = Fix.alt(l)
                vAlt.text = if (h.isNaN()) "–" else String.format(Locale.US, "%.1f m %s", h, Fix.altKind(l))
                setTemp("layout", listOf(this.line(listOf(GeoPoint(l.latitude, l.longitude), GeoPoint(at.lat, at.lon)), C.ORANGE, 3f)))
            }
        }
        live?.invoke()
        keepOn = true      // do not let the screen go off while walking the line
        onLeave = { setTemp("layout", null); keepOn = false }
    }
}

private fun sideText(offset: Double): String = if (Math.abs(offset) < 0.5) "on the line" else distText1(Math.abs(offset)) + (if (offset > 0) " right of the line" else " left of the line")
private fun distText1(m: Double) = if (m < 100) String.format(Locale.US, "%.1f m", m) else distText(m)

// ================================================================ export

fun MainActivity.exportDialog() {
    val tracks = Projects.tracks()
    var incSurvey = true; var incTracks = tracks.isNotEmpty(); var incPlaces = false; var incFiles = false
    var crsMode = Store.int("expCrs", if (Brand.htr) 2 else 1)   // 0 = WGS84, 1 = UTM, 2 = Nepal MUTM
    var share = Store.bool("expShare", false)
    val col = vbox().apply { setPadding(dp(18), dp(8), dp(18), dp(8)) }
    val info = label("", 14f, C.SUB)
    val inc = hbox(); val crsRow = hbox(); val how = hbox()
    val trackItems by lazy { Export.tracks(tracks) }
    fun list() = Export.collect(incSurvey, incPlaces, false, incFiles) + (if (incTracks) trackItems else emptyList())
    fun draw() {
        inc.removeAllViews(); crsRow.removeAllViews(); how.removeAllViews()
        inc.addView(chip("📐 Project (${Survey.features.size})", incSurvey) { incSurvey = !incSurvey; draw() })
        if (tracks.isNotEmpty()) inc.addView(chip("🥾 Its tracks (${tracks.size})", incTracks) { incTracks = !incTracks; draw() })
        inc.addView(chip("⭐ Places (${Db.points.size})", incPlaces) { incPlaces = !incPlaces; draw() })
        val inFiles = KmlLayers.list.filter { it.shown }.sumOf { it.doc?.items?.size ?: 0 }
        if (inFiles > 0) inc.addView(chip("📄 KML files ($inFiles)", incFiles) { incFiles = !incFiles; draw() })
        val all = list()
        val best = Export.bestCrs(all)
        crsRow.addView(chip("UTM ${best.zone}${if (best.south) "S" else "N"}", crsMode == 1) { crsMode = 1; Store.setInt("expCrs", 1); draw() })
        crsRow.addView(chip("Nepal MUTM ${Geo.mutmCm(Export.midLon(all))}°", crsMode == 2) { crsMode = 2; Store.setInt("expCrs", 2); draw() })
        crsRow.addView(chip("Lat/Lon", crsMode == 0) { crsMode = 0; Store.setInt("expCrs", 0); draw() })
        how.addView(chip("💾 Save on phone", !share) { share = false; Store.setBool("expShare", false); draw() })
        how.addView(chip("↗ Send (WhatsApp, email…)", share) { share = true; Store.setBool("expShare", true); draw() })
        info.text = "${all.size} items. For AutoCAD choose UTM or MUTM (metres). KML, KMZ, GPX and GeoJSON are always lat/lon." +
            (if (all.any { f -> f.photos.any { !Photos.isPhoto(it) } }) "\n🎬 Videos and voice notes are in the ZIP. The other files show their names at the right point." else "") +
            (if (Videos.pending() > 0) "\n⏳ ${Videos.pending()} video(s) are still being made smaller." else "")
    }
    fun scroll(v: View) = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(v) }
    col.addView(label("Include", 14f, C.SUB, true)); col.addView(scroll(inc))
    col.addView(label("Coordinates for AutoCAD and GIS", 14f, C.SUB, true).lin(t = dp(8))); col.addView(scroll(crsRow))
    col.addView(label("Then", 14f, C.SUB, true).lin(t = dp(8))); col.addView(scroll(how))
    col.addView(info.lin(t = dp(6)))
    draw()

    val formats = listOf("🌍 KMZ with photos (Google Earth)", "📐 DXF (AutoCAD, Civil 3D)", "📦 Everything in one ZIP (with videos)", "KML (Google Earth)", "Points P,N,E,Z,D (Civil 3D, total station)",
        "Shapefile ZIP (QGIS, ArcGIS)", "CSV table (Excel)", "GPX (other GPS apps)", "GeoJSON (QGIS, web)")
    for ((i, fmt) in formats.withIndex()) col.addView(button(fmt, if (i < 3) C.ACCENT else C.CARD2, if (i < 3) 0xFFFFFFFF.toInt() else C.ACCENT) {
        val all = list()
        if (all.isEmpty()) { toast("Nothing to export"); return@button }
        val crs = when (crsMode) { 1 -> Export.bestCrs(all); 2 -> Crs(0, false, Geo.mutmCm(Export.midLon(all))); else -> Crs(0, false) }
        val title = Projects.current().name
        val base = title.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_").take(60).trim() + "-" + dayKey()
        val textH = Store.int("dxfText", 10) / 10.0
        fun out(ext: String, mime: String, w: (OutputStream) -> Unit) = exportTo("$base.$ext", mime, share, w)
        when (i) {
            0 -> out("kmz", "application/vnd.google-earth.kmz") { Export.kmz(all, title, it) }
            1 -> out("dxf", "application/dxf") { it.write(Export.dxf(all, crs, textH).toByteArray()) }
            2 -> out("zip", "application/zip") { o -> Export.everything(all, title, crs, textH, cacheDir, o) }
            3 -> out("kml", "application/vnd.google-earth.kml+xml") { it.write(Export.kml(all, title).toByteArray()) }
            4 -> out("txt", "text/plain") { it.write(Export.pnezd(all, crs).toByteArray()) }
            5 -> out("zip", "application/zip") { it.write(Export.shapefileZip(all, crs)) }
            6 -> out("csv", "text/csv") { it.write(Export.csv(all, crs).toByteArray()) }
            7 -> out("gpx", "application/gpx+xml") { it.write(Export.gpx(all).toByteArray()) }
            else -> out("geojson", "application/geo+json") { it.write(Export.geojson(all).toByteArray()) }
        }
    }.lin(t = dp(6)))
    AlertDialog.Builder(this).setTitle("Export " + Projects.current().name)
        .setView(ScrollView(this).apply { addView(col) })
        .setNegativeButton("Close", null).show()
}

/** Adds one file to a zip. */
fun ZipOutputStream.add(name: String, data: ByteArray) { putNextEntry(ZipEntry(name)); write(data); closeEntry() }
