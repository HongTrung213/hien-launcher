package com.hien.launcher

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.MediaStore
import android.provider.Settings
import android.view.View
import android.widget.Toast
import org.json.JSONObject

class AppInfo(val key: String, val label: String, val component: ComponentName, val user: UserHandle, val activity: LauncherActivityInfo?) {
    val plain = VietText.plain(label)
    val letter = VietText.letter(label)
    val pkg: String get() = component.packageName
}

fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

/** Danh sách ứng dụng, tự cập nhật khi cài, gỡ hoặc nâng cấp. */
object Apps {
    private lateinit var ctx: Context
    private lateinit var la: LauncherApps
    private lateinit var um: UserManager

    @Volatile var all: List<AppInfo> = emptyList()
        private set
    @Volatile private var byKey: Map<String, AppInfo> = emptyMap()
    @Volatile var loaded = false
        private set

    val onChange = mutableListOf<() -> Unit>()
    val onRemoved = mutableListOf<(String, Long) -> Unit>()

    fun init(c: Context) {
        ctx = c
        la = c.getSystemService(LauncherApps::class.java)
        um = c.getSystemService(UserManager::class.java)
        safe("đăng ký theo dõi ứng dụng") { la.registerCallback(callback, Exec.main) }
        Usage.load()
        reload()
    }

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(p: String, u: UserHandle) {
            IconCache.evict(p)
            packGone(p)
            val s = serial(u)
            onRemoved.toList().forEach { it(p, s) }
            schedule()
        }
        override fun onPackageAdded(p: String, u: UserHandle) = changed(p)
        override fun onPackageChanged(p: String, u: UserHandle) = changed(p)
        override fun onPackagesAvailable(p: Array<out String>, u: UserHandle, r: Boolean) = p.forEach(::changed)
        override fun onPackagesUnavailable(p: Array<out String>, u: UserHandle, r: Boolean) = schedule()
        override fun onShortcutsChanged(p: String, s: MutableList<ShortcutInfo>, u: UserHandle) {}
        private fun packGone(p: String) {
            if (p != Prefs.iconPack) return
            IconPack.forget()
            IconCache.clear()
        }
        private fun changed(p: String) {
            IconCache.evict(p)
            packGone(p)
            schedule()
        }
    }

    private val reloadTask = Runnable { reload() }
    private fun schedule() {
        Exec.main.removeCallbacks(reloadTask)
        Exec.main.postDelayed(reloadTask, 250)
    }

    fun serial(u: UserHandle) = safe("mã người dùng") { um.getSerialNumberForUser(u) } ?: 0L
    fun user(serial: Long): UserHandle = safe("người dùng") { um.getUserForSerialNumber(serial) } ?: Process.myUserHandle()
    fun get(key: String) = byKey[key]
    fun visible(): List<AppInfo> = Prefs.hidden.let { h -> all.filter { it.key !in h } }

    fun reload() = Exec.io.execute {
        val list = query() ?: return@execute
        Exec.main.post {
            all = list
            byKey = list.associateBy { it.key }
            loaded = true
            onChange.toList().forEach { it() }
        }
    }

    private fun query(): List<AppInfo>? {
        val out = mutableListOf<AppInfo>()
        var ok = false
        for (u in safe("hồ sơ") { la.profiles } ?: listOf(Process.myUserHandle())) {
            val s = serial(u)
            val acts = safe("liệt kê ứng dụng") { la.getActivityList(null, u) } ?: continue
            ok = true
            for (a in acts) {
                val key = "${a.componentName.flattenToShortString()}#$s"
                val label = Custom.name(key) ?: safe("tên ứng dụng") { a.label?.toString() }?.ifBlank { null } ?: a.componentName.packageName
                out += AppInfo(key, label, a.componentName, u, a)
            }
        }
        return if (ok) out.distinctBy { it.key }.sortedWith(VietText.byLabel) else null
    }

    /** Ứng dụng còn trong máy không (kể cả khi đang tắt hoặc nằm trên thẻ nhớ đã tháo). */
    fun installed(pkg: String, serial: Long): Boolean = try {
        la.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES, user(serial))
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    } catch (_: Exception) {
        true
    }

    fun launch(from: View?, key: String) {
        val app = get(key)
        val comp = app?.component ?: ComponentName.unflattenFromString(key.substringBefore('#')) ?: return
        val user = app?.user ?: user(key.substringAfterLast('#', "0").toLongOrNull() ?: 0)
        Bubbles.leaving(comp.packageName)
        val done = safe("mở ứng dụng") { la.startMainActivity(comp, user, bounds(from), options(from)) }
        if (done == null) toast(ctx, "Không mở được ứng dụng này") else Usage.record(key)
    }

    fun details(key: String, serial: Long) {
        val comp = ComponentName.unflattenFromString(key.substringBefore('#'))
        if (comp != null) safe("thông tin ứng dụng") { la.startAppDetailsActivity(comp, user(serial), null, null) }
    }

    fun uninstall(a: Context, key: String) {
        val pkg = key.substringBefore('/')
        val i = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", pkg, null)).putExtra(Intent.EXTRA_USER, user(key.substringAfterLast('#').toLongOrNull() ?: 0))
        if (safe("gỡ cài đặt") { a.startActivity(i) } == null) toast(a, "Không gỡ được ứng dụng này")
    }

    fun shortcuts(pkg: String, serial: Long, ids: List<String>? = null): List<ShortcutInfo> = safe("lối tắt") {
        if (!la.hasShortcutHostPermission()) return emptyList()
        val q = LauncherApps.ShortcutQuery().setPackage(pkg)
        var flags = LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
        if (ids != null) q.setShortcutIds(ids)
        else flags = LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
        q.setQueryFlags(flags)
        la.getShortcuts(q, user(serial))
    } ?: emptyList()

    fun shortcutIcon(s: ShortcutInfo) = safe("ảnh lối tắt") { la.getShortcutIconDrawable(s, ctx.resources.displayMetrics.densityDpi) }

    fun launchShortcut(from: View?, pkg: String, id: String, serial: Long) {
        Bubbles.leaving(pkg)
        if (safe("mở lối tắt") { la.startShortcut(pkg, id, bounds(from), options(from), user(serial)) } == null)
            toast(ctx, "Không mở được lối tắt này")
    }

    /** Báo hệ thống danh sách lối tắt đang được ghim, để ứng dụng không tưởng đã bị gỡ. */
    fun pin(pkg: String, serial: Long, ids: List<String>) {
        safe("ghim lối tắt") { if (la.hasShortcutHostPermission()) la.pinShortcuts(pkg, ids, user(serial)) }
    }

    private fun bounds(v: View?): Rect? = v?.let { Rect().also { r -> it.getGlobalVisibleRect(r) } }
    private fun options(v: View?): Bundle? = v?.let { ActivityOptions.makeClipRevealAnimation(it, 0, 0, it.width, it.height).toBundle() }

    /** Bố cục lần đầu: đồng hồ, tìm kiếm, vài ứng dụng quen dùng, thư mục Google và dock. */
    fun defaultLayout(cols: Int, rows: Int, dockCols: Int): MutableList<Item> {
        val pm = ctx.packageManager
        val mine = all.filter { it.user == Process.myUserHandle() && it.pkg != ctx.packageName }
        fun byIntent(i: Intent): AppInfo? {
            val ai = safe("ứng dụng mặc định") { pm.resolveActivity(i, 0)?.activityInfo } ?: return null
            return mine.find { it.component.className == ai.name && it.pkg == ai.packageName } ?: mine.find { it.pkg == ai.packageName }
        }
        fun category(c: String) = byIntent(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, c))
        fun any(vararg p: String) = p.firstNotNullOfOrNull { n -> mine.find { it.pkg == n } }

        val items = mutableListOf<Item>()
        val used = HashSet<String>()
        fun item(a: AppInfo) = Item(Type.APP, a.key, a.label)

        val phone = byIntent(Intent(Intent.ACTION_DIAL))
        val sms = category(Intent.CATEGORY_APP_MESSAGING)
        val web = byIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))) ?: any("com.android.chrome")
        val cam = byIntent(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        val photos = any("com.google.android.apps.photos", "com.sec.android.gallery3d", "com.miui.gallery") ?: category(Intent.CATEGORY_APP_GALLERY)
        val contacts = category(Intent.CATEGORY_APP_CONTACTS)
        val calc = category(Intent.CATEGORY_APP_CALCULATOR)
        val dock = listOfNotNull(phone, sms, web, cam, photos, contacts, calc).distinctBy { it.key }
        dock.take(dockCols * Prefs.dockRows).forEachIndexed { i, a ->
            used += a.key
            items += item(a).apply { page = DOCK; x = i % dockCols; y = i / dockCols }
        }

        items += Item(Type.CLOCK, page = 0, x = 0, y = 0, w = cols, h = 1)
        items += Item(Type.SEARCH, page = 0, x = 0, y = 1, w = cols, h = 1)

        val wanted = listOfNotNull(
            any("com.zing.zalo"), any("com.facebook.katana"), any("com.facebook.orca"), any("com.google.android.youtube"),
            any("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"), any("com.google.android.apps.maps"),
            any("com.shopee.vn"), any("com.mservice.momotransfer"), any("com.android.vending"),
            category(Intent.CATEGORY_APP_EMAIL), category(Intent.CATEGORY_APP_CALENDAR), category(Intent.CATEGORY_APP_MUSIC),
            byIntent(Intent(Settings.ACTION_SETTINGS)), byIntent(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)),
            category(Intent.CATEGORY_APP_FILES),
        ).distinctBy { it.key }.filter { it.key !in used }
        val google = mine.filter { it.pkg.startsWith("com.google.android.") && it.key !in used && wanted.none { w -> w.key == it.key } }

        // Xếp từ hàng dưới cùng lên để ngón cái với tới, giữ hàng 3 trống cho thoáng
        val cells = cols * 2
        val start = (rows - 2).coerceAtLeast(2)
        val list = wanted.take(cells - 1).map(::item).toMutableList()
        if (google.size > 1) list += Item(Type.FOLDER, title = "Google", children = google.take(12).map(::item).toMutableList())
        list.forEachIndexed { i, it ->
            it.page = 0; it.x = i % cols; it.y = start + i / cols
            if (it.y < rows) items += it else Grid.place(items, it, cols, rows, 0)
        }
        return items
    }
}

