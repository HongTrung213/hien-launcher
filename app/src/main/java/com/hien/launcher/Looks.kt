package com.hien.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import org.json.JSONObject

/** Các kiểu màn hình chính dựng sẵn. Chọn một kiểu là đổi cả đồng hồ, lưới và khối thông tin, còn ứng dụng giữ nguyên. */
class Look(val name: String, val prefs: Map<String, Any>, val blocks: List<Builtin>) {
    companion object {
        private fun prefs(clock: Int, weather: Boolean, lunar: Boolean, cols: Int, rows: Int, labels: Boolean) =
            mapOf("clockStyle" to clock, "clockWeather" to weather, "clockLunar" to lunar, "cols" to cols, "rows" to rows, "labels" to labels)

        val ALL = listOf(
            Look("Cơ bản", prefs(0, true, true, 4, 6, true), listOf(Builtin.CLOCK, Builtin.SEARCH)),
            Look("Tối giản", prefs(1, false, false, 4, 6, false), listOf(Builtin.CLOCK)),
            Look("Công việc", prefs(0, true, true, 5, 6, true), listOf(Builtin.CLOCK, Builtin.SEARCH, Builtin.TASKS)),
            Look("Nhiều ứng dụng", prefs(2, true, true, 5, 7, true), listOf(Builtin.CLOCK, Builtin.SEARCH)),
        )
        private val KEYS = ALL[0].prefs.keys

        fun current(items: List<Item>): Int {
            val on = items.map { it.type }.filter { it in Builtin.TYPES }.toSet()
            return ALL.indexOfFirst { l -> l.blocks.map { it.type }.toSet() == on && values().all { (k, v) -> l.prefs[k] == v } }
        }

        private fun values() = mapOf<String, Any>("clockStyle" to Prefs.clockStyle, "clockWeather" to Prefs.clockWeather, "clockLunar" to Prefs.clockLunar, "cols" to Prefs.cols, "rows" to Prefs.rows, "labels" to Prefs.labels)

        /** Làm việc trên bố cục đang chạy nếu có, không thì mở tệp ra sửa. */
        fun edit(ctx: Context, change: (LayoutStore) -> Unit) {
            val live = LauncherActivity.current
            if (live != null) return live.edit(change)
            LayoutStore(ctx).run { if (load()) { change(this); saveNow() } }
        }

        fun apply(ctx: Context, l: Look) = edit(ctx) { s ->
            val old = JSONObject().put("layout", s.encode()).put("prefs", JSONObject(values()))
            Prefs.set("lookBefore", old.toString())
            for ((k, v) in l.prefs) Prefs.set(k, v)
            arrange(s, l.blocks, l.prefs["cols"] as Int, l.prefs["rows"] as Int)
        }

        /** Xếp [blocks] từ trên xuống ở trang chính; ứng dụng nào bị chiếm chỗ thì dời sang ô trống gần nhất. */
        fun arrange(s: LayoutStore, blocks: List<Builtin>, cols: Int, rows: Int) {
            val kept = blocks.map { b -> s.items.find { it.type == b.type } ?: Item(b.type) }
            s.items.removeAll { it.type in Builtin.TYPES }
            var y = 0
            kept.forEachIndexed { i, it ->
                it.page = s.home; it.x = 0; it.y = y; it.w = cols; it.h = blocks[i].rows
                y += it.h
            }
            // Khối thông tin đứng đầu danh sách nên giữ được chỗ; ứng dụng nhường
            val pages = s.pages
            val rest = s.items.toList()
            s.items.clear()
            s.items += kept
            for (r in rest.filter { it.page >= 0 && kept.any { k -> k.page == it.page && Grid.overlaps(k, it.x, it.y, it.w, it.h) } }) r.page = MOVED
            val home = s.home
            s.items += rest.filter { it.page != MOVED }
            Grid.reflow(s.items, cols, rows, Prefs.dockCols, Prefs.dockRows)
            for (r in rest.filter { it.page == MOVED }) Grid.place(s.items, r, cols, rows, home)
            s.pages = pages
            s.cols = cols
        }
        private const val MOVED = 9999

        val canUndo get() = !Prefs.sp.getString("lookBefore", "").isNullOrEmpty()

        fun undo(ctx: Context) = edit(ctx) { s ->
            safe("về kiểu trước") {
                val o = JSONObject(Prefs.sp.getString("lookBefore", "")!!)
                val before = LayoutStore.parse(o.getString("layout"))
                // Tiện ích thêm sau đó không có trong bản cũ thì giữ lại, vì gỡ ra là mất hẳn
                val extra = s.items.filter { i -> i.type == Type.WIDGET && before.none { it.widgetId == i.widgetId } }
                val alive = s.items.filter { it.type == Type.WIDGET }.map { it.widgetId }.toSet()
                val v = o.getJSONObject("prefs")
                s.decode(o.getString("layout"))
                s.items.retainAll { it.type != Type.WIDGET || it.widgetId in alive }
                for (k in KEYS) if (v.has(k)) Prefs.set(k, v.get(k))
                for (e in extra) Grid.place(s.items, e, v.getInt("cols"), v.getInt("rows"), e.page)
            }
            Prefs.set("lookBefore", "")
        }

        /** Bật hoặc tắt một khối trên màn hình chính. @return trang vừa đặt vào, tính từ 1; 0 nếu là gỡ ra. */
        fun toggle(ctx: Context, b: Builtin, on: Boolean): Int {
            var at = 0
            edit(ctx) { s ->
                if (!on) s.items.removeAll { it.type == b.type } else {
                    val i = if (b == Builtin.COUNT) Item(b.type, Countdown.PRESETS[0].key, Countdown.PRESETS[0].name) else Item(b.type)
                    i.w = Prefs.cols
                    i.h = b.rows
                    Grid.place(s.items, i, Prefs.cols, Prefs.rows, s.home)
                    at = i.page + 1
                }
                s.pages = s.pages
            }
            return at
        }
    }
}

