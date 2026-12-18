package com.mischief.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalculatorTest {
    private fun calc(s: String) = Calculator.evaluate(s)?.let(Calculator::format)

    @Test
    fun answersSums() {
        assertEquals("48", calc("12*4"))
        assertEquals("14", calc("2 + 3 × 4"))
        assertEquals("20", calc("(2+3)*4"))
        assertEquals("2.5", calc("5÷2"))
        assertEquals("512", calc("2^3^2"))
        assertEquals("15", calc("10% * 150"))
        assertEquals("-1", calc("-3+2"))
        assertEquals("1234.5", calc("1,234 + 0.5"))
        assertEquals("6", calc("2(3)"))
        assertEquals("0.333333333333", calc("1/3"))
        assertEquals("0.3", calc("0.1+0.2"))
        assertEquals("9", calc("(4+5"))
        assertEquals("6", calc("2x3"))
    }

    @Test
    fun leavesOtherTextAlone() {
        assertNull(calc("maps"))
        assertNull(calc("42"))
        assertNull(calc("-5"))
        assertNull(calc("xbox"))
        assertNull(calc("2+"))
        assertNull(calc("1/0"))
        assertNull(calc("()"))
        assertNull(calc(""))
    }
}
