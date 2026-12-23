package com.hien.launcher

import android.annotation.SuppressLint
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.ceil

/** Nơi giữ tiện ích của ứng dụng khác. Mọi lời gọi đều được bọc vì tiện ích hỏng là chuyện thường gặp. */
class Widgets(private val ctx: Context) {
    val manager: AppWidgetManager? = AppWidgetManager.getInstance(ctx)
    val host = object : AppWidgetHost(ctx.applicationContext, 1213) {
        override fun onCreateView(c: Context, id: Int, info: AppWidgetProviderInfo?): AppWidgetHostView = HostView(c)
    }
    private val views = HashMap<Int, View>()

    fun start() { safe("bật tiện ích") { host.startListening() } }
    fun stop() { safe("tắt tiện ích") { host.stopListening() } }
    fun info(id: Int): AppWidgetProviderInfo? = safe("tra tiện ích") { manager?.getAppWidgetInfo(id) }

    /** View được giữ lại giữa các lần dựng màn hình để tiện ích không nháy. */
    fun view(item: Item, onLong: (View) -> Unit): View? {
        views[item.widgetId]?.let { (it as HostView).onLong = onLong; return it }
        val info = info(item.widgetId) ?: return null
        val v = safe("tạo tiện ích") { host.createView(ctx, item.widgetId, info) as HostView } ?: return null
        v.onLong = onLong
        views[item.widgetId] = v
        return v
    }

    fun resized(id: Int, wDp: Int, hDp: Int) {
        val o = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, wDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, wDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, hDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, hDp)
        }
        safe("đổi cỡ tiện ích") { manager?.updateAppWidgetOptions(id, o) }
    }

    fun delete(id: Int) {
        views.remove(id)?.detach()
        safe("xóa tiện ích") { host.deleteAppWidgetId(id) }
    }

    /** Dọn các mã tiện ích không còn nằm trên màn hình. */
    fun sweep(used: Set<Int>) {
        val ids = safe("liệt kê tiện ích") { host.appWidgetIds } ?: return
        ids.filter { it !in used }.forEach(::delete)
    }

    fun span(info: AppWidgetProviderInfo, cellW: Int, cellH: Int, cols: Int, rows: Int): Pair<Int, Int> {
        val w = ceil(info.minWidth / cellW.coerceAtLeast(1).toDouble()).toInt().coerceIn(1, cols)
        val h = ceil(info.minHeight / cellH.coerceAtLeast(1).toDouble()).toInt().coerceIn(1, rows)
        return w to h
    }

    /** Khung chứa tiện ích, tự nhận biết nhấn giữ mà không cướp thao tác chạm của tiện ích. */
    @SuppressLint("ViewConstructor")
    class HostView(c: Context) : AppWidgetHostView(c) {
        var onLong: ((View) -> Unit)? = null
        private val slop = ViewConfiguration.get(c).scaledTouchSlop
        private var dx = 0f
        private var dy = 0f
        private var fired = false
        private val task = Runnable {
            if (isAttachedToWindow) {
                fired = true
                onLong?.invoke(this)
            }
        }

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            watch(e)
            return fired
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            watch(e)
            return true
        }

        private fun watch(e: MotionEvent) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fired = false
                    dx = e.x
                    dy = e.y
                    removeCallbacks(task)
                    postDelayed(task, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> if (abs(e.x - dx) > slop || abs(e.y - dy) > slop) removeCallbacks(task)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(task)
            }
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(task)
            super.onDetachedFromWindow()
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            // Bố cục của tiện ích do ứng dụng khác gửi sang; lỗi của nó không được làm sập launcher
            try {
                super.onLayout(changed, l, t, r, b)
            } catch (e: RuntimeException) {
                android.util.Log.w("Hien", "tiện ích lỗi khi dàn trang: $e")
                post { safe("hiện khung lỗi") { updateAppWidget(null) } }
            }
        }
    }
}
