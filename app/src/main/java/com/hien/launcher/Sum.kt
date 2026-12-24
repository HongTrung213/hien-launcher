package com.hien.launcher

import java.math.BigDecimal
import java.math.MathContext
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols

/** Máy tính nhỏ trong ô tìm kiếm: "1.500.000*8%", "(12+3,5)x2". Số viết theo kiểu Việt Nam. */
object Sum {
    private val number = Regex("\\d[\\d.,]*")
    private val thousands = Regex("\\d{1,3}(\\.\\d{3})+(,\\d+)?")

    /** Kết quả đã định dạng, hoặc null nếu [s] không phải phép tính. */
    fun of(s: String): String? {
        val t = s.replace(" ", "").replace('×', '*').replace('x', '*').replace('X', '*').replace('÷', '/').replace(':', '/').replace('−', '-').trimEnd('=')
        if (t.length !in 3..60 || t.none { it in "+-*/%^" } || t.any { !it.isDigit() && it !in "+-*/%^()., " }) return null
        val v = try { Parser(t).all() } catch (_: RuntimeException) { return null }
        return v?.let(::show)
    }

    fun show(v: BigDecimal): String = DecimalFormat("#,##0.########", DecimalFormatSymbols(VI).apply { groupingSeparator = '.'; decimalSeparator = ',' }).format(v)

    private class Parser(val s: String) {
        var i = 0
        /** Phải có ít nhất một phép tính; số trơn thì không cần tính. */
        var ops = 0

        fun all(): BigDecimal? = sum().takeIf { i == s.length && ops > 0 }
        private fun eat(c: Char) = (i < s.length && s[i] == c).also { if (it) i++ }

        private fun sum(): BigDecimal {
            var a = product().first
            while (true) {
                val sign = if (eat('+')) 1 else if (eat('-')) -1 else return a
                ops++
                val (b, percent) = product()
                // 200+10% là thêm 10% của 200, như máy tính bỏ túi
                val d = if (percent) a.multiply(b) else b
                a = if (sign > 0) a.add(d) else a.subtract(d)
            }
        }

        private fun product(): Pair<BigDecimal, Boolean> {
            var (a, percent) = power()
            while (true) {
                if (eat('*')) a = a.multiply(power().first, MathContext.DECIMAL64)
                else if (eat('/')) a = a.divide(power().first, MathContext.DECIMAL64)
                else return a to percent
                ops++
                percent = false
            }
        }

        private fun power(): Pair<BigDecimal, Boolean> {
            if (eat('-')) return power().let { it.first.negate() to it.second }
            var a = if (eat('(')) sum().also { check(eat(')')) } else {
                val m = checkNotNull(number.matchAt(s, i)).value
                i += m.length
                BigDecimal(if (thousands.matches(m)) m.replace(".", "").replace(',', '.') else m.replace(',', '.'))
            }
            var percent = false
            while (eat('%')) {
                a = a.movePointLeft(2)
                percent = true
                ops++
            }
            if (eat('^')) {
                ops++
                a = a.pow(power().first.intValueExact().also { check(it in 0..99) }, MathContext.DECIMAL64)
            }
            return a to percent
        }
    }
}
