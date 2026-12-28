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
        /** [small] là ô trong lưới, còn lại là một dòng. [mark] là chữ cái đầu mục. */
        class App(val app: AppInfo, val small: Boolean, val mark: String = "") : Row()
        /** Một hàng ứng dụng cùng chữ cái đầu; [mark] chỉ có ở hàng đầu tiên của chữ cái đó. */
        class Group(val mark: String, val apps: List<AppInfo>) : Row()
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
    private val letters = LetterBar(host, p) { jump(it) }.apply { onHold = { this@Drawer.invalidate() } }
    private val adapter = Adapter()
    private val cols = Prefs.drawerCols
    private val style = Prefs.drawerStyle
    private val abc = style == "abc" || Prefs.drawerSort != "often"
    private val bar = abc && Prefs.drawerLetters
    private val room = resources.displayMetrics.widthPixels - dp(12) - if (bar) dp(28) else 0
    private val apps = host.row()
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
            background = round(p.card, dp(Corner.PILL).toFloat())
            setPadding(dp(18), 0, dp(4), 0)
            addView(host.icon(R.drawable.ic_search, p.accent), lp(dp(24), dp(24), r = dp(14)))
            addView(field, lp(0, MATCH, 1f))
            addView(clear, lp(dp(48), dp(48)))
        }
        field.apply {
            background = null
            hint = "Tìm ứng dụng hoặc người"
            ellipsize = android.text.TextUtils.TruncateAt.END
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
        addView(bar, lp(MATCH, dp(56), l = dp(16), t = dp(12), r = dp(16), b = dp(4)))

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
        addView(apps, lp(MATCH, 0, 1f))
        refresh()
    }

    private var bottomBar = 0
    private val veil = android.graphics.Paint().apply { color = androidx.core.graphics.ColorUtils.setAlphaComponent(p.ground, 0xE0) }

    /** Phủ nhẹ dưới thanh điều hướng, để dòng cuối không lẫn vào các nút. */
    override fun dispatchDraw(c: android.graphics.Canvas) {
        super.dispatchDraw(c)
        if (letters.held) big(c)
        if (bottomBar > dp(30)) c.drawRect(0f, (height - bottomBar).toFloat(), width.toFloat(), height.toFloat(), veil)
    }

    private val ink = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.CENTER }

    /** Chữ đang rê tới, vẽ lớn ở giữa vì ngón tay che mất thanh chữ. */
    private fun big(c: android.graphics.Canvas) {
        val x = width / 2f
        val y = apps.top + apps.height * .4f
        val r = dp(48).toFloat()
        ink.color = p.accent
        c.drawRoundRect(x - r, y - r, x + r, y + r, dp(Corner.SHEET).toFloat(), dp(Corner.SHEET).toFloat(), ink)
        ink.color = p.onAccent
        ink.typeface = Font.bold(context)
        ink.textSize = dp(48).toFloat()
        c.drawText(letters.current, x, y - (ink.ascent() + ink.descent()) / 2, ink)
    }

    fun insets(top: Int, bottom: Int) {
        bottomBar = bottom
        setPadding(0, top, 0, 0)
        list.setPadding(list.paddingLeft, 0, list.paddingRight, bottom + dp(24))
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
                if (style == "abc") rows += Row.Group("", r) else r.mapTo(rows) { Row.App(it, true) }
                if (style != "abc") rows += Row.Line else rows += Row.Head("Tất cả ứng dụng")
            }
            if (style == "abc") for ((l, same) in Apps.visible().groupBy { it.letter }) {
                starts[l] = rows.size
                same.chunked(cols).forEachIndexed { i, some -> rows += Row.Group(if (i == 0) l else "", some) }
            } else for (a in sortedApps()) {
                val first = abc && a.letter !in starts
                if (first) starts[a.letter] = rows.size
                rows += Row.App(a, style == "grid", if (first) a.letter else "")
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
            }.sortedBy { it.second }.mapTo(rows) { Row.App(it.first, style == "grid") }
            if (q.length > 1) {
                Finder.load(host) { if (field.text.isNotEmpty()) refresh() }
                Finder.find(q).mapTo(rows) { Row.Person(it) }
                Finder.places(q).mapTo(rows) { s -> Row.Action("Cài đặt máy: ${s.name}", R.drawable.ic_settings) { host.open(Intent(s.action), "Máy này không có trang ${s.name}") } }
            }
            val digits = raw.filter { it.isDigit() }
            if (digits.length in 8..15 && raw.all { it.isDigit() || it in "+ .-()" }) rows += Row.Action("Gọi $raw", R.drawable.ic_phone) { Finder.dial(host, raw) }
            if (rows.isEmpty()) rows += Row.Head("Không có ứng dụng nào tên “$raw”")
            if (q.length > 1 && !Finder.allowed(host) && !Prefs.sp.getBoolean("noContacts", false)) rows += Row.Action("Tìm cả trong danh bạ", R.drawable.ic_contact) {
                Prefs.set("noContacts", true) // chỉ mời một lần; đổi ý thì bật trong Cài đặt Hiên
                host.requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), LauncherActivity.REQ_CONTACTS)
            }
            rows += Row.Action("Tìm “$raw” trên web", R.drawable.ic_web) { host.webSearch(raw) }
            rows += Row.Action("Tìm “$raw” trong CH Play", R.drawable.ic_store) {
                host.open(Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(raw) + "&c=apps")), "Máy không có CH Play")
            }
        }
        letters.visibility = if (bar && raw.isEmpty()) VISIBLE else GONE
        letters.letters = starts.keys.toList()
        adapter.notifyDataSetChanged()
        if (raw.isNotEmpty()) list.scrollToPosition(0)
        post { markLetter() }
    }

    fun contactsReady() { if (field.text.isNotEmpty()) refresh() }

    fun refreshBadges() {
        for (i in 0 until list.childCount) list.getChildAt(i).let { v -> if (v is BubbleView) v.refreshBadge() else if (v is AppRow) v.badge() else if (v is LetterRow) v.badges() }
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
        // Hàng chỉ còn ló một mẩu ở mép trên thì không tính, người dùng đang nhìn hàng ngay dưới nó
        val top = (0 until list.childCount).map(list::getChildAt).firstOrNull { it.bottom > dp(24) } ?: return
        val first = list.getChildAdapterPosition(top)
        if (first < 0) return
        letters.current = starts.entries.lastOrNull { it.value <= first }?.key ?: ""
    }

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(i: Int) = when (val r = rows[i]) { is Row.Head -> 0; is Row.App -> if (r.small) 1 else 4; is Row.Action -> 2; is Row.Line -> 3; is Row.Person -> 6; is Row.Group -> 7 }

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val v: View = when {
                type == 0 -> host.label("", 14, p.dim, Font.bold(host)).apply {
                    setPadding(dp(8), dp(16), dp(12), dp(8))
                    layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
                    androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
                }
                type == 3 -> View(host).apply {
                    background = android.graphics.drawable.InsetDrawable(android.graphics.drawable.ColorDrawable(p.line), dp(12), dp(6), dp(12), dp(9))
                    layoutParams = RecyclerView.LayoutParams(MATCH, dp(16))
                }
                type == 4 -> AppRow(host, p, style == "list" && abc)
                type == 6 -> PersonRow()
                type == 7 -> LetterRow(host, p, room)
                type == 1 -> gridCell(host, p, room).apply { layoutParams = RecyclerView.LayoutParams(MATCH, tallHeight(1)) }
                else -> host.row {
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    background = host.ripple(0, dp(Corner.INNER).toFloat(), p.dark)
                    addView(host.badge(R.drawable.ic_apps, p), lp(dp(40), dp(40), r = dp(16)))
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
                    val grip = if (v is AppRow) v.apply { bind(r.app, r.mark) }.icon else (v as BubbleView).apply {
                        bind(r.app)
                        val tall = fitGrid(room, r.app.label)
                        if (layoutParams.height != tall) layoutParams = layoutParams.apply { height = tall }
                    }
                    v.setOnClickListener { Apps.launch(grip, r.app.key) }
                    v.setOnLongClickListener { host.lift(grip, Item(Type.APP, r.app.key, r.app.label), Source.DRAWER); true }
                }
                is Row.Line -> {}
                is Row.Group -> (v as LetterRow).apply { lifted(r.mark.isEmpty() && i == 1 && shownRecent.orEmpty().isNotEmpty()) }.bind(r.mark, r.apps) { c, a ->
                    c.setOnClickListener { Apps.launch(c, a.key) }
                    c.setOnLongClickListener { host.lift(c, Item(Type.APP, a.key, a.label), Source.DRAWER); true }
                }
                is Row.Person -> (v as PersonRow).bind(r.who)
                is Row.Action -> {
                    val g = v as ViewGroup
                    val img = g.getChildAt(0) as android.widget.ImageView
                                        img.setImageResource(r.icon)
                    (g.getChildAt(1) as android.widget.TextView).text = r.text
                    v.setOnClickListener { r.run() }
                }
            }
        }
    }

    /** Một người trong danh bạ: chạm để gọi, nút bên phải để nhắn tin. */
    private inner class PersonRow : LinearLayout(host) {
        private val face = host.label("", 18, p.onSoft, Font.bold(host)).apply {
            gravity = Gravity.CENTER
            background = round(p.soft, dp(Corner.PILL).toFloat())
        }
        private val name = host.label("", 16, p.text)
        private val number = host.label("", 14, p.dim)
        private var who: Finder.Person? = null

        init {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(4), 0)
            background = host.ripple(0, dp(Corner.INNER).toFloat(), p.dark)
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
    private val fling = Fling()

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                downInside = e.y > apps.top
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.rawY - downY
                val onList = (letters.visibility != VISIBLE || e.x < letters.left) && downInside
                if (!dragging && dy > slop && dy > abs(e.rawX - downX) && onList && !list.canScrollVertically(-1)) {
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

    /** Ngón tay còn đặt trên thanh. */
    var held = false
        private set(v) { if (field != v) { field = v; onHold() } }
    var onHold: () -> Unit = {}

    init { contentDescription = "Nhảy theo chữ cái" }

    private val step get() = minOf((height - paddingTop - paddingBottom) / letters.size.coerceAtLeast(1).toFloat(), dp(28).toFloat())
    private val top0 get() = paddingTop + (height - paddingTop - paddingBottom - step * letters.size) / 2

    override fun onDraw(c: android.graphics.Canvas) {
        val s = step
        paint.textSize = minOf(s * .72f, resources.displayMetrics.density * 13)
        val x = (width - paddingRight) / 2f
        letters.forEachIndexed { i, l ->
            val y = top0 + s * i + s / 2
            val on = l == current
            if (on) {
                paint.color = p.accent
                c.drawCircle(x, y, minOf(s / 2, dp(11).toFloat()), paint)
            }
            paint.color = if (on) p.onAccent else p.dim
            paint.typeface = if (on) Font.bold(context) else Font.medium(context)
            c.drawText(l, x, y - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        held = letters.isNotEmpty() && e.actionMasked != MotionEvent.ACTION_UP && e.actionMasked != MotionEvent.ACTION_CANCEL
        if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
        if (letters.isEmpty() || e.actionMasked == MotionEvent.ACTION_UP) return true
        val l = letters[((e.y - top0) / step).toInt().coerceIn(0, letters.lastIndex)]
        if (l != current || e.actionMasked == MotionEvent.ACTION_DOWN) {
            if (l != current) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            current = l
            pick(l)
            onHold()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}
