package com.mischief.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ArrangeTest {
    private val home = listOf("a", "b", "c", "d")

    @Test
    fun `moving down and up keeps the rest in order`() {
        assertEquals(listOf("b", "c", "a", "d"), home.moved(0, 2))
        assertEquals(listOf("d", "a", "b", "c"), home.moved(3, 0))
    }

    @Test
    fun `out of range or same spot changes nothing`() {
        assertEquals(home, home.moved(1, 1))
        assertEquals(home, home.moved(-1, 2))
        assertEquals(home, home.moved(0, 4))
    }
}
