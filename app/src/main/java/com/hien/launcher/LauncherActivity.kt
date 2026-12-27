package com.hien.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.abs

@SuppressLint("SetTextI18n")
class LauncherActivity : ComponentActivity(), Workspace.Callback, DragLayer.Target {
    lateinit var root: DragLayer
        private set
    lateinit var store: LayoutStore
        private set
    lateinit var widgets: Widgets
        private set
    private lateinit var p: Palette
    /** Màu cho những thứ nằm thẳng trên hình nền. */
    private lateinit var glass: Palette
    private lateinit var workspace: Workspace
    private lateinit var dock: Dock
    private lateinit var dots: PageDots
    private lateinit var drawer: Drawer
    private lateinit var dropBar: DropBar
    private var feed: Feed? = null
    private val overlays = mutableListOf<Overlay>()
    private val clocks = mutableListOf<ClockTile>()
    private var signature = ""
    private var ready = false
    private var lightWallpaper = false
    var insetTop = 0
        private set
    var insetBottom = 0
        private set

    private val cols get() = Prefs.cols
    private val rows get() = Prefs.rows
    private val firstHome get() = if (feed != null) 1 else 0
    private val homeAt get() = firstHome + store.home
    /** Trang đang xem, tính từ 0 và không kể bảng tin. */
    val homePage get() = (workspace.page - firstHome).coerceAtLeast(0)
    private val ink get() = if (lightWallpaper) 0xFF17202B.toInt() else -1

    private val months = mutableListOf<MonthTile>()
    private val taskTiles = mutableListOf<TasksTile>()
    private val noteTiles = mutableListOf<NotesTile>()
    private val countTiles = mutableListOf<CountTile>()
    private val notebookChanged: () -> Unit = {
        feed?.fillTasks()
        feed?.fillNotes()
        taskTiles.forEach { it.fill() }
        noteTiles.forEach { it.fill() }
    }

    // Vòng đời

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        current = this
        signature = Prefs.signature()
        p = Palette(this)
        glass = Palette(this, onWall = true)
        IconCache.lookIs(p)
        lightWallpaper = Palette.wallpaperIsLight(this)
        smooth()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false

