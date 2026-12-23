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

    private inline fun <reified T : View> find(noinline test: (T) -> Boolean = { true }) = all().filterIsInstance<T>().last { it.isShown && test(it) }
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
        Notebook.notes += "Mật khẩu wifi quán: hỏi chủ quán"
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

    @Test fun `kéo từ ngăn ứng dụng ra màn hình`() {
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
        shot("12-cai-dat-toi", s.get().window.decorView, false)
        Prefs.set("theme", "light")
        val s2 = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        settle()
        shot("13-cai-dat-sang", s2.get().window.decorView, false)
    }

    private fun swipeClose() {
        touch(1, 5f, 5f)
        a.onBackPressedDispatcher.onBackPressed()
        settle()
    }
}
