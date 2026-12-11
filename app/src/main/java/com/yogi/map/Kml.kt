package com.yogi.map

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.StringReader
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.SAXParserFactory

/** One shape from a KML file: point (0), line (1) or area (2). color is ARGB, or null when the file gives none. */
class KItem(
    val name: String, val desc: String, val folder: String, val type: Int,
    val lat: DoubleArray, val lon: DoubleArray, val alt: DoubleArray, val color: Int?
) {
    val north = lat.maxOrNull() ?: 0.0
    val south = lat.minOrNull() ?: 0.0
    val east = lon.maxOrNull() ?: 0.0
    val west = lon.minOrNull() ?: 0.0
}

/** A picture laid on the ground (GroundOverlay). */
class KImage(val name: String, val href: String, val north: Double, val south: Double, val east: Double, val west: Double, val rotation: Double)

class KDoc(val items: List<KItem>, val images: List<KImage>, val links: Int, val warning: String?, val files: Map<String, ByteArray>) {
    fun picture(href: String): ByteArray? {
        val h = href.replace('\\', '/').removePrefix("./")
        return files[h] ?: files.entries.firstOrNull { it.key.endsWith("/$h", true) || it.key.equals(h, true) }?.value
    }
}

/**
 * KML and KMZ reader. Plain Java only (no Android classes), so it is tested on the build server.
 * Forgiving on purpose: byte-order marks, old KML 2.0, undeclared prefixes, stray "&" and cut-off files still open.
 */
object Kml {
    private const val MAX_BYTES = 120L * 1024 * 1024

    fun isZip(b: ByteArray) = b.size > 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte() && b[2].toInt() in intArrayOf(3, 5)

    fun looksKml(b: ByteArray): Boolean {
        val head = decode(b.copyOf(minOf(b.size, 8192))).lowercase(Locale.US)
        return "<kml" in head || "<placemark" in head || ":kml" in head
    }

