package com.hien.launcher

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView

/** Quản lý trang: chạm để tới, nhấn giữ để sắp lại, ngôi nhà để chọn trang chính. */
@SuppressLint("ViewConstructor", "NotifyDataSetChanged")
class PageEditor(host: LauncherActivity, private val p: Palette) : Overlay(host, if (p.dark) 0xE6101318.toInt() else 0xE6323B47.toInt()) {
    private class Page(val old: Int, val picture: Bitmap?, val empty: Boolean)

    private val pages = host.store.let { s -> (0 until s.pages).map { i -> Page(i, host.pagePicture(i), s.items.none { it.page == i }) }.toMutableList() }
    private var home = pages[host.store.home]
    private val list = RecyclerView(host)
    private var added = 0
    private var go = -1

    private class Holder(v: View) : RecyclerView.ViewHolder(v)

    private val adapter: RecyclerView.Adapter<Holder> by lazy { object : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = pages.size + 1
        override fun getItemViewType(i: Int) = if (i < pages.size) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val tall = (host.root.height / (host.root.width.coerceAtLeast(1) / 3f) * dp(38)).toInt().coerceIn(dp(130), dp(210))
            val v = if (type == 1) FrameLayout(host).apply {
                background = host.ripple(0x26FFFFFF, dp(Corner.CARD).toFloat(), true)
                addView(host.icon(R.drawable.ic_add, -1), LayoutParams(dp(36), dp(36), Gravity.CENTER))
                contentDescription = "Thêm trang"
            } else host.column {
                background = host.ripple(0x26FFFFFF, dp(Corner.CARD).toFloat(), true)
                addView(ImageView(host).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(dp(6), dp(8), dp(6), 0) }, lp(MATCH, 0, 1f))
                addView(host.row {
                    addView(host.iconButton(R.drawable.ic_star, -1, "Đặt làm trang chính", true) {}, lp(0, dp(48), 1f))
                    addView(host.label("", 14, -1, Font.bold(host)).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP))
                    addView(host.iconButton(R.drawable.ic_delete, -1, "Xóa trang", true) {}, lp(0, dp(48), 1f))
                }, lp(MATCH, WRAP))
            }
            v.layoutParams = RecyclerView.LayoutParams(MATCH, tall + dp(48)).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) }
            return Holder(v)
        }

        override fun onBindViewHolder(h: Holder, i: Int) {
            if (i >= pages.size) return h.itemView.setOnClickListener { addPage() }
            val g = pages[i]
            val col = h.itemView as LinearLayout
            (col.getChildAt(0) as ImageView).setImageBitmap(g.picture)
            col.contentDescription = "Trang ${i + 1}" + if (g.empty) ", trống" else ""
            col.setOnClickListener { go = pages.indexOf(g); close() }
            val bar = col.getChildAt(1) as LinearLayout
            val star = bar.getChildAt(0) as ImageView
            val on = g === home
            star.imageTintList = tint(if (on) 0xFFFFC857.toInt() else 0x99FFFFFF.toInt())
            star.contentDescription = if (on) "Trang ${i + 1} đang là trang chính" else "Đặt trang ${i + 1} làm trang chính"
            star.setOnClickListener {
                home = g
                adapter.notifyDataSetChanged()
            }
            (bar.getChildAt(1) as TextView).text = "${i + 1}"
            bar.getChildAt(2).apply {
                contentDescription = "Xóa trang ${i + 1}"
                setOnClickListener { remove(g) }
            }
        }
    } }

    init {
        val col = host.column {
            isClickable = true
            setPadding(dp(12), host.insetTop + dp(12), dp(12), 0)
            addView(host.row {
                addView(host.label("Quản lý trang", 22, -1, Font.bold(host)), lp(0, WRAP, 1f, l = dp(8)))
                addView(host.pill("Xong", p, true) { close() }, lp(WRAP, dp(48)))
            }, lp(MATCH, WRAP))
            addView(host.label("Chạm để tới trang. Nhấn giữ rồi kéo để đổi thứ tự.", 14, 0xCCFFFFFF.toInt(), lines = 2), lp(MATCH, WRAP, l = dp(8), t = dp(6), b = dp(10)))
            addView(list, lp(MATCH, 0, 1f))
        }
        addView(col, LayoutParams(MATCH, MATCH))
        list.layoutManager = GridLayoutManager(host, 3)
        list.clipToPadding = false
        list.setPadding(0, 0, 0, host.insetBottom + dp(24))
        list.adapter = adapter
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0) {
            override fun getDragDirs(r: RecyclerView, h: RecyclerView.ViewHolder) = if (h.itemViewType == 1) 0 else super.getDragDirs(r, h)
            override fun canDropOver(r: RecyclerView, a: RecyclerView.ViewHolder, b: RecyclerView.ViewHolder) = b.itemViewType == 0
            override fun onMove(r: RecyclerView, a: RecyclerView.ViewHolder, b: RecyclerView.ViewHolder): Boolean {
                val from = a.bindingAdapterPosition
                val to = b.bindingAdapterPosition
                if (from !in pages.indices || to !in pages.indices) return false
                pages.add(to, pages.removeAt(from))
                adapter.notifyItemMoved(from, to)
                return true
            }
            override fun onSwiped(h: RecyclerView.ViewHolder, d: Int) {}
            override fun clearView(r: RecyclerView, h: RecyclerView.ViewHolder) {
                super.clearView(r, h)
                r.post { adapter.notifyDataSetChanged() } // số thứ tự trang đã đổi
            }
        }).attachToRecyclerView(list)
        list.scrollToPosition(host.homePage.coerceIn(pages.indices))
    }

    fun addPage() {
        if (pages.size >= LayoutStore.MAX_PAGES) return toast(host, "Tối đa ${LayoutStore.MAX_PAGES} trang")
        pages += Page(-1 - added++, null, true)
        adapter.notifyDataSetChanged()
        list.smoothScrollToPosition(pages.size)
    }

    private fun remove(g: Page) {
        fun now() {
            pages.remove(g)
            if (home === g) home = pages.first()
            adapter.notifyDataSetChanged()
        }
        when {
            pages.size == 1 -> toast(host, "Phải còn ít nhất một trang")
            g.empty -> now()
            else -> host.confirm("Xóa trang này?", "Biểu tượng và tiện ích trên trang sẽ bị bỏ khỏi màn hình. Ứng dụng vẫn còn trong máy.", "Xóa", danger = true) { now() }
        }
    }

    override fun onClosed() = host.applyPages(pages.map { it.old }, pages.indexOf(home).coerceAtLeast(0), go)
}

