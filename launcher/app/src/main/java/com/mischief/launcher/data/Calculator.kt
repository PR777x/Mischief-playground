package com.mischief.launcher.data

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.abs
import kotlin.math.pow

/**
 * Sums typed into search: + − × ÷ ^ %, brackets and decimals. Only answers when the text is
 * clearly a sum (digits and at least one operator), so app names never turn into numbers.
 */
object Calculator {
    /** The answer, or null when [text] isn't a sum. */
    fun evaluate(text: String): Double? {
        val expr = text.trim()
            .replace('×', '*').replace('x', '*').replace('X', '*').replace('÷', '/').replace('−', '-')
            .replace(",", "").replace(" ", "")
            .removeSuffix("=")
        if (expr.isEmpty() || expr.any { it !in "0123456789.+-*/^%()" }) return null
        if (expr.none { it.isDigit() }) return null
        // A lone number (or "-5") is not a sum.
        if (expr.drop(1).none { it in "+-*/^%(" }) return null
        return runCatching {
            val p = Parser(expr)
            val v = p.sum()
            if (p.pos != expr.length) null else v
        }.getOrNull()?.takeIf { it.isFinite() }
    }

    /** "12", "0.3333333333", "1.5E+20": short and without float noise. */
    fun format(value: Double): String {
        if (value == 0.0) return "0"
        if (abs(value) >= 1e15 || abs(value) < 1e-9) return BigDecimal(value, MathContext(10)).stripTrailingZeros().toString()
        return BigDecimal(value, MathContext(12)).stripTrailingZeros().toPlainString()
    }

    private class Parser(val s: String) {
        var pos = 0

        fun sum(): Double {
            var v = product()
            while (pos < s.length && (s[pos] == '+' || s[pos] == '-')) {
                val op = s[pos++]
                val r = product()
                v = if (op == '+') v + r else v - r
            }
            return v
        }

        fun product(): Double {
            var v = power()
            while (pos < s.length && (s[pos] == '*' || s[pos] == '/' || s[pos] == '(')) {
                val op = if (s[pos] == '(') '*' else s[pos++] // "2(3)" means 2×3
                val r = power()
                v = if (op == '*') v * r else v / r
            }
            return v
        }

        fun power(): Double {
            val base = unary()
            if (pos < s.length && s[pos] == '^') {
                pos++
                return base.pow(power()) // right-associative
            }
            return base
        }

        fun unary(): Double {
            if (pos < s.length && s[pos] == '-') { pos++; return -unary() }
            if (pos < s.length && s[pos] == '+') { pos++; return unary() }
            var v = atom()
            while (pos < s.length && s[pos] == '%') { pos++; v /= 100 }
            return v
        }

        fun atom(): Double {
            if (pos < s.length && s[pos] == '(') {
                pos++
                val v = sum()
                if (pos < s.length && s[pos] == ')') pos++ // a missing ")" at the end is forgiven
                return v
            }
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
            require(pos > start)
            return s.substring(start, pos).toDouble()
        }
    }
}
