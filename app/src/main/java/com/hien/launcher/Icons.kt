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

    private var colors = ""

    /** Biểu tượng đơn sắc phải vẽ lại khi đổi sáng/tối hay màu nhấn. */
    fun colorsAre(c: String) {
        if (c != colors) clear()
        colors = c
    }

    fun drop(id: String) { cache.remove(id) }

    fun idOf(i: Item) = if (i.type == Type.FOLDER) "thu-muc/${i.uid}" else if (i.type == Type.SHORTCUT) "${i.pkg}/@${i.shortcutId}#${i.serial}" else i.key

    fun load(i: Item, done: (Bitmap) -> Unit) {
        val id = idOf(i)
        if (i.type == Type.SHORTCUT) request(id, done) {
            Apps.shortcuts(i.pkg, i.serial, listOf(i.shortcutId)).firstOrNull()?.let(Apps::shortcutIcon)?.let { render(it, size, Prefs.iconShape) }
        } else load(i.key, done)
    }

    fun load(key: String, done: (Bitmap) -> Unit) = request(key, done) { original(key, true) }

    /** Biểu tượng của ứng dụng khi chưa bị người dùng thay: theo gói, theo kiểu đơn sắc hoặc nguyên gốc. */
    fun original(key: String, badge: Boolean = false): Bitmap? {
        val app = Apps.get(key) ?: return null
        val shape = Prefs.iconShape
        val pack = IconPack.open(ctx, Prefs.iconPack)
        val themed = pack?.iconFor("${app.component.packageName}/${app.component.className}")
        val bmp = if (themed != null) render(themed, size, if (themed is AdaptiveIconDrawable) shape else "he_thong") else {
            val d = safe("biểu tượng") { app.activity?.getIcon(ctx.resources.displayMetrics.densityDpi) } ?: return null
            when {
                Prefs.iconStyle == "don_sac" -> mono(d)
                else -> pack?.frame(render(d, size, "he_thong")) ?: render(d, size, shape)
            }
        }
        if (!badge || app.user == android.os.Process.myUserHandle()) return bmp
        return safe("huy hiệu") { ctx.packageManager.getUserBadgedIcon(BitmapDrawable(ctx.resources, bmp), app.user) }?.let { render(it, size, "he_thong") } ?: bmp
    }

    /** Hai màu theo màu nhấn. Ứng dụng có sẵn lớp đơn sắc (Android 13) thì dùng lớp đó, còn lại chuyển từ độ sáng của hình. */
    private fun mono(d: Drawable): Bitmap {
        val p = Palette(ctx)
        val shape = Prefs.iconShape.let { if (it == "he_thong") "bo" else it }
        val back = androidx.core.graphics.ColorUtils.blendARGB(p.card, p.accent, if (p.dark) .22f else .16f)
        val glyph = if (android.os.Build.VERSION.SDK_INT >= 33) (d as? AdaptiveIconDrawable)?.monochrome else null
        val art = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(art)
        if (glyph != null) {
            c.drawColor(back)
            val e = size / 4
            glyph.mutate().apply { setBounds(-e, -e, size + e, size + e); setTint(p.accent); draw(c) }
        } else {
            val px = IntArray(size * size)
            render(d, size, "vuong").getPixels(px, 0, size, 0, 0, size, size)
            for (i in px.indices) {
                val lum = (Color.red(px[i]) * 54 + Color.green(px[i]) * 183 + Color.blue(px[i]) * 19) / 256f / 255f
                px[i] = androidx.core.graphics.ColorUtils.blendARGB(if (p.dark) back else p.accent, if (p.dark) p.accent else back, lum)
            }
            art.setPixels(px, 0, size, 0, 0, size, size)
        }
        return clip(art, shape)
    }

    private fun request(id: String, done: (Bitmap) -> Unit, source: () -> Bitmap?) {
        cache.get(id)?.let { return done(it) }
        Exec.icons.execute {
            val hit = cache.get(id)
            val made = if (hit == null) Custom.icon(id) ?: safe("vẽ biểu tượng") { source() } else null
            if (made != null) cache.put(id, made) // biểu tượng tạm thì không giữ, lần sau thử lại
            val bmp = hit ?: made ?: safe("biểu tượng tạm") { render(ctx.packageManager.defaultActivityIcon, size, Prefs.iconShape) } ?: return@execute
            Exec.main.post { done(bmp) }
        }
    }

    /** Cắt ảnh vuông theo hình dạng, viền mịn. */
    fun clip(art: Bitmap, shape: String): Bitmap {
        val out = Bitmap.createBitmap(art.width, art.height, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        Canvas(out).drawPath(shapePath(shape, art.width.toFloat()), p)
        return out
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
        if (shape == "he_thong") return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
            d.setBounds(0, 0, size, size)
            d.draw(Canvas(it))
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
        return clip(art, shape)
    }
}
