package com.hien.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.provider.CalendarContract
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.util.Calendar

/** Khung chung của các tiện ích Hiên: thẻ bo góc, hơi trong. */
@SuppressLint("ViewConstructor")
open class PanelTile(ctx: Context, p: Palette) : FrameLayout(ctx) {
    protected val card = FrameLayout(ctx).apply { background = round(p.card, dp(Corner.CARD).toFloat()) }

    init { addView(card, LayoutParams(MATCH, MATCH).apply { setMargins(dp(8), dp(6), dp(8), dp(6)) }) }
}

/** Các nút nhanh, thẳng cột với biểu tượng ứng dụng. [fill] do màn hình chính cấp, vì nó giữ trạng thái đèn pin. */
@SuppressLint("ViewConstructor")
class QuickTile(ctx: Context, fill: (LinearLayout) -> Unit) : FrameLayout(ctx) {
    init {
        addView(ctx.row { fill(this) }, LayoutParams(MATCH, WRAP, Gravity.CENTER))
    }
}

/** Danh sách việc, dùng chung dữ liệu với bảng tin. */
@SuppressLint("ViewConstructor")
class TasksTile(private val host: LauncherActivity, private val p: Palette) : PanelTile(host, p) {
    private val list = host.column()

    init {
        Notebook.load()
        card.addView(host.column {
            setPadding(dp(16), dp(2), dp(6), dp(8))
            addView(host.row {
                addView(host.icon(R.drawable.ic_tasks, p.accent), lp(dp(22), dp(22), r = dp(10)))
                addView(host.label("Việc cần làm", 16, p.text, Font.bold(host)), lp(0, WRAP, 1f))
                addView(host.iconButton(R.drawable.ic_add, p.accent, "Thêm việc", p.dark) { host.editTask(null) }, lp(dp(48), dp(48)))
            })
            addView(list, lp(MATCH, 0, 1f))
        }, LayoutParams(MATCH, MATCH))
        fill()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (h != oh) post { fill() }
    }

    fun fill() {
        list.removeAllViews()
        if (Notebook.tasks.isEmpty()) return list.addView(host.label("Chưa có việc nào. Chạm dấu cộng để thêm.", 14, p.dim, lines = 2), lp(MATCH, WRAP, r = dp(10)))
        val room = ((height - dp(70)) / dp(38)).coerceAtLeast(1)
        val all = Notebook.sortedTasks()
        val shown = if (all.size > room) all.take((room - 1).coerceAtLeast(1)) else all
        for (t in shown) list.addView(host.row {
            addView(host.icon(if (t.done) R.drawable.ic_done else R.drawable.ic_circle, if (t.done) p.accent else p.dim,
                if (t.done) "Đánh dấu chưa xong: ${t.text}" else "Đánh dấu đã xong: ${t.text}").apply {
                setPadding(0, dp(8), dp(12), dp(8))
                setOnClickListener { host.tickTask(t) }
            }, lp(dp(34), dp(38)))
            addView(host.label(t.text, 16, if (t.done) p.dim else p.text).apply {
                if (t.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                gravity = Gravity.CENTER_VERTICAL
                setOnClickListener { host.editTask(t) }
            }, lp(0, dp(38), 1f))
            if (t.at > 0 && !t.done) addView(host.label(Time.moment(host, t.at).removePrefix("Hôm nay "), 14, if (t.at < System.currentTimeMillis()) p.red else p.dim), lp(WRAP, WRAP, l = dp(8), r = dp(8)))
        })
        if (shown.size < all.size && room > 1) list.addView(host.label("và ${all.size - shown.size} việc nữa", 14, p.dim).apply { setOnClickListener { host.openBook("tasks") } }, lp(WRAP, WRAP, t = dp(6)))
    }
}

/** Ghi chú ghim và mới sửa, mỗi dòng một ghi chú. */
@SuppressLint("ViewConstructor")
class NotesTile(private val host: LauncherActivity, private val p: Palette) : PanelTile(host, p) {
    private val list = host.column()

    init {
        Notebook.load()
        card.addView(host.column {
            setPadding(dp(16), dp(2), dp(6), dp(8))
            addView(host.row {
                addView(host.icon(R.drawable.ic_note, p.accent), lp(dp(22), dp(22), r = dp(10)))
                addView(host.label("Ghi chú", 16, p.text, Font.bold(host)).apply { setOnClickListener { host.openBook("notes") } }, lp(0, WRAP, 1f))
                addView(host.iconButton(R.drawable.ic_add, p.accent, "Thêm ghi chú", p.dark) { host.editNote(null) }, lp(dp(48), dp(48)))
            })
            addView(list, lp(MATCH, 0, 1f))
        }, LayoutParams(MATCH, MATCH))
        fill()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (h != oh) post { fill() }
    }