/** Đổi biểu tượng và tên của một ứng dụng, lối tắt hoặc thư mục. */
@SuppressLint("ViewConstructor")
class IconEditor(host: LauncherActivity, private val p: Palette, private val item: Item) : Overlay(host, SCRIM) {
    override val overKeyboard get() = true
    private val preview = ImageView(host)
    private val name = EditText(host)
    private var picked: Bitmap? = null
    private var reset = false
    private val app = if (item.type == Type.APP) Apps.get(item.key) else null

    init {
        val card = host.column {
            background = round(p.card, dp(Corner.SHEET).toFloat())
            setPadding(dp(20), dp(22), dp(20), dp(14))
            isClickable = true
            addView(host.label("Đổi biểu tượng và tên", 22, p.text, Font.bold(host)))
            addView(host.row {
                addView(preview, lp(dp(68), dp(68), r = dp(16)))
                addView(name, lp(0, dp(52), 1f))
            }, lp(MATCH, WRAP, t = dp(18), b = dp(10)))
        }
        name.apply {
            setText(item.title)
            hint = when (item.type) { Type.FOLDER -> "Tên thư mục"; else -> "Tên hiển thị" }
            setTextColor(p.text)
            setHintTextColor(p.dim)
            textSize = 16f
            typeface = Font.regular(host)
            background = round(p.field, dp(Corner.INNER).toFloat())
            setPadding(dp(14), 0, dp(14), 0)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            filters = arrayOf(android.text.InputFilter.LengthFilter(40))
        }
        fun line(icon: Int, text: String, run: () -> Unit) = card.addView(host.row {
            minimumHeight = dp(56)
            setPadding(dp(4), 0, dp(10), 0)
            background = host.ripple(0, dp(Corner.INNER).toFloat(), p.dark)
            addView(host.badge(icon, p), lp(dp(40), dp(40), r = dp(14)))
            addView(host.label(text, 16, p.text), lp(0, WRAP, 1f))
            setOnClickListener { run() }
        }, lp(MATCH, WRAP))
        line(R.drawable.ic_image, "Chọn ảnh trong máy") { host.pickPhoto(this) }
        line(R.drawable.ic_pack, "Chọn từ gói biểu tượng") { fromPack() }
        line(R.drawable.ic_apps, "Lấy từ ứng dụng khác") {
            host.showOverlay(IconGrid(host, p, "Biểu tượng của ứng dụng khác", { Apps.all.map { a -> IconGrid.Choice(a.label) { IconCache.original(a.key) } } }, ::use))
        }
        line(R.drawable.ic_undo, "Về mặc định") {
            reset = true
            picked = null
            app?.let { name.setText(it.activity?.label ?: it.label) }
            showDefault()
        }
        card.addView(host.row {
            gravity = Gravity.END
            addView(host.quiet("Hủy", p) { close() }, lp(WRAP, dp(48)))
            addView(host.pill("Lưu", p, true) { save() }, lp(WRAP, dp(48), l = dp(8)))
        }, lp(MATCH, WRAP, t = dp(10)))
        addView(ScrollView(host).apply { addView(card) }, LayoutParams(MATCH, WRAP, Gravity.CENTER).apply { setMargins(dp(20), 0, dp(20), 0) })
        val id = IconCache.idOf(item)
        if (item.type == Type.FOLDER && !(item.uid.isNotEmpty() && Custom.hasIcon(id))) showDefault()
        else if (item.type == Type.FOLDER) Exec.icons.execute { Custom.icon(id)?.let { b -> Exec.main.post { show(b) } } }
        else IconCache.load(item) { if (picked == null && !reset) show(it) }
    }

