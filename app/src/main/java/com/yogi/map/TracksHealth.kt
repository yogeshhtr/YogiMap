package com.yogi.map

import android.app.AlertDialog
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import org.osmdroid.util.GeoPoint
import java.util.Calendar
import java.util.Locale

// ---------------------------------------------------------------- tracks
fun MainActivity.tracksPanel(): Unit = panel("Tracks") { b ->
    val c = card()
    if (TrackService.running) {
        c.addView(label(if (TrackService.paused) "⏸ Paused" else "● Recording " + Kind.names[TrackService.kind], 18f, if (TrackService.paused) C.ORANGE else C.RED, true))
        val big = label("", 34f, C.TEXT, true)
        c.addView(big.lin(t = dp(4)))
        val (r1, vTime) = kv("Time", "")
        val (r2, vMov) = kv("Moving time", "")
        val (r3, vAvg) = kv("Average speed", "")
        val (r4, vSpd) = kv("Speed now", "")
        val (r5, vGain) = kv("Climbed", "")
        val (r6, vAlt) = kv("Height", "")
        for (r in listOf(r1, r2, r3, r4, r5, r6)) c.addView(r)
        c.addView(buttons(
            (if (TrackService.paused) "▶ Resume" else "⏸ Pause") to { TrackService.pause(!TrackService.paused); tracksPanel() },
            "⏹ Stop & save" to {
                val t = TrackService.stop(this)
                refreshTracks()
                if (t == null) { toast("Too short to save"); tracksPanel() } else { toast("Saved"); trackDetail(t) }
            }, color = C.RED, textColor = 0xFFFFFFFF.toInt()).lin(t = dp(10)))
        live = {
            big.text = distText(TrackService.dist)
            val el = TrackService.elapsed()
            vTime.text = durText(el)
            vMov.text = durText(TrackService.movingMs)
            vAvg.text = if (TrackService.movingMs > 0) String.format(Locale.US, "%.1f km/h", TrackService.dist / (TrackService.movingMs / 1000.0) * 3.6) else "–"
            vSpd.text = String.format(Locale.US, "%.1f km/h", TrackService.speed * 3.6)
            vGain.text = String.format(Locale.US, "%.0f m", TrackService.gain)
            val f = TrackService.lastFix
            vAlt.text = if (f != null && f.hasAltitude()) String.format(Locale.US, "%.0f m %s", Fix.alt(f), Fix.altKind(f)) else "–"
        }
        live?.invoke()
    } else {
        c.addView(label("Record a route", 18f, C.TEXT, true))
        c.addView(label("Keeps recording with the screen off. Walking, running and hiking count towards your daily health distance.", 14f, C.SUB).lin(t = dp(2)))
        val chips = hbox()
        var kind = Store.int("kind", 0)
        fun drawKinds() {
            chips.removeAllViews()
            Kind.names.forEachIndexed { i, s -> chips.addView(chip(s, i == kind) { kind = i; Store.setInt("kind", i); drawKinds() }) }
        }
        drawKinds()
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }.lin(t = dp(8)))
        c.addView(button("● Start recording", C.RED) { startRecording(kind) }.lin(t = dp(6)))
    }
    b.addView(c)

    if (Db.tracks.isEmpty()) {
        b.addView(label("Your saved tracks will appear here. You can also import GPX or KML files.", 15f, C.SUB).lin(l = dp(18), r = dp(18), t = dp(8)))
        b.addView(buttons("📥 Import" to { importFile() }).lin(l = dp(12), r = dp(12), t = dp(8)))
        return@panel
    }
    val tot = Db.tracks.sumOf { it.dist }
    b.addView(label("SAVED · ${Db.tracks.size} tracks · ${distText(tot)}", 13f, C.SUB, true).lin(l = dp(18), t = dp(10), b = dp(4)))
    for (t in Db.tracks.take(300)) {
        val row = vbox().apply {
            background = ripple(C.CARD, 12f)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            val top = hbox()
            top.addView(label(t.name, 17f, C.TEXT, true).apply { maxLines = 1 }.lin(0, WRAP, 1f))
            top.addView(label(if (t.shown) "👁" else "", 15f))
            addView(top)
            addView(label(Kind.names[t.kind.coerceIn(0, Kind.names.size - 1)] + " · " + date(t.start) + " · " + distText(t.dist) + " · " + durText(t.end - t.start) +
                (if (t.gain >= 1) String.format(Locale.US, " · ↗%.0f m", t.gain) else ""), 14f, C.SUB))
            setOnClickListener { trackDetail(t) }
        }
        b.addView(row.lin(l = dp(12), r = dp(12), b = dp(6)))
    }
}

