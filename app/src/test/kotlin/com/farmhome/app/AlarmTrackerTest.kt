package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmTrackerTest {
    private fun alert(id: String) = AlertLog(id, "12:00:$id", "", 1)

    @Test
    fun firstPollOnlyCreatesBaseline() {
        val (key, fresh) = AlarmTracker.freshAlerts(
            listOf(alert("3"), alert("2")),
            null,
        )
        assertEquals("3", key)
        assertTrue(fresh.isEmpty())
    }

    @Test
    fun returnsOnlyEventsNewerThanBaseline() {
        val (key, fresh) = AlarmTracker.freshAlerts(
            listOf(alert("5"), alert("4"), alert("3"), alert("2")),
            "3",
        )
        assertEquals("5", key)
        assertEquals(listOf("5", "4"), fresh.map { it.id })
    }

    @Test
    fun unchangedPollProducesNoDuplicateAlarm() {
        val (_, fresh) = AlarmTracker.freshAlerts(listOf(alert("5"), alert("4")), "5")
        assertTrue(fresh.isEmpty())
    }
}
