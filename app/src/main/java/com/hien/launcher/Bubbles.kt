package com.hien.launcher

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import kotlin.math.hypot

/** Một cuộc trò chuyện đang có thông báo. Chỉ nằm trong bộ nhớ tạm, không ghi ra đĩa. */
class Chat(val id: String, val pkg: String, val serial: Long) {
    class Line(val text: String, val who: String?, val at: Long, val mine: Boolean = false)

    var title = ""
    var group = false
    var lines = emptyList<Line>()
    var unread = 0
    var face: Bitmap? = null
    var icon: Bitmap? = null
    var open: PendingIntent? = null
    var reply: NotificationCompat.Action? = null
    /** Khóa của thông báo gốc; bỏ trống ở bong bóng thử. */
    var note = ""
    var autoCancel = false
    var stamp = 0L
    val demo get() = note.isEmpty()
    val app get() = Apps.all.find { it.pkg == pkg && Apps.serial(it.user) == serial }
}

/**
 * Bong bóng chat dựng từ thông báo của các ứng dụng nhắn tin. Không dùng quyền Trợ năng.
 * Kiểu "home" chỉ hiện trong màn hình Hiên nên không cần thêm quyền; kiểu "all" nổi trên mọi ứng dụng.
 */
object Bubbles {
    private lateinit var ctx: Context
    val chats = mutableListOf<Chat>()
    val onChange = mutableListOf<() -> Unit>()

    /** Bảng trò chuyện đang mở thì bong bóng nhường chỗ. */
    var viewing: Chat? = null
        set(v) {
            field = v
            v?.unread = 0
            changed()
        }

    /** Đang ở trong ứng dụng cần yên tĩnh (ngân hàng). */
    private var quiet = false
    private var stack: BubbleStack? = null
    private var host: BubbleHost? = null

