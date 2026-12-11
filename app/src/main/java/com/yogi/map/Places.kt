package com.yogi.map

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.io.File
import java.util.Locale

/** Small helpers for point photos: kept at most 1600 px to save space. */
object Photos {
    /** A feature's photos, stored as "a.jpg|b.jpg". */
    fun names(s: String): List<String> = s.split('|').filter { it.isNotBlank() }

    fun shrink(f: File) {
        try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            if (o.outWidth <= 0) return
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= 1600) sample *= 2
            if (sample == 1 && f.length() < 900_000) return
            val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            bmp.recycle()
        } catch (_: Throwable) {}
    }

    fun thumb(f: File, maxPx: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxPx) sample *= 2
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (_: Throwable) { null }

    fun show(a: MainActivity, parent: LinearLayout, name: String) {
        val f = Db.photoFile(name)
        if (!f.exists()) return
        val iv = ImageView(a).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(C.CARD2, a.dpf(14f))
            clipToOutline = true
        }
        parent.addView(iv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, a.dp(200)).also { it.setMargins(a.dp(12), a.dp(5), a.dp(12), a.dp(5)) })
        bg { val b = thumb(f, 900); ui { if (b != null) iv.setImageBitmap(b) } }
        iv.setOnClickListener {
            try {
                val uri = androidx.core.content.FileProvider.getUriForFile(a, "com.yogi.map.files", f)
                a.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, "image/jpeg")
                    .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (_: Exception) {}
        }
    }
}

// ---------------------------------------------------------------- places list
fun MainActivity.placesPanel(): Unit = panel("My places") { b ->
    val top = card()
    top.addView(buttons(
        "＋ Save my location" to {
            val l = loc
            if (l == null) toast(if (hasLoc()) "Waiting for GPS…" else "Allow location first")
            else editPoint(null, l.latitude, l.longitude, if (l.hasAltitude()) l.altitude else Double.NaN)
        },
        "＋ Map centre" to { val c = map.mapCenter; editPoint(null, c.latitude, c.longitude, Double.NaN) }, color = C.ACCENT, textColor = 0xFFFFFFFF.toInt()))
    top.addView(buttons("📥 Import" to { importFile() }, "📤 Export" to { exportAll() }).lin(t = dp(6)))
    b.addView(top)

    if (Db.points.isEmpty()) {
        b.addView(label("No places yet.\n\nSave where you are, or long-press any spot on the map and tap ⭐ Save. Add a name, a note, a colour and a photo — like a survey notebook.", 16f, C.SUB).lin(l = dp(18), r = dp(18), t = dp(10)))
        return@panel
    }

    val sort = Store.int("ptSort", 0)
    val filt = Store.int("ptCat", -1)
    val chips = hbox()
    listOf("Nearest", "Newest", "A–Z").forEachIndexed { i, s -> chips.addView(chip(s, i == sort) { Store.setInt("ptSort", i); placesPanel() }) }
    chips.addView(chip("All", filt < 0) { Store.setInt("ptCat", -1); placesPanel() })
    for (i in Cat.colors.indices) if (Db.points.any { it.cat == i })
        chips.addView(chip("● " + Cat.name(i), filt == i) { Store.setInt("ptCat", i); placesPanel() }.apply { if (filt != i) setTextColor(Cat.color(i)) })
    b.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; setPadding(dp(12), dp(4), dp(12), 0); addView(chips) })

    val l = loc
    var list = Db.points.filter { filt < 0 || it.cat == filt }
    list = when (sort) {
        0 -> if (l != null) list.sortedBy { Geo.distance(l.latitude, l.longitude, it.lat, it.lon) } else list.sortedByDescending { it.time }
        1 -> list.sortedByDescending { it.time }
        else -> list.sortedBy { it.name.lowercase(Locale.getDefault()) }
    }
    for (p in list.take(300)) {
        val row = hbox().apply {
            background = ripple(C.CARD, 12f)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            addView(View(this@placesPanel).apply { background = rounded(Cat.color(p.cat), dpf(8f)) }, LinearLayout.LayoutParams(dp(16), dp(16)).also { it.rightMargin = dp(12) })
            val v = vbox()
            v.addView(label((if (p.photo.isNotBlank()) "📷 " else "") + p.name, 17f, C.TEXT, true))
            val sub = ArrayList<String>()
            if (l != null) sub.add(distText(Geo.distance(l.latitude, l.longitude, p.lat, p.lon)))
            if (p.note.isNotBlank()) sub.add(p.note.replace('\n', ' '))
            v.addView(label(sub.joinToString(" · ").ifBlank { Geo.dec(p.lat, p.lon) }, 14f, C.SUB).apply { maxLines = 2 })
            addView(v.lin(0, WRAP, 1f))
            setOnClickListener { goTo(p.lat, p.lon); showPoint(p.lat, p.lon, p.name, p) }
        }
        b.addView(row.lin(l = dp(12), r = dp(12), b = dp(6)))
    }
}

