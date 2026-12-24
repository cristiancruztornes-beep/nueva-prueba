package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.NetworkPing
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.CodeBlock
import com.example.ui.components.ConsoleCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TagBadge
import com.example.ui.components.TlsWarningBanner
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.MonoCompactStyle
import com.example.xproto.ConnectionState
import com.example.xproto.XProtoConfig
import com.example.xproto.XProtoDefaults
import com.example.xproto.XProtoUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConnectionScreen(
    state: XProtoUiState,
    onUpdateConfig: ((XProtoConfig) -> XProtoConfig) -> Unit,
    onFillTestSecret: () -> Unit,
    onFetchJwt: () -> Unit,
    onConnectXmpp: () -> Unit,
    onAuthAndConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSendPing: () -> Unit,
    onCopied: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cfg = state.config
    val clipboard = LocalClipboardManager.current
    var showSecret by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showJwtDetails by remember { mutableStateOf(false) }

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
            // Hero Status Card
            item {
                val scheme = MaterialTheme.colorScheme
                val heroGradient = Brush.linearGradient(
                    colors = listOf(
                        if (state.isConnected) scheme.primaryContainer.copy(alpha = 0.45f)
                        else scheme.surfaceContainer,
                        scheme.surfaceContainerLow,
                    ),
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(
                        1.dp,
                        if (state.isConnected) scheme.primary.copy(alpha = 0.55f)
                        else scheme.outlineVariant,
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .background(heroGradient)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${cfg.host}:${cfg.port}",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(R.string.app_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                            StatusPill(state = state.connectionState)
                        }

                        // Full JID readout
                        Surface(
                            color = scheme.surfaceContainerLowest.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, scheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "FULL JID (md5 + sufijo)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = scheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = if (cfg.cleanPhone.isNotEmpty()) cfg.fullJid else "—@${cfg.host}/${cfg.resSuffix}",
                                        style = MonoCompactStyle,
                                        color = if (cfg.cleanPhone.isNotEmpty()) scheme.primary else scheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(cfg.fullJid))
                                        onCopied()
                                    },
                                    modifier = Modifier.testTag("copy_full_jid_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = stringResource(R.string.action_copy),
                                        tint = scheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }

                        if (state.connectionState is ConnectionState.Error) {
                            Surface(
                                color = scheme.errorContainer.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, scheme.error.copy(alpha = 0.45f)),
                            ) {
                                Text(
                                    text = state.connectionState.message,
                                    style = MonoCompactStyle,
                                    color = scheme.onErrorContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                )
                            }
                        }

                        // Primary Connect / Disconnect row
                        if (state.isConnected) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onSendPing,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("send_ping_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.NetworkPing,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(R.string.action_send_ping))
                                }
                                Button(
                                    onClick = onDisconnect,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = scheme.error,
                                        contentColor = scheme.onError,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("disconnect_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.LinkOff,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(R.string.action_disconnect))
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Button(
                                    onClick = onAuthAndConnect,
                                    enabled = !state.isBusy && cfg.cleanPhone.isNotEmpty() && cfg.secret.isNotEmpty(),
                                    modifier = Modifier
                                        .weight(1.15f)
                                        .testTag("auth_and_connect_button"),
                                ) {
                                    if (state.isBusy) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = scheme.onPrimary,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Filled.Bolt,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(R.string.action_connect_all), maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onConnectXmpp,
                                    enabled = !state.isBusy && cfg.cleanPhone.isNotEmpty() && cfg.jwt.isNotBlank(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("connect_xmpp_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Link,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(R.string.action_connect), maxLines = 1)
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            TagBadge(
                                label = if (cfg.verifyTls) "TLS VERIFICADO" else "TLS verify=False",
                                color = if (cfg.verifyTls) scheme.primary else scheme.tertiary,
                                containerColor = if (cfg.verifyTls) scheme.primaryContainer else scheme.tertiaryContainer,
                            )
                            TagBadge(
                                label = "RES: ${cfg.resSuffix.ifBlank { "(vacío)" }}",
                                color = scheme.secondary,
                                containerColor = scheme.secondaryContainer,
                            )
                            TagBadge(
                                label = "TIMEOUT: ${cfg.timeoutSec}s",
                                color = scheme.onSurfaceVariant,
                                containerColor = scheme.surfaceContainerHighest,
                            )
                        }
                    }
                }
            }

            // Auth Protobuf Card
            item {
                ConsoleCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionHeader(
                            title = stringResource(R.string.section_auth),
                            icon = Icons.Outlined.Key,
                        )

                        OutlinedTextField(
                            value = cfg.phone,
                            onValueChange = { v -> onUpdateConfig { it.copy(phone = v) } },
                            label = { Text(stringResource(R.string.label_phone)) },
                            placeholder = { Text("5351234567") },
                            leadingIcon = {
                                Icon(Icons.Outlined.PhoneAndroid, contentDescription = null)
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            textStyle = MonoCodeStyle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("phone_input"),
                        )

                        OutlinedTextField(
                            value = cfg.secret,
                            onValueChange = { v -> onUpdateConfig { it.copy(secret = v) } },
                            label = { Text(stringResource(R.string.label_secret)) },
                            placeholder = { Text("32+ caracteres o secreto toDus") },
                            singleLine = true,
                            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(
                                    onClick = { showSecret = !showSecret },
                                    modifier = Modifier.testTag("toggle_secret_visibility"),
                                ) {
                                    Icon(
                                        imageVector = if (showSecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (showSecret) "Ocultar secreto" else "Mostrar secreto",
                                    )
                                }
                            },
                            textStyle = MonoCodeStyle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("secret_input"),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AssistChip(
                                onClick = onFillTestSecret,
                                label = { Text("Usar \"a\" * 32") },
                                modifier = Modifier.testTag("fill_a32_chip"),
                            )
                            Button(
                                onClick = onFetchJwt,
                                enabled = !state.isFetchingJwt && cfg.cleanPhone.isNotEmpty() && cfg.secret.isNotEmpty(),
                                modifier = Modifier.testTag("fetch_jwt_button"),
                            ) {
                                if (state.isFetchingJwt) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                    Spacer(Modifier.size(8.dp))
                                }
                                Text(stringResource(R.string.action_get_jwt))
                            }
                        }

                        if (!state.lastAuthStatus.isNullOrBlank()) {
                            val isErr = state.lastAuthStatus.startsWith("Error:")
                            Surface(
                                color = if (isErr) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                                else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text(
                                    text = state.lastAuthStatus,
                                    style = MonoCompactStyle,
                                    color = if (isErr) MaterialTheme.colorScheme.onErrorContainer
                                    else MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        OutlinedTextField(
                            value = cfg.jwt,
                            onValueChange = { v -> onUpdateConfig { it.copy(jwt = v) } },
                            label = {
                                Text(
                                    if (cfg.jwt.isBlank()) stringResource(R.string.label_jwt)
                                    else "Token JWT (${cfg.jwt.trim().length} chars)",
                                )
                            },
                            placeholder = { Text("eyJ...") },
                            minLines = 2,
                            maxLines = 4,
                            textStyle = MonoCodeStyle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("jwt_input"),
                        )

                        if (state.jwtInfo != null) {
                            TextButton(
                                onClick = { showJwtDetails = !showJwtDetails },
                                modifier = Modifier.testTag("toggle_jwt_decoded"),
                            ) {
                                Icon(
                                    imageVector = if (showJwtDetails) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.size(4.dp))
                                Text(if (showJwtDetails) "Ocultar JWT decodificado" else "Inspeccionar header/payload JWT")
                            }
                            AnimatedVisibility(visible = showJwtDetails) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CodeBlock(
                                        text = state.jwtInfo.headerJson,
                                        label = "JWT HEADER",
                                        onCopied = onCopied,
                                    )
                                    CodeBlock(
                                        text = state.jwtInfo.payloadJson,
                                        label = "JWT PAYLOAD",
                                        onCopied = onCopied,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Server Settings Expandable Card
            item {
                ConsoleCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionHeader(
                            title = stringResource(R.string.section_server_settings),
                            icon = Icons.Outlined.Settings,
                            trailing = {
                                IconButton(
                                    onClick = { showSettings = !showSettings },
                                    modifier = Modifier.testTag("toggle_server_settings"),
                                ) {
                                    Icon(
                                        imageVector = if (showSettings) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        contentDescription = if (showSettings) "Contraer ajustes" else "Expandir ajustes",
                                    )
                                }
                            },
                        )

                        // Resource suffix presets always handy
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(XProtoDefaults.DEFAULT_RES_SUFFIX, XProtoDefaults.SERVER_RES_SUFFIX).forEach { suffix ->
                                FilterChip(
                                    selected = cfg.resSuffix == suffix,
                                    onClick = { onUpdateConfig { it.copy(resSuffix = suffix) } },
                                    label = { Text(suffix, style = MonoCompactStyle) },
                                    modifier = Modifier.testTag("suffix_chip_${suffix.removePrefix("_").lowercase()}"),
                                )
                            }
                        }

                        // TLS verify switch
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Security,
                                    contentDescription = null,
                                    tint = if (cfg.verifyTls) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.label_verify_tls),
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        text = if (cfg.verifyTls) "Valida certificado y hostname" else "verify=False (igual que xproto.py)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Switch(
                                checked = cfg.verifyTls,
                                onCheckedChange = { checked -> onUpdateConfig { it.copy(verifyTls = checked) } },
                                modifier = Modifier.testTag("verify_tls_switch"),
                            )
                        }

                        if (!cfg.verifyTls) {
                            TlsWarningBanner(text = stringResource(R.string.warning_tls_disabled))
                        }

                        AnimatedVisibility(visible = showSettings) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedTextField(
                                        value = cfg.host,
                                        onValueChange = { v -> onUpdateConfig { it.copy(host = v) } },
                                        label = { Text(stringResource(R.string.label_host)) },
                                        singleLine = true,
                                        textStyle = MonoCodeStyle,
                                        modifier = Modifier
                                            .weight(2f)
                                            .testTag("host_input"),
                                    )
                                    OutlinedTextField(
                                        value = cfg.port.toString(),
                                        onValueChange = { v ->
                                            val parsed = v.filter(Char::isDigit).toIntOrNull()
                                            if (parsed != null) {
                                                onUpdateConfig { it.copy(port = parsed.coerceIn(1, 65535)) }
                                            }
                                        },
                                        label = { Text(stringResource(R.string.label_port)) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        textStyle = MonoCodeStyle,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("port_input"),
                                    )
                                }
                                OutlinedTextField(
                                    value = cfg.authUrl,
                                    onValueChange = { v -> onUpdateConfig { it.copy(authUrl = v) } },
                                    label = { Text(stringResource(R.string.label_auth_url)) },
                                    singleLine = true,
                                    textStyle = MonoCodeStyle,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("auth_url_input"),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedTextField(
                                        value = cfg.resSuffix,
                                        onValueChange = { v -> onUpdateConfig { it.copy(resSuffix = v) } },
                                        label = { Text(stringResource(R.string.label_res_suffix)) },
                                        singleLine = true,
                                        textStyle = MonoCodeStyle,
                                        modifier = Modifier
                                            .weight(1.4f)
                                            .testTag("res_suffix_input"),
                                    )
                                    OutlinedTextField(
                                        value = cfg.timeoutSec.toString(),
                                        onValueChange = { v ->
                                            val parsed = v.filter(Char::isDigit).toIntOrNull()
                                            if (parsed != null) {
                                                onUpdateConfig { it.copy(timeoutSec = parsed.coerceIn(5, 60)) }
                                            }
                                        },
                                        label = { Text(stringResource(R.string.label_timeout)) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        textStyle = MonoCodeStyle,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("timeout_input"),
                                    )
                                }
                                OutlinedTextField(
                                    value = cfg.userAgent,
                                    onValueChange = { v -> onUpdateConfig { it.copy(userAgent = v) } },
                                    label = { Text(stringResource(R.string.label_user_agent)) },
                                    singleLine = true,
                                    textStyle = MonoCodeStyle,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("user_agent_input"),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.label_keepalive),
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        Text(
                                            text = "Envía <p/> cada 25 s para mantener el stream",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = cfg.keepAliveEnabled,
                                        onCheckedChange = { checked -> onUpdateConfig { it.copy(keepAliveEnabled = checked) } },
                                        modifier = Modifier.testTag("keepalive_switch"),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}
