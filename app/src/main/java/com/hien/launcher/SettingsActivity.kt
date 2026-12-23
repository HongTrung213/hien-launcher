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
    private var hiddenPage = false
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = main()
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
        hiddenPage = b?.getBoolean("hidden") == true
        if (hiddenPage) hiddenApps() else main()
    }

    override fun onSaveInstanceState(b: Bundle) {
        super.onSaveInstanceState(b)
        b.putBoolean("hidden", hiddenPage)
    }

    override fun onResume() {
        super.onResume()
        if (!hiddenPage) main() // trạng thái launcher mặc định có thể vừa đổi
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

    private var scrollY = 0

    private fun main() {
        hiddenPage = false
        back.isEnabled = false
        val old = frame.getChildAt(1) as? android.widget.ScrollView
        if (old != null) scrollY = old.scrollY
        page("Cài đặt Hiên") { finish() }
        val col = column { setPadding(dp(16), dp(4), dp(16), dp(32)) }
        val scroll = android.widget.ScrollView(this).apply { addView(col) }
        frame.addView(scroll, lp(MATCH, 0, 1f))
        scroll.post { scroll.scrollTo(0, scrollY) }

        if (!isHome()) col.addView(column {
            background = round(p.accent, dp(22).toFloat())
            setPadding(dp(20), dp(18), dp(20), dp(18))
            addView(label("Hiên chưa phải màn hình chính", 17, p.onAccent, Font.bold(context)))
            addView(label("Đặt làm mặc định để nút Home luôn mở Hiên và dùng được lối tắt của ứng dụng.", 14, p.onAccent, lines = 4), lp(MATCH, WRAP, t = dp(6), b = dp(14)))
            addView(pill("Đặt làm màn hình chính", p) { becomeHome() }.apply {
                background = ripple(p.onAccent, dp(22).toFloat(), p.dark)
                setTextColor(p.accent)
            }, lp(WRAP, dp(44)))
        }, lp(MATCH, WRAP, t = dp(8)))

        section(col, "Giao diện") {
            choice(R.drawable.ic_palette, "Chế độ màu", "theme", "system", listOf("system" to "Theo hệ thống", "light" to "Sáng", "dark" to "Tối"))
            accents()
            choice(R.drawable.ic_circle, "Hình dạng biểu tượng", "iconShape", "bo", listOf("bo" to "Bo mềm", "tron" to "Tròn", "vuong" to "Vuông", "he_thong" to "Theo hệ thống")) { IconCache.clear() }
            choice(R.drawable.ic_effect, "Kiểu màu biểu tượng", "iconStyle", "goc", listOf("goc" to "Màu gốc", "don_sac" to "Đơn sắc theo màu nhấn")) { IconCache.clear() }
            line(R.drawable.ic_pack, "Gói biểu tượng", packName()) { choosePack() }
            line(R.drawable.ic_edit, "Biểu tượng và tên từng ứng dụng", "Nhấn giữ ứng dụng, chọn Đổi biểu tượng và tên") {
                confirm("Đổi từng biểu tượng", "Ở màn hình chính, dock hay ngăn ứng dụng: nhấn giữ một ứng dụng hoặc thư mục, rồi chọn Đổi biểu tượng và tên. Bạn có thể dùng ảnh trong máy, hình trong gói biểu tượng hoặc biểu tượng của ứng dụng khác.", "Đã hiểu", null) {}
            }
            number(R.drawable.ic_resize, "Cỡ biểu tượng", "iconSize", Prefs.iconSize, listOf(70, 80, 90, 100, 110, 120, 130)) { "$it%" }
            switch(R.drawable.ic_note, "Tên dưới biểu tượng", null, "labels", Prefs.labels)
            number(R.drawable.ic_text, "Cỡ chữ tên ứng dụng", "labelSize", Prefs.labelSize, (10..16).toList()) { "$it" }
            badgeLine()
        }
        section(col, "Màn hình chính") {
            number(R.drawable.ic_grid, "Số cột", "cols", Prefs.cols, (3..7).toList()) { "$it cột" }
            number(R.drawable.ic_grid, "Số hàng", "rows", Prefs.rows, (4..9).toList()) { "$it hàng" }
            line(R.drawable.ic_add_page, "Trang", "Thêm, xóa, sắp xếp và chọn trang chính") {
                LauncherActivity.openPages = true
                open(Intent(this@SettingsActivity, LauncherActivity::class.java))
            }
            choice(R.drawable.ic_effect, "Hiệu ứng chuyển trang", "effect", "none", listOf("none" to "Trượt", "fade" to "Mờ dần", "zoom" to "Thu nhỏ", "cube" to "Xoay khối"))
            switch(R.drawable.ic_page, "Dấu chấm trang", null, "dots", Prefs.dots)
            switch(R.drawable.ic_opacity, "Thanh trạng thái", "Tắt để ẩn giờ và pin ở mép trên", "statusBar", Prefs.statusBar)
            switch(R.drawable.ic_page, "Bảng tin", "Trang bên trái với lịch, việc cần làm, ghi chú", "feed", Prefs.feed)
            switch(R.drawable.ic_lock, "Khóa bố cục", "Tránh lỡ tay dời hay xóa biểu tượng", "locked", Prefs.locked)
            line(R.drawable.ic_sunny, "Thời tiết", Prefs.city.ifEmpty { "Chưa chọn thành phố" }) { chooseCity { main() } }
        }
        section(col, "Cử chỉ") {
            gesture(R.drawable.ic_tap, "Chạm đúp chỗ trống", "doubleTap", Prefs.doubleTap)
            gesture(R.drawable.ic_gesture, "Vuốt xuống", "swipeDown", Prefs.swipeDown)
        }
        section(col, "Dock") {
            number(R.drawable.ic_opacity, "Độ đậm của nền", "dockAlpha", Prefs.dockAlpha, listOf(0, 20, 40, 60, 80, 100)) { if (it == 0) "Trong suốt" else "$it%" }
            switch(R.drawable.ic_note, "Tên dưới biểu tượng", null, "dockLabels", Prefs.dockLabels)
            number(R.drawable.ic_dock, "Số biểu tượng mỗi hàng", "dockCols", Prefs.dockCols, (3..7).toList()) { "$it biểu tượng" }
            switch(R.drawable.ic_dock, "Dock hai nấc", "Vuốt lên để thấy hàng thứ hai và nút nhanh", "dockExpand", Prefs.dockExpand)
        }
        section(col, "Ngăn ứng dụng") {
            switch(R.drawable.ic_tasks, "Hiện dạng danh sách", null, "drawerList", Prefs.drawerList)
            if (!Prefs.drawerList) {
                number(R.drawable.ic_grid, "Số cột", "drawerCols", Prefs.drawerCols, (3..6).toList()) { "$it cột" }
                switch(R.drawable.ic_apps, "Hàng mở gần đây", null, "drawerRecent", Prefs.drawerRecent)
            }
            number(R.drawable.ic_opacity, "Độ đậm của nền", "drawerAlpha", Prefs.drawerAlpha, listOf(60, 70, 80, 90, 100)) { "$it%" }
            line(R.drawable.ic_hide, "Ứng dụng ẩn", if (Prefs.hidden.isEmpty()) "Chưa ẩn ứng dụng nào" else "Đang ẩn ${Prefs.hidden.size} ứng dụng") { hiddenApps() }
        }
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

    private fun section(col: LinearLayout, title: String, fill: LinearLayout.() -> Unit) {
        col.addView(label(title, 14, p.accent, Font.bold(this)).also { ViewCompat.setAccessibilityHeading(it, true) }, lp(MATCH, WRAP, l = dp(6), t = dp(24), b = dp(8)))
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

    private fun LinearLayout.choice(icon: Int, title: String, key: String, def: String, options: List<Pair<String, String>>, after: () -> Unit = {}) {
        val at = options.indexOfFirst { it.first == (Prefs.sp.getString(key, def) ?: def) }.coerceAtLeast(0)
        line(icon, title, options[at].second) { choose(title, options.map { it.second }, at) { Prefs.set(key, options[it].first); after(); main() } }
    }

    private fun LinearLayout.number(icon: Int, title: String, key: String, now: Int, options: List<Int>, name: (Int) -> String) {
        line(icon, title, name(now)) { choose(title, options.map(name), options.indexOf(now)) { Prefs.set(key, options[it]); main() } }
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
        val kinds = listOf("none" to "Tắt", "dot" to "Chấm đỏ", "number" to "Số thông báo")
        val at = kinds.indexOfFirst { it.first == Prefs.badges }.coerceAtLeast(0)
        val ok = Badges.allowed(this@SettingsActivity)
        line(R.drawable.ic_badge, "Báo thông báo trên biểu tượng", if (at > 0 && !ok) "Chưa có quyền, chạm để cấp" else kinds[at].second) {
            if (at > 0 && !ok) return@line askBadges()
            choose("Báo thông báo trên biểu tượng", kinds.map { it.second }, at) {
                Prefs.set("badges", kinds[it].first)
                main()
                if (it > 0 && !ok) askBadges() else if (ok) safe("đếm lại") {
                    android.service.notification.NotificationListenerService.requestRebind(android.content.ComponentName(this@SettingsActivity, BadgeService::class.java))
                    BadgeService.recount()
                }
            }
        }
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
        addView(context.label("Màu nhấn: ${Palette.ACCENTS[Prefs.accent].name}", 16, p.text), lp(MATCH, WRAP, l = dp(54), t = dp(10)))
        addView(context.row {
            Palette.ACCENTS.forEachIndexed { i, a ->
                val c = if (p.dark) a.dark else a.light
                addView(FrameLayout(context).apply {
                    contentDescription = "Màu ${a.name}" + if (i == Prefs.accent) ", đang chọn" else ""
                    addView(View(context).apply { background = round(c, dp(16).toFloat()) }, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
                    if (i == Prefs.accent) addView(context.icon(R.drawable.ic_check, p.onAccent), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
                    setOnClickListener { Prefs.set("accent", i); if (Prefs.iconStyle == "don_sac") IconCache.clear(); main() }
                }, lp(0, dp(48), 1f))
            }
        }, lp(MATCH, WRAP, l = dp(42), r = dp(8), b = dp(6)))
    }

    // Ứng dụng ẩn

    @SuppressLint("NotifyDataSetChanged")
    private fun hiddenApps() {
        hiddenPage = true
        back.isEnabled = true
        page("Ứng dụng ẩn") { main() }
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
            if (!isDestroyed) main()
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
