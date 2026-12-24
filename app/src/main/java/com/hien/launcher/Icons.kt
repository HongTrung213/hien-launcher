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
    /** Cạnh biểu tượng trên màn hình. Kho lưu đúng cỡ này nên lúc vẽ không phải co giãn, hình luôn nét. */
    val size get() = sizeFor(Prefs.cols)

    fun sizeFor(cols: Int): Int {
        val m = ctx.resources.displayMetrics
        val cell = (m.widthPixels - 20 * m.density) / cols
        val home = (m.widthPixels - 20 * m.density) / Prefs.cols
        return minOf(minOf(56 * m.density, home * .755f) * Prefs.iconSize / 100f, cell * .9f).toInt()
    }
    fun peek(id: String): Bitmap? = cache.get(id)
    fun clear() = cache.evictAll()
    fun trim() = cache.trimToSize(cache.maxSize() / 3)
    fun evict(pkg: String) = cache.snapshot().keys.filter { it.startsWith("$pkg/") }.forEach { cache.remove(it) }

    private var look = ""

    /** Đổi cỡ thì phải vẽ lại; biểu tượng đơn sắc còn phải vẽ lại khi đổi sáng/tối hay màu nhấn. */
    fun lookIs(p: Palette) {
        val l = "$size" + if (Prefs.iconStyle == "don_sac") " ${p.dark} ${p.accent}" else ""
        if (l != look) clear()
        look = l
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
    fun original(key: String, badge: Boolean = false, shape: String = Prefs.iconShape, style: String = Prefs.iconStyle): Bitmap? {
        val app = Apps.get(key) ?: return null
        val pack = IconPack.open(ctx, Prefs.iconPack)
        val themed = pack?.iconFor("${app.component.packageName}/${app.component.className}")
        val bmp = if (themed != null) render(themed, size, if (themed is AdaptiveIconDrawable) shape else "he_thong") else {
            val d = safe("biểu tượng") { app.activity?.getIcon(ctx.resources.displayMetrics.densityDpi) } ?: return null
            when {
                style == "don_sac" -> mono(d, shape)
                else -> pack?.frame(render(d, size, "he_thong")) ?: render(d, size, shape)
            }
        }
        if (!badge || app.user == android.os.Process.myUserHandle()) return bmp
        return safe("huy hiệu") { ctx.packageManager.getUserBadgedIcon(BitmapDrawable(ctx.resources, bmp), app.user) }?.let { render(it, size, "he_thong") } ?: bmp
    }

    /** Hai màu theo màu nhấn. Ứng dụng có sẵn lớp đơn sắc (Android 13) thì dùng lớp đó, còn lại chuyển từ độ sáng của hình. */
    private fun mono(d: Drawable, shape: String): Bitmap {
        val p = Palette(ctx)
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
            // Danh sách ứng dụng chưa đọc xong thì chờ: nơi gọi sẽ hỏi lại, còn hơn nháy lên một hình tạm
            if (hit == null && made == null && !Apps.loaded) return@execute
            val bmp = hit ?: made ?: safe("biểu tượng tạm") { render(ctx.packageManager.defaultActivityIcon, size, Prefs.iconShape) } ?: return@execute
            Exec.main.post { done(bmp) }
        }
    }

    /** Cắt ảnh vuông theo hình dạng, viền mịn. */
    fun clip(art: Bitmap, shape: String): Bitmap {
        val out = Bitmap.createBitmap(art.width, art.height, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val c = Canvas(out)
        val path = shapePath(shape, art.width.toFloat())
        c.drawPath(path, p)
        // Viền rất mảnh để biểu tượng nền trắng không tan vào hình nền sáng
        val s = art.width.toFloat()
        c.clipPath(path)
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = s * .016f; color = 0x12000000 })
        return out
    }

    fun shapePath(shape: String, s: Float): Path = Path().apply {
        when (shape) {
            "tron" -> addOval(0f, 0f, s, s, Path.Direction.CW)
            "vuong" -> addRoundRect(RectF(0f, 0f, s, s), s * .12f, s * .12f, Path.Direction.CW)
            "bo", "he_thong" -> addRoundRect(RectF(0f, 0f, s, s), s * .235f, s * .235f, Path.Direction.CW)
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
            ac.drawColor(Color.WHITE)
            val e = size / 4
            for (l in listOf(d.background, d.foreground)) l?.run { setBounds(-e, -e, size + e, size + e); draw(ac) }
        } else {
            fit(d, size, ac)
        }
        return clip(art, shape)
    }

    /**
     * Biểu tượng kiểu cũ có đủ hình dáng, nên phải đưa về cùng một khung:
     * hình gần kín ô (vuông, tròn) thì phóng cho đầy và lấp góc bằng màu ở mép;
     * hình rời thì đặt giữa nền nhạt pha từ màu chủ đạo.
     */
    private fun fit(d: Drawable, size: Int, c: Canvas) {
        val src = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, size, size)
        d.draw(Canvas(src))
        val px = IntArray(size * size)
        src.getPixels(px, 0, size, 0, 0, size, size)
        val f = Fit.measure(px, size)
        c.drawColor(f.back)
        if (f.right <= f.left) return
        val w = (f.right - f.left).toFloat()
        val h = (f.bottom - f.top).toFloat()
        val k = (if (f.full) size.toFloat() + 2 else size * .64f) / maxOf(w, h)
        val dst = RectF((size - w * k) / 2, (size - h * k) / 2, (size + w * k) / 2, (size + h * k) / 2)
        c.drawBitmap(src, android.graphics.Rect(f.left, f.top, f.right, f.bottom), dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }
}

