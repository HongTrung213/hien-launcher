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
    private var preview: HomePreview? = null
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = show(if (screen == "hidden") "drawer" else "")
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        frame = column()
        setContentView(frame)
        ViewCompat.setOnApplyWindowInsetsListener(frame) { v, w ->
            val i = w.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            w
        }
        onBackPressedDispatcher.addCallback(this, back)
        show(b?.getString("screen").orEmpty())
    }

    override fun onSaveInstanceState(b: Bundle) {
        super.onSaveInstanceState(b)
        b.putString("screen", screen)
    }

    override fun onResume() {
        super.onResume()
        if (screen != "hidden") main() // trạng thái launcher mặc định có thể vừa đổi
    }

    private fun page(title: String, up: () -> Unit) {
        p = Palette(this)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(p.ground))
        WindowCompat.getInsetsController(window, frame).apply {
            isAppearanceLightStatusBars = !p.dark
            isAppearanceLightNavigationBars = !p.dark
        }
        frame.removeAllViews()
        frame.addView(row {
            addView(iconButton(R.drawable.ic_back, p.text, "Quay lại", p.dark) { up() }, lp(dp(48), dp(48)))
            addView(label(title, 20, p.text, Font.bold(context)).also { ViewCompat.setAccessibilityHeading(it, true) }, lp(0, WRAP, 1f, l = dp(4)))
        }, lp(MATCH, dp(56), l = dp(4), r = dp(16)))
    }

    private val scrolls = HashMap<String, Int>()
    private var scroll: android.widget.ScrollView? = null

    private fun show(to: String) {
        scroll?.let { scrolls[screen] = it.scrollY }
        if (to.isNotEmpty() && to != screen && screen.isEmpty()) scrolls.remove(to)
        screen = to
        render()
    }

    /** Vẽ lại trang đang mở, giữ nguyên chỗ đang cuộn. */
    private fun main() = show(screen)

    private fun render() {
        back.isEnabled = screen.isNotEmpty()
        scroll = null
        preview = null
        when (screen) {
            "" -> start()
            "icons" -> sub("Biểu tượng", true, ::icons)
            "home" -> sub("Màn hình chính", true, ::home)
            "dock" -> sub("Dock", true, ::dockPage)
            "drawer" -> sub("Ngăn ứng dụng", false, ::drawer)
            "gestures" -> sub("Cử chỉ và thông báo", false, ::gestures)
            "about" -> sub("Sao lưu và thông tin", false, ::about)
            else -> hiddenApps()
        }
    }

    private fun body(fill: (LinearLayout) -> Unit) {
        val col = column { setPadding(dp(16), dp(4), dp(16), dp(32)) }
        fill(col)
        val at = scrolls[screen] ?: 0
        val s = android.widget.ScrollView(this).apply { addView(col); isVerticalScrollBarEnabled = false }
        scroll = s
        frame.addView(s, lp(MATCH, 0, 1f))
        s.post { s.scrollTo(0, at) }
    }

    private fun look(): View = HomePreview(this, p).also { preview = it }

    /** Trang con; có hình xem trước thì hình nằm yên phía trên trong lúc cuộn. */
    private fun sub(title: String, look: Boolean, fill: (LinearLayout) -> Unit) {
        page(title) { show("") }
        if (look) frame.addView(look(), lp(MATCH, minOf(dp(300), resources.displayMetrics.heightPixels * 2 / 5), l = dp(16), t = dp(4), r = dp(16), b = dp(4)))
        body(fill)
    }

    private fun ask(what: String) {
        LauncherActivity.request = what
        open(Intent(this, LauncherActivity::class.java))
    }

    private fun flip(key: String, now: Boolean) { Prefs.set(key, !now); main() }

    private fun start() {
        page("Cài đặt Hiên") { finish() }
        val k = Blocks(this, p)
        body { col ->
            if (!isHome()) col.addView(column {
                background = round(p.accent, dp(22).toFloat())
                setPadding(dp(20), dp(18), dp(20), dp(18))
                addView(label("Hiên chưa phải màn hình chính", 17, p.onAccent, Font.bold(context)))
                addView(label("Đặt làm mặc định để nút Home luôn mở Hiên và dùng được lối tắt của ứng dụng.", 14, p.onAccent, lines = 4), lp(MATCH, WRAP, t = dp(6), b = dp(14)))
                addView(pill("Đặt làm màn hình chính", p) { becomeHome() }.apply {
                    background = ripple(p.onAccent, dp(22).toFloat(), p.dark)
                    setTextColor(p.accent)
                }, lp(WRAP, dp(44)))
            }, lp(MATCH, WRAP, t = dp(4), b = dp(12)))

            col.addView(look().apply { setOnClickListener { show("home") } }, lp(MATCH, dp(304)))

            title(col, "Truy cập nhanh")
            col.addView(k.tiles(listOf(
                Blocks.Tile(R.drawable.ic_wallpaper, "Hình nền") { open(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Chọn hình nền")) },
                Blocks.Tile(R.drawable.ic_add_page, "Quản lý trang") { ask("pages") },
                Blocks.Tile(R.drawable.ic_pack, "Gói biểu tượng") { choosePack() },
                Blocks.Tile(R.drawable.ic_sunny, Prefs.city.ifEmpty { "Thời tiết" }) { chooseCity { main() } },
                Blocks.Tile(R.drawable.ic_night, "Giao diện tối", p.dark) { recolor(); Prefs.set("theme", if (p.dark) "light" else "dark"); main() },
                Blocks.Tile(R.drawable.ic_lock, "Khóa bố cục", Prefs.locked) { flip("locked", Prefs.locked) },
                Blocks.Tile(R.drawable.ic_page, "Bảng tin", Prefs.feed) { flip("feed", Prefs.feed) },
                Blocks.Tile(R.drawable.ic_badge, "Chấm báo", Prefs.badges != "none" && Badges.allowed(this)) { chooseBadges() },
            )), lp(MATCH, WRAP, l = -dp(4), r = -dp(4)))

            title(col, "Thêm tiện ích")
            col.addView(k.strip(Builtin.entries.map { b -> Blocks.Tile(b.icon, b.title) { ask(b.name) } } +
                Blocks.Tile(R.drawable.ic_widgets, "Tất cả tiện ích") { ask("widgets") }), lp(MATCH, WRAP))

            section(col, "Màu sắc") {
                val modes = listOf("system" to "Theo máy", "light" to "Sáng", "dark" to "Tối")
                addView(k.chips(modes.map { it.second }, modes.indexOfFirst { it.first == Prefs.theme }) { recolor(); Prefs.set("theme", modes[it].first); main() }, lp(MATCH, WRAP, l = dp(12), t = dp(10), r = dp(12), b = dp(4)))
                accents()
            }
            section(col, "Tùy chỉnh") {
                line(R.drawable.ic_shape, "Biểu tượng", "Hình dạng, kích cỡ, gói biểu tượng, tên") { show("icons") }
                line(R.drawable.ic_home, "Màn hình chính", "Lưới ${Prefs.cols} × ${Prefs.rows}, trang, hiệu ứng") { show("home") }
                line(R.drawable.ic_dock, "Dock", DOCKS[dockKind()]) { show("dock") }
                line(R.drawable.ic_apps, "Ngăn ứng dụng", if (Prefs.drawerList) "Danh sách" else "Lưới ${Prefs.drawerCols} cột") { show("drawer") }
                line(R.drawable.ic_gesture, "Cử chỉ và thông báo", "Chạm đúp: ${Gestures.title(Prefs.doubleTap).lowercase(VI)}") { show("gestures") }
                line(R.drawable.ic_backup, "Sao lưu và thông tin", "Phiên bản ${BuildConfig.VERSION_NAME}") { show("about") }
            }
        }
    }

    /** Biểu tượng đơn sắc ăn theo màu, nên đổi màu là phải vẽ lại. */
    private fun recolor() { if (Prefs.iconStyle == "don_sac") IconCache.clear() }

    private fun live(key: String, v: Int) { Prefs.set(key, v); preview?.invalidate() }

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
                Prefs.set("iconShape", all[it].first); IconCache.clear(); main()
            }, lp(MATCH, WRAP, t = dp(8)))
        }
        section(col, "Màu") {
            val all = listOf("goc" to "Màu gốc", "don_sac" to "Đơn sắc")
            addView(k.pictures(all.map { drawn(Prefs.iconShape, it.first) to it.second }, all.indexOfFirst { it.first == Prefs.iconStyle }, dp(64)) {
                Prefs.set("iconStyle", all[it].first); IconCache.clear(); main()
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
        section(col, "Hiệu ứng chuyển trang") {
            val all = listOf("none" to "Trượt", "fade" to "Mờ dần", "zoom" to "Thu nhỏ", "cube" to "Xoay khối")
            addView(k.chips(all.map { it.second }, all.indexOfFirst { it.first == Prefs.effect }) { Prefs.set("effect", all[it].first); main() }, lp(MATCH, WRAP, l = dp(12), t = dp(10), r = dp(12), b = dp(10)))
        }
        section(col, "Trang") {
            line(R.drawable.ic_add_page, "Quản lý trang", "Thêm, xóa, sắp xếp và chọn trang chính") { ask("pages") }
            line(R.drawable.ic_widgets, "Tiện ích", "Thêm lịch, việc cần làm, nút nhanh và tiện ích của ứng dụng") { ask("widgets") }
            switch(R.drawable.ic_page, "Bảng tin", "Trang bên trái với lịch, việc cần làm, ghi chú", "feed", Prefs.feed)
            switch(R.drawable.ic_circle, "Dấu chấm trang", null, "dots", Prefs.dots)
            switch(R.drawable.ic_opacity, "Thanh trạng thái", "Tắt để ẩn giờ và pin ở mép trên", "statusBar", Prefs.statusBar)
            switch(R.drawable.ic_lock, "Khóa bố cục", "Tránh lỡ tay dời hay xóa biểu tượng", "locked", Prefs.locked)
        }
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
        section(col, "Cách xếp") {
            addView(k.chips(listOf("Lưới", "Danh sách"), if (Prefs.drawerList) 1 else 0) { Prefs.set("drawerList", it == 1); main() }, lp(MATCH, WRAP, l = dp(12), t = dp(10), r = dp(12), b = dp(4)))
            if (!Prefs.drawerList) {
                addView(k.slider("Số cột", (3..6).toList(), Prefs.drawerCols, { "$it" }) { live("drawerCols", it) })
                switch(R.drawable.ic_apps, "Hàng mở gần đây", null, "drawerRecent", Prefs.drawerRecent)
            }
            addView(k.slider("Độ đậm của nền", (60..100 step 5).toList(), Prefs.drawerAlpha, { "$it%" }) { live("drawerAlpha", it) })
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

    private fun title(col: LinearLayout, s: String) = col.addView(label(s, 14, p.accent, Font.bold(this)).also { ViewCompat.setAccessibilityHeading(it, true) }, lp(MATCH, WRAP, l = dp(6), t = dp(22), b = dp(8)))

    private fun section(col: LinearLayout, title: String, fill: LinearLayout.() -> Unit) {
        title(col, title)
        col.addView(column {
            background = round(p.card, dp(22).toFloat())
            setPadding(dp(4), dp(4), dp(4), dp(4))
            fill()
        }, lp(MATCH, WRAP))
    }

    private fun LinearLayout.line(icon: Int, title: String, sub: String?, end: View? = null, click: () -> Unit): View {
        val r = context.row {
            minimumHeight = dp(60)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = context.ripple(0, dp(18).toFloat(), p.dark)
            addView(context.icon(icon, p.dim), lp(dp(24), dp(24), r = dp(16)))
            addView(context.column {
                addView(context.label(title, 16, p.text, lines = 2))
                if (sub != null) addView(context.label(sub, 13, p.dim, lines = 3), lp(WRAP, WRAP, t = dp(3)))
            }, lp(0, WRAP, 1f))
            if (end != null) addView(end, lp(dp(46), dp(28), l = dp(12)))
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
            if (it > 0 && !ok) askBadges() else if (ok) safe("đếm lại") {
                android.service.notification.NotificationListenerService.requestRebind(android.content.ComponentName(this, BadgeService::class.java))
                BadgeService.recount()
            }
        }
    }

    private companion object {
        val DOCKS = listOf("Đơn giản", "Có nền", "Hai nấc")
        val BADGES = listOf("none" to "Tắt", "dot" to "Chấm đỏ", "number" to "Số thông báo")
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
            main()
        }
    }

    private fun LinearLayout.accents() {
        addView(context.label("Màu nhấn: ${Palette.ACCENTS[Prefs.accent].name}", 16, p.text), lp(MATCH, WRAP, l = dp(16), t = dp(12)))
        addView(context.row {
            Palette.ACCENTS.forEachIndexed { i, a ->
                val c = if (p.dark) a.dark else a.light
                addView(FrameLayout(context).apply {
                    contentDescription = "Màu ${a.name}" + if (i == Prefs.accent) ", đang chọn" else ""
                    addView(View(context).apply { background = round(c, dp(16).toFloat()) }, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
                    if (i == Prefs.accent) addView(context.icon(R.drawable.ic_check, p.onAccent), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
                    setOnClickListener { Prefs.set("accent", i); recolor(); main() }
                }, lp(0, dp(48), 1f))
            }
        }, lp(MATCH, WRAP, l = dp(8), r = dp(8), b = dp(6)))
    }

    // Ứng dụng ẩn

    @SuppressLint("NotifyDataSetChanged")
    private fun hiddenApps() {
        page("Ứng dụng ẩn") { show("drawer") }
        frame.addView(label("Ứng dụng được đánh dấu sẽ không hiện trong ngăn ứng dụng. Gõ đủ tên khi tìm kiếm vẫn mở được.", 14, p.dim, lines = 4), lp(MATCH, WRAP, l = dp(20), r = dp(20), b = dp(8)))
        val apps = Apps.all
        val list = RecyclerView(this)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = apps.size
            override fun onCreateViewHolder(g: ViewGroup, t: Int) = object : RecyclerView.ViewHolder(row {
                minimumHeight = dp(60)
                setPadding(dp(20), dp(6), dp(20), dp(6))
                background = ripple(0, 0f, p.dark)
                addView(ImageView(context), lp(dp(42), dp(42), r = dp(16)))
                addView(label("", 16, p.text), lp(0, WRAP, 1f))
                addView(toggle(false, p), lp(dp(46), dp(28)))
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            }) {}

            override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
                val a = apps[i]
                val r = h.itemView as LinearLayout
                val img = r.getChildAt(0) as ImageView
                img.tag = a.key
                img.setImageDrawable(null)
                IconCache.load(a.key) { if (img.tag == a.key) img.setImageBitmap(it) }
                (r.getChildAt(1) as TextView).text = a.label
                val on = a.key in Prefs.hidden
                r.getChildAt(2).isSelected = on
                ViewCompat.setStateDescription(r, if (on) "Đang ẩn" else "Đang hiện")
                r.setOnClickListener {
                    Prefs.setHidden(if (a.key in Prefs.hidden) Prefs.hidden - a.key else Prefs.hidden + a.key)
                    notifyItemChanged(i)
                }
            }
        }
        list.itemAnimator = null
        frame.addView(list, lp(MATCH, 0, 1f))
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
        val uri = data?.data ?: return
        if (result != Activity.RESULT_OK) return
        if (code == 1) export(uri)
        if (code == 2) confirm("Khôi phục từ tệp này?", "Bố cục, cài đặt, việc cần làm và ghi chú hiện tại sẽ bị thay thế.", "Khôi phục") { import(uri) }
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
            if (ok) IconCache.clear()
            toast(this, if (ok) "Đã khôi phục" else "Tệp này không phải bản sao lưu của Hiên")
            if (!isDestroyed) show("")
        }
    }
}

/** Tệp sao lưu: một JSON gồm bố cục, cài đặt và sổ tay. Tiện ích không mang theo được nên bị bỏ ra. */
object Backup {
    private val KEYS = listOf("theme", "accent", "iconShape", "iconSize", "labels", "labelSize", "iconPack", "iconStyle", "badges", "dots", "effect", "statusBar", "doubleTap", "dockAlpha", "dockLabels", "drawerAlpha", "cols", "rows", "locked", "feed", "swipeDown",
        "dockCols", "dockExpand", "drawerCols", "drawerList", "drawerRecent", "city")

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
        Exec.main.post { Notebook.decode(book) }
    }
}
