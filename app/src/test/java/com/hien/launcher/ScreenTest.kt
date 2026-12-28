package com.hien.launcher

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.os.Process
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.util.concurrent.TimeUnit

/** Chạy cả launcher trong Robolectric: thao tác bằng cú chạm thật và chụp màn hình vào build/anh. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "vi-w392dp-h850dp-420dpi", application = HienApp::class)
class ScreenTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val names = listOf("Điện thoại" to "dialer", "Tin nhắn" to "sms", "Trình duyệt" to "web", "Máy ảnh" to "camera", "Ảnh" to "photos",
        "Zalo" to "com.zing.zalo", "Facebook" to "com.facebook.katana", "Messenger" to "com.facebook.orca", "YouTube" to "com.google.android.youtube",
        "Bản đồ" to "com.google.android.apps.maps", "Shopee" to "com.shopee.vn", "MoMo" to "com.mservice.momotransfer", "CH Play" to "com.android.vending",
        "Gmail" to "com.google.android.gm", "Drive" to "com.google.android.apps.docs", "Dịch" to "com.google.android.apps.translate", "Google" to "com.google.android.googlequicksearchbox",
        "Đồng hồ" to "clock", "Lịch" to "cal", "Cài đặt" to "settings", "Danh bạ" to "contacts", "Ghi âm" to "rec", "Âm nhạc" to "music", "Máy tính" to "calc",
        "Báo Mới" to "news", "Grab" to "grab", "Tiki" to "tiki", "VNeID" to "vneid", "Ví điện tử" to "wallet", "Sức khỏe" to "health", "Thời tiết" to "weather",
        "Quản lý tệp" to "files", "Kính lúp" to "zoom", "Xe buýt" to "bus", "Nhà thông minh" to "home", "Podcast" to "pod", "Trò chơi" to "game", "Update" to "up", "Internet Banking" to "bank", "Học tiếng Anh" to "en")
    private lateinit var c: ActivityController<LauncherActivity>
    private val a get() = c.get()

    private fun install(label: String, pkg: String) {
        val p = if ('.' in pkg) pkg else "vn.$pkg"
        val info = ActivityInfo().apply {
            packageName = p; name = "$p.Main"; nonLocalizedLabel = label
            applicationInfo = ApplicationInfo().apply { packageName = p; uid = 10100; nonLocalizedLabel = label; flags = ApplicationInfo.FLAG_INSTALLED }
        }
        val pm = shadowOf(app.packageManager)
        pm.installPackage(android.content.pm.PackageInfo().apply { packageName = p; applicationInfo = info.applicationInfo; activities = arrayOf(info) })
        val hue = (label.hashCode() and 0xffff) % 360f
        val bg = ColorDrawable(android.graphics.Color.HSVToColor(floatArrayOf(hue, .62f, .82f)))
        val fg = object : android.graphics.drawable.ColorDrawable(0) {
            override fun draw(cv: Canvas) {
                val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; textSize = bounds.width() * .3f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
                cv.drawText(label.take(1), bounds.exactCenterX(), bounds.exactCenterY() + t.textSize * .36f, t)
            }
        }
        pm.addActivityIcon(ComponentName(p, "$p.Main"), AdaptiveIconDrawable(bg, fg))
        val la = shadowOf(app.getSystemService(LauncherApps::class.java))
        la.addActivity(Process.myUserHandle(), launcherInfo(info))
    }

    private fun launcherInfo(i: ActivityInfo): LauncherActivityInfo {
        val inc = Class.forName("android.content.pm.IncrementalStatesInfo").getConstructor(Boolean::class.java, Float::class.java, Long::class.java).newInstance(false, 1f, 0L)
        val internal = Class.forName("android.content.pm.LauncherActivityInfoInternal").constructors.maxBy { it.parameterCount }
            .let { k -> k.newInstance(*k.parameterTypes.map { if (it == ActivityInfo::class.java) i else if (it == inc.javaClass) inc else Process.myUserHandle() }.toTypedArray()) }
        val k = LauncherActivityInfo::class.java.declaredConstructors.first { it.parameterCount == 2 && it.parameterTypes[1] == internal.javaClass }
        k.isAccessible = true
        return k.newInstance(app, internal) as LauncherActivityInfo
    }

    private fun settle(ms: Long = 1000) {
        repeat(3) {
            Exec.io.submit {}.get(20, TimeUnit.SECONDS)
            Exec.icons.submit {}.get(20, TimeUnit.SECONDS)
            Exec.icons.submit {}.get(20, TimeUnit.SECONDS)
            Thread.sleep(60)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms / 3))
            // Robolectric không tự vẽ khung hình nên cú trượt trang phải được đẩy tay
            LauncherActivity.current?.let { l -> all(l.window.decorView).filterIsInstance<Workspace>().forEach { it.computeScroll() } }
        }
    }

    @Before fun setup() {
        Prefs.init(app)
        for ((l, p) in names) install(l, p)
        Prefs.set("welcomed", true)
        Prefs.set("city", "Hà Nội")
        Prefs.set("weather", org.json.JSONObject().put("city", "Hà Nội").put("at", System.currentTimeMillis())
            .put("body", """{"current":{"temperature_2m":18.2,"weather_code":2,"is_day":1},"daily":{"temperature_2m_max":[21.4],"temperature_2m_min":[15.5]}}""").toString())
        Apps.reload()
        settle()
        for (k in names.map { it.second }.take(12)) Apps.all.find { it.pkg == k || it.pkg == "vn.$k" }?.let { repeat(3) { _ -> Usage.record(it.key) } }
    }

    private fun start() {
        c = Robolectric.buildActivity(LauncherActivity::class.java, Intent(Intent.ACTION_MAIN)).setup()
        settle()
    }

    private fun shot(name: String, v: View = a.window.decorView, wallpaper: Boolean = true) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        if (wallpaper) cv.drawPaint(Paint().apply {
            shader = LinearGradient(0f, 0f, v.width * .5f, v.height.toFloat(), intArrayOf(0xFF254A6B.toInt(), 0xFF5E8FA8.toInt(), 0xFFD9A877.toInt()), null, Shader.TileMode.CLAMP)
        })
        v.draw(cv)
        val f = File("build/anh/$name.png")
        f.parentFile!!.mkdirs()
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun all(v: View = a.window.decorView): Sequence<View> = sequence {
        yield(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(all(v.getChildAt(i)))
    }

    private inline fun <reified T : View> find(noinline test: (T) -> Boolean = { true }) = all().filterIsInstance<T>().last { (it.isShown || it is Drawer) && test(it) }
    private fun bubble(s: String) = find<BubbleView> { it.text.toString() == s && on(it) }
    private fun on(v: View) = pos(v).let { it[0] >= 0 && it[0] < a.root.width && it[1] >= 0 && it[1] < a.root.height }
    private fun pos(v: View) = IntArray(2).also(v::getLocationInWindow)
    private fun mid(v: View) = pos(v).let { (it[0] + v.width / 2f) to (it[1] + v.height / 2f) }

    private var t0 = 0L
    private fun touch(action: Int, x: Float, y: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) t0 = now
        val e = MotionEvent.obtain(t0, now, action, x, y, 0)
        a.window.decorView.dispatchTouchEvent(e)
        e.recycle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
    }

    private fun tap(v: View) { val (x, y) = mid(v); touch(0, x, y); touch(1, x, y); settle() }

    private fun swipe(x0: Float, y0: Float, x1: Float, y1: Float, steps: Int = 10) {
        touch(0, x0, y0)
        for (i in 1..steps) touch(2, x0 + (x1 - x0) * i / steps, y0 + (y1 - y0) * i / steps)
        touch(1, x1, y1)
        settle()
    }

    private fun hold(v: View) {
        val (x, y) = mid(v)
        touch(0, x, y)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
    }

    private fun drag(v: View, x1: Float, y1: Float) {
        val (x0, y0) = mid(v)
        hold(v)
        for (i in 1..12) touch(2, x0 + (x1 - x0) * i / 12, y0 + (y1 - y0) * i / 12)
        touch(1, x1, y1)
        settle()
    }

    private fun item(title: String) = a.store.items.find { it.title == title }

    @Test fun `màn hình chính, dock, ngăn ứng dụng, bảng tin`() {
        Prefs.set("dockExpand", true)
        Prefs.set("drawerStyle", "grid")
        start()
        shot("1-man-hinh-chinh")
        assertNotNull(item("Zalo"))
        val w = a.root.width.toFloat()
        val h = a.root.height.toFloat()
        val dock = find<Dock>()

        swipe(w / 2, h - 60, w / 2, h - 500)
        assertTrue(dock.expanded)
        shot("2-dock-mo")
        a.onBackPressedDispatcher.onBackPressed()
        settle()
        assertFalse(dock.expanded)

        swipe(w / 2, h * .45f, w / 2, h * .1f)
        val drawer = find<Drawer>()
        assertEquals(1f, drawer.progress)
        shot("3-ngan-ung-dung")
        find<android.widget.EditText>().setText("dien")
        settle()
        assertEquals(listOf("Điện thoại", "Ví điện tử"), all(drawer).filterIsInstance<BubbleView>().map { it.text.toString() }.toList())
        shot("4-tim-kiem")
        a.onBackPressedDispatcher.onBackPressed()
        settle()
        assertFalse(drawer.isOpen)

        Notebook.tasks += Notebook.Task("Mua quà Giáng sinh cho mẹ", false)
        Notebook.tasks += Notebook.Task("Đóng tiền điện", true)
        Notebook.notes += Notebook.Note("Mật khẩu wifi quán: hỏi chủ quán")
        swipe(w * .2f, h * .45f, w * .9f, h * .46f)
        a.onApps()
        settle()
        shot("5-bang-tin")
        assertTrue(all().filterIsInstance<TextView>().any { it.isShown && it.text.contains("âm lịch") })
        a.onBackPressedDispatcher.onBackPressed()
        settle()
    }

    @Test fun `kéo thả tạo thư mục, lấy ra, bỏ khỏi màn hình, dời sang trang mới`() {
        start()
        val n = a.store.items.size
        hold(bubble("Zalo"))
        settle()
        shot("6-menu")
        touch(1, 10f, 10f)
        a.onBackPressedDispatcher.onBackPressed()
        settle()

        val target = mid(bubble("Facebook"))
        drag(bubble("Zalo"), target.first, target.second)
        val folder = a.store.items.first { it.type == Type.FOLDER && it.children.size == 2 && it.title.isEmpty() }
        assertEquals(setOf("Zalo", "Facebook"), folder.children.map { it.title }.toSet())
        assertEquals(n - 1, a.store.items.size)

        tap(bubble("Thư mục"))
        shot("7-thu-muc")
        val w = a.root.width.toFloat()
        val h = a.root.height.toFloat()
        drag(bubble("Zalo"), w / 2, h * .42f)
        assertNotNull(item("Zalo"))
        assertNotNull("thư mục còn một mục phải tan", item("Facebook"))
        assertEquals(n, a.store.items.size)

        drag(bubble("Zalo"), w * .4f, 90f)
        assertEquals(null, item("Zalo"))

        // Giữ ở mép phải để sang trang trống
        val v = bubble("Facebook")
        val (x0, y0) = mid(v)
        hold(v)
        for (i in 1..10) touch(2, x0 + (w - 5 - x0) * i / 10, y0 + (h * .4f - y0) * i / 10)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1000))
        shot("8-dang-keo")
        touch(2, w / 2, h * .4f)
        touch(1, w / 2, h * .4f)
        settle()
        assertEquals(1, item("Facebook")!!.page)

        val again = LayoutStore(app).also { it.load() }
        assertEquals(a.store.encode(), again.encode())
    }

    @Test fun `vuốt rất nhanh, chỉ có một điểm chạm giữa chừng`() {
        Prefs.set("dockExpand", true)
        start()
        val w = a.root.width.toFloat()
        val h = a.root.height.toFloat()
        for (steps in 1..2) {
            swipe(w / 2, h * .5f, w / 2, h * .15f, steps)
            assertTrue("mở ngăn, $steps", find<Drawer>().isOpen)
            a.onBackPressedDispatcher.onBackPressed()
            settle()
            swipe(w * .1f, h * .5f, w * .9f, h * .5f, steps)
            assertEquals("sang bảng tin, $steps", 0, find<Workspace>().page)
            swipe(w * .9f, h * .97f, w * .1f, h * .97f, steps)
            assertEquals("về màn hình chính, $steps", 1, find<Workspace>().page)
            swipe(w / 2, h - 60, w / 2, h - 500, steps)
            assertTrue("mở dock, $steps", find<Dock>().expanded)
            swipe(w / 2, h - 300, w / 2, h - 20, steps)
            assertFalse("đóng dock, $steps", find<Dock>().expanded)
        }
    }

    @Test fun `thêm trang, sắp xếp, chọn trang chính, xóa trang`() {
        start()
        val ws = find<Workspace>()
        a.addPage()
        a.addPage()
        settle()
        assertEquals(3, a.store.pages)
        assertEquals(3, ws.page)
        shot("14-trang-moi")
        a.managePages()
        settle()
        shot("15-quan-ly-trang")
        tap(all().first { it.isShown && it.contentDescription == "Đặt trang 2 làm trang chính" })
        tap(all().first { it.isShown && it.contentDescription == "Xóa trang 3" })
        a.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(2, a.store.pages)
        assertEquals(1, a.store.home)
        c.recreate()
        settle()
        assertEquals("trang trống còn sau khi mở lại", 2, a.store.pages)
        assertEquals("mở ra ở trang chính", 2, find<Workspace>().page)
    }

    @Test fun `bố cục đang khóa thì hỏi mở khóa rồi thêm trang`() {
        Prefs.set("locked", true)
        start()
        a.addPage()
        settle()
        assertEquals("chưa mở khóa thì chưa thêm", 1, a.store.pages)
        org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView.let { d ->
            val found = ArrayList<View>()
            d.findViewsWithText(found, "Mở khóa", View.FIND_VIEWS_WITH_TEXT)
            found.last { (it as? TextView)?.text?.toString() == "Mở khóa" }.performClick()
        }
        settle()
        assertEquals(2, a.store.pages)
        assertFalse(Prefs.locked)
    }

    @Test fun `đổi biểu tượng và tên, chấm báo`() {
        Prefs.set("badges", "number")
        start()
        val zalo = item("Zalo")!!
        a.showOverlay(IconEditor(a, Palette(a), zalo))
        settle()
        val red = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFCC2244.toInt()) }
        find<IconEditor>().use(Custom.square(red, "tron"))
        find<android.widget.EditText> { it.text.toString() == "Zalo" }.setText("Nhắn tin")
        settle()
        shot("16-doi-bieu-tuong")
        tap(find<TextView> { it.text.toString() == "Lưu" })
        settle()
        Badges.set(mapOf("com.zing.zalo#0" to 3, "com.facebook.orca#0" to 120))
        settle()
        shot("17-icon-rieng-cham-bao")
        assertEquals("Nhắn tin", zalo.title)
        assertEquals("Nhắn tin, 3 thông báo", bubble("Nhắn tin").contentDescription)
        val px = IconCache.peek(zalo.key)!!
        assertEquals(0xFFCC2244.toInt(), px.getPixel(px.width / 2, px.height / 2))
        assertEquals("ngoài hình tròn phải trong suốt", 0, px.getPixel(2, 2))
        Badges.set(emptyMap())
        a.showOverlay(IconEditor(a, Palette(a), zalo))
        settle()
        tap(find<TextView> { it.text.toString() == "Về mặc định" })
        tap(find<TextView> { it.text.toString() == "Lưu" })
        settle()
        assertEquals("Zalo", zalo.title)
        assertFalse(Custom.touched(zalo.key))
    }

    @Test fun `đơn sắc, dock trong suốt, mọi hiệu ứng, cỡ lưới lớn nhất và nhỏ nhất`() {
        Prefs.set("iconStyle", "don_sac")
        Prefs.set("dockAlpha", 0)
        start()
        shot("18-don-sac")
        for (e in listOf("fade", "zoom", "cube")) {
            Prefs.set("effect", e)
            c.recreate()
            settle()
            val w = a.root.width.toFloat()
            touch(0, w * .1f, 900f)
            for (i in 1..5) touch(2, w * (.1f + i * .08f), 900f)
            shot("19-hieu-ung-$e")
            touch(1, w * .5f, 900f)
            settle()
        }
        val names = a.store.items.map { it.key + it.type }.sorted()
        for ((cl, r) in listOf(3 to 4, 7 to 9)) {
            Prefs.set("cols", cl); Prefs.set("rows", r); Prefs.set("dockCols", cl)
            c.recreate()
            settle()
            assertEquals(names, a.store.items.map { it.key + it.type }.sorted())
        }
        shot("20-luoi-7x9")
    }

    @Test fun `dock đơn giản, ứng dụng ở hàng hai của bản cũ không bị mất`() {
        Prefs.set("dockExpand", true)
        start()
        for ((i, n) in listOf("Zalo", "Facebook", "Messenger", "YouTube", "Bản đồ", "Shopee", "MoMo").withIndex()) item(n)!!.let { it.page = DOCK; it.x = i % 5; it.y = i / 5 }
        a.commit()
        val names = a.store.items.map { it.key + it.type }.sorted()
        assertTrue("có hàng hai", a.store.items.any { it.page == DOCK && it.y == 1 })
        Prefs.set("dockExpand", false)
        c.recreate()
        settle()
        shot("21-dock-don-gian")
        assertEquals(names, a.store.items.map { it.key + it.type }.sorted())
        assertTrue(a.store.items.none { it.page == DOCK && it.y > 0 })
        val w = a.root.width.toFloat()
        val h = a.root.height.toFloat()
        swipe(w / 2, h - 60, w / 2, h - 700)
        assertTrue("vuốt lên từ dock mở ngăn ứng dụng", find<Drawer>().isOpen)
    }

    @Test fun `tiện ích của Hiên, thêm từ cài đặt`() {
        Notebook.load()
        Notebook.tasks.clear()
        repeat(9) { Notebook.tasks += Notebook.Task("Việc số ${it + 1}", it == 1) }
        start()
        for (q in listOf("QUICK", "MONTH", "TASKS")) {
            c.pause().stop()
            LauncherActivity.request = q
            c.start().resume()
            settle()
        }
        assertEquals(setOf(Type.QUICK, Type.MONTH, Type.TASKS), a.store.items.map { it.type }.filter { it in setOf(Type.QUICK, Type.MONTH, Type.TASKS) }.toSet())
        assertNotNull(find<QuickTile>())
        shot("22-tien-ich")
        find<Workspace>().setPage(1, false)
        settle()
        shot("22-tien-ich-trang-1")
        find<Workspace>().setPage(find<Workspace>().childCount - 1, false)
        settle()
        val done = Notebook.tasks.count { it.done }
        tap(all().first { it.isShown && on(it) && it.contentDescription == "Đánh dấu đã xong: Việc số 1" })
        assertEquals(done + 1, Notebook.tasks.count { it.done })
        tap(all().last { it.isShown && it.contentDescription == "Tháng sau" && it.height > 0 })
        a.showOverlay(WidgetPicker(a, Palette(a)))
        settle()
        shot("23-chon-tien-ich")
        val again = LayoutStore(app).also { it.load() }
        assertEquals(a.store.encode(), again.encode())
    }

    @Test fun `cài đặt, mở từng trang và đổi tùy chọn`() {
        start()
        val s = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        settle()
        val v = s.get().window.decorView
        fun text(t: String) = all(v).filterIsInstance<TextView>().first { it.text.toString() == t }
        fun press(t: String) { var x: View = text(t); while (!x.isClickable) x = x.parent as View; x.performClick(); settle() }
        shot("30-cai-dat", v)
        for ((name, file) in listOf("Biểu tượng" to "31-bieu-tuong", "Lưới và trang" to "32-man-hinh", "Dock" to "33-dock", "Danh sách ứng dụng" to "34-ngan", "Cử chỉ và thông báo" to "35-cu-chi", "Sao lưu và thông tin" to "36-sao-luu")) {
            press(name)
            shot(file, v)
            when (name) {
                "Biểu tượng" -> { press("Tròn"); assertEquals("tron", Prefs.iconShape); press("Vuông bo"); assertEquals("bo", Prefs.iconShape) }
                "Lưới và trang" -> { press("Mờ dần"); assertEquals("fade", Prefs.effect) }
                "Dock" -> { press("Hai nấc"); assertTrue(Prefs.dockExpand); shot("33-dock-hai-nac", v); press("Có nền"); assertEquals(1, Prefs.dockRows); assertEquals(80, Prefs.dockAlpha); press("Đơn giản"); assertEquals(0, Prefs.dockAlpha) }
            }
            s.get().onBackPressedDispatcher.onBackPressed()
            settle()
        }
        val bars = all(v).filterIsInstance<android.widget.SeekBar>()
        assertEquals("trang đầu không có thanh trượt", 0, bars.count())
        press("Khóa bố cục")
        assertTrue(Prefs.locked)
        press("Khóa bố cục")
        press("Lịch tháng, có âm lịch")
        assertEquals("MONTH", LauncherActivity.request)
        LauncherActivity.request = null
    }

    /** Một view còn cờ chờ dàn trang sau khi mọi thứ đã yên thì mọi thay đổi bên trong nó về sau đều không hiện ra. */
    private fun stuck() = all().filter { it.isLayoutRequested && generateSequence(it) { v -> v.parent as? View }.none { v -> v.visibility == View.GONE } }
        .map { v -> generateSequence(v) { it.parent as? View }.take(4).joinToString("<") { it.javaClass.simpleName } }.toList()

    @Test fun `không view nào kẹt chờ dàn trang`() {
        start()
        val seen = LinkedHashMap<String, List<String>>()
        fun look(k: String) { settle(); seen[k] = stuck() }
        look("mở")
        a.addPage(); look("thêm trang")
        find<Workspace>().setPage(0, true); look("bảng tin")
        c.pause().stop(); LauncherActivity.request = "MONTH"; c.start().resume(); look("tiện ích")
        val w = a.root.width / 2f
        val h = a.root.height.toFloat()
        find<Workspace>().setPage(1, false)
        swipe(w, h * .45f, w, h * .1f); look("mở ngăn")
        a.onBackPressedDispatcher.onBackPressed(); look("đóng ngăn")
        a.managePages(); look("quản lý trang")
        a.onBackPressedDispatcher.onBackPressed(); look("đóng quản lý")
        // Dựng lại đúng tình trạng gặp trên máy: cờ chờ kẹt ở giữa cây, các view cha phía trên thì không
        for (v in listOf<View>(a.root, find<Workspace>(), find<Dock>().grid)) {
            v.forceLayout()
            (v.parent as? View)?.takeIf { v === a.root }?.forceLayout()
            a.addPage()
            look("nối lại ${v.javaClass.simpleName}")
            assertTrue(find<Workspace>().getChildAt(find<Workspace>().childCount - 1).width > 0)
        }
        println(seen.entries.joinToString("\n") { "KẸT ${it.key}: ${it.value.size} ${it.value.take(12)}" })
        assertTrue("$seen", seen.values.all { it.isEmpty() })
    }

    @Test fun `màu nhấn lấy từ hình nền luôn đọc rõ`() {
        for (c in listOf(0xFFF2B5D4, 0xFF254A6B, 0xFFFFE600, 0xFF00FF66, 0xFF808080, 0xFF000000, 0xFFFFFFFF, 0xFF7A1010)) {
            val a = Palette.seeded(listOf(c.toInt()))
            assertTrue("sáng ${java.lang.Long.toHexString(c)}", androidx.core.graphics.ColorUtils.calculateContrast(a.light, -1) >= 4.5)
            assertTrue("tối ${java.lang.Long.toHexString(c)}", androidx.core.graphics.ColorUtils.calculateContrast(a.dark, 0xFF1D232B.toInt()) >= 4.5)
        }
    }

    /** Chữ thường cần 4,5:1 trên mọi nền mà nó nằm lên, ở mọi màu nhấn, cả sáng lẫn tối. */
    @Test fun `mọi cặp màu chữ và nền đều đủ tương phản`() {
        val bad = mutableListOf<String>()
        fun over(c: Int, back: Int) = androidx.core.graphics.ColorUtils.compositeColors(c, back)
        fun check(what: String, ink: Int, back: Int, least: Double = 4.5) {
            val r = androidx.core.graphics.ColorUtils.calculateContrast(over(ink, back), back)
            if (r < least) bad += "$what %.2f".format(r)
        }
        for (theme in listOf("light", "dark")) for (accent in 0..Palette.AUTO) {
            Prefs.set("theme", theme)
            Prefs.set("accent", accent)
            val p = Palette(app)
            val at = "$theme $accent"
            for ((n, back) in listOf("nền" to p.ground, "thẻ" to p.card, "ô" to p.field)) {
                check("$at chữ/$n", p.text, back, 7.0)
                check("$at chữ mờ/$n", p.dim, back)
                check("$at nhấn/$n", p.accent, back)
                check("$at đỏ/$n", p.red, back)
            }
            check("$at nút chính", p.onAccent, p.accent)
            check("$at nút xóa", p.onAlarm, p.alarm)
            for (t in Palette.Tone.entries) p.tone(t).let { (b, i) -> check("$at huy hiệu $t", i, b, 7.0) }
            // Kính trên hình nền tối vừa phải: chỗ sáng nhất mà chữ trắng còn phải đọc được
            val g = Palette(app, onWall = true)
            val wall = if (g.dark) 0xFFB8B8B8.toInt() else 0xFFE0E0E0.toInt()
            check("$at kính", g.text, over(g.card, wall))
            check("$at kính mờ", g.dim, over(g.card, wall))
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test @Config(qualifiers = "vi-w320dp-h568dp-hdpi") fun `máy nhỏ, chữ hệ thống lớn`() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        start()
        shot("90-nho-man-hinh")
        a.showOverlay(HomePanel(a, Palette(a))); settle(); shot("91-nho-nhan-giu")
        a.closeOverlay(all().filterIsInstance<HomePanel>().last()); settle()
        a.showOverlay(Welcome(a, Palette(a))); settle(); shot("92-nho-loi-chao")
        a.closeOverlay(all().filterIsInstance<Welcome>().last()); settle()
        a.openWeather(); settle(); shot("93-nho-thoi-tiet")
        a.onBackPressedDispatcher.onBackPressed(); settle()
        val w = a.root.width / 2f
        val h = a.root.height.toFloat()
        swipe(w, h * .45f, w, h * .1f)
        shot("94-nho-danh-sach")
        val s = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        settle()
        val v = s.get().window.decorView
        shot("95-nho-cai-dat", v)
        SettingsActivity.want = "history"
        val s2 = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        settle()
        val v2 = s2.get().window.decorView
        shot("96-nho-lich-su", v2)
        // Mọi thứ bấm được phải cao ít nhất 44dp
        val low = all(v2).filter { it.isShown && it.isClickable && it.height in 1 until a.dp(44) }.map { it.javaClass.simpleName + it.height }.toList()
        assertTrue("$low", low.isEmpty())
        var x: View = all(v2).filterIsInstance<TextView>().first { it.text.toString() == "Xóa toàn bộ lịch sử" }
        while (!x.isClickable) x = x.parent as View
        x.performClick()
        settle()
        val d = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        shot("97-hop-xoa", d.window!!.decorView)
        s.pause().stop().destroy()
        s2.pause().stop().destroy()
    }

    @Test fun `rê thanh chữ cái thì hiện chữ lớn, hàng mở gần đây nằm trong thẻ`() {
        Prefs.set("drawerRecent", true)
        start()
        val w = a.root.width / 2f
        val h = a.root.height.toFloat()
        swipe(w, h * .45f, w, h * .1f)
        shot("98-mo-gan-day")
        assertTrue(all(find<Drawer>()).filterIsInstance<TextView>().any { it.text.toString() == "Mở gần đây" })
        val bar = find<LetterBar>()
        val (x, y) = mid(bar)
        touch(0, x, y)
        assertTrue(bar.held)
        shot("99-re-chu-cai")
        touch(1, x, y)
        assertFalse(bar.held)
        // Hàng trên cùng gần khuất hết thì thanh chữ sáng theo hàng kế
        val list = all(find<Drawer>()).filterIsInstance<androidx.recyclerview.widget.RecyclerView>().first()
        val row = (0 until list.childCount).map(list::getChildAt).first { it is LetterRow && it.bottom > a.dp(24) }
        list.scrollBy(0, row.bottom - a.dp(10))
        settle()
        val shown = (0 until list.childCount).map(list::getChildAt).first { it is LetterRow && it.top > 0 }
        val mark = all(shown).filterIsInstance<TextView>().first().text.toString()
        assertTrue(mark, mark.isNotEmpty())
        assertEquals(mark, bar.current)
    }

    @Test fun `lưới sáu cột, tên dài xuống dòng để phân biệt được`() {
        Prefs.set("theme", "dark")
        Prefs.set("drawerStyle", "grid")
        Prefs.set("drawerCols", 6)
        start()
        val w = a.root.width / 2f
        val h = a.root.height.toFloat()
        swipe(w, h * .45f, w, h * .1f)
        shot("100-luoi-6-cot")
        val cells = all(find<Drawer>()).filterIsInstance<BubbleView>().filter { it.isShown }.toList()
        val tall = cells.first { it.text == "Học tiếng Anh" }
        val low = cells.first { it.text == "Zalo" } // cùng hàng thì cao bằng nhau, nên lấy hàng không có tên dài
        assertTrue("${tall.height} ${low.height}", tall.height > low.height)
    }

    @Test fun `mở ngăn ứng dụng không dựng lại danh sách khi chưa có gì đổi`() {
        start()
        val w = a.root.width / 2f
        val h = a.root.height.toFloat()
        val list = find<Drawer>().let { all(it).filterIsInstance<androidx.recyclerview.widget.RecyclerView>().first() }
        var rebuilt = 0
        list.adapter!!.registerAdapterDataObserver(object : androidx.recyclerview.widget.RecyclerView.AdapterDataObserver() { override fun onChanged() { rebuilt++ } })
        repeat(2) {
            swipe(w, h * .45f, w, h * .1f)
            assertTrue(find<Drawer>().isOpen)
            a.onBackPressedDispatcher.onBackPressed()
            settle()
        }
        assertEquals(0, rebuilt)
        assertEquals("trượt xong phải trả lại bộ nhớ đồ họa", View.LAYER_TYPE_NONE, find<Drawer>().layerType)
        assertEquals(View.LAYER_TYPE_NONE, find<Workspace>().layerType)
    }

    @Test fun `kéo từ ngăn ứng dụng ra màn hình`() {
        Prefs.set("drawerStyle", "grid")
        start()
        val w = a.root.width.toFloat()
        val h = a.root.height.toFloat()
        swipe(w / 2, h * .45f, w / 2, h * .1f)
        val n = a.store.items.size
        val icon = all(find<Drawer>()).filterIsInstance<BubbleView>().first { it.text == "Báo Mới" }
        drag(icon, w / 2, h * .42f)
        assertEquals(n + 1, a.store.items.size)
        assertEquals(0, item("Báo Mới")!!.page)
        assertFalse(find<Workspace>().alpha < 1f)
    }

    private fun row(t: String) = all(find<Drawer>()).filterIsInstance<TextView>().first { it.isShown && it.text.toString() == t }.let { v -> generateSequence<View>(v) { it.parent as View }.first { it.isClickable } }

    @Test fun `ngăn dạng danh sách theo chữ cái, kéo một ứng dụng ra màn hình`() {
        start()
        val w = a.root.width.toFloat()
        val h = a.root.height.toFloat()
        swipe(w / 2, h * .45f, w / 2, h * .1f)
        shot("40-danh-sach")
        fun cells() = all(find<Drawer>()).filterIsInstance<BubbleView>().filter { it.isShown }.toList()
        val names = cells().map { it.text }
        assertTrue("$names", names.size > 12)
        assertEquals(Apps.visible().map { it.label }.take(names.size), names)
        val n = a.store.items.size
        // Mỗi hàng chỉ có ứng dụng cùng chữ cái đầu, chữ cái ghi ở lề
        for ((_, same) in cells().groupBy { it.parent }) {
            val letters = same.map { c -> Apps.all.first { it.label == c.text }.letter }.toSet()
            assertEquals("${same.map { it.text }}", 1, letters.size)
        }
        drag(cells().first { it.text == "Báo Mới" }, w / 2, h * .42f)
        assertEquals(n + 1, a.store.items.size)
    }

    @Test fun `việc và ghi chú nằm ở trang bên trái`() {
        val now = System.currentTimeMillis()
        Notebook.load()
        Notebook.notes.clear()
        Notebook.tasks.clear()
        Notebook.tasks += Notebook.Task("Nộp báo cáo tuần", at = now - 3_600_000)
        Notebook.tasks += Notebook.Task("Cúng rằm", at = now + 5 * 86_400_000L, repeat = Repeat.LUNAR_MONTH)
        Notebook.tasks += Notebook.Task("Mua quà Giáng sinh cho mẹ")
        Notebook.tasks += Notebook.Task("Đóng tiền điện", true)
        Notebook.notes += Notebook.Note("Đi chợ\nRau muống, trứng, cá hồi\nNước mắm\nGiấy bếp", true, 1)
        Notebook.notes += Notebook.Note("Biển số xe Grab\n59X1 234.56", color = 3)
        Notebook.notes += Notebook.Note("Ý tưởng quà Tết cho cả nhà")
        start()
        val w = a.root.width.toFloat()
        val h = a.root.height.toFloat()
        a.openBook("tasks")
        settle()
        assertEquals(0, find<Workspace>().page)
        shot("41-trang-ben-trai")
        fun card(t: String) = all(find<Feed>()).filterIsInstance<TextView>().first { it.isShown && it.text.toString() == t }.let { v -> generateSequence<View>(v) { it.parent as View }.first { it.isClickable } }
        fun dialog() = org.robolectric.shadows.ShadowDialog.getLatestDialog() as android.app.AlertDialog
        card("Thêm việc, ví dụ: họp 15h mai").performClick()
        settle()
        all(dialog().window!!.decorView).filterIsInstance<android.widget.EditText>().first().setText("Họp nhóm 15h mai")
        dialog().getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        settle()
        assertTrue(Notebook.tasks.any { it.text == "Họp nhóm" && it.at > now })
        assertTrue(card("Họp nhóm").isShown)
        val alarms = shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms
        assertEquals("chỉ một chuông", 1, alarms.size)
        card("Viết ghi chú").performClick()
        settle()
        val e = find<android.widget.EditText> { it.hint.toString().startsWith("Dòng đầu") }
        e.setText("Wifi nhà\nabc")
        shot("44-soan-ghi-chu")
        a.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals("Wifi nhà", Notebook.notes.first().title)
        a.openBook("notes")
        settle()
        shot("43-ghi-chu")
        a.onBackPressedDispatcher.onBackPressed()
        settle()

        // Danh sách ứng dụng chỉ còn ứng dụng, tìm việc ở đây không ra nữa
        swipe(w / 2, h * .45f, w / 2, h * .1f)
        assertTrue(all(find<Drawer>()).filterIsInstance<TextView>().none { it.isShown && (it.text.contains("Nhắc việc") || it.text.contains("Ghi chú")) })
        val search = all(find<Drawer>()).filterIsInstance<android.widget.EditText>().first()
        search.setText("nhom")
        settle()
        assertTrue(all(find<Drawer>()).filterIsInstance<TextView>().none { it.isShown && it.text.toString() == "Họp nhóm" })
        search.setText("1.500.000*8%")
        settle()
        assertTrue(row("1.500.000*8% = 120.000").isShown)
        a.editTask(Notebook.tasks.first { it.text == "Cúng rằm" })
        settle()
        shot("46-sua-viec", org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView)
        org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss()
        a.addBuiltin(Builtin.NOTES)
        a.onBackPressedDispatcher.onBackPressed()
        settle()
        shot("47-tien-ich-ghi-chu")
    }

    @Test fun `tới giờ thì báo, nhắc lại và đánh dấu xong từ thông báo`() {
        Notebook.load()
        Notebook.tasks.clear()
        val now = System.currentTimeMillis()
        val once = Notebook.Task("Uống thuốc", at = now - 1000)
        val daily = Notebook.Task("Tưới cây", at = now - 1000, repeat = Repeat.DAY)
        Notebook.tasks += once
        Notebook.tasks += daily
        val nm = shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        Reminders.handle("ring", 0, now)
        assertEquals(2, nm.size())
        assertTrue(daily.at > now)
        nm.getNotification(once.id).let { assertEquals("Uống thuốc", it.extras.getString("android.title")); assertEquals(2, it.actions.size) }
        Reminders.handle("ring", 0, now)
        assertEquals("không báo trùng", 2, nm.size())
        Reminders.handle("snooze", once.id, now)
        assertEquals(1, nm.size())
        assertEquals(now + 600_000, once.ring)
        Reminders.handle("ring", 0, now + 600_000)
        assertEquals(2, nm.size())
        Reminders.handle("done", once.id, now)
        Reminders.handle("done", daily.id, now)
        assertTrue(once.done)
        assertFalse("việc lặp chờ lần sau", daily.done)
        assertEquals(0, nm.size())
        // Đọc lại từ đĩa vẫn đủ
        val s = Notebook.encode()
        Notebook.decode(s)
        assertEquals(s, Notebook.encode())
        assertEquals(Repeat.DAY, Notebook.tasks[1].repeat)
        Notebook.decode("""{"tasks":[{"t":"Cũ","d":false}],"notes":["Ghi chú bản cũ"]}""")
        assertEquals("Ghi chú bản cũ", Notebook.notes[0].text)
        assertEquals(0, Notebook.tasks[0].at)
    }

    @Test fun `thời tiết, đếm ngược, danh sách đánh dấu, hình nền mỗi ngày`() {
        val hours = (0 until 30).joinToString { "\"2026-12-${24 + it / 24}T%02d:00\"".format(it % 24) }
        val temps = (0 until 30).joinToString { "${18 + (6 * Math.sin((it - 8) / 24.0 * 6.28)).toInt()}" }
        Prefs.set("weather", org.json.JSONObject().put("city", "Hà Nội").put("at", System.currentTimeMillis()).put("body",
            """{"current":{"time":"2026-12-24T06:30","temperature_2m":18.2,"weather_code":2,"is_day":1,"apparent_temperature":17,"relative_humidity_2m":78,"wind_speed_10m":11},
            "hourly":{"time":[$hours],"temperature_2m":[$temps],"weather_code":[${(0 until 30).joinToString { if (it in 12..16) "61" else if (it > 20) "0" else "2" }}],"precipitation_probability":[${(0 until 30).joinToString { if (it in 12..16) "65" else "5" }}],"is_day":[${(0 until 30).joinToString { if (it % 24 in 6..17) "1" else "0" }}]},
            "daily":{"weather_code":[61,2,0,3,95,63,1],"temperature_2m_max":[24,22,23,21,19,18,20],"temperature_2m_min":[15,14,13,15,14,12,11],"precipitation_probability_max":[65,10,0,20,80,75,5]}}""").toString())
        Weather::class.java.getDeclaredField("forCity").apply { isAccessible = true; set(null, "") }
        start()
        assertEquals(7, Weather.now!!.days.size)
        a.openWeather()
        settle()
        shot("50-thoi-tiet")
        assertTrue(all().filterIsInstance<TextView>().any { it.text.toString() == "Mưa từ khoảng 12 giờ, nhớ mang ô." })
        a.onBackPressedDispatcher.onBackPressed()
        settle()

        a.addBuiltin(Builtin.COUNT)
        settle()
        val d = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        val tet = all(d.window!!.decorView).filterIsInstance<TextView>().first { it.text.toString() == "Tết Nguyên đán" }
        (tet.parent as View).performClick()
        settle()
        assertEquals("am:1-1", a.store.items.first { it.type == Type.COUNT }.key)
        shot("51-dem-nguoc")

        val n = Notebook.Note("Đi chợ")
        a.editNote(n)
        settle()
        val e = find<android.widget.EditText> { it.hint?.toString()?.startsWith("Dòng đầu") == true }
        e.setSelection(e.length())
        e.append("\n")
        all().last { it.isShown && it.contentDescription == "Danh sách đánh dấu" }.performClick()
        e.append("Trứng")
        e.append("\n")
        e.append("Rau muống")
        assertEquals("Đi chợ\n☐ Trứng\n☐ Rau muống", e.text.toString())
        settle()
        val at = pos(e)
        val y = at[1] + e.totalPaddingTop + e.layout.getLineTop(1) + e.lineHeight / 2f
        touch(0, at[0] + e.totalPaddingLeft + 20f, y)
        touch(1, at[0] + e.totalPaddingLeft + 20f, y)
        settle()
        assertEquals("Đi chợ\n☑ Trứng\n☐ Rau muống", e.text.toString())
        shot("52-danh-sach-danh-dau")
        e.append("\n")
        e.append("\n")
        assertEquals("xuống dòng ở ô trống thì hết danh sách", "Đi chợ\n☑ Trứng\n☐ Rau muống\n", e.text.toString())
        a.onBackPressedDispatcher.onBackPressed()
        settle()
        assertTrue(n in Notebook.notes)

        // Hình nền: ảnh ngang cũng được cắt đúng khổ màn hình
        val f = File(app.cacheDir, "a.png")
        f.outputStream().use { o -> Bitmap.createBitmap(900, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }.compress(Bitmap.CompressFormat.PNG, 90, o) }
        assertEquals(1, DailyWall.add(listOf(android.net.Uri.fromFile(f), android.net.Uri.fromFile(File(app.cacheDir, "khong-co")))))
        val w = android.graphics.BitmapFactory.decodeFile(DailyWall.photos()[0].path)
        assertTrue("${w.width}x${w.height}", w.height > w.width)
        assertTrue("phủ kín, không viền đen", android.graphics.Color.red(w.getPixel(2, 2)) in 40..62)
        val s = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        settle()
        val v = s.get().window.decorView
        var x: View = all(v).filterIsInstance<TextView>().first { it.text.toString() == "Hình nền" }
        while (!x.isClickable) x = x.parent as View
        x.performClick()
        settle()
        shot("53-hinh-nen", v)
        // Chọn hai ảnh một lúc trong trình chọn tệp
        x = all(v).filterIsInstance<TextView>().first { it.text.toString() == "Thêm ảnh" }
        while (!x.isClickable) x = x.parent as View
        x.performClick()
        val sh = org.robolectric.Shadows.shadowOf(s.get())
        val pick = sh.nextStartedActivityForResult.intent
        assertTrue(pick.getBooleanExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, false))
        val clip = android.content.ClipData.newRawUri("", android.net.Uri.fromFile(f))
        clip.addItem(android.content.ClipData.Item(android.net.Uri.fromFile(f)))
        sh.receiveResult(pick, android.app.Activity.RESULT_OK, android.content.Intent().apply { clipData = clip })
        for (i in 1..50) { if (DailyWall.photos().size == 3) break; Thread.sleep(50); settle() }
        assertEquals(3, DailyWall.photos().size)
        DailyWall.clear()
    }

    @Test fun `tinh chỉnh nội dung, kiểu dựng sẵn, danh sách ứng dụng, trang bên trái`() {
        start()
        val apps = a.store.items.flatMap { it.children + it }.filter { it.type == Type.APP }.map { it.key }.sorted()
        SettingsActivity.want = "content"
        val s = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        settle()
        val v = s.get().window.decorView
        fun press(t: String) {
            var x: View = all(v).first { it is TextView && it.text.toString() == t || it.contentDescription == t && it.isClickable }
            while (!x.isClickable) x = x.parent as View
            x.performClick()
            settle()
        }
        fun has(t: Type) = a.store.items.any { it.type == t }
        shot("60-noi-dung", v)
        press("Thanh tìm kiếm")
        assertFalse(has(Type.SEARCH))
        press("Truy cập nhanh")
        assertTrue(has(Type.QUICK))
        shot("61-noi-dung-sau", v)
        for (l in Look.ALL) {
            press(l.name)
            (org.robolectric.shadows.ShadowDialog.getLatestDialog() as android.app.AlertDialog).getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
            settle()
            assertEquals(l.name, Look.ALL.indexOf(l), Look.current(a.store.items))
            assertEquals("không mất ứng dụng", apps, a.store.items.flatMap { it.children + it }.filter { it.type == Type.APP }.map { it.key }.sorted())
            for (i in a.store.items.filter { it.page >= 0 }) assertTrue(l.name, Grid.free(a.store.items, i.page, i.x, i.y, i.w, i.h, Prefs.cols, Prefs.rows, i))
            shot("62-kieu-${Look.ALL.indexOf(l)}", v)
        }
        val many = Look.current(a.store.items)
        press("Quay lại như trước khi đổi kiểu")
        assertEquals("về kiểu trước đó", many - 1, Look.current(a.store.items))
        assertFalse(Look.canUndo)

        SettingsActivity.want = "drawer"
        s.pause().resume()
        settle()
        shot("63-danh-sach-abc", v)
        press("Mỗi dòng một ứng dụng")
        assertEquals("list", Prefs.drawerStyle)
        shot("64-danh-sach-dong", v)
        press("Hay dùng lên trước")
        press("Lưới liền")
        shot("65-danh-sach-luoi", v)

        SettingsActivity.want = "feed"
        s.pause().resume()
        settle()
        press("Đưa Lịch lên")
        press("Ghi chú")
        assertEquals("tasks,-notes,events,often,usage", Prefs.feedCards)
        shot("66-trang-ben-trai", v)
        s.pause().stop().destroy()
    }

    @Test fun `mọi kiểu đồng hồ và danh sách ngoài màn hình chính`() {
        Notebook.load()
        for ((i, st) in listOf("abc", "list", "grid").withIndex()) {
            Prefs.set("clockStyle", i)
            Prefs.set("drawerStyle", st)
            Prefs.set("clockLunar", i != 1)
            Prefs.set("drawerIcon", 130)
            Prefs.set("drawerText", 16)
            start()
            shot("67-dong-ho-$i")
            val w = a.root.width.toFloat()
            val h = a.root.height.toFloat()
            swipe(w / 2, h * .45f, w / 2, h * .1f)
            assertEquals(1f, find<Drawer>().progress)
            shot("68-danh-sach-$st")
            swipe(w / 2, h * .3f, w / 2, h * .9f)
            assertFalse(find<Drawer>().isOpen)
        }
        onEmptyPress()
        shot("69-nhan-giu")
    }

    private fun message(pkg: String, id: Int, build: android.app.Notification.Builder.() -> Unit) = android.service.notification.StatusBarNotification(pkg, pkg, id, null, 10100, 1, 0,
        android.app.Notification.Builder(app, "tin").setSmallIcon(R.drawable.ic_sms).setCategory("msg").apply(build).build(), Process.myUserHandle(), System.currentTimeMillis())

    private fun talk(who: String, vararg say: String, reply: android.app.PendingIntent? = null) = message("com.zing.zalo", who.hashCode()) {
        val t = System.currentTimeMillis()
        val st = android.app.Notification.MessagingStyle(android.app.Person.Builder().setName("Tôi").build())
        say.forEachIndexed { i, s -> st.addMessage(s, t + i, android.app.Person.Builder().setName(who).build()) }
        setStyle(st)
        if (reply != null) addAction(android.app.Notification.Action.Builder(null, "Trả lời", reply).addRemoteInput(android.app.RemoteInput.Builder("cau").setLabel("Trả lời").build()).build())
    }

    @Test fun `bong bóng chat hiện trong Hiên, đọc, trả lời, bỏ`() {
        Bubbles.posted(talk("Mẹ", "Đang tắt thì không đọc"))
        assertTrue(Bubbles.chats.isEmpty())
        Prefs.set("bubble", "home")
        start()
        assertEquals(null, Bubbles.shown)
        val back = android.app.PendingIntent.getBroadcast(app, 1, Intent("tra.loi").setPackage(app.packageName), android.app.PendingIntent.FLAG_MUTABLE)
        Bubbles.posted(talk("Mẹ", "Tối nay về ăn cơm không con?", reply = back))
        settle(300)
        shot("70-bong-bong")
        assertEquals("Bong bóng chat Mẹ, 1 tin chưa đọc", Bubbles.shown!!.contentDescription)
        // Thông báo làm mới mà không có tin mới thì không đếm thêm
        Bubbles.posted(talk("Nhóm lớp", "Mai nghỉ nhé", "Nhớ làm bài"))
        Bubbles.posted(message("com.facebook.orca", 5) { setContentTitle("Lan (2 tin nhắn)"); setContentText("Đi cà phê không?") })
        Bubbles.posted(message("com.facebook.orca", 5) { setContentTitle("Lan (2 tin nhắn)"); setContentText("Đi cà phê không?") })
        Bubbles.posted(message("com.facebook.orca", 6) { setContentTitle("Cuộc gọi"); setContentText("Đang gọi"); setCategory("call") })
        Bubbles.posted(message("com.shopee.vn", 7) { setContentTitle("Giảm giá"); setContentText("Mua ngay"); setCategory("promo") })
        settle(300)
        assertEquals(listOf("Lan", "Nhóm lớp", "Mẹ"), Bubbles.chats.map { it.title })
        assertEquals(1, Bubbles.chats[0].unread)

        // Chạm bong bóng thì mở bảng
        tap(Bubbles.shown!!)
        val i = shadowOf(app).nextStartedActivity
        assertEquals("com.hien.launcher.BubbleActivity", i.component!!.className)
        val me = Bubbles.chats[2]
        val s = Robolectric.buildActivity(BubbleActivity::class.java, i.putExtra("chat", me.id)).setup()
        settle(300)
        val v = s.get().window.decorView
        assertEquals("mở bảng thì bong bóng nhường chỗ", null, Bubbles.shown)
        assertEquals(0, me.unread)
        all(v).filterIsInstance<android.widget.EditText>().first().setText("Con về lúc 7 giờ")
        all(v).first { it.contentDescription == "Gửi" }.performClick()
        settle(300)
        shot("71-bang-tro-chuyen", v)
        val sent = shadowOf(app).broadcastIntents.last { it.action == "tra.loi" }
        assertEquals("Con về lúc 7 giờ", android.app.RemoteInput.getResultsFromIntent(sent).getCharSequence("cau").toString())
        assertTrue(me.lines.last().mine)
        Bubbles.posted(talk("Mẹ", "Ừ, mẹ đợi", reply = back))
        settle(300)
        assertEquals("đang xem thì không tính là chưa đọc", 0, me.unread)
        assertTrue(all(v).filterIsInstance<TextView>().any { it.text.toString() == "Ừ, mẹ đợi" })
        s.pause().stop()
        settle(300)
        assertNotNull(Bubbles.shown)

        // Đọc trong ứng dụng gốc thì bong bóng của cuộc đó mất
        Bubbles.removed(Bubbles.chats.first { it.title == "Lan" }.note)
        settle(3000)
        assertEquals(2, Bubbles.chats.size)

        // Kéo sang trái thì đậu ở mép trái, kéo vào dấu X thì bỏ hết
        val h = Bubbles.shown!!
        val (x, y) = mid(h)
        swipe(x, y, 200f, y + 300)
        settle()
        assertFalse(Prefs.bubbleRight)
        assertTrue(pos(h)[0] < 20)
        shot("72-bong-bong-trai")
        val (x2, y2) = mid(h)
        swipe(x2, y2, a.root.width / 2f, a.root.height - a.dp(64).toFloat())
        settle()
        assertEquals(0, Bubbles.chats.size)
        assertEquals(null, Bubbles.shown)
        Bubbles.posted(talk("Mẹ", "Tin mới sau khi bỏ"))
        assertEquals(1, Bubbles.chats.size)
        Bubbles.clear()
    }

    private fun past(q: String = "", pkg: String? = null): List<Past.Entry> {
        var got: List<Past.Entry>? = null
        Past.load(q, pkg, null, 500) { got = it }
        settle(300)
        return got!!
    }

    @Test fun `lịch sử thông báo lưu, tìm, lọc, che mã, xóa`() {
        Past.posted(talk("Mẹ", "Đang tắt thì không lưu"))
        assertTrue(past().isEmpty())
        Prefs.set("history", true)
        val chat = talk("Mẹ", "Tối nay về ăn cơm không con?", "Nhớ mua rau nhé")
        Past.posted(chat)
        Past.posted(chat) // đăng lại y nguyên thì không lưu thêm
        assertEquals(listOf("Nhớ mua rau nhé", "Tối nay về ăn cơm không con?"), past().map { it.text })
        val deal = { n: Int -> message("com.shopee.vn", 7) { setContentTitle("Giảm giá"); setContentText("Mua ngay, đợt $n") } }
        Past.posted(deal(1)); Past.posted(deal(1)); Past.posted(deal(2))
        assertEquals(2, past(pkg = "com.shopee.vn").size)
        Past.posted(message("vn.bank", 8) { setContentTitle("Ngân hàng"); setContentText("Mã OTP của bạn là 482913, giao dịch 1,500,000 VND. Không đưa mã cho ai.") })
        assertEquals("Mã OTP của bạn là ••••, giao dịch 1,500,000 VND. Không đưa mã cho ai.", past("ngan hang").single().text)
        Past.posted(message("com.google.android.gm", 9) { setContentTitle("Đang tải"); setContentText("40%"); setProgress(100, 40, false) })
        Past.posted(message("com.google.android.gm", 10) { setContentTitle("Đang phát"); setContentText("nhạc"); setOngoing(true) })
        Prefs.set("historyOff", setOf("vn.news"))
        Past.posted(message("vn.news", 11) { setContentTitle("Tin nóng"); setContentText("Không lưu") })
        assertEquals(5, past().size)
        assertEquals("tìm không dấu, nhiều từ, không cần đúng thứ tự", 1, past("rau mua").size)
        Past.posted(message("com.google.android.gm", 12) { setStyle(android.app.Notification.BigTextStyle().bigText("Chào bạn, báo cáo tháng 12 đã xong. Bạn xem giúp phần chi phí ở trang 4 rồi phản hồi trước chiều thứ Sáu nhé. Cảm ơn bạn nhiều, có gì gọi cho mình.")); setContentTitle("Hoàng Anh"); setContentText("Chào bạn") })

        val h = Robolectric.buildActivity(HistoryActivity::class.java).setup()
        settle()
        val v = h.get().window.decorView
        shot("80-lich-su", v, false)
        val seen = { all(v).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList() }
        assertTrue(seen().contains("Hôm nay") && seen().contains("Hoàng Anh"))
        all(v).filterIsInstance<android.widget.EditText>().first().setText("an com")
        settle()
        assertTrue(seen().contains("Tối nay về ăn cơm không con?") && !seen().contains("Hoàng Anh"))
        h.get().onBackPressedDispatcher.onBackPressed() // bỏ tìm trước, chưa đóng
        settle()
        assertFalse(h.get().isFinishing)
        assertTrue(seen().contains("Hoàng Anh"))

        // Xóa một tin rồi thông báo gốc báo lại thì không hiện trở lại
        Past.delete(past("rau").single())
        Past.posted(chat)
        assertTrue(past("rau").isEmpty())
        Past.deleteApp("com.shopee.vn")
        assertTrue(past(pkg = "com.shopee.vn").isEmpty())
        Past.clear()
        Past.posted(chat)
        assertTrue(past().isEmpty())
        settle()
        assertTrue("chưa có quyền thì nói rõ", seen().contains("Chưa đọc được thông báo"))
        android.provider.Settings.Secure.putString(app.contentResolver, "enabled_notification_listeners", "${app.packageName}/com.hien.launcher.BadgeService")
        h.pause().stop().start().resume()
        settle()
        assertTrue(seen().contains("Chưa có thông báo nào"))
        shot("81-lich-su-trong", v, false)
        h.pause().stop().destroy()

        Prefs.set("theme", "dark")
        Past.posted(message("com.shopee.vn", 70) { setContentTitle("Đơn hàng"); setContentText("Shipper đang tới") })
        settle()
        val dark = Robolectric.buildActivity(HistoryActivity::class.java).setup()
        settle()
        shot("82-lich-su-toi", dark.get().window.decorView, false)
        dark.pause().stop().destroy()
        Prefs.set("theme", "light")
        SettingsActivity.want = "history"
        val s = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        settle()
        shot("83-cai-dat-lich-su", s.get().window.decorView)
        s.pause().stop().destroy()
    }

    @Test fun `lịch sử thông báo cũ quá hạn thì bị xóa, danh sách dài nạp dần`() {
        Prefs.set("history", true)
        val now = System.currentTimeMillis()
        for (i in 0 until 230) Past.posted(message("vn.news", 1000 + i) { setContentTitle("Tin $i"); setContentText("Nội dung $i") })
        assertEquals(230, past().size)
        val me = android.app.Person.Builder().setName("Tôi").build()
        Past.posted(message("com.zing.zalo", 3) { setStyle(android.app.Notification.MessagingStyle(me).addMessage("Tin cũ", now - 20 * 86_400_000L, android.app.Person.Builder().setName("Lan").build())) })
        assertEquals(1, past("tin cu").size)
        Prefs.set("historyDays", 7)
        Past.trim()
        assertEquals(0, past("tin cu").size)
        val h = Robolectric.buildActivity(HistoryActivity::class.java).setup()
        settle()
        val list = all(h.get().window.decorView).filterIsInstance<androidx.recyclerview.widget.RecyclerView>().single()
        assertEquals(101, list.adapter!!.itemCount)
        repeat(3) { list.scrollToPosition(list.adapter!!.itemCount - 1); settle(300); list.scrollBy(0, 1); list.scrollBy(0, -3); settle(300) }
        assertEquals(231, list.adapter!!.itemCount)
        h.pause().stop().destroy()
    }

    @Test fun `bong bóng nổi tự ẩn khi mở ứng dụng ngân hàng`() {
        Prefs.set("bubble", "all")
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        start()
        Bubbles.posted(talk("Mẹ", "Alo"))
        settle(300)
        assertNotNull(Bubbles.shown)
        assertFalse("nằm ở cửa sổ riêng", all().any { it === Bubbles.shown })
        // Chạm thì mở bảng trong cửa sổ nổi, không mở màn hình mới
        while (shadowOf(app).nextStartedActivity != null) {}
        Bubbles.shown!!.performClick()
        settle(300)
        assertEquals(null, shadowOf(app).nextStartedActivity)
        assertEquals("Mẹ", Bubbles.viewing!!.title)
        assertEquals(null, Bubbles.shown)
        Bubbles.home()
        assertEquals(null, Bubbles.viewing)
        val bank = Apps.all.first { it.label == "Internet Banking" }
        Bubbles.leaving(bank.pkg)
        assertEquals(null, Bubbles.shown)
        Bubbles.home()
        assertNotNull(Bubbles.shown)
        Bubbles.leaving(Apps.all.first { it.label == "Bản đồ" }.pkg)
        assertNotNull(Bubbles.shown)
        // Bị thu quyền thì lui về trong Hiên, không sập
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false)
        Bubbles.sync()
        assertTrue(all().any { it === Bubbles.shown })
        assertTrue(Bubbles.isQuiet("com.VCB", "VCB Digibank"))
        assertTrue(Bubbles.isQuiet("la.gi.do", "Ngân hàng số"))
        assertFalse(Bubbles.isQuiet("com.zing.zalo", "Zalo"))
        Prefs.set("bubbleFlip", setOf("com.VCB", "com.zing.zalo"))
        assertFalse(Bubbles.isQuiet("com.VCB", "VCB Digibank"))
        assertTrue(Bubbles.isQuiet("com.zing.zalo", "Zalo"))
        SettingsActivity.want = "bubble"
        val s = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        settle()
        val v = s.get().window.decorView
        shot("73-cai-dat-bong-bong", v)
        fun press(t: String) { var x: View = all(v).filterIsInstance<TextView>().first { it.text.toString() == t }; while (!x.isClickable) x = x.parent as View; x.performClick(); settle() }
        press("Ẩn khi mở ứng dụng ngân hàng")
        shot("74-an-khi-mo", v)
        s.get().onBackPressedDispatcher.onBackPressed()
        settle()
        press("Zalo")
        assertTrue("com.zing.zalo" in Prefs.bubbleOff)
        assertTrue(Bubbles.chats.isEmpty())
        press("Tắt")
        assertEquals("none", Prefs.bubble)
    }

    @Test fun `bong bóng chat có ảnh, tin cũ, nút của ứng dụng, biểu tượng nhanh`() {
        Prefs.set("bubble", "home")
        start()
        val pic = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 800f, 600f, 0xFFFFB347.toInt(), 0xFF7A3E9D.toInt(), Shader.TileMode.CLAMP) })
        }
        val png = java.io.ByteArrayOutputStream().also { pic.compress(Bitmap.CompressFormat.PNG, 90, it) }.toByteArray()
        val uri = android.net.Uri.parse("content://chat/anh.png")
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { png.inputStream() }
        val lan = android.app.Person.Builder().setName("Lan").build()
        fun pi(what: String) = android.app.PendingIntent.getBroadcast(app, what.hashCode(), Intent(what).setPackage(app.packageName), android.app.PendingIntent.FLAG_MUTABLE)
        fun note(vararg m: android.app.Notification.MessagingStyle.Message, build: android.app.Notification.Builder.() -> Unit = {}) = message("com.facebook.orca", 9) {
            style = android.app.Notification.MessagingStyle(android.app.Person.Builder().setName("Tôi").build()).also { st -> m.forEach(st::addMessage) }
            addAction(android.app.Notification.Action.Builder(null, "Thích", pi("thich")).build())
            addAction(android.app.Notification.Action.Builder(null, "Trả lời", pi("tra.loi")).addRemoteInput(android.app.RemoteInput.Builder("cau").build()).build())
            build()
        }
        fun msg(t: String, at: Long) = android.app.Notification.MessagingStyle.Message(t, at, lan)
        Bubbles.posted(note(msg("Hôm nay đi biển vui lắm", 1000)))
        Bubbles.posted(note(msg("Gửi bạn xem nè", 2000), msg("", 3000).setData("image/png", uri)))
        settle(600)
        val c = Bubbles.chats.single()
        assertEquals("tin cũ hơn vẫn còn", listOf("Hôm nay đi biển vui lắm", "Gửi bạn xem nè", ""), c.lines.map { it.text })
        assertEquals(800, c.lines.last().picture!!.width)
        assertEquals("Đã gửi một ảnh", c.lines.last().said)
        assertEquals(listOf("Thích"), c.actions.map { it.title })
        val s = Robolectric.buildActivity(BubbleActivity::class.java, Intent().putExtra("chat", c.id)).setup()
        settle(300)
        val v = s.get().window.decorView
        fun by(d: String) = all(v).firstOrNull { it.contentDescription == d }
        all(v).filterIsInstance<TextView>().first { it.text.toString() == "Thích" }.performClick()
        assertTrue(shadowOf(app).broadcastIntents.any { it.action == "thich" })
        by("Gửi ❤️")!!.performClick()
        assertEquals("❤️", android.app.RemoteInput.getResultsFromIntent(shadowOf(app).broadcastIntents.last { it.action == "tra.loi" }).getCharSequence("cau").toString())
        settle(300)
        shot("75-anh-trong-bong-bong", v)
        by("Xem ảnh")!!.performClick()
        settle(300)
        assertNotNull(by("Đóng ảnh"))
        shot("76-xem-anh", v)
        s.get().onBackPressedDispatcher.onBackPressed()
        assertEquals("quay lại chỉ đóng ảnh", null, by("Đóng ảnh"))
        assertFalse(s.get().isFinishing)
        // Ứng dụng báo lại câu mình vừa gửi thì không hiện hai lần, ảnh đã tải vẫn giữ
        Bubbles.posted(note(msg("", 3000).setData("image/png", uri), android.app.Notification.MessagingStyle.Message("❤️", System.currentTimeMillis() + 50, null as android.app.Person?)))
        settle(300)
        assertEquals(1, c.lines.count { it.text == "❤️" })
        assertNotNull(c.lines.first { it.at == 3000L }.picture)
        Bubbles.posted(note(msg("Gửi bạn xem nè", 2000)))
        settle(300)
        assertNotNull("ứng dụng thôi nhắc tới ảnh thì ảnh vẫn còn", c.lines.first { it.at == 3000L }.picture)
        assertEquals(4, c.lines.size)
        // Máy tự hiện bong bóng gốc thì Hiên nhường
        Bubbles.posted(note(msg("Alo", 9_000_000_000_000)).also { it.notification.flags = it.notification.flags or android.app.Notification.FLAG_BUBBLE })
        assertTrue(Bubbles.chats.isEmpty())
        s.pause().stop().destroy()
        // Thông báo gộp và thông báo tóm tắt đứng một mình
        Bubbles.posted(message("com.zing.zalo", 3) { setContentTitle("Zalo"); setContentText("2 tin nhắn mới"); style = android.app.Notification.InboxStyle().addLine("Hà: Ăn trưa chưa").addLine("Hà: Đi không") })
        assertEquals(listOf("Hà: Ăn trưa chưa", "Hà: Đi không"), Bubbles.chats[0].lines.map { it.text })
        val sum = message("com.zing.zalo", 4) { setContentTitle("Tú"); setContentText("Ê"); setGroup("g"); setGroupSummary(true) }
        Bubbles.posted(sum)
        assertEquals(1, Bubbles.chats.size)
        Bubbles.posted(sum, alone = true)
        assertEquals("Tú", Bubbles.chats[0].title)
        assertTrue(Bubbles.journal.isNotEmpty() && Bubbles.journal.none { "trưa" in it })
        Bubbles.clear()
    }

    private fun onEmptyPress() { a.onEmptyLongPress(200f, 200f); settle() }

    @Test fun `gỡ ứng dụng thì biểu tượng biến mất, dựng lại màn hình không mất bố cục`() {
        start()
        val before = a.store.items.size
        for (f in Apps.onRemoved.toList()) f("com.zing.zalo", 0)
        settle()
        assertEquals(before - 1, a.store.items.size)
        val saved = a.store.encode()
        c.recreate()
        settle()
        assertEquals(saved, a.store.encode())
        Prefs.set("cols", 4)
        Prefs.set("theme", "dark")
        c.pause().stop().start().resume()
        settle()
        assertEquals(before - 1, LauncherActivity.current!!.store.items.size)
    }

    @Test fun `giao diện tối, lời chào và cài đặt`() {
        Prefs.set("theme", "dark")
        Prefs.set("welcomed", false)
        Prefs.set("accent", 4)
        start()
        shot("9-loi-chao")
        a.onBackPressedDispatcher.onBackPressed()
        settle()
        val w = a.root.width.toFloat()
        val h = a.root.height.toFloat()
        hold(find<Workspace>().getChildAt(1).let { v -> View(app).also { it.layout(0, 0, w.toInt(), (h * .9f).toInt()) } })
        settle()
        shot("10-nhan-giu")
        swipeClose()
        swipe(w / 2, h * .45f, w / 2, h * .1f)
        shot("11-toi-ngan-ung-dung")
        val s = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        settle()
        shot("12-cai-dat-toi", s.get().window.decorView)
        Prefs.set("theme", "light")
        val s2 = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        settle()
        shot("13-cai-dat-sang", s2.get().window.decorView)
    }

    private fun swipeClose() {
        touch(1, 5f, 5f)
        a.onBackPressedDispatcher.onBackPressed()
        settle()
    }
}
