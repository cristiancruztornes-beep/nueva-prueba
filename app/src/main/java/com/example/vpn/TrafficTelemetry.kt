package com.example.vpn

import kotlin.math.max

const val TRAFFIC_HISTORY_WINDOW_SAMPLES = 60

enum class TrafficChartMode(val label: String) {
    RATE("Velocidad"),
    TOTAL("Totales"),
}

data class TrafficSample(
    val timestampMs: Long,
    val txRateBps: Double,
    val rxRateBps: Double,
    val totalTxBytes: Long,
    val totalRxBytes: Long,
)

/**
 * Pure-Kotlin helper for 1 Hz traffic telemetry calculation,
 * 60-second sliding buffer management, chart scaling, and human-friendly formatting.
 */
object TrafficTelemetry {

    fun computeSample(
        nowMs: Long,
        currentTxBytes: Long,
        currentRxBytes: Long,
        prevTimestampMs: Long,
        prevTxBytes: Long,
        prevRxBytes: Long,
    ): TrafficSample {
        val elapsedSec = ((nowMs - prevTimestampMs).coerceAtLeast(100L)) / 1000.0
        val deltaTx = (currentTxBytes - prevTxBytes).coerceAtLeast(0L)
        val deltaRx = (currentRxBytes - prevRxBytes).coerceAtLeast(0L)
        return TrafficSample(
            timestampMs = nowMs,
            txRateBps = deltaTx / elapsedSec,
            rxRateBps = deltaRx / elapsedSec,
            totalTxBytes = currentTxBytes.coerceAtLeast(0L),
            totalRxBytes = currentRxBytes.coerceAtLeast(0L),
        )
    }

    fun appendSample(
        history: List<TrafficSample>,
        sample: TrafficSample,
        maxSamples: Int = TRAFFIC_HISTORY_WINDOW_SAMPLES,
    ): List<TrafficSample> {
        val next = history + sample
        return if (next.size > maxSamples) next.subList(next.size - maxSamples, next.size) else next
    }

    fun peakTxRate(history: List<TrafficSample>): Double =
        history.maxOfOrNull { it.txRateBps } ?: 0.0

    fun peakRxRate(history: List<TrafficSample>): Double =
        history.maxOfOrNull { it.rxRateBps } ?: 0.0

    /**
     * Computes a clean Y-axis ceiling with 15% headroom so curves never hug the top edge.
     */
    fun computeAxisCeiling(
        history: List<TrafficSample>,
        mode: TrafficChartMode,
        showTx: Boolean,
        showRx: Boolean,
    ): Double {
        if (history.isEmpty() || (!showTx && !showRx)) return 1024.0
        var maxVal = 0.0
        for (sample in history) {
            when (mode) {
                TrafficChartMode.RATE -> {
                    if (showTx) maxVal = max(maxVal, sample.txRateBps)
                    if (showRx) maxVal = max(maxVal, sample.rxRateBps)
                }
                TrafficChartMode.TOTAL -> {
                    if (showTx) maxVal = max(maxVal, sample.totalTxBytes.toDouble())
                    if (showRx) maxVal = max(maxVal, sample.totalRxBytes.toDouble())
                }
            }
        }
        return if (maxVal <= 0.0) 1024.0 else maxVal * 1.15
    }

    fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "${bytes} B"
        bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
    }

    fun formatRate(bytesPerSec: Double): String = when {
        bytesPerSec < 1024.0 -> "${bytesPerSec.toLong()} B/s"
        bytesPerSec < 1024.0 * 1024.0 -> "%.1f KB/s".format(bytesPerSec / 1024.0)
        else -> "%.2f MB/s".format(bytesPerSec / (1024.0 * 1024.0))
    }

    fun formatAxisValue(value: Double, mode: TrafficChartMode): String =
        if (mode == TrafficChartMode.RATE) formatRate(value) else formatBytes(value.toLong())
}
