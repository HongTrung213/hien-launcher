package com.hien.launcher

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Calendar

/** Xem lại thông báo đã qua: tìm, lọc theo ứng dụng, chạm để đọc đủ, nhấn giữ để xóa hay sao chép. */
@SuppressLint("NotifyDataSetChanged", "SetTextI18n")
class HistoryActivity : ComponentActivity() {
    private lateinit var p: Palette
    private lateinit var field: EditText
    private lateinit var clear: View
    private lateinit var chips: LinearLayout
    private lateinit var strip: View
    private lateinit var list: RecyclerView
    private lateinit var empty: LinearLayout
    private val rows = mutableListOf<Any>() // Entry hoặc tên ngày
    private var last: Past.Entry? = null
    private var pkg: String? = null
    private var more = false
    private var loading = false
    private var turn = 0
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { pkg = null; field.setText(""); fresh() }
    }
    /** Đang cuộn xem tin cũ thì không giật danh sách về đầu. */
    private val onPast: () -> Unit = { if (!list.canScrollVertically(-1) || stale) fresh() }
    private var stale = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        p = Palette(this)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(p.ground))
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !p.dark
            isAppearanceLightNavigationBars = !p.dark
        }
        pkg = b?.getString("pkg")
        val col = column { isFocusableInTouchMode = true } // để ô tìm không tự nhận con trỏ
        col.addView(row {
            addView(iconButton(R.drawable.ic_back, p.text, "Quay lại", p.dark) { finish() }, lp(dp(48), dp(48)))
            addView(label("Lịch sử thông báo", 22, p.text, Font.bold(context)).also { ViewCompat.setAccessibilityHeading(it, true) }, lp(0, WRAP, 1f, l = dp(4)))
            addView(iconButton(R.drawable.ic_settings, p.text, "Cài đặt lịch sử thông báo", p.dark) {
                SettingsActivity.want = "history"
                open(Intent(context, SettingsActivity::class.java))
            }, lp(dp(48), dp(48)))
        }, lp(MATCH, dp(56), l = dp(4), r = dp(4)))

        clear = iconButton(R.drawable.ic_close, p.dim, "Xóa chữ đang tìm", p.dark) { field.setText("") }.apply { visibility = View.GONE }
        field = EditText(this).apply {
            background = null
            hint = "Tìm trong thông báo"
            setHintTextColor(p.dim)
            setTextColor(p.text)
            textSize = 16f
            typeface = Font.regular(context)
            setPadding(0, 0, 0, 0)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_FULLSCREEN
            onText { clear.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE; fresh() }
        }
        col.addView(row {
            background = round(p.card, dp(Corner.PILL).toFloat())
            addView(icon(R.drawable.ic_search, p.accent), lp(dp(24), dp(24), l = dp(18), r = dp(14)))
            addView(field, lp(0, MATCH, 1f))
            addView(clear, lp(dp(48), dp(48)))
        }, lp(MATCH, dp(56), l = dp(16), t = dp(4), r = dp(16)))

        chips = row { setPadding(dp(16), 0, dp(16), 0) }
        strip = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }
        col.addView(strip, lp(MATCH, WRAP, t = dp(10), b = dp(2)))

        empty = column { gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(32), dp(56), dp(32), 0); visibility = View.GONE }
        col.addView(empty, lp(MATCH, WRAP))

        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = Rows()
            itemAnimator = null
            clipToPadding = false
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(v: RecyclerView, dx: Int, dy: Int) {
                    if (more && !loading && (layoutManager as LinearLayoutManager).findLastVisibleItemPosition() > rows.size - 20) next()
                }
            })
        }
        col.addView(list, lp(MATCH, 0, 1f))
        setContentView(col)
        ViewCompat.setOnApplyWindowInsetsListener(col) { v, w ->
            val i = w.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = w.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(i.left, i.top, i.right, 0)
            @Suppress("DEPRECATION") // máy dùng ba nút điều hướng: nút phải nằm trên nền chứ không lẫn vào chữ đang cuộn
            window.navigationBarColor = if (i.bottom > dp(30)) androidx.core.graphics.ColorUtils.setAlphaComponent(p.ground, 0xF2) else 0
            list.setPadding(0, 0, 0, maxOf(i.bottom, ime.bottom) + dp(16))
            w
        }
        onBackPressedDispatcher.addCallback(this, back)
    }

    override fun onSaveInstanceState(b: Bundle) {
        super.onSaveInstanceState(b)
        b.putString("pkg", pkg)
    }

    override fun onStart() { super.onStart(); Past.onChange += onPast; fresh() }
    override fun onStop() { Past.onChange -= onPast; super.onStop() }

    /** Nạp lại từ đầu. */
    private fun fresh() {
        stale = false
        val t = ++turn
        back.isEnabled = pkg != null || field.text.isNotEmpty()
        loading = true
        Past.sources { if (t == turn) apps(it) }
        Past.load(field.text.toString(), pkg, null, PAGE) {
            if (t != turn || isDestroyed) return@load
            rows.clear()
            last = null
            add(it)
            list.adapter?.notifyDataSetChanged()
            list.scrollToPosition(0)
            blank()
        }
    }

    private fun next() {
        loading = true
        val t = turn
        Past.load(field.text.toString(), pkg, last, PAGE) {
            if (t != turn || isDestroyed) return@load
            val at = rows.size
            add(it)
            list.post { list.adapter?.notifyItemRangeInserted(at, rows.size - at) }
        }
    }

    private fun add(some: List<Past.Entry>) {
        for (e in some) {
            val d = day(e.at)
            if (last == null || day(last!!.at) != d) rows += d
            rows += e
            last = e
        }
        more = some.size == PAGE
        loading = false
    }

    private fun day(at: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = at }
        val t = Calendar.getInstance()
        fun same() = t.get(Calendar.YEAR) == c.get(Calendar.YEAR) && t.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)
        if (same()) return "Hôm nay"
        t.add(Calendar.DAY_OF_YEAR, -1)
        return if (same()) "Hôm qua" else Time.date(c)
    }

    private fun clock(at: Long) = Time.clock(this, Calendar.getInstance().apply { timeInMillis = at })

    private fun blank() {
        empty.removeAllViews()
        val none = rows.isEmpty()
        empty.visibility = if (none) View.VISIBLE else View.GONE
        list.visibility = if (none) View.GONE else View.VISIBLE
        if (!none) return
        fun say(title: String, note: String, button: String? = null, click: () -> Unit = {}) {
            empty.addView(badge(R.drawable.ic_history, p, Palette.Tone.TALK, 72), lp(dp(72), dp(72)))
            empty.addView(label(title, 22, p.text, Font.bold(this), 2).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP, t = dp(16)))
            empty.addView(label(note, 16, p.dim, lines = 6).apply { gravity = Gravity.CENTER; setLineSpacing(dp(3).toFloat(), 1f) }, lp(MATCH, WRAP, t = dp(8), b = dp(20)))
            if (button != null) empty.addView(pill(button, p, true, click), lp(WRAP, dp(48)))
        }
        when {
            !Prefs.history -> say("Chưa lưu lịch sử", "Bật lên để xem lại thông báo đã qua, kể cả khi đã lỡ gạt đi. Hiên chỉ lưu chữ, chỉ trên máy này.", "Bật lưu lịch sử") { Past.turn(this, true); fresh() }
            !Badges.allowed(this) -> say("Chưa đọc được thông báo", "Hiên cần quyền truy cập thông báo để lưu lịch sử.", "Cấp quyền") { askHistory() }
            field.text.isNotEmpty() || pkg != null -> say("Không tìm thấy", "Thử từ khác hoặc chọn Tất cả ứng dụng.")
            else -> say("Chưa có thông báo nào", "Từ giờ có thông báo mới thì sẽ hiện ở đây.")
        }
    }

    private fun apps(all: List<Past.Source>) {
        if (isDestroyed) return
        chips.removeAllViews()
        strip.visibility = if (all.isEmpty()) View.GONE else View.VISIBLE
        fun chip(name: String, on: Boolean, key: String?, click: () -> Unit) = chips.addView(row {
            minimumHeight = dp(48)
            setPadding(dp(if (key == null) 16 else 10), 0, dp(16), 0)
            background = ripple(if (on) p.accent else p.card, dp(Corner.PILL).toFloat(), p.dark)
            if (key != null) {
                val img = ImageView(context)
                IconCache.load(key) { img.setImageBitmap(it) }
                addView(img, lp(dp(24), dp(24), r = dp(8)))
            }
            addView(label(name, 14, if (on) p.onAccent else p.text, Font.medium(context)))
            ViewCompat.setStateDescription(this, if (on) "Đang chọn" else null)
            setOnClickListener { click() }
        }, lp(WRAP, dp(48), r = dp(8)))
        chip("Tất cả", pkg == null, null) { pkg = null; fresh() }
        for (s in all.take(30)) chip("${Bubbles.label(s.pkg)}  ${s.count}", pkg == s.pkg, Apps.all.find { it.pkg == s.pkg }?.key) { pkg = if (pkg == s.pkg) null else s.pkg; fresh() }
    }

    private fun read(e: Past.Entry) = confirm(e.title.ifEmpty { Bubbles.label(e.pkg) }, "${Bubbles.label(e.pkg)}, ${day(e.at).replaceFirstChar { it.lowercase(VI) }} lúc ${clock(e.at)}\n\n${e.text}", "Mở ứng dụng", "Đóng") { Past.open(this, e) }

    private fun menu(e: Past.Entry) {
        val name = Bubbles.label(e.pkg)
        choose(e.title.ifEmpty { name }, listOf("Sao chép nội dung", "Chỉ xem $name", "Xóa thông báo này", "Xóa hết của $name", "Không lưu $name nữa"), -1) { i ->
            when (i) {
                0 -> safe("sao chép") {
                    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(e.title, e.text.ifEmpty { e.title }))
                    toast(this, "Đã sao chép")
                }
                1 -> { pkg = e.pkg; fresh() }
                2 -> { drop(e); Past.delete(e) }
                3 -> confirm("Xóa hết thông báo của $name?", "Các thông báo đã lưu của ứng dụng này sẽ mất hẳn.", "Xóa hết", danger = true) { stale = true; pkg = null; Past.deleteApp(e.pkg) }
                4 -> { Prefs.set("historyOff", Prefs.historyOff + e.pkg); toast(this, "Từ giờ không lưu $name. Bật lại trong cài đặt lịch sử") }
            }
        }
    }

    /** Bỏ ngay một dòng tại chỗ, để đang xem ở đâu vẫn ở đó. Ngày không còn dòng nào thì bỏ cả tên ngày. */
    private fun drop(e: Past.Entry) {
        val i = rows.indexOf(e)
        if (i < 0) return
        rows.removeAt(i)
        if (rows.getOrNull(i - 1) is String && rows.getOrNull(i) !is Past.Entry) rows.removeAt(i - 1)
        list.adapter?.notifyDataSetChanged()
        blank()
    }

    private inner class Rows : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(i: Int) = if (rows[i] is String) 0 else 1
        override fun onCreateViewHolder(g: ViewGroup, t: Int): RecyclerView.ViewHolder {
            val v = if (t == 0) label("", 16, p.accent, Font.bold(this@HistoryActivity)).apply {
                setPadding(dp(20), dp(20), dp(20), dp(10))
                ViewCompat.setAccessibilityHeading(this, true)
            } else Line()
            v.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { if (t == 1) setMargins(dp(16), 0, dp(16), dp(3)) }
            return object : RecyclerView.ViewHolder(v) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) = when (val r = rows[i]) {
            is Past.Entry -> (h.itemView as Line).apply {
                background = groupShape(p, rows.getOrNull(i - 1) !is Past.Entry, rows.getOrNull(i + 1) !is Past.Entry)
            }.bind(r)
            else -> (h.itemView as TextView).text = r as String
        }
    }

    @SuppressLint("ViewConstructor")
    private inner class Line : LinearLayout(this) {
        private val img = ImageView(context)
        private val app = context.label("", 12, p.dim, Font.medium(context))
        private val time = context.label("", 12, p.dim).apply { fontFeatureSettings = "tnum" }
        private val title = context.label("", 16, p.text, Font.medium(context))
        private val text = context.label("", 14, p.text, lines = 3).apply { setLineSpacing(dp(2).toFloat(), 1f) }

        init {
            setPadding(dp(14), dp(14), dp(16), dp(14))
            addView(img, lp(dp(40), dp(40), t = dp(2), r = dp(14)))
            addView(context.column {
                addView(context.row {
                    addView(app, lp(0, WRAP, 1f))
                    addView(time, lp(WRAP, WRAP, l = dp(8)))
                }, lp(MATCH, WRAP))
                addView(title, lp(MATCH, WRAP, t = dp(4)))
                addView(text, lp(MATCH, WRAP, t = dp(3)))
            }, lp(0, WRAP, 1f))
        }

        fun bind(e: Past.Entry) {
            val key = Past.app(e)?.key
            if (key == null || img.tag != key) img.setImageResource(R.drawable.ic_bell)
            img.imageTintList = if (key == null) android.content.res.ColorStateList.valueOf(p.dim) else null
            img.tag = key
            if (key != null) IconCache.load(key) { if (img.tag == key) img.setImageBitmap(it) }
            app.text = Bubbles.label(e.pkg)
            time.text = clock(e.at)
            title.text = e.title
            title.visibility = if (e.title.isEmpty()) GONE else VISIBLE
            text.text = e.text
            text.visibility = if (e.text.isEmpty()) GONE else VISIBLE
            setOnClickListener { read(e) }
            setOnLongClickListener { menu(e); true }
        }
    }

    private companion object { const val PAGE = 100 }
}