    fun fill() {
        list.removeAllViews()
        if (Notebook.notes.isEmpty()) return list.addView(host.label("Chưa có ghi chú nào. Chạm dấu cộng để viết.", 14, p.dim, lines = 2), lp(MATCH, WRAP, r = dp(10)))
        for (n in Notebook.sortedNotes().take(((height - dp(70)) / dp(38)).coerceAtLeast(1))) list.addView(host.row {
            addView(host.label(n.title, 16, p.text).apply { gravity = Gravity.CENTER_VERTICAL }, lp(if (n.body.isEmpty()) 0 else WRAP, dp(38), if (n.body.isEmpty()) 1f else 0f))
            if (n.body.isNotEmpty()) addView(host.label(n.body.replace('\n', ' '), 14, p.dim).apply { gravity = Gravity.CENTER_VERTICAL }, lp(0, dp(38), 1f, l = dp(10), r = dp(10)))
            setOnClickListener { host.editNote(n) }
        })
    }
}

/** Lịch tháng: ngày dương lớn, ngày âm nhỏ bên dưới, hôm nay tô màu nhấn. Chạm mũi tên để đổi tháng, chạm một ngày để mở lịch. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class MonthTile(ctx: Context, private val p: Palette) : PanelTile(ctx, p) {
    private var shift = 0
    private var today = ""
    private val title = ctx.label("", 16, p.text, Font.bold(ctx))
    private val days = Days(ctx)

    init {
        card.addView(ctx.column {
            setPadding(dp(8), dp(2), dp(8), dp(8))
            addView(ctx.row {
                title.gravity = Gravity.CENTER_VERTICAL
                title.setPadding(dp(8), 0, 0, 0)
                title.setOnClickListener { go(0) }
                addView(title, lp(0, dp(48), 1f))
                addView(ctx.iconButton(R.drawable.ic_back, p.accent, "Tháng trước", p.dark) { go(shift - 1) }, lp(dp(48), dp(48)))
                addView(ctx.iconButton(R.drawable.ic_back, p.accent, "Tháng sau", p.dark) { go(shift + 1) }.apply { rotation = 180f }, lp(dp(48), dp(48)))
            })
            addView(days, lp(MATCH, 0, 1f))
        }, LayoutParams(MATCH, MATCH))
        update()
    }

    private fun go(to: Int) {
        shift = to
        today = ""
        update()
    }

    /** Gọi mỗi phút; chỉ tính lại khi sang ngày mới hoặc đổi tháng. */
    fun update() {
        val now = Calendar.getInstance()
        val key = "${now.get(Calendar.YEAR)}/${now.get(Calendar.DAY_OF_YEAR)}"
        if (key == today) return
        today = key
        val first = (now.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, shift) }
        title.text = "Tháng ${first.get(Calendar.MONTH) + 1}, ${first.get(Calendar.YEAR)}"
        days.set(first, if (shift == 0) now.get(Calendar.DAY_OF_MONTH) else 0)
    }

    private inner class Days(ctx: Context) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        private var month = Calendar.getInstance()
        private var lunar = emptyList<Lunar.Date>()
        private var lead = 0
        private var now = 0
        private var weeks = 5
        private var downAt = 0f to 0f

        init { isClickable = true }

        fun set(first: Calendar, today: Int) {
            month = first
            now = today
            lead = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7 // tuần bắt đầu từ thứ Hai
            lunar = (1..first.getActualMaximum(Calendar.DAY_OF_MONTH)).map { Lunar.of(it, first.get(Calendar.MONTH) + 1, first.get(Calendar.YEAR)) }
            weeks = (lead + lunar.size + 6) / 7
            contentDescription = if (today > 0) "Lịch tháng, hôm nay ngày $today, âm lịch ${lunar[today - 1].short}" else "Lịch ${title.text}"
            invalidate()
        }

        private val head get() = dp(18).toFloat()

        override fun onDraw(c: Canvas) {
            val cw = width / 7f
            val ch = (height - head) / weeks
            paint.typeface = Font.medium(context)
            paint.textSize = dp(12).toFloat()
            paint.color = p.dim
            for ((i, d) in listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN").withIndex()) c.drawText(d, cw * (i + .5f), dp(12).toFloat(), paint)
            val big = minOf(ch * .42f, dp(16).toFloat())
            val small = minOf(ch * .28f, dp(11).toFloat())
            for ((i, l) in lunar.withIndex()) {
                val x = cw * ((lead + i) % 7 + .5f)
                val y = head + ch * ((lead + i) / 7 + .5f)
                val on = i + 1 == now
                if (on) {
                    paint.color = p.accent
                    val r = minOf(ch, cw) * .48f
                    c.drawRoundRect(x - r, y - r, x + r, y + r, r * .5f, r * .5f, paint)
                }
                paint.color = if (on) p.onAccent else if ((lead + i) % 7 == 6) p.red else p.text
                paint.textSize = big
                paint.typeface = Font.medium(context)
                c.drawText("${i + 1}", x, y + big * .22f, paint)
                // Mùng một ghi kèm tháng; rằm và mùng một nổi bật hơn
                val key = l.day == 1 || l.day == 15
                paint.color = if (on) p.onAccent else if (key) p.accent else p.dim
                paint.textSize = small
                paint.typeface = if (key) Font.bold(context) else Font.regular(context)
                c.drawText(if (l.day == 1) "1/${l.month}" else "${l.day}", x, y + big * .22f + small * 1.25f, paint)
            }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) downAt = e.x to e.y
            return super.onTouchEvent(e)
        }

        override fun performClick(): Boolean {
            super.performClick()
            val ch = (height - head) / weeks
            val d = ((downAt.second - head) / ch).toInt() * 7 + (downAt.first / (width / 7f)).toInt() - lead + 1
            val c = (month.clone() as Calendar).apply { if (d in 1..lunar.size) set(Calendar.DAY_OF_MONTH, d) }
            context.open(Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath("${c.timeInMillis}").build()), "Không tìm thấy ứng dụng lịch")
            return true
        }
    }
}
