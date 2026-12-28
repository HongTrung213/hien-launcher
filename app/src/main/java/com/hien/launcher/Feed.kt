package com.hien.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar

/** Trang bên trái màn hình chính: lời chào, thời tiết, rồi các thẻ theo thứ tự người dùng chọn. */
@SuppressLint("ViewConstructor", "SetTextI18n")
class Feed(private val host: LauncherActivity, private val p: Palette) : ScrollView(host) {
    private val box = host.column()
    private val greeting = host.label("", 28, p.text, Font.bold(host))
    private val dateLine = host.label("", 16, p.dim, lines = 2)
    private val weather = host.row()
    private val often = host.row()
    private val oftenCard = card("Hay dùng", R.drawable.ic_apps, Palette.Tone.LAYOUT, null, often)
    private val events = host.column()
    private val tasks = TaskPane(host, p)
    private val notes = NotePane(host, p)
    private val usage = host.column()

    private val shown = FeedCards.read(Prefs.feedCards)
    private val cards: Map<String, View>
    private fun on(id: String) = shown.any { it.first.id == id && it.second }

    /** Cuộn tới một thẻ; thẻ đang ẩn thì tạm hiện ra. */
    fun jump(id: String) {
        val v = cards[id] ?: return
        v.visibility = VISIBLE
        post { smoothScrollTo(0, (v.top - box.paddingTop).coerceAtLeast(0)) }
    }

