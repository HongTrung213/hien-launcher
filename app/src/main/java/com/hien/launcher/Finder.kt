package com.hien.launcher

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings

/** Danh bạ và mục cài đặt của máy, để ô tìm kiếm tìm được mọi thứ. */
object Finder {
    class Person(val name: String, val number: String) {
        val plain = VietText.plain(name)
        val digits = number.filter { it.isDigit() }
    }

    @Volatile private var people: List<Person> = emptyList()
    private var readAt = 0L

    fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Đọc danh bạ vào bộ nhớ, nhiều nhất mười phút một lần. [done] chỉ chạy khi có danh sách mới. */
    fun load(c: Context, done: () -> Unit) {
        val now = System.currentTimeMillis()
        if (!allowed(c) || now - readAt < 600_000) return
        readAt = now
        val cr = c.applicationContext.contentResolver
        Exec.io.execute {
            val got = safe("đọc danh bạ") {
                cr.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use { q ->
                    val out = ArrayList<Person>()
                    while (q.moveToNext()) {
                        val n = q.getString(1) ?: continue
                        out += Person(q.getString(0) ?: n, n)
                    }
                    out.distinctBy { it.name to it.digits.takeLast(9) }
                }
            } ?: return@execute
            people = got
            Exec.main.post(done)
        }
    }

    fun forget() { readAt = 0 }

    fun match(list: List<Person>, q: String): List<Person> {
        val digits = q.replace(" ", "").takeIf { it.length > 2 && it.all(Char::isDigit) }
        return list.mapNotNull { p ->
            val s = if (digits != null) (if (digits in p.digits) 0 else -1) else VietText.score(p.plain, q)
            // Khớp giữa chữ cho danh bạ thì ra quá nhiều người không liên quan
            if (s < 0 || s > 3) null else p to s
        }.sortedWith(compareBy({ it.second }, { it.first.plain })).take(4).map { it.first }
    }

    fun find(q: String) = match(people, q)

    fun dial(c: Context, number: String) = c.open(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)), "Máy không có ứng dụng gọi điện")
    fun text(c: Context, number: String) = c.open(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)), "Máy không có ứng dụng nhắn tin")

    class Place(val name: String, words: String, val action: String) { val plain = VietText.plain("$name $words").split(' ') }

    private val PLACES = listOf(
        Place("Wi-Fi", "wifi mạng không dây", Settings.ACTION_WIFI_SETTINGS), Place("Bluetooth", "tai nghe loa", Settings.ACTION_BLUETOOTH_SETTINGS),
        Place("Dữ liệu di động", "mạng 4g 5g roaming", Settings.ACTION_DATA_ROAMING_SETTINGS), Place("Chế độ máy bay", "airplane", Settings.ACTION_AIRPLANE_MODE_SETTINGS),
        Place("Pin", "tiết kiệm battery sạc", Intent.ACTION_POWER_USAGE_SUMMARY), Place("Màn hình", "độ sáng cỡ chữ display", Settings.ACTION_DISPLAY_SETTINGS),
        Place("Âm thanh", "âm lượng chuông rung", Settings.ACTION_SOUND_SETTINGS), Place("Bộ nhớ", "dung lượng lưu trữ storage", Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
        Place("Vị trí", "gps định vị", Settings.ACTION_LOCATION_SOURCE_SETTINGS), Place("Bảo mật", "mật khẩu vân tay khóa màn hình", Settings.ACTION_SECURITY_SETTINGS),
        Place("Ngày và giờ", "múi giờ", Settings.ACTION_DATE_SETTINGS), Place("Ngôn ngữ", "tiếng việt language", Settings.ACTION_LOCALE_SETTINGS),
        Place("Bàn phím", "nhập liệu gõ telex", Settings.ACTION_INPUT_METHOD_SETTINGS), Place("Quản lý ứng dụng", "gỡ cài đặt", Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS),
        Place("Trợ năng", "hỗ trợ tiếp cận accessibility", Settings.ACTION_ACCESSIBILITY_SETTINGS), Place("Tài khoản", "đồng bộ google", Settings.ACTION_SYNC_SETTINGS),
        Place("NFC", "chạm thanh toán", Settings.ACTION_NFC_SETTINGS), Place("VPN", "", Settings.ACTION_VPN_SETTINGS),
        Place("Truyền màn hình", "cast chiếu tivi", Settings.ACTION_CAST_SETTINGS), Place("Thông tin máy", "phiên bản android số máy", Settings.ACTION_DEVICE_INFO_SETTINGS),
        Place("Tùy chọn nhà phát triển", "developer usb gỡ lỗi", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), Place("Ứng dụng mặc định", "launcher trình duyệt", Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
    )

    /** Mỗi từ đã gõ phải là phần đầu của một từ trong tên hay từ khóa. */
    fun places(q: String): List<Place> {
        val words = q.split(' ').filter { it.isNotEmpty() }
        if (q.length < 2) return emptyList()
        return PLACES.filter { p -> words.all { w -> p.plain.any { it.startsWith(w) } } }.take(2)
    }
}
