package com.hien.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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
import org.json.JSONArray
import org.json.JSONObject

class SettingsActivity : ComponentActivity() {
    private lateinit var p: Palette
    private lateinit var frame: LinearLayout
    /** Trang đang mở; "" là trang đầu. */
    private var screen = ""
    private val up get() = when (screen) { "hidden" -> "drawer"; "quiet" -> "bubble"; "past" -> "history"; else -> "" }
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = show(up)
    }

    /** Phần trên trong suốt để thấy hình nền thật, phần dưới là tấm cài đặt bo góc. */
    private lateinit var head: LinearLayout
    private lateinit var sheet: FrameLayout
    private var look: HomePreview? = null
    private var sample: ListPreview? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (!Palette.wallpaperIsLight(this)) window.setBackgroundDrawable(Scrim(this))
        frame = column()
        head = column()
        sheet = FrameLayout(this)
        frame.addView(head, lp(MATCH, WRAP))
        frame.addView(sheet, lp(MATCH, 0, 1f))
        setContentView(frame)
        ViewCompat.setOnApplyWindowInsetsListener(frame) { v, w ->
            val i = w.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(i.left, i.top, i.right, 0)
            if (bottom != i.bottom) {
                bottom = i.bottom
                navBar()
            }
            (sheet.getChildAt(0) as? ViewGroup)?.getChildAt(0)?.let { it.setPadding(it.paddingLeft, it.paddingTop, it.paddingRight, bottom + dp(32)) }
            w
        }
        onBackPressedDispatcher.addCallback(this, back)
        show(b?.getString("screen") ?: want ?: "")
        want = null
    }

    override fun onSaveInstanceState(b: Bundle) {
        super.onSaveInstanceState(b)
        b.putString("screen", screen)
    }

    private var fresh = true
    override fun onResume() {
        super.onResume()
        if (!fresh && screen != "hidden" && screen != "quiet" && screen != "past") { // hình nền hay launcher mặc định có thể vừa đổi
            Palette.forget()
            look?.reload()
            main()
        }
        fresh = false
        want?.let { want = null; if (it != screen) show(it) } // mở từ màn hình chính, tới thẳng một trang
    }

    private var bottom = 0
    private val scrolls = HashMap<String, Int>()
    private var scroll: android.widget.ScrollView? = null
    private var drawn: String? = null

    private fun page(title: String, preview: Int, up: () -> Unit) {
        p = Palette(this)
        val ink = Palette(this, onWall = true).text
        WindowCompat.getInsetsController(window, frame).apply {
            isAppearanceLightStatusBars = Palette.wallpaperIsLight(this@SettingsActivity)
            isAppearanceLightNavigationBars = !p.dark
        }
        sheet.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(p.ground)
            val r = dp(28).toFloat()
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        // Hai góc dưới vuông thì hình nền của tấm không dùng để cắt được, nên lấy khung bo đều dài hơn tấm
        sheet.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = dp(Corner.SHEET).let { o.setRoundRect(0, 0, v.width, v.height + it, it.toFloat()) }
        }
        sheet.clipToOutline = true
        navBar()
        if (drawn == screen) return // vẫn trang này, chỉ có một lựa chọn vừa đổi
        head.removeAllViews()
        head.addView(row {
            addView(iconButton(R.drawable.ic_back, ink, "Quay lại", p.dark) { up() }, lp(dp(48), dp(48)))
            addView(label(title, 22, ink, Font.bold(context)).also { ViewCompat.setAccessibilityHeading(it, true) }, lp(0, WRAP, 1f, l = dp(4)))
        }, lp(MATCH, dp(56), l = dp(4), r = dp(16)))
        if (preview == LIST) {
            val v = ListPreview(this).also { sample = it }
            head.addView(v, lp(MATCH, minOf(dp(292), resources.displayMetrics.heightPixels * 39 / 100), l = dp(16), r = dp(16), b = dp(14)))
        } else sample = null
        if (preview == HOME) {
            val v = look ?: HomePreview(this).also { look = it }
            v.detach()
            v.setOnClickListener(if (screen.isEmpty()) View.OnClickListener { show("content") } else null)
            v.isClickable = screen.isEmpty()
            head.addView(v, lp(MATCH, minOf(dp(292), resources.displayMetrics.heightPixels * 39 / 100), b = dp(14)))
        }
    }

    /** Máy dùng ba nút điều hướng: nút phải nằm trên nền chứ không lẫn vào chữ đang cuộn. */
    @Suppress("DEPRECATION")
    private fun navBar() {
        window.navigationBarColor = if (bottom > dp(30)) androidx.core.graphics.ColorUtils.setAlphaComponent(p.ground, 0xF2) else 0
    }

    private fun show(to: String) {
        scroll?.let { scrolls[screen] = it.scrollY }
        if (to.isNotEmpty() && to != screen && screen.isEmpty()) scrolls.remove(to)
        screen = to
        render()
        drawn = screen
    }

    /** Vẽ lại trang đang mở, giữ nguyên chỗ đang cuộn và hình xem trước. */
    private fun main() {
        look?.invalidate()
        sample?.fill()
        show(screen)
    }

    private fun render() {
        back.isEnabled = screen.isNotEmpty()
        when (screen) {
            "" -> start()
            "content" -> sub("Nội dung màn hình chính", HOME, ::content)
            "feed" -> sub("Trang bên trái", NONE, ::feed)
            "icons" -> sub("Biểu tượng", HOME, ::icons)
            "home" -> sub("Lưới và trang", HOME, ::home)
            "wall" -> sub("Hình nền", HOME, ::wall)
            "dock" -> sub("Dock", HOME, ::dockPage)
            "drawer" -> sub("Danh sách ứng dụng", LIST, ::drawer)
            "gestures" -> sub("Cử chỉ và thông báo", NONE, ::gestures)
            "bubble" -> sub("Bong bóng chat", NONE, ::bubble)
            "quiet" -> quietApps()
            "history" -> sub("Lịch sử thông báo", NONE, ::history)
            "past" -> pastApps()
            "about" -> sub("Sao lưu và thông tin", NONE, ::about)
            else -> hiddenApps()
        }
    }

    private fun body(fill: (LinearLayout) -> Unit) {
        val col = column { setPadding(dp(16), dp(8), dp(16), bottom + dp(32)); clipToPadding = false }
        fill(col)
        val s = scroll
        if (drawn == screen && s != null) { // cùng trang: thay ruột, khung cuộn đứng yên
            s.removeAllViews()
            s.addView(col)
            return
        }
        val at = scrolls[screen] ?: 0
        sheet.removeAllViews()
        scroll = android.widget.ScrollView(this).apply {
            addView(col)
            isVerticalScrollBarEnabled = false
            post { scrollTo(0, at) }
        }
        sheet.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        if (drawn != null) enter(scroll!!)
    }

    /** Trang con đi vào từ phải, quay ra thì từ trái. */
    private fun enter(v: View) {
        v.alpha = 0f
        v.translationX = dp(if (screen.isEmpty()) -28 else 28).toFloat()
        v.animate().alpha(1f).translationX(0f).setDuration(Motion.ENTER).setInterpolator(EASE).withLayer().start()
    }

    /** Trang con; có hình xem trước thì hình nằm yên phía trên trong lúc cuộn. */
    private fun sub(title: String, look: Int, fill: (LinearLayout) -> Unit) {
        page(title, look) { show("") }
        body(fill)
    }

    private fun ask(what: String) {
        LauncherActivity.request = what
        open(Intent(this, LauncherActivity::class.java))
    }

    private fun flip(key: String, now: Boolean) { Prefs.set(key, !now); main() }

    private fun start() {
        page("Cài đặt Hiên", HOME) { finish() }
        val k = Blocks(this, p)
        body { col ->
            if (!isHome()) col.addView(column {
                background = round(p.accent, dp(Corner.CARD).toFloat())
                setPadding(dp(20), dp(18), dp(20), dp(18))
                addView(label("Hiên chưa phải màn hình chính", 18, p.onAccent, Font.bold(context)))
                addView(label("Đặt làm mặc định để nút Home luôn mở Hiên và dùng được lối tắt của ứng dụng.", 14, p.onAccent, lines = 4), lp(MATCH, WRAP, t = dp(6), b = dp(14)))
                addView(pill("Đặt làm màn hình chính", p, true) { becomeHome() }.apply {
                    background = ripple(p.onAccent, dp(Corner.PILL).toFloat(), p.dark)
                    setTextColor(p.accent)
                }, lp(WRAP, dp(44)))
            }, lp(MATCH, WRAP, t = dp(12)))

            title(col, "Truy cập nhanh")
            col.addView(k.tiles(listOf(
                Blocks.Tile(R.drawable.ic_wallpaper, "Hình nền") { show("wall") } to Palette.Tone.LOOK,
                Blocks.Tile(R.drawable.ic_add_page, "Quản lý trang") { ask("pages") } to Palette.Tone.LAYOUT,
                Blocks.Tile(R.drawable.ic_pack, "Gói biểu tượng") { choosePack() } to Palette.Tone.LOOK,
                Blocks.Tile(R.drawable.ic_sunny, Prefs.city.ifEmpty { "Thời tiết" }) { chooseCity { main() } } to Palette.Tone.DAILY,
                Blocks.Tile(R.drawable.ic_night, "Giao diện tối", p.dark) { Prefs.set("theme", if (p.dark) "light" else "dark"); recolor() } to Palette.Tone.LOOK,
                Blocks.Tile(R.drawable.ic_lock, "Khóa bố cục", Prefs.locked) { flip("locked", Prefs.locked) } to Palette.Tone.LAYOUT,
                Blocks.Tile(R.drawable.ic_page, "Trang bên trái", Prefs.feed) { flip("feed", Prefs.feed) } to Palette.Tone.DAILY,
                Blocks.Tile(R.drawable.ic_badge, "Chấm báo", Prefs.badges != "none" && Badges.allowed(this)) { chooseBadges() } to Palette.Tone.TALK,
            ).map { (tile, tone) -> tile.also { it.tone = tone } }).apply {
                background = round(p.card, dp(Corner.CARD).toFloat())
                setPadding(dp(8), dp(12), dp(8), dp(4))
            }, lp(MATCH, WRAP))

            title(col, "Thêm tiện ích")
            col.addView(k.strip(Builtin.entries.map { b -> Blocks.Tile(b.icon, b.title) { ask(b.name) } } +
                Blocks.Tile(R.drawable.ic_widgets, "Tất cả tiện ích") { ask("widgets") }) { i, w ->
                Builtin.entries.getOrNull(i)?.let { LauncherActivity.current?.tilePicture(it, w) }
            }, lp(MATCH, WRAP, l = -dp(16), r = -dp(16)))

            section(col, "Màu sắc") {
                val modes = listOf("system" to "Theo máy", "light" to "Sáng", "dark" to "Tối")
                addView(k.chips(modes.map { it.second }, modes.indexOfFirst { it.first == Prefs.theme }) { Prefs.set("theme", modes[it].first); recolor() }, lp(MATCH, WRAP, l = dp(12), t = dp(12), r = dp(12), b = dp(4)))
                accents()
            }
            section(col, "Tùy chỉnh") {
                line(R.drawable.ic_home, "Nội dung màn hình chính", "Kiểu dựng sẵn, đồng hồ, thời tiết, tìm kiếm, tiện ích", tone = Palette.Tone.LAYOUT, go = true) { show("content") }
                line(R.drawable.ic_apps, "Danh sách ứng dụng", "${STYLES.first { it.first == Prefs.drawerStyle }.second}, cỡ biểu tượng, cỡ chữ", tone = Palette.Tone.LAYOUT, go = true) { show("drawer") }
                line(R.drawable.ic_page, "Trang bên trái", if (Prefs.feed) "Việc cần làm, ghi chú, lịch" else "Đang tắt", tone = Palette.Tone.DAILY, go = true) { show("feed") }
                line(R.drawable.ic_shape, "Biểu tượng", "Hình dạng, kích cỡ, gói biểu tượng, tên", tone = Palette.Tone.LOOK, go = true) { show("icons") }
                line(R.drawable.ic_grid, "Lưới và trang", "Lưới ${Prefs.cols} × ${Prefs.rows}, trang, hiệu ứng", tone = Palette.Tone.LAYOUT, go = true) { show("home") }
                line(R.drawable.ic_dock, "Dock", DOCKS[dockKind()], tone = Palette.Tone.LAYOUT, go = true) { show("dock") }
                line(R.drawable.ic_gesture, "Cử chỉ và thông báo", "Chạm đúp: ${Gestures.title(Prefs.doubleTap).lowercase(VI)}", tone = Palette.Tone.CARE, go = true) { show("gestures") }
                line(R.drawable.ic_sms, "Bong bóng chat", BUBBLES.first { it.first == Prefs.bubble }.second, tone = Palette.Tone.TALK, go = true) { show("bubble") }
                line(R.drawable.ic_history, "Lịch sử thông báo", if (Prefs.history) "Đang lưu, giữ ${Prefs.historyDays} ngày" else "Tắt", tone = Palette.Tone.TALK, go = true) { show("history") }
                line(R.drawable.ic_backup, "Sao lưu và thông tin", "Phiên bản ${BuildConfig.VERSION_NAME}", tone = Palette.Tone.CARE, go = true) { show("about") }
            }
        }
    }

    /** Biểu tượng đơn sắc ăn theo màu, nên đổi màu là phải vẽ lại. */
    private fun recolor() {
        if (Prefs.iconStyle == "don_sac") IconCache.clear()
        look?.reload()
        main()
    }

    private fun live(key: String, v: Int) { Prefs.set(key, v); look?.invalidate(); sample?.fill() }

    private fun icons(col: LinearLayout) {
        val k = Blocks(this, p)
        val sample = LayoutStore(this).also { it.load() }.items.filter { it.type == Type.APP }.sortedBy { it.page }.map { it.key }.firstOrNull { Apps.get(it) != null } ?: Apps.all.firstOrNull()?.key
        fun drawn(shape: String, style: String) = k.image().also { v ->
            if (sample != null) Exec.icons.execute {
                val b = safe("hình mẫu") { IconCache.original(sample, shape = shape, style = style) }
                Exec.main.post { v.setImageBitmap(b) }
            }
        }
        section(col, "Hình dạng") {
            val all = listOf("bo" to "Vuông bo", "mem" to "Bo mềm", "vuong" to "Vuông", "tron" to "Tròn", "he_thong" to "Gốc")
            addView(k.pictures(all.map { drawn(it.first, "goc") to it.second }, all.indexOfFirst { it.first == Prefs.iconShape }, dp(58)) {
                Prefs.set("iconShape", all[it].first); IconCache.clear(); look?.reload(); main()
            }, lp(MATCH, WRAP, t = dp(8)))
        }
        section(col, "Màu") {
            val all = listOf("goc" to "Màu gốc", "don_sac" to "Đơn sắc")
            addView(k.pictures(all.map { drawn(Prefs.iconShape, it.first) to it.second }, all.indexOfFirst { it.first == Prefs.iconStyle }, dp(64)) {
                Prefs.set("iconStyle", all[it].first); IconCache.clear(); look?.reload(); main()
            }, lp(MATCH, WRAP, t = dp(8)))
            line(R.drawable.ic_pack, "Gói biểu tượng", packName()) { choosePack() }
            line(R.drawable.ic_edit, "Đổi từng ứng dụng", "Nhấn giữ ứng dụng ngoài màn hình chính, chọn Đổi biểu tượng và tên") { ask("home") }
        }
        section(col, "Kích cỡ và tên") {
            addView(k.slider("Cỡ biểu tượng", (70..130 step 5).toList(), Prefs.iconSize, { "$it%" }) { live("iconSize", it) })
            switch(R.drawable.ic_note, "Tên dưới biểu tượng", null, "labels", Prefs.labels)
            addView(k.slider("Cỡ chữ", (10..16).toList(), Prefs.labelSize, { "$it" }) { live("labelSize", it) })
        }
    }

    private fun home(col: LinearLayout) {
        val k = Blocks(this, p)
        section(col, "Lưới") {
            addView(k.slider("Số cột", (3..7).toList(), Prefs.cols, { "$it" }) { live("cols", it) })
            addView(k.slider("Số hàng", (4..9).toList(), Prefs.rows, { "$it" }) { live("rows", it) })
        }
        section(col, "Hình nền") { line(R.drawable.ic_wallpaper, "Hình nền", if (Prefs.wallDaily) "Mỗi ngày một ảnh" else "Chọn ảnh, tự đổi mỗi ngày") { show("wall") } }
        section(col, "Hiệu ứng chuyển trang") {
            val all = listOf("none" to "Trượt", "fade" to "Mờ dần", "zoom" to "Thu nhỏ", "cube" to "Xoay khối")
            addView(k.chips(all.map { it.second }, all.indexOfFirst { it.first == Prefs.effect }) { Prefs.set("effect", all[it].first); main() }, lp(MATCH, WRAP, l = dp(12), t = dp(12), r = dp(12), b = dp(10)))
        }
        section(col, "Trang") {
            line(R.drawable.ic_add_page, "Quản lý trang", "Thêm, xóa, sắp xếp và chọn trang chính") { ask("pages") }
            line(R.drawable.ic_widgets, "Tiện ích", "Thêm lịch, việc cần làm, nút nhanh và tiện ích của ứng dụng") { ask("widgets") }
            switch(R.drawable.ic_circle, "Dấu chấm trang", null, "dots", Prefs.dots)
            switch(R.drawable.ic_opacity, "Thanh trạng thái", "Tắt để ẩn giờ và pin ở mép trên", "statusBar", Prefs.statusBar)
            switch(R.drawable.ic_lock, "Khóa bố cục", "Tránh lỡ tay dời hay xóa biểu tượng", "locked", Prefs.locked)
        }
    }

    private fun content(col: LinearLayout) {
        val k = Blocks(this, p)
        val items = LauncherActivity.current?.layout ?: LayoutStore(this).also { it.load() }.items
        fun changed() { look?.reload(); main() }
        section(col, "Kiểu dựng sẵn") {
            addView(k.pictures(Look.ALL.map { LookSketch(context, p, it) to it.name }, Look.current(items), dp(128)) { i ->
                val l = Look.ALL[i]
                confirm("Đổi sang kiểu ${l.name}?", "Đồng hồ, lưới và các khối của Hiên sẽ được xếp lại. Ứng dụng của bạn vẫn còn, có thể dời sang ô hay trang khác. Bạn quay lại kiểu cũ được.", "Đổi") {
                    Look.apply(this@SettingsActivity, l)
                    changed()
                }
            }, lp(MATCH, WRAP, t = dp(8)))
            if (Look.canUndo) line(R.drawable.ic_undo, "Quay lại như trước khi đổi kiểu", null) { Look.undo(this@SettingsActivity); changed() }
        }
        section(col, "Hiện trên màn hình chính") {
            for (b in listOf(Builtin.CLOCK, Builtin.SEARCH, Builtin.QUICK, Builtin.TASKS, Builtin.NOTES, Builtin.MONTH, Builtin.COUNT)) {
                val on = items.any { it.type == b.type }
                val r = line(b.icon, if (b == Builtin.CLOCK) "Đồng hồ" else b.title, null, context.toggle(on, p)) {
                    val at = Look.toggle(this@SettingsActivity, b, !on)
                    val home = (LauncherActivity.current?.homeIndex ?: 0) + 1
                    if (at > 0 && at != home) toast(this@SettingsActivity, "Trang chính đã đầy nên đặt ở trang $at")
                    changed()
                }
                ViewCompat.setStateDescription(r, if (on) "Đang bật" else "Đang tắt")
            }
            line(R.drawable.ic_widgets, "Tiện ích của ứng dụng khác", null) { ask("widgets") }
        }
        if (items.any { it.type == Type.CLOCK }) section(col, "Đồng hồ") {
            addView(k.pictures(listOf("Mảnh", "Ở giữa", "Đậm").mapIndexed { i, n -> ClockSketch(context, p, i) to n }, Prefs.clockStyle, dp(72)) { Prefs.set("clockStyle", it); main() }, lp(MATCH, WRAP, t = dp(8)))
            switch(R.drawable.ic_partly, "Thời tiết", Prefs.city.ifEmpty { "Chưa chọn thành phố" }, "clockWeather", Prefs.clockWeather)
            switch(R.drawable.ic_night, "Ngày âm lịch", null, "clockLunar", Prefs.clockLunar)
        }
        section(col, "Ứng dụng") {
            switch(R.drawable.ic_text, "Tên dưới biểu tượng", null, "labels", Prefs.labels)
            addView(k.slider("Cỡ biểu tượng", (70..130 step 5).toList(), Prefs.iconSize, { "$it%" }) { live("iconSize", it) })
            addView(k.slider("Số cột", (3..7).toList(), Prefs.cols, { "$it" }) { live("cols", it) })
            addView(k.slider("Số hàng", (4..9).toList(), Prefs.rows, { "$it" }) { live("rows", it) })
        }
    }

    private fun feed(col: LinearLayout) {
        section(col, "Trang bên trái") { switch(R.drawable.ic_page, "Bật trang bên trái", "Vuốt sang phải từ màn hình chính để mở", "feed", Prefs.feed) }
        if (!Prefs.feed) return
        val cards = FeedCards.read(Prefs.feedCards)
        fun save(l: List<Pair<FeedCards.Card, Boolean>>) { Prefs.set("feedCards", FeedCards.write(l)); main() }
        section(col, "Thẻ hiện và thứ tự") {
            cards.forEachIndexed { i, (c, on) ->
                addView(context.row {
                    tag = LINE
                    minimumHeight = dp(68)
                    setPadding(dp(14), 0, dp(16), 0)
                    addView(context.badge(c.icon, p, Palette.Tone.DAILY).apply { if (!on) alpha = .5f }, lp(dp(40), dp(40), r = dp(14)))
                    addView(context.label(c.title, 16, if (on) p.text else p.dim, lines = 2), lp(0, WRAP, 1f))
                    fun move(up: Boolean) = context.iconButton(R.drawable.ic_back, p.text, if (up) "Đưa ${c.title} lên" else "Đưa ${c.title} xuống", p.dark) {
                        save(cards.toMutableList().apply { add(if (up) i - 1 else i + 1, removeAt(i)) })
                    }.apply {
                        rotation = if (up) 90f else -90f
                        if (if (up) i == 0 else i == cards.lastIndex) visibility = View.INVISIBLE
                    }
                    addView(move(true), lp(dp(44), dp(48)))
                    addView(move(false), lp(dp(44), dp(48)))
                    addView(context.toggle(on, p), lp(dp(52), dp(32), l = dp(4)))
                    ViewCompat.setStateDescription(this, if (on) "Đang bật" else "Đang tắt")
                    setOnClickListener { save(cards.toMutableList().apply { set(i, c to !on) }) }
                }, lp(MATCH, WRAP))
            }
        }
    }

    private fun wall(col: LinearLayout) {
        val n = DailyWall.photos().size
        section(col, "Mỗi ngày một ảnh") {
            line(R.drawable.ic_photos, if (n == 0) "Chọn ảnh" else "Thêm ảnh", if (n == 0) "Chọn nhiều ảnh cùng lúc, tối đa ${DailyWall.MAX}" else "Đã có $n ảnh, tối đa ${DailyWall.MAX}") {
                launchFor(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 3)
            }
            if (n > 0) {
                switch(R.drawable.ic_calendar, "Tự đổi mỗi ngày", "Đổi lần đầu bạn mở máy trong ngày, chỉ ở màn hình chính", "wallDaily", Prefs.wallDaily)
                line(R.drawable.ic_shuffle, "Đổi sang ảnh kế tiếp", "Cũng gán được cho cử chỉ chạm đúp hay vuốt xuống") { DailyWall.next { ok -> if (!ok) toast(this@SettingsActivity, "Không đổi được hình nền") } }
                line(R.drawable.ic_delete, "Bỏ hết ảnh", "Chỉ xóa bản sao trong Hiên, ảnh gốc giữ nguyên") {
                    confirm("Bỏ $n ảnh khỏi Hiên?", "Ảnh gốc trong máy không bị xóa. Hình nền đang dùng giữ nguyên.", "Bỏ hết", danger = true) { DailyWall.clear(); main() }
                }
            }
        }
        section(col, "Một ảnh cố định") {
            line(R.drawable.ic_wallpaper, "Chọn từ ứng dụng khác", "Thư viện ảnh, hình nền của máy, hình nền động") { open(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Chọn hình nền")) }
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        Finder.forget()
        if (screen == "drawer") main()
    }

    private fun dockKind() = if (Prefs.dockExpand) 2 else if (Prefs.dockAlpha > 0) 1 else 0

    private fun dockPage(col: LinearLayout) {
        val k = Blocks(this, p)
        section(col, "Kiểu dock") {
            addView(k.pictures(DOCKS.mapIndexed { i, n -> DockSketch(this@SettingsActivity, p, i) to n }, dockKind(), dp(72)) {
                Prefs.set("dockExpand", it == 2)
                Prefs.set("dockAlpha", if (it == 0) 0 else 80)
                main()
            }, lp(MATCH, WRAP, t = dp(8)))
        }
        section(col, "Chi tiết") {
            addView(k.slider("Số ứng dụng", (3..7).toList(), Prefs.dockCols, { "$it" }) { live("dockCols", it) })
            if (dockKind() > 0) addView(k.slider("Độ đậm của nền", ((if (Prefs.dockExpand) 60 else 10)..100 step 10).toList(), Prefs.dockAlpha, { "$it%" }) { live("dockAlpha", it) })
            switch(R.drawable.ic_note, "Tên dưới biểu tượng", null, "dockLabels", Prefs.dockLabels)
        }
    }

    private fun drawer(col: LinearLayout) {
        val k = Blocks(this, p)
        section(col, "Kiểu danh sách") {
            addView(k.pictures(STYLES.map { ListSketch(context, p, it.first) to it.second }, STYLES.indexOfFirst { it.first == Prefs.drawerStyle }, dp(92)) { Prefs.set("drawerStyle", STYLES[it].first); main() }, lp(MATCH, WRAP, t = dp(8)))
            if (Prefs.drawerStyle != "abc") addView(k.chips(listOf("Xếp theo ABC", "Hay dùng lên trước"), if (Prefs.drawerSort == "often") 1 else 0) { Prefs.set("drawerSort", if (it == 1) "often" else "abc"); main() }, lp(MATCH, WRAP, l = dp(12), t = dp(12), r = dp(12), b = dp(12)))
        }
        section(col, "Kích cỡ") {
            if (Prefs.drawerStyle != "list") addView(k.slider("Số cột", (3..6).toList(), Prefs.drawerCols, { "$it" }) { live("drawerCols", it) })
            addView(k.slider("Cỡ biểu tượng", (70..130 step 5).toList(), Prefs.drawerIcon, { "$it%" }) { live("drawerIcon", it) })
            addView(k.slider("Cỡ chữ", (10..16).toList(), Prefs.drawerText, { "$it" }) { live("drawerText", it) })
        }
        section(col, "Nội dung") {
            if (Prefs.drawerStyle == "abc" || Prefs.drawerSort != "often") switch(R.drawable.ic_text, "Thanh chữ cái bên phải", "Chạm hoặc rê để nhảy nhanh", "drawerLetters", Prefs.drawerLetters)
            switch(R.drawable.ic_apps, "Hàng mở gần đây", null, "drawerRecent", Prefs.drawerRecent)
            addView(k.slider("Độ đậm của nền", (60..100 step 5).toList(), Prefs.drawerAlpha, { "$it%" }) { live("drawerAlpha", it) })
            if (!Finder.allowed(this@SettingsActivity)) line(R.drawable.ic_contact, "Tìm trong danh bạ", "Gõ tên người ở ô tìm kiếm để gọi hoặc nhắn tin") {
                if (Prefs.sp.getBoolean("noContacts", false) && Prefs.sp.getBoolean("askedContacts", false) && !shouldShowRequestPermissionRationale(android.Manifest.permission.READ_CONTACTS))
                    open(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                else requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), 4)
                Prefs.set("askedContacts", true)
                Prefs.set("noContacts", true)
            }
            line(R.drawable.ic_hide, "Ứng dụng ẩn", if (Prefs.hidden.isEmpty()) "Chưa ẩn ứng dụng nào" else "Đang ẩn ${Prefs.hidden.size} ứng dụng") { show("hidden") }
        }
    }

    private fun gestures(col: LinearLayout) {
        section(col, "Cử chỉ") {
            gesture(R.drawable.ic_tap, "Chạm đúp chỗ trống", "doubleTap", Prefs.doubleTap)
            gesture(R.drawable.ic_gesture, "Vuốt xuống", "swipeDown", Prefs.swipeDown)
        }
        section(col, "Thông báo") { badgeLine() }
    }

    private fun bubble(col: LinearLayout) {
        val k = Blocks(this, p)
        val mode = Prefs.bubble
        section(col, "Hiện ở đâu") {
            addView(k.chips(BUBBLES.map { it.second }, BUBBLES.indexOfFirst { it.first == mode }) {
                Prefs.set("bubble", BUBBLES[it].first)
                Bubbles.sync()
                main()
                if (it > 0) { if (!Badges.allowed(this@SettingsActivity)) askChats() else { rebind(); BadgeService.adopt(); if (it == 2 && !Bubbles.canFloat(this@SettingsActivity)) askFloat() } }
            }, lp(MATCH, WRAP, l = dp(12), t = dp(12), r = dp(12), b = dp(12)))
            addView(context.label(when (mode) {
                "home" -> "Có tin mới thì bong bóng hiện trên màn hình chính Hiên. Cách này không cần quyền nổi trên ứng dụng khác."
                "all" -> "Bong bóng nổi trên mọi ứng dụng và tự ẩn khi bạn mở ứng dụng ngân hàng từ Hiên."
                else -> "Có tin nhắn mới từ Zalo, Messenger, Telegram và ứng dụng chat khác thì hiện bong bóng. Chạm để đọc và trả lời ngay."
            }, 14, p.dim, lines = 5).apply { setLineSpacing(dp(2).toFloat(), 1f) }, lp(MATCH, WRAP, l = dp(16), t = dp(12), r = dp(16), b = dp(12)))
            if (mode == "none") return@section
            if (!Badges.allowed(context)) line(R.drawable.ic_bell, "Chưa nhận được tin nhắn", "Chạm để cho Hiên truy cập thông báo") { askChats() }
            if (mode == "all" && !Bubbles.canFloat(context)) line(R.drawable.ic_info, "Chưa nổi được trên ứng dụng khác", "Chạm để cấp quyền. Tới lúc đó bong bóng chỉ hiện trong Hiên") { askFloat() }
            line(R.drawable.ic_info, "Kiểm tra bong bóng", if (Badges.allowed(context) && !BadgeService.connected) "Dịch vụ đọc thông báo chưa chạy, chạm để nối lại" else "Xem Hiên đã nhận tin từ đâu, vì sao không hiện") { checkBubbles() }
            line(R.drawable.ic_tap, "Xem thử một bong bóng", "Về màn hình chính và hiện bong bóng mẫu") { ask("bubble") }
        }
        if (mode == "none") return
        section(col, "Tùy chỉnh") {
            addView(k.slider("Cỡ bong bóng", (44..72 step 4).toList(), Prefs.bubbleSize, { "$it" }) { Prefs.set("bubbleSize", it); Bubbles.rebuild() })
            switch(R.drawable.ic_text, "Hiện trước nội dung tin", "Dòng chữ cạnh bong bóng, tự ẩn sau vài giây", "bubblePeek", Prefs.bubblePeek)
            if (mode == "all") line(R.drawable.ic_lock, "Ẩn khi mở ứng dụng ngân hàng", Apps.all.count { Bubbles.isQuiet(it.pkg, it.label) }.let { if (it == 0) "Chưa chọn ứng dụng nào" else "Đang chọn $it ứng dụng" }) { show("quiet") }
        }
        val chats = Apps.all.filter { it.pkg in Bubbles.KNOWN || it.pkg in Prefs.bubbleSeen }.distinctBy { it.pkg }
        nativeBubbles(col, chats)
        if (chats.isNotEmpty()) section(col, "Nhận tin từ") {
            for (a in chats) {
                val on = a.pkg !in Prefs.bubbleOff
                val r = line(R.drawable.ic_sms, a.label, null, context.toggle(on, p)) {
                    Prefs.set("bubbleOff", if (on) Prefs.bubbleOff + a.pkg else Prefs.bubbleOff - a.pkg)
                    if (on) Bubbles.chats.filter { it.pkg == a.pkg }.forEach(Bubbles::drop)
                    main()
                }
                ViewCompat.setStateDescription(r, if (on) "Đang bật" else "Đang tắt")
                val img = (r as LinearLayout).getChildAt(0) as ImageView
                IconCache.load(a.key) { img.imageTintList = null; img.setImageBitmap(it) }
            }
        }
    }

    /** Bong bóng do chính ứng dụng chat làm thì có đủ ảnh, cảm xúc và tin cũ; Hiên chỉ dẫn tới chỗ bật. */
    private fun nativeBubbles(col: LinearLayout, chats: List<AppInfo>) {
        val zalo = chats.find { it.pkg == "com.zing.zalo" }
        val rest = if (android.os.Build.VERSION.SDK_INT >= 30) chats.filter { it.pkg != "com.zing.zalo" } else emptyList()
        if (zalo == null && rest.isEmpty()) return
        section(col, "Bong bóng gốc của ứng dụng") {
            addView(context.label("Do chính ứng dụng chat làm nên thường có đủ ảnh, thả cảm xúc và tin cũ. Bật cho ứng dụng nào thì tắt ứng dụng đó ở mục Nhận tin từ, để khỏi hiện hai bong bóng.", 14, p.dim, lines = 6).apply { setLineSpacing(dp(2).toFloat(), 1f) }, lp(MATCH, WRAP, l = dp(16), t = dp(12), r = dp(16), b = dp(12)))
            if (zalo != null) line(R.drawable.ic_sms, "Bật trong Zalo", "Cá nhân, Cài đặt, Tin nhắn, Bong bóng chat") {
                confirm("Bật bong bóng của Zalo", "Trong Zalo, mở mục Cá nhân, chạm bánh răng ở góc trên, chọn Tin nhắn, rồi bật Bong bóng chat. Zalo có thể xin quyền hiện trên ứng dụng khác.", "Mở Zalo") { Apps.launch(null, zalo.key) }
            }
            for (a in rest) line(R.drawable.ic_settings, "Bật cho ${a.label}", if (a.pkg in Prefs.bubbleNative) "Ứng dụng này có bong bóng gốc" else "Mở cài đặt bong bóng của máy, tùy ứng dụng có hỗ trợ") {
                open(Intent("android.settings.APP_NOTIFICATION_BUBBLE_SETTINGS").putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, a.pkg), "Máy không có trang cài đặt này")
            }
        }
    }

    private fun history(col: LinearLayout) {
        val k = Blocks(this, p)
        val on = Prefs.history
        section(col, "Lưu thông báo") {
            val r = line(R.drawable.ic_history, "Lưu lịch sử thông báo", "Chỉ lưu trên máy này, không gửi đi đâu", context.toggle(on, p)) { Past.turn(this@SettingsActivity, !on); main() }
            ViewCompat.setStateDescription(r, if (on) "Đang bật" else "Đang tắt")
            if (on && !Badges.allowed(context)) line(R.drawable.ic_bell, "Chưa đọc được thông báo", "Chạm để cho Hiên truy cập thông báo") { askHistory() }
            line(R.drawable.ic_page, "Xem lịch sử", "Cũng gán được cho cử chỉ chạm đúp hay vuốt xuống") { open(Intent(context, HistoryActivity::class.java)) }
        }
        section(col, "Giữ trong bao lâu") {
            val days = listOf(7, 30, 90)
            addView(k.chips(days.map { "$it ngày" }, days.indexOf(Prefs.historyDays)) { i ->
                fun apply() { Prefs.set("historyDays", days[i]); Past.trim(); main() }
                if (days[i] < Prefs.historyDays) confirm("Chỉ giữ ${days[i]} ngày?", "Thông báo cũ hơn ${days[i]} ngày sẽ bị xóa ngay.", "Xóa bớt", danger = true) { apply() } else apply()
            }, lp(MATCH, WRAP, l = dp(12), t = dp(12), r = dp(12), b = dp(12)))
        }
        section(col, "Riêng tư") {
            switch(R.drawable.ic_lock, "Che mã OTP", "Dãy số trong tin báo mã xác thực được thay bằng dấu chấm trước khi lưu", "historyMask", Prefs.historyMask)
            line(R.drawable.ic_apps, "Chọn ứng dụng được lưu", if (Prefs.historyOff.isEmpty()) "Đang lưu mọi ứng dụng" else "Đang bỏ qua ${Prefs.historyOff.size} ứng dụng") { show("past") }
            line(R.drawable.ic_delete, "Xóa toàn bộ lịch sử", "Thông báo đang có trên thanh trạng thái không bị ảnh hưởng") { confirm("Xóa toàn bộ lịch sử?", "Các thông báo đã lưu trong Hiên sẽ mất hẳn.", "Xóa hết", danger = true) { Past.clear { toast(this@SettingsActivity, "Đã xóa lịch sử") } } }
        }
    }

    private fun pastApps() = appList("Ứng dụng được lưu", "Tắt một ứng dụng thì thông báo mới của nó không vào lịch sử nữa. Thông báo đã lưu từ trước vẫn còn.", "Đang lưu", "Không lưu", Apps.all.distinctBy { it.pkg }, { it.pkg !in Prefs.historyOff }) {
        Prefs.set("historyOff", if (it.pkg in Prefs.historyOff) Prefs.historyOff - it.pkg else Prefs.historyOff + it.pkg)
    }

    private fun checkBubbles() {
        if (!Badges.allowed(this)) return askChats()
        val state = if (BadgeService.connected) "Dịch vụ đọc thông báo đang chạy." else {
            rebind()
            "Dịch vụ đọc thông báo chưa chạy, Hiên vừa gọi lại. Nếu vẫn vậy, vào Cài đặt máy tắt rồi bật lại quyền truy cập thông báo của Hiên, và cho Hiên chạy nền."
        }
        val seen = if (Bubbles.journal.isEmpty()) "Chưa nhận được tin nhắn nào. Hãy nhờ ai đó nhắn thử trong lúc bạn không mở ứng dụng chat." else "Gần đây:\n" + Bubbles.journal.joinToString("\n")
        confirm("Kiểm tra bong bóng", "$state\n\n$seen", "Đóng", null) {}
    }

    /** Máy đôi khi quên nối lại dịch vụ đọc thông báo sau khi nâng cấp ứng dụng. */
    private fun rebind() = safe("nối lại dịch vụ thông báo") {
        android.service.notification.NotificationListenerService.requestRebind(android.content.ComponentName(this, BadgeService::class.java))
        BadgeService.recount()
    }

    private fun about(col: LinearLayout) {
        section(col, "Dữ liệu") {
            line(R.drawable.ic_backup, "Sao lưu", "Lưu bố cục, cài đặt, việc cần làm và ghi chú ra một tệp") {
                launchFor(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "hien-sao-luu.json"), 1)
            }
            line(R.drawable.ic_restore, "Khôi phục", "Thay bố cục và cài đặt hiện tại bằng tệp đã sao lưu") {
                launchFor(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), 2)
            }
        }
        section(col, "Khác") {
            line(R.drawable.ic_home, "Launcher mặc định", if (isHome()) "Hiên đang là màn hình chính" else "Chọn launcher khác hoặc chọn Hiên") {
                open(Intent(android.provider.Settings.ACTION_HOME_SETTINGS), "Hãy vào Cài đặt máy, mục Ứng dụng mặc định")
            }
            line(R.drawable.ic_bug, "Nhật ký lỗi", if (CrashGuard.log.exists()) "Có lỗi đã ghi lại" else "Chưa ghi nhận lỗi nào") { showLog() }
            line(R.drawable.ic_info, "Phiên bản", BuildConfig.VERSION_NAME) {
                confirm("Hiên ${BuildConfig.VERSION_NAME}", "Launcher tiếng Việt, không quảng cáo và không thu thập dữ liệu. Chỉ kết nối mạng để tải thời tiết khi bạn chọn thành phố.\n\nThời tiết: Open-Meteo.com (CC BY 4.0).\nÂm lịch: thuật toán của Hồ Ngọc Đức.\nPhông chữ: Be Vietnam Pro (OFL).\nBiểu tượng: Material Design Icons (Apache 2.0).", "Đóng", null) {}
            }
        }
    }

    private fun title(col: LinearLayout, s: String) = col.addView(label(s, 16, p.accent, Font.bold(this)).also { ViewCompat.setAccessibilityHeading(it, true) }, lp(MATCH, WRAP, l = dp(4), t = dp(if (col.childCount == 0) 16 else 28), b = dp(10)))

    private fun section(col: LinearLayout, title: String, fill: LinearLayout.() -> Unit) {
        title(col, title)
        val group = column(fill)
        // Mỗi mục là một ô riêng, cả nhóm vẫn đọc thành một khối nhờ khe hẹp và góc bo ở hai đầu
        val all = (0 until group.childCount).map(group::getChildAt)
        all.forEachIndexed { i, v ->
            val back = groupShape(p, i == 0, i == all.lastIndex)
            val gap = if (i == 0) 0 else dp(3)
            if (v.tag == LINE) {
                v.background = back
                (v.layoutParams as LinearLayout.LayoutParams).topMargin = gap
            } else {
                group.removeViewAt(i)
                group.addView(FrameLayout(this).apply {
                    background = back
                    val m = v.layoutParams as LinearLayout.LayoutParams
                    addView(v, FrameLayout.LayoutParams(m.width, m.height).apply { setMargins(m.leftMargin, maxOf(m.topMargin, dp(4)), m.rightMargin, maxOf(m.bottomMargin, dp(4))) })
                }, i, lp(MATCH, WRAP, t = gap))
            }
        }
        col.addView(group, lp(MATCH, WRAP))
    }

    private fun LinearLayout.line(icon: Int, title: String, sub: String?, end: View? = null, tone: Palette.Tone = Palette.Tone.MAIN, go: Boolean = false, click: () -> Unit): View {
        val erase = icon == R.drawable.ic_delete
        val r = context.row {
            tag = LINE
            minimumHeight = dp(68)
            setPadding(dp(14), dp(12), dp(16), dp(12))
            addView(context.badge(icon, p, if (erase) Palette.Tone.DANGER else tone), lp(dp(40), dp(40), r = dp(14)))
            addView(context.column {
                addView(context.label(title, 16, if (erase) p.red else p.text, lines = 2))
                if (sub != null) addView(context.label(sub, 14, p.dim, lines = 5), lp(WRAP, WRAP, t = dp(4)))
            }, lp(0, WRAP, 1f))
            if (end != null) addView(end, lp(dp(52), dp(32), l = dp(12)))
            if (go) addView(context.icon(R.drawable.ic_chevron, p.dim), lp(dp(20), dp(20), l = dp(8)))
            setOnClickListener { click() }
        }
        addView(r, lp(MATCH, WRAP))
        return r
    }

    private fun LinearLayout.switch(icon: Int, title: String, sub: String?, key: String, on: Boolean) {
        val r = line(icon, title, sub, context.toggle(on, p)) { Prefs.set(key, !on); main() }
        ViewCompat.setStateDescription(r, if (on) "Đang bật" else "Đang tắt")
    }

    private fun LinearLayout.gesture(icon: Int, title: String, key: String, now: String) {
        line(icon, title, Gestures.title(now)) {
            choose(title, Gestures.ACTIONS.map { it.second }, Gestures.ACTIONS.indexOfFirst { it.first == now.substringBefore(':') }) { i ->
                val v = Gestures.ACTIONS[i].first
                if (v == "app") {
                    val apps = Apps.all
                    choose("Mở ứng dụng nào?", apps.map { it.label }, apps.indexOfFirst { "app:${it.key}" == now }) { Prefs.set(key, "app:${apps[it].key}"); main() }
                } else {
                    Prefs.set(key, v)
                    main()
                    if (v == "lock" && !LockService.ready) askLock()
                }
            }
        }
    }

    private fun LinearLayout.badgeLine() {
        val at = BADGES.indexOfFirst { it.first == Prefs.badges }.coerceAtLeast(0)
        line(R.drawable.ic_badge, "Báo thông báo trên biểu tượng", if (at > 0 && !Badges.allowed(this@SettingsActivity)) "Chưa có quyền, chạm để cấp" else BADGES[at].second) { chooseBadges() }
    }

    private fun chooseBadges() {
        val at = BADGES.indexOfFirst { it.first == Prefs.badges }.coerceAtLeast(0)
        val ok = Badges.allowed(this)
        if (at > 0 && !ok) return askBadges()
        choose("Báo thông báo trên biểu tượng", BADGES.map { it.second }, at) {
            Prefs.set("badges", BADGES[it].first)
            main()
            if (it > 0 && !ok) askBadges() else if (ok) rebind()
        }
    }

    companion object {
        /** Trang cần mở, do màn hình chính đặt trước khi gọi. */
        var want: String? = null
        private const val NONE = 0
        private const val LINE = "dòng"
        private const val HOME = 1
        private const val LIST = 2
        private val STYLES = listOf("abc" to "Mỗi chữ cái một hàng", "list" to "Mỗi dòng một ứng dụng", "grid" to "Lưới liền")
        private val DOCKS = listOf("Đơn giản", "Có nền", "Hai nấc")
        private val BUBBLES = listOf("none" to "Tắt", "home" to "Trong Hiên", "all" to "Mọi ứng dụng")
        private val BADGES = listOf("none" to "Tắt", "dot" to "Chấm đỏ", "number" to "Số thông báo")
    }

    private fun packName() = Prefs.iconPack.let { p ->
        if (p.isEmpty()) "Không dùng" else safe("tên gói") { packageManager.getApplicationInfo(p, 0).loadLabel(packageManager).toString() } ?: "Gói đã bị gỡ"
    }

    private fun choosePack() {
        val packs = IconPack.installed(this)
        if (packs.isEmpty()) return confirm("Chưa có gói biểu tượng nào", "Cài một gói từ CH Play (tìm \"icon pack\") rồi quay lại đây. Hiên đọc được các gói làm cho Nova, ADW, GO.", "Tìm trên CH Play") {
            open(Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=icon%20pack&c=apps")), "Máy không có CH Play")
        }
        choose("Gói biểu tượng", listOf("Không dùng") + packs.map { it.second }, packs.indexOfFirst { it.first == Prefs.iconPack } + 1) {
            Prefs.set("iconPack", if (it == 0) "" else packs[it - 1].first)
            IconPack.forget()
            IconCache.clear()
            look?.reload()
            main()
        }
    }

    private fun LinearLayout.accents() {
        val auto = Palette.auto(context)
        val name = (Palette.ACCENTS.getOrNull(Prefs.accent) ?: auto).name
        val box = context.column()
        box.addView(context.label("Màu nhấn: ${name.lowercase(VI)}", 16, p.text), lp(MATCH, WRAP, l = dp(16), t = dp(12)))
        box.addView(context.row {
            for (i in listOf(Palette.AUTO) + Palette.ACCENTS.indices) {
                val a = Palette.ACCENTS.getOrNull(i) ?: auto
                val on = i == Prefs.accent
                addView(FrameLayout(context).apply {
                    contentDescription = "Màu ${a.name.lowercase(VI)}" + if (on) ", đang chọn" else ""
                    if (on) addView(View(context).apply { background = round(0, dp(21).toFloat(), if (p.dark) a.dark else a.light, dp(2)) }, FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER))
                    addView(View(context).apply { background = round(if (p.dark) a.dark else a.light, dp(17).toFloat()) }, FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER))
                    // Màu lấy từ hình nền thì có hình nền bên trong
                    if (i == Palette.AUTO) addView(context.icon(R.drawable.ic_wallpaper, p.onAccent), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
                    else if (on) addView(context.icon(R.drawable.ic_check, p.onAccent), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
                    setOnClickListener { Prefs.set("accent", i); recolor() }
                }, lp(0, dp(52), 1f))
            }
        }, lp(MATCH, WRAP, l = dp(4), t = dp(4), r = dp(4)))
        addView(box, lp(MATCH, WRAP))
    }

    // Ứng dụng ẩn

    private fun hiddenApps() = appList("Ứng dụng ẩn", "Ứng dụng được đánh dấu sẽ không hiện trong ngăn ứng dụng. Gõ đủ tên khi tìm kiếm vẫn mở được.", "Đang ẩn", "Đang hiện", Apps.all, { it.key in Prefs.hidden }) {
        Prefs.setHidden(if (it.key in Prefs.hidden) Prefs.hidden - it.key else Prefs.hidden + it.key)
    }

    private fun quietApps() = appList("Ẩn bong bóng khi mở", "Mở một ứng dụng được đánh dấu từ Hiên thì bong bóng tự ẩn, về lại Hiên thì hiện ra. Hiên tự đánh dấu các ứng dụng ngân hàng nhận ra được.", "Đang ẩn bong bóng", "Không ẩn",
        Apps.all.distinctBy { it.pkg }.let { l -> l.filter { Bubbles.isQuiet(it.pkg, it.label) }.let { on -> on + (l - on.toSet()) } }, { Bubbles.isQuiet(it.pkg, it.label) }) {
        Prefs.set("bubbleFlip", if (it.pkg in Prefs.bubbleFlip) Prefs.bubbleFlip - it.pkg else Prefs.bubbleFlip + it.pkg)
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun appList(title: String, note: String, yes: String, no: String, apps: List<AppInfo>, on: (AppInfo) -> Boolean, flip: (AppInfo) -> Unit) {
        page(title, NONE) { show(up) }
        scroll = null
        val col = column()
        col.addView(label(note, 14, p.dim, lines = 4), lp(MATCH, WRAP, l = dp(20), t = dp(20), r = dp(20), b = dp(8)))
        val list = RecyclerView(this)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = apps.size
            override fun onCreateViewHolder(g: ViewGroup, t: Int) = object : RecyclerView.ViewHolder(row {
                minimumHeight = dp(64)
                setPadding(dp(14), dp(8), dp(16), dp(8))
                addView(ImageView(context), lp(dp(40), dp(40), r = dp(14)))
                addView(label("", 16, p.text), lp(0, WRAP, 1f))
                addView(toggle(false, p), lp(dp(52), dp(32), l = dp(8)))
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { setMargins(dp(16), 0, dp(16), dp(3)) }
            }) {}

            override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
                val a = apps[i]
                val r = h.itemView as LinearLayout
                val img = r.getChildAt(0) as ImageView
                r.background = groupShape(p, i == 0, i == apps.lastIndex)
                img.tag = a.key
                img.setImageDrawable(null)
                IconCache.load(a.key) { if (img.tag == a.key) img.setImageBitmap(it) }
                (r.getChildAt(1) as TextView).text = a.label
                r.getChildAt(2).isSelected = on(a)
                ViewCompat.setStateDescription(r, if (on(a)) yes else no)
                r.setOnClickListener {
                    flip(a)
                    notifyItemChanged(i)
                }
            }
        }
        list.itemAnimator = null
        list.clipToPadding = false
        list.setPadding(0, 0, 0, bottom + dp(16))
        col.addView(list, lp(MATCH, 0, 1f))
        sheet.removeAllViews()
        sheet.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        enter(col)
    }

    // Nhật ký lỗi

    private fun showLog() {
        if (!CrashGuard.log.exists()) return toast(this, "Chưa ghi nhận lỗi nào")
        val text = safe("đọc nhật ký") { CrashGuard.log.readText().take(6000) } ?: return
        confirm("Nhật ký lỗi", text, "Gửi đi", "Đóng") {
            open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Gửi nhật ký lỗi"))
        }
    }

    // Sao lưu và khôi phục

    @Suppress("DEPRECATION")
    private fun launchFor(i: Intent, code: Int) {
        if (safe("chọn tệp") { startActivityForResult(i, code) } == null) toast(this, "Máy không có trình chọn tệp")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(code, result, data)
        if (result != Activity.RESULT_OK || data == null) return
        if (code == 3) {
            val all = data.clipData?.let { c -> (0 until c.itemCount).mapNotNull { c.getItemAt(it).uri } } ?: listOfNotNull(data.data)
            toast(this, "Đang chép ${all.size} ảnh")
            return Exec.io.execute {
                val first = DailyWall.photos().isEmpty()
                val n = DailyWall.add(all)
                Exec.main.post {
                    if (n > 0 && first) { Prefs.set("wallDaily", true); DailyWall.next {} }
                    toast(this, if (n == all.size) "Đã thêm $n ảnh" else "Đã thêm $n trong ${all.size} ảnh")
                    if (!isDestroyed && screen == "wall") main()
                }
            }
        }
        val uri = data.data ?: return
        if (code == 1) export(uri)
        if (code == 2) confirm("Khôi phục từ tệp này?", "Bố cục, cài đặt, việc cần làm và ghi chú hiện tại sẽ bị thay thế.", "Khôi phục", danger = true) { import(uri) }
    }

    private fun export(uri: Uri) {
        val text = Backup.create(this)
        Exec.io.execute {
            val ok = safe("sao lưu") { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) } } != null
            Exec.main.post { toast(this, if (ok) "Đã sao lưu" else "Không ghi được tệp sao lưu") }
        }
    }

    private fun import(uri: Uri) = Exec.io.execute {
        val ok = safe("khôi phục") {
            val text = contentResolver.openInputStream(uri)!!.use { s -> s.bufferedReader().readText() }
            Backup.restore(this, text)
        } != null
        Exec.main.post {
            if (ok) { IconCache.clear(); look?.reload(); drawn = null }
            toast(this, if (ok) "Đã khôi phục" else "Tệp này không phải bản sao lưu của Hiên")
            if (!isDestroyed) show("")
        }
    }
}

