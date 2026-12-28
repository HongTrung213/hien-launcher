package com.hien.launcher

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.content.ContextCompat

/** Bảng mở ra từ bong bóng: đọc tin và xem ảnh, trả lời ngay, bấm nút của ứng dụng gốc, hoặc sang ứng dụng đó. */
@SuppressLint("ViewConstructor")
class ChatPanel(ctx: Context, private val close: () -> Unit) : FrameLayout(ctx) {
    private val p = Palette(ctx)
    private val body = Body(ctx)
    private var chat: Chat? = null
    private val drafts = HashMap<String, String>()
    private var list: LinearLayout? = null
    private var scroll: ScrollView? = null
    private var heads: FrameLayout? = null
    private var photo: View? = null
    private var shape = ""
    private var closed = false
    private val refresh: () -> Unit = { update() }

    init {
        contentDescription = "Đóng bảng trò chuyện"
        setOnClickListener { close() }
        addView(body, LayoutParams(MATCH, MATCH))
        Bubbles.onChange += refresh
    }

    /** Gọi khi bảng biến mất hẳn. */
    fun gone() {
        closed = true
        Bubbles.onChange -= refresh
        if (Bubbles.viewing === chat) Bubbles.viewing = null
    }

    fun resume() { chat?.let { Bubbles.viewing = it } }
    fun toEnd() { scroll?.post { scroll?.fullScroll(FOCUS_DOWN) } }

    /** Đang xem ảnh lớn thì nút Quay lại chỉ đóng ảnh. */
    fun back(): Boolean {
        val v = photo ?: return false
        removeView(v)
        photo = null
        return true
    }

    private fun zoom(b: Bitmap) {
        back()
        photo = FrameLayout(context).apply {
            setBackgroundColor(0xF2000000.toInt())
            contentDescription = "Đóng ảnh"
            addView(ImageView(context).apply { setImageBitmap(b); scaleType = ImageView.ScaleType.FIT_CENTER }, LayoutParams(MATCH, MATCH))
            setOnClickListener { this@ChatPanel.back() }
        }.also { addView(it, LayoutParams(MATCH, MATCH)) }
    }

    /** Đổi thì phải dựng lại phần dưới của thẻ. */
    private fun shapeOf(c: Chat) = "${c.reply != null || c.demo} ${c.actions.map { it.title }}"

    private fun update() {
        val c = chat ?: return
        if (closed) return
        if (c !in Bubbles.chats) return Bubbles.chats.firstOrNull()?.let(::open) ?: close()
        if (shapeOf(c) != shape) return open(c)
        fillHeads()
        fillLines()
    }

    fun open(c: Chat) {
        back()
        chat = c
        shape = shapeOf(c)
        body.removeAllViews()
        heads = FrameLayout(context).also { body.addView(it, lp(MATCH, WRAP)) }
        body.addView(card(c), lp(MATCH, WRAP))
        fillHeads()
        if (Bubbles.viewing !== c) Bubbles.viewing = c else fillLines()
    }

