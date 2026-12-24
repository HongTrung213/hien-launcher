package com.hien.launcher

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import java.util.Calendar

/**
 * Báo giờ cho việc cần làm. Chỉ đặt đúng một chuông hệ thống cho lần báo sớm nhất;
 * tới giờ thì báo mọi việc đã đến hạn rồi đặt chuông kế tiếp, nên không bao giờ có chuông mồ côi.
 */
object Reminders {
    private const val CHANNEL = "nhac-viec"
    private const val SNOOZE = 10 * 60_000L
    private lateinit var ctx: Context

    fun init(c: Context) { ctx = c }

    private val manager get() = ctx.getSystemService(NotificationManager::class.java)
    private fun intent(action: String, id: Int = 0) = PendingIntent.getBroadcast(ctx, id,
        Intent(ctx, ReminderReceiver::class.java).setAction(action).putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Máy cho báo đúng phút hay chỉ báo áng chừng. */
    fun exact() = Build.VERSION.SDK_INT < 31 || safe("quyền báo đúng giờ") { ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() } == true

    fun schedule() {
        safe("đặt giờ nhắc") {
            val am = ctx.getSystemService(AlarmManager::class.java)
            val pi = intent("ring")
            val at = Notebook.tasks.map { it.ring }.filter { it > 0 }.minOrNull() ?: return@safe am.cancel(pi)
            if (exact()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** Báo mọi việc đã tới giờ, kể cả những việc lỡ giờ khi máy tắt. */
    fun ring(now: Long = System.currentTimeMillis()) {
        Notebook.load()
        val due = Notebook.tasks.filter { it.ring in 1..now }
        for (t in due) {
            val was = t.ring
            t.snooze = 0
            if (t.at in 1..now) {
                t.rung = t.at
                if (t.repeat != Repeat.NONE) t.at = t.repeat.next(t.base, now)
            }
            show(t, was)
        }
        if (due.isEmpty()) schedule() else Notebook.save()
    }

    private fun show(t: Notebook.Task, at: Long) {
        safe("báo việc") {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Nhắc việc", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Báo khi tới giờ của một việc cần làm"
                enableVibration(true)
            })
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, LauncherActivity::class.java).setAction(LauncherActivity.SHOW_TASKS), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            fun act(icon: Int, title: String, what: String) = Notification.Action.Builder(Icon.createWithResource(ctx, icon), title, intent(what, t.id)).build()
            manager.notify(t.id, Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_bell)
                .setColor(0xFF1F5FBF.toInt())
                .setContentTitle(t.text)
                .setContentText(Time.moment(ctx, at) + if (t.repeat == Repeat.NONE) "" else ", ${t.repeat.title.lowercase(VI)}")
                .setStyle(Notification.BigTextStyle().setBigContentTitle(t.text))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setWhen(at).setShowWhen(true)
                .setAutoCancel(true)
                .setContentIntent(open)
                .addAction(act(R.drawable.ic_check, "Đã xong", "done"))
                .addAction(act(R.drawable.ic_clock, "10 phút nữa", "snooze"))
                .build())
        }
    }

    fun dismiss(t: Notebook.Task) { safe("gỡ thông báo") { manager.cancel(t.id) } }

    fun handle(action: String?, id: Int, now: Long = System.currentTimeMillis()) {
        Notebook.load()
        val t = Notebook.tasks.find { it.id == id }
        when (action) {
            "done" -> if (t != null) {
                // Việc lặp đã được dời sang lần sau ngay khi báo
                if (t.repeat == Repeat.NONE) t.finish(now) else t.snooze = 0
                dismiss(t)
                Notebook.save()
            }
            "snooze" -> if (t != null) {
                t.snooze = now + SNOOZE
                dismiss(t)
                Notebook.save()
            }
            else -> ring(now)
        }
    }

    /** Hỏi quyền đúng lúc cần: khi việc đầu tiên có giờ nhắc. */
    fun ask(a: Activity) {
        if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            if (!Prefs.sp.getBoolean("askedNotify", false) || a.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                Prefs.set("askedNotify", true)
                a.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), LauncherActivity.REQ_NOTIFY)
            } else openNotify(a)
        } else if (!manager.areNotificationsEnabled()) openNotify(a)
    }

    val muted get() = !manager.areNotificationsEnabled()

    fun openNotify(a: Activity) = a.confirm("Thông báo của Hiên đang tắt", "Bật lên thì Hiên mới báo được khi tới giờ của một việc.", "Mở cài đặt") {
        a.open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.packageName))
    }
}

/** Nhận chuông, nút trên thông báo, và các dịp phải đặt lại chuông: mở máy, đổi giờ, nâng cấp ứng dụng. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        safe("nhắc việc") { Reminders.handle(i.action, i.getIntExtra("id", 0)) }
    }
}

/** Câu giờ hẹn ngắn gọn: "Hôm nay 15:30", "Thứ Sáu 25/12, 08:00". */
fun Time.moment(ctx: Context, ms: Long, now: Long = System.currentTimeMillis()): String {
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    val t = Calendar.getInstance().apply { timeInMillis = now }
    fun same() = t.get(Calendar.YEAR) == c.get(Calendar.YEAR) && t.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)
    val h = clock(ctx, c)
    if (same()) return "Hôm nay $h"
    t.add(Calendar.DAY_OF_YEAR, 1)
    if (same()) return "Ngày mai $h"
    t.add(Calendar.DAY_OF_YEAR, -2)
    if (same()) return "Hôm qua $h"
    val year = if (c.get(Calendar.YEAR) == t.get(Calendar.YEAR)) "" else "/${c.get(Calendar.YEAR)}"
    return "${weekday(c)} ${c.get(Calendar.DAY_OF_MONTH)}/${c.get(Calendar.MONTH) + 1}$year, $h"
}
