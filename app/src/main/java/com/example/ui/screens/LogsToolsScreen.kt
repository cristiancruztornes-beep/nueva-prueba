package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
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
import com.example.xproto.LogLevel
import com.example.xproto.StanzaKind
import com.example.xproto.XProtoCodec
import com.example.xproto.XProtoUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogsToolsScreen(
    state: XProtoUiState,
    onClearLogs: () -> Unit,
    onClearInbox: () -> Unit,
    onCopied: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var subTab by remember { mutableIntStateOf(0) } // 0=Logs, 1=Inbox, 2=Tools
    val options = listOf("Logs (${state.logs.size})", "Inbox (${state.inbox.size})", "Utilidades")

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                options.forEachIndexed { index, label ->
                    SegmentedButton(
                        selected = subTab == index,
                        onClick = { subTab = index },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            activeContentColor = MaterialTheme.colorScheme.primary,
                            inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.testTag("logs_subtab_$index"),
                    ) {
                        Text(label, maxLines = 1)
                    }
                }
            }

            when (subTab) {
                0 -> LogsPane(
                    state = state,
                    onClearLogs = onClearLogs,
                    onCopied = onCopied,
                )
                1 -> InboxPane(
                    state = state,
                    onClearInbox = onClearInbox,
                    onCopied = onCopied,
                )
                else -> ToolsPane(
                    state = state,
                    onCopied = onCopied,
                )
            }
        }
    }
}