/** Phần nhìn thấy của một biểu tượng và màu nền hợp với nó. */
class Fit(val left: Int, val top: Int, val right: Int, val bottom: Int, val full: Boolean, val back: Int) {
    companion object {
        fun measure(px: IntArray, size: Int): Fit {
            var l = size; var t = size; var r = 0; var b = 0
            var n = 0; var red = 0L; var green = 0L; var blue = 0L
            for (y in 0 until size) for (x in 0 until size) {
                val v = px[y * size + x]
                if (v ushr 24 < 128) continue // bóng đổ mờ không tính
                if (x < l) l = x
                if (x >= r) r = x + 1
                if (y < t) t = y
                if (y >= b) b = y + 1
                n++
                red += v shr 16 and 255; green += v shr 8 and 255; blue += v and 255
            }
            if (n == 0) return Fit(0, 0, 0, 0, false, -1)
            val w = r - l
            val h = b - t
            val square = minOf(w, h) > maxOf(w, h) * .88f
            val solid = n > w * h * .74f
            // Lấy màu dọc mép hình: đều màu thì lấp góc bằng màu đó
            val rim = ArrayList<Int>()
            if (square && solid) for (i in 0 until 48) {
                val a = i / 48.0 * 2 * Math.PI
                for (step in 0 until w) {
                    val x = (l + w / 2.0 + (w / 2.0 - step) * cos(a)).toInt()
                    val y = (t + h / 2.0 + (h / 2.0 - step) * sin(a)).toInt()
                    if (x !in 0 until size || y !in 0 until size || px[y * size + x] ushr 24 < 250) continue
                    val e = minOf(step + maxOf(1, w / 40), w / 2)
                    val xx = (l + w / 2.0 + (w / 2.0 - e) * cos(a)).toInt().coerceIn(0, size - 1)
                    val yy = (t + h / 2.0 + (h / 2.0 - e) * sin(a)).toInt().coerceIn(0, size - 1)
                    rim += px[yy * size + xx]
                    break
                }
            }
            if (rim.size >= 40) {
                fun ch(s: Int) = rim.map { it shr s and 255 }.sorted()
                val c = listOf(ch(16), ch(8), ch(0))
                val spread = c.maxOf { it[it.size * 9 / 10] - it[it.size / 10] }
                val edge = Color.rgb(c[0][rim.size / 2], c[1][rim.size / 2], c[2][rim.size / 2])
                // Hình vuông kín thì luôn cho đầy ô; hình tròn chỉ khi mép đều màu
                if (spread < 60 || n > w * h * .9f) return Fit(l, t, r, b, true, edge)
            }
            val mean = Color.rgb((red / n).toInt(), (green / n).toInt(), (blue / n).toInt())
            val light = androidx.core.graphics.ColorUtils.calculateLuminance(mean)
            val back = if (light > .72) 0xFF46535F.toInt() else androidx.core.graphics.ColorUtils.blendARGB(-1, mean, .13f)
            return Fit(l, t, r, b, false, back)
        }
    }
}