    /** Tin cuối đã hiện của mỗi cuộc, để bong bóng vừa bỏ không bật lại vì ứng dụng làm mới thông báo cũ. */
    private val last = object : LinkedHashMap<String, String>(16, .75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>?) = size > 200
    }

    fun init(c: Context) { ctx = c }

    fun canFloat(c: Context) = Settings.canDrawOverlays(c)
    private val floating get() = Prefs.bubble == "all" && canFloat(ctx)

    // Nhận thông báo

    /** Các ứng dụng nhắn tin quen dùng ở Việt Nam; ứng dụng khác được thêm khi có thông báo dạng trò chuyện. */
    val KNOWN = setOf("com.zing.zalo", "com.facebook.orca", "com.facebook.mlite", "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram",
        "com.viber.voip", "com.whatsapp", "com.whatsapp.w4b", "jp.naver.line.android", "com.instagram.android", "com.discord", "com.skype.raider", "com.microsoft.teams",
        "com.Slack", "org.thoughtcrime.securesms", "com.tencent.mm", "com.kakao.talk", "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms", "com.android.messaging")
    /** Những ứng dụng chỉ để nhắn tin: thông báo thường của chúng cũng là tin nhắn. */
    private val PURE = setOf("com.zing.zalo", "com.facebook.orca", "com.facebook.mlite", "org.telegram.messenger", "org.telegram.messenger.web", "com.viber.voip", "com.whatsapp", "com.whatsapp.w4b", "jp.naver.line.android")
    private val NOT_CHAT = setOf(Notification.CATEGORY_CALL, Notification.CATEGORY_PROGRESS, Notification.CATEGORY_SERVICE, Notification.CATEGORY_TRANSPORT,
        Notification.CATEGORY_SYSTEM, Notification.CATEGORY_ERROR, Notification.CATEGORY_ALARM, Notification.CATEGORY_PROMO, "missed_call")
    private val COUNTED = Regex("\\s*\\(\\d+[^)]*\\)$")

    fun posted(s: StatusBarNotification, loud: Boolean = true) {
        if (Prefs.bubble == "none" || s.packageName == ctx.packageName || s.packageName in Prefs.bubbleOff) return
        safe("đọc tin nhắn") { read(s, loud) }
    }

    private fun read(s: StatusBarNotification, loud: Boolean) {
        val n = s.notification
        if (s.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0 || n.category in NOT_CHAT) return
        val style = safe("kiểu trò chuyện") { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }
        if (style == null && n.category != Notification.CATEGORY_MESSAGE && s.packageName !in PURE) return
        val said = style?.messages.orEmpty().map { m ->
            val mine = m.person == null || (m.person?.name != null && m.person?.name == style?.user?.name)
            Chat.Line(m.text?.toString()?.ifBlank { null } ?: if (m.dataMimeType?.startsWith("image/") == true) "[Hình ảnh]" else "[Tệp đính kèm]", m.person?.name?.toString(), m.timestamp, mine)
        }
        val x = n.extras
        val name = x.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val title = (style?.conversationTitle?.toString() ?: said.lastOrNull { !it.mine }?.who ?: name).replace(COUNTED, "").ifBlank { label(s.packageName) }
        val fresh = said.ifEmpty {
            val t = (x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x.getCharSequence(Notification.EXTRA_TEXT))?.toString()
            if (t.isNullOrBlank()) return
            listOf(Chat.Line(t, null, if (n.`when` > 0) n.`when` else s.postTime))
        }

        val serial = Apps.serial(s.user)
        val thread = if (n.shortcutId != null) n.shortcutId else if (said.isNotEmpty()) s.key else "${s.key}/$title"
        val id = "${s.packageName}#$serial/$thread"
        val old = chats.find { it.id == id }
        val tail = fresh.last()
        val mark = "${tail.at.takeIf { said.isNotEmpty() } ?: 0}|${tail.text}"
        val isNew = last[id] != mark
        if (old == null && (!isNew || tail.mine || !loud)) return
        last[id] = mark
        if (s.packageName !in KNOWN && s.packageName !in Prefs.bubbleSeen) Prefs.set("bubbleSeen", Prefs.bubbleSeen + s.packageName)

        val c = old ?: Chat(id, s.packageName, serial)
        val before = c.lines.lastOrNull()?.at ?: 0
        c.title = title
        c.group = style?.isGroupConversation == true
        c.note = s.key
        c.stamp = s.postTime
        c.open = n.contentIntent
        c.autoCancel = n.flags and Notification.FLAG_AUTO_CANCEL != 0
        c.reply = replyOf(n)
        // Thông báo kiểu trò chuyện mang sẵn vài tin trước; loại thường chỉ có một tin nên phải nối dần
        c.lines = (if (said.isNotEmpty()) said + c.lines.filter { it.mine && it.at > tail.at } else if (isNew) c.lines + tail else c.lines).takeLast(30)
        if (isNew && !tail.mine && c !== viewing) c.unread += if (old == null || said.isEmpty()) 1 else said.count { !it.mine && it.at > before }.coerceAtLeast(1)
        chats.remove(c)
        chats.add(0, c)
        picture(c, n, style)
        if (isNew && !tail.mine) {
            changed(c)
            lookAround()
        } else changed()
    }

    private fun replyOf(n: Notification): NotificationCompat.Action? {
        val plain = (0 until NotificationCompat.getActionCount(n)).mapNotNull { NotificationCompat.getAction(n, it) }
        // Vài ứng dụng chỉ khai nút trả lời cho đồng hồ
        return (plain + NotificationCompat.WearableExtender(n).actions).firstOrNull { a -> a.actionIntent != null && a.remoteInputs?.any { it.allowFreeFormInput } == true }
    }

    private fun picture(c: Chat, n: Notification, style: NotificationCompat.MessagingStyle?) {
        val who = style?.messages?.lastOrNull { it.person != null }?.person?.icon
        Exec.icons.execute {
            val d: Drawable? = (if (c.group) null else who?.let { safe("ảnh người gửi") { it.loadDrawable(ctx) } })
                ?: safe("ảnh cuộc trò chuyện") { n.getLargeIcon()?.loadDrawable(ctx) }
                ?: who?.let { safe("ảnh người gửi") { it.loadDrawable(ctx) } }
            val b = d?.let { safe("vẽ ảnh") { square(it) } }
            Exec.main.post { if (b != null) { c.face = b; changed() } }
        }
        badge(c)
    }

    private fun badge(c: Chat) {
        if (c.icon == null) c.app?.let { a -> IconCache.load(a.key) { c.icon = it; changed() } }
    }

    private fun square(d: Drawable): Bitmap {
        val s = ctx.dp(68)
        return Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888).also {
            val w = d.intrinsicWidth.coerceAtLeast(1)
            val h = d.intrinsicHeight.coerceAtLeast(1)
            val k = s / minOf(w, h).toFloat()
            val x = ((s - w * k) / 2).toInt()
            val y = ((s - h * k) / 2).toInt()
            d.setBounds(x, y, s - x, s - y)
            d.draw(Canvas(it))
        }
    }

    fun label(pkg: String) = Apps.all.find { it.pkg == pkg }?.label ?: safe("tên ứng dụng") { ctx.packageManager.let { it.getApplicationLabel(it.getApplicationInfo(pkg, 0)).toString() } } ?: pkg

    /** Đọc tin ở ứng dụng gốc thì thông báo mất, bong bóng cũng nên mất. Chờ một nhịp vì có ứng dụng gỡ ra rồi báo lại ngay. */
    fun removed(key: String) {
        val at = chats.filter { it.note == key }.associate { it.id to it.stamp }
        if (at.isEmpty()) return
        Exec.main.postDelayed({
            if (chats.removeAll { it !== viewing && at[it.id] == it.stamp }) changed()
        }, 700)
    }

    // Việc người dùng làm

    /** Gửi câu trả lời qua đúng nút trả lời của ứng dụng gốc. */
    fun send(c: Chat, text: String): Boolean {
        val now = System.currentTimeMillis()
        if (c.demo) {
            c.lines += listOf(Chat.Line(text, null, now, true), Chat.Line("Đây chỉ là bong bóng thử nên tin không gửi đi đâu.", null, now + 1))
            changed()
            return true
        }
        val a = c.reply ?: return false
        val ok = safe("trả lời") {
            val i = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            val all = a.remoteInputs!!
            RemoteInput.addResultsToIntent(all, i, Bundle().apply { for (r in all) if (r.allowFreeFormInput) putCharSequence(r.resultKey, text) })
            RemoteInput.setResultsSource(i, RemoteInput.SOURCE_FREE_FORM_INPUT)
            a.actionIntent!!.send(ctx, 0, i)
        } != null
        if (ok) {
            c.lines = c.lines + Chat.Line(text, null, now, true)
            changed()
        }
        return ok
    }

    /** Mở đúng cuộc trò chuyện trong ứng dụng gốc, như chạm vào thông báo. */
    fun enter(from: Context, c: Chat) {
        val ok = safe("mở cuộc trò chuyện") {
            val o = ActivityOptions.makeBasic()
            if (Build.VERSION.SDK_INT >= 34) o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            c.open!!.send(from, 0, null, null, null, null, o.toBundle())
        } != null
        if (!ok) c.app?.let { Apps.launch(null, it.key) }
        if (ok && c.autoCancel) BadgeService.cancel(c.note)
        drop(c)
    }

    fun drop(c: Chat) {
        if (viewing === c) viewing = null
        chats.remove(c)
        changed()
    }

    fun clear() { chats.clear(); changed() }

    fun demo() {
        chats.removeAll { it.demo }
        chats.add(0, Chat("thu", ctx.packageName, 0).apply {
            title = "Bong bóng thử"
            lines = listOf(Chat.Line("Chạm vào để mở, giữ và kéo để dời chỗ. Kéo xuống dấu X để bỏ.", null, System.currentTimeMillis()))
            unread = 1
        })
        badge(chats[0])
        changed(chats[0])
    }

    // Ứng dụng cần yên tĩnh

    private val BANKS = setOf("com.VCB", "com.vietinbank.ipay", "com.vnpay.bidv", "com.vnpay.Agribank3g", "vn.com.techcombank.bb.app", "com.mbmobile", "com.tpb.mb.gprsandroid",
        "mobile.acb.com.vn", "com.vnpay.vpbankonline", "com.vib.myvib2", "com.mservice.momotransfer", "vn.com.vng.zalopay", "com.vnid")

    /** Nhận ra ứng dụng ngân hàng, ví và định danh theo gói hoặc theo tên. */
    fun isBank(pkg: String, name: String) = pkg in BANKS || VietText.plain(name).let { n ->
        "bank" in n || "ngan hang" in n || "vneid" in n || "vietinbank" in n || n == "momo" || "zalopay" in n || pkg.contains("bank", true)
    }

    /** Người dùng sửa được: gói nằm trong [Prefs.bubbleFlip] thì ngược với phần tự nhận ra. */
    fun isQuiet(pkg: String, name: String = label(pkg)) = isBank(pkg, name) != (pkg in Prefs.bubbleFlip)

    /** Gọi ngay trước khi mở một ứng dụng từ Hiên: gỡ cửa sổ nổi trước khi ứng dụng kịp lên. */
    fun leaving(pkg: String) {
        if (!floating) return
        quiet = isQuiet(pkg)
        sync()
    }

    fun home() {
        quiet = false
        sync()
    }

    /** Có quyền xem thời gian dùng thì biết được ứng dụng đang mở, kể cả khi nó không mở từ Hiên. */
    private fun lookAround() {
        if (!floating || !ScreenTime.allowed(ctx)) return
        Exec.io.execute {
            val front = safe("ứng dụng đang mở") {
                val now = System.currentTimeMillis()
                val q = ctx.getSystemService(UsageStatsManager::class.java).queryEvents(now - 3_600_000, now)
                val e = UsageEvents.Event()
                var pkg: String? = null
                while (q.hasNextEvent()) { q.getNextEvent(e); if (e.eventType == 1) pkg = e.packageName }
                pkg
            } ?: return@execute
            Exec.main.post { quiet = front != ctx.packageName && isQuiet(front); sync() }
        }
    }

    // Hiện bong bóng

    private fun changed(news: Chat? = null) {
        sync()
        if (news != null && news !== viewing) stack?.tell(news)
        onChange.toList().forEach { it() }
    }

    fun sync() {
        if (Prefs.bubble == "none") { chats.clear(); last.clear() }
        val home = LauncherActivity.current
        val want: Any? = when {
            chats.isEmpty() || viewing != null -> null
            floating -> if (quiet) null else ctx
            else -> home?.root
        }
        if (host?.place !== want) {
            stack?.gone()
            stack = null
            host = null
            if (want != null) safe("đặt bong bóng") {
                val h = if (want === ctx) WindowHost(ctx) else RootHost(home!!)
                val s = BubbleStack(if (want === ctx) ctx else home!!, h)
                s.show()
                host = h
                stack = s
            }
        }
        stack?.refresh()
    }

    /** Màn hình chính sắp bị hủy: gỡ bong bóng khỏi nó, bản mới dựng xong sẽ nhận lại. */
    fun lost(root: View) {
        if (host?.place !== root) return
        stack?.gone()
        stack = null
        host = null
    }

    /** Đổi cỡ thì dựng lại bong bóng. */
    fun rebuild() {
        stack?.gone()
        stack = null
        host = null
        sync()
    }

    val shown get() = stack?.head
}

