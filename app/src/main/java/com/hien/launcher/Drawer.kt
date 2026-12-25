package com.hien.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

/** Ngăn ứng dụng: ô tìm kiếm, hàng mở gần đây, danh sách theo chữ cái và thanh chữ để nhảy nhanh. */
@SuppressLint("ViewConstructor", "NotifyDataSetChanged")
class Drawer(private val host: LauncherActivity, private val p: Palette) : LinearLayout(host) {
    private sealed class Row {
        class Head(val text: String) : Row()
        object Line : Row()
        class App(val app: AppInfo, val small: Boolean) : Row()
        /** Một hàng ứng dụng cùng chữ cái đầu; [mark] chỉ có ở hàng đầu tiên của chữ cái đó. */
        class Group(val mark: String, val apps: List<AppInfo>) : Row()
        class Task(val task: Notebook.Task) : Row()
        class Person(val who: Finder.Person) : Row()
        class Action(val text: String, val icon: Int, val run: () -> Unit) : Row()
    }

    private val rows = mutableListOf<Row>()
    /** Vị trí của ứng dụng đầu tiên ứng với mỗi chữ cái. */
    private val starts = LinkedHashMap<String, Int>()
    private var shownRecent: List<String>? = null
    private val list = RecyclerView(host)
    private val field = EditText(host)
    private val clear = host.iconButton(R.drawable.ic_close, p.dim, "Xóa chữ đang tìm", p.dark) { field.setText("") }
    private val letters = LetterBar(host, p) { jump(it) }
    private val adapter = Adapter()
    private val cols = if (Prefs.drawerList) 4 else Prefs.drawerCols
    private val apps = host.row()
    private val tasks = TaskPane(host, p)
    private val notes = NotePane(host, p)
    private val panes = listOf<View>(apps, tasks, notes)
    private val tabs = host.row()
    private var tab = APPS
    /** Phần đang cuộn được, để vuốt xuống từ đầu danh sách là đóng ngăn. */
    private val scroller: View get() = when (tab) { TASKS -> tasks.scroll; NOTES -> notes.scroll; else -> list }
    private val glide = Glide { move(it) }
    private val back = android.graphics.drawable.GradientDrawable()
    private var rounded = false

    /** Bo góc trên trong lúc trượt; mở hết thì vuông để kín mép màn hình. */
    private fun corners(on: Boolean) {
        if (rounded == on) return
        rounded = on
        val r = if (on) dp(28).toFloat() else 0f
        back.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
    }

    /** 0 là đóng, 1 là mở hết. */
    var progress = 0f
        private set
    var onProgress: (Float) -> Unit = {}
    val isOpen get() = progress > 0f

    init {
        orientation = VERTICAL
        back.setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(p.ground, 255 * Prefs.drawerAlpha / 100))
        background = back
        corners(true)
        isFocusable = false // không thì cả lớp bị tô xám khi dùng phím Quay lại hay bàn phím
        isClickable = true
        visibility = INVISIBLE

