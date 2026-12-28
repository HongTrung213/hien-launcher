package com.hien.launcher

import android.annotation.SuppressLint
import android.appwidget.AppWidgetProviderInfo
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.roundToInt

/** Lớp phủ kín màn hình; chạm ra ngoài hoặc bấm Quay lại là đóng. */
@SuppressLint("ViewConstructor")
open class Overlay(protected val host: LauncherActivity, dim: Int = 0) : FrameLayout(host) {
    init {
        if (dim != 0) setBackgroundColor(dim)
        isFocusable = false // không thì cả lớp bị tô xám khi dùng phím Quay lại hay bàn phím
        isClickable = true
        setOnClickListener { close() }
        alpha = 0f
        animate().alpha(1f).setDuration(150).withLayer().start()
    }

    private var closing = false

    /** Mờ dần rồi mới gỡ; trong lúc đó cú chạm đi xuyên xuống màn hình chính. */
    fun leave() {
        closing = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        animate().alpha(0f).setDuration(Motion.EXIT).withLayer().withEndAction { detach() }.start()
    }

    override fun dispatchTouchEvent(e: MotionEvent) = !closing && super.dispatchTouchEvent(e)

    /** Có ô nhập chữ, cần tránh bàn phím. */
    open val overKeyboard get() = false

    fun close() = host.closeOverlay(this)
    open fun onClosed() {}
}

/** Vào nhanh rồi chậm dần, dùng cho mọi thẻ hiện lên. */
val EASE = android.view.animation.PathInterpolator(.2f, 0f, 0f, 1f)

class MenuAction(val text: String, val icon: Int, val danger: Boolean = false, val run: () -> Unit)

/** Menu khi nhấn giữ: lối tắt của ứng dụng ở trên, thao tác của launcher ở dưới. */
@SuppressLint("ViewConstructor")
class Menu(host: LauncherActivity, p: Palette, anchor: View, private val shortcuts: List<Item>, actions: List<MenuAction>, launch: (Item) -> Unit) : Overlay(host) {
    init {
        val card = host.column {
            background = round(p.card, dp(Corner.CARD).toFloat())
            elevation = dp(8).toFloat()
            setPadding(dp(8), dp(8), dp(8), dp(8))
            isClickable = true
        }
        fun line(text: String, img: ImageView, ink: Int = p.text, click: () -> Unit) = host.row {
            minimumHeight = dp(48)
            setPadding(dp(12), 0, dp(16), 0)
            background = host.ripple(0, dp(Corner.INNER).toFloat(), p.dark)
            addView(img, lp(dp(24), dp(24), r = dp(14)))
            addView(host.label(text, 16, ink))
            setOnClickListener { close(); click() }
        }
        for (s in shortcuts) {
            val img = ImageView(host)
            IconCache.load(s) { img.setImageBitmap(it) }
            card.addView(line(s.title, img) { launch(s) }, lp(MATCH, WRAP))
        }
        if (shortcuts.isNotEmpty()) card.addView(View(host).apply { setBackgroundColor(p.line) }, lp(MATCH, dp(1), l = dp(12), t = dp(4), r = dp(12), b = dp(4)))
        for (a in actions) card.addView(line(a.text, host.icon(a.icon, if (a.danger) p.red else p.accent), if (a.danger) p.red else p.text, a.run), lp(MATCH, WRAP))

        val root = host.root
        val at = IntArray(2)
        val origin = IntArray(2)
        anchor.getLocationInWindow(at)
        root.getLocationInWindow(origin)
        val a = Rect(at[0] - origin[0], at[1] - origin[1], at[0] - origin[0] + anchor.width, at[1] - origin[1] + anchor.height)
        val w = dp(264)
        card.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
        val h = card.measuredHeight
        val gap = dp(8)
        val top = host.insetTop + gap
        val bottom = root.height - host.insetBottom - gap
        val y = when {
            a.top - gap - h >= top -> a.top - gap - h
            a.bottom + gap + h <= bottom -> a.bottom + gap
            else -> (bottom - h).coerceAtLeast(top)
        }
        val x = (a.centerX() - w / 2).coerceIn(gap, (root.width - w - gap).coerceAtLeast(gap))
        addView(card, LayoutParams(w, minOf(h, bottom - top)).apply { leftMargin = x; topMargin = y })
        card.pivotX = (a.centerX() - x).toFloat()
        card.pivotY = if (y < a.top) h.toFloat() else 0f
        card.scaleX = .85f
        card.scaleY = .85f
        card.animate().scaleX(1f).scaleY(1f).setDuration(Motion.ENTER).setInterpolator(EASE).start()
    }
}

