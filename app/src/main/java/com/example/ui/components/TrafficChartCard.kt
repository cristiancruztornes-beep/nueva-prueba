package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MonoCompactStyle
import com.example.vpn.TRAFFIC_HISTORY_WINDOW_SAMPLES
import com.example.vpn.TrafficChartMode
import com.example.vpn.TrafficSample
import com.example.vpn.TrafficTelemetry

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrafficChartCard(
    history: List<TrafficSample>,
    isSampling: Boolean,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    var mode by rememberSaveable { mutableStateOf(TrafficChartMode.RATE) }
    var showTx by rememberSaveable { mutableStateOf(true) }
    var showRx by rememberSaveable { mutableStateOf(true) }

    val txColor = scheme.primary
    val rxColor = scheme.secondary

    val latest = history.lastOrNull()
    val peakTx = remember(history) { TrafficTelemetry.peakTxRate(history) }
    val peakRx = remember(history) { TrafficTelemetry.peakRxRate(history) }
    val ceiling = remember(history, mode, showTx, showRx) {
        TrafficTelemetry.computeAxisCeiling(history, mode, showTx, showRx)
    }

    val txSummary = remember(latest, peakTx, mode) {
        if (mode == TrafficChartMode.RATE) {
            "TX ${TrafficTelemetry.formatRate(latest?.txRateBps ?: 0.0)} · pico ${TrafficTelemetry.formatRate(peakTx)}"
        } else {
            "TX ${TrafficTelemetry.formatBytes(latest?.totalTxBytes ?: 0L)}"
        }
    }
    val rxSummary = remember(latest, peakRx, mode) {
        if (mode == TrafficChartMode.RATE) {
            "RX ${TrafficTelemetry.formatRate(latest?.rxRateBps ?: 0.0)} · pico ${TrafficTelemetry.formatRate(peakRx)}"
        } else {
            "RX ${TrafficTelemetry.formatBytes(latest?.totalRxBytes ?: 0L)}"
        }
    }

    ConsoleCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionHeader(
                title = "Tráfico en tiempo real (60 s)",
                icon = Icons.Outlined.ShowChart,
                trailing = {
                    if (isSampling) {
                        TagBadge(
                            label = "EN VIVO",
                            color = scheme.primary,
                            containerColor = scheme.primaryContainer,
                        )
                    } else {
                        TagBadge(
                            label = "REPOSO",
                            color = scheme.onSurfaceVariant,
                            containerColor = scheme.surfaceContainerHighest,
                        )
                    }
                },
            )

            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth(),
            ) {
                TrafficChartMode.entries.forEachIndexed { index, item ->
                    SegmentedButton(
                        selected = mode == item,
                        onClick = { mode = item },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = TrafficChartMode.entries.size,
                        ),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = scheme.primaryContainer,
                            activeContentColor = scheme.primary,
                            inactiveContainerColor = scheme.surfaceContainerLowest,
                            inactiveContentColor = scheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.testTag("chart_mode_${item.name.lowercase()}"),
                    ) {
                        Text(item.label, maxLines = 1)
                    }
                }
            }

            // Interactive series legend chips (toggle TX / RX)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = showTx,
                    onClick = { showTx = !showTx },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (showTx) txColor else scheme.outline),
                        )
                    },
                    label = {
                        Text(
                            text = txSummary,
                            style = MonoCompactStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = scheme.primaryContainer.copy(alpha = 0.55f),
                        selectedLabelColor = scheme.onSurface,
                    ),
                    modifier = Modifier.testTag("toggle_tx_series"),
                )

                FilterChip(
                    selected = showRx,
                    onClick = { showRx = !showRx },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (showRx) rxColor else scheme.outline),
                        )
                    },
                    label = {
                        Text(
                            text = rxSummary,
                            style = MonoCompactStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = scheme.secondaryContainer.copy(alpha = 0.55f),
                        selectedLabelColor = scheme.onSurface,
                    ),
                    modifier = Modifier.testTag("toggle_rx_series"),
                )
            }

            // Chart viewport
            Surface(
                color = scheme.surfaceContainerLowest,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, scheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(176.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // Y-axis labels
                        Column(
                            modifier = Modifier.fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.End,
                        ) {
                            Text(
                                text = TrafficTelemetry.formatAxisValue(ceiling, mode),
                                style = MonoCompactStyle,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                            Text(
                                text = TrafficTelemetry.formatAxisValue(ceiling / 2.0, mode),
                                style = MonoCompactStyle,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                            Text(
                                text = if (mode == TrafficChartMode.RATE) "0 B/s" else "0 B",
                                style = MonoCompactStyle,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }

                        // Native Compose smooth area Canvas
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center,
                        ) {
                            TrafficAreaCanvas(
                                history = history,
                                mode = mode,
                                ceiling = ceiling,
                                showTx = showTx,
                                showRx = showRx,
                                txColor = txColor,
                                rxColor = rxColor,
                                gridColor = scheme.outlineVariant,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("traffic_area_canvas"),
                            )

                            if (history.isEmpty()) {
                                Text(
                                    text = if (isSampling) "Esperando muestras…" else "Conecta la VPN para iniciar el muestreo",
                                    style = MonoCompactStyle,
                                    color = scheme.onSurfaceVariant,
                                )
                            } else if (!showTx && !showRx) {
                                Text(
                                    text = "Activa TX o RX en la leyenda",
                                    style = MonoCompactStyle,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // X-axis time window labels
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 60.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("-60s", style = MonoCompactStyle, color = scheme.onSurfaceVariant)
                        Text("-40s", style = MonoCompactStyle, color = scheme.onSurfaceVariant)
                        Text("-20s", style = MonoCompactStyle, color = scheme.onSurfaceVariant)
                        Text("ahora", style = MonoCompactStyle, color = scheme.onSurfaceVariant)
                    }
                }
            }

            // Footer controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${history.size}/$TRAFFIC_HISTORY_WINDOW_SAMPLES muestras · 1 Hz",
                    style = MonoCompactStyle,
                    color = scheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = onClearHistory,
                    enabled = history.isNotEmpty(),
                    modifier = Modifier.testTag("clear_traffic_history_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = "Reiniciar historial",
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Reiniciar historial",
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TrafficAreaCanvas(
    history: List<TrafficSample>,
    mode: TrafficChartMode,
    ceiling: Double,
    showTx: Boolean,
    showRx: Boolean,
    txColor: Color,
    rxColor: Color,
    gridColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)

        // Horizontal reference gridlines (top, mid, baseline)
        val gridRatios = listOf(0.05f, 0.5f, 0.96f)
        gridRatios.forEachIndexed { idx, ratio ->
            val y = h * ratio
            drawLine(
                color = if (idx == 2) gridColor.copy(alpha = 0.9f) else gridColor.copy(alpha = 0.55f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = if (idx == 2) 1.5f else 1f,
                pathEffect = if (idx == 2) null else dash,
            )
        }

        if (history.isEmpty() || ceiling <= 0.0) return@Canvas

        val topY = h * 0.05f
        val baseY = h * 0.96f
        val usableHeight = (baseY - topY).coerceAtLeast(1f)
        val slots = (TRAFFIC_HISTORY_WINDOW_SAMPLES - 1).coerceAtLeast(1)
        val startSlot = (TRAFFIC_HISTORY_WINDOW_SAMPLES - history.size).coerceAtLeast(0)

        fun buildSeriesPoints(valueSelector: (TrafficSample) -> Double): List<Offset> =
            history.mapIndexed { idx, sample ->
                val x = ((startSlot + idx).toFloat() / slots.toFloat()) * w
                val raw = valueSelector(sample).coerceAtLeast(0.0)
                val norm = (raw / ceiling).toFloat().coerceIn(0f, 1f)
                val y = baseY - (norm * usableHeight)
                Offset(x, y)
            }

        fun drawSmoothFilledSeries(points: List<Offset>, color: Color) {
            if (points.isEmpty()) return
            if (points.size == 1) {
                drawCircle(color = color, radius = 4.dp.toPx(), center = points.first())
                return
            }

            val linePath = Path().apply {
                moveTo(points.first().x, points.first().y)
                for (i in 0 until points.lastIndex) {
                    val p0 = points[i]
                    val p1 = points[i + 1]
                    val midX = (p0.x + p1.x) / 2f
                    cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                }
            }

            val fillPath = Path().apply {
                addPath(linePath)
                lineTo(points.last().x, baseY)
                lineTo(points.first().x, baseY)
                close()
            }

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(color.copy(alpha = 0.28f), color.copy(alpha = 0.0f)),
                    startY = topY,
                    endY = baseY,
                ),
            )

            drawPath(
                path = linePath,
                color = color,
                style = Stroke(
                    width = 2.2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )

            // Latest point indicator dot
            val last = points.last()
            drawCircle(
                color = color.copy(alpha = 0.28f),
                radius = 6.dp.toPx(),
                center = last,
            )
            drawCircle(
                color = color,
                radius = 3.dp.toPx(),
                center = last,
            )
        }

        // Draw RX first (typically larger), then TX on top
        if (showRx) {
            val rxPts = buildSeriesPoints { s ->
                if (mode == TrafficChartMode.RATE) s.rxRateBps else s.totalRxBytes.toDouble()
            }
            drawSmoothFilledSeries(rxPts, rxColor)
        }
        if (showTx) {
            val txPts = buildSeriesPoints { s ->
                if (mode == TrafficChartMode.RATE) s.txRateBps else s.totalTxBytes.toDouble()
            }
            drawSmoothFilledSeries(txPts, txColor)
        }
    }
}
