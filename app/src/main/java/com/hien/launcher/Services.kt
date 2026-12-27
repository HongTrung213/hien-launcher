package com.hien.launcher

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.accessibility.AccessibilityEvent

/** Số thông báo đang chờ của từng ứng dụng. Khóa là "gói#hồ sơ". */
object Badges {
    @Volatile private var counts: Map<String, Int> = emptyMap()
    val onChange = mutableListOf<() -> Unit>()

    fun of(i: Item): Int = when (i.type) {
        Type.FOLDER -> i.children.distinctBy { "${it.pkg}#${it.serial}" }.sumOf(::of)
        Type.APP -> counts["${i.pkg}#${i.serial}"] ?: 0
        else -> 0
    }

    fun set(m: Map<String, Int>) = Exec.main.post {
        if (m == counts) return@post
        counts = m
        onChange.toList().forEach { it() }
    }

    fun allowed(ctx: Context) = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners").orEmpty()
        .split(':').any { ComponentName.unflattenFromString(it)?.packageName == ctx.packageName }
}

class BadgeService : NotificationListenerService() {
    companion object {
        @android.annotation.SuppressLint("StaticFieldLeak")
        private var live: BadgeService? = null
        fun recount() { live?.soon() }
        val connected get() = live != null
        fun cancel(key: String) { safe("gỡ thông báo đã mở") { live?.cancelNotification(key) } }

        /** Các thông báo đang nằm trên máy cũng được đưa vào lịch sử; cái đã lưu rồi thì sổ tự bỏ qua. */
        fun remember() {
            val s = live ?: return
            if (Prefs.history) safe("đọc thông báo đang có") { s.activeNotifications }?.sortedBy { it.postTime }?.forEach { s.pass(it, Past::posted) }
        }

        /** Vừa bật bong bóng thì dùng luôn các tin mới tới trong nửa giờ qua. */
        fun adopt() {
            val s = live ?: return
            val now = System.currentTimeMillis()
            safe("đọc thông báo đang có") { s.activeNotifications }?.filter { now - it.postTime < 1_800_000 }?.sortedBy { it.postTime }?.forEach { s.pass(it, s::bubble) }
        }
    }

    private val count = Runnable {
        if (Prefs.badges == "none") {
            Badges.set(emptyMap())
            return@Runnable
        }
        val list = safe("đếm thông báo") { activeNotifications } ?: return@Runnable
        val rank = safe("xếp hạng thông báo") { currentRanking }
        val r = Ranking()
        val m = HashMap<String, Int>()
        for (n in list) {
            if (n.isOngoing || n.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
            if (rank != null && rank.getRanking(n.key, r) && !r.canShowBadge()) continue
            m.merge("${n.packageName}#${Apps.serial(n.user)}", n.notification.number.coerceIn(1, 99), Int::plus)
        }
        Badges.set(m)
    }

    /** Thông báo hay đến dồn dập, nên gom lại rồi mới đếm. */
    private fun soon() {
        Exec.main.removeCallbacks(count)
        Exec.main.postDelayed(count, 200)
    }

    /** Cuộc trò chuyện đã tắt tiếng hay đang bật Không làm phiền thì không hiện bong bóng mới. */
    private fun loud(s: StatusBarNotification): Boolean {
        val r = Ranking()
        if (safe("xếp hạng thông báo") { currentRanking.getRanking(s.key, r) } != true) return true
        return r.matchesInterruptionFilter() && r.importance >= android.app.NotificationManager.IMPORTANCE_DEFAULT
    }

    override fun onListenerConnected() { live = this; soon(); adopt(); remember() }
    override fun onListenerDisconnected() { live = null; Badges.set(emptyMap()) }
    override fun onNotificationPosted(s: StatusBarNotification?) {
        soon()
        if (s != null && Prefs.bubble != "none") pass(s, ::bubble)
        if (s != null && Prefs.history) pass(s, Past::posted)
    }

    /** Có ứng dụng chỉ đăng một thông báo "tóm tắt nhóm" mà không có thông báo con; chờ một nhịp rồi mới biết chắc. */
    private fun pass(s: StatusBarNotification, to: (StatusBarNotification, Boolean) -> Unit) {
        if (s.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0) return to(s, false)
        Exec.main.postDelayed({
            val all = safe("đọc nhóm thông báo") { activeNotifications } ?: return@postDelayed
            if (all.any { it.key == s.key && it.postTime == s.postTime } && all.none { it.key != s.key && it.groupKey == s.groupKey }) to(s, true)
        }, 700)
    }

    private fun bubble(s: StatusBarNotification, alone: Boolean) = Bubbles.posted(s, loud(s), alone)

    override fun onNotificationRemoved(s: StatusBarNotification?) {
        soon()
        if (s != null) {
            Bubbles.removed(s.key)
            Past.removed(s.key)
        }
    }
    override fun onDestroy() {
        live = null
        Exec.main.removeCallbacks(count)
        super.onDestroy()
    }
}

/** Chỉ tồn tại để gọi lệnh khóa màn hình; không nhận sự kiện nào. */
class LockService : AccessibilityService() {
    override fun onServiceConnected() { live = this }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(i: Intent?): Boolean {
        live = null
        return super.onUnbind(i)
    }

