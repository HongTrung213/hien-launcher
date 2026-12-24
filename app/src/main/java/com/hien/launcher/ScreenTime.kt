package com.hien.launcher

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.util.Calendar

/** Thời gian dùng từng ứng dụng, tính trên máy từ nhật ký của Android. */
object ScreenTime {
    class Day(val total: Long, val apps: List<Pair<String, Long>>)
    /** [type] theo UsageEvents.Event: 1 là lên trước, 2 là rời đi, 16 là tắt màn hình. */
    class Mark(val pkg: String, val type: Int, val at: Long)

    fun allowed(c: Context): Boolean = safe("quyền thời gian dùng") {
        val ops = c.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        else @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        mode == AppOpsManager.MODE_ALLOWED
    } ?: false

    /** Mỗi lúc chỉ một ứng dụng ở phía trước: ứng dụng sau lên thì ứng dụng trước thôi tính. */
    fun sum(marks: Iterable<Mark>, from: Long, to: Long, skip: Set<String> = emptySet()): Day {
        val spent = HashMap<String, Long>()
        var pkg = ""
        var since = 0L
        fun stop(at: Long) {
            val a = maxOf(since, from)
            val b = minOf(at, to)
            if (pkg.isNotEmpty() && b > a && pkg !in skip) spent.merge(pkg, b - a, Long::plus)
            pkg = ""
        }
        for (m in marks) when (m.type) {
            1 -> { stop(m.at); pkg = m.pkg; since = m.at }
            2 -> if (m.pkg == pkg) stop(m.at)
            16 -> stop(m.at)
        }
        stop(to)
        return Day(spent.values.sum(), spent.toList().sortedByDescending { it.second })
    }

    /** Hôm nay và hôm qua. Gọi ngoài luồng giao diện. */
    fun read(c: Context, now: Long = System.currentTimeMillis()): Pair<Day, Day>? = safe("thời gian dùng máy") {
        val day = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val today = day.timeInMillis
        day.add(Calendar.DAY_OF_YEAR, -1)
        val before = day.timeInMillis
        val q = c.getSystemService(UsageStatsManager::class.java).queryEvents(before, now)
        val marks = ArrayList<Mark>()
        val e = UsageEvents.Event()
        while (q.hasNextEvent()) {
            q.getNextEvent(e)
            if (e.eventType == 1 || e.eventType == 2 || e.eventType == 16) marks += Mark(e.packageName.orEmpty(), e.eventType, e.timeStamp)
        }
        val skip = setOf(c.packageName, "com.android.systemui")
        sum(marks, today, now, skip) to sum(marks, before, today, skip)
    }

    fun say(ms: Long): String {
        val m = ms / 60_000
        return if (m < 1) "Dưới 1 phút" else if (m < 60) "$m phút" else "${m / 60} giờ" + if (m % 60 == 0L) "" else " ${m % 60} phút"
    }
}