// ---------------------------------------------------------------- add / edit a place
fun MainActivity.editPoint(existing: Pt?, lat: Double, lon: Double, alt: Double) {
    val id = existing?.id ?: Db.newId()
    var cat = existing?.cat ?: Store.int("lastCat", 0)
    var photo = existing?.photo ?: ""
    val col = vbox().apply { setPadding(dp(18), dp(8), dp(18), dp(8)) }
    val name = field("Name", existing?.name ?: "")
    val note = field("Note (what is here, survey data…)", existing?.note ?: "", multi = true)
    val la = field("Latitude", String.format(Locale.US, "%.6f", lat))
    val lo = field("Longitude", String.format(Locale.US, "%.6f", lon))
    val num = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
    la.inputType = num; lo.inputType = num
    col.addView(name)
    col.addView(note.lin(t = dp(8)))
    col.addView(label("Colour", 14f, C.SUB).lin(t = dp(10)))
    val cats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    fun drawCats() {
        cats.removeAllViews()
        for (i in Cat.colors.indices) {
            cats.addView(label(if (i == cat) "✓" else "", 16f, 0xFFFFFFFF.toInt(), true).apply {
                gravity = Gravity.CENTER
                background = rounded(Cat.color(i), dpf(17f), if (i == cat) dp(3) else 0, C.TEXT)
                setOnClickListener { cat = i; drawCats() }
            }, LinearLayout.LayoutParams(dp(34), dp(34)).also { it.rightMargin = dp(6) })
        }
    }
    drawCats()
    col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(cats) }.lin(t = dp(4)))
    col.addView(label("Photo", 14f, C.SUB).lin(t = dp(10)))
    val thumb = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; visibility = View.GONE }
    col.addView(thumb, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(150)))
    fun showThumb() {
        if (photo.isBlank()) { thumb.visibility = View.GONE; return }
        thumb.visibility = View.VISIBLE
        val f = Db.photoFile(photo)
        bg { val bm = Photos.thumb(f, 600); ui { thumb.setImageBitmap(bm) } }
    }
    showThumb()
    val newPhoto: (String) -> Unit = { n ->
        if (photo.isNotBlank() && photo != existing?.photo) Db.photoFile(photo).delete()
        photo = n; showThumb()
    }
    col.addView(buttons("📷 Camera" to { takePhoto(id, newPhoto) }, "🖼 Gallery" to { pickPhoto(id, newPhoto) },
        "✕" to { photo = ""; showThumb() }).lin(t = dp(6)))
    col.addView(label("Position", 14f, C.SUB).lin(t = dp(10)))
    col.addView(la.lin(t = dp(4))); col.addView(lo.lin(t = dp(6)))
    if (!alt.isNaN()) col.addView(label(String.format(Locale.US, "GPS height %.0f m", alt), 14f, C.SUB).lin(t = dp(4)))

    AlertDialog.Builder(this)
        .setTitle(if (existing == null) "Save place" else "Edit place")
        .setView(ScrollView(this).apply { addView(col) })
        .setPositiveButton("Save") { _, _ ->
            val a = la.text.toString().replace(',', '.').toDoubleOrNull() ?: lat
            val o = lo.text.toString().replace(',', '.').toDoubleOrNull() ?: lon
            val nm = name.text.toString().trim().ifBlank { "Place " + (Db.points.size + 1) }
            Store.setInt("lastCat", cat)
            val p = existing ?: Pt(id, nm, "", cat, a, o, alt, System.currentTimeMillis()).also { Db.points.add(it) }
            if (existing != null && existing.photo.isNotBlank() && existing.photo != photo) Db.photoFile(existing.photo).delete()
            p.name = nm; p.note = note.text.toString().trim(); p.cat = cat; p.lat = a.coerceIn(-90.0, 90.0); p.lon = o.coerceIn(-180.0, 180.0); p.photo = photo
            Db.savePoints()
            setTemp("pin", null)
            refreshPoints()
            toast("Saved")
            showPoint(p.lat, p.lon, p.name, p)
        }
        .setNegativeButton("Cancel") { _, _ -> if (photo.isNotBlank() && photo != existing?.photo) Db.photoFile(photo).delete() }
        .show()
}