    companion object {
        @android.annotation.SuppressLint("StaticFieldLeak")
        private var live: LockService? = null
        val ready get() = live != null
        fun lock(): Boolean = Build.VERSION.SDK_INT >= 28 && safe("khóa màn hình") { live?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) } == true
    }
}

private const val RESTRICTED = "\n\nNếu máy báo \"Cài đặt bị hạn chế\": mở Thông tin ứng dụng của Hiên, chạm dấu ba chấm ở góc trên, chọn Cho phép cài đặt bị hạn chế, rồi thử lại."

fun Activity.askLock() {
    if (Build.VERSION.SDK_INT < 28) return toast(this, "Khóa bằng cử chỉ cần Android 9 trở lên")
    confirm("Cho Hiên khóa màn hình", "Android chỉ cho khóa màn hình qua quyền Trợ năng. Ở trang tiếp theo, chọn Hiên rồi bật lên. Hiên không đọc nội dung màn hình.$RESTRICTED", "Mở cài đặt") {
        open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }
}

fun Activity.askBadges() = confirm("Cho Hiên đếm thông báo", "Ở trang tiếp theo, bật Hiên để hiện chấm báo trên biểu tượng. Chấm báo chỉ đếm số thông báo của từng ứng dụng. Nội dung chỉ được đọc khi bạn bật bong bóng chat hoặc lịch sử thông báo.$RESTRICTED", "Mở cài đặt") {
    open(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
}

fun Activity.askChats() = confirm("Cho Hiên nhận tin nhắn mới", "Ở trang tiếp theo, bật Hiên. Bong bóng lấy tin từ thông báo của ứng dụng chat. Bong bóng chỉ giữ tin trong bộ nhớ tạm và không gửi đi đâu.$RESTRICTED", "Mở cài đặt") {
    open(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
}

fun Activity.askHistory() = confirm("Cho Hiên đọc thông báo", "Ở trang tiếp theo, bật Hiên. Từ lúc đó thông báo mới được lưu vào lịch sử, chỉ nằm trên máy này và không gửi đi đâu.$RESTRICTED", "Mở cài đặt") {
    open(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
}

fun Activity.askFloat() = confirm("Cho bong bóng nổi trên ứng dụng khác", "Ở trang tiếp theo, chọn Hiên rồi bật lên. Vài ứng dụng ngân hàng có thể không thích quyền này. Nếu gặp vậy, chọn lại \"Trong Hiên\" và tắt quyền này đi.$RESTRICTED", "Mở cài đặt") {
    open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.fromParts("package", packageName, null)))
}

fun Activity.askUsage() = confirm("Cho Hiên xem thời gian dùng máy", "Ở trang tiếp theo, chọn Hiên rồi bật lên. Số liệu được tính ngay trên máy và không gửi đi đâu.$RESTRICTED", "Mở cài đặt") {
    open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS), "Máy không có trang cài đặt này")
}

/** Những việc gán được cho cử chỉ. */
object Gestures {
    val ACTIONS = listOf("none" to "Không làm gì", "lock" to "Khóa màn hình", "notifications" to "Mở thông báo", "history" to "Xem lịch sử thông báo", "quick" to "Mở cài đặt nhanh",
        "search" to "Mở tìm kiếm", "drawer" to "Mở danh sách ứng dụng", "dock" to "Mở rộng dock", "feed" to "Mở trang bên trái", "tasks" to "Mở việc cần làm", "note" to "Viết ghi chú mới", "weather" to "Xem thời tiết", "wall" to "Đổi hình nền kế tiếp", "app" to "Mở một ứng dụng…")

    fun title(value: String) = if (value.startsWith("app:")) "Mở ${Apps.get(value.substring(4))?.label ?: "ứng dụng đã gỡ"}" else ACTIONS.find { it.first == value }?.second ?: "Không làm gì"
}
