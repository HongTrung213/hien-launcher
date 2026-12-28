package com.hien.launcher

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import java.util.Calendar

/** Bảng thời tiết: lúc này, từng giờ trong một ngày tới và bảy ngày. */
@SuppressLint("ViewConstructor", "SetTextI18n")
class WeatherPanel(host: LauncherActivity, private val p: Palette, w: Weather.Now) : Overlay(host, SCRIM) {
    init {
        val card = host.column {
            background = round(p.ground, dp(Corner.SHEET).toFloat())
            setPadding(dp(20), dp(16), dp(20), dp(20))
            isClickable = true
            clipToPadding = false // dải từng giờ cuộn sát hai mép thẻ
            clipToOutline = true
        }
        card.addView(host.row {
            addView(host.label(Prefs.city, 22, p.text, Font.bold(host)), lp(0, WRAP, 1f))
            addView(host.pill("Đổi nơi", p) { close(); host.pickCity() }, lp(WRAP, dp(48)))
        })
        card.addView(host.row {
            addView(host.label("${w.temp}°", 60, p.text, Font.light(host)))
            addView(host.icon(Weather.icon(w), p.accent).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER }, lp(dp(48), dp(48), l = dp(14), r = dp(14)))
            addView(host.column {
                addView(host.label(Weather.describe(w.code), 16, p.text, Font.medium(host), 2))
                addView(host.label("${w.min}° đến ${w.max}°", 14, p.dim), lp(WRAP, WRAP, t = dp(4)))
            }, lp(0, WRAP, 1f))
        }, lp(MATCH, WRAP, t = dp(4)))
        if (w.feels != null) card.addView(host.label("Cảm giác như ${w.feels}°, độ ẩm ${w.humidity}%, gió ${w.wind} km/h", 14, p.dim, lines = 2), lp(MATCH, WRAP, t = dp(8)))
        Weather.advice(w)?.let { card.addView(host.row {
            background = round(p.soft, dp(Corner.INNER).toFloat())
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addView(host.icon(R.drawable.ic_info, p.onSoft), lp(dp(20), dp(20), r = dp(10)))
            addView(host.label(it, 14, p.onSoft, Font.medium(host), 2), lp(0, WRAP, 1f))
        }, lp(MATCH, WRAP, t = dp(12))) }

        if (w.hours.isNotEmpty()) card.addView(HorizontalScrollView(host).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            addView(Hours(w.hours))
        }, lp(MATCH, WRAP, l = -dp(20), t = dp(16), r = -dp(20)))

        val low = w.days.minOfOrNull { it.min } ?: 0
        val high = (w.days.maxOfOrNull { it.max } ?: 1).coerceAtLeast(low + 1)
        val week = host.column {
            background = round(p.card, dp(Corner.CARD).toFloat())
            setPadding(dp(16), dp(8), dp(12), dp(8))
        }
        if (w.days.isNotEmpty()) card.addView(week, lp(MATCH, WRAP, l = -dp(8), t = dp(12), r = -dp(8)))
        w.days.forEachIndexed { i, d ->
            week.addView(host.row {
                minimumHeight = dp(40)
                addView(host.label(if (i == 0) "Hôm nay" else Time.weekday(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, i) }), 16, p.text, if (i == 0) Font.medium(host) else Font.regular(host)), lp(dp(82), WRAP))
                addView(host.icon(Weather.icon(d.code, true), p.accent, Weather.describe(d.code)), lp(dp(22), dp(22)))
                addView(host.label(if (d.rain >= 10) "${d.rain}%" else "", 14, p.dim).apply { gravity = Gravity.CENTER }, lp(dp(46), WRAP))
                addView(host.label("${d.min}°", 14, p.dim).apply { gravity = Gravity.END }, lp(dp(30), WRAP))
                addView(Range((d.min - low) / (high - low).toFloat(), (d.max - low) / (high - low).toFloat()), lp(0, dp(6), 1f, l = dp(10), r = dp(10)))
                addView(host.label("${d.max}°", 14, p.text, Font.medium(host)), lp(dp(30), WRAP))
            }, lp(MATCH, WRAP))
        }
        if (w.days.isEmpty()) card.addView(host.label("Dự báo các ngày tới sẽ hiện khi có mạng.", 14, p.dim, lines = 2), lp(MATCH, WRAP, t = dp(16)))
        addView(ScrollView(host).apply {
            isVerticalScrollBarEnabled = false
            addView(card)
        }, LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(12), host.insetTop + dp(8), dp(12), host.insetBottom + dp(12)) })
        card.translationY = dp(60).toFloat()
        card.animate().translationY(0f).setDuration(Motion.ENTER).setInterpolator(EASE).start()
    }

    /** Khoảng nhiệt độ của một ngày so với cả tuần. */
    private inner class Range(private val from: Float, private val to: Float) : View(host) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            val r = height / 2f
            paint.color = p.field
            c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
            paint.color = p.accent
            c.drawRoundRect(from * (width - height), 0f, to * (width - height) + height, height.toFloat(), r, r, paint)
        }
    }

    /** Đường nhiệt độ theo giờ, kèm biểu tượng và khả năng mưa. */
    private inner class Hours(private val list: List<Weather.Hour>) : View(host) {
        private val step = dp(54)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.accent; style = Paint.Style.STROKE; strokeWidth = dp(2.5).toFloat(); strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.accent }
        private val icons = list.map { h -> androidx.core.content.ContextCompat.getDrawable(host, Weather.icon(h.code, h.day))!!.mutate().apply { setTint(p.text) } }
        private val curve = Path()
        private val low = list.minOf { it.temp }
        private val high = list.maxOf { it.temp }
        private fun x(i: Int) = dp(20) + step * i + step / 2f
        private fun y(i: Int) = dp(44) + dp(34) * (1 - (list[i].temp - low) / (high - low).coerceAtLeast(1).toFloat())

        init {
            for (i in list.indices) if (i == 0) curve.moveTo(x(0), y(0)) else {
                val m = (x(i - 1) + x(i)) / 2
                curve.cubicTo(m, y(i - 1), m, y(i), x(i), y(i))
            }
            contentDescription = "Từng giờ: " + list.filterIndexed { i, _ -> i % 3 == 0 }.joinToString { "${it.hour} giờ ${it.temp} độ" }
        }

        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(step * list.size + dp(40), dp(150))

        private fun write(c: Canvas, s: String, x: Float, y: Float, sp: Float, color: Int, face: android.graphics.Typeface) {
            text.textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)
            text.color = color
            text.typeface = face
            c.drawText(s, x, y, text)
        }

        override fun onDraw(c: Canvas) {
            c.drawPath(curve, line)
            list.forEachIndexed { i, h ->
                c.drawCircle(x(i), y(i), dp(3.5).toFloat(), dot)
                write(c, "${h.temp}°", x(i), y(i) - dp(10), 14f, p.text, Font.medium(host))
                val s = dp(11)
                icons[i].setBounds((x(i) - s).toInt(), dp(90), (x(i) + s).toInt(), dp(112))
                icons[i].draw(c)
                if (h.rain >= 10) write(c, "${h.rain}%", x(i), dp(126).toFloat(), 12f, p.accent, Font.medium(host))
                write(c, if (i == 0) "Bây giờ" else "${h.hour}h", x(i), dp(144).toFloat(), 12f, p.dim, Font.regular(host))
            }
        }
    }
}
