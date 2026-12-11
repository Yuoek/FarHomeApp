package com.farmhome.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SensorSnapshotTest {
    @Test
    fun ordersKnownMetricsForTheOverviewGrid() {
        val snapshot = snapshot(
            metrics = listOf(
                SensorMetric("co2", "ppm"),
                SensorMetric("temperature", "°C"),
                SensorMetric("humidity", "%"),
            ),
        )

        assertEquals(
            listOf("temperature", "humidity", "co2"),
            snapshot.orderedMetrics().map(SensorMetric::key),
        )
    }

    @Test
    fun usesTemperatureForTheTrendWhenAvailable() {
        val snapshot = snapshot(
            metrics = listOf(
                SensorMetric("nh3", "ppm"),
                SensorMetric("temperature", "°C"),
            ),
        )

        assertEquals("temperature", snapshot.trendMetric()?.key)
    }

    @Test
    fun hasNoTrendWhenNoMetricsAreAvailable() {
        assertNull(snapshot(metrics = emptyList()).trendMetric())
    }

    private fun snapshot(metrics: List<SensorMetric>) = SensorSnapshot(
        source = "sensor.csv",
        dataset = "student1",
        simulated = true,
        count = 0,
        from = "",
        to = "",
        sampleIntervalSeconds = 3,
        metrics = metrics,
        stats = emptyMap(),
        latest = null,
        readings = emptyList(),
    )
}
