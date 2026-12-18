package com.yogi.map

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.net.Uri
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File
import java.util.Locale

/** Photos, videos and voice notes kept with a point. */
object Photos {
    /** A feature's files, stored as "a.jpg|b.mp4|c.m4a". */
    fun names(s: String): List<String> = s.split('|').filter { it.isNotBlank() }
    fun isVideo(n: String) = n.substringAfterLast('.', "").lowercase(Locale.US) in setOf("mp4", "3gp", "mov", "mkv", "webm")
    fun isVoice(n: String) = n.endsWith(".m4a", true)
    fun isPhoto(n: String) = !isVideo(n) && !isVoice(n)
    fun icon(n: String) = if (isVideo(n)) "🎬" else if (isVoice(n)) "🎤" else "📷"
    fun mime(n: String) = if (isVideo(n)) "video/*" else if (isVoice(n)) "audio/*" else "image/*"

    /** "📷2 🎬1" */
    fun summary(l: List<String>): String = listOf("📷" to l.count { isPhoto(it) }, "🎬" to l.count { isVideo(it) }, "🎤" to l.count { isVoice(it) })
        .filter { it.second > 0 }.joinToString(" ") { it.first + it.second }

    /** Called once after the camera or gallery gave a file. */
    fun added(ctx: Context, f: File) { if (isVideo(f.name)) Videos.enqueue(ctx, f.name) else if (isPhoto(f.name)) shrink(f) }

    private fun turn(f: File): Float = try {
        when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f }
    } catch (_: Throwable) { 0f }

    private fun upright(b: Bitmap, deg: Float): Bitmap =
        if (deg == 0f) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg) }, true)

    private fun sample(f: File, maxPx: Int): Int {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= maxPx) s *= 2
        return s
    }

    /** Photos are kept at about 1600 px, the right way up, to save space. */
    fun shrink(f: File) {
        try {
            val s = sample(f, 1600); val deg = turn(f)
            if (s == 1 && f.length() < 900_000 && deg == 0f) return
            val bmp = upright(BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return, deg)
            val tmp = File(f.path + ".tmp")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            if (tmp.length() > 0) tmp.renameTo(f) else tmp.delete()
        } catch (_: Throwable) {}
    }

    fun thumb(f: File, maxPx: Int): Bitmap? = try {
        if (isVideo(f.name)) MediaMetadataRetriever().let { r -> try { r.setDataSource(f.path); r.getFrameAtTime(0)?.let { b ->
            val k = maxPx.toFloat() / maxOf(b.width, b.height); if (k < 1) Bitmap.createScaledBitmap(b, maxOf(1, (b.width * k).toInt()), maxOf(1, (b.height * k).toInt()), true) else b } } finally { r.release() } }
        else if (isVoice(f.name)) null
        else BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample(f, maxPx) })?.let { upright(it, turn(f)) }
    } catch (_: Throwable) { null }

    fun seconds(f: File): Long = try {
        MediaMetadataRetriever().let { r -> try { r.setDataSource(f.path); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0 } finally { r.release() } }
    } catch (_: Throwable) { 0 }

    fun open(a: MainActivity, name: String) {
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(a, Brand.auth, Db.photoFile(name))
            a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime(name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: Exception) { a.toast("No app to open this with") }
    }

    /** A tile with the picture, or ▶ / 🎤 with the length and size. */
    fun tile(a: MainActivity, name: String, px: Int): FrameLayout {
        val f = Db.photoFile(name)
        val box = FrameLayout(a).apply { background = rounded(C.CARD2, a.dpf(12f)); clipToOutline = true }
        val iv = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        box.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
        val cap = a.label(if (isPhoto(name)) "" else icon(name), 13f, 0xFFFFFFFF.toInt(), true).apply { gravity = Gravity.CENTER; background = rounded(0x99000000.toInt(), a.dpf(8f)); setPadding(a.dp(8), a.dp(4), a.dp(8), a.dp(4)) }
        if (!isPhoto(name)) box.addView(cap, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        bg {
            val b = thumb(f, px)
            val info = if (isPhoto(name)) "" else (if (isVideo(name)) "▶ " else "🎤 ") + durText(seconds(f)) + "\n" + size(f.length())
            ui { if (b != null) iv.setImageBitmap(b); if (info.isNotEmpty()) cap.text = info }
        }
        return box
    }

    fun show(a: MainActivity, parent: LinearLayout, name: String) {
        if (!Db.photoFile(name).exists()) return
        val t = tile(a, name, 900)
        parent.addView(t, LinearLayout.LayoutParams(MATCH, a.dp(if (isVoice(name)) 70 else 200)).also { it.setMargins(a.dp(12), a.dp(5), a.dp(12), a.dp(5)) })
        t.setOnClickListener { open(a, name) }
    }
}

