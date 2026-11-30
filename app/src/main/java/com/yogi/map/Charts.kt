package com.yogi.map

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/** Activity ring: progress towards the daily goal (can go past 100%). */
class RingView(ctx: Context) : View(ctx) {
    var progress = 0f
    var color = C.GREEN
    var big = ""
    var small = ""
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height).toFloat()
        val sw = s * 0.11f
        p.strokeWidth = sw
        r.set((width - s) / 2 + sw / 2, (height - s) / 2 + sw / 2, (width + s) / 2 - sw / 2, (height + s) / 2 - sw / 2)
        p.color = (color and 0x00FFFFFF) or 0x33000000
        c.drawArc(r, 0f, 360f, false, p)
        p.color = color
        c.drawArc(r, -90f, 360f * progress.coerceIn(0f, 1f), false, p)
        if (progress > 1f) { p.color = (color and 0x00FFFFFF) or 0xAA000000.toInt(); c.drawArc(r, -90f, 360f * ((progress - 1f) % 1f), false, p) }
        t.color = C.TEXT; t.textSize = s * 0.2f; t.isFakeBoldText = true
        c.drawText(big, width / 2f, height / 2f + s * 0.04f, t)
        t.color = C.SUB; t.textSize = s * 0.1f; t.isFakeBoldText = false
        c.drawText(small, width / 2f, height / 2f + s * 0.18f, t)
    }
}

/** Simple bar chart with an optional goal line. */
class BarsView(ctx: Context) : View(ctx) {
    var values = DoubleArray(0)
    var labels = emptyList<String>()
    var goal = 0.0
    var color = C.GREEN
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = C.SUB }
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        if (values.isEmpty()) return
        val d = resources.displayMetrics.density
        val bottom = height - 18 * d
        val top = 8 * d
        val max = maxOf(values.maxOrNull() ?: 0.0, goal, 0.001) * 1.1
        val w = width.toFloat() / values.size
        t.textSize = 11 * d * textScale
        for (i in values.indices) {
            val h = ((values[i] / max) * (bottom - top)).toFloat()
            p.color = if (goal > 0 && values[i] >= goal) color else (color and 0x00FFFFFF) or 0x88000000.toInt()
            r.set(i * w + w * 0.18f, bottom - h, (i + 1) * w - w * 0.18f, bottom)
            c.drawRoundRect(r, 3 * d, 3 * d, p)
            val lab = labels.getOrNull(i) ?: ""
            if (lab.isNotEmpty()) c.drawText(lab, i * w + w / 2, height - 4 * d, t)
        }
        if (goal > 0) {
            p.color = C.ORANGE; p.strokeWidth = 1.5f * d
            val y = (bottom - (goal / max) * (bottom - top)).toFloat()
            c.drawLine(0f, y, width.toFloat(), y, p)
        }
    }
}

/** Line / area chart, used for elevation profiles. */
class LineView(ctx: Context) : View(ctx) {
    var values = DoubleArray(0)
    var color = C.ACCENT
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.SUB }

    override fun onDraw(c: Canvas) {
        val v = values.filter { !it.isNaN() }
        if (v.size < 2) return
        val d = resources.displayMetrics.density
        val lo = v.minOrNull()!!; val hi = v.maxOrNull()!!
        val span = maxOf(hi - lo, 10.0)
        val top = 16 * d; val bottom = height - 4 * d
        val path = Path()
        for (i in v.indices) {
            val x = i * width.toFloat() / (v.size - 1)
            val y = (bottom - (v[i] - lo) / span * (bottom - top)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val fill = Path(path); fill.lineTo(width.toFloat(), bottom); fill.lineTo(0f, bottom); fill.close()
        f.color = (color and 0x00FFFFFF) or 0x33000000
        c.drawPath(fill, f)
        p.color = color; p.strokeWidth = 2.5f * d
        c.drawPath(path, p)
        t.textSize = 11 * d * textScale
        c.drawText(String.format(java.util.Locale.US, "%.0f m … %.0f m", lo, hi), 4 * d, 12 * d, t)
    }
}
