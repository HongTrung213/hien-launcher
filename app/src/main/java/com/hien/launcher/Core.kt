package com.hien.launcher

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

val VI: Locale = Locale.forLanguageTag("vi-VN")

/** Các luồng dùng chung. Việc nặng không bao giờ chạy trên luồng giao diện. */
object Exec {
    val main = Handler(Looper.getMainLooper())
    val io: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "hien-io") }
    val icons: ExecutorService = Executors.newFixedThreadPool(2) { Thread(it, "hien-icon") }
}

/** Chạy một lời gọi hệ thống có thể ném lỗi; launcher phải sống tiếp dù dịch vụ bên kia hỏng. */
inline fun <T> safe(what: String, block: () -> T): T? = try {
    block()
} catch (e: Exception) {
    Log.w("Hien", "$what: $e")
    null
}

class HienApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashGuard.install(this)
        Prefs.init(this)
        Reminders.init(this)
        DailyWall.init(this)
        Notebook.load() // trước mọi màn hình, để không nơi nào hiện hay ghi đè sổ tay còn trống
        Custom.init(this)
        IconCache.init(this)
        Apps.init(this)
        Bubbles.init(this)
        Past.init(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        @Suppress("DEPRECATION")
        if (level >= TRIM_MEMORY_BACKGROUND) IconCache.trim()
    }
}

/**
 * Ghi lại lỗi và chặn vòng lặp sập: launcher sập liên tục đồng nghĩa điện thoại không dùng được,
 * nên sau 3 lần sập trong 2 phút, lần mở kế tiếp chạy ở chế độ an toàn (không tiện ích, không bảng tin).
 */
object CrashGuard {
    private const val WINDOW = 120_000L
    private const val LIMIT = 3
    private lateinit var dir: File
    var safeMode = false
        private set

    val log get() = File(dir, "loi.txt")
    private val times get() = File(dir, "sap.txt")

    fun install(ctx: Context) {
        dir = ctx.filesDir
        safeMode = shouldBeSafe(readTimes(), System.currentTimeMillis())
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val now = System.currentTimeMillis()
                times.writeText((readTimes() + now).takeLast(LIMIT).joinToString("\n"))
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(now))
                val old = if (log.exists()) log.readText().take(30_000) else ""
                log.writeText("$stamp  ${BuildConfig.VERSION_NAME}  ${t.name}\n${Log.getStackTraceString(e)}\n$old")
            } catch (_: Throwable) {
            }
            next?.uncaughtException(t, e)
        }
    }

    private fun readTimes(): List<Long> = try {
        if (times.exists()) times.readLines().mapNotNull { it.toLongOrNull() } else emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    fun shouldBeSafe(times: List<Long>, now: Long) = times.count { now - it in 0..WINDOW } >= LIMIT

    fun leaveSafeMode() {
        times.delete()
        safeMode = false
    }
}