/** Makes videos smaller with the phone's own video chip. Runs after saving; if anything goes wrong the original is kept. */
@androidx.annotation.OptIn(UnstableApi::class)
object Videos {
    private const val TODO = "videoTodo"
    private var busy = false
    /** 0 = small (480p, about 8 MB a minute), 1 = better (720p, about 16 MB a minute), 2 = leave as recorded */
    val quality: Int get() = Store.int("videoQ", 0)

    fun enqueue(ctx: Context, name: String) {
        if (quality == 2) return
        Store.setStr(TODO, (Photos.names(Store.str(TODO)) + name).distinct().joinToString("|"))
        ui { next(ctx.applicationContext) }
    }

    fun pending() = Photos.names(Store.str(TODO)).size

    /** Main thread. Also called when the app starts, to finish what was left. */
    fun next(ctx: Context) {
        if (busy) return
        val name = Photos.names(Store.str(TODO)).firstOrNull() ?: return
        val src = Db.photoFile(name)
        fun done(msg: String) {
            busy = false
            Store.setStr(TODO, Photos.names(Store.str(TODO)).filter { it != name }.joinToString("|"))
            if (msg.isNotEmpty()) ctx.toast(msg)
            next(ctx)
        }
        if (!src.exists()) { done(""); return }
        busy = true
        val dst = File(src.parentFile, "small-" + src.nameWithoutExtension + ".tmp")
        dst.delete()
        val before = src.length()
        val small = quality == 0
        compress(ctx, src, dst, if (small) 480 else 720, if (small) 1_000_000 else 2_000_000) { ok ->
            val after = dst.length()
            if (ok && src.exists() && after in 1 until before && dst.renameTo(src)) done("Video made smaller: ${size(before)} → ${size(after)}")
            else { dst.delete(); done("") }
        }
    }

    /** Re-encodes to H.264 with the short side at most [shortSide]. Main thread; [done] is called on the main thread. */
    fun compress(ctx: Context, src: File, dst: File, shortSide: Int, bitrate: Int, done: (Boolean) -> Unit) {
        try {
            var w = 0; var h = 0; var rot = 0; var ms = 0L
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(src.path)
                fun n(k: Int) = r.extractMetadata(k)?.toLongOrNull() ?: 0L
                w = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt(); h = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
                rot = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt(); ms = n(MediaMetadataRetriever.METADATA_KEY_DURATION)
            } finally { r.release() }
            if (w <= 0 || h <= 0) { done(false); return }
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            val side = minOf(w, h)
            // already about as small as it would get
            if (side <= shortSide && ms > 0 && src.length() * 8 * 1000 / ms < bitrate * 13L / 10) { done(false); return }
            // never aim above 60 % of what the video already uses, so a small video does not grow
            val srcBps = if (ms > 0) src.length() * 8 * 1000 / ms else Long.MAX_VALUE
            val target = minOf(bitrate.toLong(), srcBps * 6 / 10).coerceAtLeast(250_000L).toInt()
            val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(src)))
            if (side > shortSide) {
                val outH = (h.toLong() * shortSide / side).toInt() / 2 * 2
                item.setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(outH))))
            }
            val enc = DefaultEncoderFactory.Builder(ctx).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(target).build()).build()
            Transformer.Builder(ctx).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC).setEncoderFactory(enc)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) { done(true) }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { done(false) }
                }).build().start(item.build(), dst.path)
        } catch (_: Throwable) { done(false) }
    }
}

/** Voice notes: small AAC recordings (about 0.4 MB a minute). */
object Voice {
    private var rec: MediaRecorder? = null
    private var file: File? = null
    private var t0 = 0L
    private var onStop: ((String) -> Unit)? = null
    val active get() = rec != null
    fun seconds() = if (active) (System.currentTimeMillis() - t0) / 1000 else 0

    fun start(ctx: Context, f: File, done: (String) -> Unit): Boolean {
        @Suppress("DEPRECATION")
        val r = if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1); r.setAudioSamplingRate(44100); r.setAudioEncodingBitRate(48000)
            r.setOutputFile(f.path)
            r.prepare(); r.start()
            rec = r; file = f; onStop = done; t0 = System.currentTimeMillis()
            true
        } catch (_: Throwable) { try { r.release() } catch (_: Throwable) {}; f.delete(); false }
    }

    /** Ends the recording and hands over the file, if it holds anything. */
    fun stop() {
        val r = rec ?: return
        val f = file; val cb = onStop
        rec = null; file = null; onStop = null
        val ok = try { r.stop(); true } catch (_: Throwable) { false }   // fails when stopped at once
        try { r.release() } catch (_: Throwable) {}
        if (f != null) if (ok && f.length() > 0) cb?.invoke(f.name) else f.delete()
    }
}