fun MainActivity.trackDetail(t: Trk) {
    val pts = Db.trackPoints(t.id)
    val geo = pts.map { GeoPoint(it.lat, it.lon) }
    if (!t.shown) { t.shown = true; Db.saveTracks(); refreshTracks() }
    zoomTo(geo)
    openSheet()
    panel(t.name, sub = true) { b ->
        val c = card()
        c.addView(label(distText(t.dist), 32f, C.TEXT, true))
        c.addView(label(Kind.names[t.kind.coerceIn(0, Kind.names.size - 1)] + " · " + dateTime(t.start), 15f, C.SUB))
        c.addView(divider())
        c.addView(kv("Total time", durText(t.end - t.start)).first)
        if (t.moving > 0) {
            c.addView(kv("Moving time", durText(t.moving)).first)
            c.addView(kv("Average speed", String.format(Locale.US, "%.1f km/h", t.dist / (t.moving / 1000.0) * 3.6)).first)
            if (Kind.health(t.kind) && t.dist > 0) {
                val pace = t.moving / 1000.0 / (t.dist / 1000.0)
                c.addView(kv("Pace", String.format(Locale.US, "%d:%02d min/km", (pace / 60).toInt(), (pace % 60).toInt())).first)
            }
        }
        val alts = pts.map { it.alt }.filter { !it.isNaN() }
        if (alts.isNotEmpty()) {
            c.addView(kv("Climbed", String.format(Locale.US, "%.0f m", t.gain)).first)
            c.addView(kv("Lowest · highest", String.format(Locale.US, "%.0f m · %.0f m", alts.minOrNull(), alts.maxOrNull())).first)
        }
        if (Kind.health(t.kind)) c.addView(kv("Energy (about)", String.format(Locale.US, "%.0f kcal", Health.kcal(t.dist))).first)
        c.addView(kv("Points", "${t.count}").first)
        b.addView(c)

        if (alts.size > 2) {
            val ec = card()
            ec.addView(label("Height profile", 15f, C.SUB, true))
            val step = maxOf(1, pts.size / 300)
            ec.addView(LineView(this).apply { values = pts.filterIndexed { i, _ -> i % step == 0 }.map { it.alt }.toDoubleArray(); color = C.GREEN },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(130)))
            b.addView(ec)
        }

        val a = card()
        a.addView(buttons(
            (if (t.shown) "Hide on map" else "Show on map") to { t.shown = !t.shown; Db.saveTracks(); refreshTracks(); trackDetail(t) },
            "Zoom to" to { zoomTo(geo) }))
        a.addView(buttons(
            "↗ Share GPX" to { shareFile(t.name + ".gpx", "application/gpx+xml", Files.gpx(emptyList(), listOf(t to pts))) },
            "💾 Save GPX" to { exportFile(t.name + ".gpx", "application/gpx+xml", Files.gpx(emptyList(), listOf(t to pts))) }).lin(t = dp(6)))
        a.addView(buttons(
            "✎ Rename" to {
                val f = field("Name", t.name)
                AlertDialog.Builder(this).setTitle("Rename track").setView(f.apply { setPadding(dp(16), dp(12), dp(16), dp(12)) })
                    .setPositiveButton("Save") { _, _ -> t.name = f.text.toString().trim().ifBlank { t.name }; Db.saveTracks(); trackDetail(t) }
                    .setNegativeButton("Cancel", null).show()
            },
            "🗑 Delete" to {
                AlertDialog.Builder(this).setTitle("Delete this track?")
                    .setPositiveButton("Delete") { _, _ -> Db.deleteTrack(t); refreshTracks(); showTab(MainActivity.T_TRACKS) }
                    .setNegativeButton("Cancel", null).show()
            }, textColor = C.RED).lin(t = dp(6)))
        b.addView(a)
    }
}