/** Thư mục đang mở: tên sửa được ngay, bên dưới là các ứng dụng. */
@SuppressLint("ViewConstructor")
class FolderView(host: LauncherActivity, private val p: Palette, val folder: Item) : Overlay(host, SCRIM) {
    override val overKeyboard get() = true
    private val name = EditText(host)

    init {
        val cols = 4
        val card = host.column {
            background = round(p.ground, dp(Corner.SHEET).toFloat())
            setPadding(dp(12), dp(16), dp(12), dp(16))
            isClickable = true
        }
        name.apply {
            setText(folder.title)
            hint = "Đặt tên thư mục"
            setTextColor(p.text)
            setHintTextColor(p.dim)
            typeface = Font.bold(host)
            textSize = 22f
            gravity = Gravity.CENTER
            background = null
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            filters = arrayOf(android.text.InputFilter.LengthFilter(30))
        }
        card.addView(name, lp(MATCH, dp(48)))
        val n = folder.children.size
        val grid = CellLayout(host, cols, ((n + cols - 1) / cols).coerceAtLeast(1))
        grid.fixedCell = dp(96)
        folder.children.forEachIndexed { i, c ->
            c.x = i % cols; c.y = i / cols; c.w = 1; c.h = 1
            val b = BubbleView(host)
            b.style(p.text, false, IconCache.sizeFor(5), true)
            b.bind(c)
            b.setOnClickListener { close(); host.launchItem(it, c) }
            b.setOnLongClickListener { host.lift(it, c, Source.FOLDER); true }
            grid.add(b, c)
        }
        val scroll = ScrollView(host).apply { addView(grid) }
        card.addView(scroll, lp(MATCH, minOf(grid.rows, 4) * grid.fixedCell))
        addView(card, LayoutParams(MATCH, WRAP, Gravity.CENTER).apply { setMargins(dp(22), 0, dp(22), 0) })
        card.scaleX = .9f
        card.scaleY = .9f
        card.animate().scaleX(1f).scaleY(1f).setDuration(Motion.ENTER).setInterpolator(EASE).start()
        isFocusableInTouchMode = true
        requestFocus()
    }

    override fun onClosed() {
        val t = name.text.toString().trim()
        host.hideKeyboard(this)
        if (t != folder.title) {
            folder.title = t
            host.commit()
        }
    }
}

/** Tấm trượt chọn tiện ích để thêm vào màn hình. */
@SuppressLint("ViewConstructor")
class WidgetPicker(host: LauncherActivity, private val p: Palette) : Overlay(host, SCRIM) {
    /** Tiêu đề nhóm, một tiện ích của Hiên hoặc một tiện ích của ứng dụng khác. */
    private class Cell(val head: String? = null, val own: Builtin? = null, val info: AppWidgetProviderInfo? = null, val title: String = "", val sub: String = "", val pick: () -> Unit = {})

    private val items = mutableListOf<Cell>()
    private val list = RecyclerView(host)
    private val pm = host.packageManager
    private val wide = resources.displayMetrics.widthPixels - dp(56)

