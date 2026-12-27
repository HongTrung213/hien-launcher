package com.hien.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Build
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import java.io.File
import kotlin.math.abs

/**
 * Lịch sử thông báo. Chỉ lưu chữ, chỉ trên máy: tệp nằm trong thư mục không sao lưu nên không theo
 * bản sao lưu của Google. Mọi việc với tệp chạy trên [Exec.io].
 */
@SuppressLint("StaticFieldLeak")
object Past {
    class Entry(val id: Long, val key: String, val pkg: String, val user: Long, val title: String, val text: String, val at: Long)
    class Source(val pkg: String, val count: Int)

    private const val MOST = 20_000
    private const val DAY = 86_400_000L
    private const val LONG = 4_000
    private const val LIVE = "dead=0"
    private lateinit var ctx: Context
    private lateinit var book: Book

    /** Có thông báo mới được lưu hay vừa xóa; gọi trên luồng giao diện. */
    val onChange = mutableListOf<() -> Unit>()

    /** Nơi thông báo dẫn tới. Chỉ có trong bộ nhớ, nên máy khởi động lại thì chỉ còn mở được ứng dụng. */
    private val doors = object : LinkedHashMap<String, PendingIntent>(16, .75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, PendingIntent>) = size > 200
    }
    /** Thông báo đã biến mất: lần sau hiện lại cùng nội dung thì là tin mới, không phải bản cập nhật. */
    private val gone = HashSet<String>()

    fun init(c: Context) {
        ctx = c
        book = Book(c, File(c.noBackupFilesDir, "thong-bao.db").path)
        trim()
    }

    /** Xóa một dòng chỉ xóa chữ và để lại dấu, nếu không thông báo còn trên máy sẽ được lưu lại ngay. */
    private class Book(c: Context, path: String) : SQLiteOpenHelper(c, path, null, 1) {
        override fun onCreate(d: SQLiteDatabase) {
            d.execSQL("CREATE TABLE n(id INTEGER PRIMARY KEY, ref TEXT NOT NULL, pkg TEXT NOT NULL, user INTEGER NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, plain TEXT NOT NULL, at INTEGER NOT NULL, hash INTEGER NOT NULL, dead INTEGER NOT NULL DEFAULT 0, UNIQUE(ref, at, hash))")
            d.execSQL("CREATE INDEX n_at ON n(at)")
        }
        override fun onUpgrade(d: SQLiteDatabase, a: Int, b: Int) {}
    }

    // Ghi

    private val NOISE = setOf(Notification.CATEGORY_PROGRESS, Notification.CATEGORY_SERVICE, Notification.CATEGORY_TRANSPORT)

    fun posted(s: StatusBarNotification, alone: Boolean = false) {
        if (!Prefs.history || s.packageName == ctx.packageName || s.packageName in Prefs.historyOff) return
        safe("lưu thông báo") { read(s, alone) }
    }

    private fun read(s: StatusBarNotification, alone: Boolean) {
        val n = s.notification
        if (s.isOngoing || (!alone && n.flags and Notification.FLAG_GROUP_SUMMARY != 0) || n.category in NOISE) return
        val x = n.extras
        if (x.getInt(Notification.EXTRA_PROGRESS_MAX) > 0 || x.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)) return
        n.contentIntent?.let { doors[s.key] = it }
        val user = Apps.serial(s.user)
        val from = Prefs.sp.getLong("historyFrom", 0)
        val back = gone.remove(s.key)
        fun entry(title: String, text: String, at: Long) = Entry(0, s.key, s.packageName, user, title.trim().take(300), text.trim().take(LONG), at)

        val style = safe("kiểu trò chuyện") { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }
        val said = style?.messages.orEmpty().filter { m -> m.person != null && (m.person?.name == null || m.person?.name != style?.user?.name) }
        if (style != null && style.messages.isNotEmpty()) {
            val group = style.conversationTitle?.toString()?.takeIf { it.isNotBlank() }
            return save(said.map { m ->
                val who = m.person?.name?.toString().orEmpty()
                val text = m.text?.toString()?.takeIf { it.isNotBlank() } ?: if (m.dataMimeType?.startsWith("image/") == true) "Đã gửi một ảnh" else ""
                entry(group ?: who, if (group != null && who.isNotEmpty() && who != group) "$who: $text" else text, m.timestamp)
            }.filter { it.at > from }, talk = true, back)
        }
        val title = (x.getCharSequence(Notification.EXTRA_TITLE_BIG) ?: x.getCharSequence(Notification.EXTRA_TITLE))?.toString().orEmpty()
        val rows = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n").orEmpty()
        val text = x.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.takeIf { it.isNotBlank() } ?: rows.ifBlank { x.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty() }
        if (s.postTime > from) save(listOf(entry(title, text, s.postTime)), talk = false, back)
    }

    private val SECRET = Regex("\\botp\\b|ma xac (thuc|nhan|minh)|ma dang nhap|ma bao mat|(verification|security|login|confirmation) code|one time (pass|code)")
    private val DIGITS = Regex("(?<![\\d.,])\\d(?:[ -]?\\d){3,7}(?![\\d]|[.,]\\d)")

    /** Thay mã xác thực bằng dấu chấm. Số tiền có dấu phân cách và số tài khoản dài thì giữ nguyên. */
    fun mask(title: String, text: String): String =
        if (SECRET.containsMatchIn(VietText.plain("$title $text"))) DIGITS.replace(text) { "••••" } else text

    private fun save(all: List<Entry>, talk: Boolean, back: Boolean) {
        val mask = Prefs.historyMask
        val list = all.filter { it.title.isNotEmpty() || it.text.isNotEmpty() }
        if (list.isEmpty()) return
        Exec.io.execute {
            var added = false
            safe("ghi lịch sử") {
                val d = book.writableDatabase
                for (e in list) {
                    val title = if (mask) mask(e.text, e.title) else e.title
                    val text = if (mask) mask(e.title, e.text) else e.text
                    val hash = "$title\n$text".hashCode()
                    // Ứng dụng hay đăng lại y nguyên một thông báo; chỉ tính là mới khi bản trước đã bị gạt đi hoặc đã lâu
                    if (!talk && d.rawQuery("SELECT hash, at FROM n WHERE ref=? ORDER BY at DESC, id DESC LIMIT 1", arrayOf(e.key)).use { c ->
                            c.moveToFirst() && c.getInt(0) == hash && abs(e.at - c.getLong(1)) < if (back) 5_000 else DAY / 4
                        }) continue
                    val v = ContentValues().apply {
                        put("ref", e.key); put("pkg", e.pkg); put("user", e.user); put("title", title); put("body", text)
                        put("plain", VietText.plain("$title $text")); put("at", e.at); put("hash", hash)
                    }
                    if (d.insertWithOnConflict("n", null, v, SQLiteDatabase.CONFLICT_IGNORE) != -1L) added = true
                }
            }
            if (added) changed()
        }
        if (System.currentTimeMillis() - trimmed > DAY / 2) trim()
    }

    private fun changed() { Exec.main.post { onChange.toList().forEach { it() } } }

    fun removed(key: String) {
        if (!Prefs.history) return
        if (gone.size > 500) gone.clear()
        gone += key
    }

    private var trimmed = 0L

    /** Bỏ thông báo quá hạn, và không bao giờ giữ quá [MOST] dòng. */
    fun trim() {
        trimmed = System.currentTimeMillis()
        val old = trimmed - Prefs.historyDays * DAY
        Exec.io.execute {
            safe("dọn lịch sử") {
                val d = book.writableDatabase
                var n = d.delete("n", "at<?", arrayOf("$old"))
                n += d.delete("n", "id IN (SELECT id FROM n ORDER BY at DESC, id DESC LIMIT -1 OFFSET $MOST)", null)
                if (n > 0) changed()
            }
        }
    }

    // Xóa

    private fun wipe(where: String, vararg args: String) = Exec.io.execute {
        safe("xóa lịch sử") {
            book.writableDatabase.update("n", ContentValues().apply { put("dead", 1); put("title", ""); put("body", ""); put("plain", "") }, where, args)
        }
        changed()
    }

    fun delete(e: Entry) = wipe("id=?", "${e.id}")
    fun deleteApp(pkg: String) = wipe("pkg=?", pkg)

    fun clear(done: () -> Unit = {}) {
        Prefs.sp.edit().putLong("historyFrom", System.currentTimeMillis()).apply()
        Exec.io.execute {
            safe("xóa lịch sử") { book.writableDatabase.apply { delete("n", null, null); execSQL("VACUUM") } }
            changed()
            Exec.main.post(done)
        }
    }

    // Đọc

    /** Các thông báo mới nhất trước, đứng sau [after] nếu có. [query] không cần dấu. */
    fun load(query: String, pkg: String?, after: Entry?, count: Int, done: (List<Entry>) -> Unit) = Exec.io.execute {
        val where = StringBuilder(LIVE)
        val args = mutableListOf<String>()
        for (w in VietText.plain(query).split(' ').filter { it.isNotEmpty() }) { where.append(" AND plain LIKE ?"); args += "%$w%" }
        if (pkg != null) { where.append(" AND pkg=?"); args += pkg }
        if (after != null) { where.append(" AND (at<? OR (at=? AND id<?))"); args += listOf("${after.at}", "${after.at}", "${after.id}") }
        val out = safe("đọc lịch sử") {
            book.readableDatabase.rawQuery("SELECT id, ref, pkg, user, title, body, at FROM n WHERE $where ORDER BY at DESC, id DESC LIMIT $count", args.toTypedArray()).use { c ->
                buildList { while (c.moveToNext()) add(Entry(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3), c.getString(4), c.getString(5), c.getLong(6))) }
            }
        }.orEmpty()
        Exec.main.post { done(out) }
    }

    /** Các ứng dụng có trong lịch sử, nhiều thông báo nhất trước. */
    fun sources(done: (List<Source>) -> Unit) = Exec.io.execute {
        val out = safe("đọc lịch sử") {
            book.readableDatabase.rawQuery("SELECT pkg, COUNT(*) FROM n WHERE $LIVE GROUP BY pkg ORDER BY 2 DESC, 1", null).use { c ->
                buildList { while (c.moveToNext()) add(Source(c.getString(0), c.getInt(1))) }
            }
        }.orEmpty()
        Exec.main.post { done(out) }
    }

    // Mở

    fun app(e: Entry) = Apps.all.find { it.pkg == e.pkg && Apps.serial(it.user) == e.user } ?: Apps.all.find { it.pkg == e.pkg }

    /** Tới đúng chỗ thông báo dẫn tới nếu còn, không thì mở ứng dụng. */
    fun open(from: Activity, e: Entry) {
        val door = doors[e.key]
        val ok = door != null && safe("mở thông báo cũ") {
            val o = ActivityOptions.makeBasic()
            if (Build.VERSION.SDK_INT >= 34) o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            door.send(from, 0, null, null, null, null, o.toBundle())
        } != null
        if (ok) return
        val a = app(e)
        if (a != null) Apps.launch(null, a.key) else toast(from, "Ứng dụng này không còn trên máy hoặc không mở được")
    }

    /** Bật hay tắt; bật thì lấy luôn các thông báo đang có trên máy. */
    fun turn(a: Activity, on: Boolean) {
        Prefs.set("history", on)
        if (!on) return
        if (!Badges.allowed(a)) return a.askHistory()
        safe("nối lại dịch vụ thông báo") { android.service.notification.NotificationListenerService.requestRebind(android.content.ComponentName(a, BadgeService::class.java)) }
        BadgeService.remember()
    }
}
