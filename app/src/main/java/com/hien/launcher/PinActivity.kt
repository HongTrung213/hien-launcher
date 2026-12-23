package com.hien.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.pm.LauncherApps
import android.os.Bundle

/** Ứng dụng khác (ví dụ Chrome) xin thêm lối tắt vào màn hình chính. */
class PinActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val la = getSystemService(LauncherApps::class.java)
        val req = safe("yêu cầu ghim") { la.getPinItemRequest(intent) }
        val s = if (req?.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) safe("lối tắt") { req.shortcutInfo } else null
        if (req == null || s == null || !req.isValid) {
            toast(this, "Hiên không thêm được mục này")
            return finish()
        }
        val name = (s.shortLabel ?: s.longLabel ?: "Lối tắt").toString()
        AlertDialog.Builder(this)
            .setTitle("Thêm “$name” vào màn hình chính?")
            .setPositiveButton("Thêm") { _, _ ->
                if (safe("ghim") { req.accept() } == true) {
                    val serial = Apps.serial(s.userHandle)
                    val item = Item(Type.SHORTCUT, "${s.`package`}/#$serial", name, shortcutId = s.id)
                    val open = LauncherActivity.current
                    if (open != null) open.addShortcut(item) else {
                        val store = LayoutStore(this)
                        // Chưa có bố cục thì để lần mở đầu tiên tự dựng, tránh ghi đè bố cục mặc định
                        if (store.load()) {
                            Grid.place(store.items, item, Prefs.cols, Prefs.rows)
                            store.saveNow()
                        }
                    }
                    toast(this, "Đã thêm “$name”")
                } else toast(this, "Không thêm được lối tắt")
            }
            .setNegativeButton("Thôi", null)
            .setOnDismissListener { finish() }
            .show()
    }
}