        val bar = host.row {
            background = round(p.field, dp(26).toFloat())
            setPadding(dp(16), 0, dp(4), 0)
            addView(host.icon(R.drawable.ic_search, p.dim), lp(dp(22), dp(22), r = dp(12)))
            addView(field, lp(0, MATCH, 1f))
            addView(clear, lp(dp(48), dp(48)))
        }
        field.apply {
            background = null
            hint = "Tìm ứng dụng, người, ghi chú"
            setHintTextColor(p.dim)
            setTextColor(p.text)
            textSize = 16f
            typeface = Font.regular(host)
            setPadding(0, 0, 0, 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setOnEditorActionListener { _, _, _ -> runFirst(); true }
            onText { refresh() }
        }
        addView(bar, lp(MATCH, dp(52), l = dp(16), t = dp(12), r = dp(16), b = dp(8)))
        addView(tabs, lp(MATCH, dp(44), l = dp(16), r = dp(16), b = dp(6)))

        list.layoutManager = GridLayoutManager(host, cols).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(i: Int) = if ((rows.getOrNull(i) as? Row.App)?.small == true) 1 else cols
            }
        }
        list.adapter = adapter
        list.itemAnimator = null
        list.setHasFixedSize(true)
        list.setItemViewCacheSize(cols * 3)
        list.recycledViewPool.setMaxRecycledViews(1, cols * 10)
        list.clipToPadding = false
        list.setPadding(dp(8), 0, dp(4), dp(24))
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(r: RecyclerView, dx: Int, dy: Int) = markLetter()
            override fun onScrollStateChanged(r: RecyclerView, s: Int) {
                if (s == RecyclerView.SCROLL_STATE_DRAGGING) keyboard(false)
            }
        })
        apps.addView(list, lp(0, MATCH, 1f))
        apps.addView(letters, lp(dp(28), MATCH))
        addView(FrameLayout(host).apply { for (v in panes) addView(v, FrameLayout.LayoutParams(MATCH, MATCH)) }, lp(MATCH, 0, 1f))
        show(APPS)
        refresh()
    }

    /** Chuyển thẻ; [slide] khác 0 thì trang mới trượt vào từ phía đó. */
    fun show(to: Int, slide: Int = 0) {
        tab = to
        if (field.text.isNotEmpty()) field.setText("") // chữ đang tìm che mất thẻ
        paint()
        if (slide != 0 && isAttachedToWindow) panes[to].let { v ->
            v.translationX = dp(48).toFloat() * slide
            v.alpha = 0f
            v.animate().translationX(0f).alpha(1f).setDuration(180).setInterpolator(EASE).withLayer().start()
        }
    }

    private fun paint() {
        val at = if (field.text.isEmpty()) tab else APPS
        panes.forEachIndexed { i, v -> v.visibility = if (i == at) VISIBLE else GONE }
        tabs.visibility = if (field.text.isEmpty()) VISIBLE else GONE
        tabs.removeAllViews()
        val open = Notebook.tasks.count { !it.done }
        listOf("Ứng dụng", if (open > 0) "Nhắc việc $open" else "Nhắc việc", "Ghi chú").forEachIndexed { i, n ->
            tabs.addView(host.label(n, 15, if (i == tab) p.accent else p.dim, if (i == tab) Font.bold(host) else Font.medium(host)).apply {
                gravity = Gravity.CENTER
                background = android.graphics.drawable.InsetDrawable(host.ripple(if (i == tab) p.soft else 0, dp(18).toFloat(), p.dark), 0, dp(4), 0, dp(4))
                setPadding(dp(16), 0, dp(16), 0) // sau nền, vì nền có viền trong sẽ ghi đè khoảng cách
                androidx.core.view.ViewCompat.setStateDescription(this, if (i == tab) "Đang chọn" else null)
                setOnClickListener { if (i != tab) { keyboard(false); show(i, if (i > tab) 1 else -1) } }
            }, lp(WRAP, MATCH, r = dp(4)))
        }
    }

    /** Việc hoặc ghi chú vừa đổi ở đâu đó. */
    fun fillBook() {
        tasks.fill()
        notes.fill()
        paint()
        if (field.text.isNotEmpty()) refresh()
    }

    private var bottomBar = 0
    private val veil = android.graphics.Paint().apply { color = androidx.core.graphics.ColorUtils.setAlphaComponent(p.ground, 0xE0) }

    /** Phủ nhẹ dưới thanh điều hướng, để dòng cuối không lẫn vào các nút. */
    override fun dispatchDraw(c: android.graphics.Canvas) {
        super.dispatchDraw(c)
        if (bottomBar > dp(30)) c.drawRect(0f, (height - bottomBar).toFloat(), width.toFloat(), height.toFloat(), veil)
    }

    fun insets(top: Int, bottom: Int) {
        bottomBar = bottom
        setPadding(0, top, 0, 0)
        list.setPadding(list.paddingLeft, 0, list.paddingRight, bottom + dp(24))
        for (s in listOf(tasks.scroll, notes.scroll)) s.setPadding(if (s === tasks.scroll) dp(8) else 0, 0, if (s === tasks.scroll) dp(8) else 0, bottom + dp(24))
        letters.setPadding(0, dp(8), dp(4), bottom + dp(8))
    }

    /** Danh sách đang hiện có còn đúng không. Dựng lại lúc bắt đầu vuốt sẽ làm khựng khung hình đầu, nên chỉ làm khi cần. */
    private fun recents() = if (Prefs.drawerRecent) Usage.recent(cols).takeIf { it.size == cols }.orEmpty() else emptyList()

    fun freshen() {
        if (field.text.isNotEmpty()) field.setText("") else if (recents().map { it.key } != shownRecent) refresh()
    }

    fun refresh() {
        val q = VietText.plain(field.text.toString())
        val raw = field.text.toString().trim()
        rows.clear()
        starts.clear()
        clear.visibility = if (field.text.isEmpty()) INVISIBLE else VISIBLE
        if (raw.isEmpty()) {
            val r = recents()
            shownRecent = r.map { it.key }
            if (r.isNotEmpty()) {
                rows += Row.Head("Mở gần đây")
                if (Prefs.drawerList) rows += Row.Group("", r) else r.mapTo(rows) { Row.App(it, true) }
                rows += Row.Line
            }
            if (Prefs.drawerList) for ((l, same) in Apps.visible().groupBy { it.letter }) {
                starts[l] = rows.size
                same.chunked(cols).forEachIndexed { i, some -> rows += Row.Group(if (i == 0) l else "", some) }
            } else for (a in Apps.visible()) {
                if (a.letter !in starts) starts[a.letter] = rows.size
                rows += Row.App(a, true)
            }
        } else {
            Sum.of(raw)?.let { r ->
                rows += Row.Action("$raw = $r", R.drawable.ic_calc) {
                    safe("chép kết quả") { host.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Kết quả", r)) }
                    toast(host, "Đã chép $r")
                }
            }
            // Ứng dụng ẩn vẫn tìm được khi gõ đủ tên
            val hidden = Prefs.hidden
            Apps.all.mapNotNull { a ->
                val s = if (q.isEmpty()) -1 else VietText.score(a.plain, q)
                if (s < 0 || (a.key in hidden && s != 0)) null else a to s
            }.sortedBy { it.second }.mapTo(rows) { Row.App(it.first, !Prefs.drawerList) }
            if (q.length > 1) {
                Finder.load(host) { if (field.text.isNotEmpty()) refresh() }
                Finder.find(q).mapTo(rows) { Row.Person(it) }
                Finder.places(q).mapTo(rows) { s -> Row.Action("Cài đặt máy: ${s.name}", R.drawable.ic_settings) { host.open(Intent(s.action), "Máy này không có trang ${s.name}") } }
            }
            val digits = raw.filter { it.isDigit() }
            if (digits.length in 8..15 && raw.all { it.isDigit() || it in "+ .-()" }) rows += Row.Action("Gọi $raw", R.drawable.ic_phone) { Finder.dial(host, raw) }
            if (rows.isEmpty()) rows += Row.Head("Không có ứng dụng nào tên “$raw”")
            if (q.length > 1) {
                Notebook.sortedTasks().filter { q in VietText.plain(it.text) }.take(4).mapTo(rows) { Row.Task(it) }
                Notebook.sortedNotes().filter { q in VietText.plain(it.text) }.take(4).mapTo(rows) { n -> Row.Action(n.title, R.drawable.ic_note) { host.editNote(n) } }
            }
            val f = Phrase.read(raw)
            rows += Row.Action(if (f.at > 0) "Nhắc “${f.text}” ${Time.moment(host, f.at).replaceFirstChar { it.lowercase(VI) }}" else "Thêm việc “$raw”", R.drawable.ic_tasks) {
                field.setText("")
                show(TASKS)
                keyboard(false)
                host.addTask(f)
            }
            if (q.length > 1 && !Finder.allowed(host) && !Prefs.sp.getBoolean("noContacts", false)) rows += Row.Action("Tìm cả trong danh bạ", R.drawable.ic_contact) {
                Prefs.set("noContacts", true) // chỉ mời một lần; đổi ý thì bật trong Cài đặt Hiên
                host.requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), LauncherActivity.REQ_CONTACTS)
            }
            rows += Row.Action("Tìm “$raw” trên web", R.drawable.ic_web) { host.webSearch(raw) }
            rows += Row.Action("Tìm “$raw” trong CH Play", R.drawable.ic_store) {
                host.open(Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(raw) + "&c=apps")), "Máy không có CH Play")
            }
        }
        letters.visibility = if (raw.isEmpty()) VISIBLE else GONE
        letters.letters = starts.keys.toList()
        adapter.notifyDataSetChanged()
        paint()
        if (raw.isNotEmpty()) list.scrollToPosition(0)
        post { markLetter() }
    }

    fun contactsReady() { if (field.text.isNotEmpty()) refresh() }

    fun refreshBadges() {
        for (i in 0 until list.childCount) list.getChildAt(i).let { v -> if (v is BubbleView) v.refreshBadge() else if (v is AppRow) v.badge() else if (v is GroupRow) v.badges() }
    }

    private fun runFirst() {
        when (val r = rows.firstOrNull { it is Row.App || it is Row.Action || it is Row.Person }) {
            is Row.App -> Apps.launch(null, r.app.key)
            is Row.Action -> r.run()
            is Row.Person -> Finder.dial(host, r.who.number)
            else -> {}
        }
    }

    private fun jump(l: String) {
        val i = starts[l] ?: return
        (list.layoutManager as GridLayoutManager).scrollToPositionWithOffset(i, 0)
    }

    private fun markLetter() {
        val first = (list.layoutManager as GridLayoutManager).findFirstVisibleItemPosition()
        if (first < 0) return
        letters.current = starts.entries.lastOrNull { it.value <= first }?.key ?: ""
    }

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(i: Int) = when (val r = rows[i]) { is Row.Head -> 0; is Row.App -> if (r.small) 1 else 4; is Row.Action -> 2; is Row.Line -> 3; is Row.Task -> 5; is Row.Person -> 6; is Row.Group -> 7 }

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val v: View = when {
                type == 0 -> host.label("", 13, p.dim, Font.bold(host)).apply {
                    setPadding(dp(12), dp(14), dp(12), dp(6))
                    layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
                    androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
                }
                type == 3 -> View(host).apply {
                    background = android.graphics.drawable.InsetDrawable(android.graphics.drawable.ColorDrawable(p.line), dp(12), dp(6), dp(12), dp(9))
                    layoutParams = RecyclerView.LayoutParams(MATCH, dp(16))
                }
                type == 4 -> AppRow()
                type == 6 -> PersonRow()
                type == 7 -> GroupRow()
                type == 5 -> FrameLayout(host).apply { layoutParams = RecyclerView.LayoutParams(MATCH, WRAP) }
                type == 1 -> BubbleView(host).apply {
                    style(p.text, false, IconCache.sizeFor(cols), true)
                    layoutParams = RecyclerView.LayoutParams(MATCH, iconPx + dp(44))
                }
                else -> host.row {
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    background = host.ripple(0, dp(16).toFloat(), p.dark)
                    addView(host.icon(R.drawable.ic_apps, p.accent), lp(dp(42), dp(42), r = dp(14)))
                    addView(host.label("", 16, p.text), lp(0, WRAP, 1f))
                    minimumHeight = dp(56)
                    layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
                }
            }
            return Holder(v)
        }

        override fun onBindViewHolder(h: Holder, i: Int) {
            val v = h.itemView
            when (val r = rows[i]) {
                is Row.Head -> (v as android.widget.TextView).text = r.text
                is Row.App -> {
                    val grip = if (v is AppRow) v.apply { bind(r) }.icon else v.also { (it as BubbleView).bind(r.app) }
                    v.setOnClickListener { Apps.launch(grip, r.app.key) }
                    v.setOnLongClickListener { host.lift(grip, Item(Type.APP, r.app.key, r.app.label), Source.DRAWER); true }
                }
                is Row.Task -> (v as FrameLayout).run {
                    removeAllViews()
                    addView(host.taskRow(r.task, p))
                }
                is Row.Line -> {}
                is Row.Group -> (v as GroupRow).bind(r)
                is Row.Person -> (v as PersonRow).bind(r.who)
                is Row.Action -> {
                    val g = v as ViewGroup
                    val img = g.getChildAt(0) as android.widget.ImageView
                    img.imageTintList = tint(p.accent)
                    img.setImageResource(r.icon)
                    (g.getChildAt(1) as android.widget.TextView).text = r.text
                    v.setOnClickListener { r.run() }
                }
            }
        }
    }

    /** Chữ cái ở lề trái, bên cạnh là các ứng dụng bắt đầu bằng chữ đó. */
    private inner class GroupRow : LinearLayout(host) {
        private val size = IconCache.sizeFor(5)
        private val mark = host.label("", 22, p.accent, Font.bold(host)).apply {
            gravity = Gravity.CENTER
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        }
        private val cells = List(cols) {
            BubbleView(host).apply {
                style(p.text, false, size, true)
                twoLines = true
            }
        }

        init {
            isBaselineAligned = false
            layoutParams = RecyclerView.LayoutParams(MATCH, cells[0].tallHeight(1))
            addView(mark, lp(dp(36), size, t = dp(6)))
            for (c in cells) addView(c, lp(0, MATCH, 1f))
        }

        fun bind(r: Row.Group) {
            val room = (list.width.takeIf { it > 0 } ?: (resources.displayMetrics.widthPixels - dp(28))) - list.paddingLeft - list.paddingRight - dp(36)
            val tall = cells[0].tallHeight(if (r.apps.any { cells[0].wraps(it.label, room / cols) }) 2 else 1)
            if (layoutParams.height != tall) layoutParams = layoutParams.apply { height = tall }
            mark.text = r.mark
            mark.visibility = if (r.mark.isEmpty()) INVISIBLE else VISIBLE
            cells.forEachIndexed { i, c ->
                val a = r.apps.getOrNull(i)
                c.visibility = if (a == null) INVISIBLE else VISIBLE
                if (a == null) return@forEachIndexed
                c.bind(a)
                c.setOnClickListener { Apps.launch(c, a.key) }
                c.setOnLongClickListener { host.lift(c, Item(Type.APP, a.key, a.label), Source.DRAWER); true }
            }
        }

        fun badges() = cells.forEach { if (it.visibility == VISIBLE) it.refreshBadge() }
    }

    /** Một dòng ứng dụng trong kết quả tìm: biểu tượng, tên, số thông báo. */
    private inner class AppRow : LinearLayout(host) {
        val icon = android.widget.ImageView(host)
        private val name = host.label("", 16, p.text)
        private val count = host.label("", 12, p.onAccent, Font.bold(host)).apply {
            gravity = Gravity.CENTER
            minWidth = dp(22)
            setPadding(dp(6), 0, dp(6), 0)
            background = round(p.accent, dp(11).toFloat())
        }
        private var app: AppInfo? = null

        init {
            gravity = Gravity.CENTER_VERTICAL
            background = host.ripple(0, dp(18).toFloat(), p.dark)
            layoutParams = RecyclerView.LayoutParams(MATCH, dp(60))
            addView(icon, lp(dp(44), dp(44), l = dp(12), r = dp(14)))
            addView(name, lp(0, WRAP, 1f))
            addView(count, lp(WRAP, dp(22), l = dp(8), r = dp(12)))
        }

        fun bind(r: Row.App) {
            app = r.app
            name.text = r.app.label
            contentDescription = r.app.label
            if (icon.tag != r.app.key) icon.setImageDrawable(null)
            icon.tag = r.app.key
            IconCache.load(r.app.key) { if (icon.tag == r.app.key) icon.setImageBitmap(it) }
            badge()
        }

        fun badge() {
            val a = app ?: return
            val n = if (Prefs.badges == "none") 0 else Badges.of(Item(Type.APP, a.key))
            count.visibility = if (n > 0) VISIBLE else GONE
            if (n > 0) count.text = if (n > 99) "99+" else "$n"
        }
    }

    /** Một người trong danh bạ: chạm để gọi, nút bên phải để nhắn tin. */
    private inner class PersonRow : LinearLayout(host) {
        private val face = host.label("", 17, p.accent, Font.bold(host)).apply {
            gravity = Gravity.CENTER
            background = round(p.soft, dp(21).toFloat())
        }
        private val name = host.label("", 16, p.text)
        private val number = host.label("", 13, p.dim)
        private var who: Finder.Person? = null

        init {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(4), 0)
            background = host.ripple(0, dp(18).toFloat(), p.dark)
            layoutParams = RecyclerView.LayoutParams(MATCH, dp(60))
            addView(face, lp(dp(42), dp(42), r = dp(14)))
            addView(host.column {
                addView(name)
                addView(number, lp(WRAP, WRAP, t = dp(3)))
            }, lp(0, WRAP, 1f))
            addView(host.iconButton(R.drawable.ic_sms, p.accent, "Nhắn tin", p.dark) { who?.let { Finder.text(host, it.number) } }, lp(dp(48), dp(48)))
            addView(host.iconButton(R.drawable.ic_phone, p.accent, "Gọi", p.dark) { who?.let { Finder.dial(host, it.number) } }, lp(dp(48), dp(48)))
            setOnClickListener { who?.let { Finder.dial(host, it.number) } }
        }

        fun bind(w: Finder.Person) {
            who = w
            // Người Việt gọi nhau bằng tên, tức từ cuối cùng
            face.text = w.name.trim().substringAfterLast(' ').take(1).uppercase(VI)
            name.text = w.name
            number.text = w.number
        }
    }

    private class Holder(v: View) : RecyclerView.ViewHolder(v)

    // Mở, đóng và kéo

    fun move(v: Float) {
        progress = v.coerceIn(0f, 1f)
        visibility = if (progress > 0f) VISIBLE else INVISIBLE
        translationY = (1 - progress) * height
        corners(progress < 1f)
        onProgress(progress)
    }

    fun prepare() {
        glide.stop()
        if (!isOpen) {
            if (tab != APPS) show(APPS)
            freshen()
            list.scrollToPosition(0)
        }
        layer(true)
    }

    fun settle(open: Boolean, animate: Boolean = true, search: Boolean = false, velocity: Float = 0f) {
        glide.stop()
        if (!open) keyboard(false)
        val to = if (open) 1f else 0f
        fun end() {
            move(to)
            layer(false)
            if (open && search) keyboard(true)
            if (!open && field.text.isNotEmpty()) field.setText("")
        }
        if (!animate || !isAttachedToWindow) return end()
        layer(true)
        glide.start(progress, to, -velocity / height.coerceAtLeast(1), 16f) { end() }
    }

    /** Trong lúc trượt, cả ngăn là một ảnh trong bộ nhớ đồ họa. */
    var onLayer: (Boolean) -> Unit = {}
    private var layered = false
    private fun layer(on: Boolean) {
        if (layered == on) return
        layered = on
        setLayerType(if (on) LAYER_TYPE_HARDWARE else LAYER_TYPE_NONE, null)
        onLayer(on)
    }

    companion object {
        const val APPS = 0
        const val TASKS = 1
        const val NOTES = 2
    }

    private fun keyboard(show: Boolean) {
        val imm = host.getSystemService(InputMethodManager::class.java) ?: return
        if (show) {
            field.requestFocus()
            imm.showSoftInput(field, 0)
        } else {
            field.clearFocus()
            imm.hideSoftInputFromWindow(windowToken, 0)
        }
    }

    private val slop = ViewConfiguration.get(host).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var downInside = false
    /** Đang vuốt ngang để sang thẻ khác. */
    private var turning = false
    private val fling = Fling()

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                downInside = e.y > (apps.parent as View).top
                turning = false
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.rawY - downY
                val at = field.text.isEmpty()
                val onList = (tab != APPS || e.x < letters.left) && downInside
                val dx = e.rawX - downX
                if (!dragging && !turning && at && downInside && abs(dx) > slop * 2 && abs(dx) > abs(dy) * 2 && (tab != APPS || e.x < letters.left)) turning = true
                if (turning) return true
                if (!dragging && dy > slop && dy > abs(e.rawX - downX) && onList && !(if (at) scroller else list).canScrollVertically(-1)) {
                    dragging = true
                    downY += slop
                    fling.clear()
                    glide.stop()
                    layer(true)
                }
            }
        }
        return dragging
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (turning && e.actionMasked == MotionEvent.ACTION_UP) {
            turning = false
            val to = tab + if (e.rawX < downX) 1 else -1
            if (to in APPS..NOTES && abs(e.rawX - downX) > dp(40)) {
                keyboard(false)
                show(to, to - tab)
            }
        }
        if (!dragging) return true
        fling.add(e, screen = true)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> move(1 - ((e.rawY - downY) / height.coerceAtLeast(1)).coerceAtLeast(0f))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                move(1 - ((e.rawY - downY) / height.coerceAtLeast(1)).coerceAtLeast(0f))
                fling.compute()
                val vy = fling.y
                settle(vy < dp(500) && progress > .8f, velocity = vy)
                fling.clear()
                dragging = false
            }
        }
        return true
    }
}

