package com.hien.launcher

import java.text.Normalizer
import java.util.Calendar

/** Đọc giờ hẹn trong câu tiếng Việt: "Họp nhóm 15h30 mai", "cúng rằm hằng tháng", "uống thuốc 20 phút nữa". */
object Phrase {
    class Found(val text: String, val at: Long, val repeat: Repeat)

    /** Bỏ dấu nhưng giữ nguyên số ký tự, để vị trí tìm được khớp với câu gốc. */
    private fun fold(s: String) = buildString(s.length) {
        for (c in s) append(if (c == 'đ' || c == 'Đ') 'd' else Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0].lowercaseChar())
    }

    /** Câu có dấu thì phải khớp đúng dấu, để "tôi" không thành "tối"; câu gõ không dấu thì so bản bỏ dấu. */
    private class Pattern(s: String) {
        private val marked = Regex("$L(?:$s)$R")
        private val plain = Regex("$L(?:${fold(s)})$R")
        fun of(isMarked: Boolean) = if (isMarked) marked else plain
    }

    private const val L = "(?<![\\p{L}\\p{N}/.,:])"
    private const val R = "(?![\\p{L}\\p{N}/:])"
    private const val PART = "sáng|trưa|chiều|tối|đêm"

    private val later = Pattern("sau (\\d{1,3}|nửa) (phút|giờ|tiếng|ngày|tuần)|(\\d{1,3}|nửa) (phút|giờ|tiếng|ngày|tuần) nữa")
    private val clock = Pattern("(?:(?:lúc|vào) )?(?:($PART) )?(?:lúc )?(\\d{1,2})(?:h(\\d{2})?|:(\\d{2})| giờ(?: (\\d{2}))?)( rưỡi)?(?: ($PART))?")
    private val part = Pattern("($PART) (nay|mai)")
    private val day = Pattern("hôm nay|ngày mai|ngày kia|mai")
    private val week = Pattern("(?:(mỗi|hằng|hàng) )?(thứ (?:[2-7]|hai|ba|tư|năm|sáu|bảy)|chủ nhật)( tuần (?:sau|tới))?")
    private val date = Pattern("(?:ngày )?(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}))?( âm lịch| âm)?")
    private val dayOnly = Pattern("ngày (\\d{1,2})(?: tháng (\\d{1,2}))?( âm lịch| âm)?")
    private val moon = Pattern("(?:ngày )?(?:rằm|mùng (\\d{1,2})|mồng (\\d{1,2}))(?: tháng (\\d{1,2}|giêng|chạp))?")
    private val every = Pattern("(?:mỗi|hằng|hàng) (ngày|tuần|tháng|năm)")
    private val DAYS = mapOf("chu nhat" to 1, "thu hai" to 2, "thu ba" to 3, "thu tu" to 4, "thu nam" to 5, "thu sau" to 6, "thu bay" to 7)
    private val HOURS = mapOf("sang" to 8, "trua" to 12, "chieu" to 15, "toi" to 20, "dem" to 22)

    fun read(input: String, now: Long = System.currentTimeMillis()): Found {
        val s = Normalizer.normalize(input.trim(), Normalizer.Form.NFC)
        val low = buildString { for (c in s) append(c.lowercaseChar()) }
        val marked = fold(s) != low
        val left = StringBuilder(low)
        val cut = BooleanArray(s.length)
        fun find(p: Pattern) = p.of(marked).find(left)
        fun take(m: MatchResult) { for (i in m.range) { cut[i] = true; left.setCharAt(i, '\u0001') } }
        fun MatchResult.g(i: Int) = fold(groupValues[i].trim())
        val none = Found(s, 0, Repeat.NONE)

        find(later)?.let { m ->
            val n = m.g(1) + m.g(3)
            val minutes = when (m.g(2) + m.g(4)) { "phut" -> 1L; "gio", "tieng" -> 60L; "ngay" -> 1440L; else -> 10080L }
            val wait = if (n == "nua") minutes * 30_000 else n.toLong() * minutes * 60_000
            if (wait == 0L) return none
            take(m)
            return Found(rest(s, cut), now + wait, Repeat.NONE)
        }

        val c = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        var dated = false
        var lunar = false
        var weekly = false
        var period = ""
        var asked = ""

        find(every)?.let { m -> asked = m.g(1); take(m) }
        find(moon)?.let { m ->
            val d = (m.g(1) + m.g(2)).ifEmpty { "15" }.toInt()
            val month = when (val x = m.g(3)) { "" -> 0; "gieng" -> 1; "chap" -> 12; else -> x.toInt() }
            lunar = near(c, d, month, true)
            if (lunar) { dated = true; take(m) }
        }
        if (!dated) find(date)?.let { m ->
            lunar = m.g(4).isNotEmpty()
            val y = m.g(3).toIntOrNull()
            dated = if (y != null && !lunar) exact(c, m.g(1).toInt(), m.g(2).toInt(), y) else near(c, m.g(1).toInt(), m.g(2).toInt().takeIf { it > 0 } ?: 99, lunar)
            if (dated) take(m)
        }
        if (!dated) find(dayOnly)?.let { m ->
            lunar = m.g(3).isNotEmpty()
            dated = near(c, m.g(1).toInt(), m.g(2).toIntOrNull() ?: 0, lunar)
            if (dated) take(m)
        }
        if (!dated) find(part)?.takeIf { !named(s, it) }?.let { m ->
            period = m.g(1)
            if (m.g(2) == "mai") c.add(Calendar.DAY_OF_YEAR, 1)
            dated = true
            take(m)
        }
        if (!dated) find(week)?.let { m ->
            val want = DAYS[m.g(2)] ?: m.g(2).last().digitToInt()
            fun fromMonday(d: Int) = (d + 5) % 7
            val today = c.get(Calendar.DAY_OF_WEEK)
            c.add(Calendar.DAY_OF_YEAR, if (m.g(3).isNotEmpty()) 7 - fromMonday(today) + fromMonday(want) else (want - today + 7) % 7)
            if (m.g(1).isNotEmpty()) asked = "tuan"
            dated = true
            weekly = true
            take(m)
        }
        var hour = -1
        var minute = 0
        find(clock)?.takeIf { m -> m.g(2).toInt() <= 24 && listOf(3, 4, 5).all { (m.g(it).toIntOrNull() ?: 0) < 60 } }?.let { m ->
            hour = m.g(2).toInt()
            minute = (m.g(3) + m.g(4) + m.g(5)).toIntOrNull() ?: if (m.g(6).isNotEmpty()) 30 else 0
            val p = m.g(7).ifEmpty { m.g(1) }.ifEmpty { period }
            if ((p == "chieu" || p == "toi") && hour < 12 || p == "trua" && hour < 4 || p == "dem" && hour in 6..11) hour += 12
            else if (p == "dem" && hour == 12) hour = 24
            take(m)
        }
        // "mai" đứng lẻ dễ là tên người hay hoa mai, nên chỉ nhận khi nằm cạnh giờ hoặc ở đầu câu
        if (!dated) day.of(marked).findAll(left).firstOrNull { m ->
            m.value != "mai" || (!named(s, m) && (m.range.first == 0 || cut.getOrElse(m.range.first - 2) { false } || cut.getOrElse(m.range.last + 2) { false }))
        }?.let { m ->
            c.add(Calendar.DAY_OF_YEAR, when (fold(m.value)) { "hom nay" -> 0; "ngay kia" -> 2; else -> 1 })
            dated = true
            take(m)
        }
        if (hour < 0 && !dated && asked.isEmpty()) return none

        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.add(Calendar.HOUR_OF_DAY, if (hour >= 0) hour else HOURS[period] ?: 8)
        c.add(Calendar.MINUTE, minute)
        val repeat = when (asked) {
            "ngay" -> Repeat.DAY
            "tuan" -> Repeat.WEEK
            "thang" -> if (lunar) Repeat.LUNAR_MONTH else Repeat.MONTH
            "nam" -> if (lunar) Repeat.LUNAR_YEAR else Repeat.YEAR
            else -> Repeat.NONE
        }
        if (c.timeInMillis <= now) when {
            repeat != Repeat.NONE -> c.timeInMillis = repeat.next(c.timeInMillis, now)
            !dated -> c.add(Calendar.DAY_OF_YEAR, 1)
            weekly -> c.add(Calendar.DAY_OF_YEAR, 7)
            hour < 0 -> c.timeInMillis = now + 3_600_000
        }
        return if (c.timeInMillis <= now) none else Found(rest(s, cut), c.timeInMillis, repeat)
    }

    /** "Mai" viết hoa giữa câu là tên người. */
    private fun named(s: String, m: MatchResult) = (m.range.last - 2).let { it > 0 && s[it] == 'M' }

    private fun exact(c: Calendar, d: Int, m: Int, y: Int): Boolean {
        val t = c.clone() as Calendar
        t.isLenient = false
        t.set(y, m - 1, d)
        c.timeInMillis = safe("ngày hẹn") { t.timeInMillis } ?: return false
        return true
    }

    /** Dời [c] tới ngày [d] tháng [m] gần nhất kể từ hôm nay, dương hoặc âm lịch; tháng 0 là tháng nào cũng được. */
    private fun near(c: Calendar, d: Int, m: Int, lunar: Boolean): Boolean {
        if (d !in 1..31 || m !in 0..12) return false
        val t = c.clone() as Calendar
        repeat(1500) {
            val l = if (lunar) Lunar.of(t) else null
            val ok = if (l != null) l.day == d && (m == 0 || l.month == m && !l.leap)
                else t.get(Calendar.DAY_OF_MONTH) == d && (m == 0 || t.get(Calendar.MONTH) + 1 == m)
            if (ok) {
                c.timeInMillis = t.timeInMillis
                return true
            }
            t.add(Calendar.DAY_OF_YEAR, 1)
        }
        return false
    }

    /** Phần còn lại của câu sau khi bỏ giờ hẹn. */
    private fun rest(s: String, cut: BooleanArray): String {
        val t = s.filterIndexed { i, _ -> !cut[i] }.replace(Regex("\\s+"), " ").replace(Regex(" ([,.])"), "$1").trim(' ', ',', '.', '-')
            .replace(Regex("(?i)\\s+(lúc|vào|ngày|vào lúc)$"), "").trim()
        return if (t.isEmpty()) s else t.replaceFirstChar { it.uppercase(VI) }
    }
}
