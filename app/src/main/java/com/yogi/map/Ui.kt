package com.yogi.map

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Apple-Maps-like light colours: white sheets on a soft grey, blue accent. */
/** Which app this is: Yogi Map, or HTR Map for Hydro Tunnelling and Research Pvt. Ltd. Same code, two apps. */
object Brand {
    val htr = BuildConfig.FLAVOR == "htr"
    val name = if (htr) "HTR Map" else "Yogi Map"
    val file = if (htr) "HTRMap" else "YogiMap"
    val auth = BuildConfig.APPLICATION_ID + ".files"
    const val COMPANY = "Hydro Tunnelling and Research Pvt. Ltd"
    const val COMPANY_WEB = "https://htr.com.np/"
    const val AUTHOR = "Yogesh Sharma Neupane"
    const val AUTHOR_WEB = "https://yogeshsn.com.np/"
}

object C {
    const val BG = 0xFFF2F2F7.toInt()
    const val CARD = 0xFFFFFFFF.toInt()
    const val CARD2 = 0xFFE9E9EF.toInt()
    const val TEXT = 0xFF1C1C1E.toInt()
    const val SUB = 0xFF6C6C70.toInt()
    const val LINE = 0xFFD1D1D6.toInt()
    val ACCENT = if (Brand.htr) 0xFF1C3988.toInt() else 0xFF007AFF.toInt()
    const val RED = 0xFFFF3B30.toInt()
    const val GREEN = 0xFF34C759.toInt()
    const val ORANGE = 0xFFFF9500.toInt()
    const val PURPLE = 0xFFAF52DE.toInt()
}

object Store {
    private lateinit var sp: SharedPreferences
    fun init(ctx: Context) {
        if (!::sp.isInitialized) sp = ctx.applicationContext.getSharedPreferences("yogimap", Context.MODE_PRIVATE)
    }
    fun str(k: String, d: String = ""): String = sp.getString(k, d) ?: d
    fun setStr(k: String, v: String) { sp.edit().putString(k, v).apply() }
    fun bool(k: String, d: Boolean): Boolean = sp.getBoolean(k, d)
    fun setBool(k: String, v: Boolean) { sp.edit().putBoolean(k, v).apply() }
    fun int(k: String, d: Int): Int = sp.getInt(k, d)
    fun setInt(k: String, v: Int) { sp.edit().putInt(k, v).apply() }
    fun long(k: String, d: Long): Long = sp.getLong(k, d)
    fun setLong(k: String, v: Long) { sp.edit().putLong(k, v).apply() }
    fun dbl(k: String, d: Double): Double = java.lang.Double.longBitsToDouble(sp.getLong(k, java.lang.Double.doubleToLongBits(d)))
    fun setDbl(k: String, v: Double) { sp.edit().putLong(k, java.lang.Double.doubleToLongBits(v)).apply() }
    fun obj(k: String): JSONObject = try { JSONObject(str(k, "{}")) } catch (_: Exception) { JSONObject() }
    fun setObj(k: String, o: JSONObject) { sp.edit().putString(k, o.toString()).apply() }
    fun prefs(): SharedPreferences = sp
}

/** Text size multiplier: Normal / Large / Extra large (for elders). */
val textScale: Float get() = when (Store.int("text", 1)) { 0 -> 1f; 2 -> 1.3f; else -> 1.15f }

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

fun rounded(color: Int, radius: Float, strokeW: Int = 0, strokeColor: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (strokeW > 0) setStroke(strokeW, strokeColor)
    }

fun Context.ripple(color: Int, radiusDp: Float): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(0x22000000), rounded(color, dpf(radiusDp)), null)

fun Context.label(s: CharSequence, size: Float = 16f, color: Int = C.TEXT, bold: Boolean = false): TextView =
    TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size * textScale)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

