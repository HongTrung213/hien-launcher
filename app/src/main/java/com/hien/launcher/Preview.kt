package com.hien.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import java.util.Calendar

/** Màn hình chính thu nhỏ ở đầu trang cài đặt, vẽ bằng ứng dụng thật của người dùng và đổi ngay theo từng tùy chọn. */
@SuppressLint("ViewConstructor")
class HomePreview(ctx: Context, private val p: Palette) : View(ctx) {
    private val home: List<Item>
    private val dock: List<Item>
    private val pics = HashMap<String, Bitmap>()
    private val light = Palette.wallpaperIsLight(ctx)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val search = ctx.getDrawable(R.drawable.ic_search)!!.mutate()

    init {
        val all = LayoutStore(ctx).also { it.load() }.items
        fun real(l: List<Item>) = l.filter { it.type == Type.APP }.distinctBy { it.key }
        val low = real(all.filter { it.page == DOCK }.sortedWith(compareBy({ it.y }, { it.x })))
        val more = Apps.all.map { Item(Type.APP, it.key, it.label) }
        dock = (low + more).distinctBy { it.key }.take(7)
        home = (real(all.filter { it.page >= 0 }.sortedWith(compareBy({ it.page }, { it.y }, { it.x }))) + more).distinctBy { it.key }.take(14)
        background = Palette.backdrop(ctx).apply { cornerRadius = dp(24).toFloat() }
        clipToOutline = true
        contentDescription = "Xem trước màn hình chính"
        reload()
    }

    /** Hình dạng, kiểu màu hay gói biểu tượng vừa đổi. */
    fun reload() {
        for (i in home + dock) IconCache.load(i) { pics[i.key] = it; invalidate() }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val k = w / resources.displayMetrics.widthPixels
        fun u(v: Number) = dp(v) * k
        val ink = if (light) 0xFF17202B.toInt() else -1
        fun text(s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align = Paint.Align.LEFT, bold: Boolean = false) {
            paint.color = color
            paint.textSize = size
            paint.textAlign = align
            paint.typeface = if (bold) Font.bold(context) else Font.medium(context)
            c.drawText(s, x, y, paint)
        }
        val now = Calendar.getInstance()
        text(Time.clock(context, now), u(22), u(56), u(42), ink)
        text("${Time.date(now)}  ·  ${Lunar.of(now).short} âm", u(22), u(78), u(13), ink)
        paint.color = ColorUtils.setAlphaComponent(p.card, 0xE6)
        c.drawRoundRect(u(18), u(92), w - u(18), u(132), u(20), u(20), paint)
        search.setTint(p.accent)
        search.setBounds(u(32).toInt(), u(102).toInt(), u(52).toInt(), u(122).toInt())
        search.draw(c)
        text("Tìm ứng dụng hoặc trên web", u(64), u(117), u(13), p.dim)

        // Dock
        val labels = Prefs.dockLabels
        val dockH = u((if (labels) 84 else 72) + if (Prefs.dockExpand) 18 else 8)
        val top = height - dockH
        if (Prefs.dockAlpha > 0) {
            paint.color = ColorUtils.setAlphaComponent(p.card, 255 * Prefs.dockAlpha / 100)
            c.drawRoundRect(u(8), top, w - u(8), height + u(40), u(26), u(26), paint)
        }
        if (Prefs.dockExpand) {
            paint.color = ColorUtils.setAlphaComponent(p.dim, 0x99)
            c.drawRoundRect(w / 2 - u(14), top + u(7), w / 2 + u(14), top + u(11), u(2), u(2), paint)
        }
        val solid = Prefs.dockAlpha >= 50
        fun rowOf(list: List<Item>, cols: Int, y: Float, h: Float, name: Boolean, color: Int) {
            val edge = u(18)
            val cw = (w - 2 * edge) / cols
            val s = minOf(u(56) * Prefs.iconSize / 100f, w / cols * .82f)
            val ts = resources.displayMetrics.scaledDensity * Prefs.labelSize * k
            val y0 = y + (h - s - if (name) ts + u(8) else 0f) / 2
            for ((i, a) in list.take(cols).withIndex()) {
                val x = edge + cw * (i + .5f)
                paint.color = -1
                pics[a.key]?.let { c.drawBitmap(it, null, RectF(x - s / 2, y0, x + s / 2, y0 + s), paint) }
                if (!name) continue
                paint.textSize = ts
                paint.typeface = Font.medium(context)
                val fit = android.text.TextUtils.ellipsize(a.title, android.text.TextPaint(paint), cw - u(4), android.text.TextUtils.TruncateAt.END).toString()
                text(fit, x, y0 + s + ts + u(4), ts, color, Paint.Align.CENTER)
            }
        }
        rowOf(dock, Prefs.dockCols, top + u(if (Prefs.dockExpand) 18 else 8), u(if (labels) 84 else 72), labels, if (solid) p.text else ink)

        // Các hàng ứng dụng lấp phần còn lại, đúng tỉ lệ hàng đang chọn
        val screen = resources.displayMetrics.heightPixels * k
        val rowH = ((screen - dockH - u(60)) / Prefs.rows).coerceAtLeast(u(60))
        val from = u(140)
        val room = top - u(14) - from
        val n = (room / rowH).toInt().coerceIn(1, 2)
        for (r in 0 until n) rowOf(home.drop(r * Prefs.cols), Prefs.cols, from + r * rowH + (room - n * rowH).coerceAtLeast(0f) / 2, minOf(rowH, room), Prefs.labels, ink)
        if (Prefs.dots) for (i in 0..2) {
            paint.color = ColorUtils.setAlphaComponent(ink, if (i == 0) 255 else 130)
            val x = w / 2 + (i - 1) * u(14)
            c.drawRoundRect(x - u(if (i == 0) 6 else 3), top - u(12), x + u(if (i == 0) 6 else 3), top - u(6), u(3), u(3), paint)
        }
    }
}