    init {
        val sheet = host.column {
            background = round(p.ground, dp(Corner.SHEET).toFloat())
            isClickable = true
            addView(host.row {
                addView(host.label("Thêm tiện ích", 22, p.text, Font.bold(host)), lp(0, WRAP, 1f))
                addView(host.iconButton(R.drawable.ic_close, p.text, "Đóng", p.dark) { close() }, lp(dp(48), dp(48)))
            }, lp(MATCH, WRAP, l = dp(20), t = dp(10), r = dp(8)))
        }
        items += Cell("Của Hiên")
        for (b in Builtin.entries) items += Cell(own = b, title = b.title, sub = "${Prefs.cols} × ${b.rows}") { close(); host.addBuiltin(b) }
        list.layoutManager = GridLayoutManager(host, 2).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(i: Int) = if (items[i].info == null) 2 else 1
            }
        }
        list.adapter = adapter
        list.clipToPadding = false
        list.setPadding(dp(12), 0, dp(12), host.insetBottom + dp(40))
        sheet.addView(list, lp(MATCH, 0, 1f))
        addView(sheet, LayoutParams(MATCH, MATCH).apply { topMargin = host.insetTop + dp(40); bottomMargin = -dp(28) })
        sheet.translationY = dp(120).toFloat()
        sheet.animate().translationY(0f).setDuration(Motion.ENTER).setInterpolator(EASE).start()
        load()
    }

    private fun load() {
        val m = host.widgets.manager ?: return
        Exec.io.execute {
            val found = safe("liệt kê tiện ích") { m.installedProviders } ?: emptyList()
            val more = mutableListOf<Cell>()
            found.groupBy { it.provider.packageName }.map { (pkg, l) ->
                (safe("tên") { pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString() } ?: pkg) to l
            }.sortedBy { VietText.plain(it.first) }.forEach { (label, l) ->
                more += Cell(label)
                for (i in l) {
                    val (w, h) = host.spanOf(i)
                    more += Cell(info = i, title = safe("tên") { i.loadLabel(pm) } ?: label, sub = "$w × $h") { close(); host.addWidget(i) }
                }
            }
            Exec.main.post {
                if (!isAttachedToWindow) return@post
                val at = items.size
                items += more
                list.adapter?.notifyItemRangeInserted(at, more.size)
            }
        }
    }

    private class Holder(v: View) : RecyclerView.ViewHolder(v)

    private val adapter get() = object : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = items.size
        override fun getItemViewType(i: Int) = if (items[i].head != null) 0 else if (items[i].own != null) 1 else 2
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder = Holder(
            if (type == 0) host.label("", 16, p.accent, Font.bold(host)).apply {
                setPadding(dp(8), dp(20), dp(8), dp(8))
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            } else host.column {
                background = host.ripple(p.card, dp(Corner.CARD).toFloat(), p.dark)
                setPadding(dp(8), dp(8), dp(8), dp(12))
                addView(ImageView(host).apply {
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    background = if (type == 1) round(Palette.backdrop(host), dp(Corner.INNER).toFloat()) else round(p.ground, dp(Corner.INNER).toFloat())
                    clipToOutline = true
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                }, lp(MATCH, if (type == 1) WRAP else dp(108)))
                addView(host.label("", 14, p.text, Font.medium(host), 2), lp(MATCH, WRAP, l = dp(6), t = dp(10), r = dp(6)))
                addView(host.label("", 14, p.dim), lp(WRAP, WRAP, l = dp(6), t = dp(3)))
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { setMargins(dp(4), 0, dp(4), dp(8)) }
            })

        override fun onBindViewHolder(h: Holder, i: Int) {
            val r = items[i]
            if (r.head != null) {
                (h.itemView as android.widget.TextView).text = r.head
                return
            }
            val g = h.itemView as ViewGroup
            val img = g.getChildAt(0) as ImageView
            (g.getChildAt(1) as android.widget.TextView).text = r.title
            (g.getChildAt(2) as android.widget.TextView).text = r.sub
            g.contentDescription = "Thêm ${r.title}, ${r.sub}"
            g.setOnClickListener { r.pick() }
            img.tag = r
            img.setImageDrawable(null)
            if (r.own != null) return img.setImageBitmap(host.tilePicture(r.own, wide - dp(28)))
            val info = r.info ?: return
            Exec.icons.execute {
                val d = safe("ảnh xem trước") { info.loadPreviewImage(host, 0) } ?: safe("biểu tượng") { info.loadIcon(host, 0) } ?: return@execute
                // Thu nhỏ ngay ở luồng nền: ảnh xem trước của vài ứng dụng rất lớn
                val bmp = safe("thu nhỏ") {
                    val w = d.intrinsicWidth.coerceAtLeast(1)
                    val hh = d.intrinsicHeight.coerceAtLeast(1)
                    val k = minOf(wide / 2f / w, dp(96) / hh.toFloat(), 1f)
                    val b = android.graphics.Bitmap.createBitmap((w * k).toInt().coerceAtLeast(1), (hh * k).toInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
                    d.setBounds(0, 0, b.width, b.height)
                    d.draw(Canvas(b))
                    b
                } ?: return@execute
                Exec.main.post { if (img.tag === r) img.setImageBitmap(bmp) }
            }
        }
    }
}

