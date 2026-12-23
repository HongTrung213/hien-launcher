package com.hien.launcher

import android.view.MotionEvent
import android.view.VelocityTracker

/** Đo tốc độ vuốt. Quá ít điểm chạm thì phép ngoại suy có thể ra ngược chiều, nên khi đó trả về 0 để xét theo vị trí. */
class Fling {
    private var tracker: VelocityTracker? = null
    private var samples = 0
    var x = 0f
        private set
    var y = 0f
        private set

    /** [screen]: đo theo tọa độ màn hình, cần cho những khối tự di chuyển trong lúc kéo. */
    fun add(e: MotionEvent, screen: Boolean = false) {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) clear()
        val t = tracker ?: VelocityTracker.obtain().also { tracker = it }
        if (e.actionMasked == MotionEvent.ACTION_MOVE) samples += 1 + e.historySize
        if (screen) {
            val c = MotionEvent.obtain(e)
            c.offsetLocation(e.rawX - e.x, e.rawY - e.y)
            t.addMovement(c)
            c.recycle()
        } else t.addMovement(e)
    }

    fun compute() {
        val t = tracker
        if (t == null || samples < 3) {
            x = 0f
            y = 0f
            return
        }
        t.computeCurrentVelocity(1000)
        x = t.xVelocity
        y = t.yVelocity
    }

    fun clear() {
        tracker?.recycle()
        tracker = null
        samples = 0
    }
}