        store = LayoutStore(this)
        widgets = Widgets(this)
        build()
        ready = store.load()
        if (ready) {
            val before = store.encode()
            Grid.reflow(store.items, cols, rows, Prefs.dockCols, Prefs.dockRows, oldCols = store.cols)
            store.cols = cols
            if (store.encode() != before) store.save()
            if (!CrashGuard.safeMode) widgets.sweep(store.items.filter { it.type == Type.WIDGET }.map { it.widgetId }.toSet() + pendingWidget)
        }
        bindAll()
        workspace.setPage(homeAt, false)
        Notebook.changed = notebookChanged
        root.post { Reminders.ring() } // bị buộc dừng thì máy xóa chuông đã hẹn, nên mở lên là đặt lại
        Badges.onChange += badgesChanged
        Apps.onChange += appsChanged
        Apps.onRemoved += appRemoved
        if (Apps.loaded) onApps()

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(this, ticker, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        if (Build.VERSION.SDK_INT >= 27) safe("theo dõi hình nền") {
            WallpaperManager.getInstance(this).addOnColorsChangedListener(wallpaperListener as WallpaperManager.OnColorsChangedListener, Exec.main)
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })
        if (b == null && intent?.action == SHOW_TASKS) root.post { openBook("tasks") }
        if (CrashGuard.safeMode) safeModeNotice() else if (!Prefs.welcomed) root.post { showOverlay(Welcome(this, p)) }
    }

    override fun onStart() {
        super.onStart()
        if (signature != Prefs.signature()) {
            recreate()
            return
        }
        if (!CrashGuard.safeMode) widgets.start()
        tick()
        feed?.refresh()
        Bubbles.home()
        if (request != null) root.post {
            val q = request
            if (q == null || root.width == 0) return@post
            request = null
            when (q) {
                "tasks", "notes" -> openBook(q)
                "home" -> toast(this, "Nhấn giữ một ứng dụng để đổi biểu tượng")
                "pages" -> managePages()
                "bubble" -> Bubbles.demo()
                "widgets" -> unlocked { showOverlay(WidgetPicker(this, p)) }
                else -> unlocked { addBuiltin(Builtin.valueOf(q)) }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        root.cancel()
        widgets.stop()
        if (drawer.isOpen) drawer.settle(open = false, animate = false)
        drawer.freshen() // hàng mở gần đây được dựng lại lúc không ai nhìn
        dock.settle(open = false, animate = false)
    }

    override fun onDestroy() {
        if (Notebook.changed === notebookChanged) Notebook.changed = {}
        Badges.onChange -= badgesChanged
        Apps.onChange -= appsChanged
        Apps.onRemoved -= appRemoved
        safe("bỏ đăng ký đồng hồ") { unregisterReceiver(ticker) }
        if (Build.VERSION.SDK_INT >= 27) safe("bỏ theo dõi hình nền") {
            WallpaperManager.getInstance(this).removeOnColorsChangedListener(wallpaperListener as WallpaperManager.OnColorsChangedListener)
        }
        safe("bỏ theo dõi đèn pin") { getSystemService(CameraManager::class.java).unregisterTorchCallback(torchCallback) }
        Bubbles.lost(root)
        if (current === this) current = null
        super.onDestroy()
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        if (i.action == SHOW_TASKS) {
            overlays.toList().forEach(::closeOverlay)
            root.post { if (root.height > 0) openBook("tasks") }
            return
        }
        if (i.action != Intent.ACTION_MAIN) return
        val visible = window.decorView.hasWindowFocus()
        root.cancel()
        val hadOverlay = overlays.isNotEmpty() || drawer.isOpen || dock.expanded
        overlays.toList().forEach(::closeOverlay)
        if (drawer.isOpen) drawer.settle(false, visible)
        if (dock.expanded) dock.settle(false, visible)
        if (!hadOverlay || !visible) workspace.setPage(homeAt, visible)
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        overlays.filter { it !is NoteEditor }.forEach(::closeOverlay)
        root.cancel()
    }

    private fun goBack() {
        when {
            overlays.isNotEmpty() -> closeOverlay(overlays.last())
            drawer.isOpen -> drawer.settle(false)
            dock.expanded -> dock.settle(false)
            workspace.page != homeAt -> workspace.setPage(homeAt, true)
        }
    }

    private val ticker = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = tick()
    }

    private fun tick() {
        fun show() {
            clocks.forEach { it.update() }
            months.forEach { it.update() }
            countTiles.forEach { it.update() }
            feed?.tick()
        }
        DailyWall.check()
        Weather.refresh(::show) // số đã lưu có ngay, số mới tới sau
        show()
    }

    /** Kiểu cụ thể chỉ có từ Android 8.1 nên giữ dưới dạng Any. */
    private val wallpaperListener: Any? = if (Build.VERSION.SDK_INT >= 27) WallpaperManager.OnColorsChangedListener { _, _ ->
        Palette.forget()
        val before = p.accent
        p = Palette(this)
        // Màu nhấn đổi theo hình nền thì ngăn ứng dụng và bảng tin cũng phải dựng lại
        if (p.accent != before && hasWindowFocus()) recreate() else {
            if (p.accent != before) signature = ""
            glass = Palette(this, onWall = true)
            lightWallpaper = Palette.wallpaperIsLight(this)
            root.background = if (lightWallpaper) null else Scrim(this)
            bindAll()
            bars()
        }
    } else null

    // Dựng màn hình

    private fun build() {
        root = DragLayer(this)
        root.target = this
        if (!lightWallpaper) root.background = Scrim(this)
        workspace = Workspace(this)
        workspace.callback = this
        workspace.effect = Prefs.effect
        dock = Dock(this, p, CellLayout(this, Prefs.dockCols, Prefs.dockRows))
        dock.drawer = this
        dots = PageDots(this).apply { visibility = if (Prefs.dots) View.VISIBLE else View.GONE }
        drawer = Drawer(this, p)
        dropBar = DropBar(this, p).apply { visibility = View.GONE }
        if (Prefs.feed && !CrashGuard.safeMode) feed = Feed(this, p)
        workspace.hasFeed = feed != null
        dots.hasFeed = feed != null
        root.addView(workspace, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(dots, FrameLayout.LayoutParams(MATCH, dp(20), Gravity.BOTTOM))
        root.addView(dock, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply {
            // Không có nền thì biểu tượng dock thẳng cột với các trang
            val side = if (Prefs.dockAlpha == 0) 0 else dp(8)
            leftMargin = side
            rightMargin = side
        })
        root.addView(drawer, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(dropBar, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        if (dock.expandable) fillQuick(dock.quick, torchDock, p)
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) safe("theo dõi đèn pin") {
            getSystemService(CameraManager::class.java).registerTorchCallback(torchCallback, Exec.main)
        }
        dock.onProgress = { v -> if (!drawer.isOpen) dots.alpha = 1 - v }
        drawer.onProgress = { v ->
            // Màn hình chính lùi lại và mờ đi trong nửa đầu, ngăn ứng dụng trượt lên che phần còn lại
            val home = (1 - v * 1.8f).coerceAtLeast(0f)
            workspace.alpha = home
            dots.alpha = home
            dock.alpha = home
            workspace.scaleX = 1 - v * .06f
            workspace.scaleY = workspace.scaleX
            // TalkBack không được đọc màn hình chính nằm sau ngăn ứng dụng
            val a = if (v > .5f) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            workspace.importantForAccessibility = a
            dock.importantForAccessibility = a
            // Bàn phím rời cũng không được chọn trúng thứ nằm phía sau
            val f = if (v > .5f) android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS else android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS
            workspace.descendantFocusability = f
            dock.descendantFocusability = f
            bars()
        }
        drawer.onLayer = { on ->
            val t = if (on) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_NONE
            workspace.setLayerType(t, null)
            dock.setLayerType(t, null)
        }
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, w ->
            val b = w.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = w.getInsets(WindowInsetsCompat.Type.ime()).bottom
            insetTop = b.top
            insetBottom = b.bottom
            root.setPadding(b.left, 0, b.right, 0)
            drawer.insets(b.top, maxOf(b.bottom, ime))
            overlays.forEach { if (it.overKeyboard) it.setPadding(0, b.top, 0, maxOf(b.bottom, ime)) }
            if (dock.bottomInset != b.bottom) dock.bottomInset = b.bottom
            applyInsets()
            WindowInsetsCompat.CONSUMED
        }
        bars()
    }

    private fun applyInsets() {
        (dots.layoutParams as FrameLayout.LayoutParams).bottomMargin = dock.collapsedHeight + dp(2)
        (dropBar.layoutParams as FrameLayout.LayoutParams).topMargin = insetTop + dp(8)
        dots.requestLayout()
        dropBar.requestLayout()
        feed?.insets(insetTop, insetBottom)
        for (i in firstHome until workspace.childCount) pad(workspace.getChildAt(i))
    }

    private fun pad(v: View) = v.setPadding(dp(10), insetTop + dp(8), dp(10), dock.collapsedHeight + dp(24))

    private fun bars() {
        val covered = drawer.progress > .94f || (feed != null && workspace.page == 0)
        // Hàm này chạy ở mọi khung hình lúc vuốt, mà đổi màu thanh hệ thống thì đắt: chỉ gọi khi thật sự đổi
        val now = "$covered $lightWallpaper"
        if (now == barsNow) return
        barsNow = now
        val c = WindowCompat.getInsetsController(window, root)
        c.isAppearanceLightStatusBars = if (covered) !p.dark else lightWallpaper
        c.isAppearanceLightNavigationBars = if (covered || Prefs.dockAlpha >= 50) !p.dark else lightWallpaper
        if (!Prefs.statusBar) {
            c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    private var barsNow = ""

    /** Màn hình 90 hay 120 Hz: nhiều máy vẫn giữ ứng dụng lạ ở 60 Hz nếu ứng dụng không xin. */
    private fun smooth() = safe("tần số quét") {
        @Suppress("DEPRECATION")
        val d = if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay
        val now = d?.mode ?: return@safe
        val best = d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate } ?: return@safe
        if (best.refreshRate > now.refreshRate + 1) window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
    }

    private fun page() = CellLayout(this, cols, rows).also(::pad)
    private fun cells(i: Int) = workspace.getChildAt(i) as? CellLayout

    /** Dựng lại mọi trang từ bố cục. Biểu tượng lấy từ bộ nhớ, tiện ích được dùng lại nên rất rẻ. */
    private fun bindAll() {
        val at = workspace.page
        clocks.clear()
        months.clear()
        taskTiles.clear()
        noteTiles.clear()
        countTiles.clear()
        torchTiles.clear()
        workspace.removeAllViews()
        feed?.let { workspace.addView(it) }
        repeat(store.pages) { workspace.addView(page()) }
        dock.grid.removeAllViews()
        for (i in store.items) {
            val into = if (i.page == DOCK) dock.grid else cells(firstHome + i.page) ?: continue
            into.add(viewFor(i), i)
        }
        dock.refresh()
        dots.color = ink
        dots.count = workspace.childCount
        workspace.setPage(at, false)
    }

    private fun viewFor(i: Item): View {
        val long = View.OnLongClickListener { lift(it, i, Source.HOME); true }
        return when (i.type) {
            Type.CLOCK -> ClockTile(this, ink, !lightWallpaper) { openWeather() }.also { c ->
                clocks += c
                c.setOnLongClickListener(long)
                passLong(c, c)
            }
            Type.SEARCH -> SearchTile(this, glass) { openSearch() }.also { it.setOnLongClickListener(long); passLong(it, it) }
            Type.QUICK, Type.MONTH, Type.TASKS, Type.NOTES -> tile(i.type).also { it.setOnLongClickListener(long); passLong(it, it) }
            Type.COUNT -> CountTile(this, glass, i) {
                Countdown.edit(this, i.key) { name, key ->
                    i.title = name
                    i.key = key
                    commit()
                }
            }.also { countTiles += it; it.setOnLongClickListener(long); passLong(it, it) }
            Type.WIDGET -> (if (CrashGuard.safeMode) null else widgets.view(i) { v -> lift(v, i, Source.HOME) }?.also { v ->
                v.visibility = View.VISIBLE
                v.setPadding(dp(4), dp(4), dp(4), dp(4))
                v.post { reportSize(i) }
            }) ?: label(if (CrashGuard.safeMode) "Tiện ích đang tạm tắt" else "Tiện ích không còn dùng được", 13, p.dim, lines = 3).apply {
                gravity = Gravity.CENTER
                background = android.graphics.drawable.InsetDrawable(round(p.card, dp(18).toFloat()), dp(4))
                setOnLongClickListener(long)
            }
            else -> BubbleView(this).apply {
                val dockIcon = i.page == DOCK
                val size = IconCache.sizeFor(if (dockIcon) Prefs.dockCols else cols)
                val solid = dockIcon && Prefs.dockAlpha >= 50
                folderColor = if (solid) p.field else glass.card
                style(if (solid) p.text else ink, !solid && !lightWallpaper, size, if (dockIcon) Prefs.dockLabels else Prefs.labels)
                bind(i)
                setOnClickListener { if (i.type == Type.FOLDER) showOverlay(FolderView(this@LauncherActivity, p, i)) else launchItem(it, i) }
                setOnLongClickListener(long)
            }
        }
    }

    private fun tile(t: Type): View = when (t) {
        Type.QUICK -> QuickTile(this) { fillQuick(it, torchTiles, glass) }
        Type.MONTH -> MonthTile(this, glass).also { months += it }
        Type.NOTES -> NotesTile(this, glass).also { noteTiles += it }
        else -> TasksTile(this, glass).also { taskTiles += it }
    }

    /** Hình của một tiện ích Hiên, đúng như khi nằm trên màn hình chính. */
    fun tilePicture(b: Builtin, width: Int): Bitmap? = safe("hình tiện ích") {
        val v = when (b) {
            Builtin.CLOCK -> ClockTile(this, ink, !lightWallpaper) {}
            Builtin.SEARCH -> SearchTile(this, glass) {}
            Builtin.QUICK -> QuickTile(this) { fillQuick(it, mutableListOf(), glass) }
            Builtin.MONTH -> MonthTile(this, glass)
            Builtin.TASKS -> TasksTile(this, glass)
            Builtin.NOTES -> NotesTile(this, glass)
            Builtin.COUNT -> CountTile(this, glass, Item(Type.COUNT, Countdown.PRESETS[0].key, Countdown.PRESETS[0].name)) {}
        }
        val w = resources.displayMetrics.widthPixels - dp(20)
        val h = dp(if (b.rows == 1) 92 else 96 * b.rows)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        if (v is TasksTile || v is NotesTile) {
            (v as? TasksTile)?.fill()
            (v as? NotesTile)?.fill()
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, h)
        }
        val k = width / w.toFloat()
        Bitmap.createBitmap(width, (h * k).toInt(), Bitmap.Config.ARGB_8888).also {
            val c = android.graphics.Canvas(it)
            c.scale(k, k)
            v.draw(c)
        }
    }

    /** Nhấn giữ lên phần con bấm được (giờ, ngày, thanh tìm kiếm) vẫn phải nhấc cả khối. */
    private fun passLong(tile: View, v: View) {
        if (v !== tile && v.isClickable) v.setOnLongClickListener { tile.performLongClick() }
        if (v is android.view.ViewGroup) for (k in 0 until v.childCount) passLong(tile, v.getChildAt(k))
    }

    private fun reportSize(i: Item) {
        val c = cells(firstHome + i.page) ?: return
        val d = resources.displayMetrics.density
        if (c.width > 0) widgets.resized(i.widgetId, (c.cellW * i.w / d).toInt() - 8, (c.cellH * i.h / d).toInt() - 8)
    }

    /** Lưu bố cục rồi dựng lại. */
    fun commit() {
        store.pages = store.pages // trang vừa có thêm nhờ kéo thả thì giữ luôn
        store.save()
        bindAll()
    }

    // Trang

    /** Ảnh thu nhỏ của một trang, để hiện trong phần quản lý trang. */
    fun pagePicture(i: Int): Bitmap? = safe("ảnh trang") {
        val v = cells(firstHome + i) ?: return null
        val k = dp(110) / v.width.coerceAtLeast(1).toFloat()
        Bitmap.createBitmap((v.width * k).toInt().coerceAtLeast(1), (v.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also {
            val c = android.graphics.Canvas(it)
            c.scale(k, k)
            v.draw(c)
        }
    }

    /** Nhận kết quả từ phần quản lý trang; số âm trong [order] là trang mới. */
    fun applyPages(order: List<Int>, home: Int, go: Int) {
        val at = homePage
        val same = order == (0 until store.pages).toList() && home == store.home
        if (!same) {
            for (i in Grid.arrange(store.items, order)) if (i.type == Type.WIDGET) widgets.delete(i.widgetId)
            store.pages = order.size
            store.home = home
            commit()
        }
        workspace.setPage(firstHome + if (go >= 0) go else order.indexOf(at).let { if (it < 0) home else it }, go >= 0)
    }

    /** Bố cục đang khóa thì hỏi mở khóa trước rồi mới làm. */
    fun unlocked(run: () -> Unit) {
        if (!Prefs.locked) return run()
        confirm("Bố cục đang khóa", "Mở khóa để thêm và sắp xếp lại màn hình chính?", "Mở khóa") {
            Prefs.set("locked", false)
            signature = Prefs.signature()
            run()
        }
    }

    fun addPage() {
        if (Prefs.locked) return unlocked { addPage() }
        if (store.pages >= LayoutStore.MAX_PAGES) return toast(this, "Tối đa ${LayoutStore.MAX_PAGES} trang")
        store.pages += 1
        commit()
        workspace.setPage(workspace.childCount - 1, true)
        toast(this, "Đã thêm trang ${store.pages}")
    }

    fun managePages() = unlocked { showOverlay(PageEditor(this, p)) }

    // Biểu tượng riêng và chấm báo

    private var photoFor: IconEditor? = null

    @Suppress("DEPRECATION")
    fun pickPhoto(e: IconEditor) {
        photoFor = e
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        if (safe("chọn ảnh") { startActivityForResult(i, REQ_PHOTO) } == null) toast(this, "Máy không có trình chọn ảnh")
    }

    fun iconsChanged() {
        store.save()
        bindAll()
        drawer.refresh()
        Apps.reload()
    }

    private fun bubbles(v: View, f: (BubbleView) -> Unit) {
        if (v is BubbleView) f(v) else if (v is android.view.ViewGroup) for (i in 0 until v.childCount) bubbles(v.getChildAt(i), f)
    }

    private val badgesChanged: () -> Unit = {
        bubbles(workspace) { it.refreshBadge() }
        bubbles(dock) { it.refreshBadge() }
        drawer.refreshBadges()
    }

    // Ứng dụng thay đổi

    private val appsChanged: () -> Unit = { onApps() }
    private val appRemoved: (String, Long) -> Unit = { pkg, serial -> removeWhere { it.pkg == pkg && it.serial == serial && it.type != Type.WIDGET } }

    @androidx.annotation.VisibleForTesting
    internal fun onApps() {
        drawer.refresh()
        feed?.refresh()
        if (!ready) {
            if (Apps.all.isEmpty()) return
            store.items.clear()
            store.items += Apps.defaultLayout(cols, rows, Prefs.dockCols)
            store.cols = cols
            ready = true
            commit()
            return
        }
        // Tên và biểu tượng có thể đã đổi; ứng dụng nâng cấp có khi đổi cả màn hình khởi động
        fun fix(i: Item) {
            if (i.type != Type.APP) return
            val a = Apps.get(i.key) ?: Apps.all.find { it.pkg == i.pkg && Apps.serial(it.user) == i.serial } ?: return
            i.key = a.key
            i.title = a.label
        }
        store.items.forEach { fix(it); it.children.forEach(::fix) }
        removeWhere { it.type == Type.APP && Apps.get(it.key) == null && !Apps.installed(it.pkg, it.serial) }
        if (root.dragging == null) bindAll()
    }

    private fun removeWhere(test: (Item) -> Boolean) {
        val gone = store.items.flatMap { it.children + it }.filter { it.type != Type.FOLDER && test(it) }
        if (gone.isEmpty()) return
        root.cancel()
        overlays.toList().forEach(::closeOverlay)
        gone.forEach { Grid.remove(store.items, it) }
        commit()
    }

    fun launchItem(v: View, i: Item) = if (i.type == Type.SHORTCUT) Apps.launchShortcut(v, i.pkg, i.shortcutId, i.serial) else Apps.launch(v, i.key)

    fun addShortcut(i: Item) {
        Grid.place(store.items, i, cols, rows)
        commit()
    }

    // Lớp phủ

    /** Bong bóng chat nằm trên màn hình chính nhưng dưới ngăn ứng dụng. */
    val bubbleLevel get() = root.indexOfChild(drawer)

    fun showOverlay(o: Overlay) {
        if (isFinishing || isDestroyed) return
        overlays += o
        if (o.overKeyboard) o.setPadding(0, insetTop, 0, insetBottom)
        root.addView(o, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    fun closeOverlay(o: Overlay) {
        if (!overlays.remove(o)) return
        o.leave()
        o.onClosed()
    }

    fun hideKeyboard(v: View) {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(root.windowToken ?: v.windowToken, 0)
    }

    private fun openSearch() {
        drawer.prepare()
        drawer.settle(true, search = true)
    }

    /** Mở trang bên trái ở đúng thẻ việc ("tasks") hay ghi chú ("notes"). */
    fun openBook(card: String) {
        val f = feed
        if (f == null) {
            if (CrashGuard.safeMode) return toast(this, "Trang bên trái đang tạm tắt")
            Prefs.set("feed", true) // trang này đang bị tắt thì bật lên rồi mở
            request = card
            return recreate()
        }
        if (drawer.isOpen) drawer.settle(false)
        workspace.setPage(0, true)
        f.jump(card)
    }

    fun editNote(n: Notebook.Note?) = showOverlay(NoteEditor(this, p, n))

    fun openWeather() {
        val w = Weather.now
        if (Prefs.city.isEmpty()) pickCity() else if (w == null) {
            toast(this, "Chưa tải được thời tiết, hãy kiểm tra mạng")
            tick()
        } else showOverlay(WeatherPanel(this, p, w))
    }

    fun pickCity() = chooseCity {
        // Đổi thành phố là thay đổi nhỏ, không cần dựng lại cả màn hình
        signature = Prefs.signature()
        tick()
    }

    fun enableCalendar() {
        Prefs.set("calendar", true)
        signature = Prefs.signature()
        if (checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) feed?.refresh()
        else requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), REQ_CALENDAR)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code == REQ_NOTIFY) {
            feed?.fillTasks()
            if (res.firstOrNull() == PackageManager.PERMISSION_DENIED) toast(this, "Hiên sẽ không báo được khi tới giờ")
        }
        if (code == REQ_CONTACTS) {
            Finder.forget()
            if (res.firstOrNull() == PackageManager.PERMISSION_GRANTED) drawer.contactsReady() else toast(this, "Hiên sẽ không tìm trong danh bạ")
        }
        if (code != REQ_CALENDAR) return
        feed?.refresh()
        if (res.firstOrNull() == PackageManager.PERMISSION_DENIED && !shouldShowRequestPermissionRationale(Manifest.permission.READ_CALENDAR)) {
            toast(this, "Hãy cho phép quyền Lịch trong thông tin ứng dụng")
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)))
        }
    }

    // Cử chỉ từ Workspace và Dock

    override fun onPageScroll(position: Float) {
        dots.position = position
        val off = if (feed != null) (1 - position).coerceIn(0f, 1f) else 0f
        dock.translationX = off * root.width
        dots.translationX = off * root.width
        bars()
    }

    override fun onSwipeUpStart(): Boolean {
        if (overlays.isNotEmpty() || root.dragging != null) return false
        drawer.prepare()
        return true
    }

    /** Ngăn ứng dụng bám đúng theo ngón tay, hơi nhanh hơn một chút để đỡ phải vuốt dài. */
    override fun onSwipeUpMove(dy: Float) = drawer.move(-dy * 1.25f / root.height.coerceAtLeast(1))
    override fun onSwipeUpEnd(velocity: Float) = drawer.settle(if (abs(velocity) > dp(300)) velocity < 0 else drawer.progress > .3f, velocity = velocity)

    override fun onSwipeDown() {
        if (dock.expanded) return dock.settle(false)
        act(Prefs.swipeDown)
    }

    override fun onDoubleTap() = act(Prefs.doubleTap)

    private fun act(what: String) {
        when (what) {
            "notifications" -> if (!statusPanel("expandNotificationsPanel")) openSearch()
            "quick" -> if (!statusPanel("expandSettingsPanel")) open(Intent(Settings.ACTION_SETTINGS))
            "history" -> openHistory()
            "search" -> openSearch()
            "drawer" -> if (onSwipeUpStart()) drawer.settle(true)
            "dock" -> dock.settle(true)
            "tasks" -> openBook("tasks")
            "note" -> editNote(null)
            "weather" -> openWeather()
            "wall" -> DailyWall.next { ok -> if (!ok) toast(this, "Hãy chọn ảnh trong Cài đặt Hiên, mục Hình nền mỗi ngày") }
            "feed" -> if (feed != null) workspace.setPage(0, true)
            "lock" -> if (!LockService.lock()) askLock()
            else -> if (what.startsWith("app:")) Apps.launch(null, what.substring(4))
        }
    }

    @SuppressLint("WrongConstant", "PrivateApi")
    private fun statusPanel(method: String) = safe("mở thông báo") {
        val s = getSystemService("statusbar")
        Class.forName("android.app.StatusBarManager").getMethod(method).invoke(s)
        true
    } ?: false

    override fun onEmptyLongPress(x: Float, y: Float) {
        root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        dock.settle(false)
        showOverlay(HomePanel(this, p))
    }

    fun openWallpaper() = open(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Chọn hình nền"))
    fun openHistory() = open(Intent(this, HistoryActivity::class.java))
    fun openSettings(screen: String = "") {
        SettingsActivity.want = screen
        open(Intent(this, SettingsActivity::class.java))
    }

    /** Sửa bố cục từ trang cài đặt. Màn hình này đang nằm khuất, nên chỉ ghi lại rồi dựng mới lúc quay về. */
    fun edit(change: (LayoutStore) -> Unit) {
        change(store)
        store.saveNow()
        signature = ""
    }

    val layout: List<Item> get() = store.items
    val homeIndex get() = store.home

    // Nhấn giữ, kéo và thả

    fun lift(v: View, i: Item, source: Source) {
        if (root.dragging != null) return
        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        if (!Prefs.locked) root.arm(Lift(v, i, source))
        val app = i.type == Type.APP
        val shortcuts = if (!app) emptyList() else Apps.shortcuts(i.pkg, i.serial).sortedWith(compareBy({ !it.isDeclaredInManifest }, { it.rank })).take(4)
            .map { Item(Type.SHORTCUT, "${i.pkg}/#${i.serial}", (it.shortLabel ?: it.longLabel ?: "").toString(), shortcutId = it.id) }
            .filter { it.title.isNotBlank() }
        val acts = mutableListOf<MenuAction>()
        if (source == Source.DRAWER) {
            if (!Prefs.locked) acts += MenuAction("Thêm vào màn hình chính", R.drawable.ic_home) {
                Grid.place(store.items, i, cols, rows, homePage)
                commit()
                toast(this, "Đã thêm ${i.title}")
            }
            acts += if (i.key in Prefs.hidden) MenuAction("Bỏ ẩn", R.drawable.ic_hide) { hide(i, false) } else MenuAction("Ẩn khỏi ngăn ứng dụng", R.drawable.ic_hide) { hide(i, true) }
        } else {
            if ((i.type == Type.WIDGET || i.type in Builtin.TYPES) && !CrashGuard.safeMode && !Prefs.locked) acts += MenuAction("Đổi kích thước", R.drawable.ic_resize) {
                cells(firstHome + i.page)?.let { showOverlay(Resizer(this, p, it, i)) }
            }
            if (!Prefs.locked) acts += MenuAction("Bỏ khỏi màn hình", R.drawable.ic_remove) { removeItem(i) }
        }
        if (i.type in setOf(Type.APP, Type.SHORTCUT, Type.FOLDER)) acts += MenuAction("Đổi biểu tượng và tên", R.drawable.ic_edit) { showOverlay(IconEditor(this, p, i)) }
        if (app) {
            acts += MenuAction("Thông tin ứng dụng", R.drawable.ic_info) { Apps.details(i.key, i.serial) }
            if (removable(i)) acts += MenuAction("Gỡ cài đặt", R.drawable.ic_delete) { Apps.uninstall(this, i.key) }
        }
        if (acts.isEmpty()) return toast(this, "Bố cục đang khóa. Mở khóa trong Cài đặt Hiên.")
        overlays.filterIsInstance<Menu>().forEach(::closeOverlay)
        showOverlay(Menu(this, p, v, shortcuts, acts) { launchItem(v, it) })
    }

    private fun removable(i: Item): Boolean {
        val info = Apps.get(i.key)?.activity?.applicationInfo ?: return false
        return info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0
    }

    private fun hide(i: Item, on: Boolean) {
        Prefs.setHidden(if (on) Prefs.hidden + i.key else Prefs.hidden - i.key)
        signature = Prefs.signature()
        drawer.refresh()
        toast(this, if (on) "Đã ẩn ${i.title}. Gõ đủ tên khi tìm kiếm để mở." else "Đã bỏ ẩn ${i.title}")
    }

    private fun removeItem(i: Item) {
        overlays.toList().forEach(::closeOverlay)
        val pkg = i.pkg
        Grid.remove(store.items, i)
        if (i.type == Type.WIDGET) widgets.delete(i.widgetId)
        if (i.type == Type.SHORTCUT) Apps.pin(pkg, i.serial, store.items.flatMap { it.children + it }.filter { it.type == Type.SHORTCUT && it.pkg == pkg && it.serial == i.serial }.map { it.shortcutId })
        commit()
    }

    private var hoverSide = 0
    private val flip = object : Runnable {
        override fun run() {
            if (root.dragging == null || hoverSide == 0) return
            if (hoverSide == 2) dock.settle(true)
            else {
                val to = workspace.page + hoverSide
                if (to in firstHome until workspace.childCount) workspace.setPage(to, true)
                root.postDelayed(this, 900)
            }
        }
    }

    override fun onDragStart(l: Lift) {
        overlays.toList().forEach(::closeOverlay)
        if (drawer.isOpen) drawer.settle(false)
        if (l.source == Source.HOME) l.view.visibility = View.INVISIBLE
        // Luôn có sẵn một trang trống ở cuối để thả sang
        if (store.pages < LayoutStore.MAX_PAGES && store.items.any { it.page == store.pages - 1 }) {
            workspace.addView(page())
            dots.count = workspace.childCount
        }
        if (workspace.page < firstHome) workspace.setPage(firstHome, true)
        dropBar.uninstall.visibility = if (l.item.type == Type.APP && removable(l.item)) View.VISIBLE else View.GONE
        dropBar.remove.text = if (l.source == Source.DRAWER) "Thôi" else "Bỏ khỏi màn hình"
        dropBar.visibility = View.VISIBLE
        dropBar.bringToFront()
    }

    private class Spot(val cells: CellLayout, val page: Int, val x: Int, val y: Int, val onto: Item?, val ok: Boolean)

    private fun overDock(y: Float) = y > dock.top + dock.translationY

    private fun spot(item: Item, px: Float, py: Float): Spot? {
        val inDock = overDock(py)
        val grid = if (inDock) dock.grid else cells(workspace.page) ?: return null
        val page = if (inDock) DOCK else workspace.page - firstHome
        if (inDock && item.type !in setOf(Type.APP, Type.SHORTCUT, Type.FOLDER)) return null
        val gx = if (inDock) px - dock.left - grid.left else px
        val gy = if (inDock) py - dock.top - dock.translationY - grid.top else py
        val rowsHere = if (inDock) (if (dock.expanded) 2 else 1) else grid.rows
        val w = item.w.coerceAtMost(grid.cols)
        val h = item.h.coerceAtMost(rowsHere)
        var (x, y) = grid.cellAt(gx, gy)
        y = y.coerceAtMost(rowsHere - 1)
        if (w > 1 || h > 1) {
            val o = root.ghostOrigin()
            val c = grid.cellAt(o.first + grid.cellW / 2f, o.second + grid.cellH / 2f)
            x = c.first.coerceAtMost(grid.cols - w)
            y = c.second.coerceAtMost(rowsHere - h)
        } else if (item.type == Type.APP || item.type == Type.SHORTCUT) {
            val under = store.items.find { it !== item && it.page == page && Grid.overlaps(it, x, y, 1, 1) }
            if (under != null && under.type in setOf(Type.APP, Type.SHORTCUT, Type.FOLDER)) return Spot(grid, page, x, y, under, true)
        }
        if (Grid.free(store.items, page, x, y, w, h, grid.cols, rowsHere, item)) return Spot(grid, page, x, y, null, true)
        val near = Grid.nearest(store.items, page, x, y, w, h, grid.cols, rowsHere, item)
        return if (near != null) Spot(grid, page, near.first, near.second, null, true) else Spot(grid, page, x, y, null, false)
    }

    private fun clearHints() {
        dock.grid.clearHighlight()
        for (i in firstHome until workspace.childCount) cells(i)?.clearHighlight()
    }

    override fun onDragMove(x: Float, y: Float) {
        clearHints()
        val hit = dropBar.hit(x, y)
        dropBar.hover(hit)
        val side = when {
            hit != null -> 0
            overDock(y) -> if (dock.expandable && !dock.expanded) 2 else 0
            x < dp(28) -> -1
            x > root.width - dp(28) -> 1
            else -> 0
        }
        if (side != hoverSide) {
            hoverSide = side
            root.removeCallbacks(flip)
            if (side != 0) root.postDelayed(flip, 550)
        }
        val item = root.dragging?.item ?: return
        if (hit == null) spot(item, x, y)?.let { it.cells.highlight(it.x, it.y, if (it.onto != null) 1 else item.w, if (it.onto != null) 1 else item.h, it.ok) }
    }

    override fun onDrop(l: Lift, x: Float, y: Float, cancelled: Boolean) {
        root.removeCallbacks(flip)
        hoverSide = 0
        clearHints()
        val item = l.item
        val hit = if (cancelled) null else dropBar.hit(x, y)
        dropBar.visibility = View.GONE
        val s = if (cancelled || hit != null) null else spot(item, x, y)
        when {
            cancelled -> {}
            hit === dropBar.uninstall -> Apps.uninstall(this, item.key)
            hit === dropBar.remove -> if (l.source != Source.DRAWER) return removeItem(item)
            s == null || !s.ok -> toast(this, "Không còn chỗ ở đây")
            else -> place(item, s)
        }
        commit()
    }

    private fun place(item: Item, s: Spot) {
        if (item !in store.items) {
            // Đến từ thư mục hoặc ngăn ứng dụng
            store.items.find { item in it.children }?.let { f ->
                if (f === s.onto) return
                f.children.remove(item)
                Grid.dissolve(store.items, f)
            }
        }
        val onto = s.onto
        if (onto != null && onto in store.items) {
            store.items.remove(item)
            if (onto.type == Type.FOLDER) {
                if (onto.children.none { IconCache.idOf(it) == IconCache.idOf(item) }) onto.children += item
            } else if (IconCache.idOf(onto) != IconCache.idOf(item)) { // hai mục trùng nhau thì chỉ giữ một
                store.items.remove(onto)
                store.items += Item(Type.FOLDER, page = onto.page, x = onto.x, y = onto.y, children = mutableListOf(onto, item))
            }
            return
        }
        item.page = s.page
        item.x = s.x
        item.y = s.y
        item.w = item.w.coerceAtMost(s.cells.cols)
        if (item !in store.items) store.items += item
    }

    // Tiện ích

    private var pendingWidget: Int
        get() = safe("tiện ích chờ") { Prefs.sp.getInt("pendingWidget", 0) } ?: 0
        set(v) = Prefs.set("pendingWidget", v)

    private fun cellSize(): Pair<Int, Int> {
        val c = cells(firstHome)
        return if (c != null && c.width > 0) c.cellW to c.cellH else dp(72) to dp(90)
    }

    fun spanOf(i: AppWidgetProviderInfo): Pair<Int, Int> = cellSize().let { widgets.span(i, it.first, it.second, cols, rows) }

    fun addBuiltin(b: Builtin) {
        if (b != Builtin.COUNT) return drop(Item(b.type, w = cols, h = b.rows))
        Countdown.edit(this, Countdown.PRESETS[0].key) { name, key -> drop(Item(b.type, key, name, w = cols, h = b.rows)) }
    }

    private fun drop(i: Item) {
        val here = homePage
        Grid.place(store.items, i, cols, rows, here)
        commit()
        workspace.setPage(firstHome + i.page, true)
    }

    @Suppress("DEPRECATION")
    fun addWidget(info: AppWidgetProviderInfo) {
        val m = widgets.manager ?: return toast(this, "Máy này không hỗ trợ tiện ích")
        val id = safe("cấp mã tiện ích") { widgets.host.allocateAppWidgetId() } ?: return toast(this, "Không thêm được tiện ích")
        pendingWidget = id
        if (safe("gắn tiện ích") { m.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) } == true) return configure(id)
        val i = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
        if (safe("xin gắn tiện ích") { startActivityForResult(i, REQ_BIND) } == null) dropWidget(id)
    }

    private fun configure(id: Int) {
        val info = widgets.info(id) ?: return dropWidget(id)
        val optional = Build.VERSION.SDK_INT >= 28 && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        if (info.configure == null || optional) return finishWidget(id)
        if (safe("cấu hình tiện ích") { widgets.host.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIGURE, null) } == null) dropWidget(id)
    }

    private fun finishWidget(id: Int) {
        val info = widgets.info(id) ?: return dropWidget(id)
        pendingWidget = 0
        val (w, h) = spanOf(info)
        drop(Item(Type.WIDGET, "${info.provider.packageName}/", safe("tên") { info.loadLabel(packageManager) }.orEmpty(), w = w, h = h, widgetId = id))
    }

    private fun dropWidget(id: Int, say: Boolean = true) {
        pendingWidget = 0
        widgets.delete(id)
        if (say) toast(this, "Không thêm được tiện ích này")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(code, result, data)
        if (code == REQ_PHOTO) {
            val e = photoFor
            val u = data?.data
            photoFor = null
            if (e == null || u == null || result != RESULT_OK) return
            Exec.io.execute {
                val b = safe("đọc ảnh") { Custom.fromPhoto(this, u) }
                Exec.main.post { if (b != null) e.use(b) else toast(this, "Không đọc được ảnh này") }
            }
            return
        }
        val id = pendingWidget
        if (id == 0 || (code != REQ_BIND && code != REQ_CONFIGURE)) return
        if (result != RESULT_OK) dropWidget(id, say = false) else if (code == REQ_BIND) configure(id) else finishWidget(id)
    }

    // Nút nhanh, trong dock hai nấc và trong tiện ích

    private var torchOn = false
    private val torchDock = mutableListOf<android.widget.ImageView>()
    private val torchTiles = mutableListOf<android.widget.ImageView>()
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, on: Boolean) {
            torchOn = on
            torchDock.forEach { paintQuick(it, on, p) }
            torchTiles.forEach { paintQuick(it, on, glass) }
        }
    }

    private fun paintQuick(v: android.widget.ImageView, on: Boolean, p: Palette) {
        v.background = ripple(if (on) p.accent else if (p === glass) p.card else p.field, dp(26).toFloat(), p.dark)
        v.imageTintList = tint(if (on) p.onAccent else p.text)
    }

    private fun fillQuick(into: LinearLayout, torches: MutableList<android.widget.ImageView>, p: Palette) {
        val bare = p === glass
        fun panel(q: String, old: String) = Intent(if (Build.VERSION.SDK_INT >= 29) q else old)
        fun add(icon: Int, name: String, run: () -> Unit): android.widget.ImageView {
            val b = icon(icon, p.text, name).apply { setPadding(dp(14), dp(14), dp(14), dp(14)); setOnClickListener { run() } }
            paintQuick(b, false, p)
            into.addView(column {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(b, lp(dp(52), dp(52)))
                addView(label(name, Prefs.labelSize, if (bare) p.text else p.dim, Font.medium(context)).apply {
                    if (bare && p.dark) setShadowLayer(dp(2.5).toFloat(), 0f, dp(.75).toFloat(), 0x59000000)
                }, lp(WRAP, WRAP, t = dp(7)))
            }, lp(0, WRAP, 1f))
            return b
        }
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) {
            torches += add(R.drawable.ic_torch, "Đèn pin") { toggleTorch() }.also { paintQuick(it, torchOn, p) }
        }
        add(R.drawable.ic_wifi, "Mạng") { open(panel("android.settings.panel.action.INTERNET_CONNECTIVITY", Settings.ACTION_WIFI_SETTINGS)) }
        add(R.drawable.ic_bluetooth, "Bluetooth") { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        add(R.drawable.ic_volume, "Âm lượng") { open(panel("android.settings.panel.action.VOLUME", Settings.ACTION_SOUND_SETTINGS)) }
        add(R.drawable.ic_brightness, "Độ sáng") { open(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
        // Năm nút cho thẳng cột với năm biểu tượng; máy không có đèn pin thì thay bằng Cài đặt
        if (torches.isEmpty()) add(R.drawable.ic_settings, "Cài đặt") { open(Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun toggleTorch() {
        val ok = safe("đèn pin") {
            val cm = getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.first { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            cm.setTorchMode(id, !torchOn)
        }
        if (ok == null) toast(this, "Không bật được đèn pin lúc này")
    }

    private fun safeModeNotice() = root.post {
        confirm("Hiên đang ở chế độ an toàn", "Hiên vừa gặp lỗi nhiều lần liên tiếp nên đã tạm tắt tiện ích và bảng tin để máy vẫn dùng được. Bố cục của bạn còn nguyên.\n\nNhật ký lỗi nằm trong Cài đặt Hiên.", "Bật lại đầy đủ", "Để sau") {
            CrashGuard.leaveSafeMode()
            recreate()
        }
    }

    companion object {
        /** Màn hình chính đang sống, để màn hình ghim lối tắt thêm thẳng vào. */
        @SuppressLint("StaticFieldLeak")
        var current: LauncherActivity? = null
            private set

        /** Việc Cài đặt nhờ màn hình chính làm: "pages", "widgets" hoặc tên một [Builtin] cần thêm. */
        var request: String? = null
        private const val REQ_BIND = 11
        private const val REQ_CONFIGURE = 12
        private const val REQ_CALENDAR = 13
        private const val REQ_PHOTO = 14
        const val REQ_NOTIFY = 15
        const val REQ_CONTACTS = 16
        const val SHOW_TASKS = "com.hien.launcher.TASKS"
    }
}

/** Bảng dưới cùng khi nhấn giữ chỗ trống. */
@SuppressLint("ViewConstructor")
class HomePanel(host: LauncherActivity, p: Palette) : Overlay(host, 0x59000000) {
    init {
        val card = host.column {
            background = round(p.card, dp(28).toFloat())
            setPadding(dp(8), dp(12), dp(8), dp(12))
            isClickable = true
        }
        val all = listOf(
            Triple(R.drawable.ic_edit, "Nội dung màn hình") { host.openSettings("content") },
            Triple(R.drawable.ic_apps, "Danh sách ứng dụng") { host.openSettings("drawer") },
            Triple(R.drawable.ic_page, "Trang bên trái") { host.openSettings("feed") },
            Triple(R.drawable.ic_wallpaper, "Hình nền") { host.openSettings("wall") },
            Triple(R.drawable.ic_widgets, "Thêm tiện ích") { host.unlocked { host.showOverlay(WidgetPicker(host, p)) } },
            Triple(R.drawable.ic_add_page, "Thêm trang") { host.addPage() },
            Triple(R.drawable.ic_grid, "Quản lý trang") { host.managePages() },
            Triple(R.drawable.ic_settings, "Cài đặt Hiên") { host.openSettings() },
        )
        for (line in all.chunked(4)) card.addView(host.row {
            for ((icon, name, run) in line) addView(host.column {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(10), 0, dp(8))
                background = host.ripple(0, dp(18).toFloat(), p.dark)
                addView(host.icon(icon, p.accent), lp(dp(28), dp(28)))
                addView(host.label(name, 13, p.text, Font.medium(host), 2).apply { gravity = Gravity.CENTER_HORIZONTAL; minLines = 2 }, lp(MATCH, WRAP, t = dp(8)))
                contentDescription = name
                setOnClickListener { close(); run() }
            }, lp(0, WRAP, 1f))
        })
        addView(card, LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), host.insetBottom + dp(12)) })
        card.translationY = dp(60).toFloat()
        card.animate().translationY(0f).setDuration(240).setInterpolator(EASE).start()
    }
}

/** Lời chào lần đầu, kèm nút đặt làm màn hình chính. */
@SuppressLint("ViewConstructor")
class Welcome(host: LauncherActivity, p: Palette) : Overlay(host, 0x99000000.toInt()) {
    init {
        val tips = listOf(
            R.drawable.ic_apps to "Vuốt lên ở giữa màn hình để mở mọi ứng dụng.",
            R.drawable.ic_dock to "Kéo ứng dụng hay dùng xuống hàng dưới cùng để luôn thấy ở mọi trang.",
            R.drawable.ic_page to "Vuốt sang phải để xem việc cần làm, ghi chú và lịch.",
            R.drawable.ic_gesture to "Nhấn giữ biểu tượng để dời chỗ, chồng hai cái lên nhau để tạo thư mục.",
            R.drawable.ic_add_page to "Nhấn giữ chỗ trống để thêm trang, nhấn giữ ứng dụng để đổi biểu tượng.",
        )
        val card = host.column {
            background = round(p.card, dp(28).toFloat())
            setPadding(dp(24), dp(26), dp(24), dp(18))
            isClickable = true
            addView(host.label("Chào mừng bạn đến với Hiên", 21, p.text, Font.bold(host), 2))
            for ((i, t) in tips) addView(host.row {
                addView(host.icon(i, p.accent), lp(dp(24), dp(24), r = dp(14)))
                addView(host.label(t, 15, p.text, lines = 4).apply { setLineSpacing(dp(2).toFloat(), 1f) }, lp(0, WRAP, 1f))
            }, lp(MATCH, WRAP, t = dp(18)))
            if (!host.isHome()) {
                addView(host.pill("Đặt làm màn hình chính", p, true) { close(); host.becomeHome() }, lp(MATCH, dp(50), t = dp(24)))
                addView(host.pill("Dùng thử trước", p) { close() }.apply { background = host.ripple(0, dp(22).toFloat(), p.dark) }, lp(MATCH, dp(48), t = dp(4)))
            } else addView(host.pill("Bắt đầu", p, true) { close() }, lp(MATCH, dp(50), t = dp(24)))
        }
        addView(android.widget.ScrollView(host).apply { addView(card); isFillViewport = false },
            LayoutParams(MATCH, WRAP, Gravity.CENTER).apply { setMargins(dp(20), host.insetTop, dp(20), host.insetBottom) })
    }

    override fun onClosed() = Prefs.set("welcomed", true)
}
