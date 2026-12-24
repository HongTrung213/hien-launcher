package com.hien.launcher

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.util.Calendar

/** Mỗi ngày một hình nền, lấy lần lượt trong các ảnh người dùng chọn. Ảnh được chép vào Hiên nên không cần quyền đọc bộ nhớ. */
object DailyWall {
    const val MAX = 30
    private lateinit var ctx: Context
    private val dir get() = File(ctx.filesDir, "nen").apply { mkdirs() }
    @Volatile private var busy = false

    fun init(c: Context) { ctx = c }

    fun photos(): List<File> = dir.listFiles().orEmpty().filter { it.name.endsWith(".jpg") }.sortedBy { it.name }
    private fun today() = Calendar.getInstance().let { it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR) }

    /** Chép ảnh đã chọn vào Hiên, cắt vừa màn hình. Gọi ngoài luồng giao diện; trả về số ảnh thêm được. */
    fun add(uris: List<Uri>): Int {
        val m = ctx.resources.displayMetrics
        val w = minOf(m.widthPixels, m.heightPixels)
        val real = android.graphics.Point().also { p ->
            @Suppress("DEPRECATION") ctx.getSystemService(android.view.WindowManager::class.java).defaultDisplay.getRealSize(p)
        }
        val h = maxOf(real.x, real.y, m.heightPixels)
        var n = 0
        val stamp = System.currentTimeMillis()
        for (u in uris.take((MAX - photos().size).coerceAtLeast(0))) safe("thêm hình nền") {
            val b = load(u, w, h)
            val part = File(dir, "dang-ghi")
            part.outputStream().use { check(b.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            check(part.renameTo(File(dir, "$stamp-%02d.jpg".format(n))))
            n++
        }
        return n
    }

    private fun load(u: Uri, w: Int, h: Int): Bitmap {
        val cr = ctx.contentResolver
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, o) }
        require(o.outWidth > 0 && o.outHeight > 0) { "không phải ảnh" }
        val turn = safe("hướng ảnh") {
            when (cr.openInputStream(u)!!.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }) { 3 -> 180; 6 -> 90; 8 -> 270; else -> 0 }
        } ?: 0
        val side = turn % 180 != 0
        val pw = if (side) o.outHeight else o.outWidth
        val ph = if (side) o.outWidth else o.outHeight
        o.inSampleSize = 1
        while (minOf(pw / w.toFloat(), ph / h.toFloat()) >= o.inSampleSize * 2) o.inSampleSize *= 2
        o.inJustDecodeBounds = false
        val src = cr.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, o) } ?: throw java.io.IOException("ảnh hỏng")
        val k = maxOf(w * o.inSampleSize / pw.toFloat(), h * o.inSampleSize / ph.toFloat())
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, Matrix().apply {
            postTranslate(-src.width / 2f, -src.height / 2f)
            postRotate(turn.toFloat())
            postScale(k, k)
            postTranslate(w / 2f, h / 2f)
        }, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    fun clear() {
        photos().forEach { it.delete() }
        Prefs.set("wallDaily", false)
    }

    /** Sang ngày mới thì đổi. Gọi thường xuyên cũng được, vì phần lớn lần chỉ so một con số. */
    fun check() {
        if (Prefs.wallDaily && Prefs.sp.getInt("wallDay", 0) != today()) next {}
    }

    /** Sang ảnh kế tiếp ngay; [done] nhận false nếu không đổi được. */
    fun next(done: (Boolean) -> Unit) {
        if (busy) return
        busy = true
        Exec.io.execute {
            val all = photos()
            val i = Prefs.sp.getInt("wallAt", -1) + 1
            val ok = all.isNotEmpty() && safe("đổi hình nền") {
                val b = BitmapFactory.decodeFile(all[i % all.size].path) ?: throw java.io.IOException("ảnh hỏng")
                WallpaperManager.getInstance(ctx).setBitmap(b, null, true, WallpaperManager.FLAG_SYSTEM) != 0
            } == true
            // Hỏng cũng ghi ngày, để không thử lại mỗi phút
            Prefs.set("wallDay", today())
            if (all.isNotEmpty()) Prefs.set("wallAt", i % all.size)
            busy = false
            Exec.main.post { done(ok) }
        }
    }
}
