package com.hien.launcher

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

enum class Type { APP, SHORTCUT, FOLDER, WIDGET, CLOCK, SEARCH, QUICK, MONTH, TASKS, NOTES, COUNT }

/** Tiện ích do Hiên tự vẽ: tên, biểu tượng, số hàng khi mới thêm. */
enum class Builtin(val type: Type, val title: String, val icon: Int, val rows: Int) {
    QUICK(Type.QUICK, "Truy cập nhanh", R.drawable.ic_quick, 1),
    MONTH(Type.MONTH, "Lịch tháng, có âm lịch", R.drawable.ic_month, 3),
    TASKS(Type.TASKS, "Việc cần làm", R.drawable.ic_tasks, 2),
    NOTES(Type.NOTES, "Ghi chú", R.drawable.ic_note, 2),
    COUNT(Type.COUNT, "Đếm ngược", R.drawable.ic_count, 1),
    CLOCK(Type.CLOCK, "Đồng hồ và thời tiết", R.drawable.ic_partly, 1),
    SEARCH(Type.SEARCH, "Thanh tìm kiếm", R.drawable.ic_search, 1);

    companion object { val TYPES = entries.map { it.type }.toSet() }
}

const val DOCK = -1

/** Một thứ nằm trên màn hình chính, trong dock (page = DOCK) hoặc trong thư mục. */
class Item(
    val type: Type,
    var key: String = "",
    var title: String = "",
    var page: Int = 0,
    var x: Int = 0,
    var y: Int = 0,
    var w: Int = 1,
    var h: Int = 1,
    val widgetId: Int = 0,
    val shortcutId: String = "",
    val children: MutableList<Item> = mutableListOf(),
    /** Mã riêng của thư mục, để gắn biểu tượng người dùng chọn. */
    var uid: String = "",
) {
    /** Gói ứng dụng đứng sau mục này (rỗng với thư mục và tiện ích sẵn có). */
    val pkg get() = key.substringBefore('/')
    val serial get() = key.substringAfterLast('#', "0").toLongOrNull() ?: 0L

    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type.name); put("key", key); put("title", title); put("page", page)
        put("x", x); put("y", y); put("w", w); put("h", h)
        put("widgetId", widgetId); put("shortcutId", shortcutId)
        if (uid.isNotEmpty()) put("uid", uid)
        if (children.isNotEmpty()) put("children", JSONArray(children.map { it.toJson() }))
    }

    companion object {
        fun fromJson(o: JSONObject): Item? {
            val type = Type.entries.find { it.name == o.optString("type") } ?: return null
            val kids = o.optJSONArray("children")
            return Item(type, o.optString("key"), o.optString("title"), o.optInt("page"),
                o.optInt("x"), o.optInt("y"), o.optInt("w", 1).coerceAtLeast(1), o.optInt("h", 1).coerceAtLeast(1),
                o.optInt("widgetId"), o.optString("shortcutId"),
                (0 until (kids?.length() ?: 0)).mapNotNull { i -> kids!!.optJSONObject(i)?.let(::fromJson) }.toMutableList(), o.optString("uid"))
        }
    }
}

/** Phép tính vị trí trên lưới, không đụng tới Android nên kiểm thử được trực tiếp. */
object Grid {
    fun overlaps(a: Item, x: Int, y: Int, w: Int, h: Int) =
        a.x < x + w && x < a.x + a.w && a.y < y + h && y < a.y + a.h

    fun free(items: List<Item>, page: Int, x: Int, y: Int, w: Int, h: Int, cols: Int, rows: Int, ignore: Item? = null) =
        x >= 0 && y >= 0 && x + w <= cols && y + h <= rows &&
            items.none { it !== ignore && it.page == page && overlaps(it, x, y, w, h) }

    /** Ô trống gần (nx, ny) nhất, hoặc null nếu trang đã đầy. */
    fun nearest(items: List<Item>, page: Int, nx: Int, ny: Int, w: Int, h: Int, cols: Int, rows: Int, ignore: Item? = null): Pair<Int, Int>? {
        var best: Pair<Int, Int>? = null
        var bestD = Int.MAX_VALUE
        for (y in 0..rows - h) for (x in 0..cols - w) {
            val d = abs(x - nx) * 10 + abs(y - ny) * 11
            if (d < bestD && free(items, page, x, y, w, h, cols, rows, ignore)) {
                best = x to y
                bestD = d
            }
        }
        return best
    }

    /** Đặt mục vào trang đầu tiên còn chỗ, thiếu thì thêm trang. */
    fun place(items: MutableList<Item>, item: Item, cols: Int, rows: Int, fromPage: Int = 0) {
        item.w = item.w.coerceAtMost(cols)
        item.h = item.h.coerceAtMost(rows)
        var p = fromPage.coerceAtLeast(0)
        while (true) {
            val spot = nearest(items, p, 0, 0, item.w, item.h, cols, rows, item)
            if (spot != null) {
                item.page = p; item.x = spot.first; item.y = spot.second
                if (item !in items) items.add(item)
                return
            }
            p++
        }
    }

