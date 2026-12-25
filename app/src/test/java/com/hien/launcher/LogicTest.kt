package com.hien.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class LogicTest {
    // Tìm kiếm tiếng Việt

    @Test fun `gõ không dấu vẫn tìm ra`() {
        assertEquals("may anh", VietText.plain("Máy Ảnh"))
        assertEquals("dong ho", VietText.plain("Đồng hồ"))
        assertTrue(VietText.score(VietText.plain("Máy ảnh"), VietText.plain("may a")) >= 0)
        assertTrue(VietText.score(VietText.plain("Máy ảnh"), VietText.plain("máy ả")) >= 0)
        assertEquals(-1, VietText.score("zalo", "may"))
    }

    @Test fun `khớp đầu tên xếp trước khớp giữa`() {
        val q = "ca"
        val order = listOf("Lịch cá nhân", "Cài đặt", "Vocab").map(VietText::plain).sortedBy { VietText.score(it, q) }
        assertEquals("cai dat", order.first())
        assertEquals("vocab", order.last())
        assertEquals(3, VietText.score("google play store", "gps"))
    }

    @Test fun `chia mục theo chữ cái, Đ đứng sau D`() {
        assertEquals("A", VietText.letter("Ảnh"))
        assertEquals("O", VietText.letter("Ơi"))
        assertEquals("Đ", VietText.letter("điện thoại"))
        assertEquals("#", VietText.letter("7-Zip"))
        assertEquals("#", VietText.letter("微信"))
        val l = listOf("E", "Đ", "D", "#", "Z").sortedBy(VietText::letterOrder)
        assertEquals(listOf("#", "D", "Đ", "E", "Z"), l)
    }

    // Âm lịch: các ngày Tết và tháng nhuận đã biết

    @Test fun `mùng một Tết`() {
        for ((d, m, y) in listOf(Triple(10, 2, 2024), Triple(29, 1, 2025), Triple(17, 2, 2026), Triple(6, 2, 2027), Triple(26, 1, 2028), Triple(22, 1, 2023), Triple(5, 2, 2000))) {
            val l = Lunar.of(d, m, y)
            assertEquals("$d/$m/$y", Lunar.Date(1, 1, y, false), l)
        }
        // Năm 1985 Việt Nam ăn Tết trước Trung Quốc một tháng
        assertEquals(Lunar.Date(1, 1, 1985, false), Lunar.of(21, 1, 1985))
        // Năm 2007 Tết Việt Nam sớm hơn một ngày
        assertEquals(Lunar.Date(1, 1, 2007, false), Lunar.of(17, 2, 2007))
    }

    @Test fun `tháng nhuận và tên năm`() {
        assertEquals(Lunar.Date(1, 6, 2025, true), Lunar.of(25, 7, 2025))
        assertEquals(Lunar.Date(1, 2, 2023, true), Lunar.of(22, 3, 2023))
        assertEquals("Bính Ngọ", Lunar.of(1, 6, 2026).yearName)
        assertEquals("Ất Tỵ", Lunar.of(1, 6, 2025).yearName)
        assertEquals("Bính Ngọ", Lunar.of(1, 1, 2027).yearName)
    }

    // Lưới

    private fun app(k: String, page: Int = 0, x: Int = 0, y: Int = 0) = Item(Type.APP, "$k/.Main#0", k, page, x, y)

    private fun check(items: List<Item>, cols: Int, rows: Int, dock: Int) {
        for (a in items) {
            val c = if (a.page == DOCK) dock else cols
            val r = if (a.page == DOCK) 2 else rows
            assertTrue("tràn lưới", Grid.free(items, a.page, a.x, a.y, a.w, a.h, c, r, a))
        }
    }

    @Test fun `đổi lưới không mất và không chồng mục nào`() {
        val rnd = Random(7)
        repeat(300) {
            val items = mutableListOf<Item>()
            repeat(rnd.nextInt(1, 50)) { n ->
                val i = app("a$n").apply { w = rnd.nextInt(1, 5); h = rnd.nextInt(1, 4) }
                if (n % 6 == 0) i.apply { w = 1; h = 1; page = DOCK; x = rnd.nextInt(6); y = rnd.nextInt(2) }.let(items::add)
                else Grid.place(items, i, 6, 8)
            }
            val names = items.map { it.key }.toSet()
            for ((c, r, d) in listOf(Triple(4, 4, 4), Triple(6, 8, 6), Triple(5, 6, 5))) {
                Grid.reflow(items, c, r, d)
                assertEquals(names, items.map { it.key }.toSet())
                check(items, c, r, d)
            }
        }
    }

    @Test fun `ô trống gần nhất và trang đầy`() {
        val items = mutableListOf(app("a"))
        assertEquals(1 to 0, Grid.nearest(items, 0, 0, 0, 1, 1, 4, 4))
        for (x in 0..3) for (y in 0..3) if (x + y > 0) items += app("b$x$y", 0, x, y)
        assertNull(Grid.nearest(items, 0, 0, 0, 1, 1, 4, 4))
        val more = app("c")
        Grid.place(items, more, 4, 4)
        assertEquals(1, more.page)
    }

    @Test fun `thư mục còn một mục thì tự tan`() {
        val a = app("a")
        val b = app("b")
        val f = Item(Type.FOLDER, page = 1, x = 2, y = 3, children = mutableListOf(a, b))
        val items = mutableListOf(f)
        Grid.remove(items, a)
        assertEquals(listOf(b), items)
        assertEquals(listOf(1, 2, 3), listOf(b.page, b.x, b.y))
    }

    // Lưu trữ

    @Test fun `bố cục ghi ra đọc lại nguyên vẹn, tệp hỏng thì dùng bản dự phòng`() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val s = LayoutStore(ctx)
        assertFalse(s.load())
        s.items += Item(Type.FOLDER, title = "Trò chơi", page = 0, x = 1, y = 2, children = mutableListOf(app("a"), app("b")))
        s.items += Item(Type.WIDGET, page = 1, w = 3, h = 2, widgetId = 9)
        s.saveNow()
        val again = LayoutStore(ctx)
        assertTrue(again.load())
        assertEquals(s.encode(), again.encode())
        java.io.File(ctx.filesDir, "bo-cuc.json").writeText("{hỏng")
        val third = LayoutStore(ctx)
        assertTrue(third.load())
        assertEquals(s.encode(), third.encode())
    }

    @Test fun `sao lưu rồi khôi phục, tệp lạ bị từ chối`() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx)
        LayoutStore(ctx).apply { items += app("a"); items += Item(Type.WIDGET, page = 1, widgetId = 3); saveNow() }
        Prefs.set("cols", 6)
        Prefs.setHidden(setOf("x"))
        IconCache.init(ctx)
        Custom.init(ctx)
        val text = Backup.create(ctx)
        Prefs.set("cols", 4)
        Prefs.setHidden(emptySet())
        Backup.restore(ctx, text)
        assertEquals(6, Prefs.cols)
        assertEquals(setOf("x"), Prefs.hidden)
        assertEquals(listOf(Type.APP), LayoutStore(ctx).also { it.load() }.items.map { it.type })
        for (bad in listOf("", "{}", "[1]", """{"hien":1}""", """{"hien":1,"layout":{"items":[]}}""")) assertNull(safe("t") { Backup.restore(ctx, bad) })
        assertEquals(1, LayoutStore(ctx).also { it.load() }.items.size)
    }

    // Khác

    @Test fun `sập ba lần trong hai phút thì vào chế độ an toàn`() {
        val t = 1_000_000_000L
        assertTrue(CrashGuard.shouldBeSafe(listOf(t - 90_000, t - 50_000, t - 1000), t))
        assertFalse(CrashGuard.shouldBeSafe(listOf(t - 500_000, t - 50_000, t - 1000), t))
        assertFalse(CrashGuard.shouldBeSafe(emptyList(), t))
    }

    @Test fun `đọc thời tiết và dựng địa chỉ`() {
        val w = Weather.parse("""{"current":{"time":"2026-12-23T22:30","temperature_2m":17.6,"weather_code":61,"is_day":0},"daily":{"time":["2026-12-23"],"temperature_2m_max":[21.4],"temperature_2m_min":[15.5]}}""")
        assertEquals(listOf(18, 61, 21, 16), listOf(w.temp, w.code, w.max, w.min))
        assertFalse(w.day)
        assertTrue(Weather.url(Weather.CITIES[0]).contains("latitude=21.03&longitude=105.85"))
        for (c in Weather.CITIES) assertTrue(c.name, c.lat in 8.5..23.4 && c.lon in 102.1..109.5)
        assertEquals(Weather.CITIES.size, Weather.CITIES.map { it.name }.toSet().size)
        assertNotNull(Weather.CITIES.find { it.name == "Đà Lạt" })
    }

    // Trang

    @Test fun `trang trống được giữ, sắp lại và xóa trang không mất mục khác`() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val s = LayoutStore(ctx)
        s.items += listOf(app("a", 0), app("b", 1), app("c", 2), app("d", DOCK))
        assertEquals(3, s.pages)
        s.pages = 5
        s.home = 2
        s.saveNow()
        val t = LayoutStore(ctx).also { it.load() }
        assertEquals(5 to 2, t.pages to t.home)
        // Đảo trang 3 lên đầu, bỏ trang 1, thêm một trang mới ở giữa
        val gone = Grid.arrange(t.items, listOf(2, -1, 0))
        assertEquals(listOf("b/.Main#0"), gone.map { it.key })
        assertEquals(mapOf("c/.Main#0" to 0, "a/.Main#0" to 2, "d/.Main#0" to DOCK), t.items.associate { it.key to it.page })
        t.pages = 3
        assertEquals(3, t.pages)
        assertEquals(2, t.home)
    }

    @Test fun `đọc được bố cục của bản 1_0_0`() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        java.io.File(ctx.filesDir, "bo-cuc.json").writeText("""{"version":1,"items":[{"type":"APP","key":"a/.M#0","title":"A","page":1,"x":2,"y":3,"w":1,"h":1,"widgetId":0,"shortcutId":""}]}""")
        val s = LayoutStore(ctx)
        assertTrue(s.load())
        assertEquals(listOf(2, 0, 1), listOf(s.pages, s.home, s.items.single().page))
    }

    // Biểu tượng riêng

    @Test fun `tên thành phần trong gói biểu tượng`() {
        assertEquals("com.a/com.a.Main", IconPack.component("ComponentInfo{com.a/com.a.Main}"))
        assertEquals("com.a/com.a.Main", IconPack.component("ComponentInfo{com.a/.Main}"))
        for (bad in listOf(null, "", ":BROWSER", "ComponentInfo{com.a}", "ComponentInfo{/x}")) assertNull(IconPack.component(bad))
    }

    @Test fun `biểu tượng và tên riêng sống qua sao lưu, tệp độc không ghi ra ngoài`() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx)
        IconCache.init(ctx)
        Custom.init(ctx)
        Custom.setIcon("a/.Main#0", android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888))
        Custom.setName("a/.Main#0", "Tên mới")
        val saved = Custom.export()
        saved.getJSONObject("icons").put("../../loi.png", saved.getJSONObject("icons").getString(saved.getJSONObject("icons").keys().next()))
        Custom.setIcon("a/.Main#0", null)
        Custom.setName("a/.Main#0", null)
        assertFalse(Custom.touched("a/.Main#0"))
        Custom.import(saved)
        assertTrue(Custom.hasIcon("a/.Main#0"))
        Custom.init(ctx)
        assertEquals("Tên mới", Custom.name("a/.Main#0"))
        assertFalse(java.io.File(ctx.filesDir.parentFile, "loi.png").exists())
    }

    // Khung biểu tượng

    private fun picture(n: Int = 96, at: (Double, Double) -> Int) = IntArray(n * n) { at((it % n + .5) / n * 2 - 1, (it / n + .5) / n * 2 - 1) }

    @Test fun `biểu tượng kín ô thì lấp đầy, hình rời thì đặt trên nền nhạt`() {
        val red = 0xFFD02020.toInt()
        val circle = Fit.measure(picture { x, y -> if (x * x + y * y < .8) red else 0 }, 96)
        assertTrue(circle.full)
        assertEquals(red, circle.back)
        val tile = Fit.measure(picture { x, y -> if (maxOf(kotlin.math.abs(x), kotlin.math.abs(y)) < .85) (if (y > 0) red else -1) else 0 }, 96)
        assertTrue("vuông kín, hai màu", tile.full)
        val cross = Fit.measure(picture { x, y -> if (minOf(kotlin.math.abs(x), kotlin.math.abs(y)) < .2) red else 0 }, 96)
        assertFalse(cross.full)
        assertTrue("nền nhạt", androidx.core.graphics.ColorUtils.calculateLuminance(cross.back) > .6)
        val white = Fit.measure(picture { x, y -> if (minOf(kotlin.math.abs(x), kotlin.math.abs(y)) < .2) -1 else 0 }, 96)
        assertTrue("hình trắng cần nền tối", androidx.core.graphics.ColorUtils.calculateLuminance(white.back) < .2)
        assertEquals(0, Fit.measure(IntArray(96 * 96), 96).right)
        // Bóng đổ mờ không làm hình nhỏ đi
        val shadow = Fit.measure(picture { x, y -> if (x * x + y * y < .5) red else 0x20000000 }, 96)
        assertTrue(shadow.left > 10 && shadow.full)
    }

    @Test fun `lò xo tới đích mà không vượt quá, dù vuốt mạnh hay nhẹ`() {
        for (a in listOf(-1080f, 700f)) for (v in listOf(0f, 500f, 3000f, 20000f, -3000f)) {
            val w = Glide.stiffness(a, v, 17f)
            val u = if (v * a > 0) 0f else v.coerceIn(-w * Math.abs(a), w * Math.abs(a))
            var last = Math.abs(a)
            for (i in 0..100) {
                val t = 9f / w * i / 100
                val x = (a + (u + w * a) * t) * Math.exp(-w * t.toDouble())
                assertTrue("vượt đích: $a $v $i", x * a >= -.01)
                assertTrue("chạy lùi: $a $v $i", Math.abs(x) <= last + .01)
                last = Math.abs(x).toFloat()
            }
            assertTrue("chưa tới: $a $v còn $last", last < Math.abs(a) * .002f)
        }
    }

    private fun ms(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0) = java.util.Calendar.getInstance().apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis

    @Test fun `đọc giờ hẹn trong câu`() {
        val now = ms(2026, 12, 24, 10, 41) // Thứ Năm, 16/11 âm
        fun ok(s: String, text: String, at: Long, r: Repeat = Repeat.NONE) = Phrase.read(s, now).let {
            assertEquals(s, text, it.text)
            assertEquals("$s ra ${java.util.Date(it.at)}", at, it.at)
            assertEquals(s, r, it.repeat)
        }
        ok("họp nhóm 15h mai", "Họp nhóm", ms(2026, 12, 25, 15))
        ok("hop nhom 15h30 ngay mai", "Hop nhom", ms(2026, 12, 25, 15, 30))
        ok("Đóng tiền điện lúc 9 giờ sáng mai", "Đóng tiền điện", ms(2026, 12, 25, 9))
        ok("Đón con 4 rưỡi", "Đón con 4 rưỡi", 0)
        ok("Đón con 4h rưỡi chiều", "Đón con", ms(2026, 12, 24, 16, 30))
        ok("Xem phim tối nay", "Xem phim", ms(2026, 12, 24, 20))
        ok("Xem phim tối nay 9h", "Xem phim", ms(2026, 12, 24, 21))
        ok("tối nay lúc 9:15 gọi cho Mai", "Gọi cho Mai", ms(2026, 12, 24, 21, 15))
        ok("Uống thuốc 20 phút nữa", "Uống thuốc", now + 20 * 60_000)
        ok("Lấy đồ sau 2 tiếng", "Lấy đồ", now + 120 * 60_000)
        ok("Chạy bộ 5h30", "Chạy bộ", ms(2026, 12, 25, 5, 30))
        ok("Uống nước 8h mỗi ngày", "Uống nước", ms(2026, 12, 25, 8), Repeat.DAY)
        ok("Họp 9h thứ hai", "Họp", ms(2026, 12, 28, 9))
        ok("Họp 9h thứ năm", "Họp", ms(2026, 12, 31, 9))
        ok("Nộp báo cáo mỗi thứ sáu 16h", "Nộp báo cáo", ms(2026, 12, 25, 16), Repeat.WEEK)
        ok("Khám răng chủ nhật tuần sau 8h", "Khám răng", ms(2027, 1, 3, 8))
        ok("Sinh nhật Lan 5/1", "Sinh nhật Lan", ms(2027, 1, 5, 8))
        ok("Đóng tiền nhà ngày 5 hằng tháng", "Đóng tiền nhà", ms(2027, 1, 5, 8), Repeat.MONTH)
        // Không có giờ hẹn thì để yên câu
        for (s in listOf("Gọi cho Mai", "Mua hoa mai", "Tôi 8 tuổi", "Mua sim 5G", "Mua 1/2 kg đường".take(3), "Đọc thư hai người", "Mua 3 quả trứng")) ok(s, s, 0)
        val ram = Phrase.read("cúng rằm hằng tháng", now)
        assertEquals("Cúng", ram.text)
        assertEquals(Repeat.LUNAR_MONTH, ram.repeat)
        assertEquals(15, Lunar.of(java.util.Calendar.getInstance().apply { timeInMillis = ram.at }).day)
        val gio = Phrase.read("Giỗ ông 10/3 âm lịch hằng năm", now)
        assertEquals("Giỗ ông", gio.text)
        assertEquals(Repeat.LUNAR_YEAR, gio.repeat)
        assertEquals("10/3", Lunar.of(java.util.Calendar.getInstance().apply { timeInMillis = gio.at }).short)
    }

    @Test fun `lặp lại không trôi ngày`() {
        val base = ms(2027, 1, 31, 8)
        assertEquals(ms(2027, 2, 28, 8), Repeat.MONTH.next(base, base))
        assertEquals("sau tháng Hai vẫn về ngày 31", ms(2027, 3, 31, 8), Repeat.MONTH.next(base, ms(2027, 2, 28, 8)))
        assertEquals(ms(2027, 2, 1, 8), Repeat.WORKDAY.next(ms(2027, 1, 29, 8), ms(2027, 1, 29, 8)))
        assertEquals(ms(2030, 1, 31, 8), Repeat.YEAR.next(base, ms(2029, 6, 1)))
        assertEquals(ms(2027, 6, 2, 8), Repeat.DAY.next(base, ms(2027, 6, 1, 9)))
        // Mỗi tháng âm đúng một lần, kể cả tháng thiếu và tháng nhuận
        var t = ms(2026, 12, 8, 7)
        while (Lunar.of(java.util.Calendar.getInstance().apply { timeInMillis = t }).day != 30) t += 86_400_000
        val from = t
        repeat(24) {
            val n = Repeat.LUNAR_MONTH.next(from, t)
            val days = Math.round((n - t) / 86_400_000.0)
            assertTrue("cách $days ngày", days in 29..30)
            t = n
        }
    }

    @Test fun `tính nhanh`() {
        for ((s, r) in listOf("1.500.000*8%" to "120.000", "(12+3,5)x2" to "31", "10/4" to "2,5", "200+10%" to "220", "2^10" to "1.024", "1/3" to "0,33333333", "-5+3" to "-2", "0.1+0.2" to "0,3", "100 : 4 =" to "25"))
            assertEquals(s, r, Sum.of(s))
        for (s in listOf("123", "zalo", "1/0", "2+", "(1+2", "x", "0909-", "1.2.3+1", "9^999")) assertEquals(s, null, Sum.of(s))
    }

    private fun day(y: Int, m: Int, d: Int, h: Int = 9) = java.util.Calendar.getInstance().apply { clear(); set(y, m - 1, d, h, 0) }

    @Test fun `thứ tự thẻ ở trang bên trái`() {
        assertEquals("tasks,notes,often,events,usage", FeedCards.write(FeedCards.read("")))
        assertEquals("thẻ lạ và thẻ lặp bị bỏ, thẻ thiếu về cuối", "usage,-notes,tasks,often,events", FeedCards.write(FeedCards.read("usage,-notes,xyz,usage")))
    }

    @Test fun `đếm ngược theo dương lịch và âm lịch`() {
        val now = day(2026, 12, 24)
        val tet = Countdown.next("am:1-1", now)!!
        assertEquals("mùng 1 Tết Đinh Mùi", listOf(2027, 2, 6), listOf(tet.get(1), tet.get(2) + 1, tet.get(5)))
        assertEquals(44, Countdown.days(tet, now))
        assertEquals(1, Countdown.days(Countdown.next("nam:25-12", now)!!, now))
        assertEquals("đúng ngày", 0, Countdown.days(Countdown.next("nam:24-12", now)!!, now))
        assertEquals(364, Countdown.days(Countdown.next("nam:23-12", now)!!, now))
        assertEquals(-4, Countdown.days(Countdown.next("ngay:2026-12-20", now)!!, now))
        assertEquals("29/2 chờ năm nhuận", 2028, Countdown.next("nam:29-2", now)!!.get(1))
        for (k in listOf("", "am:", "ngay:1-2", "x:1-1")) assertNull(k, Countdown.next(k, now))
        for (p in Countdown.PRESETS) assertTrue(p.name, Countdown.days(Countdown.next(p.key, now)!!, now) in 0..385)
    }

    @Test fun `dự báo từng giờ bắt đầu từ giờ hiện tại`() {
        val w = Weather.parse(FORECAST)
        assertEquals(listOf(22, 23, 0, 1), w.hours.map { it.hour })
        assertEquals(listOf(5, 20, 70, 80), w.hours.map { it.rain })
        assertEquals(2, w.days.size)
        assertEquals(19, w.feels)
        assertEquals("Mưa từ khoảng 0 giờ, nhớ mang ô.", Weather.advice(w))
    }

    @Test fun `thời gian dùng máy không tính trùng và không tính lúc tắt màn hình`() {
        fun m(p: String, t: Int, at: Long) = ScreenTime.Mark(p, t, at * 60_000)
        val d = ScreenTime.sum(listOf(m("zalo", 1, 0), m("zalo", 2, 10), m("fb", 1, 10), m("zalo", 1, 20), m("fb", 2, 21), m("", 16, 25), m("home", 1, 40), m("fb", 1, 50)), 5 * 60_000, 60 * 60_000, setOf("home"))
        assertEquals(mapOf("zalo" to 10L, "fb" to 20L), d.apps.associate { it.first to it.second / 60_000 })
        assertEquals("fb", d.apps[0].first)
        assertEquals("2 giờ 5 phút", ScreenTime.say(125 * 60_000))
        assertEquals("45 phút", ScreenTime.say(45 * 60_000))
    }

    @Test fun `tìm người và mục cài đặt không cần gõ dấu`() {
        val list = listOf(Finder.Person("Nguyễn Thị Hương", "0909 123 456"), Finder.Person("Hưng sửa xe", "+84 912 000 111"), Finder.Person("Mẹ", "0987654321"))
        assertEquals(listOf("Nguyễn Thị Hương"), Finder.match(list, "huong").map { it.name })
        assertEquals(listOf("Nguyễn Thị Hương"), Finder.match(list, "0909").map { it.name })
        assertEquals(listOf("Hưng sửa xe"), Finder.match(list, "hung").map { it.name })
        assertEquals("Pin", Finder.places("pin").first().name)
        assertEquals("Bảo mật", Finder.places("van tay").first().name)
        assertTrue(Finder.places("zalo").isEmpty())
    }

    @Test fun `dấu đầu dòng trong ghi chú`() {
        val s = "Đi chợ\n☐ Trứng\n☑ Sữa"
        assertEquals(0 to "", Checks.at(s, 0))
        assertEquals(7 to Checks.OPEN, Checks.at(s, 7))
        assertEquals(7 to Checks.OPEN, Checks.at(s, 12))
        assertEquals(15 to Checks.DONE, Checks.at(s, s.length))
        assertEquals("Trứng", Notebook.Note("☐ Trứng").title)
    }
}

const val FORECAST = """{"current":{"time":"2026-12-24T22:30","temperature_2m":18.2,"weather_code":2,"is_day":0,"apparent_temperature":19.1,"relative_humidity_2m":71,"wind_speed_10m":11.6},
"hourly":{"time":["2026-12-24T21:00","2026-12-24T22:00","2026-12-24T23:00","2026-12-25T00:00","2026-12-25T01:00"],"temperature_2m":[19,18.2,17.9,17,16.8],"weather_code":[2,2,3,61,63],"precipitation_probability":[0,5,20,70,80],"is_day":[0,0,0,0,0]},
"daily":{"time":["2026-12-24","2026-12-25"],"weather_code":[2,63],"temperature_2m_max":[21.4,19],"temperature_2m_min":[15.5,14.2],"precipitation_probability_max":[20,85]}}"""
