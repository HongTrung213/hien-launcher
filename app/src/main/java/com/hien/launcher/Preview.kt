package com.hien.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.LayerDrawable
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

/** Màn hình chính thu nhỏ ở đầu trang cài đặt: nằm thẳng trên hình nền thật, vẽ bằng ứng dụng thật và đổi ngay theo từng tùy chọn. */
@SuppressLint("ViewConstructor")
class HomePreview(ctx: Context) : View(ctx) {
    private var p = Palette(ctx)
    private var glass = Palette(ctx, onWall = true)
    private var home = emptyList<Item>()
    private var dock = emptyList<Item>()
    private val pics = HashMap<String, Bitmap>()
    private var light = false
    private var blocks = emptyList<Builtin>()
    private var tile: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val search = ctx.getDrawable(R.drawable.ic_search)!!.mutate()

    init {
        contentDescription = "Xem trước màn hình chính"
        reload()
    }

    /** Bố cục, màu, hình dạng hay gói biểu tượng vừa đổi. */
    fun reload() {
        p = Palette(context)
        glass = Palette(context, onWall = true)
        light = Palette.wallpaperIsLight(context)
        val all = LauncherActivity.current?.layout?.takeIf { it.isNotEmpty() } ?: LayoutStore(context).also { it.load() }.items
        blocks = all.filter { it.type in Builtin.TYPES }.sortedWith(compareBy({ it.page }, { it.y })).mapNotNull { i -> Builtin.entries.find { it.type == i.type } }.distinct()
        tile = blocks.firstOrNull { it != Builtin.CLOCK && it != Builtin.SEARCH }?.let { LauncherActivity.current?.tilePicture(it, resources.displayMetrics.widthPixels * 3 / 4) }
        fun real(l: List<Item>) = l.filter { it.type == Type.APP }.distinctBy { it.key }
        val low = real(all.filter { it.page == DOCK }.sortedWith(compareBy({ it.y }, { it.x })))
        val more = Apps.all.map { Item(Type.APP, it.key, it.label) }
        dock = (low + more).distinctBy { it.key }.take(7)
        home = (real(all.filter { it.page >= 0 }.sortedWith(compareBy({ it.page }, { it.y }, { it.x }))) + more).distinctBy { it.key }.take(14)
        for (i in home + dock) IconCache.load(i) { pics[i.key] = it; invalidate() }
    }

    private val appsChanged: () -> Unit = { reload(); invalidate() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Apps.onChange += appsChanged
    }