fun Context.vbox(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.hbox(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun <T : View> T.lin(w: Int = MATCH, h: Int = WRAP, weight: Float = 0f, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0): T {
    layoutParams = LinearLayout.LayoutParams(w, h, weight).also { it.setMargins(l, t, r, b) }
    return this
}

fun Context.card(color: Int = C.CARD): LinearLayout = vbox().apply {
    background = rounded(color, dpf(14f))
    setPadding(dp(14), dp(12), dp(14), dp(12))
    layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).also { it.setMargins(dp(12), dp(5), dp(12), dp(5)) }
}

fun Context.chip(s: String, selected: Boolean, onClick: () -> Unit): TextView =
    label(s, 15f, if (selected) Color.WHITE else C.TEXT, selected).apply {
        gravity = Gravity.CENTER
        background = ripple(if (selected) C.ACCENT else C.CARD2, 18f)
        setPadding(dp(14), dp(9), dp(14), dp(9))
        setOnClickListener { onClick() }
    }.lin(WRAP, WRAP, r = dp(8), b = dp(6))

fun Context.button(s: String, color: Int = C.ACCENT, textColor: Int = Color.WHITE, onClick: () -> Unit): TextView =
    label(s, 16f, textColor, true).apply {
        gravity = Gravity.CENTER
        background = ripple(color, 12f)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        setOnClickListener { onClick() }
    }

/** A row of equal-width buttons. */
fun Context.buttons(vararg items: Pair<String, () -> Any?>, color: Int = C.CARD2, textColor: Int = C.ACCENT): LinearLayout {
    val r = hbox()
    items.forEachIndexed { i, (s, f) ->
        r.addView(button(s, color, textColor) { f() }.apply { textSize = 15f * textScale }.lin(0, WRAP, 1f, l = if (i > 0) dp(6) else 0))
    }
    return r
}

/** "Name ............ value" line. */
fun Context.kv(k: String, v: CharSequence, big: Boolean = false): Pair<LinearLayout, TextView> {
    val r = hbox()
    r.setPadding(0, dp(5), 0, dp(5))
    r.addView(label(k, 15f, C.SUB).lin(0, WRAP, 0.9f))
    val tv = label(v, if (big) 19f else 16f, C.TEXT, true).apply { gravity = Gravity.END; setTextIsSelectable(true) }
    r.addView(tv.lin(0, WRAP, 1.6f))
    return r to tv
}

fun Context.divider(): View = View(this).apply { setBackgroundColor(C.LINE) }.lin(MATCH, 1, t = dp(4), b = dp(4))

fun Context.field(hint: String, value: String = "", multi: Boolean = false): EditText = EditText(this).apply {
    setText(value)
    this.hint = hint
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f * textScale)
    setTextColor(C.TEXT)
    setHintTextColor(C.SUB)
    background = rounded(C.CARD2, dpf(10f))
    setPadding(dp(12), dp(10), dp(12), dp(10))
    inputType = if (multi) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    if (multi) { minLines = 2; maxLines = 6 } else isSingleLine = true
}

fun Context.toast(s: String) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }

fun Context.copy(s: String) {
    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("${Brand.name}", s))
    toast("Copied")
}

fun Context.shareText(s: String) {
    try {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s), "Share"))
    } catch (_: Exception) { toast("No app to share with") }
}

private val mainH = Handler(Looper.getMainLooper())
fun ui(f: () -> Unit) { mainH.post(f) }
fun bg(f: () -> Unit) { Thread { try { f() } catch (_: Throwable) {} }.start() }

private val dateFmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
private val dateTimeFmt = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault())
private val dayKeyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
fun date(ms: Long): String = synchronized(dateFmt) { dateFmt.format(Date(ms)) }
fun dateTime(ms: Long): String = synchronized(dateTimeFmt) { dateTimeFmt.format(Date(ms)) }
fun dayKey(ms: Long = System.currentTimeMillis()): String = synchronized(dayKeyFmt) { dayKeyFmt.format(Date(ms)) }

/** "1:05:09" or "12:04" */
fun durText(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec) else String.format(Locale.US, "%d:%02d", m, sec)
}

/** "850 m" or "12.4 km" */
fun distText(m: Double): String = when {
    m.isNaN() -> "–"
    m < 1000 -> String.format(Locale.US, "%.0f m", m)
    m < 100_000 -> String.format(Locale.US, "%.2f km", m / 1000)
    else -> String.format(Locale.US, "%.0f km", m / 1000)
}

fun areaText(m2: Double): String = when {
    m2 < 10_000 -> String.format(Locale.US, "%.0f m²", m2)
    m2 < 1_000_000 -> String.format(Locale.US, "%.2f ha  (%.0f m²)", m2 / 10_000, m2)
    else -> String.format(Locale.US, "%.2f km²  (%.0f ha)", m2 / 1_000_000, m2 / 10_000)
}

/** Nepali land units too: 1 ropani = 508.72 m², 1 bigha = 6772.63 m². */
fun areaNepal(m2: Double): String =
    String.format(Locale.US, "%.2f ropani · %.2f bigha · %.0f ft²", m2 / 508.737, m2 / 6772.63, m2 * 10.7639)

fun size(b: Long): String {
    if (b < 1024) return "$b B"
    val units = listOf("KB", "MB", "GB", "TB")
    var v = b / 1024.0
    var i = 0
    while (v >= 1024 && i < units.size - 1) { v /= 1024; i++ }
    return String.format(Locale.US, if (v >= 100) "%.0f %s" else "%.1f %s", v, units[i])
}
