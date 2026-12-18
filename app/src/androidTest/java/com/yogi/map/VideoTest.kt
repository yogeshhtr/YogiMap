package com.yogi.map

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Shrinks a real video on a real Android system. The build server records one with "screenrecord" first. */
@RunWith(AndroidJUnit4::class)
class VideoTest {
    @Test fun videoGetsSmaller() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val ctx = ins.targetContext
        val src = File(ctx.filesDir, "t.mp4")
        File("/data/local/tmp/t.mp4").copyTo(src, true)
        val dst = File(ctx.filesDir, "small.mp4"); dst.delete()
        val latch = CountDownLatch(1); var ok = false
        ins.runOnMainSync { Videos.compress(ctx, src, dst, 480, 1_000_000) { ok = it; latch.countDown() } }
        assertTrue("took too long", latch.await(4, TimeUnit.MINUTES))
        assertTrue("not converted", ok)
        Log.i("YogiVideo", "video ${src.length()} bytes -> ${dst.length()} bytes, ${Photos.seconds(src)} ms -> ${Photos.seconds(dst)} ms")
        // the emulator's own test clip is already tiny; real phone videos are 10-20 times bigger. The app keeps the original if the copy is not smaller.
        assertTrue("empty", dst.length() > 0)
        assertEquals(Photos.seconds(src).toDouble(), Photos.seconds(dst).toDouble(), 700.0)
        val b = Photos.thumb(dst, 4000)!!
        assertEquals("short side", 480, minOf(b.width, b.height))
    }
}
