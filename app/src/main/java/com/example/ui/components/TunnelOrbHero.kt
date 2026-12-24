package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.outlined.NetworkPing
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.MonoCompactStyle
import com.example.xproto.TunnelStage
import com.example.xproto.TunnelState
import kotlinx.coroutines.delay

@Composable
fun TunnelOrbHero(
    tunnelState: TunnelState,
    canConnect: Boolean,
    dnsServer: String,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    onSendPing: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isActive = tunnelState.isActive
    val isBusy = tunnelState.isBusy
    val isError = tunnelState.stage == TunnelStage.ERROR

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isActive, tunnelState.connectedAtMs) {
        if (isActive && tunnelState.connectedAtMs != null) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1_000L)
            }
        }
    }

    val uptimeText = remember(isActive, tunnelState.connectedAtMs, nowMs) {
        val start = tunnelState.connectedAtMs
        if (!isActive || start == null) null
        else {
            val totalSec = ((nowMs - start) / 1000L).coerceAtLeast(0L)
            val h = totalSec / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            "%02d:%02d:%02d".format(h, m, s)
        }
    }

    val orbAccent by animateColorAsState(
        targetValue = when {
            isActive -> scheme.primary
            isBusy -> scheme.secondary
            isError -> scheme.error
            canConnect -> scheme.primary
            else -> scheme.outline
        },
        animationSpec = spring(),
        label = "orbAccent",
    )

    val infiniteTransition = rememberInfiniteTransition(label = "orbInfinite")
    val pulseA by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulseA",
    )
    val pulseB by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, delayMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulseB",
    )
    val spinDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "spinDeg",
    )
    val breathe by infiniteTransition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breathe",
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) scheme.primary.copy(alpha = 0.45f)
            else if (isError) scheme.error.copy(alpha = 0.45f)
            else scheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Top subtle status & mode row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.tunnel_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSurface,
                    )
                    Text(
                        text = "todus-vpn · TURN relay · DNS $dnsServer",
                        style = MonoCompactStyle,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TagBadge(
                    label = tunnelState.stage.label.uppercase(),
                    color = orbAccent,
                    containerColor = when {
                        isActive -> scheme.primaryContainer
                        isBusy -> scheme.secondaryContainer
                        isError -> scheme.errorContainer
                        else -> scheme.surfaceContainerHighest
                    },
                )
            }

            // Central Animated Orb
            Box(
                modifier = Modifier.size(216.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val maxRadius = size.minDimension / 2f
                    val innerOrbRadius = maxRadius * 0.60f

                    // Ambient radial neon halo behind the orb
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                orbAccent.copy(alpha = if (isActive) 0.28f * breathe else if (isBusy) 0.22f else 0.10f * breathe),
                                orbAccent.copy(alpha = 0.04f),
                                Color.Transparent,
                            ),
                            center = center,
                            radius = maxRadius,
                        ),
                        radius = maxRadius,
                        center = center,
                    )

                    // Active pulse waves
                    if (isActive) {
                        listOf(pulseA, pulseB).forEach { progress ->
                            val r = innerOrbRadius + (maxRadius - innerOrbRadius) * progress
                            val alpha = (1f - progress) * 0.55f
                            drawCircle(
                                color = orbAccent.copy(alpha = alpha),
                                radius = r,
                                center = center,
                                style = Stroke(width = 2.dp.toPx()),
                            )
                        }
                    }

                    // Outer dashed tactical ring
                    val ringRadius = maxRadius * 0.78f
                    rotate(degrees = if (isBusy) spinDeg else if (isActive) spinDeg * 0.25f else 0f, pivot = center) {
                        drawCircle(
                            color = orbAccent.copy(alpha = if (isBusy) 0.65f else if (isActive) 0.42f else 0.22f),
                            radius = ringRadius,
                            center = center,
                            style = Stroke(
                                width = if (isBusy) 2.2.dp.toPx() else 1.2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 14f), 0f),
                            ),
                        )
                    }

                    // Sweeping progress arc when connecting
                    if (isBusy) {
                        rotate(degrees = spinDeg * 1.4f, pivot = center) {
                            val arcRadius = maxRadius * 0.70f
                            drawArc(
                                brush = Brush.sweepGradient(
                                    colors = listOf(Color.Transparent, orbAccent, Color.Transparent),
                                    center = center,
                                ),
                                startAngle = 0f,
                                sweepAngle = 120f,
                                useCenter = false,
                                topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                                size = Size(arcRadius * 2f, arcRadius * 2f),
                                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                            )
                        }
                    }
                }

                // Interactive central orb sphere
                val orbEnabled = isActive || isBusy || canConnect
                val orbBorderColor = if (isActive || isBusy) orbAccent else orbAccent.copy(alpha = if (canConnect) 0.7f else 0.3f)
                val orbFillColor = when {
                    isActive -> scheme.primaryContainer.copy(alpha = 0.75f)
                    isBusy -> scheme.secondaryContainer.copy(alpha = 0.6f)
                    isError -> scheme.errorContainer.copy(alpha = 0.55f)
                    else -> scheme.surfaceContainerLowest
                }

                Surface(
                    modifier = Modifier
                        .size(132.dp)
                        .clip(CircleShape)
                        .clickable(
                            enabled = orbEnabled,
                            role = Role.Button,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(bounded = true, color = orbAccent),
                            onClick = {
                                if (isActive || isBusy) onDisconnectClick() else onConnectClick()
                            },
                        )
                        .testTag(if (isActive || isBusy) "disconnect_vpn_button" else "connect_vpn_button"),
                    shape = CircleShape,
                    color = orbFillColor,
                    border = BorderStroke(2.dp, orbBorderColor),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        when {
                            isBusy -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(30.dp),
                                    strokeWidth = 2.6.dp,
                                    color = orbAccent,
                                )
                            }
                            isActive -> {
                                Icon(
                                    imageVector = Icons.Filled.PowerSettingsNew,
                                    contentDescription = stringResource(R.string.action_disconnect_vpn),
                                    tint = orbAccent,
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                            isError -> {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = "Reintentar conexión",
                                    tint = orbAccent,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            else -> {
                                Icon(
                                    imageVector = Icons.Filled.VpnKey,
                                    contentDescription = stringResource(R.string.action_connect_vpn),
                                    tint = if (canConnect) orbAccent else scheme.onSurfaceVariant,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                        }

                        Spacer(Modifier.height(6.dp))

                        Text(
                            text = when {
                                isActive -> "ACTIVA"
                                isBusy -> "CONECTANDO"
                                isError -> "REINTENTAR"
                                else -> "CONECTAR"
                            },
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 12.sp,
                                letterSpacing = 1.1.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = if (orbEnabled) scheme.onSurface else scheme.onSurfaceVariant,
                        )

                        if (uptimeText != null) {
                            Text(
                                text = uptimeText,
                                style = MonoCompactStyle.copy(fontFeatureSettings = "tnum"),
                                color = scheme.primary,
                            )
                        } else if (!canConnect && !isBusy && !isActive) {
                            Text(
                                text = "Faltan datos",
                                style = MonoCompactStyle,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // 6-node handshake pipeline stepper
            OrbHandshakeStepper(currentStage = tunnelState.stage)

            // Status detail pill
            Surface(
                color = scheme.surfaceContainerLowest.copy(alpha = 0.9f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                    1.dp,
                    if (isError) scheme.error.copy(alpha = 0.4f) else scheme.outlineVariant,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = tunnelState.statusDetail,
                        style = MonoCompactStyle,
                        color = if (isError) scheme.error else scheme.onSurface,
                        textAlign = TextAlign.Start,
                    )
                    if (tunnelState.serverJid.isNotBlank()) {
                        Text(
                            text = "SERVER: ${tunnelState.serverJid}",
                            style = MonoCompactStyle,
                            color = scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (tunnelState.turnUris.isNotEmpty()) {
                        Text(
                            text = "TURN: ${tunnelState.turnUris.joinToString(", ")}",
                            style = MonoCompactStyle,
                            color = scheme.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Quick action strip when connected or connecting
            if (isActive || isBusy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (isActive) {
                        OutlinedButton(
                            onClick = onSendPing,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tunnel_ping_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.NetworkPing,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_tunnel_ping), maxLines = 1)
                        }
                    }
                    Button(
                        onClick = onDisconnectClick,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = scheme.errorContainer,
                            contentColor = scheme.error,
                        ),
                        border = BorderStroke(1.dp, scheme.error.copy(alpha = 0.45f)),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PowerSettingsNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_disconnect_vpn), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun OrbHandshakeStepper(currentStage: TunnelStage) {
    val scheme = MaterialTheme.colorScheme
    val steps = listOf("AUTH", "XMPP", "CALL", "RTC", "DC", "VPN")
    val activeIdx = currentStage.stepIndex

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        steps.forEachIndexed { i, label ->
            val stepNum = i + 1
            val isDone = activeIdx > stepNum || currentStage == TunnelStage.ACTIVE
            val isCurrent = activeIdx == stepNum && currentStage != TunnelStage.ACTIVE
            val color = when {
                isDone -> scheme.primary
                isCurrent -> scheme.secondary
                currentStage == TunnelStage.ERROR -> scheme.error.copy(alpha = 0.55f)
                else -> scheme.outline
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    color = color,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                ) {}
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isDone || isCurrent) scheme.onSurface else scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}
