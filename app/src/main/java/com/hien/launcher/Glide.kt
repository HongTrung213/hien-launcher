package com.hien.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import kotlin.math.exp

/**
 * Chuyển động lò xo tắt dần, không nảy. Bắt đầu đúng bằng tốc độ của ngón tay lúc nhấc lên,
 * nên trang và ngăn ứng dụng trôi tiếp liền mạch thay vì khựng lại rồi mới chạy.
 */
class Glide(private val step: (Float) -> Unit) {
    private var anim: ValueAnimator? = null
    val running get() = anim != null
    var target = 0f
        private set

    /** [velocity] tính theo đơn vị của giá trị trên giây; [speed] càng lớn thì tới nơi càng nhanh. */
    fun start(from: Float, to: Float, velocity: Float = 0f, speed: Float = 17f, end: () -> Unit = {}) {
        stop()
        target = to
        val a = from - to
        if (a == 0f) {
            step(to)
            return end()
        }
        val w = stiffness(a, velocity, speed)
        // Vuốt ngược chiều đích thì bỏ tốc độ, để không trôi xa thêm ngoài tầm
        val v = if (velocity * a > 0) 0f else velocity.coerceIn(-w * abs(a), w * abs(a))
        val b = v + w * a
        val time = 9f / w
        anim = ValueAnimator.ofFloat(0f, time).apply {
            duration = (time * 1000).toLong()
            interpolator = LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                step(to + (a + b * t) * exp(-w * t))
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(x: Animator) {
                    if (anim !== x) return // đã bị dừng giữa chừng
                    anim = null
                    step(to)
                    end()
                }
            })
        }
        anim?.start()
    }

    /** Dừng tại chỗ, không chạy phần kết thúc. */
    fun stop() {
        val x = anim ?: return
        anim = null
        x.cancel()
    }

    companion object {
        /** Tay vuốt nhanh thì lò xo cứng hơn, để tới đích sớm mà không vượt quá. */
        fun stiffness(distance: Float, velocity: Float, speed: Float) =
            if (velocity * distance > 0) speed else maxOf(speed, abs(velocity) / abs(distance)).coerceAtMost(40f)
    }
}