    /** Text of a file whatever its encoding, without the invisible byte-order mark. */
    fun decode(b: ByteArray): String {
        fun at(i: Int) = if (i < b.size) b[i].toInt() and 0xFF else -1
        val s = when {
            at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF -> String(b, 3, b.size - 3, Charsets.UTF_8)
            at(0) == 0xFF && at(1) == 0xFE -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
            at(0) == 0xFE && at(1) == 0xFF -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
            else -> {
                val head = String(b, 0, minOf(b.size, 200), Charsets.ISO_8859_1)
                val enc = Regex("<\\?xml[^>]*encoding\\s*=\\s*[\"']([^\"']+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)
                val cs = try {
                    if (enc == null || enc.startsWith("utf-16", true)) Charsets.UTF_8 else Charset.forName(enc)
                } catch (_: Exception) { Charsets.UTF_8 }
                String(b, cs)
            }
        }
        return s.trimStart('\uFEFF')
    }

    /** Opens a KML or KMZ file. Throws IOException with a message for the person when nothing can be shown. */
    fun open(bytes: ByteArray): KDoc {
        if (!isZip(bytes)) return finish(listOf(decode(bytes)), emptyMap())
        val kmls = ArrayList<Pair<String, String>>()
        val files = HashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory) continue
                val n = e.name.replace('\\', '/')
                val ext = n.substringAfterLast('.', "").lowercase(Locale.US)
                if (ext != "kml" && ext !in setOf("png", "jpg", "jpeg", "gif", "webp")) continue
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16384)
                while (true) {
                    val r = z.read(buf)
                    if (r < 0) break
                    total += r
                    if (total > MAX_BYTES) throw IOException("This KMZ is too big for a phone (over 120 MB unpacked)")
                    out.write(buf, 0, r)
                }
                if (ext == "kml") kmls.add(n to decode(out.toByteArray())) else files[n] = out.toByteArray()
            }
        }
        if (kmls.isEmpty()) throw IOException("There is no KML inside this zip file")
        // doc.kml first, as Google Earth does
        return finish(kmls.sortedBy { if (it.first.equals("doc.kml", true)) 0 else 1 }.map { it.second }, files)
    }

    private fun finish(texts: List<String>, files: Map<String, ByteArray>): KDoc {
        val h = Reader()
        var warning: String? = null
        for (t in texts) {
            try { h.read(t) } catch (e: SAXException) {
                warning = "Part of the file is damaged and could not be read"
                h.abandon()
            }
        }
        val items = h.items()
        if (items.isEmpty() && h.images.isEmpty()) throw IOException(when {
            h.badCoords > 0 -> "The coordinates are not latitude/longitude. Export the KML in WGS84."
            h.links > 0 -> "This file only links to data on the internet (a network link). Open it in Google Earth and save it as KMZ."
            warning != null -> "The file is damaged and could not be read"
            else -> "The file opened, but it has no points, lines or areas in it"
        })
        return KDoc(items, h.images, h.links, warning, files)
    }

    /** Wraps KML text as a KMZ (a zip with doc.kml inside). */
    fun kmz(kml: String): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z -> z.putNextEntry(ZipEntry("doc.kml")); z.write(kml.toByteArray()); z.closeEntry() }
        return bos.toByteArray()
    }

    /** KML colours are aabbggrr; Android's are aarrggbb. */
    fun color(s: String): Int? {
        val v = s.trim().removePrefix("#")
        if (v.length != 8) return null
        val n = v.toLongOrNull(16) ?: return null
        return ((n and 0xFF00FF00L) or ((n and 0xFF) shl 16) or ((n shr 16) and 0xFF)).toInt()
    }

    private class Sty { var line: Int? = null; var poly: Int? = null; var icon: Int? = null; var to: String? = null }
    private class Raw(val name: String, val desc: String, val folder: String, val type: Int, val pts: List<DoubleArray>, val sty: Sty?, val url: String)

    private class Reader : DefaultHandler() {
        private val raws = ArrayList<Raw>()
        val images = ArrayList<KImage>()
        var links = 0
        var badCoords = 0
        private val styles = HashMap<String, Sty>()
        private val stack = ArrayList<String>()
        private val folders = ArrayList<String>()
        private val text = StringBuilder()

        private var inPm = false
        private var pmName = ""; private var pmDesc = ""; private var pmUrl = ""
        private var pmStyle: Sty? = null
        private val geoms = ArrayList<Pair<Int, List<DoubleArray>>>()
        private var inner = false
        private var curStyle: Sty? = null; private var curStyleId = ""
        private var mapNormal = false
        private val track = ArrayList<DoubleArray>()
        private var inGo = false
        private var goName = ""; private var goHref = ""
        private val box = HashMap<String, Double>()

        fun read(source: String) {
            var s = source
            val lt = s.indexOf('<')
            if (lt < 0) return
            s = s.substring(lt)
                .replace(Regex("<!DOCTYPE[^>\\[]*(\\[[^\\]]*\\])?\\s*>"), "")
                .replace(Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]"), " ")
                .replace(Regex("<(/?)[A-Za-z_][\\w.-]*:"), "<$1")
                .replace(Regex("&(?!(amp|lt|gt|quot|apos|#\\d+|#[xX][0-9a-fA-F]+);)"), "&amp;")
            val f = SAXParserFactory.newInstance()
            f.isNamespaceAware = false
            f.newSAXParser().parse(InputSource(StringReader(s)), this)
        }

        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))
        override fun fatalError(e: org.xml.sax.SAXParseException) { throw e }

        /** After a broken file: keep what was complete and be ready for the next one. */
        fun abandon() { stack.clear(); folders.clear(); inPm = false; inGo = false; inner = false; curStyle = null; geoms.clear(); track.clear() }

        private fun tag(localName: String?, qName: String?) = (if (qName.isNullOrEmpty()) localName ?: "" else qName).substringAfter(':').lowercase(Locale.US)

        override fun startElement(uri: String?, localName: String?, qName: String?, a: Attributes) {
            val t = tag(localName, qName)
            stack.add(t)
            text.setLength(0)
            when (t) {
                "folder", "document" -> folders.add("")
                "placemark" -> { inPm = true; pmName = ""; pmDesc = ""; pmUrl = ""; pmStyle = null; geoms.clear() }
                "style" -> { curStyle = Sty(); curStyleId = a.getValue("id") ?: "" }
                "stylemap" -> { curStyle = Sty(); curStyleId = a.getValue("id") ?: ""; mapNormal = false }
                "innerboundaryis" -> inner = true
                "track" -> track.clear()
                "groundoverlay" -> { inGo = true; goName = ""; goHref = ""; box.clear() }
                "networklink" -> links++
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) { text.append(ch, start, length) }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val t = tag(localName, qName)
            val v = text.toString().trim()
            val parent = stack.getOrNull(stack.size - 2) ?: ""
            when (t) {
                "name" -> when (parent) {
                    "placemark" -> pmName = v
                    "groundoverlay" -> goName = v
                    "folder", "document" -> if (folders.isNotEmpty()) folders[folders.size - 1] = v
                }
                "description" -> if (parent == "placemark") pmDesc = clean(v)
                "styleurl" -> if (parent == "placemark") pmUrl = v.substringAfterLast('#') else if (parent == "pair" && mapNormal) curStyle?.to = v.substringAfterLast('#')
                "key" -> if (parent == "pair") mapNormal = v == "normal"
                "color" -> { val c = color(v); when (parent) { "linestyle" -> curStyle?.line = c; "polystyle" -> curStyle?.poly = c; "iconstyle" -> curStyle?.icon = c } }
                "style", "stylemap" -> {
                    val st = curStyle
                    if (st != null) { if (inPm) pmStyle = st else if (curStyleId.isNotEmpty() && parent != "pair") styles[curStyleId] = st }
                    if (parent != "pair") curStyle = null
                }
                "innerboundaryis" -> inner = false
                "coordinates" -> if (inPm && !inner) coords(v).let { c ->
                    if (c.isNotEmpty()) when {
                        parent == "point" -> geoms.add(0 to c.take(1))
                        "polygon" in stack -> geoms.add(2 to c)
                        else -> geoms.add(1 to c)
                    }
                }
                "coord" -> if (parent == "track") {
                    val p = v.split(Regex("\\s+")).map { it.toDoubleOrNull() }
                    val lo = p.getOrNull(0); val la = p.getOrNull(1)
                    if (lo != null && la != null) ok(la, lo, p.getOrNull(2))?.let { track.add(it) }
                }
                "track" -> if (inPm && track.isNotEmpty()) { geoms.add(1 to ArrayList(track)); track.clear() }
                "placemark" -> {
                    val folder = folders.lastOrNull { it.isNotBlank() } ?: ""
                    for ((type, pts) in join(geoms)) raws.add(Raw(pmName, pmDesc, folder, type, pts, pmStyle, pmUrl))
                    inPm = false
                }
                "folder", "document" -> if (folders.isNotEmpty()) folders.removeAt(folders.size - 1)
                "href" -> if (inGo && parent == "icon") goHref = v
                "north", "south", "east", "west", "rotation" -> if (inGo && parent == "latlonbox") v.toDoubleOrNull()?.let { box[t] = it }
                "groundoverlay" -> {
                    inGo = false
                    val n = box["north"]; val s = box["south"]; val e = box["east"]; val w = box["west"]
                    if (n != null && s != null && e != null && w != null && goHref.isNotBlank())
                        images.add(KImage(goName, goHref, n, s, e, w, box["rotation"] ?: 0.0))
                }
            }
            text.setLength(0)
            if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
        }

        private fun ok(la: Double, lo: Double, al: Double?): DoubleArray? {
            if (la.isNaN() || lo.isNaN() || la < -90 || la > 90 || lo < -180 || lo > 180) { badCoords++; return null }
            return doubleArrayOf(la, lo, al ?: Double.NaN)
        }

        private fun coords(s: String): List<DoubleArray> {
            val out = ArrayList<DoubleArray>()
            for (tup in s.replace(Regex("\\s*,\\s*"), ",").split(Regex("\\s+"))) {
                val p = tup.split(',')
                val lo = p.getOrNull(0)?.toDoubleOrNull() ?: continue
                val la = p.getOrNull(1)?.toDoubleOrNull() ?: continue
                ok(la, lo, p.getOrNull(2)?.toDoubleOrNull())?.let { out.add(it) }
            }
            // some CAD exporters add a stray 0,0 corner: drop it when the rest is elsewhere
            val real = out.filter { Math.abs(it[0]) > 1e-9 || Math.abs(it[1]) > 1e-9 }
            return if (real.isNotEmpty()) real else out
        }

        private fun same(a: DoubleArray, b: DoubleArray) = Math.abs(a[0] - b[0]) < 1e-8 && Math.abs(a[1] - b[1]) < 1e-8

        /** CAD exports cut one polyline into many 2-point pieces: join pieces that touch end to start (within 1 mm). */
        private fun join(g: List<Pair<Int, List<DoubleArray>>>): List<Pair<Int, List<DoubleArray>>> {
            val out = ArrayList<Pair<Int, List<DoubleArray>>>()
            var run: ArrayList<DoubleArray>? = null
            fun flush() { run?.let { if (it.size > 1) out.add(1 to it) }; run = null }
            for ((type, pts) in g) {
                if (type != 1) { flush(); if (type == 0 || pts.size > 2) out.add(type to pts); continue }
                val r = run
                if (r != null && same(r.last(), pts.first())) r.addAll(pts.drop(1))
                else { flush(); run = ArrayList(pts) }
            }
            flush()
            return out
        }

        private fun clean(s: String) = s.replace(Regex("<(br|/p|/tr|/div)[^>]*>", RegexOption.IGNORE_CASE), "\n").replace(Regex("<[^>]*>"), " ")
            .replace("&nbsp;", " ").replace("&amp;", "&").replace(Regex("[ \\t]+"), " ").replace(Regex("\\s*\\n\\s*"), "\n").trim().take(2000)

        fun items(): List<KItem> = raws.map { r ->
            var st = r.sty ?: styles[r.url]
            var hops = 0
            while (st?.to != null && hops++ < 5) st = styles[st.to!!]
            val c = when (r.type) { 0 -> st?.icon; 2 -> st?.line ?: st?.poly; else -> st?.line }
            KItem(r.name, r.desc, r.folder, r.type, DoubleArray(r.pts.size) { r.pts[it][0] }, DoubleArray(r.pts.size) { r.pts[it][1] }, DoubleArray(r.pts.size) { r.pts[it][2] }, c)
        }
    }
}
