package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.NetworkPing
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.CodeBlock
import com.example.ui.components.ConsoleCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.TagBadge
import com.example.ui.components.TrafficChartCard
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.MonoCompactStyle
import com.example.xproto.TunnelConfig
import com.example.xproto.TunnelStage
import com.example.xproto.TunnelState
import com.example.xproto.XProtoConfig
import com.example.xproto.XProtoUiState

@Composable
fun TunnelScreen(
    state: XProtoUiState,
    onUpdateConfig: ((XProtoConfig) -> XProtoConfig) -> Unit,
    onUpdateTunnelConfig: ((TunnelConfig) -> TunnelConfig) -> Unit,
    onGenerateSecret: () -> Unit,
    onConnectVpnClicked: () -> Unit,
    onDisconnectVpnClicked: () -> Unit,
    onSendPing: () -> Unit,
    onRunProbe: () -> Unit,
    onClearTrafficHistory: () -> Unit,
    onCopied: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cfg = state.config
    val tCfg = state.tunnelConfig
    val tState = state.tunnelState
    val scheme = MaterialTheme.colorScheme

    var showSecret by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }

    val canConnect = cfg.cleanPhone.isNotBlank() && tCfg.cleanServerPhone.isNotBlank()

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Classic Tunnel Hero Card
            item {
                TunnelHeroCard(
                    tunnelState = tState,
                    canConnect = canConnect,
                    dnsServer = tCfg.dnsServer,
                    onConnectClick = onConnectVpnClicked,
                    onDisconnectClick = onDisconnectVpnClicked,
                    onSendPing = onSendPing,
                    onCopied = onCopied,
                )
            }

            // Live Telemetry Strip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MetricBox(
                        label = "TX",
                        value = formatBytes(tState.bytesTx),
                        icon = Icons.Outlined.ArrowUpward,
                        accent = scheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    MetricBox(
                        label = "RX",
                        value = formatBytes(tState.bytesRx),
                        icon = Icons.Outlined.ArrowDownward,
                        accent = scheme.secondary,
                        modifier = Modifier.weight(1f),
                    )
                    MetricBox(
                        label = "STREAMS",
                        value = tState.activeStreams.toString(),
                        icon = Icons.Outlined.Lan,
                        accent = scheme.onSurface,
                        modifier = Modifier.weight(0.9f),
                    )
                    MetricBox(
                        label = "RTT",
                        value = tState.lastPongRttMs?.let { "${it}ms" } ?: "—",
                        icon = Icons.Outlined.Speed,
                        accent = scheme.tertiary,
                        modifier = Modifier.weight(0.9f),
                    )
                }
            }

            // Real-time TX/RX Traffic Chart (60s window, smooth filled curves)
            item {
                TrafficChartCard(
                    history = tState.trafficHistory,
                    isSampling = tState.isActive,
                    onClearHistory = onClearTrafficHistory,
                )
            }

            // Account & Server Phone Card
            item {
                ConsoleCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionHeader(
                            title = "Cuenta cliente y servidor rtcvpn",
                            icon = Icons.Outlined.Router,
                        )

                        OutlinedTextField(
                            value = cfg.phone,
                            onValueChange = { v -> onUpdateConfig { it.copy(phone = v) } },
                            label = { Text("Tu número toDus (8 o 10 dígitos)") },
                            placeholder = { Text("51234567 o 5351234567") },
                            supportingText = {
                                if (cfg.cleanPhone.isNotEmpty()) {
                                    Text(
                                        text = "Normalizado: ${cfg.cleanPhone}@${cfg.host}",
                                        style = MonoCompactStyle,
                                        color = scheme.primary,
                                    )
                                }
                            },
                            leadingIcon = { Icon(Icons.Outlined.PhoneAndroid, contentDescription = null) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            textStyle = MonoCodeStyle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tunnel_client_phone_input"),
                        )

                        OutlinedTextField(
                            value = tCfg.serverPhone,
                            onValueChange = { v -> onUpdateTunnelConfig { it.copy(serverPhone = v) } },
                            label = { Text(stringResource(R.string.label_server_phone)) },
                            placeholder = { Text("NUMERO_SERVIDOR (ej. 535xxxxxxx)") },
                            supportingText = {
                                if (tCfg.cleanServerPhone.isNotEmpty()) {
                                    Text(
                                        text = "Destino CALL: ${tCfg.cleanServerPhone}@${cfg.host}",
                                        style = MonoCompactStyle,
                                        color = scheme.secondary,
                                    )
                                }
                            },
                            leadingIcon = { Icon(Icons.Outlined.Dns, contentDescription = null) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            textStyle = MonoCodeStyle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tunnel_server_phone_input"),
                        )

                        OutlinedTextField(
                            value = cfg.secret,
                            onValueChange = { v -> onUpdateConfig { it.copy(secret = v) } },
                            label = { Text("Secreto Auth (si está vacío se genera)") },
                            singleLine = true,
                            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showSecret = !showSecret }) {
                                    Icon(
                                        imageVector = if (showSecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (showSecret) "Ocultar secreto" else "Mostrar secreto",
                                    )
                                }
                            },
                            textStyle = MonoCodeStyle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tunnel_secret_input"),
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AssistChip(
                                onClick = onGenerateSecret,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = scheme.primary,
                                    )
                                },
                                label = { Text("Generar secreto 32 chars") },
                                modifier = Modifier.testTag("generate_secret_chip"),
                            )
                        }
                    }
                }
            }

            // TCP OPEN Probe Card
            item {
                ConsoleCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionHeader(
                            title = "Prueba rápida por el túnel (OPEN)",
                            icon = Icons.Outlined.NetworkCheck,
                        )
                        Text(
                            text = "Envía un frame OPEN (tipo 0) directo por 'todus-vpn'. Con puerto 80 ejecuta GET / para ver la IP pública de salida.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = tCfg.probeTarget,
                            onValueChange = { v -> onUpdateTunnelConfig { it.copy(probeTarget = v) } },
                            label = { Text(stringResource(R.string.label_probe_host)) },
                            singleLine = true,
                            textStyle = MonoCodeStyle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("probe_target_input"),
                        )
                        Button(
                            onClick = onRunProbe,
                            enabled = tState.isActive && !tState.probe.inProgress,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("run_probe_button"),
                        ) {
                            if (tState.probe.inProgress) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = scheme.onPrimary,
                                )
                                Spacer(Modifier.size(8.dp))
                            }
                            Text(stringResource(R.string.action_tcp_probe))
                        }

                        tState.probe.output?.let { out ->
                            CodeBlock(
                                text = out,
                                label = tState.probe.status ?: "RESULTADO",
                                onCopied = onCopied,
                            )
                        }
                    }
                }
            }

            // Advanced Tunnel Settings
            item {
                ConsoleCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionHeader(
                            title = "Ajustes avanzados del túnel",
                            icon = Icons.Outlined.Settings,
                            trailing = {
                                IconButton(
                                    onClick = { showAdvanced = !showAdvanced },
                                    modifier = Modifier.testTag("toggle_tunnel_settings"),
                                ) {
                                    Icon(
                                        imageVector = if (showAdvanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        contentDescription = if (showAdvanced) "Contraer" else "Expandir",
                                    )
                                }
                            },
                        )

                        AnimatedVisibility(visible = showAdvanced) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                HorizontalDivider(color = scheme.outlineVariant)
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = tCfg.dnsServer,
                                        onValueChange = { v -> onUpdateTunnelConfig { it.copy(dnsServer = v) } },
                                        label = { Text(stringResource(R.string.label_dns_server)) },
                                        singleLine = true,
                                        textStyle = MonoCodeStyle,
                                        modifier = Modifier.weight(1.4f),
                                    )
                                    OutlinedTextField(
                                        value = tCfg.signalTimeoutSec.toString(),
                                        onValueChange = { v ->
                                            val parsed = v.filter(Char::isDigit).toIntOrNull()
                                            if (parsed != null) {
                                                onUpdateTunnelConfig { it.copy(signalTimeoutSec = parsed.coerceIn(10, 90)) }
                                            }
                                        },
                                        label = { Text(stringResource(R.string.label_signal_timeout)) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        textStyle = MonoCodeStyle,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Keepalive PING (tipo 5) automático",
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        Text(
                                            text = "Envía PING cada 20 s y mide RTT con PONG",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = scheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = tCfg.autoPingEnabled,
                                        onCheckedChange = { checked -> onUpdateTunnelConfig { it.copy(autoPingEnabled = checked) } },
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.label_verify_tls),
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        Text(
                                            text = if (cfg.verifyTls) "Valida certificado XMPP" else "verify=False (compatible xproto.py)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = scheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = cfg.verifyTls,
                                        onCheckedChange = { checked -> onUpdateConfig { it.copy(verifyTls = checked) } },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
private fun MetricBox(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        color = scheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "${bytes}B"
    bytes < 1024 * 1024 -> "%.1fKB".format(bytes / 1024.0)
    else -> "%.2fMB".format(bytes / (1024.0 * 1024.0))
}

@Composable
private fun TunnelHeroCard(
    tunnelState: TunnelState,
    canConnect: Boolean,
    dnsServer: String,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    onSendPing: () -> Unit,
    onCopied: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val isActive = tunnelState.isActive
    val isBusy = tunnelState.isBusy
    val isError = tunnelState.stage == TunnelStage.ERROR

    val badgeAccent = when {
        isActive -> scheme.primary
        isBusy -> scheme.secondary
        isError -> scheme.error
        else -> scheme.onSurfaceVariant
    }
    val badgeBg = when {
        isActive -> scheme.primaryContainer
        isBusy -> scheme.secondaryContainer
        isError -> scheme.errorContainer
        else -> scheme.surfaceContainerHighest
    }
    val borderColor = when {
        isActive -> scheme.primary.copy(alpha = 0.5f)
        isError -> scheme.error.copy(alpha = 0.5f)
        else -> scheme.outlineVariant
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = stringResource(R.string.tunnel_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = scheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.tunnel_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                TagBadge(
                    label = tunnelState.stage.label.uppercase(),
                    color = badgeAccent,
                    containerColor = badgeBg,
                )
            }

            HandshakeStepper(currentStage = tunnelState.stage)

            Text(
                text = tunnelState.statusDetail,
                style = MonoCompactStyle,
                color = if (isError) scheme.error else scheme.onSurface,
            )

            if (isError) {
                AssistChip(
                    onClick = {
                        clipboard.setText(AnnotatedString(tunnelState.statusDetail))
                        onCopied()
                    },
                    label = { Text("Copiar diagnóstico") },
                    modifier = Modifier.testTag("copy_tunnel_error_chip"),
                )
            }

            if (tunnelState.serverJid.isNotBlank() || tunnelState.turnUris.isNotEmpty()) {
                Surface(
                    color = scheme.surfaceContainerLowest,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (tunnelState.serverJid.isNotBlank()) {
                            Text(
                                text = "SERVER JID: ${tunnelState.serverJid}",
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
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            when {
                isActive -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onSendPing,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("tunnel_ping_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.NetworkPing,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.size(6.dp))
                            Text(stringResource(R.string.action_tunnel_ping), maxLines = 1)
                        }
                        Button(
                            onClick = onDisconnectClick,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = scheme.errorContainer,
                                contentColor = scheme.error,
                            ),
                            border = BorderStroke(1.dp, scheme.error.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .weight(1.15f)
                                .height(50.dp)
                                .testTag("disconnect_vpn_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PowerSettingsNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.size(6.dp))
                            Text(stringResource(R.string.action_disconnect_vpn), maxLines = 1)
                        }
                    }
                }

                isBusy -> {
                    Button(
                        onClick = onDisconnectClick,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = scheme.secondaryContainer,
                            contentColor = scheme.secondary,
                        ),
                        border = BorderStroke(1.dp, scheme.secondary.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("disconnect_vpn_button"),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = scheme.secondary,
                        )
                        Spacer(Modifier.size(8.dp))
                        Text("Conectando… (toca para cancelar)", maxLines = 1)
                    }
                }

                else -> {
                    Button(
                        onClick = onConnectClick,
                        enabled = canConnect,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("connect_vpn_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VpnKey,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.action_connect_vpn), maxLines = 1)
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TagBadge(
                    label = "DC: ${tunnelState.dataChannelState.uppercase()}",
                    color = if (tunnelState.dataChannelState.equals("open", ignoreCase = true)) scheme.primary else scheme.onSurfaceVariant,
                    containerColor = if (tunnelState.dataChannelState.equals("open", ignoreCase = true)) scheme.primaryContainer else scheme.surfaceContainerHighest,
                )
                TagBadge(
                    label = "RELAY-ONLY",
                    color = scheme.secondary,
                    containerColor = scheme.secondaryContainer,
                )
                TagBadge(
                    label = "DNS: $dnsServer",
                    color = scheme.onSurfaceVariant,
                    containerColor = scheme.surfaceContainerHighest,
                )
            }
        }
    }
}

@Composable
private fun HandshakeStepper(currentStage: TunnelStage) {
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
