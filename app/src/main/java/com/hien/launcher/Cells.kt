package com.hien.launcher

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup

/**
 * Biểu tượng kèm tên, dùng ở mọi nơi có ứng dụng. Tự vẽ thay vì dựa vào TextView: gắn ứng dụng khác
 * hay nhận biểu tượng vừa tải xong chỉ cần vẽ lại, không kéo theo một lượt dàn trang cả màn hình.
 */
class BubbleView(ctx: Context) : View(ctx) {
    var iconPx = 0
        private set
    /** Nền thư mục: kính mờ trên hình nền, xám nhạt trên dock. */
    var folderColor = 0x73FFFFFF
    var text = ""
        private set
    private var shown = ""
    private var shown2 = ""
    /** Tên một chữ chỉ dài hơn ô một chút ("Facebook") thì bóp hẹp nét chữ thay vì cắt. */
    private var squeeze = 1f
    private var showLabel = true
    /** Biểu tượng nằm sát trên và tên được xuống dòng thứ hai, để đọc hết tên dài. */
    var twoLines = false
        set(v) { field = v; place() }
    private val line get() = ink.fontMetrics.run { descent - ascent }
    fun tallHeight(lines: Int) = (iconPx + gap + line * lines).toInt() + dp(20)
    /** Tên này có phải xuống dòng khi ô rộng [w] không. */
    fun wraps(name: String, w: Int) = ' ' in name && ink.measureText(name) > w - dp(4)
    private var picture: Bitmap? = null
    private var folder: FolderDrawable? = null
    private var bound: String? = null
    private var counted: Item? = null
    private var badge = 0
    private val gap = dp(6)
    private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Font.medium(ctx)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, Prefs.labelSize.toFloat(), resources.displayMetrics)
    }
    private val box = RectF()
    /** Cỡ chữ của tên; mặc định theo cài đặt chung. */
    var labelSp = Prefs.labelSize
        set(v) {
            field = v
            ink.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v.toFloat(), resources.displayMetrics)
        }

    fun style(color: Int, shadow: Boolean, size: Int, showLabel: Boolean) {
        this.showLabel = showLabel
        ink.color = color
        if (shadow) ink.setShadowLayer(dp(2.5).toFloat(), 0f, dp(.75).toFloat(), 0x59000000) else ink.clearShadowLayer()
        iconPx = size
        place()
    }

    /** Cập nhật chấm báo mà không phải dựng lại biểu tượng. */
    fun refreshBadge() {
        val n = if (Prefs.badges == "none") 0 else counted?.let(Badges::of) ?: 0
        if (n != badge) {
            badge = n
            invalidate()
        }
        val name = if (counted?.type == Type.FOLDER) "Thư mục $text" else text
        contentDescription = if (n > 0) "$name, $n thông báo" else name
    }

    /** Căn biểu tượng và tên vào giữa ô theo chiều dọc. */
    private fun place() {
        val tall = iconPx + if (showLabel) gap + ink.fontMetrics.run { descent - ascent } else 0f
        val top = if (twoLines) dp(6).toFloat() else ((height - tall) / 2).toInt().coerceAtLeast(0).toFloat()
        val left = ((width - iconPx) / 2).toFloat()
        box.set(left, top, left + iconPx, top + iconPx)
        val room = (width - dp(if (twoLines) 4 else 6)).toFloat()
        fun cut(s: String) = TextUtils.ellipsize(s, ink, room, TextUtils.TruncateAt.END).toString()
        shown2 = ""
        squeeze = 1f
        shown = if (!showLabel || width == 0) "" else cut(text)
        if (shown.isNotEmpty() && shown != text && ' ' !in text) {
            val fit = room / ink.measureText(text)
            if (fit >= .82f) {
                squeeze = fit
                shown = text
            }
        }
        if (twoLines && shown.isNotEmpty() && shown != text) {
            // Ngắt ở dấu cách cuối cùng còn vừa dòng đầu; tên một chữ dài thì đành cắt
            val at = text.lastIndexOf(' ', ink.breakText(text, true, room, null))
            if (at > 0) {
                shown = text.substring(0, at)
                shown2 = cut(text.substring(at + 1))
            }
        }
        folder?.setBounds(box.left.toInt(), box.top.toInt(), box.right.toInt(), box.bottom.toInt())
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        place()
    }

    override fun onDraw(c: Canvas) {
        val b = picture
        val f = folder
        if (b != null) c.drawBitmap(b, null, box, ICON) else if (f != null) f.draw(c) else if (bound != null) {
            BADGE.color = 0x22808080
            c.drawRoundRect(box, iconPx * .235f, iconPx * .235f, BADGE)
        }
        ink.textScaleX = squeeze
        if (shown.isNotEmpty()) c.drawText(shown, width / 2f, box.bottom + gap - ink.fontMetrics.ascent, ink)
        if (shown2.isNotEmpty()) c.drawText(shown2, width / 2f, box.bottom + gap + line - ink.fontMetrics.ascent, ink)
        ink.textScaleX = 1f
        if (badge == 0) return
        val number = Prefs.badges == "number"
        val r = if (number) dp(9).toFloat() else dp(6).toFloat()
        val x = box.right - r * .7f
        val y = box.top + r * .7f
        BADGE.color = 0xFFD32F3D.toInt()
        c.drawCircle(x, y, r, BADGE)
        if (!number) return
        BADGE.color = -1
        BADGE.textSize = r * if (badge > 99) .85f else 1.15f
        BADGE.typeface = Font.bold(context)
        c.drawText(if (badge > 99) "99+" else "$badge", x, y - (BADGE.ascent() + BADGE.descent()) / 2, BADGE)
    }

    private companion object {
        val BADGE = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        val ICON = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }

    fun bind(item: Item) {
        counted = item
        picture = null
        folder = null
        val id = IconCache.idOf(item)
        bound = id
        if (item.type == Type.FOLDER) {
            text = item.title.ifBlank { "Thư mục" }
            folder = FolderDrawable(item, this, folderColor)
            if (item.uid.isNotEmpty() && Custom.hasIcon(id)) Exec.icons.execute { Custom.icon(id)?.let { b -> Exec.main.post { show(id, b) } } }
        } else {
            text = item.title
            IconCache.load(item) { show(id, it) }
        }
        place()
        refreshBadge()
    }

    fun bind(app: AppInfo) = bind(Item(Type.APP, app.key, app.label))

    private fun show(id: String, b: Bitmap) {
        if (bound != id) return
        picture = b
        invalidate()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        val s = if (isPressed) .92f else 1f
        if (scaleX != s) animate().scaleX(s).scaleY(s).setDuration(if (isPressed) 80 else 180).start()
    }
}

