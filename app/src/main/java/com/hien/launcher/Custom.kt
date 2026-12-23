package com.hien.launcher

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Biểu tượng và tên do người dùng đặt. Ảnh luôn được chép vào kho riêng của Hiên,
 * nên xóa ảnh gốc hay gỡ gói biểu tượng thì biểu tượng đã chọn vẫn còn.
 */
object Custom {
    private lateinit var dir: File
    private val names = HashMap<String, String>()

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "bieu-tuong")
        names.clear()
        safe("đọc tên riêng") {
            val o = JSONObject(Prefs.sp.getString("names", "{}")!!)
            for (k in o.keys()) names[k] = o.getString(k)
        }
    }

    private fun file(id: String) = File(dir, Base64.encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(id.toByteArray()), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) + ".png")

    fun name(id: String): String? = synchronized(names) { names[id] }
    fun hasIcon(id: String) = file(id).exists()
    fun touched(id: String) = name(id) != null || hasIcon(id)
    fun icon(id: String): Bitmap? = file(id).takeIf { it.exists() }?.let { f -> safe("ảnh riêng") { BitmapFactory.decodeFile(f.path) } }

    fun setName(id: String, name: String?) {
        synchronized(names) { if (name.isNullOrBlank()) names.remove(id) else names[id] = name }
        Prefs.set("names", JSONObject(names as Map<*, *>).toString())
    }

    fun setIcon(id: String, b: Bitmap?) {
        val f = file(id)
        if (b == null) f.delete() else {
            dir.mkdirs()
            val tmp = File(dir, f.name + ".tmp")
            tmp.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (!tmp.renameTo(f)) throw java.io.IOException("không ghi được ảnh")
        }
        IconCache.drop(id)
    }

    /** Ảnh người dùng chọn: cắt vuông ở giữa. Ảnh có nền trong suốt giữ nguyên dáng, ảnh chụp thì bo theo hình dạng đang dùng. */
    fun fromPhoto(ctx: Context, uri: Uri): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
        require(o.outWidth > 0 && o.outHeight > 0) { "không phải ảnh" }
        o.inSampleSize = 1
        while (minOf(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= SIZE) o.inSampleSize *= 2
        o.inJustDecodeBounds = false
        val src = ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) } ?: throw java.io.IOException("ảnh hỏng")
        return square(src, Prefs.iconShape)
    }

    fun square(src: Bitmap, shape: String): Bitmap {
        val s = minOf(src.width, src.height)
        val l = (src.width - s) / 2
        val t = (src.height - s) / 2
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val cut = android.graphics.Rect(l, t, l + s, t + s)
        val edge = s / 40
        val clear = src.hasAlpha() && listOf(l + edge to t + edge, l + s - 1 - edge to t + edge, l + edge to t + s - 1 - edge, l + s - 1 - edge to t + s - 1 - edge)
            .any { (x, y) -> Color.alpha(src.getPixel(x, y)) < 128 }
        Canvas(out).drawBitmap(src, cut, android.graphics.Rect(0, 0, SIZE, SIZE), Paint(Paint.FILTER_BITMAP_FLAG))
        return if (clear) out else IconCache.clip(out, if (shape == "he_thong") "bo" else shape)
    }

    const val SIZE = 256

    // Mang theo trong tệp sao lưu

    fun export(): JSONObject = JSONObject().put("names", JSONObject(synchronized(names) { HashMap(names) } as Map<*, *>)).put("icons", JSONObject().apply {
        for (f in dir.listFiles().orEmpty()) if (f.name.endsWith(".png")) put(f.name, Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
    })

    /** Kiểm tra từng ảnh trước khi ghi; tên tệp phải đúng dạng để không ghi ra ngoài thư mục. */
    fun import(o: JSONObject) {
        val icons = o.optJSONObject("icons") ?: JSONObject()
        val ok = icons.keys().asSequence().filter { it.matches(Regex("[A-Za-z0-9_-]{43}\\.png")) }.mapNotNull { k ->
            val b = safe("ảnh sao lưu") { Base64.decode(icons.getString(k), Base64.NO_WRAP) } ?: return@mapNotNull null
            if (b.size > 2_000_000 || BitmapFactory.decodeByteArray(b, 0, b.size) == null) null else k to b
        }.toList()
        dir.listFiles().orEmpty().forEach { it.delete() }
        dir.mkdirs()
        for ((k, b) in ok) File(dir, k).writeBytes(b)
        val n = o.optJSONObject("names") ?: JSONObject()
        synchronized(names) {
            names.clear()
            for (k in n.keys()) names[k] = n.getString(k)
        }
        Prefs.set("names", n.toString())
    }
}

/** Một gói biểu tượng theo chuẩn appfilter mà hầu hết gói trên CH Play đều dùng. */
class IconPack private constructor(val pkg: String, private val res: Resources) {
    private val map = HashMap<String, String>()
    private val backs = mutableListOf<String>()
    private var mask: String? = null
    private var upon: String? = null
    private var scale = 1f