/** Hình vẽ nhỏ của một kiểu màn hình chính. */
@SuppressLint("ViewConstructor")
class LookSketch(ctx: Context, private val p: Palette, private val l: Look) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val m = dp(9).toFloat()
        val w = width - 2 * m
        fun bar(x: Float, y: Float, bw: Float, h: Float, color: Int) {
            paint.color = color
            c.drawRoundRect(x, y, x + bw, y + h, minOf(h / 2, dp(5).toFloat()), minOf(h / 2, dp(5).toFloat()), paint)
        }
        val style = l.prefs["clockStyle"] as Int
        paint.color = p.text
        paint.textSize = w * .3f
        paint.typeface = if (style == 2) Font.bold(context) else Font.light(context)
        paint.textAlign = if (style == 1) Paint.Align.CENTER else Paint.Align.LEFT
        c.drawText("9:41", if (style == 1) width / 2f else m, m + w * .26f, paint)
        if (l.prefs["clockWeather"] == true) {
            paint.color = p.accent
            c.drawCircle(m + w * .9f, m + w * .15f, w * .07f, paint)
        }
        var y = m + w * .38f
        if (Builtin.SEARCH in l.blocks) { bar(m, y, w, w * .13f, p.card); y += w * .22f }
        if (Builtin.TASKS in l.blocks) { bar(m, y, w, w * .36f, p.card); y += w * .45f }
        val n = l.prefs["cols"] as Int
        val s = w / n * .68f
        paint.color = p.accent
        val rows = ((height - m - y) / (w / n * .95f)).toInt().coerceIn(1, 4)
        for (r in 0 until rows) for (i in 0 until n) {
            val x = m + w / n * (i + .5f) - s / 2
            val top = height - m - s - (rows - 1 - r) * w / n * .95f
            paint.alpha = if (r == rows - 1) 255 else 130
            c.drawRoundRect(x, top, x + s, top + s, s * .24f, s * .24f, paint)
        }
    }
}

/** Một kiểu đồng hồ, để chọn bằng mắt. */
@SuppressLint("ViewConstructor")
class ClockSketch(ctx: Context, private val p: Palette, private val style: Int) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val x = if (style == 1) width / 2f else dp(12).toFloat()
        paint.textAlign = if (style == 1) Paint.Align.CENTER else Paint.Align.LEFT
        paint.color = p.text
        paint.textSize = height * .42f
        paint.typeface = if (style == 2) Font.bold(context) else Font.light(context)
        c.drawText("9:41", x, height * .52f, paint)
        paint.color = p.dim
        paint.textSize = height * .15f
        paint.typeface = Font.medium(context)
        c.drawText("Thứ Hai 6/2", x, height * .78f, paint)
    }
}

/** Các thẻ ở trang bên trái: thứ tự và cái nào đang hiện, ghi thành chuỗi như "tasks,notes,-usage". */
object FeedCards {
    class Card(val id: String, val title: String, val icon: Int)
    val ALL = listOf(Card("tasks", "Việc cần làm", R.drawable.ic_tasks), Card("notes", "Ghi chú", R.drawable.ic_note), Card("often", "Hay dùng", R.drawable.ic_apps),
        Card("events", "Lịch", R.drawable.ic_calendar), Card("usage", "Thời gian dùng máy", R.drawable.ic_usage))

    /** Thẻ lạ thì bỏ, thẻ mới có ở bản sau thì thêm vào cuối. */
    fun read(s: String): List<Pair<Card, Boolean>> {
        val out = s.split(',').mapNotNull { w -> ALL.find { it.id == w.removePrefix("-") }?.let { it to !w.startsWith("-") } }.distinctBy { it.first.id }
        return out + ALL.filter { c -> out.none { it.first.id == c.id } }.map { it to true }
    }

    fun write(l: List<Pair<Card, Boolean>>) = l.joinToString(",") { (c, on) -> if (on) c.id else "-${c.id}" }
}

/** Ba kiểu danh sách ứng dụng, vẽ thành hình nhỏ. */
@SuppressLint("ViewConstructor")
class ListSketch(ctx: Context, private val p: Palette, private val kind: String) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val m = dp(10).toFloat()
        val w = width - 2 * m
        val step = (height - 2 * m) / 3
        val s = step * .72f
        for (r in 0..2) {
            val y = m + r * step
            var x = m
            if (kind == "abc") {
                paint.color = p.text
                paint.textSize = s * .8f
                paint.typeface = Font.bold(context)
                c.drawText("ABC".substring(r, r + 1), x, y + s * .8f, paint)
                x += w * .24f
            }
            paint.color = p.accent
            val n = when (kind) { "abc" -> intArrayOf(2, 3, 1)[r]; "list" -> 1; else -> 4 }
            val gap = if (kind == "grid") w / 4 else w * .26f
            val b = minOf(s, gap * .86f)
            for (i in 0 until n) c.drawRoundRect(x + i * gap, y, x + i * gap + b, y + b, b * .24f, b * .24f, paint)
            if (kind != "list") continue
            paint.color = p.dim
            c.drawRoundRect(x + b + dp(8), y + b * .36f, m + w * (.9f - .15f * r), y + b * .64f, dp(3).toFloat(), dp(3).toFloat(), paint)
        }
    }
}