    init {
        setBackgroundColor(androidx.core.graphics.ColorUtils.setAlphaComponent(p.ground, 0xF2))
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        Notebook.load()
        box.addView(greeting, lp(MATCH, WRAP, l = dp(4)))
        box.addView(dateLine, lp(MATCH, WRAP, l = dp(4), t = dp(6), b = dp(6)))
        weather.setOnClickListener { host.openWeather() }
        weather.minimumHeight = dp(80)
        weather.background = host.ripple(p.soft, dp(Corner.CARD).toFloat(), p.dark)
        weather.setPadding(dp(20), dp(12), dp(20), dp(12))
        weather.springy(.98f)
        box.addView(weather, lp(MATCH, WRAP, t = dp(12)))
        cards = mapOf("often" to oftenCard, "tasks" to card("Việc cần làm", R.drawable.ic_tasks, Palette.Tone.DAILY, null, tasks), "notes" to card("Ghi chú", R.drawable.ic_note, Palette.Tone.CARE, null, notes),
            "usage" to card("Thời gian dùng máy", R.drawable.ic_usage, Palette.Tone.LOOK, null, usage),
            "events" to card("Lịch", R.drawable.ic_calendar, Palette.Tone.TALK, "Thêm sự kiện" to {
                host.open(Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI), "Không tìm thấy ứng dụng lịch")
            }, events))
        for ((c, on) in shown) cards[c.id]?.let {
            box.addView(it)
            if (!on) it.visibility = GONE
        }
        if (Prefs.history) box.addView(host.row {
            background = host.ripple(p.card, dp(Corner.CARD).toFloat(), p.dark)
            minimumHeight = dp(68)
            setPadding(dp(16), 0, dp(16), 0)
            springy(.98f)
            addView(host.badge(R.drawable.ic_history, p, Palette.Tone.TALK, 36), lp(dp(36), dp(36), r = dp(12)))
            addView(host.label("Lịch sử thông báo", 18, p.text, Font.bold(host)), lp(0, WRAP, 1f))
            addView(host.icon(R.drawable.ic_chevron, p.dim), lp(dp(20), dp(20)))
            setOnClickListener { host.openHistory() }
        }, lp(MATCH, WRAP, t = dp(12)))
        box.addView(host.quiet("Sắp xếp trang này", p) { host.openSettings("feed") }, lp(MATCH, dp(48), t = dp(12)))
        addView(box)
    }

    private var navBar = 0
    private var statusBar = 0
    private val veil = android.graphics.Paint().apply { color = androidx.core.graphics.ColorUtils.setAlphaComponent(p.ground, 0xE0) }

    fun insets(top: Int, bottom: Int) {
        navBar = bottom
        statusBar = top
        box.setPadding(dp(16), top + dp(20), dp(16), bottom + dp(24))
    }

    /** Phủ nhẹ dưới ba nút điều hướng và dưới giờ của máy, để chữ đang cuộn không lẫn vào. */
    override fun dispatchDraw(c: android.graphics.Canvas) {
        super.dispatchDraw(c)
        if (scrollY > 0) c.drawRect(0f, scrollY.toFloat(), width.toFloat(), (scrollY + statusBar).toFloat(), veil)
        if (navBar > dp(30)) c.drawRect(0f, (scrollY + height - navBar).toFloat(), width.toFloat(), (scrollY + height).toFloat(), veil)
    }

    private fun card(title: String, icon: Int, tone: Palette.Tone, action: Pair<String, () -> Unit>?, body: View) = host.column {
        background = round(p.card, dp(Corner.CARD).toFloat())
        setPadding(dp(16), dp(10), dp(8), dp(16))
        layoutParams = lp(MATCH, WRAP, t = dp(12))
        addView(host.row {
            minimumHeight = dp(52)
            addView(host.badge(icon, p, tone, 36), lp(dp(36), dp(36), r = dp(12)))
            addView(host.label(title, 18, p.text, Font.bold(host)), lp(0, WRAP, 1f))
            if (action != null) addView(host.iconButton(R.drawable.ic_add, p.accent, action.first, p.dark, action.second), lp(dp(48), dp(48)))
        })
        addView(body, lp(MATCH, WRAP, t = dp(4), r = dp(8)))
    }

    fun refresh() {
        tick()
        if (on("often")) fillOften()
        if (on("events")) fillEvents()
        fillTasks()
        fillNotes()
        if (on("usage")) fillUsage()
    }

    fun tick() {
        val c = Calendar.getInstance()
        val l = Lunar.of(c)
        greeting.text = Time.greeting(c.get(Calendar.HOUR_OF_DAY))
        dateLine.text = "${Time.date(c)}, âm lịch ${l.day} tháng ${l.month}${if (l.leap) " nhuận" else ""} năm ${l.yearName}"
        weather.removeAllViews()
        val w = Weather.now
        weather.addView(host.icon(if (w != null) Weather.icon(w) else R.drawable.ic_partly, p.onSoft).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER }, lp(dp(40), dp(40), r = dp(16)))
        if (w != null) weather.addView(host.label("${w.temp}°", 32, p.onSoft, Font.medium(host)), lp(WRAP, WRAP, r = dp(16)))
        weather.addView(host.column {
            addView(host.label(when {
                w != null -> "${Weather.describe(w.code)} ở ${Prefs.city}"
                Prefs.city.isEmpty() -> "Chọn thành phố để xem thời tiết"
                else -> "Chưa tải được thời tiết ${Prefs.city}"
            }, 16, p.onSoft, Font.medium(host), 2))
            if (w != null) addView(host.label("Từ ${w.min}° đến ${w.max}°", 14, p.onSoft), lp(WRAP, WRAP, t = dp(4)))
        }, lp(0, WRAP, 1f))
    }

    private fun fillOften() {
        often.removeAllViews()
        val apps = Usage.frequent(5)
        oftenCard.visibility = if (apps.isEmpty()) GONE else VISIBLE
        for (i in 0 until 5) {
            val a = apps.getOrNull(i)
            val v = if (a == null) View(host) else BubbleView(host).apply {
                style(p.text, false, dp(48), true)
                bind(a)
                setOnClickListener { Apps.launch(it, a.key) }
            }
            often.addView(v, lp(0, dp(78), 1f))
        }
    }

    private fun line(text: String, sub: String? = null, click: () -> Unit) = host.column {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(48)
        background = host.ripple(0, dp(Corner.SMALL).toFloat(), p.dark)
        addView(host.label(text, 16, p.text, lines = 3))
        if (sub != null) addView(host.label(sub, 14, p.dim), lp(WRAP, WRAP, t = dp(3)))
        setOnClickListener { click() }
    }

    private fun hint(s: String) = host.label(s, 14, p.dim, lines = 3).apply { setPadding(0, dp(4), 0, dp(8)) }

    private class Event(val id: Long, val title: String, val begin: Long, val end: Long, val allDay: Boolean)

    private fun fillEvents() {
        val granted = host.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        if (!Prefs.calendar || !granted) {
            events.removeAllViews()
            events.addView(hint("Hiện các sự kiện trong 7 ngày tới từ lịch trên máy."))
            events.addView(host.pill("Bật thẻ lịch", p) { host.enableCalendar() }, lp(WRAP, dp(48)))
            return
        }
        val cr = host.contentResolver
        Exec.io.execute {
            val now = System.currentTimeMillis()
            val found = safe("đọc lịch") {
                val u = CalendarContract.Instances.CONTENT_URI.buildUpon()
                ContentUris.appendId(u, now)
                ContentUris.appendId(u, now + 7 * 86_400_000L)
                val cols = arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY)
                cr.query(u.build(), cols, "${CalendarContract.Instances.VISIBLE}=1", null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                    val out = mutableListOf<Event>()
                    while (c.moveToNext() && out.size < 4) out += Event(c.getLong(0), c.getString(1).orEmpty().ifBlank { "(Không có tiêu đề)" }, c.getLong(2), c.getLong(3), c.getInt(4) == 1)
                    out
                }
            }
            Exec.main.post {
                events.removeAllViews()
                if (found == null) events.addView(hint("Không đọc được lịch trên máy."))
                else if (found.isEmpty()) events.addView(hint("Không có sự kiện nào trong 7 ngày tới."))
                found?.forEach { e ->
                    events.addView(line(e.title, eventTime(e)) {
                        host.open(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id))
                            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e.end))
                    })
                }
            }
        }
    }

    private fun eventTime(e: Event): String {
        // Sự kiện cả ngày được lưu theo giờ UTC
        val c = Calendar.getInstance(if (e.allDay) java.util.TimeZone.getTimeZone("UTC") else java.util.TimeZone.getDefault()).apply { timeInMillis = e.begin }
        val t = Calendar.getInstance()
        fun same(a: Calendar) = a.get(Calendar.YEAR) == c.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)
        val today = same(t)
        t.add(Calendar.DAY_OF_YEAR, 1)
        val day = if (today) "Hôm nay" else if (same(t)) "Ngày mai" else Time.date(c)
        return if (e.allDay) "$day, cả ngày" else "$day, ${Time.clock(host, c)}"
    }

    private fun fillUsage() {
        if (!ScreenTime.allowed(host)) {
            usage.removeAllViews()
            usage.addView(hint("Xem hôm nay bạn dùng ứng dụng nào nhiều nhất. Số liệu chỉ nằm trên máy."))
            usage.addView(host.pill("Bật", p) { host.askUsage() }, lp(WRAP, dp(48)))
            return
        }
        Exec.io.execute {
            val got = ScreenTime.read(host.applicationContext)
            Exec.main.post {
                usage.removeAllViews()
                if (got == null) return@post usage.addView(hint("Máy không cho đọc thời gian dùng."))
                // Chỉ tính ứng dụng người dùng mở được, bỏ hộp thoại hệ thống và launcher khác
                val known = Apps.all.associateBy { it.pkg }
                val today = got.first.apps.filter { it.first in known }
                val before = got.second.apps.filter { it.first in known }.sumOf { it.second }
                usage.addView(host.label(ScreenTime.say(today.sumOf { it.second }), 28, p.text, Font.medium(host)))
                usage.addView(host.label("Hôm nay. Cả ngày hôm qua: ${ScreenTime.say(before).lowercase(VI)}", 14, p.dim, lines = 2), lp(WRAP, WRAP, t = dp(4), b = dp(8)))
                val shown = today.take(5).map { (pkg, ms) -> known.getValue(pkg) to ms }
                val most = shown.firstOrNull()?.second ?: 1
                for ((a, ms) in shown) usage.addView(host.row {
                    minimumHeight = dp(52)
                    background = host.ripple(0, dp(Corner.SMALL).toFloat(), p.dark)
                    val img = android.widget.ImageView(host)
                    IconCache.load(a.key) { img.setImageBitmap(it) }
                    addView(img, lp(dp(32), dp(32), r = dp(12)))
                    addView(host.column {
                        addView(host.row {
                            addView(host.label(a.label, 16, p.text), lp(0, WRAP, 1f))
                            addView(host.label(ScreenTime.say(ms), 14, p.dim), lp(WRAP, WRAP, l = dp(8)))
                        })
                        val part = (ms / most.toFloat()).coerceIn(.02f, 1f)
                        addView(host.row {
                            addView(View(host).apply { background = round(p.accent, dp(3).toFloat()) }, lp(0, dp(5), part))
                            addView(View(host), lp(0, dp(5), 1 - part))
                        }, lp(MATCH, WRAP, t = dp(6)))
                    }, lp(0, WRAP, 1f))
                    setOnClickListener { Apps.launch(img, a.key) }
                }, lp(MATCH, WRAP))
            }
        }
    }

    fun fillTasks() = tasks.fill()
    fun fillNotes() = notes.fill()
}
