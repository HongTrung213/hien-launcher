package com.hien.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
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
import kotlin.math.abs

/**
 * Bảng màu của launcher. Mặc định màu nhấn và sắc xám đều lấy từ hình nền (Android 12 trở lên: từ bảng màu của máy).
 * [onWall]: dùng cho những thứ nằm thẳng trên hình nền, khi đó thẻ là kính mờ và chữ theo độ sáng của hình nền.
 */
class Palette(ctx: Context, onWall: Boolean = false) {
    val dark = if (onWall) !wallpaperIsLight(ctx) else when (Prefs.theme) {
        "dark" -> true
        "light" -> false
        else -> ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    val accent = (ACCENTS.getOrNull(Prefs.accent) ?: auto(ctx)).let { if (dark) it.dark else it.light }
    val onAccent = if (dark) 0xFF101418.toInt() else Color.WHITE
    private val hue = hsl(accent)[0]
    private fun gray(s: Float, l: Float) = ColorUtils.HSLToColor(floatArrayOf(hue, s, l))
    /** Nền, thẻ và ô nhập là ba bậc sáng của cùng một sắc, nên phân lớp được mà không cần bóng đổ. */
    val ground = if (dark) gray(.15f, .07f) else gray(.32f, .945f)
    val card = if (onWall) ColorUtils.setAlphaComponent(if (dark) gray(.30f, .10f) else -1, if (dark) 0x8C else 0xB8) else if (dark) gray(.14f, .125f) else gray(.45f, .988f)
    val field = if (onWall) (if (dark) 0x2BFFFFFF else 0x14000000) else if (dark) gray(.13f, .19f) else gray(.28f, .915f)
    val text = if (onWall && dark) -1 else if (dark) gray(.18f, .94f) else gray(.25f, .12f)
    val dim = if (onWall) (if (dark) 0xD9FFFFFF.toInt() else gray(.18f, .27f)) else if (dark) gray(.10f, .70f) else gray(.12f, .38f)
    val line = if (dark) gray(.12f, .22f) else gray(.20f, .87f)
    val red = if (dark) 0xFFFFA8A3.toInt() else 0xFFB62A35.toInt()
    /** Màu nhấn pha loãng cho huy hiệu, nút phụ và mục đang chọn; chữ và hình bên trong dùng [onSoft]. */
    val soft: Int
    val onSoft: Int
    /** Sắc của hành động không lấy lại được. */
    val alarm = if (dark) 0xFFFFB4AE.toInt() else 0xFFB3261E.toInt()
    val onAlarm = if (dark) 0xFF4A0B08.toInt() else Color.WHITE

    init {
        val (a, b) = pair(hue, hsl(accent)[1].coerceAtMost(.62f), dark)
        soft = a
        onSoft = b
    }

    /** Cặp nền và hình cho huy hiệu của một nhóm chức năng, để tìm theo màu nhanh hơn đọc chữ. */
    fun tone(t: Tone): Pair<Int, Int> = if (t == Tone.MAIN) soft to onSoft else pair(t.hue, .55f, dark)

    /** Nhóm chức năng: giao diện, bố cục, thông tin hằng ngày, giao tiếp, còn lại theo màu nhấn. */
    enum class Tone(val hue: Float) { MAIN(0f), LOOK(265f), LAYOUT(212f), DAILY(168f), TALK(318f), CARE(38f), DANGER(4f) }

    class Accent(val name: String, val light: Int, val dark: Int)

    companion object {
        /** Các màu cố định; số ngoài danh sách nghĩa là lấy theo hình nền. */
        const val AUTO = 6
        val ACCENTS = listOf(
            Accent("Lam", 0xFF1F5FBF.toInt(), 0xFF8DB8FF.toInt()),
            Accent("Ngọc", 0xFF0F766E.toInt(), 0xFF5EDACB.toInt()),
            Accent("Sen", 0xFFB83268.toInt(), 0xFFFF9FC0.toInt()),
            Accent("Gạch", 0xFFB0452A.toInt(), 0xFFFFA98F.toInt()),
            Accent("Nghệ", 0xFF8A6100.toInt(), 0xFFF2C14E.toInt()),
            Accent("Than", 0xFF3C4856.toInt(), 0xFFC4CFDB.toInt()),
        )

        private fun pair(hue: Float, sat: Float, dark: Boolean) =
            ColorUtils.HSLToColor(floatArrayOf(hue, sat * if (dark) .60f else 1f, if (dark) .24f else .885f)) to
                ColorUtils.HSLToColor(floatArrayOf(hue, sat * if (dark) 1.1f else 1.2f, if (dark) .89f else .19f))

        private fun hsl(c: Int) = FloatArray(3).also { ColorUtils.colorToHSL(c, it) }

        // Hỏi màu hình nền là một lời gọi sang tiến trình khác, nên chỉ hỏi lại khi hình nền đổi
        private var asked = false
        private var wall: WallpaperColors? = null
        fun forget() { asked = false }

        private fun colors(ctx: Context): WallpaperColors? {
            if (!asked && Build.VERSION.SDK_INT >= 27) wall = safe("màu hình nền") { WallpaperManager.getInstance(ctx).getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }
            asked = true
            return wall
        }

        fun auto(ctx: Context): Accent {
            if (Build.VERSION.SDK_INT >= 31) safe("màu của máy") {
                return Accent("Theo hình nền", ctx.getColor(android.R.color.system_accent1_600), ctx.getColor(android.R.color.system_accent1_200))
            }
            val c = colors(ctx)
            val seeds = if (Build.VERSION.SDK_INT >= 27 && c != null) listOfNotNull(c.primaryColor, c.secondaryColor, c.tertiaryColor).map { it.toArgb() } else emptyList()
            return seeded(seeds)
        }

        /** Từ màu chủ đạo của hình nền, giữ sắc và chỉnh độ sáng tới khi chữ đọc rõ. */
        fun seeded(seeds: List<Int>): Accent {
            val best = seeds.map(::hsl).filter { it[1] > .15f && it[2] in .12f.. .92f }.maxByOrNull { it[1] * (1 - abs(it[2] - .5f)) } ?: hsl(ACCENTS[1].light)
            fun until(s: Float, from: Float, by: Float, ok: (Int) -> Boolean): Int {
                var l = from
                var c = ColorUtils.HSLToColor(floatArrayOf(best[0], s, l))
                while (!ok(c) && l in .05f.. .95f) { l += by; c = ColorUtils.HSLToColor(floatArrayOf(best[0], s, l)) }
                return c
            }
            return Accent("Theo hình nền",
                until(best[1].coerceIn(.35f, .62f), .46f, -.02f) { ColorUtils.calculateContrast(it, -1) >= 5.5 },
                until(best[1].coerceIn(.45f, .80f), .68f, .02f) { ColorUtils.calculateContrast(it, 0xFF1D232B.toInt()) >= 7.5 })
        }

        /** Màu nền để đặt hình các tiện ích lên, gần với hình nền thật. */
        fun backdrop(ctx: Context): Int {
            val c = colors(ctx)
            val a = (if (Build.VERSION.SDK_INT >= 27) c?.primaryColor?.toArgb() else null) ?: return 0xFF3B6A8F.toInt()
            return if (wallpaperIsLight(ctx)) a else ColorUtils.blendARGB(a, Color.BLACK, .12f)
        }

        /** Hình nền sáng thì chữ trên màn hình chính phải tối. */
        fun wallpaperIsLight(ctx: Context): Boolean {
            if (Build.VERSION.SDK_INT < 27) return false
            val c = colors(ctx) ?: return false
            return if (Build.VERSION.SDK_INT >= 31) c.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
            else ColorUtils.calculateLuminance(c.primaryColor.toArgb()) > .72
        }
    }
}

/** Bóng rất nhẹ ở mép trên và mép dưới để chữ trắng đọc được trên mọi hình nền. */
class Scrim(ctx: Context) : Drawable() {
    private val top = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x4D000000, 0x1F000000, 0))
    private val low = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0x40000000, 0x1A000000, 0))
    private val tall = ctx.dp(220)
    override fun onBoundsChange(b: Rect) {
        top.setBounds(b.left, b.top, b.right, b.top + tall)
        low.setBounds(b.left, b.bottom - tall, b.right, b.bottom)
    }
    override fun draw(c: Canvas) { top.draw(c); low.draw(c) }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

