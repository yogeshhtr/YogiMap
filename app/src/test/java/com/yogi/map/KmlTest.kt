package com.yogi.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** KML / KMZ reading, with the kinds of files that failed before. */
class KmlTest {
    // like a CAD export: KML 2.0, one polyline cut into pieces, a point with a stray 0,0
    private val cad = """<?xml version="1.0" encoding="UTF-8"?>
<kml xmlns="http://earth.google.com/kml/2.0"><Document><name>Job</name>
<LookAt><longitude>86.7</longitude><latitude>27.3</latitude><range>inf</range></LookAt>
<Folder><name>Model</name><Folder><name>Polyline</name><Placemark><name>P:0</name>
<Style><LineStyle><color>ff0000fe</color><width>1</width></LineStyle></Style><MultiGeometry>
<LineString><altitudeMode>clampedToGround</altitudeMode><coordinates>
 86.1,27.1,-0.000  86.2,27.2,-0.000
</coordinates></LineString>
<LineString><coordinates>86.2000000000001,27.2000000000001,0 86.3,27.3,0</coordinates></LineString>
<LineString><coordinates>86.5,27.5,0 86.6,27.6,0</coordinates></LineString>
</MultiGeometry></Placemark></Folder>
<Folder><name>Point</name><Placemark><name>BM1</name><Style><IconStyle><Icon><href/></Icon></IconStyle></Style>
<Point><coordinates>86.4,27.4,762.5 0.0,0.0,0.0</coordinates></Point></Placemark></Folder>
</Folder></Document></kml>"""

    private fun check(d: KDoc) {
        val lines = d.items.filter { it.type == 1 }
        assertEquals(2, lines.size)                         // first two pieces joined, third separate
        assertEquals(3, lines[0].lat.size)
        assertEquals(0xFFFE0000.toInt(), lines[0].color)    // aabbggrr → red
        assertEquals("Polyline", lines[0].folder)
        val p = d.items.single { it.type == 0 }
        assertEquals("BM1", p.name)
        assertEquals(27.4, p.lat[0], 1e-9); assertEquals(86.4, p.lon[0], 1e-9); assertEquals(762.5, p.alt[0], 1e-9)
    }

    @Test fun plainKml() = check(Kml.open(cad.toByteArray()))

    @Test fun kmlWithByteOrderMark() {
        val b = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + cad.replace("\n", "\r\n").toByteArray()
        assertTrue(Kml.looksKml(b)); check(Kml.open(b))
    }

    @Test fun utf16() {
        val b = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + cad.replace("UTF-8", "UTF-16").toByteArray(Charsets.UTF_16LE)
        assertTrue(Kml.looksKml(b)); check(Kml.open(b))
    }

    private fun zip(vararg e: Pair<String, ByteArray>): ByteArray {
        val o = ByteArrayOutputStream()
        ZipOutputStream(o).use { z -> for ((n, b) in e) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return o.toByteArray()
    }

    @Test fun kmz() {
        val b = zip("doc.kml" to cad.toByteArray())
        assertTrue(Kml.isZip(b)); check(Kml.open(b)); check(Kml.open(Kml.kmz(cad)))
    }

    @Test fun kmzWithPicture() {
        val k = """<kml><GroundOverlay><name>Plan</name><Icon><href>files/a.png</href></Icon><LatLonBox><north>28</north><south>27</south><east>87</east><west>86</west><rotation>5</rotation></LatLonBox></GroundOverlay></kml>"""
        val d = Kml.open(zip("doc.kml" to k.toByteArray(), "files/a.png" to byteArrayOf(1, 2)))
        assertEquals(1, d.images.size); assertEquals(5.0, d.images[0].rotation, 0.0); assertNotNull(d.picture(d.images[0].href))
    }

    @Test fun zipWithoutKml() {
        try { Kml.open(zip("a.txt" to byteArrayOf(1))); fail() } catch (e: IOException) { assertTrue(e.message!!.contains("no KML")) }
    }

    @Test fun polygonHoleStyleMapAndUndeclaredPrefix() {
        val k = """<kml><Document><StyleMap id="m"><Pair><key>normal</key><styleUrl>#n</styleUrl></Pair><Pair><key>highlight</key><styleUrl>#h</styleUrl></Pair></StyleMap>
<Style id="n"><LineStyle><color>ff00ff00</color></LineStyle></Style><Style id="h"><LineStyle><color>ffffffff</color></LineStyle></Style>
<Placemark><name>A &amp; B & C</name><description><![CDATA[<b>Bold</b><br>two&nbsp;x]]></description><styleUrl>#m</styleUrl><gx:balloon>1</gx:balloon>
<Polygon><outerBoundaryIs><LinearRing><coordinates>86,27 86.1,27 86.1,27.1 86,27</coordinates></LinearRing></outerBoundaryIs>
<innerBoundaryIs><LinearRing><coordinates>86.05,27.01 86.06,27.01 86.06,27.02 86.05,27.01</coordinates></LinearRing></innerBoundaryIs></Polygon></Placemark></Document></kml>"""
        val i = Kml.open(k.toByteArray()).items.single()
        assertEquals(2, i.type); assertEquals(4, i.lat.size); assertEquals("A & B & C", i.name); assertEquals(0xFF00FF00.toInt(), i.color)
    }

    @Test fun gxTrack() {
        val k = """<kml xmlns:gx="http://www.google.com/kml/ext/2.2"><Placemark><gx:Track><when>2020-01-01T00:00:00Z</when><gx:coord>86.1 27.1 100</gx:coord><gx:coord>86.2 27.2 110</gx:coord></gx:Track></Placemark></kml>"""
        val i = Kml.open(k.toByteArray()).items.single()
        assertEquals(1, i.type); assertEquals(27.2, i.lat[1], 1e-9)
    }

    @Test fun cutOffFileKeepsWhatIsComplete() {
        val d = Kml.open(cad.substring(0, cad.indexOf("<Folder><name>Point")).toByteArray())
        assertEquals(2, d.items.size); assertNotNull(d.warning)
    }

    @Test fun utmCoordinatesExplained() {
        val k = """<kml><Placemark><Point><coordinates>334769,3067000,0</coordinates></Point></Placemark></kml>"""
        try { Kml.open(k.toByteArray()); fail() } catch (e: IOException) { assertTrue(e.message!!.contains("WGS84")) }
    }
}