/** Ba kiểu dock, vẽ thành hình nhỏ để nhìn là biết. */
@SuppressLint("ViewConstructor")
class DockSketch(ctx: Context, private val p: Palette, private val kind: Int) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val s = w * .15f
        val rows = if (kind == 2) 2 else 1
        val top = h - rows * (s + dp(6)) - dp(if (kind == 2) 12 else 8)
        if (kind > 0) {
            paint.color = p.card
            c.drawRoundRect(dp(4).toFloat(), top, w - dp(4), h + dp(20), dp(10).toFloat(), dp(10).toFloat(), paint)
        }
        if (kind == 2) {
            paint.color = p.dim
            c.drawRoundRect(w / 2 - dp(6), top + dp(4), w / 2 + dp(6), top + dp(6), dp(1).toFloat(), dp(1).toFloat(), paint)
        }
        paint.color = p.accent
        for (r in 0 until rows) for (i in 0..3) {
            val x = w * (.17f + i * .22f) - s / 2
            val y = top + dp(if (kind == 2) 10 else 6) + r * (s + dp(6))
            paint.alpha = if (r == 0) 255 else 130
            c.drawRoundRect(x, y, x + s, y + s, s * .24f, s * .24f, paint)
        }
    }
}

/** Các khối dựng sẵn cho trang cài đặt. */
class Blocks(private val ctx: Context, private val p: Palette) {
    class Tile(val icon: Int, val name: String, val on: Boolean? = null, val run: () -> Unit)

    /** Lưới nút lớn. [Tile.on] khác null là công tắc: bật thì tô màu nhấn. */
    fun tiles(list: List<Tile>, cols: Int = 4) = ctx.column {
        for (line in list.chunked(cols)) addView(ctx.row {
            for (i in 0 until cols) {
                val t = line.getOrNull(i)
                addView(if (t == null) View(ctx) else ctx.column {
                    gravity = Gravity.CENTER_HORIZONTAL
                    val on = t.on == true
                    background = ctx.ripple(if (on) p.accent else p.card, dp(20).toFloat(), p.dark)
                    setPadding(dp(4), dp(14), dp(4), dp(10))
                    addView(ctx.icon(t.icon, if (on) p.onAccent else p.accent), lp(dp(26), dp(26)))
                    addView(ctx.label(t.name, 12, if (on) p.onAccent else p.text, Font.medium(ctx), 2).apply { gravity = Gravity.CENTER; minLines = 2 }, lp(MATCH, WRAP, t = dp(8)))
                    contentDescription = t.name
                    if (t.on != null) ViewCompat.setStateDescription(this, if (on) "Đang bật" else "Đang tắt")
                    setOnClickListener { t.run() }
                }, lp(0, WRAP, 1f, l = dp(4), r = dp(4)))
            }
        }, lp(MATCH, WRAP, b = dp(8)))
    }

