package com.hien.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView

/** Cỡ biểu tượng trong danh sách ứng dụng, không bao giờ rộng hơn ô chứa nó. */
fun Context.listIcon(cell: Int) = minOf(IconCache.sizeFor(5) * Prefs.drawerIcon / 100, cell * 82 / 100)

/** Chữ cái ở lề trái, bên cạnh là các ứng dụng bắt đầu bằng chữ đó. */
@SuppressLint("ViewConstructor")
class LetterRow(ctx: Context, p: Palette, private val room: Int) : LinearLayout(ctx) {
    private val cell = (room - dp(40)) / Prefs.drawerCols
    private val size = ctx.listIcon(cell)
    private val mark = ctx.label("", 18, p.onSoft, Font.bold(ctx)).apply {
        gravity = Gravity.CENTER
        background = round(p.soft, dp(10).toFloat())
        androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
    }
    private val card = round(p.card, dp(Corner.CARD).toFloat())
    val cells = List(Prefs.drawerCols) {
        BubbleView(ctx).apply {
            labelSp = Prefs.drawerText
            style(p.text, false, size, true)
            twoLines = true
        }
    }

    init {
        isBaselineAligned = false
        layoutParams = RecyclerView.LayoutParams(MATCH, cells[0].tallHeight(1))
        addView(mark, lp(dp(32), dp(32), l = dp(4), t = dp(6) + (size - dp(32)) / 2, r = dp(4)))
        for (c in cells) addView(c, lp(0, MATCH, 1f))
    }

    fun bind(letter: String, apps: List<AppInfo>, each: (BubbleView, AppInfo) -> Unit = { _, _ -> }) {
        val tall = cells[0].tallHeight(if (apps.any { cells[0].wraps(it.label, cell) }) 2 else 1)
        if (layoutParams.height != tall) layoutParams = layoutParams.apply { height = tall }
        mark.text = letter
        mark.visibility = if (letter.isEmpty()) INVISIBLE else VISIBLE
        cells.forEachIndexed { i, c ->
            val a = apps.getOrNull(i)
            c.visibility = if (a == null) INVISIBLE else VISIBLE
            if (a == null) return@forEachIndexed
            c.bind(a)
            each(c, a)
        }
    }

    /** Hàng mở gần đây nằm trong một thẻ, để không lẫn với phần xếp theo chữ cái. */
    fun lifted(on: Boolean) {
        if (on == (background != null)) return
        background = if (on) card else null
        (mark.layoutParams as LayoutParams).width = dp(if (on) 0 else 32)
        mark.requestLayout()
    }

    fun badges() = cells.forEach { if (it.visibility == VISIBLE) it.refreshBadge() }
}

/** Mỗi dòng một ứng dụng: chữ cái đầu mục (nếu xếp theo ABC), biểu tượng, tên, số thông báo. */
@SuppressLint("ViewConstructor")
class AppRow(ctx: Context, p: Palette, letters: Boolean) : LinearLayout(ctx) {
    private val mark = ctx.label("", 18, p.onSoft, Font.bold(ctx)).apply { gravity = Gravity.CENTER; background = round(p.soft, dp(10).toFloat()) }
    val icon = android.widget.ImageView(ctx)
    private val name = ctx.label("", Prefs.drawerText + 4, p.text)
    private val count = ctx.label("", 12, p.onAccent, Font.bold(ctx)).apply {
        gravity = Gravity.CENTER
        minWidth = dp(22)
        setPadding(dp(6), 0, dp(6), 0)
        background = round(p.accent, dp(11).toFloat())
    }
    private var app: AppInfo? = null

    init {
        val s = ctx.listIcon(dp(80)) * 44 / 51
        gravity = Gravity.CENTER_VERTICAL
        background = ctx.ripple(0, dp(Corner.INNER).toFloat(), p.dark)
        layoutParams = RecyclerView.LayoutParams(MATCH, s + dp(16))
        if (letters) addView(mark, lp(dp(32), dp(32), l = dp(4), r = dp(4)))
        addView(icon, lp(s, s, l = dp(if (letters) 4 else 12), r = dp(16)))
        addView(name, lp(0, WRAP, 1f))
        addView(count, lp(WRAP, dp(22), l = dp(8), r = dp(12)))
    }

