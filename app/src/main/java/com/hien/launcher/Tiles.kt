package com.hien.launcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.util.Calendar

object Time {
    private val DAYS = arrayOf("Chủ Nhật", "Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy")
    fun weekday(c: Calendar) = DAYS[c.get(Calendar.DAY_OF_WEEK) - 1]
    fun date(c: Calendar) = "${weekday(c)}, ${c.get(Calendar.DAY_OF_MONTH)} tháng ${c.get(Calendar.MONTH) + 1}"
    fun both(c: Calendar) = "${weekday(c)} ${c.get(Calendar.DAY_OF_MONTH)}/${c.get(Calendar.MONTH) + 1}, âm lịch ${Lunar.of(c).short}"
    fun clock(ctx: Context, c: Calendar): String {
        val h = c.get(Calendar.HOUR_OF_DAY)
        val shown = if (DateFormat.is24HourFormat(ctx)) "%02d".format(h) else "${if (h % 12 == 0) 12 else h % 12}"
        return "$shown:%02d".format(c.get(Calendar.MINUTE))
    }
    fun greeting(hour: Int) = when (hour) {
        in 4..10 -> "Chào buổi sáng"
        in 11..12 -> "Chào buổi trưa"
        in 13..17 -> "Chào buổi chiều"
        else -> "Chào buổi tối"
    }
}

fun Context.open(i: Intent, fail: String = "Không có ứng dụng phù hợp"): Boolean {
    val ok = safe("mở") { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } != null
    if (!ok) toast(this, fail)
    return ok
}

/** Đồng hồ lớn bên trái, thời tiết bên phải, dòng ngày dương và âm lịch bên dưới. */
class ClockTile(ctx: Context, color: Int, shadow: Boolean, private val pickCity: () -> Unit) : LinearLayout(ctx) {
    private val style = Prefs.clockStyle
    private val time = ctx.label("", 64, color, if (style == 2) Font.bold(ctx) else Font.light(ctx))
    private val date = ctx.label("", 15, color, Font.medium(ctx))
    private val temp = ctx.label("", if (style == 1) 15 else 30, color, if (style == 1) Font.medium(ctx) else Font.light(ctx))
    private val sky = ctx.label("", 13, color, Font.medium(ctx))
    private val skyIcon = ctx.icon(R.drawable.ic_partly, color)
    private val weather = LinearLayout(ctx)

    init {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), 0, dp(12), 0)
        val left = ctx.column {
            addView(time)
            if (style != 1) addView(date, lp(WRAP, WRAP, l = dp(2))) else {
                // Kiểu ở giữa: thời tiết nằm cùng dòng với ngày
                gravity = Gravity.CENTER_HORIZONTAL
                time.gravity = Gravity.CENTER_HORIZONTAL
                addView(ctx.row {
                    addView(date)
                    addView(weather, lp(WRAP, WRAP, l = dp(12)))
                }, lp(WRAP, WRAP))
            }
        }
        time.fontFeatureSettings = "tnum"
        time.setOnClickListener { ctx.open(Intent(AlarmClock.ACTION_SHOW_ALARMS), "Không tìm thấy ứng dụng đồng hồ") }
        date.setOnClickListener {
            ctx.open(Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath("${System.currentTimeMillis()}").build()), "Không tìm thấy ứng dụng lịch")
        }
        addView(left, lp(0, WRAP, 1f))
        weather.orientation = VERTICAL
        weather.gravity = if (style == 1) Gravity.CENTER else Gravity.END
        val s = dp(if (style == 1) 18 else 28)
        weather.addView(ctx.row {
            addView(skyIcon, lp(s, s, r = dp(6)))
            addView(temp)
        }, lp(WRAP, WRAP))
        if (style != 1) weather.addView(sky, lp(WRAP, WRAP, t = dp(4)))
        weather.minimumHeight = dp(if (style == 1) 32 else 48)
        weather.setOnClickListener { pickCity() }
        if (style != 1) addView(weather, lp(WRAP, WRAP, l = dp(8)))
        if (shadow) for (v in listOf(time, date, temp, sky)) v.setShadowLayer(dp(3).toFloat(), 0f, dp(.75).toFloat(), 0x4D000000)
        update()
    }

    /** Ô thấp hoặc hẹp thì thu chữ lại và nhường chỗ cho giờ. */
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val d = resources.displayMetrics.density
        post {
            time.textSize = minOf(64f, h / d * .62f, w / d * .22f).coerceAtLeast(20f)
            date.textSize = if (h / d < 74 || w / d < 240) 12f else 15f
            weather.visibility = if (w / d < 240 || !Prefs.clockWeather) View.GONE else View.VISIBLE
        }
    }

    fun update() {
        val c = Calendar.getInstance()
        time.text = Time.clock(context, c)
        date.text = if (Prefs.clockLunar) Time.both(c) else Time.date(c)
        if (!Prefs.clockWeather) return
        val w = Weather.now
        when {
            w != null -> {
                skyIcon.visibility = View.VISIBLE
                skyIcon.setImageResource(Weather.icon(w))
                temp.visibility = View.VISIBLE
                temp.text = "${w.temp}°"
                sky.text = Prefs.city
                weather.contentDescription = "${Prefs.city}: ${w.temp} độ, ${Weather.describe(w.code)}"
            }
            else -> {
                skyIcon.visibility = if (Prefs.city.isEmpty()) View.VISIBLE else View.GONE
                temp.visibility = View.GONE
                sky.text = Prefs.city.ifEmpty { "Thời tiết" }
                weather.contentDescription = if (Prefs.city.isEmpty()) "Chọn thành phố để xem thời tiết" else "${Prefs.city}: chưa có dữ liệu thời tiết"
            }
        }
    }
}

/** Thanh tìm kiếm trên màn hình chính; chạm là mở ngăn ứng dụng với bàn phím sẵn sàng. */
class SearchTile(ctx: Context, p: Palette, click: () -> Unit) : FrameLayout(ctx) {
    init {
        val bar = ctx.row {
            setPadding(dp(16), 0, dp(16), 0)
            background = ctx.ripple(p.card, dp(25).toFloat(), p.dark)
            addView(ctx.icon(R.drawable.ic_search, p.text), lp(dp(22), dp(22), r = dp(12)))
            addView(ctx.label("Tìm ứng dụng hoặc trên web", 15, p.dim), lp(0, WRAP, 1f))
            setOnClickListener { click() }
            contentDescription = "Tìm ứng dụng hoặc trên web"
        }
        addView(bar, LayoutParams(MATCH, dp(50), Gravity.CENTER).apply { setMargins(dp(8), 0, dp(8), 0) })
    }
}

fun Context.webSearch(q: String) {
    val i = Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (safe("tìm trên web") { startActivity(i) } == null)
        open(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))), "Không có trình duyệt")
}
