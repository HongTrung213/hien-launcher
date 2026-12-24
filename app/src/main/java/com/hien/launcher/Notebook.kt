package com.hien.launcher

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** Kiểu lặp của một lời nhắc. */
enum class Repeat(val title: String) {
    NONE("Không lặp"), DAY("Hằng ngày"), WORKDAY("Thứ Hai đến Thứ Sáu"), WEEK("Hằng tuần"), MONTH("Hằng tháng"), YEAR("Hằng năm"),
    LUNAR_MONTH("Hằng tháng theo âm lịch"), LUNAR_YEAR("Hằng năm theo âm lịch");

    /** Lần kế tiếp sau [after]. Luôn tính từ giờ gốc [base], nên việc ngày 31 không bị trôi về 28 sau tháng Hai. */
    fun next(base: Long, after: Long): Long {
        fun at(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }
        fun step(field: Int, every: Int = 1, ok: (Calendar) -> Boolean = { true }): Long {
            // Nhảy tới gần mốc trước, rồi mới dò từng bước
            val size = when (field) { Calendar.YEAR -> 366L; Calendar.MONTH -> 31L; else -> 1L } * every * 86_400_000L
            var k = ((after - base) / size - 1).coerceAtLeast(0).toInt()
            repeat(800) {
                val c = at(base).apply { add(field, k * every) }
                if (c.timeInMillis > after && ok(c)) return c.timeInMillis
                k++
            }
            return 0
        }
        return when (this) {
            NONE -> 0
            DAY -> step(Calendar.DAY_OF_YEAR)
            WORKDAY -> step(Calendar.DAY_OF_YEAR) { it.get(Calendar.DAY_OF_WEEK) !in listOf(Calendar.SATURDAY, Calendar.SUNDAY) }
            WEEK -> step(Calendar.DAY_OF_YEAR, 7)
            MONTH -> step(Calendar.MONTH)
            YEAR -> step(Calendar.YEAR)
            LUNAR_MONTH, LUNAR_YEAR -> {
                val b = Lunar.of(at(base))
                step(Calendar.DAY_OF_YEAR) { c ->
                    val l = Lunar.of(c)
                    // Tháng thiếu không có ngày 30: nhắc vào ngày 29, tức ngày cuối tháng
                    val day = l.day == b.day || (b.day == 30 && l.day == 29 && Lunar.of(at(c.timeInMillis).apply { add(Calendar.DAY_OF_YEAR, 1) }).day == 1)
                    day && (this == LUNAR_MONTH || (l.month == b.month && !l.leap))
                }
            }
        }
    }
}

/** Dòng đánh dấu trong ghi chú, lưu thẳng bằng chữ nên chia sẻ đi đâu cũng đọc được. */
object Checks {
    const val OPEN = "☐ "
    const val DONE = "☑ "

    private fun start(s: CharSequence, at: Int) = s.lastIndexOf('\n', (at - 1).coerceAtLeast(-1)).let { if (at == 0) 0 else it + 1 }

    /** Dòng chứa vị trí [at] đang có dấu gì, kèm chỗ bắt đầu của dòng. */
    fun at(s: CharSequence, at: Int): Pair<Int, String> {
        val i = start(s, at)
        return i to (if (s.startsWith(OPEN, i)) OPEN else if (s.startsWith(DONE, i)) DONE else "")
    }
}

/** Việc cần làm và ghi chú, chỉ nằm trên máy. */
object Notebook {
    class Task(var text: String, var done: Boolean = false, var at: Long = 0, var repeat: Repeat = Repeat.NONE, val id: Int = fresh()) {
        /** Giờ gốc người dùng đặt; các lần lặp tính từ đây. */
        var base = at
        /** Lần nhắc đã báo, để mở lại máy không báo trùng. */
        var rung = 0L
        /** Giờ báo lại sau khi bấm "Nhắc lại". */
        var snooze = 0L

        fun schedule(time: Long, r: Repeat) {
            at = time
            base = time
            repeat = if (time == 0L) Repeat.NONE else r
            snooze = 0
        }

        /** Lần báo gần nhất chưa báo; 0 là không có. */
        val ring: Long get() = if (done) 0 else listOf(if (at != rung) at else 0, snooze).filter { it > 0 }.minOrNull() ?: 0

        /** Xong một việc lặp nghĩa là chuyển sang lần sau. */
        fun finish(now: Long = System.currentTimeMillis()) {
            snooze = 0
            if (repeat == Repeat.NONE) done = true else at = repeat.next(base, maxOf(now, at))
        }
    }

    class Note(var text: String, var pinned: Boolean = false, var color: Int = 0, var at: Long = System.currentTimeMillis()) {
        val title get() = text.trim().substringBefore('\n').trim().removePrefix(Checks.OPEN).removePrefix(Checks.DONE).trim()
        val body get() = text.trim().substringAfter('\n', "").trim()
    }

    val tasks = mutableListOf<Task>()
    val notes = mutableListOf<Note>()
    private var loaded = false

    private fun fresh(): Int {
        var n: Int
        do n = (1..Int.MAX_VALUE).random() while (tasks.any { it.id == n })
        return n
    }

    fun load() {
        if (loaded) return
        loaded = true
        safe("đọc sổ tay") { decode(Prefs.sp.getString("notebook", "{}")!!) }
    }

    fun decode(s: String) {
        val o = JSONObject(s)
        tasks.clear()
        notes.clear()
        o.optJSONArray("tasks")?.let { a ->
            for (i in 0 until a.length()) a.getJSONObject(i).let { t ->
                val r = Repeat.entries.find { it.name == t.optString("r") } ?: Repeat.NONE
                tasks += Task(t.getString("t"), t.optBoolean("d"), t.optLong("at"), r, t.optInt("id").takeIf { it > 0 } ?: fresh()).apply {
                    base = t.optLong("base", at)
                    rung = t.optLong("rung")
                    snooze = t.optLong("z")
                }
            }
        }
        // Bản 1.3 trở về trước lưu ghi chú là chuỗi trơn
        o.optJSONArray("notes")?.let { a ->
            for (i in 0 until a.length()) notes += a.optJSONObject(i)?.let { Note(it.getString("t"), it.optBoolean("p"), it.optInt("c"), it.optLong("at")) } ?: Note(a.getString(i), at = 0)
        }
    }

    fun encode(): String = JSONObject()
        .put("tasks", JSONArray(tasks.map { t ->
            JSONObject().put("t", t.text).put("d", t.done).put("id", t.id).apply {
                if (t.at > 0) put("at", t.at).put("base", t.base).put("rung", t.rung).put("r", t.repeat.name)
                if (t.snooze > 0) put("z", t.snooze)
            }
        }))
        .put("notes", JSONArray(notes.map { JSONObject().put("t", it.text).put("p", it.pinned).put("c", it.color).put("at", it.at) })).toString()

    /** Ghim đứng trước, rồi tới ghi chú sửa gần đây. */
    fun sortedNotes() = notes.sortedWith(compareBy<Note> { !it.pinned }.thenByDescending { it.at })

    /** Chưa xong trước; trong đó việc có giờ xếp theo giờ, việc không giờ theo thứ tự thêm. */
    fun sortedTasks() = tasks.sortedWith(compareBy({ it.done }, { if (it.at > 0) it.at else Long.MAX_VALUE }))

    /** Nhiều nơi cùng hiện một danh sách, nên sửa ở đâu thì các nơi kia cũng phải vẽ lại. */
    var changed: () -> Unit = {}

    fun save() {
        Prefs.set("notebook", encode())
        Reminders.schedule()
        changed()
    }
}