/** Thư mục hiện bốn biểu tượng đầu tiên trên nền kính mờ. */
class FolderDrawable(folder: Item, private val host: View, private val back: Int) : Drawable() {
    private val icons = arrayOfNulls<Bitmap>(4)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    init {
        // Ảnh có sẵn trong bộ nhớ được trả về ngay
        folder.children.take(4).forEachIndexed { i, c -> IconCache.load(c) { icons[i] = it; host.invalidate() } }
    }

    override fun draw(c: Canvas) {
        val s = bounds.width().toFloat()
        c.save()
        c.translate(bounds.left.toFloat(), bounds.top.toFloat())
        paint.color = back
        c.drawPath(IconCache.shapePath(Prefs.iconShape, s), paint)
        paint.color = -1
        val m = s * .17f
        val g = s * .05f
        val e = (s - 2 * m - g) / 2
        for (i in 0..3) icons[i]?.let {
            val l = m + (i % 2) * (e + g)
            val t = m + (i / 2) * (e + g)
            c.drawBitmap(it, null, RectF(l, t, l + e, t + e), paint)
        }
        c.restore()
    }

    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Lưới ô: mỗi con chiếm một vùng w×h ô. */
class CellLayout(ctx: Context, var cols: Int, var rows: Int) : ViewGroup(ctx) {
    class LP(val item: Item) : LayoutParams(0, 0)

    private val hint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var target: IntArray? = null
    private var targetOk = true
    /** Chiều cao ô cố định (dock, thư mục); 0 là chia đều. */
    var fixedCell = 0

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
    }