/** Tệp sao lưu: một JSON gồm bố cục, cài đặt và sổ tay. Tiện ích không mang theo được nên bị bỏ ra. */
object Backup {
    private val KEYS = listOf("theme", "accent", "iconShape", "iconSize", "labels", "labelSize", "iconPack", "iconStyle", "badges", "dots", "effect", "statusBar", "doubleTap", "dockAlpha", "dockLabels", "drawerAlpha", "cols", "rows", "locked", "feed", "swipeDown",
        "dockCols", "dockExpand", "drawerCols", "drawerList", "drawerStyle", "drawerSort", "drawerLetters", "drawerIcon", "drawerText", "clockStyle", "clockWeather", "clockLunar", "feedCards", "drawerRecent", "city", "bubble", "bubbleSize", "bubblePeek", "historyDays", "historyMask")

    fun create(ctx: android.content.Context): String {
        val store = LayoutStore(ctx).also { it.load() }
        val all = Prefs.sp.all
        Notebook.load()
        return JSONObject().put("hien", 1)
            .put("layout", JSONObject(store.encode()))
            .put("prefs", JSONObject().apply { for (k in KEYS) all[k]?.let { put(k, it) } })
            .put("hidden", JSONArray(Prefs.hidden.toList()))
            .put("custom", Custom.export())
            .put("notebook", JSONObject(Notebook.encode())).toString(1)
    }

