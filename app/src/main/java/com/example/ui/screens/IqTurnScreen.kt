package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ScheduleSend
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.CodeBlock
import com.example.ui.components.ConsoleCard
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.SectionHeader
import com.example.ui.components.TagBadge
import com.example.ui.components.formatTime
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.MonoCompactStyle
import com.example.xproto.IqRecord
import com.example.xproto.IqStatus
import com.example.xproto.XProtoDefaults
import com.example.xproto.XProtoUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IqTurnScreen(
    state: XProtoUiState,
    onRequestTurn: () -> Unit,
    onUpdateIqTo: (String) -> Unit,
    onUpdateIqType: (String) -> Unit,
    onUpdateIqPayload: (String) -> Unit,
    onSendIq: (async: Boolean) -> Unit,
    onClearHistory: () -> Unit,
    onCopied: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    val scheme = MaterialTheme.colorScheme

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // TURN Credentials Card
            item {
                ConsoleCard(
                    borderColor = if (state.turnCredentials != null) scheme.primary.copy(alpha = 0.5f)
                    else scheme.outlineVariant,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionHeader(
                            title = stringResource(R.string.section_turn_credentials),
                            icon = Icons.Outlined.Dns,
                        )
                        Text(
                            text = "Ejecuta turn_credentials(): envía ${XProtoDefaults.TURN_QUERY_XML} a ${state.config.cleanPhone.ifEmpty { "PHONE" }}@${state.config.host}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = onRequestTurn,
                            enabled = state.isConnected && !state.isRequestingTurn,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("request_turn_button"),
                        ) {
                            if (state.isRequestingTurn) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = scheme.onPrimary,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.CloudQueue,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(R.string.action_request_turn))
                        }

                        state.turnCredentials?.let { turn ->
                            if (turn.fields.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    turn.fields.take(16).forEach { (k, v) ->
                                        Surface(
                                            color = scheme.surfaceContainerLowest,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, scheme.outlineVariant),
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 10.dp, end = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .padding(vertical = 8.dp),
                                                ) {
                                                    Text(
                                                        text = k,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = scheme.primary,
                                                    )
                                                    Text(
                                                        text = v,
                                                        style = MonoCompactStyle,
                                                        color = scheme.onSurface,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
                                                        clipboard.setText(AnnotatedString(v))
                                                        onCopied()
                                                    },
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.ContentCopy,
                                                        contentDescription = stringResource(R.string.action_copy),
                                                        tint = scheme.onSurfaceVariant,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (!turn.decodedJson.isNullOrBlank()) {
                                CodeBlock(
                                    text = turn.decodedJson,
                                    label = "TURN JSON (Base64 decodificado)",
                                    onCopied = onCopied,
                                )
                            }
                            CodeBlock(
                                text = turn.rawXml,
                                label = "TURN IQ RAW (${formatTime(turn.receivedAtMs)})",
                                onCopied = onCopied,
                                scrollableHorizontally = true,
                            )
                        }
                    }
                }
            }

            // Custom IQ Console
            item {
                ConsoleCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionHeader(
                            title = stringResource(R.string.section_iq_console),
                            icon = Icons.Outlined.Terminal,
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AssistChip(
                                onClick = {
                                    onUpdateIqType("get")
                                    onUpdateIqPayload(XProtoDefaults.TURN_QUERY_XML)
                                },
                                label = { Text("TURN cred") },
                            )
                            AssistChip(
                                onClick = {
                                    onUpdateIqType("set")
                                    onUpdateIqPayload("<b1 xmlns='x4'><re>${state.config.resource}</re></b1>")
                                },
                                label = { Text("Bind <b1>") },
                            )
                            AssistChip(
                                onClick = {
                                    onUpdateIqType("get")
                                    onUpdateIqPayload("<ping xmlns='urn:xmpp:ping'/>")
                                },
                                label = { Text("XMPP Ping") },
                            )
                        }

                        OutlinedTextField(
                            value = state.iqToInput,
                            onValueChange = onUpdateIqTo,
                            label = { Text(stringResource(R.string.label_iq_to)) },
                            placeholder = { Text("${state.config.cleanPhone}@${state.config.host}") },
                            singleLine = true,
                            textStyle = MonoCodeStyle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("iq_to_input"),
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.label_iq_type),
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant,
                            )
                            listOf("get", "set", "result").forEach { t ->
                                FilterChip(
                                    selected = state.iqTypeInput == t,
                                    onClick = { onUpdateIqType(t) },
                                    label = { Text(t, style = MonoCompactStyle) },
                                    modifier = Modifier.testTag("iq_type_$t"),
                                )
                            }
                        }

                        OutlinedTextField(
                            value = state.iqPayloadInput,
                            onValueChange = onUpdateIqPayload,
                            label = { Text(stringResource(R.string.label_iq_payload)) },
                            minLines = 2,
                            maxLines = 5,
                            textStyle = MonoCodeStyle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("iq_payload_input"),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { onSendIq(false) },
                                enabled = state.isConnected && state.iqPayloadInput.isNotBlank(),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("send_iq_sync_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.size(4.dp))
                                Text(stringResource(R.string.action_iq_sync))
                            }
                            OutlinedButton(
                                onClick = { onSendIq(true) },
                                enabled = state.isConnected && state.iqPayloadInput.isNotBlank(),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("send_iq_async_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ScheduleSend,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.size(4.dp))
                                Text(stringResource(R.string.action_iq_async))
                            }
                        }
                    }
                }
            }

            // IQ History Header
            item {
                SectionHeader(
                    title = "${stringResource(R.string.section_iq_history)} (${state.iqHistory.size})",
                    icon = Icons.Outlined.Terminal,
                    trailing = if (state.iqHistory.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = onClearHistory,
                                modifier = Modifier.testTag("clear_iq_history_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = stringResource(R.string.action_clear),
                                    tint = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else null,
                )
            }

            if (state.iqHistory.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Outlined.Dns,
                        title = stringResource(R.string.empty_iq_title),
                        description = stringResource(R.string.empty_iq_desc),
                    )
                }
            } else {
                items(state.iqHistory, key = { it.id }) { record ->
                    IqRecordCard(
                        record = record,
                        onCopied = onCopied,
                    )
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun IqRecordCard(
    record: IqRecord,
    onCopied: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(record.status != IqStatus.PENDING) }

    val (statusColor, statusContainer) = when (record.status) {
        IqStatus.OK -> scheme.primary to scheme.primaryContainer
        IqStatus.PENDING -> scheme.secondary to scheme.secondaryContainer
        IqStatus.TIMEOUT -> scheme.tertiary to scheme.tertiaryContainer
        IqStatus.ERROR -> scheme.error to scheme.errorContainer
    }

    ConsoleCard(
        borderColor = when (record.status) {
            IqStatus.ERROR -> scheme.error.copy(alpha = 0.45f)
            IqStatus.TIMEOUT -> scheme.tertiary.copy(alpha = 0.45f)
            else -> scheme.outlineVariant
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    TagBadge(
                        label = record.status.label.uppercase(),
                        color = statusColor,
                        containerColor = statusContainer,
                    )
                    TagBadge(
                        label = record.mode.label,
                        color = scheme.onSurfaceVariant,
                        containerColor = scheme.surfaceContainerHighest,
                    )
                    record.latencyMs?.let { ms ->
                        Text(
                            text = "${ms} ms",
                            style = MonoCompactStyle,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                )
            }

            Text(
                text = "i=${record.stanzaId} · t=${record.type} · ${formatTime(record.timestampMs)}",
                style = MonoCompactStyle,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CodeBlock(
                        text = record.requestXml,
                        label = "TX REQUEST",
                        onCopied = onCopied,
                        scrollableHorizontally = true,
                    )
                    if (record.responseXml != null) {
                        CodeBlock(
                            text = record.responseXml,
                            label = "RX RESPONSE",
                            onCopied = onCopied,
                            scrollableHorizontally = true,
                        )
                    } else if (record.errorMessage != null) {
                        Text(
                            text = record.errorMessage,
                            style = MonoCompactStyle,
                            color = statusColor,
                        )
                    }
                }
            }
        }
    }
}