// ---------------------------------------------------------------- health
fun MainActivity.healthPanel(): Unit = panel("Health") { b ->
    if (!stepsAllowed() && hasStepSensor()) {
        val pc = card(0xFFFFF4E5.toInt())
        pc.addView(label("Count my steps", 17f, C.TEXT, true))
        pc.addView(label("Allow \"Physical activity\" so ${Brand.name} can read the phone's step counter. Nothing leaves your phone.", 14f, C.SUB).lin(t = dp(4)))
        pc.addView(button("Allow") { askSteps() }.lin(t = dp(8)))
        b.addView(pc)
    }
    val today = dayKey()
    val (steps, walked) = Health.day(today)
    val d = Health.distance(today)
    val goalM = Health.goalKm * 1000

    val c = card()
    val top = hbox()
    top.addView(RingView(this).apply {
        progress = (d / goalM).toFloat(); color = C.GREEN
        big = String.format(Locale.US, "%.1f", d / 1000); small = String.format(Locale.US, "of %.1f km", Health.goalKm)
    }, LinearLayout.LayoutParams(dp(150), dp(150)))
    val v = vbox().apply { setPadding(dp(16), 0, 0, 0) }
    v.addView(label("Today", 15f, C.SUB))
    v.addView(label(if (d >= goalM) "Goal reached 🎉" else distText(goalM - d) + " to go", 18f, if (d >= goalM) C.GREEN else C.TEXT, true))
    v.addView(label("👣 $steps steps", 16f).lin(t = dp(8)))
    v.addView(label("🥾 ${distText(walked)} in tracks", 16f))
    v.addView(label(String.format(Locale.US, "🔥 about %.0f kcal", Health.kcal(d)), 16f))
    top.addView(v.lin(0, WRAP, 1f))
    c.addView(top)
    if (!hasStepSensor()) c.addView(label("This phone has no step counter, so only recorded walks are counted.", 13f, C.SUB).lin(t = dp(6)))
    b.addView(c)

    // history
    val days = if (Store.int("hDays", 7) == 30) 30 else 7
    val hc = card()
    val chips = hbox()
    chips.addView(chip("7 days", days == 7) { Store.setInt("hDays", 7); healthPanel() })
    chips.addView(chip("30 days", days == 30) { Store.setInt("hDays", 30); healthPanel() })
    hc.addView(chips)
    val cal = Calendar.getInstance()
    val vals = DoubleArray(days); val labs = ArrayList<String>()
    val wk = arrayOf("S", "M", "T", "W", "T", "F", "S")
    for (i in days - 1 downTo 0) {
        val cc = cal.clone() as Calendar
        cc.add(Calendar.DAY_OF_YEAR, -i)
        vals[days - 1 - i] = Health.distance(dayKey(cc.timeInMillis)) / 1000
        labs.add(if (days == 7) wk[cc.get(Calendar.DAY_OF_WEEK) - 1] else { val dd = cc.get(Calendar.DAY_OF_MONTH); if (i % 5 == 0) "$dd" else "" })
    }
    hc.addView(BarsView(this).apply { values = vals; labels = labs; goal = Health.goalKm; color = C.GREEN },
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(150)).also { it.topMargin = dp(6) })
    val total = vals.sum()
    val active = vals.count { it > 0.05 }
    hc.addView(kv("Total", String.format(Locale.US, "%.1f km", total)).first)
    hc.addView(kv("Average a day", String.format(Locale.US, "%.1f km", total / days)).first)
    hc.addView(kv("Best day", String.format(Locale.US, "%.1f km", vals.maxOrNull() ?: 0.0)).first)
    hc.addView(kv("Goal reached", "${vals.count { it >= Health.goalKm }} of $days days").first)
    var streak = 0
    for (i in vals.indices.reversed()) { if (vals[i] >= Health.goalKm) streak++ else if (i != vals.size - 1) break }
    hc.addView(kv("Streak", "$streak days").first)
    if (active == 0) hc.addView(label("Walk with your phone in your pocket, or record a walk in Tracks.", 13f, C.SUB).lin(t = dp(4)))
    b.addView(hc)

    // settings
    val sc = card()
    sc.addView(label("MY SETTINGS", 13f, C.SUB, true))
    fun stepper(t: String, value: String, minus: () -> Unit, plus: () -> Unit) {
        val r = hbox().apply { setPadding(0, dp(4), 0, dp(4)) }
        r.addView(label(t, 16f).lin(0, WRAP, 1f))
        r.addView(label("－", 20f, C.ACCENT, true).apply { gravity = Gravity.CENTER; background = ripple(C.CARD2, 18f); setOnClickListener { minus(); healthPanel() } },
            LinearLayout.LayoutParams(dp(40), dp(40)))
        r.addView(label(value, 16f, C.TEXT, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(90), WRAP))
        r.addView(label("＋", 20f, C.ACCENT, true).apply { gravity = Gravity.CENTER; background = ripple(C.CARD2, 18f); setOnClickListener { plus(); healthPanel() } },
            LinearLayout.LayoutParams(dp(40), dp(40)))
        sc.addView(r)
    }
    stepper("Daily goal", String.format(Locale.US, "%.1f km", Health.goalKm),
        { Store.setInt("goal10", (Store.int("goal10", 30) - 5).coerceAtLeast(5)) }, { Store.setInt("goal10", (Store.int("goal10", 30) + 5).coerceAtMost(500)) })
    stepper("My weight", "${Health.weightKg} kg",
        { Store.setInt("weight", (Health.weightKg - 1).coerceAtLeast(25)) }, { Store.setInt("weight", (Health.weightKg + 1).coerceAtMost(200)) })
    stepper("Step length", "${Store.int("stride", 70)} cm",
        { Store.setInt("stride", (Store.int("stride", 70) - 1).coerceAtLeast(30)) }, { Store.setInt("stride", (Store.int("stride", 70) + 1).coerceAtMost(120)) })
    sc.addView(label("Step length is about 0.41 × your height (170 cm → 70 cm). Calories are a rough estimate. Steps are added up when ${Brand.name} is open or recording, so open it once a day.", 13f, C.SUB).lin(t = dp(6)))
    b.addView(sc)
}