@Composable
private fun LogsPane(
    state: XProtoUiState,
    onClearLogs: () -> Unit,
    onCopied: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var query by remember { mutableStateOf("") }
    val filteredLogs by remember(state.logs, query) {
        derivedStateOf {
            val base = state.logs.asReversed()
            if (query.isBlank()) base
            else base.filter {
                it.message.contains(query, ignoreCase = true) ||
                    it.level.badge.contains(query, ignoreCase = true)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.label_search_logs)) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("search_logs_input"),
            )
            IconButton(
                onClick = {
                    val text = state.logs.joinToString("\n") {
                        "[${formatTime(it.timestampMs)}] [${it.level.badge}] ${it.message}"
                    }
                    clipboard.setText(AnnotatedString(text))
                    onCopied()
                },
                enabled = state.logs.isNotEmpty(),
                modifier = Modifier.testTag("copy_all_logs_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = stringResource(R.string.action_copy),
                )
            }
            IconButton(
                onClick = onClearLogs,
                enabled = state.logs.isNotEmpty(),
                modifier = Modifier.testTag("clear_logs_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.action_clear),
                )
            }
        }

        if (filteredLogs.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Outlined.ReceiptLong,
                title = stringResource(R.string.empty_logs_title),
                description = stringResource(R.string.empty_logs_desc),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filteredLogs, key = { it.id }) { entry ->
                    val scheme = MaterialTheme.colorScheme
                    val (color, bg) = when (entry.level) {
                        LogLevel.TX -> scheme.primary to scheme.primaryContainer
                        LogLevel.RX -> scheme.secondary to scheme.secondaryContainer
                        LogLevel.AUTH -> scheme.tertiary to scheme.tertiaryContainer
                        LogLevel.TLS -> scheme.secondary to scheme.secondaryContainer
                        LogLevel.WARN -> scheme.tertiary to scheme.tertiaryContainer
                        LogLevel.ERROR -> scheme.error to scheme.errorContainer
                        LogLevel.INFO -> scheme.onSurfaceVariant to scheme.surfaceContainerHighest
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = scheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, scheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TagBadge(label = entry.level.badge, color = color, containerColor = bg)
                                Text(
                                    text = formatTime(entry.timestampMs),
                                    style = MonoCompactStyle,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = entry.message,
                                style = MonoCodeStyle,
                                color = scheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InboxPane(
    state: XProtoUiState,
    onClearInbox: () -> Unit,
    onCopied: () -> Unit,
) {
    var filterKind by remember { mutableStateOf<StanzaKind?>(null) }
    val filtered by remember(state.inbox, filterKind) {
        derivedStateOf {
            if (filterKind == null) state.inbox
            else state.inbox.filter { it.kind == filterKind }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = filterKind == null,
                    onClick = { filterKind = null },
                    label = { Text("Todas") },
                )
                StanzaKind.entries.forEach { kind ->
                    FilterChip(
                        selected = filterKind == kind,
                        onClick = { filterKind = if (filterKind == kind) null else kind },
                        label = { Text("<${kind.tag}>", style = MonoCompactStyle) },
                    )
                }
            }
            IconButton(
                onClick = onClearInbox,
                enabled = state.inbox.isNotEmpty(),
                modifier = Modifier.testTag("clear_inbox_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.action_clear),
                )
            }
        }

        if (filtered.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Outlined.Inbox,
                title = stringResource(R.string.empty_inbox_title),
                description = stringResource(R.string.empty_inbox_desc),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it.id }) { item ->
                    CodeBlock(
                        text = item.xml,
                        label = "<${item.kind.tag}> · ${formatTime(item.timestampMs)}",
                        onCopied = onCopied,
                        scrollableHorizontally = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolsPane(
    state: XProtoUiState,
    onCopied: () -> Unit,
) {
    var pbNumText by remember { mutableStateOf("1") }
    var pbDataText by remember { mutableStateOf(state.config.cleanPhone.ifEmpty { "5351234567" }) }
    var xmlRawText by remember { mutableStateOf("<m o='test'><b>Hola & \"mundo\"</b></m>") }
    var stanzaInput by remember { mutableStateOf("<m f='5351234567@im.todus.cu' i='abc'><k xmlns='x8'/><b>Hola &amp; ok</b></m>") }

    val pbHex by remember(pbNumText, pbDataText) {
        derivedStateOf {
            val num = pbNumText.toIntOrNull()?.coerceIn(1, 31) ?: 1
            val bytes = XProtoCodec.pbField(num, pbDataText.toByteArray(Charsets.UTF_8))
            "${bytes.size} bytes · ${XProtoCodec.toHex(bytes)}"
        }
    }
    val authBodyHex by remember(state.config.cleanPhone, state.config.secret) {
        derivedStateOf {
            val phone = state.config.cleanPhone.ifEmpty { "5351234567" }
            val secret = state.config.secret.ifEmpty { "a".repeat(32) }
            val bytes = XProtoCodec.buildAuthBody(phone, secret)
            "${bytes.size} bytes\n${XProtoCodec.toHex(bytes)}"
        }
    }
    val escapedXml by remember(xmlRawText) { derivedStateOf { XProtoCodec.xmlEscape(xmlRawText) } }
    val unescapedXml by remember(xmlRawText) { derivedStateOf { XProtoCodec.xmlUnescape(xmlRawText) } }
    val extractedBody by remember(stanzaInput) { derivedStateOf { XProtoCodec.bodyOf(stanzaInput) ?: "(sin etiqueta <b>)" } }
    val md5Res by remember(state.config.cleanPhone, state.config.resSuffix) {
        derivedStateOf {
            val p = state.config.cleanPhone.ifEmpty { "5351234567" }
            "md5('$p') = ${XProtoCodec.md5Hex(p)}\nres = ${XProtoCodec.computeResource(p, state.config.resSuffix)}"
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ConsoleCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "Protobuf pb_field()", icon = Icons.Outlined.Build)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = pbNumText,
                            onValueChange = { pbNumText = it.filter(Char::isDigit).take(2) },
                            label = { Text("Campo") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            textStyle = MonoCodeStyle,
                            modifier = Modifier.weight(0.35f),
                        )
                        OutlinedTextField(
                            value = pbDataText,
                            onValueChange = { pbDataText = it },
                            label = { Text("UTF-8 Data") },
                            singleLine = true,
                            textStyle = MonoCodeStyle,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    CodeBlock(text = pbHex, label = "RESULTADO HEX", onCopied = onCopied)
                    CodeBlock(text = authBodyHex, label = "AUTH BODY (field 1 + field 2)", onCopied = onCopied)
                }
            }
        }

        item {
            ConsoleCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "MD5 Resource & JID", icon = Icons.Outlined.Build)
                    CodeBlock(text = md5Res, label = "RECURSO XMPP", onCopied = onCopied)
                }
            }
        }

        item {
            ConsoleCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "xml_escape / xml_unescape", icon = Icons.Outlined.Build)
                    OutlinedTextField(
                        value = xmlRawText,
                        onValueChange = { xmlRawText = it },
                        label = { Text("Entrada") },
                        textStyle = MonoCodeStyle,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CodeBlock(text = escapedXml, label = "xml_escape()", onCopied = onCopied)
                    CodeBlock(text = unescapedXml, label = "xml_unescape()", onCopied = onCopied)
                }
            }
        }

        item {
            ConsoleCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "Parser body_of()", icon = Icons.Outlined.Build)
                    OutlinedTextField(
                        value = stanzaInput,
                        onValueChange = { stanzaInput = it },
                        label = { Text("Stanza XML <m>...</m>") },
                        textStyle = MonoCodeStyle,
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CodeBlock(text = extractedBody, label = "CUERPO DECODIFICADO", onCopied = onCopied)
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}