    private fun show(b: Bitmap) = preview.setImageDrawable(BitmapDrawable(resources, b))

    private fun showDefault() {
        when (item.type) {
            Type.FOLDER -> preview.setImageDrawable(FolderDrawable(item, preview, p.field))
            Type.APP -> Exec.icons.execute { IconCache.original(item.key)?.let { b -> Exec.main.post { if (picked == null) show(b) } } }
            else -> Exec.icons.execute {
                val d = Apps.shortcuts(item.pkg, item.serial, listOf(item.shortcutId)).firstOrNull()?.let(Apps::shortcutIcon) ?: return@execute
                val b = IconCache.render(d, IconCache.size, Prefs.iconShape)
                Exec.main.post { if (picked == null) show(b) }
            }
        }
    }

    fun use(b: Bitmap) {
        picked = b
        reset = false
        show(b)
    }

    private fun fromPack() {
        val packs = IconPack.installed(host)
        if (packs.isEmpty()) return host.confirm("Chưa có gói biểu tượng nào", "Cài một gói từ CH Play (tìm \"icon pack\") rồi quay lại đây. Hiên đọc được các gói làm cho Nova, ADW, GO.", "Tìm trên CH Play") {
            host.open(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://search?q=icon%20pack&c=apps")), "Máy không có CH Play")
        }
        fun show(i: Int) {
            val (pkg, label) = packs[i]
            host.showOverlay(IconGrid(host, p, label, {
                val k = IconPack.open(host, pkg)
                k?.all.orEmpty().map { n -> IconGrid.Choice(n.replace('_', ' ')) { k!!.drawable(n)?.let { d -> IconCache.render(d, Custom.SIZE, if (d is android.graphics.drawable.AdaptiveIconDrawable) Prefs.iconShape else "he_thong") } } }
            }, ::use))
        }
        if (packs.size == 1) show(0) else host.choose("Chọn gói", packs.map { it.second }, packs.indexOfFirst { it.first == Prefs.iconPack }) { show(it) }
    }

    private fun save() {
        val title = name.text.toString().trim()
        if (item.type == Type.FOLDER && picked != null && item.uid.isEmpty()) item.uid = java.util.UUID.randomUUID().toString()
        val ok = safe("lưu biểu tượng") {
            val id = IconCache.idOf(item)
            picked?.let { Custom.setIcon(id, it) }
            if (reset && (item.type != Type.FOLDER || item.uid.isNotEmpty())) Custom.setIcon(id, null)
        }
        if (ok == null) toast(host, "Không lưu được biểu tượng, có thể máy đã hết chỗ trống")
        if (app != null) Custom.setName(item.key, title.takeIf { it != app.activity?.label?.toString() })
        else if (title.isNotEmpty() || item.type == Type.FOLDER) item.title = title
        close()
        host.iconsChanged()
    }

    override fun onClosed() = host.hideKeyboard(this)
}

/** Lưới chọn hình, có ô tìm. Hình chỉ được vẽ khi cuộn tới, vì gói lớn có hàng nghìn hình. */
@SuppressLint("ViewConstructor", "NotifyDataSetChanged")
class IconGrid(host: LauncherActivity, private val p: Palette, title: String, load: () -> List<Choice>, private val pick: (Bitmap) -> Unit) : Overlay(host, SCRIM) {
    class Choice(val name: String, val make: () -> Bitmap?) { val plain = VietText.plain(name) }