    fun bind(a: AppInfo, letter: String = "") {
        app = a
        mark.text = letter
        mark.visibility = if (letter.isEmpty()) INVISIBLE else VISIBLE
        name.text = a.label
        contentDescription = a.label
        if (icon.tag != a.key) icon.setImageDrawable(null)
        icon.tag = a.key
        IconCache.load(a.key) { if (icon.tag == a.key) icon.setImageBitmap(it) }
        badge()
    }

    fun badge() {
        val a = app ?: return
        val n = if (Prefs.badges == "none") 0 else Badges.of(Item(Type.APP, a.key))
        count.visibility = if (n > 0) VISIBLE else GONE
        if (n > 0) count.text = if (n > 99) "99+" else "$n"
    }
}

/** Ứng dụng theo thứ tự đang chọn cho danh sách. */
fun sortedApps(): List<AppInfo> {
    val all = Apps.visible()
    if (Prefs.drawerStyle == "abc" || Prefs.drawerSort != "often") return all
    val top = Usage.frequent(all.size)
    return (top + all).distinctBy { it.key }
}

/** Danh sách ứng dụng thật, đúng cỡ thật, ở đầu trang cài đặt của nó. */
@SuppressLint("ViewConstructor")
class ListPreview(ctx: Context) : LinearLayout(ctx) {
    private val onApps: () -> Unit = { fill() }

    init {
        orientation = VERTICAL
        clipToOutline = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        fill()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Apps.onChange += onApps }
    override fun onDetachedFromWindow() { Apps.onChange -= onApps; super.onDetachedFromWindow() }
    override fun onInterceptTouchEvent(e: android.view.MotionEvent) = true

    fun fill() {
        val p = Palette(context)
        removeAllViews()
        background = round(androidx.core.graphics.ColorUtils.setAlphaComponent(p.ground, 255 * Prefs.drawerAlpha / 100), dp(Corner.CARD).toFloat())
        setPadding(dp(8), dp(12), 0, 0)
        val apps = sortedApps()
        val abc = Prefs.drawerStyle == "abc" || Prefs.drawerSort != "often"
        val bar = abc && Prefs.drawerLetters
        val room = resources.displayMetrics.widthPixels - dp(32) - dp(12) - if (bar) dp(28) else 0
        val col = context.column {
            when (Prefs.drawerStyle) {
                "abc" -> for ((l, same) in apps.groupBy { it.letter }.entries.take(4)) same.chunked(Prefs.drawerCols).take(2).forEachIndexed { i, some ->
                    addView(LetterRow(context, p, room).apply { bind(if (i == 0) l else "", some) }.also { it.layoutParams = lp(MATCH, it.layoutParams.height) })
                }
                "list" -> {
                    val seen = HashSet<String>()
                    for (a in apps.take(8)) addView(AppRow(context, p, abc).apply { bind(a, if (seen.add(a.letter)) a.letter else "") }.also { it.layoutParams = lp(MATCH, it.layoutParams.height) })
                }
                else -> for (some in apps.take(Prefs.drawerCols * 4).chunked(Prefs.drawerCols)) addView(context.row {
                    val cells = some.map { a -> gridCell(context, p, room).apply { bind(a) } }
                    val tall = cells[0].fitGrid(room, *some.map { it.label }.toTypedArray())
                    for (i in 0 until Prefs.drawerCols) addView(cells.getOrNull(i) ?: View(context), lp(0, tall, 1f))
                }, lp(MATCH, WRAP))
            }
        }
        addView(context.row {
            gravity = Gravity.TOP
            addView(col, lp(0, WRAP, 1f))
            if (bar) addView(LetterBar(context, p) {}.apply {
                letters = apps.map { it.letter }.distinct()
                current = letters.firstOrNull().orEmpty()
            }, lp(dp(28), MATCH))
        }, lp(MATCH, MATCH))
    }
}

fun gridCell(ctx: Context, p: Palette, room: Int) = BubbleView(ctx).apply {
    labelSp = Prefs.drawerText
    style(p.text, false, ctx.listIcon(room / Prefs.drawerCols), true)
    twoLines = true
}

/** Lưới nhiều cột thì tên hay bị cắt thành giống hệt nhau, nên ô có tên dài cao thêm một dòng. */
fun BubbleView.fitGrid(room: Int, vararg names: String) = tallHeight(if (names.any { wraps(it, room / Prefs.drawerCols) }) 2 else 1)