    override fun onDetachedFromWindow() {
        Apps.onChange -= appsChanged
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val k = w / resources.displayMetrics.widthPixels * .82f
        fun u(v: Number) = dp(v) * k
        val ink = if (light) 0xFF17202B.toInt() else -1
        fun text(s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align = Paint.Align.LEFT, face: android.graphics.Typeface = Font.medium(context)) {
            paint.color = color
            paint.textSize = size
            paint.textAlign = align
            paint.typeface = face
            if (!light) paint.setShadowLayer(u(3), 0f, u(.75), 0x4D000000)
            c.drawText(s, x, y, paint)
            paint.clearShadowLayer()
        }
        val now = Calendar.getInstance()
        var y = u(8)
        if (Builtin.CLOCK in blocks) {
            val mid = Prefs.clockStyle == 1
            val x = if (mid) w / 2 else u(20)
            val align = if (mid) Paint.Align.CENTER else Paint.Align.LEFT
            text(Time.clock(context, now), x, u(50), u(56), ink, align, if (Prefs.clockStyle == 2) Font.bold(context) else Font.light(context))
            val sky = Weather.now?.takeIf { Prefs.clockWeather }?.let { "${it.temp}°" }.orEmpty()
            text((if (Prefs.clockLunar) Time.both(now) else Time.date(now)) + if (mid && sky.isNotEmpty()) "   $sky" else "", if (mid) x else u(22), u(74), u(14), ink, align)
            if (!mid && sky.isNotEmpty()) {
                paint.color = glass.card
                c.drawRoundRect(w - u(84), u(12), w - u(18), u(60), u(20), u(20), paint)
                text(sky, w - u(51), u(43), u(20), ink, Paint.Align.CENTER)
            }
            y = u(90)
        }
        if (Builtin.SEARCH in blocks) {
            paint.color = glass.card
            c.drawRoundRect(u(18), y, w - u(18), y + u(48), u(24), u(24), paint)
            paint.color = glass.accent
            c.drawCircle(u(42), y + u(24), u(17), paint)
            search.setTint(glass.onAccent)
            search.setBounds(u(33).toInt(), (y + u(15)).toInt(), u(51).toInt(), (y + u(33)).toInt())
            search.draw(c)
            text("Tìm ứng dụng hoặc trên web", u(68), y + u(29), u(14), glass.dim)
            y += u(56)
        }
        // Dock
        val labels = Prefs.dockLabels
        val dockH = u((if (labels) 84 else 72) + if (Prefs.dockExpand) 18 else 8)
        val top = height - dockH
        if (Prefs.dockAlpha > 0) {
            paint.color = ColorUtils.setAlphaComponent(p.card, 255 * Prefs.dockAlpha / 100)
            c.drawRoundRect(u(8), top, w - u(8), height + u(40), u(Corner.SHEET), u(Corner.SHEET), paint)
        }
        if (Prefs.dockExpand) {
            paint.color = ColorUtils.setAlphaComponent(p.dim, 0x99)
            c.drawRoundRect(w / 2 - u(14), top + u(7), w / 2 + u(14), top + u(11), u(2), u(2), paint)
        }
        val solid = Prefs.dockAlpha >= 50
        fun rowOf(list: List<Item>, cols: Int, y: Float, h: Float, name: Boolean, color: Int) {
            val edge = u(18)
            val cw = (w - 2 * edge) / cols
            val s = IconCache.sizeFor(cols) * k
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

        tile?.let {
            val tw = w - u(20)
            val th = tw * it.height / it.width
            paint.color = -1
            c.save()
            c.clipRect(0f, 0f, w, top - u(16)) // khối cao thì chỉ thấy phần trên, không đè lên dock
            c.drawBitmap(it, null, RectF(u(10), y, u(10) + tw, y + th), paint)
            c.restore()
            y += th + u(4)
        }

        // Các hàng ứng dụng lấp phần còn lại, đúng tỉ lệ hàng đang chọn
        val screen = resources.displayMetrics.heightPixels * k
        val rowH = ((screen - dockH - u(60)) / Prefs.rows).coerceAtLeast(u(60))
        val from = y
        val room = top - u(14) - from
        val n = if (room < u(60)) 0 else (room / rowH).toInt().coerceIn(1, 3)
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
    class Tile(val icon: Int, val name: String, val on: Boolean? = null, var tone: Palette.Tone = Palette.Tone.MAIN, val run: () -> Unit)

    /** Lưới nút lớn. [Tile.on] khác null là công tắc: bật thì tô màu nhấn. */
    fun tiles(list: List<Tile>, cols: Int = 4) = ctx.column {
        for (line in list.chunked(cols)) addView(ctx.row {
            gravity = Gravity.TOP
            for (i in 0 until cols) {
                val t = line.getOrNull(i)
                addView(if (t == null) View(ctx) else ctx.column {
                    gravity = Gravity.CENTER_HORIZONTAL
                    val on = t.on == true
                    background = ctx.ripple(0, dp(Corner.CARD).toFloat(), p.dark)
                    setPadding(dp(2), dp(6), dp(2), dp(6))
                    // Nút mở trang mang màu của nhóm; công tắc thì xám khi tắt, bật lên đổi cả màu lẫn dáng
                    val (back, ink) = if (t.on == null) p.tone(t.tone) else if (on) p.accent to p.onAccent else p.field to p.text
                    addView(ctx.icon(t.icon, ink).apply {
                        background = round(back, dp(if (t.on == false) Corner.SHEET else Corner.INNER).toFloat())
                    }, lp(dp(56), dp(56)))
                    springy()
                    addView(ctx.label(t.name, 14, p.text, Font.medium(ctx), 4).apply { gravity = Gravity.CENTER_HORIZONTAL; minLines = 2 }, lp(MATCH, WRAP, t = dp(8)))
                    contentDescription = t.name
                    if (t.on != null) ViewCompat.setStateDescription(this, if (on) "Đang bật" else "Đang tắt")
                    setOnClickListener { t.run() }
                }, lp(0, WRAP, 1f, l = dp(4), r = dp(4)))
            }
        }, lp(MATCH, WRAP, b = dp(6)))
    }

    /** Hàng lựa chọn có hình; cái đang chọn có viền màu nhấn. */
    fun pictures(options: List<Pair<View, String>>, at: Int, height: Int, pick: (Int) -> Unit) = ctx.row {
        setPadding(dp(8), dp(2), dp(8), dp(10))
        options.forEachIndexed { i, (v, name) ->
            addView(ctx.column {
                gravity = Gravity.CENTER_HORIZONTAL
                background = ctx.ripple(0, dp(Corner.INNER).toFloat(), p.dark)
                springy()
                setPadding(dp(2), dp(4), dp(2), dp(6))
                addView(FrameLayout(ctx).apply {
                    background = round(if (i == at) p.soft else p.field, dp(Corner.INNER).toFloat(), p.accent, if (i == at) dp(2) else 0)
                    clipToOutline = true
                    addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
                }, lp(MATCH, height))
                addView(ctx.label(name, 12, if (i == at) p.accent else p.text, if (i == at) Font.bold(ctx) else Font.medium(ctx), 2).apply { gravity = Gravity.CENTER; minLines = if (options.any { it.second.length > 11 }) 2 else 1 }, lp(MATCH, WRAP, t = dp(6)))
                contentDescription = name
                ViewCompat.setStateDescription(this, if (i == at) "Đang chọn" else null)
                setOnClickListener { pick(i) }
            }, lp(0, WRAP, 1f, l = dp(3), r = dp(3)))
        }
    }

    fun chips(names: List<String>, at: Int, pick: (Int) -> Unit) = ctx.row {
        background = round(p.field, dp(Corner.PILL).toFloat())
        setPadding(dp(4), dp(4), dp(4), dp(4))
        names.forEachIndexed { i, n ->
            addView(ctx.label(n, 14, if (i == at) p.onAccent else p.text, Font.medium(ctx)).apply {
                gravity = Gravity.CENTER
                setPadding(dp(4), 0, dp(4), 0)
                background = ctx.ripple(if (i == at) p.accent else 0, dp(Corner.PILL).toFloat(), p.dark)
                ViewCompat.setStateDescription(this, if (i == at) "Đang chọn" else null)
                setOnClickListener { pick(i) }
            }, lp(0, dp(48), 1f))
        }
    }

    /** Thanh trượt đi qua từng giá trị trong [steps]; [change] chạy ngay khi kéo. */
    fun slider(title: String, steps: List<Int>, now: Int, name: (Int) -> String, change: (Int) -> Unit) = ctx.column {
        setPadding(dp(16), dp(12), dp(16), dp(4))
        val value = ctx.label(name(now), 14, p.accent, Font.bold(ctx))
        addView(ctx.row {
            addView(ctx.label(title, 16, p.text), lp(0, WRAP, 1f))
            addView(value)
        })
        addView(SeekBar(ctx).apply {
            // Rãnh dày bo tròn và núm đứng, dễ nhắm ngón tay hơn thanh mảnh mặc định
            fun bar(c: Int) = round(c, dp(8).toFloat())
            progressDrawable = LayerDrawable(arrayOf(bar(p.field), ClipDrawable(bar(p.accent), Gravity.START, ClipDrawable.HORIZONTAL))).apply {
                setId(0, android.R.id.background)
                setId(1, android.R.id.progress)
                for (i in 0..1) { setLayerHeight(i, dp(16)); setLayerGravity(i, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL) }
            }
            thumb = LayerDrawable(arrayOf(round(p.accent, dp(3).toFloat(), p.card, dp(3)))).apply { setLayerSize(0, dp(12), dp(40)) }
            splitTrack = false
            max = steps.lastIndex
            progress = steps.indices.minBy { kotlin.math.abs(steps[it] - now) }
            contentDescription = title
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, i: Int, user: Boolean) {
                    value.text = name(steps[i])
                    if (user) change(steps[i])
                }
                override fun onStartTrackingTouch(s: SeekBar) = s.parent.requestDisallowInterceptTouchEvent(true)
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }, lp(MATCH, dp(48), l = -dp(8), r = -dp(8)))
    }

    /** Dải tiện ích cuộn ngang. [picture] trả về hình thật của tiện ích thứ i, gọi lần lượt sau khi trang đã hiện. */
    fun strip(list: List<Tile>, picture: (Int, Int) -> Bitmap?) = HorizontalScrollView(ctx).apply {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        setPadding(dp(16), 0, dp(6), 0)
        addView(ctx.row {
            list.forEachIndexed { i, t -> addView(ctx.column {
                background = ctx.ripple(0, dp(Corner.CARD).toFloat(), p.dark)
                springy()
                val pic = ctx.icon(t.icon, p.text).apply { background = round(p.field, dp(Corner.CARD).toFloat()); clipToOutline = true }
                addView(pic, lp(MATCH, dp(116)))
                addView(ctx.label(t.name, 14, p.text, Font.medium(ctx), 2), lp(MATCH, WRAP, l = dp(4), t = dp(8), r = dp(4), b = dp(6)))
                contentDescription = t.name
                setOnClickListener { t.run() }
                postDelayed({
                    val b = if (isAttachedToWindow) picture(i, dp(152)) else null
                    if (b != null) pic.run {
                        imageTintList = null
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                        background = round(Palette.backdrop(ctx), dp(Corner.CARD).toFloat())
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setImageBitmap(b)
                    }
                }, 260L + 40 * i)
            }, lp(dp(168), WRAP, r = dp(10))) }
        })
    }

    fun image() = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_INSIDE; setPadding(dp(4), dp(4), dp(4), dp(4)) }
    private fun dp(v: Number) = ctx.dp(v)
}