/** Khung bốn tay nắm để đổi kích thước tiện ích theo ô. */
@SuppressLint("ViewConstructor")
class Resizer(host: LauncherActivity, p: Palette, private val cells: CellLayout, private val item: Item) : Overlay(host) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.accent }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat() }
    private var side = -1 // 0 trái, 1 trên, 2 phải, 3 dưới
    private var x0 = 0f
    private var y0 = 0f
    private var start = intArrayOf(0, 0, 0, 0)
    private var changed = false

    init {
        setWillNotDraw(false)
        paint.strokeWidth = dp(3).toFloat()
    }

    private fun rect(): Rect {
        val a = IntArray(2)
        val b = IntArray(2)
        cells.getLocationInWindow(a)
        host.root.getLocationInWindow(b)
        val l = a[0] - b[0] + cells.paddingLeft + item.x * cells.cellW
        val t = a[1] - b[1] + cells.paddingTop + item.y * cells.cellH
        return Rect(l, t, l + item.w * cells.cellW, t + item.h * cells.cellH)
    }

    private fun knobs(r: Rect) = listOf(r.left to r.centerY(), r.centerX() to r.top, r.right to r.centerY(), r.centerX() to r.bottom)

    override fun onDraw(c: Canvas) {
        val r = rect()
        paint.style = Paint.Style.STROKE
        c.drawRoundRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), dp(Corner.CARD).toFloat(), dp(Corner.CARD).toFloat(), paint)
        paint.style = Paint.Style.FILL
        for ((x, y) in knobs(r)) {
            c.drawCircle(x.toFloat(), y.toFloat(), dp(9).toFloat(), paint)
            c.drawCircle(x.toFloat(), y.toFloat(), dp(9).toFloat(), ring)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                side = knobs(rect()).indexOfFirst { (x, y) -> abs(e.x - x) < dp(30) && abs(e.y - y) < dp(30) }
                x0 = e.x
                y0 = e.y
                start = intArrayOf(item.x, item.y, item.w, item.h)
            }
            MotionEvent.ACTION_MOVE -> if (side >= 0) {
                val dx = ((e.x - x0) / cells.cellW).roundToInt()
                val dy = ((e.y - y0) / cells.cellH).roundToInt()
                var (x, y, w, h) = start.toList()
                when (side) {
                    0 -> { val d = dx.coerceIn(-x, w - 1); x += d; w -= d }
                    1 -> { val d = dy.coerceIn(-y, h - 1); y += d; h -= d }
                    2 -> w = (w + dx).coerceIn(1, cells.cols - x)
                    3 -> h = (h + dy).coerceIn(1, cells.rows - y)
                }
                val same = x == item.x && y == item.y && w == item.w && h == item.h
                if (!same && Grid.free(host.store.items, item.page, x, y, w, h, cells.cols, cells.rows, item)) {
                    item.x = x; item.y = y; item.w = w; item.h = h
                    changed = true
                    cells.requestLayout()
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> if (side < 0) close()
        }
        return true
    }

    override fun onClosed() {
        if (changed) host.commit()
    }
}