object Prefs {
    lateinit var sp: SharedPreferences
        private set

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("hien", Context.MODE_PRIVATE)
    }

    private fun str(k: String, d: String) = safe(k) { sp.getString(k, d) } ?: d
    private fun int(k: String, d: Int, r: IntRange) = (safe(k) { sp.getInt(k, d) } ?: d).coerceIn(r)
    private fun bool(k: String, d: Boolean) = safe(k) { sp.getBoolean(k, d) } ?: d
    fun set(k: String, v: Any) = sp.edit().apply {
        when (v) {
            is String -> putString(k, v)
            is Int -> putInt(k, v)
            is Boolean -> putBoolean(k, v)
            is Set<*> -> putStringSet(k, v.mapTo(HashSet()) { it.toString() })
        }
    }.apply()

    val theme get() = str("theme", "system")
    val accent get() = int("accent", Palette.AUTO, 0..Palette.AUTO)
    val iconShape get() = str("iconShape", "bo")
    val iconSize get() = int("iconSize", 100, 70..130)
    val labels get() = bool("labels", true)
    val iconPack get() = str("iconPack", "")
    val iconStyle get() = str("iconStyle", "goc")
    val labelSize get() = int("labelSize", 12, 10..16)
    val dockLabels get() = bool("dockLabels", false)
    val badges get() = str("badges", "none")
    val cols get() = int("cols", 5, 3..7)
    val rows get() = int("rows", 6, 4..9)
    val dots get() = bool("dots", true)
    val effect get() = str("effect", "none")
    val statusBar get() = bool("statusBar", true)
    val locked get() = bool("locked", false)
    val feed get() = bool("feed", true)
    val swipeDown get() = str("swipeDown", "notifications")
    val doubleTap get() = str("doubleTap", "none")
    val dockCols get() = int("dockCols", 5, 3..7)
    val dockExpand get() = bool("dockExpand", false)
    /** Dock hai nấc luôn cần nền để hàng thứ hai đọc được. */
    val dockAlpha get() = int("dockAlpha", 0, 0..100).let { if (dockExpand) it.coerceAtLeast(60) else it }
    val dockRows get() = if (dockExpand) 2 else 1
    val drawerCols get() = int("drawerCols", 4, 3..6)
    val drawerAlpha get() = int("drawerAlpha", 100, 40..100)
    /** abc: mỗi chữ cái một hàng; list: mỗi dòng một ứng dụng; grid: lưới liền. */
    val drawerStyle get() = str("drawerStyle", if (bool("drawerList", true)) "abc" else "grid").takeIf { it in listOf("abc", "list", "grid") } ?: "abc"
    val drawerSort get() = str("drawerSort", "abc")
    val drawerLetters get() = bool("drawerLetters", true)
    val drawerIcon get() = int("drawerIcon", 100, 70..130)
    val drawerText get() = int("drawerText", 12, 10..16)
    val clockStyle get() = int("clockStyle", 0, 0..2)
    val clockWeather get() = bool("clockWeather", true)
    val clockLunar get() = bool("clockLunar", true)
    val feedCards get() = str("feedCards", "")
    val drawerRecent get() = bool("drawerRecent", false)
    /** Bong bóng chat. none: tắt; home: chỉ trong màn hình Hiên; all: nổi trên mọi ứng dụng. */
    val bubble get() = str("bubble", "none")
    val bubbleSize get() = int("bubbleSize", 56, 44..72)
    val bubblePeek get() = bool("bubblePeek", true)
    val bubbleRight get() = bool("bubbleRight", true)
    /** Độ cao đang đậu, phần nghìn của khoảng được phép. */
    val bubbleY get() = int("bubbleY", 350, 0..1000)
    val bubbleOff get() = set("bubbleOff")
    val bubbleSeen get() = set("bubbleSeen")
    /** Ứng dụng có khai bong bóng gốc của Android trong thông báo. */
    val bubbleNative get() = set("bubbleNative")
    val bubbleFlip get() = set("bubbleFlip")
    private fun set(k: String): Set<String> = safe(k) { sp.getStringSet(k, emptySet())!!.toSet() } ?: emptySet()
    val hidden: Set<String> get() = safe("hidden") { sp.getStringSet("hidden", emptySet())!!.toSet() } ?: emptySet()
    /** Lịch sử thông báo: bật lưu, giữ bao nhiêu ngày, che mã OTP, các ứng dụng không lưu. */
    val history get() = bool("history", false)
    val historyDays get() = int("historyDays", 30, 1..365)
    val historyMask get() = bool("historyMask", true)
    val historyOff get() = set("historyOff")
    val wallDaily get() = bool("wallDaily", false)
    val city get() = str("city", "")
    val calendar get() = bool("calendar", false)
    val welcomed get() = bool("welcomed", false)

    fun setHidden(v: Set<String>) = sp.edit().putStringSet("hidden", HashSet(v)).apply()

    /** Dấu vân tay của mọi tùy chọn ảnh hưởng tới giao diện; đổi thì màn hình chính dựng lại. */
    fun signature() = listOf(theme, accent, iconShape, iconSize, labels, cols, rows, feed, dockCols, dockExpand,
        drawerCols, drawerStyle, drawerSort, drawerLetters, drawerIcon, drawerText, clockStyle, clockWeather, clockLunar, feedCards, drawerRecent, hidden.sorted(), city, calendar, locked, iconPack, iconStyle, labelSize, dockLabels, badges, dots, effect, statusBar, dockAlpha, drawerAlpha, history, sp.getInt("restored", 0)).toString()
}