/** Thanh chữ cái ở mép phải: chạm hoặc rê để nhảy tới mục. */
@SuppressLint("ViewConstructor")
class LetterBar(ctx: Context, private val p: Palette, private val pick: (String) -> Unit) : View(ctx) {
    var letters: List<String> = emptyList()
        set(v) { field = v; invalidate() }
    var current = ""
        set(v) { if (field != v) { field = v; invalidate() } }
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.CENTER }

    init { contentDescription = "Nhảy theo chữ cái" }

    private val step get() = minOf((height - paddingTop - paddingBottom) / letters.size.coerceAtLeast(1).toFloat(), dp(26).toFloat())
    private val top0 get() = paddingTop + (height - paddingTop - paddingBottom - step * letters.size) / 2

    override fun onDraw(c: android.graphics.Canvas) {
        val s = step
        paint.textSize = minOf(s * .72f, resources.displayMetrics.density * 12)
        val x = (width - paddingRight) / 2f
        letters.forEachIndexed { i, l ->
            val y = top0 + s * i + s / 2
            val on = l == current
            if (on) {
                paint.color = p.accent
                c.drawCircle(x, y, minOf(s / 2, dp(10).toFloat()), paint)
            }
            paint.color = if (on) p.onAccent else p.dim
            paint.typeface = if (on) Font.bold(context) else Font.medium(context)
            c.drawText(l, x, y - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
        if (letters.isEmpty() || e.actionMasked == MotionEvent.ACTION_UP) return true
        val l = letters[((e.y - top0) / step).toInt().coerceIn(0, letters.lastIndex)]
        if (l != current || e.actionMasked == MotionEvent.ACTION_DOWN) {
            if (l != current) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            current = l
            pick(l)
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}