    /** Hàng lựa chọn có hình; cái đang chọn có viền màu nhấn. */
    fun pictures(options: List<Pair<View, String>>, at: Int, height: Int, pick: (Int) -> Unit) = ctx.row {
        setPadding(dp(8), dp(2), dp(8), dp(10))
        options.forEachIndexed { i, (v, name) ->
            addView(ctx.column {
                gravity = Gravity.CENTER_HORIZONTAL
                background = ctx.ripple(0, dp(16).toFloat(), p.dark)
                setPadding(dp(2), dp(4), dp(2), dp(6))
                addView(FrameLayout(ctx).apply {
                    background = round(if (i == at) p.soft else p.ground, dp(16).toFloat(), p.accent, if (i == at) dp(2) else 0)
                    clipToOutline = true
                    addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
                }, lp(MATCH, height))
                addView(ctx.label(name, 12, if (i == at) p.accent else p.text, Font.medium(ctx), 2).apply { gravity = Gravity.CENTER; minLines = if (options.any { it.second.length > 11 }) 2 else 1 }, lp(MATCH, WRAP, t = dp(6)))
                contentDescription = name
                ViewCompat.setStateDescription(this, if (i == at) "Đang chọn" else null)
                setOnClickListener { pick(i) }
            }, lp(0, WRAP, 1f, l = dp(3), r = dp(3)))
        }
    }

    fun chips(names: List<String>, at: Int, pick: (Int) -> Unit) = ctx.row {
        background = round(p.field, dp(16).toFloat())
        setPadding(dp(3), dp(3), dp(3), dp(3))
        names.forEachIndexed { i, n ->
            addView(ctx.label(n, 13, if (i == at) p.onAccent else p.text, Font.medium(ctx)).apply {
                gravity = Gravity.CENTER
                setPadding(dp(4), 0, dp(4), 0)
                background = ctx.ripple(if (i == at) p.accent else 0, dp(13).toFloat(), p.dark)
                ViewCompat.setStateDescription(this, if (i == at) "Đang chọn" else null)
                setOnClickListener { pick(i) }
            }, lp(0, dp(42), 1f))
        }
    }

    /** Thanh trượt đi qua từng giá trị trong [steps]; [change] chạy ngay khi kéo. */
    fun slider(title: String, steps: List<Int>, now: Int, name: (Int) -> String, change: (Int) -> Unit) = ctx.column {
        setPadding(dp(16), dp(12), dp(16), dp(6))
        val value = ctx.label(name(now), 14, p.accent, Font.bold(ctx))
        addView(ctx.row {
            addView(ctx.label(title, 16, p.text), lp(0, WRAP, 1f))
            addView(value)
        })
        addView(SeekBar(ctx).apply {
            max = steps.lastIndex
            progress = steps.indices.minBy { kotlin.math.abs(steps[it] - now) }
            progressTintList = ColorStateList.valueOf(p.accent)
            thumbTintList = ColorStateList.valueOf(p.accent)
            progressBackgroundTintList = ColorStateList.valueOf(p.dim)
            contentDescription = title
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, i: Int, user: Boolean) {
                    value.text = name(steps[i])
                    if (user) change(steps[i])
                }
                override fun onStartTrackingTouch(s: SeekBar) = s.parent.requestDisallowInterceptTouchEvent(true)
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }, lp(MATCH, dp(44), l = -dp(8), r = -dp(8)))
    }

    /** Dải tiện ích cuộn ngang. */
    fun strip(list: List<Tile>) = HorizontalScrollView(ctx).apply {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        addView(ctx.row {
            for (t in list) addView(ctx.column {
                background = ctx.ripple(p.card, dp(20).toFloat(), p.dark)
                setPadding(dp(14), dp(14), dp(14), dp(12))
                addView(ctx.icon(t.icon, p.accent), lp(dp(28), dp(28)))
                addView(ctx.label(t.name, 13, p.text, Font.medium(ctx), 2).apply { minLines = 2; gravity = Gravity.BOTTOM }, lp(MATCH, WRAP, t = dp(12)))
                contentDescription = t.name
                setOnClickListener { t.run() }
            }, lp(dp(118), WRAP, r = dp(8)))
        })
    }

    fun image() = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_INSIDE; setPadding(dp(4), dp(4), dp(4), dp(4)) }
    private fun dp(v: Number) = ctx.dp(v)
}