    override val overKeyboard get() = true
    private var all: List<Choice> = emptyList()
    private var shown: List<Choice> = emptyList()
    private val thumbs = android.util.LruCache<Choice, Bitmap>(150)
    private val list = RecyclerView(host)
    private val state = host.label("Đang đọc…", 16, p.dim, lines = 2)
    private val field = EditText(host)

    init {
        val sheet = host.column {
            background = round(p.ground, dp(Corner.SHEET).toFloat())
            isClickable = true
            addView(host.row {
                addView(host.label(title, 22, p.text, Font.bold(host)), lp(0, WRAP, 1f))
                addView(host.iconButton(R.drawable.ic_close, p.text, "Đóng", p.dark) { close() }, lp(dp(48), dp(48)))
            }, lp(MATCH, WRAP, l = dp(20), t = dp(10), r = dp(8)))
            addView(field, lp(MATCH, dp(56), l = dp(16), r = dp(16), b = dp(8)))
            addView(state, lp(MATCH, WRAP, l = dp(20), t = dp(6), r = dp(20)))
            addView(list, lp(MATCH, 0, 1f))
        }
        field.apply {
            hint = "Tìm biểu tượng"
            setTextColor(p.text)
            setHintTextColor(p.dim)
            textSize = 16f
            typeface = Font.regular(host)
            setSingleLine()
            background = round(p.card, dp(Corner.PILL).toFloat())
            setPadding(dp(18), 0, dp(18), 0)
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) = filter()
            })
        }
        list.layoutManager = GridLayoutManager(host, 5)
        list.clipToPadding = false
        list.setPadding(dp(10), 0, dp(10), dp(48))
        list.adapter = adapter
        addView(sheet, LayoutParams(MATCH, MATCH).apply { topMargin = dp(48) })
        Exec.io.execute {
            val l = safe("đọc danh sách hình") { load() } ?: emptyList()
            Exec.main.post {
                all = l
                filter()
            }
        }
    }

    private fun filter() {
        val q = VietText.plain(field.text.toString())
        shown = if (q.isEmpty()) all else all.filter { VietText.score(it.plain, q) >= 0 }
        state.visibility = if (shown.isEmpty()) VISIBLE else GONE
        state.text = if (all.isEmpty()) "Không đọc được hình nào ở đây." else "Không có hình nào khớp."
        list.adapter?.notifyDataSetChanged()
    }

    private class Holder(v: View) : RecyclerView.ViewHolder(v)

    private val adapter get() = object : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = shown.size
        override fun onCreateViewHolder(g: ViewGroup, t: Int) = Holder(ImageView(host).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = host.ripple(0, dp(Corner.INNER).toFloat(), p.dark)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = RecyclerView.LayoutParams(MATCH, dp(68))
        })

        override fun onBindViewHolder(h: Holder, i: Int) {
            val c = shown[i]
            val v = h.itemView as ImageView
            v.contentDescription = c.name
            v.tag = c
            v.setImageBitmap(thumbs.get(c))
            if (thumbs.get(c) == null) Exec.icons.execute {
                if (v.tag !== c) return@execute // đã cuộn qua
                val b = safe("hình") { c.make() } ?: return@execute
                val s = Bitmap.createScaledBitmap(b, dp(52), dp(52), true)
                Exec.main.post { thumbs.put(c, s); if (v.tag === c) v.setImageBitmap(s) }
            }
            v.setOnClickListener {
                Exec.icons.execute {
                    val b = safe("hình") { c.make() }
                    Exec.main.post {
                        if (b == null) toast(host, "Không đọc được hình này") else {
                            close()
                            pick(b)
                        }
                    }
                }
            }
        }
    }

    override fun onClosed() = host.hideKeyboard(this)
}
