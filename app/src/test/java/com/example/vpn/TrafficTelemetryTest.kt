package com.example.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficTelemetryTest {

    @Test
    fun computeSample_calculatesInstantaneousRatesAndTotals() {
        val sample = TrafficTelemetry.computeSample(
            nowMs = 2_000L,
            currentTxBytes = 3_048L,
            currentRxBytes = 10_240L,
            prevTimestampMs = 1_000L,
            prevTxBytes = 1_000L,
            prevRxBytes = 2_048L,
        )
        assertEquals(2048.0, sample.txRateBps, 0.01)
        assertEquals(8192.0, sample.rxRateBps, 0.01)
        assertEquals(3_048L, sample.totalTxBytes)
        assertEquals(10_240L, sample.totalRxBytes)
    }

    @Test
    fun computeSample_clampsNegativeDeltasAndTinyElapsedTime() {
        val sample = TrafficTelemetry.computeSample(
            nowMs = 1_000L,
            currentTxBytes = 500L,
            currentRxBytes = 100L,
            prevTimestampMs = 1_000L,
            prevTxBytes = 800L,
            prevRxBytes = 400L,
        )
        assertEquals(0.0, sample.txRateBps, 0.001)
        assertEquals(0.0, sample.rxRateBps, 0.001)
    }

    @Test
    fun appendSample_keepsSlidingWindowOf60Samples() {
        var list = emptyList<TrafficSample>()
        for (i in 1..75) {
            list = TrafficTelemetry.appendSample(
                list,
                TrafficSample(i * 1000L, i.toDouble(), i * 2.0, i * 10L, i * 20L),
            )
        }
        assertEquals(TRAFFIC_HISTORY_WINDOW_SAMPLES, list.size)
        assertEquals(16_000L, list.first().timestampMs)
        assertEquals(75_000L, list.last().timestampMs)
    }

    @Test
    fun computeAxisCeiling_addsHeadroomAndRespectsVisibleSeries() {
        val history = listOf(
            TrafficSample(1_000L, txRateBps = 1000.0, rxRateBps = 10_000.0, totalTxBytes = 5_000L, totalRxBytes = 50_000L),
        )
        assertEquals(11_500.0, TrafficTelemetry.computeAxisCeiling(history, TrafficChartMode.RATE, showTx = true, showRx = true), 0.1)
        assertEquals(1_150.0, TrafficTelemetry.computeAxisCeiling(history, TrafficChartMode.RATE, showTx = true, showRx = false), 0.1)
        assertEquals(57_500.0, TrafficTelemetry.computeAxisCeiling(history, TrafficChartMode.TOTAL, showTx = true, showRx = true), 0.1)
        assertEquals(1_024.0, TrafficTelemetry.computeAxisCeiling(emptyList(), TrafficChartMode.RATE, showTx = true, showRx = true), 0.1)
    }

    @Test
    fun formatters_produceHumanFriendlyUnits() {
        assertEquals("512 B", TrafficTelemetry.formatBytes(512L))
        assertTrue(TrafficTelemetry.formatBytes(2048L).endsWith("KB"))
        assertTrue(TrafficTelemetry.formatBytes(2L * 1024L * 1024L).endsWith("MB"))
        assertEquals("512 B/s", TrafficTelemetry.formatRate(512.0))
        assertTrue(TrafficTelemetry.formatRate(2048.0).endsWith("KB/s"))
        assertTrue(TrafficTelemetry.formatRate(2.0 * 1024.0 * 1024.0).endsWith("MB/s"))
    }
}
