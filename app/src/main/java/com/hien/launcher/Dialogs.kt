package com.hien.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView

private fun Activity.show(title: String, body: View?, p: Palette, danger: Boolean = false, build: AlertDialog.Builder.() -> Unit): AlertDialog? = safe("hộp thoại") {
    val theme = if (p.dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert
    val d = AlertDialog.Builder(this, theme).apply {
        setCustomTitle(label(title, 22, p.text, Font.bold(this@show), 3).apply { setPadding(dp(24), dp(24), dp(24), dp(8)) })
        if (body != null) setView(body.apply { setBackgroundColor(p.card) }) // Android 9 tô xám phần giữa hộp
        build()
    }.create()
    d.window?.setBackgroundDrawable(android.graphics.drawable.InsetDrawable(round(p.card, dp(Corner.SHEET).toFloat()), dp(20)))
    d.show()
    // Một nút chính tô đặc; nút phụ chỉ có chữ; việc không lấy lại được thì đỏ và đứng riêng bên trái
    for (b in listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)) d.getButton(b)?.apply {
        val main = b == AlertDialog.BUTTON_POSITIVE
        setTextColor(if (main) (if (danger) p.onAlarm else p.onAccent) else if (b == AlertDialog.BUTTON_NEUTRAL) p.red else p.accent)
        background = ripple(if (!main) 0 else if (danger) p.alarm else p.accent, dp(Corner.PILL).toFloat(), p.dark)
        isAllCaps = false
        typeface = Font.bold(context)
        textSize = 14f
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(48)
        setPadding(dp(if (main) 22 else 14), 0, dp(if (main) 22 else 14), 0)
        (layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.let { it.marginStart = dp(if (main) 8 else 0); it.height = dp(48); layoutParams = it }
        (parent as? android.view.ViewGroup)?.setPadding(dp(16), dp(12), dp(20), dp(16))
    }
    d
}

/** Hỏi một đoạn chữ; bỏ trống thì không lưu. */
fun Activity.ask(title: String, value: String, hint: String, multi: Boolean, delete: (() -> Unit)?, save: (String) -> Unit) {
    val p = Palette(this)
    val e = EditText(this).apply {
        setText(value)
        setSelection(text.length)
        this.hint = hint
        setTextColor(p.text)
        setHintTextColor(p.dim)
        textSize = 16f
        typeface = Font.regular(context)
        background = round(p.field, dp(Corner.INNER).toFloat())
        setPadding(dp(16), dp(14), dp(16), dp(14))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or (if (multi) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        if (multi) {
            minLines = 4
            maxLines = 10
            gravity = Gravity.TOP
        }
    }
    val box = FrameLayout(this).apply {
        setPadding(dp(24), dp(8), dp(24), dp(4))
        addView(e)
    }
    val d = show(title, box, p) {
        setPositiveButton("Lưu") { _, _ -> e.text.toString().trim().let { if (it.isNotEmpty()) save(it) } }
        setNegativeButton("Hủy", null)
        if (delete != null) setNeutralButton("Xóa") { _, _ -> delete() }
    }
    d?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    e.requestFocus()
}

fun Activity.confirm(title: String, message: String, yes: String, no: String? = "Hủy", danger: Boolean = false, run: () -> Unit) {
    val p = Palette(this)
    val body = label(message, 16, p.dim, lines = 40).apply { setPadding(dp(24), dp(4), dp(24), dp(8)); setLineSpacing(dp(3).toFloat(), 1f) }
    show(title, ScrollView(this).apply { addView(body) }, p, danger) {
        setPositiveButton(yes) { _, _ -> run() }
        if (no != null) setNegativeButton(no, null)
    }
}

fun Activity.choose(title: String, options: List<String>, current: Int, pick: (Int) -> Unit) {
    val p = Palette(this)
    var d: AlertDialog? = null
    val col = column { setPadding(dp(12), dp(4), dp(12), 0) }
    options.forEachIndexed { i, o ->
        col.addView(row {
            minimumHeight = dp(52)
            setPadding(dp(16), 0, dp(14), 0)
            background = ripple(if (i == current) p.soft else 0, dp(Corner.INNER).toFloat(), p.dark)
            addView(label(o, 16, if (i == current) p.onSoft else if (o.startsWith("Xóa")) p.red else p.text, if (i == current) Font.bold(context) else Font.regular(context)), lp(0, WRAP, 1f))
            if (i == current) addView(icon(R.drawable.ic_check, p.onSoft, "Đang chọn"), lp(dp(22), dp(22)))
            setOnClickListener { d?.dismiss(); pick(i) }
        }, lp(MATCH, WRAP))
    }
    val scroll = ScrollView(this).apply { addView(col) }
    d = show(title, scroll, p) { setNegativeButton("Hủy", null) }
    if (current > 5) scroll.post { scroll.scrollTo(0, (current - 2) * dp(52)) }
}

fun Activity.chooseCity(done: () -> Unit) {
    val names = listOf("Không hiện thời tiết") + Weather.CITIES.map { it.name }
    choose("Thời tiết ở đâu?", names, names.indexOf(Prefs.city).coerceAtLeast(0)) { i ->
        Prefs.set("city", if (i == 0) "" else names[i])
        done()
    }
}

/** Mở nơi đặt Hiên làm launcher mặc định. */
fun Activity.becomeHome() {
    if (android.os.Build.VERSION.SDK_INT >= 29) {
        val ok = safe("vai trò màn hình chính") {
            val r = getSystemService(android.app.role.RoleManager::class.java)
            if (r.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME) && !r.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)) {
                @Suppress("DEPRECATION")
                startActivityForResult(r.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME), 90)
                true
            } else false
        }
        if (ok == true) return
    }
    open(android.content.Intent(android.provider.Settings.ACTION_HOME_SETTINGS), "Hãy vào Cài đặt máy, mục Ứng dụng mặc định")
}

