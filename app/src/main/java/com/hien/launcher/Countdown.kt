package com.hien.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.view.Gravity
import java.util.Calendar

/**
 * Một ngày để đếm tới, ghi gọn trong một chuỗi: "am:1-1" là hằng năm theo âm lịch,
 * "nam:14-2" là hằng năm theo dương lịch, "ngay:2027-6-30" là chỉ một lần.
 */
object Countdown {
    class Preset(val name: String, val key: String)
    val PRESETS = listOf(Preset("Tết Nguyên đán", "am:1-1"), Preset("Rằm tháng Giêng", "am:15-1"), Preset("Giỗ Tổ Hùng Vương", "am:10-3"),
        Preset("Trung thu", "am:15-8"), Preset("Giáng sinh", "nam:25-12"), Preset("Tết Dương lịch", "nam:1-1"),
        Preset("Lễ tình nhân", "nam:14-2"), Preset("Ngày 30/4", "nam:30-4"), Preset("Quốc khánh 2/9", "nam:2-9"))

    private fun midnight(c: Calendar) = (c.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }

    /** Ngày gần nhất từ hôm nay trở đi. Ngày một lần đã qua thì vẫn trả về, để đếm ngược lên. */
    fun next(key: String, now: Calendar = Calendar.getInstance()): Calendar? {
        val today = midnight(now)
        val n = key.substringAfter(':').split('-').mapNotNull { it.toIntOrNull() }
        when (key.substringBefore(':')) {
            "ngay" -> return if (n.size != 3) null else today.apply { set(n[0], n[1] - 1, n[2]) }
            "nam", "am" -> {
                if (n.size != 2) return null
                val lunar = key.startsWith("am")
                val c = today.clone() as Calendar
                repeat(1500) {
                    val hit = if (lunar) Lunar.of(c).let { l ->
                        // Năm mà tháng ấy thiếu ngày 30 thì tính vào ngày 29
                        l.month == n[1] && !l.leap && (l.day == n[0] || (n[0] == 30 && l.day == 29 && Lunar.of((c.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }).day == 1))
                    } else c.get(Calendar.DAY_OF_MONTH) == n[0] && c.get(Calendar.MONTH) + 1 == n[1]
                    if (hit) return c
                    c.add(Calendar.DAY_OF_YEAR, 1)
                }
            }
        }
        return null
    }

    fun days(to: Calendar, now: Calendar = Calendar.getInstance()) = Math.round((midnight(to).timeInMillis - midnight(now).timeInMillis) / 86_400_000.0).toInt()

    /** Chọn ngày cho một ô đếm ngược. */
    fun edit(a: Activity, now: String, done: (String, String) -> Unit) {
        a.choose("Đếm ngược tới", PRESETS.map { it.name } + "Ngày khác…", PRESETS.indexOfFirst { it.key == now }) { i ->
            if (i < PRESETS.size) return@choose done(PRESETS[i].name, PRESETS[i].key)
            a.ask("Đếm ngược tới ngày gì?", "", "Ví dụ: Sinh nhật mẹ", false, null) { name ->
                a.pickDate { c ->
                    val l = Lunar.of(c)
                    val d = c.get(Calendar.DAY_OF_MONTH)
                    val m = c.get(Calendar.MONTH) + 1
                    a.choose("Lặp lại", listOf("Chỉ một lần", "Hằng năm, ngày $d/$m", "Hằng năm, ngày ${l.day}/${l.month} âm lịch"), 1) { r ->
                        done(name, when (r) { 0 -> "ngay:${c.get(Calendar.YEAR)}-$m-$d"; 1 -> "nam:$d-$m"; else -> "am:${l.day}-${l.month}" })
                    }
                }
            }
        }
    }
}

/** Ô đếm ngược: tên và ngày bên trái, số ngày còn lại bên phải. */
@SuppressLint("ViewConstructor", "SetTextI18n")
class CountTile(private val host: LauncherActivity, p: Palette, private val item: Item, edit: () -> Unit) : PanelTile(host, p) {
    private val name = host.label("", 16, p.text, Font.bold(host))
    private val date = host.label("", 13, p.dim)
    private val number = host.label("", 38, p.text, Font.light(host))
    private val unit = host.label("", 14, p.dim, Font.medium(host))
    private var day = ""

    init {
        card.addView(host.row {
            setPadding(dp(18), 0, dp(18), 0)
            addView(host.column {
                addView(name)
                addView(date, lp(WRAP, WRAP, t = dp(5)))
            }, lp(0, WRAP, 1f))
            addView(number)
            addView(unit, lp(WRAP, WRAP, l = dp(8)))
            setOnClickListener { edit() }
        }, LayoutParams(MATCH, MATCH))
        update()
    }

    /** Gọi mỗi phút; chỉ tính lại khi sang ngày mới. */
    fun update() {
        val now = Calendar.getInstance()
        val stamp = "${now.get(Calendar.YEAR)} ${now.get(Calendar.DAY_OF_YEAR)} ${item.key}"
        if (stamp == day) return
        day = stamp
        name.text = item.title.ifEmpty { "Đếm ngược" }
        val to = Countdown.next(item.key, now)
        if (to == null) {
            date.text = "Chạm để chọn ngày"
            number.text = ""
            unit.text = ""
            return
        }
        val n = Countdown.days(to, now)
        val year = if (to.get(Calendar.YEAR) == now.get(Calendar.YEAR)) "" else "/${to.get(Calendar.YEAR)}"
        date.text = "${Time.weekday(to)} ${to.get(Calendar.DAY_OF_MONTH)}/${to.get(Calendar.MONTH) + 1}$year"
        number.visibility = if (n == 0) GONE else VISIBLE
        number.text = "${Math.abs(n)}"
        unit.text = if (n == 0) "Hôm nay" else if (n > 0) "ngày nữa" else "ngày trước"
        contentDescription = "${name.text}, ${date.text}, ${if (n == 0) "" else number.text} ${unit.text}"
    }
}
