package com.hien.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** Bảng nhỏ mở ra từ bong bóng: đọc vài tin gần nhất, trả lời ngay, hoặc sang ứng dụng gốc. */
class BubbleActivity : ComponentActivity() {
    private lateinit var p: Palette
    private lateinit var body: Body
    private var chat: Chat? = null
    private var drafts = HashMap<String, String>()
    private var list: LinearLayout? = null
    private var scroll: ScrollView? = null
    private var heads: FrameLayout? = null
    private var canReply = false
    private val refresh: () -> Unit = { update() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        p = Palette(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false // nền quanh thẻ luôn tối
        }
        val back = FrameLayout(this).apply {
            setBackgroundColor(0x80000000.toInt())
            contentDescription = "Đóng bảng trò chuyện"
            setOnClickListener { finish() }
        }
        body = Body(this)
        back.addView(body, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(back)
        ViewCompat.setOnApplyWindowInsetsListener(back) { v, w ->
            val i = w.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            scroll?.post { scroll?.fullScroll(View.FOCUS_DOWN) }
            WindowInsetsCompat.CONSUMED
        }
        Bubbles.onChange += refresh
        pick(intent)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        pick(i)
    }

    private fun pick(i: Intent) {
        val c = Bubbles.chats.find { it.id == i.getStringExtra("chat") } ?: Bubbles.chats.firstOrNull()
        if (c == null) finish() else open(c)
    }

    override fun onStart() {
        super.onStart()
        chat?.let { Bubbles.viewing = it }
    }

    /** Rời bảng (nút Home, mở ứng dụng khác) thì bảng đóng luôn, bong bóng hiện lại. */
    override fun onStop() {
        super.onStop()
        if (Bubbles.viewing === chat) Bubbles.viewing = null
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        Bubbles.onChange -= refresh
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }

    private fun update() {
        val c = chat ?: return
        if (isFinishing) return
        if (c !in Bubbles.chats) return Bubbles.chats.firstOrNull()?.let(::open) ?: finish()
        if ((c.reply != null || c.demo) != canReply) return open(c)
        fillHeads()
        fillLines()
    }

    private fun open(c: Chat) {
        chat = c
        canReply = c.reply != null || c.demo
        body.removeAllViews()
        heads = FrameLayout(this).also { body.addView(it, lp(MATCH, WRAP)) }
        body.addView(card(c), lp(MATCH, WRAP))
        fillHeads()
        if (Bubbles.viewing !== c) Bubbles.viewing = c else fillLines()
    }

    private fun fillHeads() {
        val h = heads ?: return
        h.removeAllViews()
        if (Bubbles.chats.size < 2) return
        h.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row {
                setPadding(dp(12), dp(8), dp(12), dp(8))
                for (o in Bubbles.chats) addView(FaceView(context, o, if (o === chat) Color.WHITE else 0).apply {
                    contentDescription = o.title + if (o.unread > 0) ", ${o.unread} tin chưa đọc" else ""
                    alpha = if (o === chat || o.unread > 0) 1f else .75f
                    setOnClickListener { if (o !== chat) open(o) }
                }, lp(dp(56), dp(56), r = dp(4)))
            })
        })
    }

    private fun card(c: Chat) = column {
        background = round(p.ground, dp(26).toFloat())
        clipToOutline = true
        isClickable = true // chạm trong thẻ không đóng bảng
        addView(row {
            setPadding(dp(12), dp(10), dp(6), dp(10))
            addView(FaceView(context, c), lp(dp(48), dp(48), r = dp(10)))
            addView(column {
                addView(label(c.title, 17, p.text, Font.bold(context)))
                addView(label(if (c.demo) "Hiên" else Bubbles.label(c.pkg), 13, p.dim), lp(MATCH, WRAP, t = dp(3)))
            }, lp(0, WRAP, 1f))
            if (!c.demo) addView(pill("Mở", p) { Bubbles.enter(this@BubbleActivity, c); finish() }.apply { contentDescription = "Mở trong ${Bubbles.label(c.pkg)}" }, lp(WRAP, dp(44)))
            addView(iconButton(R.drawable.ic_close, p.dim, "Bỏ bong bóng này", p.dark) { Bubbles.drop(c) }, lp(dp(48), dp(48)))
        })
        list = column { gravity = Gravity.BOTTOM; setPadding(dp(14), dp(4), dp(14), dp(10)) }
        scroll = ScrollView(context).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(list) }
        addView(scroll, lp(MATCH, 0, 1f))
        if (canReply) addView(replyBar(c), lp(MATCH, WRAP, l = dp(12), r = dp(12), b = dp(12)))
        else addView(label("${Bubbles.label(c.pkg)} không cho trả lời nhanh. Chạm Mở để nhắn trong ứng dụng.", 14, p.dim, lines = 3), lp(MATCH, WRAP, l = dp(18), t = dp(6), r = dp(18), b = dp(18)))
    }

    private fun replyBar(c: Chat) = row {
        val box = EditText(context).apply {
            setText(drafts[c.id].orEmpty())
            hint = "Nhập tin nhắn"
            setHintTextColor(p.dim)
            setTextColor(p.text)
            textSize = 16f
            typeface = Font.regular(context)
            maxLines = 4
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = round(p.field, dp(22).toFloat())
            setPadding(dp(16), dp(11), dp(16), dp(11))
        }
        addView(box, lp(0, WRAP, 1f))
        box.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) { drafts[c.id] = s.toString() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) {}
        })
        addView(icon(R.drawable.ic_send, p.onAccent, "Gửi").apply {
            background = ripple(p.accent, dp(23).toFloat(), p.dark)
            setPadding(dp(11), dp(11), dp(11), dp(11))
            setOnClickListener {
                val t = box.text.toString().trim()
                if (t.isEmpty()) return@setOnClickListener
                if (Bubbles.send(c, t)) { box.setText("") } else toast(context, "Không gửi được. Chạm Mở để nhắn trong ứng dụng.")
            }
        }, lp(dp(46), dp(46), l = dp(8)))
    }

    private fun fillLines() {
        val c = chat ?: return
        val l = list ?: return
        l.removeAllViews()
        var who: String? = null
        for (m in c.lines) {
            if (c.group && !m.mine && m.who != null && m.who != who) l.addView(label(m.who, 12, p.dim, Font.medium(this)), lp(WRAP, WRAP, l = dp(14), t = dp(10)))
            who = if (m.mine) null else m.who
            l.addView(label(m.text, 16, if (m.mine) p.onAccent else p.text, lines = 40).apply {
                setPadding(dp(14), dp(9), dp(14), dp(9))
                background = round(if (m.mine) p.accent else p.card, dp(19).toFloat())
                maxWidth = resources.displayMetrics.widthPixels * 74 / 100
                setLineSpacing(dp(2).toFloat(), 1f)
            }, lp(WRAP, WRAP, t = dp(5)).apply { gravity = if (m.mine) Gravity.END else Gravity.START })
        }
        c.lines.lastOrNull()?.let { l.addView(label(Time.moment(this, it.at), 12, p.dim), lp(WRAP, WRAP, l = dp(14), t = dp(6), r = dp(14)).apply { gravity = if (it.mine) Gravity.END else Gravity.START }) }
        scroll?.post { scroll?.fullScroll(View.FOCUS_DOWN) }
    }

    /** Hàng mặt người nằm ngay trên thẻ, thẻ cao vừa tầm tay và co lại khi có bàn phím. */
    @SuppressLint("ViewConstructor")
    private class Body(ctx: Context) : LinearLayout(ctx) {
        init {
            orientation = VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        override fun onMeasure(w: Int, h: Int) {
            if (childCount == 2) {
                getChildAt(0).measure(w, 0)
                val room = MeasureSpec.getSize(h) - paddingTop - paddingBottom - getChildAt(0).measuredHeight
                getChildAt(1).layoutParams.height = minOf(dp(440), room).coerceAtLeast(dp(160))
            }
            super.onMeasure(w, h)
        }
    }
}
