package com.hien.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import kotlin.math.abs

/**
 * Dock: mặc định chỉ là một hàng ứng dụng. Bật hai nấc thì vuốt lên thấy hàng thứ hai và các nút nhanh.
 * Cả khối luôn được dựng sẵn, chỉ trượt lên xuống nên không phải dàn lại khi kéo.
 */
class Dock(ctx: Context, private val p: Palette, val grid: CellLayout) : LinearLayout(ctx) {
    /** Kéo lên khi dock đã mở hết (hoặc không cho mở) thì chuyển sang ngăn ứng dụng. */
    lateinit var drawer: Workspace.Callback
    val expandable = Prefs.dockExpand
    private val handle = FrameLayout(ctx)
    val quick = LinearLayout(ctx)
    private val panel = GradientDrawable()
    var onProgress: (Float) -> Unit = {}
    var bottomInset = 0
        set(v) {
            field = v
            setPadding(0, 0, 0, v)
            requestLayout()
        }

    /** 0 là thu gọn, 1 là mở hết. */
    var progress = 0f
        private set
    private var anim: ValueAnimator? = null
    val cell = dp(if (Prefs.dockLabels) 84 else 72)
    private val lip = dp(if (expandable) 18 else 8)
    val expanded get() = progress > .5f

    init {
        orientation = VERTICAL
        background = panel.apply {
            val r = dp(26).toFloat()
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        isClickable = true // chạm vào khoảng trống của dock không lọt xuống hình nền
        handle.addView(android.view.View(ctx).apply { background = round(ColorUtils.setAlphaComponent(p.dim, 0x99), dp(2).toFloat()) },
            FrameLayout.LayoutParams(dp(28), dp(4), Gravity.CENTER))
        handle.contentDescription = if (expandable) "Mở rộng dock" else "Mở ngăn ứng dụng"
        handle.setOnClickListener { if (expandable) settle(!expanded) else { if (drawer.onSwipeUpStart()) drawer.onSwipeUpEnd(-9999f) } }
        handle.visibility = if (expandable) VISIBLE else INVISIBLE
        addView(handle, lp(MATCH, lip))
        grid.fixedCell = cell
        grid.setPadding(dp(10), 0, dp(10), 0)
        addView(grid, lp(MATCH, WRAP))
        quick.setPadding(dp(10), dp(4), dp(10), dp(12))
        addView(quick, lp(MATCH, WRAP))
        quick.visibility = if (expandable) VISIBLE else GONE
    }

    /** Phần dock luôn thấy ở cuối màn hình, tính cả thanh điều hướng. */
    val collapsedHeight get() = lip + cell + dp(4) + bottomInset
    private val travel get() = (height - collapsedHeight).coerceAtLeast(1)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        apply(progress)
    }

    private fun apply(v: Float) {
        progress = v.coerceIn(0f, 1f)
        translationY = travel * (1 - progress)
        // Càng mở càng đục, để biểu tượng phía sau không lẫn vào hàng thứ hai
        val rest = 255 * Prefs.dockAlpha / 100
        panel.setColor(ColorUtils.setAlphaComponent(p.card, rest + ((0xFA - rest) * progress).toInt()))
        onProgress(progress)
        for (i in 0 until grid.childCount) grid.getChildAt(i).let {
            if ((it.layoutParams as CellLayout.LP).item.y > 0) reveal(it)
        }
        reveal(quick)
        handle.contentDescription = if (!expandable) "Mở ngăn ứng dụng" else if (expanded) "Thu gọn dock" else "Mở rộng dock"
    }

    private fun reveal(v: android.view.View) {
        v.alpha = progress
        if (v !== quick || expandable) v.visibility = if (progress > .02f) VISIBLE else INVISIBLE
    }

    fun refresh() = apply(progress)

    fun settle(open: Boolean, animate: Boolean = true) {
        anim?.cancel()
        val to = if (open && expandable) 1f else 0f
        if (!animate) return apply(to)
        anim = ValueAnimator.ofFloat(progress, to).apply {
            duration = 260
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener { apply(it.animatedValue as Float) }
            start()
        }
    }

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downY = 0f
    private var downX = 0f
    private var from = 0f
    private var toDrawer = false
    private var dragging = false
    private var blocked = false
    private val fling = Fling()

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) start(e)
        else if (e.actionMasked == MotionEvent.ACTION_MOVE && !dragging) decide(e)
        return dragging
    }

    private fun start(e: MotionEvent) {
        downX = e.rawX
        downY = e.rawY
        dragging = false
        blocked = false
        fling.clear()
    }

    private fun decide(e: MotionEvent) {
        val dy = e.rawY - downY
        if (blocked || abs(dy) < slop || abs(dy) < abs(e.rawX - downX)) return
        toDrawer = dy < 0 && (!expandable || progress > .98f)
        if ((toDrawer && !drawer.onSwipeUpStart()) || (!toDrawer && !expandable)) {
            blocked = true
            return
        }
        dragging = true
        anim?.cancel()
        from = progress
        downY += if (dy > 0) slop else -slop
        parent.requestDisallowInterceptTouchEvent(true)
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        // Dock tự di chuyển trong lúc kéo nên tốc độ phải đo theo tọa độ màn hình
        fling.add(e, screen = true)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> follow(e)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (e.actionMasked == MotionEvent.ACTION_UP) follow(e)
                fling.compute()
                val vy = fling.y
                if (dragging) {
                    if (toDrawer) drawer.onSwipeUpEnd(vy)
                    else settle(if (abs(vy) > dp(300)) vy < 0 else progress > .5f)
                }
                dragging = false
                fling.clear()
            }
        }
        return true
    }

    private fun follow(e: MotionEvent) {
        if (!dragging) decide(e)
        if (dragging) if (toDrawer) drawer.onSwipeUpMove(e.rawY - downY) else apply(from - (e.rawY - downY) / travel)
    }
}
