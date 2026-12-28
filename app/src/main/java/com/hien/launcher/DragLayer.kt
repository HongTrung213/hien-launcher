package com.hien.launcher

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.hypot

enum class Source { HOME, FOLDER, DRAWER }

class Lift(val view: View, val item: Item, val source: Source)

/** Lớp gốc: nhận mọi cú chạm trước tiên nên một lần kéo đi xuyên được từ ngăn ứng dụng ra màn hình. */
@SuppressLint("ViewConstructor")
class DragLayer(private val host: LauncherActivity) : FrameLayout(host) {
    /**
     * Android đôi khi bỏ sót một yêu cầu dàn trang (đo được khi quay lại từ Cài đặt lúc ngăn ứng dụng vừa đóng):
     * view con còn cờ chờ nhưng view cha thì không, nên mọi thay đổi về sau đều không hiện ra.
     * Trước mỗi khung hình, nối lại chỗ đứt nếu có.
     */
    private val healer = android.view.ViewTreeObserver.OnPreDrawListener { heal(); true }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(healer)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(healer)
        super.onDetachedFromWindow()
    }

    private fun heal() {
        var v: android.view.View = this
        while (true) {
            val up = v.parent as? android.view.View ?: break
            if (v.isLayoutRequested && !up.isLayoutRequested) return up.requestLayout()
            v = up
        }
        if (!isLayoutRequested) mend(this, 4)
    }

    private fun mend(g: android.view.ViewGroup, depth: Int) {
        for (i in 0 until g.childCount) {
            val c = g.getChildAt(i)
            if (c.visibility == GONE) continue
            if (c.isLayoutRequested) return g.requestLayout()
            if (depth > 1 && c is android.view.ViewGroup) mend(c, depth - 1)
        }
    }

    interface Target {
        fun onDragStart(l: Lift)
        fun onDragMove(x: Float, y: Float)
        fun onDrop(l: Lift, x: Float, y: Float, cancelled: Boolean)
    }

    lateinit var target: Target
    private val slop = ViewConfiguration.get(host).scaledTouchSlop * 1.2f
    private var armed: Lift? = null
    var dragging: Lift? = null
        private set
    private var ghost: ImageView? = null
    private var x0 = 0f
    private var y0 = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var grabX = 0f
    private var grabY = 0f
    private var fingerDown = false

    /** Gọi khi nhấn giữ: nếu ngón tay di chuyển tiếp thì bắt đầu kéo. */
    fun arm(l: Lift) {
        if (!fingerDown) return
        armed = l
        x0 = lastX
        y0 = lastY
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        lastX = e.x
        lastY = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fingerDown = true
                if (dragging != null) finish(true)
                armed = null
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> fingerDown = false
        }
        if (dragging != null) {
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> { follow(); target.onDragMove(e.x, e.y) }
                MotionEvent.ACTION_UP -> finish(false)
                MotionEvent.ACTION_CANCEL -> finish(true)
            }
            return true
        }
        val a = armed
        if (a != null) {
            if (e.actionMasked == MotionEvent.ACTION_MOVE && hypot(e.x - x0, e.y - y0) > slop) {
                val c = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                super.dispatchTouchEvent(c)
                c.recycle()
                begin(a)
                return true
            }
            if (!fingerDown) armed = null
        }
        return try {
            super.dispatchTouchEvent(e)
        } catch (ex: IllegalArgumentException) { // lỗi đa chạm đã biết của Android khi con bị gỡ giữa chừng
            false
        }
    }

    private fun begin(l: Lift) {
        armed = null
        val v = l.view
        val pos = IntArray(2)
        val mine = IntArray(2)
        v.getLocationInWindow(pos)
        getLocationInWindow(mine)
        val bmp = safe("ảnh khi kéo") {
            Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
        }
        ghost = ImageView(context).apply {
            if (bmp != null) setImageBitmap(bmp) else background = round(0x66FFFFFF, dp(Corner.INNER).toFloat())
            alpha = .92f
            scaleX = 1.06f
            scaleY = 1.06f
        }
        grabX = x0 - (pos[0] - mine[0])
        grabY = y0 - (pos[1] - mine[1])
        addView(ghost, LayoutParams(v.width, v.height))
        follow()
        dragging = l
        target.onDragStart(l)
        target.onDragMove(lastX, lastY)
    }

    private fun follow() {
        ghost?.translationX = lastX - grabX
        ghost?.translationY = lastY - grabY
    }

    private fun finish(cancelled: Boolean) {
        val l = dragging
        dragging = null
        ghost?.detach()
        ghost = null
        if (l != null) target.onDrop(l, lastX, lastY, cancelled)
    }

    fun cancel() {
        armed = null
        if (dragging != null) finish(true)
    }

    /** Tâm của vật đang kéo, dùng để tính ô đích cho tiện ích lớn. */
    fun ghostOrigin(): Pair<Float, Float> = (lastX - grabX) to (lastY - grabY)
}

/** Hai ô ở đầu màn hình khi đang kéo: gỡ khỏi màn hình, gỡ cài đặt. */
class DropBar(ctx: android.content.Context, private val p: Palette) : android.widget.LinearLayout(ctx) {
    val remove: TextView = ctx.label("Bỏ khỏi màn hình", 14, p.text, Font.medium(ctx))
    val uninstall: TextView = ctx.label("Gỡ cài đặt", 14, p.text, Font.medium(ctx))

    init {
        gravity = Gravity.CENTER
        for (v in listOf(remove, uninstall)) {
            v.gravity = Gravity.CENTER
            v.setPadding(dp(18), 0, dp(18), 0)
            addView(v, lp(WRAP, dp(48), l = dp(6), r = dp(6)))
        }
        hover(null)
    }

    fun hover(v: View?) {
        for (t in listOf(remove, uninstall)) {
            val on = t === v
            t.background = round(if (on) p.alarm else p.card, dp(Corner.PILL).toFloat())
            t.setTextColor(if (on) p.onAlarm else p.text)
        }
    }

    fun hit(x: Float, y: Float): View? {
        if (visibility != VISIBLE || y > bottom + dp(12)) return null
        return listOf(remove, uninstall).filter { it.visibility == VISIBLE }.find { x >= left + it.left - dp(6) && x <= left + it.right + dp(6) }
    }
}