object Font {
    private var r: Typeface? = null
    private var m: Typeface? = null
    private var b: Typeface? = null
    private fun get(c: Context, id: Int) = safe("phông chữ") { c.resources.getFont(id) } ?: Typeface.DEFAULT
    private var l: Typeface? = null
    /** Nét mảnh, chỉ có chữ số: dành cho giờ và nhiệt độ cỡ lớn. */
    fun light(c: Context) = l ?: get(c, R.font.bvn_light).also { l = it }
    fun regular(c: Context) = r ?: get(c, R.font.bvn_regular).also { r = it }
    fun medium(c: Context) = m ?: get(c, R.font.bvn_medium).also { m = it }
    fun bold(c: Context) = b ?: get(c, R.font.bvn_semibold).also { b = it }
}

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density + .5f).toInt()
fun View.dp(v: Number) = context.dp(v)

/** Cỡ bo góc: tấm lớn, thẻ, khối bên trong thẻ, chi tiết nhỏ, viên thuốc. */
object Corner {
    const val SHEET = 28
    const val CARD = 24
    const val INNER = 16
    const val SMALL = 12
    const val PILL = 200
    /** Góc giữa hai dòng liền nhau trong một nhóm. */
    const val JOINT = 5
}

/** Nhịp chuyển động: vào chậm dần, ra nhanh hơn vào. Cỡ thời gian tắt hoạt ảnh của máy vẫn được tôn trọng. */
object Motion {
    const val PRESS = 90L
    const val ENTER = 240L
    const val EXIT = 150L
}