    /** Mọi hình có trong gói, để chọn tay. */
    val all: List<String> by lazy {
        val out = LinkedHashSet<String>()
        safe("danh sách hình") {
            parser("drawable")?.let { x -> walk(x) { if (x.name == "item") x.getAttributeValue(null, "drawable")?.let(out::add) } }
        }
        out += map.values
        out.toList()
    }

    @android.annotation.SuppressLint("DiscouragedApi")
    private fun parser(name: String): XmlPullParser? {
        val id = res.getIdentifier(name, "xml", pkg)
        if (id != 0) return res.getXml(id)
        return safe("đọc $name.xml") {
            XmlPullParserFactory.newInstance().newPullParser().apply { setInput(res.assets.open("$name.xml"), "UTF-8") }
        }
    }

    private inline fun walk(x: XmlPullParser, tag: () -> Unit) {
        while (x.next() != XmlPullParser.END_DOCUMENT) if (x.eventType == XmlPullParser.START_TAG) tag()
    }

    private fun load() {
        val x = parser("appfilter") ?: return
        walk(x) {
            when (x.name) {
                "item" -> {
                    val d = x.getAttributeValue(null, "drawable")
                    val c = component(x.getAttributeValue(null, "component"))
                    if (d != null && c != null) map.putIfAbsent(c, d)
                }
                "iconback" -> for (i in 0 until x.attributeCount) backs += x.getAttributeValue(i)
                "iconmask" -> if (x.attributeCount > 0) mask = x.getAttributeValue(0)
                "iconupon" -> if (x.attributeCount > 0) upon = x.getAttributeValue(0)
                "scale" -> scale = x.getAttributeValue(null, "factor")?.toFloatOrNull()?.coerceIn(.3f, 1.5f) ?: 1f
            }
        }
    }

    @android.annotation.SuppressLint("DiscouragedApi")
    fun drawable(name: String): Drawable? {
        val id = res.getIdentifier(name, "drawable", pkg)
        return if (id == 0) null else safe("hình trong gói") { res.getDrawable(id, null) }
    }

    fun iconFor(component: String): Drawable? = map[component]?.let(::drawable)

    /** Ứng dụng gói chưa vẽ: lồng biểu tượng gốc vào khung của gói. Trả null nếu gói không có khung. */
    fun frame(art: Bitmap): Bitmap? {
        if (backs.isEmpty() && mask == null && upon == null) return null
        val s = art.width
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val m = s * (1 - scale) / 2
        c.drawBitmap(art, null, android.graphics.RectF(m, m, s - m, s - m), p)
        fun layer(name: String?, mode: PorterDuff.Mode) {
            val d = name?.let(::drawable) ?: return
            val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, s, s)
            d.draw(Canvas(b))
            p.xfermode = PorterDuffXfermode(mode)
            c.drawBitmap(b, 0f, 0f, p)
            p.xfermode = null
        }
        layer(mask, PorterDuff.Mode.DST_OUT)
        layer(backs.randomOrNull(kotlin.random.Random(art.getPixel(s / 2, s / 2))), PorterDuff.Mode.DST_OVER)
        layer(upon, PorterDuff.Mode.SRC_OVER)
        return out
    }

    companion object {
        private val ACTIONS = listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.gau.go.launcherex.theme", "org.adw.ActivityStarter.THEMES")
        private var current: IconPack? = null

        /** "ComponentInfo{gói/lớp}" thành "gói/lớp" dạng đầy đủ. */
        fun component(s: String?): String? {
            val body = s?.substringAfter('{', "")?.substringBefore('}')?.trim() ?: return null
            val pkg = body.substringBefore('/', "")
            val cls = body.substringAfter('/', "")
            if (pkg.isEmpty() || cls.isEmpty()) return null
            return "$pkg/" + if (cls.startsWith(".")) pkg + cls else cls
        }

        fun installed(ctx: Context): List<Pair<String, String>> {
            val pm = ctx.packageManager
            return ACTIONS.flatMap { a -> safe("tìm gói biểu tượng") { pm.queryIntentActivities(Intent(a), 0) } ?: emptyList() }
                .map { it.activityInfo.packageName }.distinct()
                .map { p -> p to (safe("tên gói") { pm.getApplicationInfo(p, 0).loadLabel(pm).toString() } ?: p) }
                .sortedBy { VietText.plain(it.second) }
        }

        /** Đọc gói; chạy ở luồng nền. Gói đang dùng được giữ lại, gói khác thì không. */
        @Synchronized
        fun open(ctx: Context, pkg: String): IconPack? {
            if (pkg.isEmpty()) return null
            current?.let { if (it.pkg == pkg) return it }
            val pack = safe("mở gói biểu tượng") { IconPack(pkg, ctx.packageManager.getResourcesForApplication(pkg)).apply { load() } } ?: return null
            if (pkg == Prefs.iconPack) current = pack
            return pack
        }

        @Synchronized
        fun forget() { current = null }
    }
}
