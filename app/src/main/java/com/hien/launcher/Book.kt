package com.hien.launcher

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Paint
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import java.util.Calendar

/** Chạy [f] sau mỗi lần chữ đổi. */
fun EditText.onText(f: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    override fun afterTextChanged(s: Editable?) = f(s.toString())
})

/** Một việc trong danh sách: vòng tròn đánh dấu, nội dung, giờ nhắc bên dưới. */
fun LauncherActivity.taskRow(t: Notebook.Task, p: Palette) = row {
    gravity = Gravity.TOP
    setPadding(dp(4), 0, dp(12), 0)
    background = ripple(0, dp(Corner.INNER).toFloat(), p.dark)
    addView(iconButton(if (t.done) R.drawable.ic_done else R.drawable.ic_circle, if (t.done) p.accent else p.dim,
        if (t.done) "Đánh dấu chưa xong: ${t.text}" else "Đánh dấu đã xong: ${t.text}", p.dark) { tickTask(t) }, lp(dp(48), dp(48)))
    addView(column {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(48)
        setPadding(0, dp(8), 0, dp(8))
        addView(label(t.text, 16, if (t.done) p.dim else p.text, lines = 4).apply {
            if (t.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            setLineSpacing(dp(2).toFloat(), 1f)
        })
        if (t.at > 0 && !t.done) {
            val late = t.at < System.currentTimeMillis()
            val s = Time.moment(context, maxOf(t.at, t.snooze)) + if (t.repeat == Repeat.NONE) "" else ", ${t.repeat.title.lowercase(VI)}"
            addView(label(s, 14, if (late && t.snooze == 0L) p.red else p.dim, lines = 2), lp(WRAP, WRAP, t = dp(4)))
        }
    }, lp(0, WRAP, 1f))
    setOnClickListener { editTask(t) }
}

/** Danh sách việc trong thẻ Việc cần làm ở trang bên trái. */
@SuppressLint("ViewConstructor")
class TaskPane(private val host: LauncherActivity, private val p: Palette) : LinearLayout(host) {
    private val list = host.column()

    init {
        orientation = VERTICAL
        addView(slot(host, p, "Thêm việc, ví dụ: họp 15h mai", R.drawable.ic_add) { host.editTask(null) }, lp(MATCH, dp(52), r = dp(8)))
        addView(list, lp(MATCH, WRAP))
        fill()
    }

    fun fill() {
        list.removeAllViews()
        val tasks = Notebook.sortedTasks()
        if (tasks.isEmpty()) list.addView(tip(host, p, "Gõ việc kèm giờ, Hiên sẽ tự hiểu. Thử “đóng tiền điện 9h sáng mai” hoặc “cúng rằm hằng tháng”."))
        else if (tasks.any { it.ring > 0 } && Reminders.muted) list.addView(host.row {
            background = host.ripple(p.soft, dp(Corner.INNER).toFloat(), p.dark)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addView(host.icon(R.drawable.ic_bell, p.onSoft), lp(dp(22), dp(22), r = dp(12)))
            addView(host.label("Thông báo đang tắt nên Hiên chưa nhắc được. Chạm để bật.", 14, p.onSoft, lines = 3), lp(0, WRAP, 1f))
            setOnClickListener { Reminders.ask(host) }
        }, lp(MATCH, WRAP, t = dp(8), r = dp(8)))
        val now = System.currentTimeMillis()
        val midnight = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
        var last = ""
        for (t in tasks) {
            val g = when {
                t.done -> "Đã xong"
                t.at == 0L -> "Không hẹn giờ"
                t.at < now -> "Quá giờ"
                t.at < midnight -> "Hôm nay"
                else -> "Sắp tới"
            }
            if (g != last) {
                last = g
                list.addView(host.row {
                    minimumHeight = dp(40)
                    addView(host.label(g, 14, if (g == "Quá giờ") p.red else p.dim, Font.bold(host)).apply { androidx.core.view.ViewCompat.setAccessibilityHeading(this, true) }, lp(0, WRAP, 1f))
                    if (t.done) addView(host.label("Xóa hết", 14, p.accent, Font.medium(host)).apply {
                        gravity = Gravity.CENTER
                        setPadding(dp(12), 0, dp(12), 0)
                        background = host.ripple(0, dp(Corner.PILL).toFloat(), p.dark)
                        setOnClickListener {
                            Notebook.tasks.removeAll { it.done }
                            Notebook.save()
                        }
                    }, lp(WRAP, dp(48)))
                }, lp(MATCH, WRAP, t = dp(6)))
            }
            list.addView(host.taskRow(t, p).apply { setPadding(0, 0, dp(8), 0) }, lp(MATCH, WRAP, l = -dp(12)))
        }
    }
}

/** Ô trông như chỗ gõ chữ; chạm là mở hộp soạn. */
private fun slot(host: LauncherActivity, p: Palette, text: String, icon: Int, run: () -> Unit) = host.row {
    background = host.ripple(p.field, dp(Corner.INNER).toFloat(), p.dark)
    setPadding(dp(14), 0, dp(12), 0)
    addView(host.label(text, 16, p.dim), lp(0, WRAP, 1f))
    addView(host.icon(icon, p.accent), lp(dp(22), dp(22)))
    setOnClickListener { run() }
}

private fun tip(host: LauncherActivity, p: Palette, text: String) = host.label(text, 14, p.dim, lines = 5).apply {
    setPadding(0, dp(12), dp(8), dp(4))
    setLineSpacing(dp(2).toFloat(), 1f)
}

/** Màu giấy của ghi chú: (nền sáng, nền tối). Số 0 là theo giao diện. */
private val PAPERS = listOf(0 to 0, 0xFFFFF1C2.toInt() to 0xFF453B1C.toInt(), 0xFFDDF3DC.toInt() to 0xFF24402A.toInt(), 0xFFDCEBFC.toInt() to 0xFF20384F.toInt(),
    0xFFFBDFE4.toInt() to 0xFF4C2A33.toInt(), 0xFFE9E1FA.toInt() to 0xFF382F52.toInt())
private val PAPER_NAMES = listOf("Màu thường", "Vàng", "Xanh lá", "Xanh dương", "Hồng", "Tím")
private fun paper(n: Notebook.Note, p: Palette, plain: Int) = PAPERS.getOrNull(n.color)?.takeIf { it.first != 0 }?.let { if (p.dark) it.second else it.first } ?: plain

/** Ghi chú ở trang bên trái: hai cột, thẻ cao theo nội dung. */
@SuppressLint("ViewConstructor")
class NotePane(private val host: LauncherActivity, private val p: Palette) : LinearLayout(host) {
    private val body = host.column()
    private var all = false

    init {
        orientation = VERTICAL
        addView(slot(host, p, "Viết ghi chú", R.drawable.ic_edit) { host.editNote(null) }, lp(MATCH, dp(52), r = dp(8), b = dp(12)))
        addView(body, lp(MATCH, WRAP))
        fill()
    }

    fun fill() {
        body.removeAllViews()
        val notes = Notebook.sortedNotes()
        if (notes.isEmpty()) return body.addView(tip(host, p, "Ghi số tài khoản, danh sách đi chợ, ý tưởng. Dòng đầu tiên là tên ghi chú."))
        val cols = List(2) { host.column() }
        val tall = IntArray(2)
        for (n in if (all) notes else notes.take(FEW)) {
            // Thẻ mới vào cột đang ngắn hơn; chiều cao ước theo số dòng chữ
            val i = if (tall[0] <= tall[1]) 0 else 1
            tall[i] += 3 + n.title.length / 18 + n.body.lineSequence().sumOf { it.length / 22 + 1 }.coerceAtMost(7)
            cols[i].addView(card(n), lp(MATCH, WRAP, b = dp(8)))
        }
        body.addView(host.row {
            gravity = Gravity.TOP
            addView(cols[0], lp(0, WRAP, 1f, r = dp(4)))
            addView(cols[1], lp(0, WRAP, 1f, l = dp(4)))
        }, lp(MATCH, WRAP, r = dp(8)))
        if (notes.size > FEW) body.addView(host.pill(if (all) "Thu gọn" else "Xem cả ${notes.size} ghi chú", p) { all = !all; fill() }, lp(WRAP, dp(48)))
    }

    private companion object { const val FEW = 6 }

    private fun card(n: Notebook.Note) = host.column {
        background = host.ripple(paper(n, p, p.field), dp(Corner.INNER).toFloat(), p.dark)
        setPadding(dp(14), dp(14), dp(14), dp(12))
        addView(host.row {
            gravity = Gravity.TOP
            addView(host.label(n.title, 16, p.text, Font.bold(host), 3).apply { setLineSpacing(dp(2).toFloat(), 1f) }, lp(0, WRAP, 1f))
            if (n.pinned) addView(host.icon(R.drawable.ic_pin, p.accent, "Đã ghim"), lp(dp(18), dp(18), l = dp(6)))
        })
        if (n.body.isNotEmpty()) addView(host.label(n.body, 14, p.text, lines = 7).apply { setLineSpacing(dp(3).toFloat(), 1f) }, lp(MATCH, WRAP, t = dp(6)))
        if (n.at > 0) addView(host.label(Time.moment(host, n.at), 12, p.dim), lp(WRAP, WRAP, t = dp(10)))
        setOnClickListener { host.editNote(n) }
        setOnLongClickListener {
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            host.showOverlay(Menu(host, p, this, emptyList(), listOf(
                MenuAction(if (n.pinned) "Bỏ ghim" else "Ghim lên đầu", if (n.pinned) R.drawable.ic_pin_off else R.drawable.ic_pin) { n.pinned = !n.pinned; Notebook.save() },
                MenuAction("Chia sẻ", R.drawable.ic_share) { host.shareNote(n.text) },
                MenuAction("Xóa ghi chú", R.drawable.ic_delete, danger = true) { host.deleteNote(n) {} },
            )) {})
            true
        }
    }
}

fun LauncherActivity.shareNote(s: String) = open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s), "Chia sẻ ghi chú"))