    private fun fillHeads() {
        val h = heads ?: return
        h.removeAllViews()
        if (Bubbles.chats.size < 2) return
        h.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(context.row {
                setPadding(dp(12), dp(8), dp(12), dp(8))
                for (o in Bubbles.chats) addView(FaceView(context, o, if (o === chat) Color.WHITE else 0).apply {
                    contentDescription = o.title + if (o.unread > 0) ", ${o.unread} tin chưa đọc" else ""
                    alpha = if (o === chat || o.unread > 0) 1f else .75f
                    setOnClickListener { if (o !== chat) open(o) }
                }, lp(dp(56), dp(56), r = dp(4)))
            })
        })
    }

    /** Góc nhỏ ở phía người nói, nên nhìn là biết tin của ai mà không cần màu. */
    private fun said(color: Int, mine: Boolean) = android.graphics.drawable.GradientDrawable().apply {
        setColor(color)
        val a = dp(20).toFloat()
        val s = dp(Corner.JOINT).toFloat()
        cornerRadii = if (mine) floatArrayOf(a, a, a, a, s, s, a, a) else floatArrayOf(a, a, a, a, a, a, s, s)
    }

    private fun card(c: Chat) = context.column {
        background = round(p.ground, dp(Corner.SHEET).toFloat())
        clipToOutline = true
        isClickable = true // chạm trong thẻ không đóng bảng
        addView(context.row {
            setPadding(dp(16), dp(12), dp(8), dp(8))
            addView(FaceView(context, c), lp(dp(48), dp(48), r = dp(12)))
            addView(context.column {
                addView(context.label(c.title, 18, p.text, Font.bold(context)))
                addView(context.label(if (c.demo) "Hiên" else Bubbles.label(c.pkg), 14, p.dim), lp(MATCH, WRAP, t = dp(3)))
            }, lp(0, WRAP, 1f))
            if (!c.demo) addView(context.pill("Mở", p) { Bubbles.enter(context, c); close() }.apply { contentDescription = "Mở trong ${Bubbles.label(c.pkg)}" }, lp(WRAP, dp(48)))
            addView(context.iconButton(R.drawable.ic_close, p.dim, "Bỏ bong bóng này", p.dark) { Bubbles.drop(c) }, lp(dp(48), dp(48)))
        })
        list = context.column { gravity = Gravity.BOTTOM; setPadding(dp(14), dp(4), dp(14), dp(10)) }
        scroll = ScrollView(context).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(list) }
        addView(scroll, lp(MATCH, 0, 1f))
        val canReply = c.reply != null || c.demo
        // Thông báo không cho thả cảm xúc lên một tin, nên biểu tượng được gửi đi như một tin nhắn
        if (canReply || c.actions.isNotEmpty()) addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(context.row {
                setPadding(dp(12), 0, dp(12), dp(8))
                for (a in c.actions) addView(context.pill(a.title.toString(), p) { if (!Bubbles.press(a)) toast(context, "Ứng dụng không nhận nút này") }, lp(WRAP, dp(48), r = dp(8)))
                if (canReply) for (e in EMOJI) addView(context.label(e, 24, p.text).apply {
                    gravity = Gravity.CENTER
                    contentDescription = "Gửi $e"
                    background = context.ripple(p.card, dp(Corner.INNER).toFloat(), p.dark)
                    springy(.88f)
                    setOnClickListener { say(c, e) }
                }, lp(dp(48), dp(48), r = dp(8)))
            })
        }, lp(MATCH, WRAP))
        if (canReply) addView(replyBar(c), lp(MATCH, WRAP, l = dp(12), r = dp(12), b = dp(12)))
        else addView(context.label("${Bubbles.label(c.pkg)} không cho trả lời nhanh. Chạm Mở để nhắn trong ứng dụng.", 14, p.dim, lines = 3), lp(MATCH, WRAP, l = dp(18), t = dp(6), r = dp(18), b = dp(18)))
    }

    private fun replyBar(c: Chat) = context.row {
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
            background = round(p.card, dp(Corner.CARD).toFloat())
            setPadding(dp(18), dp(13), dp(18), dp(13))
        }
        addView(box, lp(0, WRAP, 1f))
        box.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) { drafts[c.id] = s.toString() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) {}
        })
        addView(context.icon(R.drawable.ic_send, p.onAccent, "Gửi").apply {
            background = context.ripple(p.accent, dp(Corner.PILL).toFloat(), p.dark)
            springy(.9f)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener {
                val t = box.text.toString().trim()
                if (t.isEmpty()) return@setOnClickListener
                if (say(c, t)) box.setText("")
            }
        }, lp(dp(48), dp(48), l = dp(8)))
    }

    private fun fillLines() {
        val c = chat ?: return
        val l = list ?: return
        l.removeAllViews()
        var who: String? = null
        for (m in c.lines) {
            if (c.group && !m.mine && m.who != null && m.who != who) l.addView(context.label(m.who, 12, p.dim, Font.medium(context)), lp(WRAP, WRAP, l = dp(14), t = dp(10)))
            who = if (m.mine) null else m.who
            val side = if (m.mine) Gravity.END else Gravity.START
            m.picture?.let { b ->
                val w = minOf(resources.displayMetrics.widthPixels * 62 / 100, dp(260))
                val h = (w.toLong() * b.height / b.width.coerceAtLeast(1)).toInt().coerceIn(dp(80), dp(300))
                l.addView(ImageView(context).apply {
                    setImageBitmap(b)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = round(p.card, dp(20).toFloat()) // góc phải đều nhau thì Android mới cắt được ảnh
                    clipToOutline = true
                    contentDescription = "Xem ảnh"
                    setOnClickListener { zoom(b) }
                }, lp(w, h, t = dp(6)).apply { gravity = side })
            }
            if (m.text.isNotEmpty() || m.picture == null) l.addView(context.label(m.said, 16, if (m.mine) p.onAccent else p.text, lines = 60).apply {
                setPadding(dp(16), dp(10), dp(16), dp(10))
                background = said(if (m.mine) p.accent else p.card, m.mine)
                maxWidth = resources.displayMetrics.widthPixels * 74 / 100
                setLineSpacing(dp(2).toFloat(), 1f)
                setOnLongClickListener {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Tin nhắn", m.said))
                    toast(context, "Đã chép tin nhắn")
                    true
                }
            }, lp(WRAP, WRAP, t = dp(6)).apply { gravity = side })
        }
        c.lines.lastOrNull()?.let { l.addView(context.label(Time.moment(context, it.at), 12, p.dim), lp(WRAP, WRAP, l = dp(14), t = dp(6), r = dp(14)).apply { gravity = if (it.mine) Gravity.END else Gravity.START }) }
        toEnd()
    }

    private fun say(c: Chat, t: String): Boolean {
        val ok = Bubbles.send(c, t)
        if (!ok) toast(context, "Không gửi được. Chạm Mở để nhắn trong ứng dụng.")
        return ok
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

    private companion object { val EMOJI = listOf("👍", "❤️", "😂", "😮", "😢", "🙏") }
}