/** Phủ tối phía sau hộp và tấm trượt. */
const val SCRIM = 0x73000000

fun round(color: Int, radius: Float, stroke: Int = 0, width: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radius
    if (width > 0) setStroke(width, stroke)
}

/** Nền có hiệu ứng chạm, cắt theo hình bo góc. */
fun Context.ripple(color: Int, radius: Float, dark: Boolean): Drawable =
    RippleDrawable(ColorStateList.valueOf(if (dark) 0x33FFFFFF else 0x1F000000), if (color == 0) null else round(color, radius), round(Color.WHITE, radius))

/** Một dòng trong nhóm: dòng đầu và dòng cuối bo lớn, chỗ giáp nhau bo nhỏ, giữa các dòng là khe hẹp. */
fun Context.groupShape(p: Palette, first: Boolean, last: Boolean, color: Int = p.card): Drawable {
    val a = dp(if (first) Corner.CARD else Corner.JOINT).toFloat()
    val b = dp(if (last) Corner.CARD else Corner.JOINT).toFloat()
    fun shape(c: Int) = GradientDrawable().apply { setColor(c); cornerRadii = floatArrayOf(a, a, a, a, b, b, b, b) }
    return RippleDrawable(ColorStateList.valueOf(if (p.dark) 0x33FFFFFF else 0x1F000000), shape(color), shape(Color.WHITE))
}

/** Lún nhẹ khi chạm; chỉ co giãn nên không xô các thứ bên cạnh. */
@android.annotation.SuppressLint("ClickableViewAccessibility")
fun <T : View> T.springy(by: Float = .96f) = apply {
    stateListAnimator = android.animation.StateListAnimator().apply {
        fun to(v: Float, ms: Long) = android.animation.ObjectAnimator.ofPropertyValuesHolder(this@springy,
            android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, v), android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, v)).setDuration(ms)
        addState(intArrayOf(android.R.attr.state_pressed), to(by, Motion.PRESS))
        addState(intArrayOf(), to(1f, Motion.EXIT))
    }
}

/** Biểu tượng trong ô vuông bo góc, cùng dáng với biểu tượng ứng dụng. */
fun Context.badge(res: Int, p: Palette, tone: Palette.Tone = Palette.Tone.MAIN, size: Int = 40) = p.tone(tone).let { (back, ink) ->
    icon(res, ink).apply {
        background = round(back, dp(size * .3f).toFloat())
        val m = dp(size * .24f)
        setPadding(m, m, m, m)
    }
}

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
    label(s, 14, if (strong) p.onAccent else p.onSoft, Font.bold(this)).apply {
        gravity = Gravity.CENTER
        minHeight = dp(48)
        setPadding(dp(20), 0, dp(20), 0)
        background = ripple(if (strong) p.accent else p.soft, dp(Corner.PILL).toFloat(), p.dark)
        setOnClickListener { click() }
        springy()
    }

/** Nút chỉ có chữ, cho lựa chọn phụ đứng cạnh một [pill]. */
fun Context.quiet(s: String, p: Palette, click: () -> Unit) = pill(s, p, false, click).apply {
    background = ripple(0, dp(Corner.PILL).toFloat(), p.dark)
    setTextColor(p.accent)
}

fun Context.iconButton(res: Int, tint: Int, desc: String, dark: Boolean, click: () -> Unit) = icon(res, tint, desc).apply {
    background = ripple(0, dp(Corner.PILL).toFloat(), dark)
    setPadding(dp(12), dp(12), dp(12), dp(12))
    setOnClickListener { click() }
    springy(.9f)
}

fun Context.toggle(on: Boolean, p: Palette) = View(this).apply {
    fun knob(o: Boolean): Drawable {
        val track = round(if (o) p.accent else p.field, dp(Corner.PILL).toFloat(), if (o) p.accent else p.dim, dp(2))
        val dot = round(if (o) p.onAccent else p.dim, dp(Corner.PILL).toFloat())
        val size = dp(if (o) 22 else 16)
        val gap = dp(if (o) 4 else 7)
        return android.graphics.drawable.LayerDrawable(arrayOf(track, dot)).apply {
            setLayerSize(1, size, size)
            setLayerGravity(1, Gravity.CENTER_VERTICAL or if (o) Gravity.END else Gravity.START)
            setLayerInset(1, gap, 0, gap, 0)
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