/** Nơi chứa bong bóng: trong màn hình Hiên, hoặc cửa sổ nổi trên mọi ứng dụng. */
interface BubbleHost {
    val place: Any
    fun size(): Point
    val top: Int
    val bottom: Int
    fun add(v: View, w: Int, h: Int, touch: Boolean)
    fun move(v: View, x: Int, y: Int)
    fun remove(v: View)
}

class RootHost(private val a: LauncherActivity) : BubbleHost {
    override val place: Any = a.root
    override fun size() = Point(a.root.width, a.root.height).also { if (it.x == 0) a.resources.displayMetrics.let { m -> it.set(m.widthPixels, m.heightPixels) } }
    override val top get() = a.insetTop
    override val bottom get() = a.insetBottom
    // Nằm dưới ngăn ứng dụng và các lớp phủ
    override fun add(v: View, w: Int, h: Int, touch: Boolean) = a.root.addView(v, a.bubbleLevel, FrameLayout.LayoutParams(w, h, Gravity.TOP or Gravity.LEFT))
    override fun move(v: View, x: Int, y: Int) { v.translationX = x.toFloat(); v.translationY = y.toFloat() }
    override fun remove(v: View) = a.root.removeView(v)
}

class WindowHost(private val ctx: Context) : BubbleHost {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    override val place: Any = ctx
    @Suppress("DEPRECATION")
    override fun size() = if (Build.VERSION.SDK_INT >= 30) wm.maximumWindowMetrics.bounds.let { Point(it.width(), it.height()) } else Point().also { wm.defaultDisplay.getRealSize(it) }
    override val top get() = ctx.dp(32)
    override val bottom get() = ctx.dp(48)