/** Số lần mở, chỉ đếm trong launcher và chỉ nằm trên máy. */
object Usage {
    private class U(var n: Double, var last: Long)
    private val map = HashMap<String, U>()

    fun load() {
        safe("đọc lượt mở") {
            val o = JSONObject(Prefs.sp.getString("usage", "{}")!!)
            for (k in o.keys()) o.getJSONArray(k).let { map[k] = U(it.getDouble(0), it.getLong(1)) }
        }
    }

    fun record(key: String) {
        val now = System.currentTimeMillis()
        val u = map.getOrPut(key) { U(0.0, now) }
        u.n = decayed(u.n, now - u.last) + 1
        u.last = now
        val o = JSONObject()
        for ((k, v) in map.entries.sortedByDescending { it.value.last }.take(200)) o.put(k, org.json.JSONArray(listOf(v.n, v.last)))
        Prefs.sp.edit().putString("usage", o.toString()).apply()
    }

    /** Lượt mở giảm một nửa sau mỗi tuần, để danh sách bám theo thói quen gần đây. */
    fun decayed(n: Double, elapsed: Long) = n * Math.pow(0.5, elapsed.coerceAtLeast(0) / (7 * 86_400_000.0))

    fun recent(n: Int) = pick(n) { it.last.toDouble() }
    fun frequent(n: Int) = System.currentTimeMillis().let { now -> pick(n) { decayed(it.n, now - it.last) } }

    private inline fun pick(n: Int, crossinline by: (U) -> Double): List<AppInfo> {
        val h = Prefs.hidden
        return map.entries.sortedByDescending { by(it.value) }.asSequence().filter { it.key !in h }.mapNotNull { Apps.get(it.key) }.take(n).toList()
    }
}