fun LauncherActivity.deleteNote(n: Notebook.Note, done: () -> Unit) = confirm("Xóa ghi chú này?", n.title.ifEmpty { "Ghi chú trống" }, "Xóa", danger = true) {
    Notebook.notes.remove(n)
    Notebook.save()
    done()
}

/** Trang viết ghi chú. Chữ được lưu ngay trong lúc gõ, không có nút Lưu để quên. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class NoteEditor(host: LauncherActivity, private val p: Palette, old: Notebook.Note?) : Overlay(host) {
    override val overKeyboard get() = true
    private val note = old ?: Notebook.Note("")
    private val field = EditText(host)
    private val bar = host.row()
    private val swatches = mutableListOf<View>()
    private var dirty = false
    private var gone = false
    private val save = Runnable { store() }

    init {
        setOnClickListener(null)
        field.apply {
            setText(note.text)
            background = null
            hint = "Dòng đầu là tên ghi chú"
            setHintTextColor(p.dim)
            setTextColor(p.text)
            textSize = 18f
            typeface = Font.regular(host)
            gravity = Gravity.TOP
            setLineSpacing(dp(5).toFloat(), 1f)
            setPadding(dp(24), dp(8), dp(24), dp(24))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
            isVerticalScrollBarEnabled = true
            addTextChangedListener(object : TextWatcher {
                private var enter = -1
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence, a: Int, b: Int, c: Int) { enter = if (!editing && c == b + 1 && s[a + b] == '\n') a + b else -1 }
                override fun afterTextChanged(s: Editable) {
                    if (editing) return
                    if (enter in s.indices) carry(s, enter)
                    enter = -1
                    dim(s)
                    dirty = true
                    removeCallbacks(save)
                    postDelayed(save, 700)
                }
            })
            dim(text)
            setOnTouchListener { _, e -> tapBox(e) }
        }
        addView(host.column {
            addView(bar, lp(MATCH, dp(56), l = dp(4), r = dp(4)))
            addView(field, lp(MATCH, 0, 1f))
            addView(host.row {
                gravity = Gravity.CENTER
                PAPERS.forEachIndexed { i, c ->
                    val fill = if (c.first == 0) p.ground else if (p.dark) c.second else c.first
                    addView(host.icon(R.drawable.ic_check, 0, PAPER_NAMES[i]).apply {
                        background = android.graphics.drawable.InsetDrawable(round(fill, dp(Corner.PILL).toFloat(), p.dim, dp(1)), dp(6))
                        setPadding(dp(14), dp(14), dp(14), dp(14))
                        setOnClickListener { note.color = i; dirty = true; store(); paint() }
                        springy(.9f)
                        swatches += this
                    }, lp(dp(48), dp(48), l = dp(2), r = dp(2)))
                }
            }, lp(MATCH, dp(60)))
        }, LayoutParams(MATCH, MATCH))
        paint()
        if (old == null) field.post {
            field.requestFocus()
            host.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0)
        }
    }

    /** Đang tự sửa chữ, không phải người dùng gõ. */
    private var editing = false

    private fun change(f: (Editable) -> Unit) {
        editing = true
        f(field.text)
        editing = false
        dim(field.text)
        dirty = true
        removeCallbacks(save)
        postDelayed(save, 700)
    }

    /** Xuống dòng trong danh sách thì có sẵn ô mới; xuống dòng ở ô trống thì thôi danh sách. */
    private fun carry(s: Editable, at: Int) {
        val (from, mark) = Checks.at(s, at)
        if (mark.isEmpty()) return
        editing = true
        if (at - from <= mark.length) s.delete(from, at + 1) else s.insert(at + 1, Checks.OPEN)
        editing = false
    }

    /** Dòng đã xong thì mờ và gạch ngang. */
    private fun dim(s: Editable) {
        for (o in s.getSpans(0, s.length, Struck::class.java)) s.removeSpan(o)
        var i = 0
        while (i <= s.length) {
            val end = s.indexOf('\n', i).let { if (it < 0) s.length else it }
            if (s.startsWith(Checks.DONE, i)) s.setSpan(Struck(p.dim), i + Checks.DONE.length, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            i = end + 1
        }
    }

    private class Struck(private val color: Int) : android.text.style.CharacterStyle(), android.text.style.UpdateAppearance {
        override fun updateDrawState(t: android.text.TextPaint) {
            t.color = color
            t.isStrikeThruText = true
        }
    }

    private var pressX = 0f
    private var pressY = 0f

    /** Chạm trúng ô vuông đầu dòng thì đánh dấu, không mở bàn phím. */
    private fun tapBox(e: android.view.MotionEvent): Boolean {
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) { pressX = e.x; pressY = e.y }
        if (e.actionMasked != android.view.MotionEvent.ACTION_UP || Math.hypot((e.x - pressX).toDouble(), (e.y - pressY).toDouble()) > dp(10)) return false
        val l = field.layout ?: return false
        val y = e.y.toInt() - field.totalPaddingTop + field.scrollY
        if (y > l.height || e.x > field.totalPaddingLeft + dp(26)) return false
        val i = l.getLineStart(l.getLineForVertical(y))
        val (from, mark) = Checks.at(field.text, i)
        if (mark.isEmpty() || from != i) return false
        change { it.replace(i, i + mark.length, if (mark == Checks.OPEN) Checks.DONE else Checks.OPEN) }
        field.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        e.action = android.view.MotionEvent.ACTION_CANCEL
        field.onTouchEvent(e)
        return true
    }

    /** Biến các dòng đang chọn thành danh sách, hoặc trả về chữ thường. */
    private fun toggleList() = change { s ->
        val lines = mutableListOf<Int>()
        var i = Checks.at(s, minOf(field.selectionStart, field.selectionEnd).coerceAtLeast(0)).first
        val end = maxOf(field.selectionStart, field.selectionEnd, 0)
        do {
            lines += i
            i = s.indexOf('\n', i) + 1
        } while (i in 1..end)
        val off = lines.all { Checks.at(s, it).second.isNotEmpty() }
        for (k in lines.reversed()) if (off) s.delete(k, k + Checks.OPEN.length) else if (Checks.at(s, k).second.isEmpty()) s.insert(k, Checks.OPEN)
    }

    private fun paint() {
        setBackgroundColor(paper(note, p, p.ground))
        swatches.forEachIndexed { i, v ->
            (v as android.widget.ImageView).imageTintList = tint(if (i == note.color) p.text else 0)
            v.isSelected = i == note.color
        }
        bar.removeAllViews()
        fun button(icon: Int, name: String, tint: Int = p.text, f: () -> Unit) = bar.addView(host.iconButton(icon, tint, name, p.dark, f), lp(dp(48), dp(48)))
        button(R.drawable.ic_back, "Quay lại") { close() }
        bar.addView(View(host), lp(0, 1, 1f))
        button(R.drawable.ic_checklist, "Danh sách đánh dấu") { toggleList() }
        button(if (note.pinned) R.drawable.ic_pin else R.drawable.ic_pin_off, if (note.pinned) "Bỏ ghim" else "Ghim lên đầu", if (note.pinned) p.accent else p.text) { note.pinned = !note.pinned; dirty = true; store(); paint() }
        button(R.drawable.ic_share, "Chia sẻ") { if (field.text.isNotBlank()) host.shareNote(field.text.toString()) }
        button(R.drawable.ic_delete, "Xóa ghi chú") {
            if (field.text.isBlank()) close() else host.deleteNote(note) { gone = true; close() }
        }
    }

    private fun store() {
        if (!dirty || gone) return
        dirty = false
        val s = field.text.toString()
        if (s != note.text) note.at = System.currentTimeMillis()
        note.text = s
        if (s.isBlank()) Notebook.notes.remove(note) else if (note !in Notebook.notes) Notebook.notes.add(0, note)
        Notebook.save()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(save)
        store()
    }

    override fun onClosed() {
        removeCallbacks(save)
        store()
        host.hideKeyboard(this)
    }
}