    /** Sau khi đổi kích thước lưới: giữ mục còn vừa chỗ, dời mục bị tràn hoặc chồng nhau. */
    fun reflow(items: MutableList<Item>, cols: Int, rows: Int, dockCols: Int, dockRows: Int = 2, oldCols: Int = 0) {
        // Tiện ích của Hiên đang rộng hết màn hình thì vẫn rộng hết màn hình ở lưới mới
        if (oldCols > 0) for (i in items) if (i.type in Builtin.TYPES && i.w == oldCols) i.w = cols
        val kept = mutableListOf<Item>()
        val moved = mutableListOf<Item>()
        for (i in items.sortedWith(compareBy({ it.page }, { it.y }, { it.x }))) {
            val dock = i.page == DOCK
            val c = if (dock) dockCols else cols
            val r = if (dock) dockRows else rows
            i.w = i.w.coerceIn(1, c)
            i.h = i.h.coerceIn(1, r)
            if (i.page >= DOCK && free(kept, i.page, i.x, i.y, i.w, i.h, c, r)) kept.add(i) else moved.add(i)
        }
        for (i in moved) {
            val near = i.page.coerceAtLeast(0)
            place(kept, i, cols, rows, near)
        }
        items.clear()
        items.addAll(kept)
    }

    /** Sắp lại trang theo [order]: phần tử thứ n là số cũ của trang nay đứng ở vị trí n. Trang không có trong [order] bị bỏ cùng mọi thứ trên đó. */
    fun arrange(items: MutableList<Item>, order: List<Int>): List<Item> {
        val gone = items.filter { it.page >= 0 && it.page !in order }
        items.removeAll(gone)
        for (i in items) if (i.page >= 0) i.page = order.indexOf(i.page)
        return gone
    }

    /** Gỡ khỏi màn hình hoặc khỏi thư mục; thư mục còn 1 mục thì trả mục đó về chỗ cũ. */
    fun remove(items: MutableList<Item>, item: Item) {
        if (items.remove(item)) return
        val folder = items.find { item in it.children } ?: return
        folder.children.remove(item)
        dissolve(items, folder)
    }

    fun dissolve(items: MutableList<Item>, folder: Item) {
        if (folder.children.size > 1) return
        items.remove(folder)
        folder.children.firstOrNull()?.let {
            it.page = folder.page; it.x = folder.x; it.y = folder.y; it.w = 1; it.h = 1
            items.add(it)
        }
    }
}

/** Bố cục màn hình, lưu nguyên tử ra tệp, luôn giữ một bản dự phòng đọc được. */
class LayoutStore(ctx: Context) {
    private val file = AtomicFile(File(ctx.filesDir, "bo-cuc.json"))
    private val backup = AtomicFile(File(ctx.filesDir, "bo-cuc.bak.json"))
    val items = mutableListOf<Item>()

    /** Số trang, tính cả trang trống người dùng đã thêm. */
    var pages = 1
        get() = maxOf(field, (items.maxOfOrNull { it.page } ?: 0) + 1, 1)

    /** Số cột lúc lưu lần cuối; 0 nếu tệp từ bản cũ. */
    var cols = 0

    /** Trang mở ra khi bấm nút Home. */
    var home = 0
        get() = field.coerceIn(0, pages - 1)

    /** @return false nếu chưa từng có bố cục (lần chạy đầu). */
    fun load(): Boolean {
        for (f in listOf(file, backup)) {
            val text = safe("mở bố cục") { String(f.readFully()) } ?: continue
            if (safe("đọc bố cục") { decode(text) } == null) continue
            if (f === file) write(backup, encode())
            return true
        }
        return false
    }

    fun save() {
        val text = encode()
        Exec.io.execute { write(file, text) }
    }

    fun saveNow() = write(file, encode())

    fun decode(text: String) {
        val list = parse(text)
        val o = JSONObject(text)
        items.clear()
        items.addAll(list)
        pages = o.optInt("pages", 1).coerceIn(1, MAX_PAGES)
        home = o.optInt("home", 0)
        cols = o.optInt("cols", 0)
    }

    fun encode(): String = JSONObject().put("version", 1).put("pages", pages).put("home", home).put("cols", cols).put("items", JSONArray(items.map { it.toJson() })).toString()

    private fun write(f: AtomicFile, text: String) {
        safe("ghi bố cục") {
            val out = f.startWrite()
            try {
                out.write(text.toByteArray())
                f.finishWrite(out)
            } catch (e: Exception) {
                f.failWrite(out)
                throw e
            }
        }
    }

    companion object {
        const val MAX_PAGES = 20

        fun parse(text: String): List<Item> {
            val a = JSONObject(text).getJSONArray("items")
            return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(Item::fromJson) }
                .filter { it.type != Type.FOLDER || it.children.isNotEmpty() }
        }
    }
}
