package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormattersTest {
    @Test
    fun formatsPeople() {
        assertEquals("1 人", Formatters.people(1, false))
        assertEquals("1 person", Formatters.people(1, true))
        assertEquals("2 people", Formatters.people(2, true))
    }

    @Test
    fun formatsDuration() {
        assertEquals("59 秒", Formatters.duration(59, false))
        assertEquals("2 min", Formatters.duration(125, true))
        assertTrue(Formatters.duration(7_200, false).contains("小时"))
    }
}