    /** Đọc và kiểm tra hết rồi mới ghi, để tệp hỏng không làm mất bố cục đang có. */
    fun restore(ctx: android.content.Context, text: String) {
        val o = JSONObject(text)
        require(o.optInt("hien") == 1) { "không phải bản sao lưu của Hiên" }
        val items = LayoutStore.parse(o.getJSONObject("layout").toString()).filter { it.type != Type.WIDGET }
        require(items.isNotEmpty()) { "bố cục rỗng" }
        val prefs = o.optJSONObject("prefs") ?: JSONObject()
        val hidden = o.optJSONArray("hidden") ?: JSONArray()
        val book = (o.optJSONObject("notebook") ?: JSONObject()).toString()
        val e = Prefs.sp.edit()
        for (k in KEYS) when (val v = prefs.opt(k)) {
            is String -> e.putString(k, v)
            is Int -> e.putInt(k, v)
            is Boolean -> e.putBoolean(k, v)
        }
        e.putStringSet("hidden", (0 until hidden.length()).map { hidden.getString(it) }.toSet())
        e.putString("notebook", book)
        e.putInt("restored", Prefs.sp.getInt("restored", 0) + 1)
        val store = LayoutStore(ctx)
        store.decode(o.getJSONObject("layout").toString())
        store.items.retainAll { it.type != Type.WIDGET }
        store.saveNow()
        e.commit()
        Custom.import(o.optJSONObject("custom") ?: JSONObject())
        IconPack.forget()
        Apps.reload()
        Exec.main.post {
            Notebook.decode(book)
            Notebook.save()
        }
    }
}