    override fun add(v: View, w: Int, h: Int, touch: Boolean) {
        val f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            if (touch) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        wm.addView(v, WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, f, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            title = "Bong bóng chat Hiên"
        })
    }

    override fun move(v: View, x: Int, y: Int) {
        val l = v.layoutParams as? WindowManager.LayoutParams ?: return
        l.x = x
        l.y = y
        if (v.isAttachedToWindow || v.parent != null) safe("dời bong bóng") { wm.updateViewLayout(v, l) }
    }

    override fun remove(v: View) { safe("gỡ bong bóng") { wm.removeViewImmediate(v) } }
}

/** Vẽ mặt một cuộc trò chuyện: ảnh tròn (hoặc chữ đầu), kèm biểu tượng ứng dụng ở góc. */
class FacePaint(private val ctx: Context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pic = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val letter = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Font.bold(ctx); color = -1 }

    fun draw(c: Canvas, chat: Chat, x: Float, y: Float, r: Float, app: Boolean, shadow: Boolean = false) {
        val ring = ctx.dp(2).toFloat()
        fill.color = -1
        if (shadow) fill.setShadowLayer(ctx.dp(5).toFloat(), 0f, ctx.dp(2).toFloat(), 0x55000000) else fill.clearShadowLayer()
        c.drawCircle(x, y, r, fill)
        fill.clearShadowLayer()
        val b = chat.face
        if (b != null) circle(c, b, x, y, r - ring) else {
            fill.color = Palette.ACCENTS[(chat.title.hashCode() and 0xffff) % Palette.ACCENTS.size].light
            c.drawCircle(x, y, r - ring, fill)
            letter.textSize = r * .85f
            c.drawText(chat.title.firstOrNull { it.isLetterOrDigit() }?.uppercase(VI) ?: "?", x, y + r * .3f, letter)
        }
        val i = chat.icon
        if (app && i != null) {
            val s = r * .36f
            c.drawBitmap(i, null, android.graphics.RectF(x + r * .72f - s, y + r * .72f - s, x + r * .72f + s, y + r * .72f + s), pic)
        }
    }

    private fun circle(c: Canvas, b: Bitmap, x: Float, y: Float, r: Float) {
        pic.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(2 * r / b.width, 2 * r / b.height); postTranslate(x - r, y - r) })
        }
        c.drawCircle(x, y, r, pic)
        pic.shader = null
    }
}

