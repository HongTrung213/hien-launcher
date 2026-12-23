package com.hien.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.app.WallpaperManager
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils

/** Bảng màu của launcher theo chế độ sáng/tối và màu nhấn đang chọn. */
class Palette(ctx: Context) {
    val dark = when (Prefs.theme) {
        "dark" -> true
        "light" -> false
        else -> ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    val accent = ACCENTS[Prefs.accent].let { if (dark) it.dark else it.light }
    val onAccent = if (dark) 0xFF101418.toInt() else Color.WHITE
    val ground = if (dark) 0xFF12161C.toInt() else 0xFFEDF1F6.toInt()
    val card = if (dark) 0xFF1D232B.toInt() else Color.WHITE
    val field = if (dark) 0xFF29313B.toInt() else 0xFFE3E9F1.toInt()
    val text = if (dark) 0xFFEDF1F6.toInt() else 0xFF17202B.toInt()
    val dim = if (dark) 0xFFA3AFBD.toInt() else 0xFF566375.toInt()
    val line = if (dark) 0xFF2C3540.toInt() else 0xFFDCE3EC.toInt()
    val soft = ColorUtils.setAlphaComponent(accent, if (dark) 0x33 else 0x1F)

    class Accent(val name: String, val light: Int, val dark: Int)

    companion object {
        val ACCENTS = listOf(
            Accent("Lam", 0xFF1F5FBF.toInt(), 0xFF8DB8FF.toInt()),
            Accent("Ngọc", 0xFF0A7568.toInt(), 0xFF6FD6C6.toInt()),
            Accent("Sen", 0xFFB83268.toInt(), 0xFFFF9FC0.toInt()),
            Accent("Gạch", 0xFFB0452A.toInt(), 0xFFFFA98F.toInt()),
            Accent("Nghệ", 0xFF8A6100.toInt(), 0xFFF2C14E.toInt()),
            Accent("Than", 0xFF3C4856.toInt(), 0xFFC4CFDB.toInt()),
        )

        /** Nền chuyển màu lấy từ hình nền đang dùng, để ảnh xem trước giống thật mà không cần xin quyền đọc ảnh. */
        fun backdrop(ctx: Context): GradientDrawable {
            val c = if (Build.VERSION.SDK_INT >= 27) safe("màu hình nền") { WallpaperManager.getInstance(ctx).getWallpaperColors(WallpaperManager.FLAG_SYSTEM) } else null
            val a = (if (Build.VERSION.SDK_INT >= 27) c?.primaryColor?.toArgb() else null) ?: 0xFF3B6A8F.toInt()
            val b = (if (Build.VERSION.SDK_INT >= 27) c?.secondaryColor?.toArgb() else null) ?: ColorUtils.blendARGB(a, 0xFFD9A877.toInt(), .6f)
            return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(ColorUtils.blendARGB(a, Color.BLACK, .12f), b))
        }

        /** Hình nền sáng thì chữ trên màn hình chính phải tối. */
        fun wallpaperIsLight(ctx: Context): Boolean {
            if (Build.VERSION.SDK_INT < 27) return false
            val c = safe("màu hình nền") { WallpaperManager.getInstance(ctx).getWallpaperColors(WallpaperManager.FLAG_SYSTEM) } ?: return false
            return if (Build.VERSION.SDK_INT >= 31) c.colorHints and android.app.WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
            else ColorUtils.calculateLuminance(c.primaryColor.toArgb()) > .72
        }
    }
}

object Font {
    private var r: Typeface? = null
    private var m: Typeface? = null
    private var b: Typeface? = null
    private fun get(c: Context, id: Int) = safe("phông chữ") { c.resources.getFont(id) } ?: Typeface.DEFAULT
    fun regular(c: Context) = r ?: get(c, R.font.bvn_regular).also { r = it }
    fun medium(c: Context) = m ?: get(c, R.font.bvn_medium).also { m = it }
    fun bold(c: Context) = b ?: get(c, R.font.bvn_semibold).also { b = it }
}

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density + .5f).toInt()
fun View.dp(v: Number) = context.dp(v)

fun round(color: Int, radius: Float, stroke: Int = 0, width: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radius
    if (width > 0) setStroke(width, stroke)
}

/** Nền có hiệu ứng chạm, cắt theo hình bo góc. */
fun Context.ripple(color: Int, radius: Float, dark: Boolean): Drawable =
    RippleDrawable(ColorStateList.valueOf(if (dark) 0x33FFFFFF else 0x1F000000), if (color == 0) null else round(color, radius), round(Color.WHITE, radius))

fun Context.label(s: CharSequence, sp: Number, color: Int, face: Typeface = Font.regular(this), lines: Int = 1) = TextView(this).apply {
    text = s
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sp.toFloat())
    setTextColor(color)
    typeface = face
    includeFontPadding = false
    if (lines == 1) setSingleLine() else maxLines = lines
    ellipsize = TextUtils.TruncateAt.END
}

fun Context.icon(res: Int, tint: Int, desc: String? = null) = ImageView(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(tint)
    scaleType = ImageView.ScaleType.CENTER_INSIDE
    contentDescription = desc
    if (desc == null) importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

fun Context.column(block: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; block() }
fun Context.row(block: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; block() }

fun lp(w: Int, h: Int, weight: Float = 0f, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) =
    LinearLayout.LayoutParams(w, h, weight).apply { setMargins(l, t, r, b) }

/** Nút viên thuốc: nền màu nhấn khi [strong]. */
fun Context.pill(s: String, p: Palette, strong: Boolean = false, click: () -> Unit) =
    label(s, 14, if (strong) p.onAccent else p.accent, Font.medium(this)).apply {
        gravity = Gravity.CENTER
        minHeight = dp(44)
        setPadding(dp(18), 0, dp(18), 0)
        background = ripple(if (strong) p.accent else p.soft, dp(22).toFloat(), p.dark)
        setOnClickListener { click() }
    }

fun Context.iconButton(res: Int, tint: Int, desc: String, dark: Boolean, click: () -> Unit) = icon(res, tint, desc).apply {
    background = ripple(0, dp(24).toFloat(), dark)
    setPadding(dp(12), dp(12), dp(12), dp(12))
    setOnClickListener { click() }
}

fun Context.toggle(on: Boolean, p: Palette) = View(this).apply {
    fun knob(o: Boolean): Drawable {
        val track = round(if (o) p.accent else p.field, dp(14).toFloat(), if (o) p.accent else p.dim, dp(1.5))
        val dot = round(if (o) p.onAccent else p.dim, dp(9).toFloat())
        return android.graphics.drawable.LayerDrawable(arrayOf(track, dot)).apply {
            setLayerSize(1, dp(18), dp(18))
            setLayerGravity(1, Gravity.CENTER_VERTICAL or if (o) Gravity.END else Gravity.START)
            setLayerInset(1, dp(5), 0, dp(5), 0)
        }
    }
    background = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_selected), knob(true))
        addState(intArrayOf(), knob(false))
    }
    isSelected = on
}

inline fun Animator.onEnd(crossinline f: () -> Unit) = apply {
    addListener(object : AnimatorListenerAdapter() {
        override fun onAnimationEnd(a: Animator) = f()
    })
}

fun View.detach() = (parent as? ViewGroup)?.removeView(this)
