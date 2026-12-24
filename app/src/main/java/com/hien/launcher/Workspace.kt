package com.hien.launcher

import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.roundToInt

/** Các trang màn hình chính xếp ngang; bảng tin (nếu bật) là trang ngoài cùng bên trái. */
class Workspace(ctx: Context) : ViewGroup(ctx) {
    interface Callback {
        fun onPageScroll(position: Float)
        fun onSwipeUpStart(): Boolean
        fun onSwipeUpMove(dy: Float)
        fun onSwipeUpEnd(velocity: Float)
        fun onSwipeDown()
        fun onEmptyLongPress(x: Float, y: Float)
        fun onDoubleTap()
    }

    lateinit var callback: Callback
    var page = 0
        private set
    var hasFeed = false

    private val slop = ViewConfiguration.get(ctx).scaledPagingTouchSlop
    private val minFling = ViewConfiguration.get(ctx).scaledMinimumFlingVelocity * 4
    private val glide = Glide { scrollTo(it.roundToInt(), 0); notifyScroll() }
    private val fling = Fling()
    private var downX = 0f
    private var downY = 0f
    private var startScroll = 0
    private enum class Mode { NONE, PAGE, UP, DOWN, IGNORE }
    private var mode = Mode.NONE

    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (mode == Mode.NONE && !(hasFeed && page == 0)) callback.onDoubleTap()
            return true
        }
        override fun onLongPress(e: MotionEvent) {
            if (mode == Mode.NONE && !(hasFeed && page == 0)) callback.onEmptyLongPress(e.x, e.y)
        }
    })

    init { clipChildren = false }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        val h = MeasureSpec.getSize(hs)
        setMeasuredDimension(w, h)
        for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        for (i in 0 until childCount) getChildAt(i).layout(i * w, 0, (i + 1) * w, b - t)
        if (changed && w > 0) {
            glide.stop()
            scrollTo(page * w, 0)
            notifyScroll()
            layers(false)
        }
    }

    /** [velocity]: tốc độ cuộn lúc nhấc tay, điểm ảnh trên giây. */
    fun setPage(p: Int, animate: Boolean, velocity: Float = 0f) {
        page = p.coerceIn(0, (childCount - 1).coerceAtLeast(0))
        val to = page * width
        if (animate && width > 0) {
            layers(true)
            glide.start(scrollX.toFloat(), to.toFloat(), velocity) { layers(false) }
        } else {
            glide.stop()
            scrollTo(to, 0)
            notifyScroll()
            layers(false)
        }
    }

    /** Lúc đang trượt, mỗi trang là một ảnh có sẵn trong bộ nhớ đồ họa nên không phải vẽ lại từng biểu tượng. */
    private var layered = false
    private fun layers(on: Boolean) {
        if (layered == on) return
        layered = on
        val type = if (on) LAYER_TYPE_HARDWARE else LAYER_TYPE_NONE
        for (i in 0 until childCount) getChildAt(i).setLayerType(type, null)
    }

    override fun onViewAdded(child: View) {
        super.onViewAdded(child)
        child.setLayerType(if (layered) LAYER_TYPE_HARDWARE else LAYER_TYPE_NONE, null)
    }

    private fun notifyScroll() {
        val at = if (width == 0) page.toFloat() else scrollX / width.toFloat()
        if (effect != "none") for (i in 0 until childCount) transform(getChildAt(i), i - at)
        callback.onPageScroll(at)
    }

    /** Hiệu ứng chuyển trang; chỉ đổi thuộc tính vẽ nên không phải dàn lại. */
    var effect = "none"

    private fun transform(v: View, off: Float) {
        val o = off.coerceIn(-1f, 1f)
        val far = abs(o)
        v.pivotY = v.height / 2f
        when (effect) {
            "fade" -> { v.alpha = 1 - far; v.translationX = off * width * -.6f * (1 - far) }
            "zoom" -> {
                v.pivotX = v.width / 2f
                v.scaleX = 1 - far * .22f
                v.scaleY = v.scaleX
                v.alpha = 1 - far * .6f
            }
            "cube" -> {
                v.cameraDistance = width * 12f
                v.pivotX = if (o < 0) v.width.toFloat() else 0f
                v.rotationY = o * 70f
            }
        }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> begin(e)
            MotionEvent.ACTION_MOVE -> { fling.add(e); if (mode == Mode.NONE) decide(e) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> fling.clear()
        }
        return mode == Mode.PAGE || mode == Mode.UP || mode == Mode.DOWN
    }

    private fun begin(e: MotionEvent) {
        downX = e.x
        downY = e.y
        startScroll = scrollX
        mode = Mode.NONE
        fling.add(e)
        if (glide.running) {
            // Trang gần dừng hẳn thì cho chạm vào biểu tượng luôn, còn đang trôi thì giữ trang lại
            if (abs(scrollX - glide.target) < dp(24)) setPage(page, false) else {
                glide.stop()
                mode = Mode.PAGE
            }
        }
    }

    private fun decide(e: MotionEvent) {
        val dx = e.x - downX
        val dy = e.y - downY
        if (abs(dx) > slop && abs(dx) > abs(dy)) {
            mode = Mode.PAGE
            downX += if (dx > 0) slop else -slop
            startScroll = scrollX
            layers(true)
        } else if (abs(dy) > slop && abs(dy) > abs(dx) * 1.3f) {
            mode = when {
                hasFeed && page == 0 -> Mode.IGNORE
                dy < 0 -> if (callback.onSwipeUpStart()) Mode.UP else Mode.IGNORE
                else -> Mode.DOWN
            }
            downY += if (dy > 0) slop else -slop
        }
        if (mode != Mode.NONE && mode != Mode.IGNORE) parent.requestDisallowInterceptTouchEvent(true)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        gestures.onTouchEvent(e)
        // Điểm chạm xuống đã được ghi ở onInterceptTouchEvent
        if (e.actionMasked != MotionEvent.ACTION_DOWN) fling.add(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                follow(e)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // Cú vuốt nhanh có thể chỉ có một hai điểm chạm, nên điểm nhấc tay cũng phải được tính
                if (e.actionMasked == MotionEvent.ACTION_UP) follow(e)
                fling.compute()
                val vx = fling.x
                val vy = fling.y
                val cancelled = e.actionMasked == MotionEvent.ACTION_CANCEL
                when (mode) {
                    Mode.PAGE -> {
                        val w = width.coerceAtLeast(1)
                        val here = scrollX / w.toFloat()
                        val to = when {
                            cancelled -> here.roundToInt()
                            vx < -minFling -> kotlin.math.floor(here).toInt() + 1
                            vx > minFling -> kotlin.math.ceil(here).toInt() - 1
                            else -> here.roundToInt()
                        }
                        setPage(to.coerceIn(page - 1, page + 1), true, if (cancelled) 0f else -vx)
                    }
                    Mode.UP -> callback.onSwipeUpEnd(if (cancelled) 0f else vy)
                    Mode.DOWN -> if (!cancelled && (e.y - downY > dp(40) || vy > minFling)) callback.onSwipeDown()
                    else -> {}
                }
                mode = Mode.NONE
                fling.clear()
            }
        }
        return true
    }

    private fun follow(e: MotionEvent) {
        if (mode == Mode.NONE) decide(e)
        if (mode == Mode.PAGE) {
            val max = (childCount - 1).coerceAtLeast(0) * width
            var s = startScroll - (e.x - downX)
            if (s < 0) s *= .3f else if (s > max) s = max + (s - max) * .3f
            scrollTo(s.toInt(), 0)
            notifyScroll()
        } else if (mode == Mode.UP) callback.onSwipeUpMove(e.y - downY)
    }

    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        // Trình đọc màn hình hay bàn phím đưa tiêu điểm sang trang khác thì cuộn theo
        val i = indexOfChild(child)
        if (i >= 0 && i != page && !glide.running && mode == Mode.NONE) setPage(i, true)
    }
}
