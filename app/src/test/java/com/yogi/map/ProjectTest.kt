package com.yogi.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Chainage/offset, GPS sea-level height, and the export files. */
class ProjectTest {
    private val nan = Double.NaN
    private val items = listOf(
        XF("P001", "BM", "Points", "Rock & <ridge>", 0, listOf(SPt(27.40, 86.68, 812.345, 2.1, 20)), 0L, color = 0xFFFF3B30.toInt()),
        XF("बिन्दु", "", "Points", "", 0, listOf(SPt(27.41, 86.69, nan, nan, 0)), 0L),
        XF("L001", "ROAD", "Lines", "", 1, listOf(SPt(27.40, 86.68, 800.0, nan, 0), SPt(27.41, 86.69, nan, nan, 0)), 0L),
        XF("A001", "", "Areas", "", 2, listOf(SPt(27.40, 86.68, nan, nan, 0), SPt(27.40, 86.69, nan, nan, 0), SPt(27.41, 86.69, nan, nan, 0)), 0L))

    @Test fun chainageAndOffset() {
        // a line going east: south of it is the right-hand side
        val line = listOf(doubleArrayOf(27.4, 86.68), doubleArrayOf(27.4, 86.69), doubleArrayOf(27.4, 86.70))
        val half = Geo.distance(27.4, 86.68, 27.4, 86.69)
        val south = Layout.locate(line, 27.3999, 86.69)!!
        assertEquals(half, south.chainage, 0.05)
        assertEquals(Geo.distance(27.4, 86.69, 27.3999, 86.69), south.offset, 0.05)
        assertEquals(half * 2, south.total, 0.05)
        assertTrue(Layout.locate(line, 27.4001, 86.685)!!.offset < 0)
        assertEquals(0.0, Layout.locate(line, 27.4, 86.67)!!.chainage, 0.001)   // before the start
        assertNull(Layout.locate(line.take(1), 27.4, 86.68))
    }

    @Test fun chainageText() {
        assertEquals("0+000.0", Layout.text(0.0)); assertEquals("1+234.5", Layout.text(1234.5)); assertEquals("1+000.0", Layout.text(999.97)); assertEquals("12+005.1", Layout.text(12005.1))
    }

    @Test fun seaLevelFromNmea() {
        val g = Fix.gga("\$GNGGA,061500.00,2724.0000,N,08640.8000,E,1,12,0.8,812.3,M,-36.5,M,,*5A")!!
        assertEquals(-36.5, g[0], 1e-9); assertEquals(27.4, g[1], 1e-9); assertEquals(86.68, g[2], 1e-9)
        assertNull(Fix.gga("\$GPGGA,061500.00,,,,,0,00,99.9,,,,,,*66"))           // no fix
        assertNull(Fix.gga("\$GPGGA,061500.00,2724.0,N,08640.8,E,1,12,0.8,775.8,M,0.0,M,,*5A"))   // phone gives no geoid
        assertNull(Fix.gga("\$GPRMC,1,2,3"))
    }

    @Test fun kmlReadsBack() {
        val d = Kml.open(Export.kml(items, "Site & co").toByteArray())
        assertNull(d.warning); assertEquals(4, d.items.size)
        val p = d.items.first { it.name == "P001" }
        assertEquals(27.40, p.lat[0], 1e-6); assertEquals(812.345, p.alt[0], 1e-3); assertEquals(0xFFFF3B30.toInt(), p.color)
        assertTrue(p.desc.contains("Rock & <ridge>") || p.desc.contains("Rock &"))
    }

    @Test fun dxfIsWellFormed() {
        val t = Export.dxf(items, Crs(45, false), 1.0)
        val lines = t.trimEnd('\n').split("\n")
        assertEquals(0, lines.size % 2)                                  // code/value pairs
        for (i in lines.indices step 2) lines[i].trim().toInt()
        assertTrue(t.all { it.code < 128 })                              // plain ASCII: old DXF readers need it
        assertTrue(t.contains("\\U+092C"))                              // Nepali names kept
        assertTrue(t.contains("812.35") || t.contains("812.34"))        // height written as text
        assertEquals("EOF", lines.last())
    }

    @Test fun pointsFile() {
        val rows = Export.pnezd(items, Crs(45, false)).trim().split("\n")
        assertEquals(2, rows.size)
        val c = rows[0].trim().split(",")
        val xy = Geo.utmXY(27.40, 86.68, 45, false)
        assertEquals("P001", c[0]); assertEquals(xy[1], c[1].toDouble(), 0.001); assertEquals(xy[0], c[2].toDouble(), 0.001); assertEquals(812.345, c[3].toDouble(), 0.001)
    }
}
