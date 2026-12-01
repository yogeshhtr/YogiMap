package com.yogi.map

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/**
 * NextGIS QuickMapServices catalogue (the same one the QGIS plugin uses), read through its public API.
 * Only tile (TMS/XYZ) layers in Web Mercator can be shown on this map.
 */
object Qms {
    private const val API = "https://qms.nextgis.com/api/v1/geoservices/"

    class Item(val id: Int, val name: String, val desc: String, val status: String)
    class Detail(val name: String, val url: String, val zMax: Int, val credit: String, val terms: String)

    fun search(q: String): List<Item> {
        val o = JSONObject(Net.get(API + "?type=tms&limit=60&search=" + URLEncoder.encode(q, "UTF-8")))
        val a: JSONArray = o.optJSONArray("results") ?: JSONArray()
        val out = ArrayList<Item>()
        for (i in 0 until a.length()) {
            val r = a.getJSONObject(i)
            if (r.optInt("epsg", 3857) != 3857 || r.optBoolean("is_draft")) continue
            out.add(Item(r.getInt("id"), r.optString("name"), r.optString("desc").trim(), r.optString("cumulative_status")))
        }
        // working layers first
        return out.sortedBy { when (it.status) { "works" -> 0; "problematic" -> 1; else -> 2 } }
    }

    fun detail(id: Int): Detail {
        val d = JSONObject(Net.get("$API$id/"))
        var url = d.getString("url").trim()
        // QGIS-style {switch:a,b,c} → first server; bottom-left origin → TMS {-y}
        url = url.replace(Regex("\\{switch:([^,}]+)[^}]*\\}")) { it.groupValues[1] }
        if (!d.optBoolean("y_origin_top", true)) url = url.replace("{y}", "{-y}")
        val credit = d.optString("copyright_text").ifBlank { d.optString("license_name") }.let { if (it == "null") "" else it }
        return Detail(d.optString("name"), url, d.optInt("z_max", 19).let { if (it <= 0) 19 else it }, credit,
            d.optString("terms_of_use_url").let { if (it == "null") "" else it })
    }

    /** Providers whose terms do not allow their tiles in other apps. */
    fun restricted(url: String): String? {
        val u = url.lowercase(Locale.US)
        return when {
            "google" in u -> "Google"
            "virtualearth" in u || "bing" in u -> "Microsoft Bing"
            "arcgisonline" in u || "arcgis.com" in u -> "Esri"
            "yandex" in u -> "Yandex"
            "here.com" in u -> "HERE"
            "mapbox" in u -> "Mapbox"
            else -> null
        }
    }
}

fun MainActivity.qmsPanel(initial: String = "") {
    setSheet(2)
    panel("QuickMapServices", sub = true) { b ->
        val f = field("Search layers, e.g. topo, satellite, Nepal, cycle", initial.ifBlank { Store.str("qmsLast") })
        f.imeOptions = EditorInfo.IME_ACTION_SEARCH
        val status = label("The NextGIS QuickMapServices catalogue — the same layers as the QGIS plugin. Tile layers only.", 14f, C.SUB)
        val res = vbox()
        var busy = false
        fun run() {
            val q = f.text.toString().trim()
            if (q.isEmpty() || busy) return
            Store.setStr("qmsLast", q)
            (getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(f.windowToken, 0)
            busy = true; status.text = "Searching…"; res.removeAllViews()
            bg {
                val list = try { Qms.search(q) } catch (_: Exception) { null }
                ui {
                    busy = false
                    if (list == null) { status.text = "Could not reach qms.nextgis.com (offline?)"; return@ui }
                    status.text = if (list.isEmpty()) "Nothing found for \"$q\"" else "${list.size} layers · ✓ = checked working · tap to add"
                    for (item in list) {
                        val mark = when (item.status) { "works" -> "✓ "; "problematic" -> "⚠ "; else -> "✕ " }
                        val row = vbox().apply {
                            background = ripple(C.CARD, 12f)
                            setPadding(dp(14), dp(10), dp(14), dp(10))
                            addView(label(mark + item.name, 17f, if (item.status == "works") C.TEXT else C.SUB, true))
                            if (item.desc.isNotBlank()) addView(label(item.desc, 13f, C.SUB).apply { maxLines = 2 })
                            setOnClickListener { addQms(item) }
                        }
                        res.addView(row.lin(l = dp(12), r = dp(12), b = dp(6)))
                    }
                }
            }
        }
        f.setOnEditorActionListener { _, _, _ -> run(); true }
        val r = hbox()
        r.addView(f.lin(0, WRAP, 1f))
        r.addView(button("Search") { run() }.lin(WRAP, WRAP, l = dp(8)))
        b.addView(r.lin(l = dp(12), r = dp(12), t = dp(4)))
        val quick = hbox()
        for (s in listOf("topo", "satellite", "OpenStreetMap", "cycle", "hiking", "relief", "Nepal", "India")) quick.addView(chip(s, false) { f.setText(s); run() })
        b.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; setPadding(dp(12), dp(6), dp(12), 0); addView(quick) })
        b.addView(status.lin(l = dp(16), r = dp(16), t = dp(6), b = dp(6)))
        b.addView(res)
        b.addView(label("Catalogue © NextGIS (qms.nextgis.com). Each layer belongs to its provider; check its terms.", 12f, C.SUB).lin(l = dp(16), r = dp(16), t = dp(8)))
        if (f.text.isNotBlank()) run()
    }
}

private fun MainActivity.addQms(item: Qms.Item) {
    toast("Getting ${item.name}…")
    bg {
        val d = try { Qms.detail(item.id) } catch (_: Exception) { null }
        ui {
            if (d == null || !(d.url.contains("{z}") || d.url.contains("{q}"))) { toast("This layer cannot be shown here (not an XYZ/TMS tile layer)"); return@ui }
            fun doAdd() {
                if (Custom.add(d.name, d.url, d.zMax, d.credit)) {
                    applyStyle(Styles.all.indexOfFirst { it.title == d.name })
                    toast("Added to My layers: ${d.name}")
                    layersPanel()
                } else toast("This layer's address is not supported")
            }
            val who = Qms.restricted(d.url)
            val msg = StringBuilder()
            if (who != null) msg.append("⚠ $who does not allow its map tiles to be used in other apps. If you add it, that is your own responsibility, and it may stop working at any time.\n\n")
            if (item.status != "works") msg.append("NextGIS's last check says this layer is not working well.\n\n")
            if (d.credit.isNotBlank()) msg.append("Credit: ").append(d.credit).append("\n")
            msg.append("Max zoom: ").append(d.zMax)
            val dlg = AlertDialog.Builder(this).setTitle(d.name).setMessage(msg.toString())
                .setPositiveButton(if (who != null) "Add anyway" else "Add") { _, _ -> doAdd() }
                .setNegativeButton("Cancel", null)
            if (d.terms.startsWith("http")) dlg.setNeutralButton("Terms") { _, _ ->
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(d.terms))) } catch (_: Exception) {}
            }
            dlg.show()
        }
    }
}