fun Context.isHome(): Boolean {
    val i = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME)
    return safe("launcher mặc định") { packageManager.resolveActivity(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName } == packageName
}

/** Tạo hoặc sửa một việc: nội dung, giờ nhắc và kiểu lặp trong cùng một hộp. */
fun Activity.editTask(t: Notebook.Task?) {
    val p = Palette(this)
    var at = t?.at ?: 0L
    var repeat = t?.repeat ?: Repeat.NONE
    var touched = false
    val e = EditText(this).apply {
        setText(t?.text.orEmpty())
        setSelection(text.length)
        hint = "Ví dụ: Họp nhóm 15h mai"
        setTextColor(p.text)
        setHintTextColor(p.dim)
        textSize = 16f
        typeface = Font.regular(context)
        background = round(p.field, dp(Corner.INNER).toFloat())
        setPadding(dp(16), dp(14), dp(16), dp(14))
        maxLines = 4
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
    }
    val whenText = label("", 16, p.text)
    val repeatText = label("", 16, p.text)
    fun line(icon: Int, v: android.widget.TextView, click: () -> Unit) = row {
        minimumHeight = dp(48)
        setPadding(dp(12), 0, dp(4), 0)
        background = ripple(0, dp(Corner.INNER).toFloat(), p.dark)
        addView(icon(icon, p.accent), lp(dp(22), dp(22), r = dp(14)))
        addView(v, lp(0, WRAP, 1f))
        setOnClickListener { click() }
    }
    lateinit var clear: View
    lateinit var repeatLine: View
    fun paint() {
        whenText.text = if (at > 0) Time.moment(this, at) else "Chọn giờ nhắc"
        repeatText.text = repeat.title
        clear.visibility = if (at > 0) View.VISIBLE else View.INVISIBLE
        repeatLine.visibility = if (at > 0) View.VISIBLE else View.GONE
    }
    fun set(time: Long) {
        at = time
        touched = true
        if (time == 0L) repeat = Repeat.NONE
        paint()
    }
    val box = column {
        setPadding(dp(24), dp(8), dp(24), dp(4))
        addView(e, lp(MATCH, WRAP))
        addView(line(R.drawable.ic_clock, whenText) { pickMoment(at) { set(it) } }.apply {
            clear = iconButton(R.drawable.ic_close, p.dim, "Bỏ giờ nhắc", p.dark) { set(0) }
            addView(clear, lp(dp(48), dp(48)))
        }, lp(MATCH, WRAP, t = dp(8)))
        repeatLine = line(R.drawable.ic_repeat, repeatText) {
            choose("Lặp lại", Repeat.entries.map { it.title }, repeat.ordinal) { repeat = Repeat.entries[it]; touched = true; paint() }
        }
        addView(repeatLine, lp(MATCH, WRAP))
        val now = java.util.Calendar.getInstance()
        fun day(add: Int, hour: Int) = (now.clone() as java.util.Calendar).apply {
            add(java.util.Calendar.DAY_OF_YEAR, add)
            set(java.util.Calendar.HOUR_OF_DAY, hour)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        addView(row {
            val quick = listOf("1 giờ nữa" to { System.currentTimeMillis() / 60_000 * 60_000 + 3_600_000 },
                if (now.get(java.util.Calendar.HOUR_OF_DAY) < 20) "Tối nay" to { day(0, 20) } else "Tối mai" to { day(1, 20) },
                "Sáng mai" to { day(1, 8) })
            quick.forEachIndexed { i, (name, time) ->
                addView(pill(name, p) { set(time()) }.apply { setPadding(dp(4), 0, dp(4), 0) }, lp(0, dp(48), 1f, l = if (i == 0) 0 else dp(8)))
            }
        }, lp(MATCH, WRAP, t = dp(6)))
    }
    paint()
    val d = show(if (t == null) "Thêm việc" else "Sửa việc", ScrollView(this).apply { addView(box) }, p) {
        setPositiveButton("Lưu") { _, _ ->
            val s = e.text.toString().trim()
            if (s.isEmpty()) return@setPositiveButton
            // Giờ gõ ngay trong câu cũng được hiểu, trừ khi đã tự chọn giờ
            if (t == null && !touched) return@setPositiveButton addTask(Phrase.read(s))
            val task = t ?: Notebook.Task(s).also { Notebook.tasks.add(0, it) }
            task.text = s
            if (touched) {
                task.done = false
                task.schedule(at, repeat)
                Reminders.dismiss(task)
            }
            Notebook.save()
            if (at > 0 && touched) Reminders.ask(this@editTask)
        }
        setNegativeButton("Hủy", null)
        if (t != null) setNeutralButton("Xóa") { _, _ ->
            Reminders.dismiss(t)
            Notebook.tasks.remove(t)
            Notebook.save()
        }
    }
    d?.window?.setSoftInputMode(if (t == null) WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE else WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
    if (t == null) e.requestFocus()
}

fun Activity.addTask(f: Phrase.Found) {
    Notebook.tasks.add(0, Notebook.Task(f.text, false, f.at, f.repeat))
    Notebook.save()
    if (f.at > 0) Reminders.ask(this)
}

/** Chạm vòng tròn trước một việc. */
fun Activity.tickTask(t: Notebook.Task) {
    Reminders.dismiss(t)
    if (t.done) t.done = false else t.finish()
    Notebook.save()
    if (!t.done && t.repeat != Repeat.NONE) toast(this, "Lần tới: ${Time.moment(this, t.at)}")
}

/** Chọn một ngày, kể cả ngày đã qua. */
fun Activity.pickDate(done: (java.util.Calendar) -> Unit) {
    val c = java.util.Calendar.getInstance()
    android.app.DatePickerDialog(this, if (Palette(this).dark) R.style.PickDark else R.style.PickLight, { _, y, m, d ->
        c.set(y, m, d)
        done(c)
    }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).apply { datePicker.firstDayOfWeek = java.util.Calendar.MONDAY }.show()
}

private fun Activity.pickMoment(from: Long, done: (Long) -> Unit) {
    val dark = Palette(this).dark
    val theme = if (dark) R.style.PickDark else R.style.PickLight
    val c = java.util.Calendar.getInstance()
    if (from > 0) c.timeInMillis = from else c.add(java.util.Calendar.HOUR_OF_DAY, 1)
    android.app.DatePickerDialog(this, theme, { _, y, m, d ->
        android.app.TimePickerDialog(this, theme, { _, h, min ->
            c.set(y, m, d, h, min, 0)
            c.set(java.util.Calendar.MILLISECOND, 0)
            if (c.timeInMillis <= System.currentTimeMillis()) toast(this, "Giờ này đã qua, hãy chọn giờ khác") else done(c.timeInMillis)
        }, c.get(java.util.Calendar.HOUR_OF_DAY), if (from > 0) c.get(java.util.Calendar.MINUTE) else 0, android.text.format.DateFormat.is24HourFormat(this)).show()
    }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).apply {
        datePicker.firstDayOfWeek = java.util.Calendar.MONDAY
        datePicker.minDate = System.currentTimeMillis() - 1000
    }.show()
}
