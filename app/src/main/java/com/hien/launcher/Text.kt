package com.hien.launcher

import java.text.Collator
import java.text.Normalizer

object VietText {
    private val marks = Regex("\\p{Mn}+")
    private val spaces = Regex("[^\\p{L}\\p{N}]+")
    private val collator: Collator by lazy { Collator.getInstance(VI) }

    /** "Máy Ảnh" thành "may anh": gõ không dấu vẫn tìm ra. */
    fun plain(s: String): String =
        marks.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "")
            .replace('đ', 'd').replace('Đ', 'D').lowercase(VI)
            .replace(spaces, " ").trim()

    /** Điểm khớp, càng nhỏ càng tốt; -1 là không khớp. */
    fun score(name: String, query: String): Int {
        if (query.isEmpty()) return 0
        val i = name.indexOf(query)
        if (i == 0) return if (name.length == query.length) 0 else 1
        if (i > 0) return if (name[i - 1] == ' ') 2 else 4
        val initials = name.split(' ').mapNotNull { it.firstOrNull() }.joinToString("")
        if (query.length > 1 && initials.startsWith(query)) return 3
        if (query.length > 2 && name.replace(" ", "").contains(query.replace(" ", ""))) return 5
        return -1
    }

    /** Chữ cái đầu để chia mục; Đ đứng riêng như bảng chữ cái tiếng Việt. */
    fun letter(label: String): String {
        val c = label.trim().firstOrNull() ?: return "#"
        if (c == 'đ' || c == 'Đ') return "Đ"
        val p = plain(c.toString()).firstOrNull() ?: return "#"
        return if (p in 'a'..'z') p.uppercase() else "#"
    }

    fun letterOrder(l: String): Int = when (l) {
        "#" -> 0
        "Đ" -> ('D' - 'A') * 2 + 3
        else -> (l[0] - 'A') * 2 + 2
    }

    val byLabel: Comparator<AppInfo> = Comparator { a, b ->
        val d = letterOrder(a.letter) - letterOrder(b.letter)
        if (d != 0) d else synchronized(collator) { collator.compare(a.label, b.label) }
    }
}
