package com.hien.launcher

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** Bảng trò chuyện khi bong bóng chỉ hiện trong Hiên, hoặc khi không đặt được cửa sổ nổi. */
class BubbleActivity : ComponentActivity() {
    private lateinit var panel: ChatPanel

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply { // nền quanh thẻ luôn tối
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        panel = ChatPanel(this) { finish() }
        panel.setBackgroundColor(0x80000000.toInt())
        setContentView(panel)
        ViewCompat.setOnApplyWindowInsetsListener(panel) { v, w ->
            val i = w.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            panel.toEnd()
            WindowInsetsCompat.CONSUMED
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (!panel.back()) finish() }
        })
        pick(intent)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        pick(i)
    }

    private fun pick(i: Intent) {
        val c = Bubbles.chats.find { it.id == i.getStringExtra("chat") } ?: Bubbles.chats.firstOrNull()
        if (c == null) finish() else panel.open(c)
    }

    override fun onStart() {
        super.onStart()
        panel.resume()
    }

    /** Rời bảng (nút Home, mở ứng dụng khác) thì bảng đóng luôn, bong bóng hiện lại. */
    override fun onStop() {
        super.onStop()
        panel.gone() // từ đây tin mới không được mở lại bảng đang đóng
        finish()
    }

    override fun onDestroy() {
        panel.gone()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }
}