@SuppressLint("ViewConstructor")
class FaceView(ctx: Context, private val chat: Chat, private val ring: Int = 0) : View(ctx) {
    private val face = FacePaint(ctx)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ctx.dp(2.5).toFloat(); color = ring }
    override fun onDraw(c: Canvas) {
        val r = minOf(width, height) / 2f
        face.draw(c, chat, width / 2f, height / 2f, r - dp(4), true)
        if (ring != 0) c.drawCircle(width / 2f, height / 2f, r - dp(1.5), line)
    }
}

/** Bong bóng nổi: bám mép màn hình, kéo được, chạm để mở. Nhiều cuộc trò chuyện thì chồng lên nhau. */
class BubbleStack(private val ctx: Context, private val host: BubbleHost) {
    private val p = Palette(ctx)
    private val r = ctx.dp(Prefs.bubbleSize) / 2
    private val pad = ctx.dp(8)
    private val side = 2 * (r + pad)
    val head = Head()
    private val bin = FrameLayout(ctx).apply {
        background = round(0xCC20242B.toInt(), ctx.dp(32).toFloat(), 0x66FFFFFF, ctx.dp(1.5))
        addView(ctx.icon(R.drawable.ic_close, -1), FrameLayout.LayoutParams(ctx.dp(28), ctx.dp(28), Gravity.CENTER))
        alpha = 0f
    }
    private var note: TextView? = null
    private var atX = 0
    private var atY = 0
    private var slide: ValueAnimator? = null
    private val hush = Runnable { hideNote() }

