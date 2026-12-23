package com.hien.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** Kho biểu tượng trong bộ nhớ: nạp ở luồng nền, có trần dung lượng. */
object IconCache {
    private lateinit var ctx: Context
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 10).toInt().coerceIn(8 shl 20, 32 shl 20)) {
        override fun sizeOf(k: String, v: Bitmap) = v.byteCount
    }

    fun init(c: Context) { ctx = c }
    val size get() = (60 * ctx.resources.displayMetrics.density).toInt()
    fun peek(id: String): Bitmap? = cache.get(id)
    fun clear() = cache.evictAll()
    fun trim() = cache.trimToSize(cache.maxSize() / 3)
    fun evict(pkg: String) = cache.snapshot().keys.filter { it.startsWith("$pkg/") }.forEach { cache.remove(it) }

    fun idOf(i: Item) = if (i.type == Type.SHORTCUT) "${i.pkg}/@${i.shortcutId}#${i.serial}" else i.key

    fun load(i: Item, done: (Bitmap) -> Unit) {
        val id = idOf(i)
        if (i.type == Type.SHORTCUT) request(id, done) {
            Apps.shortcuts(i.pkg, i.serial, listOf(i.shortcutId)).firstOrNull()?.let(Apps::shortcutIcon)
        } else load(i.key, done)
    }

    fun load(key: String, done: (Bitmap) -> Unit) = request(key, done) {
        val app = Apps.get(key)
        val d = safe("biểu tượng") { app?.activity?.getIcon(ctx.resources.displayMetrics.densityDpi) }
        if (d != null && app != null && app.user != android.os.Process.myUserHandle()) {
            val b = BitmapDrawable(ctx.resources, render(d, size, Prefs.iconShape))
            safe("huy hiệu") { ctx.packageManager.getUserBadgedIcon(b, app.user) }?.let { Raw(it) } ?: b
        } else d
    }

    private class Raw(val d: Drawable) : android.graphics.drawable.InsetDrawable(d, 0)

    private fun request(id: String, done: (Bitmap) -> Unit, source: () -> Drawable?) {
        cache.get(id)?.let { return done(it) }
        Exec.icons.execute {
            val hit = cache.get(id)
            val d = if (hit == null) source() else null
            val bmp = hit ?: safe("vẽ biểu tượng") {
                render(d ?: ctx.packageManager.defaultActivityIcon, size, if (d is Raw) "he_thong" else Prefs.iconShape)
            } ?: return@execute
            if (d != null) cache.put(id, bmp) // biểu tượng tạm thì không giữ, lần sau thử lại
            Exec.main.post { done(bmp) }
        }
    }

    fun shapePath(shape: String, s: Float): Path = Path().apply {
        when (shape) {
            "tron" -> addOval(0f, 0f, s, s, Path.Direction.CW)
            "vuong" -> addRoundRect(RectF(0f, 0f, s, s), s * .16f, s * .16f, Path.Direction.CW)
            else -> { // siêu elip: góc bo mềm
                val r = s / 2
                for (i in 0..120) {
                    val t = i / 120.0 * 2 * Math.PI
                    val x = r + r * sign(cos(t)) * abs(cos(t)).pow(2 / 4.6)
                    val y = r + r * sign(sin(t)) * abs(sin(t)).pow(2 / 4.6)
                    if (i == 0) moveTo(x.toFloat(), y.toFloat()) else lineTo(x.toFloat(), y.toFloat())
                }
                close()
            }
        }
    }

    fun render(d: Drawable, size: Int, shape: String): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        if (shape == "he_thong") {
            d.setBounds(0, 0, size, size)
            d.draw(c)
            return out
        }
        val art = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val ac = Canvas(art)
        if (d is AdaptiveIconDrawable) {
            val e = size / 4
            for (l in listOf(d.background, d.foreground)) l?.run { setBounds(-e, -e, size + e, size + e); draw(ac) }
        } else {
            ac.drawColor(Color.WHITE)
            val m = (size * .13f).toInt()
            d.setBounds(m, m, size - m, size - m)
            d.draw(ac)
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        c.drawPath(shapePath(shape, size.toFloat()), p)
        return out
    }
}
