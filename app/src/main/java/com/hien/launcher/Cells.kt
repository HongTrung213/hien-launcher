package com.hien.launcher

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/** Biểu tượng kèm tên, dùng ở mọi nơi có ứng dụng. */
class BubbleView(ctx: Context) : TextView(ctx) {
    var iconPx = 0
    /** Nền thư mục: kính mờ trên hình nền, xám nhạt trên dock. */
    var folderColor = 0x73FFFFFF
    private var bound: String? = null
    private var counted: Item? = null
    private var badge = 0

    init {
        gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
        typeface = Font.medium(ctx)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, Prefs.labelSize.toFloat())
        compoundDrawablePadding = dp(6)
        setPadding(dp(3), dp(4), dp(3), 0)
    }

    fun style(color: Int, shadow: Boolean, size: Int, showLabel: Boolean) {
        setTextColor(if (showLabel) color else 0)
        if (shadow && showLabel) setShadowLayer(dp(3).toFloat(), 0f, dp(.5).toFloat(), 0x99000000.toInt()) else setShadowLayer(0f, 0f, 0f, 0)
        iconPx = size
        if (!showLabel) compoundDrawablePadding = 0
    }

    /** Cập nhật chấm báo mà không phải dựng lại biểu tượng. */
    fun refreshBadge() {
        val n = if (Prefs.badges == "none") 0 else counted?.let(Badges::of) ?: 0
        if (n != badge) {
            badge = n
            invalidate()
        }
        contentDescription = if (n > 0) "$text, $n thông báo" else text
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        if (badge == 0 || iconPx == 0) return
        val number = Prefs.badges == "number"
        val r = if (number) dp(9).toFloat() else dp(6).toFloat()
        val x = (width + iconPx) / 2f - r * .7f
        val y = paddingTop + r * .7f
        BADGE.color = 0xFFD32F3D.toInt()
        c.drawCircle(x, y, r, BADGE)
        if (!number) return
        BADGE.color = -1
        BADGE.textSize = r * 1.15f
        BADGE.typeface = Font.bold(context)
        if (badge > 99) BADGE.textSize = r * .85f
        c.drawText(if (badge > 99) "99+" else "$badge", x, y - (BADGE.ascent() + BADGE.descent()) / 2, BADGE)
    }

    private companion object {
        val BADGE = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    }

    fun bind(item: Item) {
        counted = item
        text = item.title
        contentDescription = item.title
        if (item.type == Type.FOLDER) {
            text = item.title.ifBlank { "Thư mục" }
            contentDescription = "Thư mục $text"
            bound = null
            icon(FolderDrawable(item, this, folderColor))
            refreshBadge()
            val own = IconCache.idOf(item)
            if (item.uid.isNotEmpty() && Custom.hasIcon(own)) {
                bound = own
                Exec.icons.execute { Custom.icon(own)?.let { b -> Exec.main.post { if (bound == own) icon(BitmapDrawable(resources, b)) } } }
            }
            return
        }
        val id = IconCache.idOf(item)
        bound = id
        if (IconCache.peek(id) == null) icon(round(0x22808080, iconPx * .28f))
        IconCache.load(item) { if (bound == id) icon(BitmapDrawable(resources, it)) }
        refreshBadge()
    }

    fun bind(app: AppInfo) = bind(Item(Type.APP, app.key, app.label))

    private fun icon(d: Drawable) {
        d.setBounds(0, 0, iconPx, iconPx)
        setCompoundDrawables(null, d, null, null)
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        val s = if (isPressed) .93f else 1f
        if (scaleX != s) animate().scaleX(s).scaleY(s).setDuration(90).start()
    }

    /** Căn biểu tượng và tên vào giữa ô theo chiều dọc. */
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val content = iconPx + compoundDrawablePadding + lineHeight
        val top = ((h - content) / 2).coerceAtLeast(0)
        if (paddingTop != top) post { setPadding(paddingLeft, top, paddingRight, 0) }
    }
}

/** Thư mục hiện bốn biểu tượng đầu tiên trên nền kính mờ. */
class FolderDrawable(folder: Item, private val host: View, private val back: Int) : Drawable() {
    private val icons = arrayOfNulls<Bitmap>(4)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    init {
        folder.children.take(4).forEachIndexed { i, c -> IconCache.load(c) { icons[i] = it; host.invalidate() } }
    }

    override fun draw(c: Canvas) {
        val s = bounds.width().toFloat()
        c.save()
        c.translate(bounds.left.toFloat(), bounds.top.toFloat())
        paint.color = back
        c.drawPath(IconCache.shapePath(if (Prefs.iconShape == "tron") "tron" else "bo", s), paint)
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

    fun add(v: View, item: Item) {
        v.detach()
        addView(v, LP(item))
    }

    fun viewOf(item: Item): View? = (0 until childCount).map(::getChildAt).find { (it.layoutParams as LP).item === item }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        val h = if (fixedCell > 0) fixedCell * rows + paddingTop + paddingBottom else MeasureSpec.getSize(hs)
        setMeasuredDimension(w, h)
        val cw = (w - paddingLeft - paddingRight) / cols
        val ch = if (fixedCell > 0) fixedCell else (h - paddingTop - paddingBottom) / rows
        for (i in 0 until childCount) getChildAt(i).let {
            val item = (it.layoutParams as LP).item
            it.measure(MeasureSpec.makeMeasureSpec((cw * item.w).coerceAtLeast(0), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((ch * item.h).coerceAtLeast(0), MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) getChildAt(i).let {
            val item = (it.layoutParams as LP).item
            val x = paddingLeft + item.x * cellW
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
        val l = paddingLeft + t[0] * cellW + m
        val top = paddingTop + t[1] * cellH + m
        c.drawRoundRect(l, top, l + t[2] * cellW - 2 * m, top + t[3] * cellH - 2 * m, dp(18).toFloat(), dp(18).toFloat(), hint)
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