/** Bảng trò chuyện đặt trong cửa sổ nổi, dùng khi bong bóng nổi trên mọi ứng dụng. */
class PanelWindow(private val ctx: Context) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val panel = ChatPanel(ctx) { close() }
    private var on = false
    private val frame = @SuppressLint("ViewConstructor") object : FrameLayout(ctx) {
        override fun dispatchKeyEvent(e: KeyEvent): Boolean {
            if (e.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e)
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled && !panel.back()) close()
            return true
        }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); panel.toEnd() }
    }
    /** Bấm Home hay nút ứng dụng gần đây thì bảng đóng lại. */
    private val homeKey = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) = close() }

    fun show(c: Chat) {
        frame.addView(panel, FrameLayout.LayoutParams(MATCH, MATCH))
        wm.addView(frame, WindowManager.LayoutParams(MATCH, MATCH, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_DIM_BEHIND, PixelFormat.TRANSLUCENT).apply {
            dimAmount = .5f
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
            title = "Bảng trò chuyện Hiên"
        })
        on = true
        @Suppress("DEPRECATION")
        safe("theo dõi nút Home") { ContextCompat.registerReceiver(ctx, homeKey, IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS), ContextCompat.RECEIVER_EXPORTED) }
        panel.open(c)
    }

    fun close() {
        if (!on) return
        on = false
        safe("bỏ theo dõi nút Home") { ctx.unregisterReceiver(homeKey) }
        safe("đóng bảng nổi") { wm.removeViewImmediate(frame) }
        Bubbles.shutBy(this)
        panel.gone()
    }
}