    fun show() {
        host.add(bin, ctx.dp(64), ctx.dp(64), false)
        host.add(head, side, side, true)
        rest()
    }

    fun gone() {
        slide?.cancel()
        Exec.main.removeCallbacks(hush)
        note?.let(host::remove)
        note = null
        host.remove(head)
        host.remove(bin)
    }

    fun refresh() {
        val n = Bubbles.chats.sumOf { it.unread }
        val c = Bubbles.chats.firstOrNull() ?: return
        head.contentDescription = "Bong bóng chat ${c.title}" + if (n > 0) ", $n tin chưa đọc" else ""
        head.invalidate()
    }

    private fun low(): Int = (host.size().y - host.bottom - side - ctx.dp(8)).coerceAtLeast(host.top)

    /** Về chỗ đã nhớ ở mép màn hình. */
    fun rest() {
        val s = host.size()
        atX = if (Prefs.bubbleRight) s.x - side + pad / 2 else -pad / 2
        atY = (host.top + (low() - host.top) * Prefs.bubbleY / 1000).coerceIn(host.top, low())
        host.move(head, atX, atY)
        host.move(bin, (s.x - ctx.dp(64)) / 2, s.y - host.bottom - ctx.dp(96))
    }

    private fun toEdge() {
        val s = host.size()
        val right = atX + side / 2 > s.x / 2
        Prefs.set("bubbleRight", right)
        Prefs.set("bubbleY", (atY.coerceIn(host.top, low()) - host.top) * 1000 / (low() - host.top).coerceAtLeast(1))
        val x0 = atX
        val y0 = atY
        val x1 = if (right) s.x - side + pad / 2 else -pad / 2
        val y1 = atY.coerceIn(host.top, low())
        slide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220
            interpolator = EASE
            addUpdateListener {
                val f = it.animatedValue as Float
                atX = (x0 + (x1 - x0) * f).toInt()
                atY = (y0 + (y1 - y0) * f).toInt()
                host.move(head, atX, atY)
            }
            start()
        }
    }

    /** Dòng xem trước cạnh bong bóng, tự biến mất sau vài giây. */
    fun tell(c: Chat) {
        if (!Prefs.bubblePeek || head.dragging) return
        val l = c.lines.lastOrNull() ?: return
        hideNote()
        val s = host.size()
        val v = ctx.label(android.text.SpannableStringBuilder(c.title).apply {
            setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, length, 0)
            append("\n").append(if (c.group && l.who != null) "${l.who}: ${l.text}" else l.text)
        }, 14, p.text, lines = 3).apply {
            background = round(p.card, dp(18).toFloat(), p.line, dp(1))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            maxWidth = (s.x * .62f).toInt()
            setOnClickListener { open() }
        }
        v.measure(View.MeasureSpec.makeMeasureSpec((s.x * .62f).toInt(), View.MeasureSpec.AT_MOST), 0)
        val w = v.measuredWidth
        val h = v.measuredHeight
        host.add(v, w, h, true)
        host.move(v, if (Prefs.bubbleRight) atX + pad / 2 - w - ctx.dp(2) else atX + side - pad / 2 + ctx.dp(2), atY + (side - h) / 2)
        v.alpha = 0f
        v.animate().alpha(1f).setDuration(160).start()
        note = v
        Exec.main.removeCallbacks(hush)
        Exec.main.postDelayed(hush, 5000)
    }

    private fun hideNote() {
        Exec.main.removeCallbacks(hush)
        note?.let(host::remove)
        note = null
    }

    fun open() {
        hideNote()
        val c = Bubbles.chats.firstOrNull() ?: return
        ctx.startActivity(Intent(ctx, BubbleActivity::class.java).putExtra("chat", c.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
    }

    private fun overBin(): Boolean {
        val s = host.size()
        return hypot((atX + side / 2 - s.x / 2).toFloat(), (atY + side / 2 - (s.y - host.bottom - ctx.dp(64))).toFloat()) < ctx.dp(72)
    }

    inner class Head : View(ctx) {
        private val face = FacePaint(ctx)
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; textAlign = Paint.Align.CENTER; typeface = Font.bold(ctx); textSize = dp(12).toFloat() }
        private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        private var grab = 0f to 0f
        private var from = 0 to 0
        var dragging = false
            private set

        init { isClickable = true }

        override fun onDraw(c: Canvas) {
            val all = Bubbles.chats
            val m = width / 2f
            val first = all.firstOrNull() ?: return
            if (all.size > 1) face.draw(c, all[1], m + (if (Prefs.bubbleRight) -1 else 1) * dp(5), m, r * .94f, false, true)
            face.draw(c, first, m, m, r.toFloat(), true, true)
            val n = all.sumOf { it.unread }
            if (n == 0) return
            val s = if (n > 99) "99+" else "$n"
            val h = dp(10).toFloat()
            val w = maxOf(h, num.measureText(s) / 2 + dp(5))
            val cx = if (Prefs.bubbleRight) m - r * .72f else m + r * .72f
            val cy = m - r * .72f
            dot.color = 0xFFD3303B.toInt()
            c.drawRoundRect(cx - w, cy - h, cx + w, cy + h, h, h, dot)
            c.drawText(s, cx, cy + dp(4.3), num)
        }

        override fun onConfigurationChanged(n: Configuration?) { super.onConfigurationChanged(n); post { hideNote(); rest() } }

        override fun performClick(): Boolean {
            super.performClick()
            open()
            return true
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    slide?.cancel()
                    grab = e.rawX to e.rawY
                    from = atX to atY
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - grab.first
                    val dy = e.rawY - grab.second
                    if (!dragging && hypot(dx, dy) > slop) {
                        dragging = true
                        hideNote()
                        bin.animate().alpha(1f).setDuration(140).start()
                    }
                    if (dragging) {
                        atX = from.first + dx.toInt()
                        atY = from.second + dy.toInt()
                        host.move(this, atX, atY)
                        val k = if (overBin()) 1.2f else 1f
                        bin.scaleX = if (k > 1) 1f else .85f
                        bin.scaleY = bin.scaleX
                        alpha = if (k > 1) .6f else 1f
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val moved = dragging
                    dragging = false
                    alpha = 1f
                    bin.animate().alpha(0f).setDuration(140).start()
                    if (!moved) { if (e.actionMasked == MotionEvent.ACTION_UP) performClick() }
                    else if (e.actionMasked == MotionEvent.ACTION_UP && overBin()) Bubbles.clear()
                    else toEdge()
                }
            }
            return true
        }
    }
}