    val cellW get() = (width - paddingLeft - paddingRight) / cols
    val cellH get() = if (fixedCell > 0) fixedCell else (height - paddingTop - paddingBottom) / rows

    /** Mép trái của cột [i]. Chia từ tổng bề rộng để phần lẻ rải đều, cột cuối không bị hụt so với đồng hồ và thanh tìm kiếm. */
    private fun edge(i: Int, w: Int = width) = paddingLeft + (w - paddingLeft - paddingRight) * i / cols

    fun add(v: View, item: Item) {
        v.detach()
        addView(v, LP(item))
    }

    fun viewOf(item: Item): View? = (0 until childCount).map(::getChildAt).find { (it.layoutParams as LP).item === item }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        val h = if (fixedCell > 0) fixedCell * rows + paddingTop + paddingBottom else MeasureSpec.getSize(hs)
        setMeasuredDimension(w, h)
        val ch = if (fixedCell > 0) fixedCell else (h - paddingTop - paddingBottom) / rows
        for (i in 0 until childCount) getChildAt(i).let {
            val item = (it.layoutParams as LP).item
            it.measure(MeasureSpec.makeMeasureSpec((edge(item.x + item.w, w) - edge(item.x, w)).coerceAtLeast(0), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((ch * item.h).coerceAtLeast(0), MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) getChildAt(i).let {
            val item = (it.layoutParams as LP).item
            val x = edge(item.x)
            val y = paddingTop + item.y * cellH
            it.layout(x, y, x + it.measuredWidth, y + it.measuredHeight)
        }
    }

    fun cellAt(px: Float, py: Float): Pair<Int, Int> {
        val x = ((px - paddingLeft) / cellW.coerceAtLeast(1)).toInt().coerceIn(0, cols - 1)
        val y = ((py - paddingTop) / cellH.coerceAtLeast(1)).toInt().coerceIn(0, rows - 1)
        return x to y
    }

    fun highlight(x: Int, y: Int, w: Int, h: Int, ok: Boolean) {
        target = intArrayOf(x, y, w, h)
        targetOk = ok
        invalidate()
    }

    fun clearHighlight() {
        if (target != null) {
            target = null
            invalidate()
        }
    }

    override fun onDraw(c: Canvas) {
        val t = target ?: return
        hint.color = if (targetOk) 0x59FFFFFF else 0x59FF5A4A
        val m = dp(4).toFloat()
        val l = edge(t[0]) + m
        val top = paddingTop + t[1] * cellH + m
        c.drawRoundRect(l, top, edge(t[0] + t[2]) - m, top + t[3] * cellH - 2 * m, dp(18).toFloat(), dp(18).toFloat(), hint)
    }

    override fun checkLayoutParams(p: LayoutParams?) = p is LP
    override fun shouldDelayChildPressedState() = true
}

/** Dấu trang: chấm dài là trang đang xem, vạch đầu là bảng tin. */
class PageDots(ctx: Context) : View(ctx) {
    var count = 1
        set(v) { field = v; invalidate() }
    var position = 0f
        set(v) { field = v; invalidate() }
    var hasFeed = false
    var color = -1
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        if (count < 2) return
        val r = dp(3).toFloat()
        val gap = dp(8).toFloat()
        val long = dp(10).toFloat()
        val total = count * 2 * r + (count - 1) * gap + long
        var x = (width - total) / 2
        val cy = height / 2f
        for (i in 0 until count) {
            val near = (1 - kotlin.math.abs(position - i)).coerceIn(0f, 1f)
            val w = 2 * r + long * near
            p.color = color
            p.alpha = (130 + 125 * near).toInt()
            if (i == 0 && hasFeed && near < .5f) {
                p.strokeWidth = dp(1.6).toFloat()
                for (k in -1..1) c.drawLine(x, cy + k * dp(3), x + w, cy + k * dp(3), p)
            } else c.drawRoundRect(x, cy - r, x + w, cy + r, r, r, p)
            x += w + gap
        }
    }
}

fun tint(c: Int): ColorStateList = ColorStateList.valueOf(c)
