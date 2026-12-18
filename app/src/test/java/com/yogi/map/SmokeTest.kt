package com.yogi.map

import android.Manifest
import android.app.AlertDialog
import android.app.Application
import android.location.Location
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.util.zip.ZipInputStream

/** Opens every screen of the app and does a small site visit, on an old and a new Android. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 34])
class SmokeTest {
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1200))
    private fun press(which: Int) { (ShadowAlertDialog.getLatestAlertDialog() as AlertDialog).getButton(which).performClick(); idle() }

    @Test fun siteVisit() {
        val app = RuntimeEnvironment.getApplication() as Application
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = c.get()
        idle()
        fun gps() = a.onLocationChanged(Location("gps").apply { latitude = 27.42; longitude = 86.69; altitude = 1500.0; accuracy = 4f; time = System.currentTimeMillis() })
        gps(); idle()
        for (t in 0..MainActivity.T_SETTINGS) { a.showTab(t); idle() }
        for (f in listOf<() -> Unit>({ a.layersPanel() }, { a.projectsPanel() }, { a.converterPanel() }, { a.unitsPanel() }, { a.gotoPanel() }, { a.cogoPanel() },
            { a.measurePanel() }, { a.crosshairPoint() }, { a.layersEditPanel() }, { a.losPanel() }, { a.catchmentPanel(27.42, 86.69) }, { a.sunPanel(27.42, 86.69) }, { a.showPoint(27.42, 86.69, "x") })) { f(); idle() }

        // a project with one GPS point, one line and one area
        Projects.add("Test site"); a.showTab(MainActivity.T_SURVEY); idle()
        a.quickPoint(); idle()
        repeat(6) { gps() }
        idle()
        // cancelling must leave a working screen, and saving must store the point
        a.attributesDialog(null, 0, arrayListOf(SPt(27.42, 86.69, 1500.0, 2.0, 5))); idle(); press(AlertDialog.BUTTON_NEGATIVE)
        assertEquals(0, Survey.features.size)
        a.attributesDialog(null, 0, arrayListOf(SPt(27.42, 86.69, 1500.0, 2.0, 5))); idle(); press(AlertDialog.BUTTON_POSITIVE)
        assertEquals(1, Survey.features.size)
        for (type in 1..2) {
            a.capturePanel(type); idle()
            a.captureTap!!(org.osmdroid.util.GeoPoint(27.42, 86.69)); a.captureTap!!(org.osmdroid.util.GeoPoint(27.43, 86.69))
            a.showTab(MainActivity.T_GPS); idle()                // leaving keeps the unfinished line
            a.capturePanel(type); idle()
            assertEquals(2, a.surveyOverlay.draft!!.pts.size)
            a.captureTap!!(org.osmdroid.util.GeoPoint(27.43, 86.70)); idle()
            a.attributesDialog(null, type, ArrayList(a.surveyOverlay.draft!!.pts)); idle(); press(AlertDialog.BUTTON_POSITIVE)
        }
        assertEquals(3, Survey.features.size)
        for (f in Survey.features.toList()) { a.featurePanel(f); idle() }
        val line = Survey.features.first { it.type == 1 }
        a.layoutPanel(line.name, line.pts.map { doubleArrayOf(it.lat, it.lon) }); idle()
        a.exportDialog(); idle(); press(AlertDialog.BUTTON_NEGATIVE)

        // files on a point, and the ZIP that holds them
        val p = Survey.features.first { it.type == 0 }
        Db.photoFile("x.mp4").writeBytes(ByteArray(2000)); Db.photoFile("x.jpg").writeBytes(ByteArray(1000)); Db.photoFile("x.m4a").writeBytes(ByteArray(500))
        p.photo = "x.jpg|x.mp4|x.m4a"; Survey.save()
        a.featurePanel(p); idle()
        val out = ByteArrayOutputStream()
        Export.everything(Export.collect(true, false, false), "Test site", Crs(45, false), 1.0, a.cacheDir, out)
        val names = HashSet<String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { z -> while (true) names.add((z.nextEntry ?: break).name) }
        for (n in listOf("OPEN-ME.html", "project.kml", "project.kmz", "project.dxf", "media/P001-1.jpg", "media/P001-2.mp4", "media/P001-3.m4a")) assertTrue("$n missing in $names", n in names)

        // the project is still there after closing and opening it again
        val mine = Projects.current()
        Projects.open(Projects.list.first()); assertEquals(0, Survey.features.size)
        Projects.open(mine); assertEquals(3, Survey.features.size); assertEquals(p.photo, Survey.features.first { it.type == 0 }.photo)

        // choosing a point by tapping the map
        var got: Pick? = null
        a.pickOnMap("test") { got = it }; idle()
        assertTrue(a.pickTap != null)
        a.pickTap!!(Pick("👆 Point on map", 27.5, 86.7, Double.NaN)); idle()
        assertEquals(27.5, got!!.lat, 1e-9); assertTrue(a.pickTap == null)
        a.hydroPanel(); idle()

        // a KML drawing
        val k = Export.kml(Export.collect(true, false, false)).toByteArray()
        a.showKml("t", "t.kml", Kml.open(k), emptyList()); idle()
        a.kmlItemPanel(KmlLayers.list[0], KmlLayers.list[0].doc!!.items[0]); idle()
        a.layersPanel(); idle()
        c.pause().stop().destroy()
    }
}
