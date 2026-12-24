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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.CodeBlock
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.TagBadge
import com.example.ui.components.formatTime
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.MonoCompactStyle
import com.example.xproto.ChatMessage
import com.example.xproto.XProtoUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessagesScreen(
    state: XProtoUiState,
    onUpdateToJid: (String) -> Unit,
    onUpdateMessage: (String) -> Unit,
    onSendMessage: () -> Unit,
    onClearMessages: () -> Unit,
    onCopied: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
        ) {
            // Target JID header
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = state.toJidInput,
                            onValueChange = onUpdateToJid,
                            label = { Text(stringResource(R.string.label_to_jid)) },
                            placeholder = { Text("5351234567@${state.config.host}") },
                            singleLine = true,
                            textStyle = MonoCodeStyle,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("to_jid_input"),
                        )
                        if (state.messages.isNotEmpty()) {
                            IconButton(
                                onClick = onClearMessages,
                                modifier = Modifier.testTag("clear_messages_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = stringResource(R.string.action_clear),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    val quickPeers = remember(state.recentPeers, state.config.cleanPhone, state.config.host) {
                        val self = if (state.config.cleanPhone.isNotEmpty()) {
                            listOf("${state.config.cleanPhone}@${state.config.host}")
                        } else emptyList()
                        (self + state.recentPeers).distinct().take(4)
                    }
                    if (quickPeers.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            quickPeers.forEach { peer ->
                                AssistChip(
                                    onClick = { onUpdateToJid(peer) },
                                    label = {
                                        Text(
                                            text = peer.substringBefore("/"),
                                            style = MonoCompactStyle,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Messages list
            if (state.messages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyStatePanel(
                        icon = Icons.Outlined.ChatBubbleOutline,
                        title = stringResource(R.string.empty_messages_title),
                        description = stringResource(R.string.empty_messages_desc),
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.messages, key = { it.id }) { msg ->
                        MessageBubble(
                            message = msg,
                            onCopied = onCopied,
                        )
                    }
                }
            }

            // Composer
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(
                    1.dp,
                    if (state.isConnected) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = state.messageInput,
                        onValueChange = onUpdateMessage,
                        placeholder = {
                            Text(
                                if (state.isConnected) stringResource(R.string.label_message_hint)
                                else "Conéctate primero para enviar <m>…",
                            )
                        },
                        maxLines = 4,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("message_input"),
                    )
                    FilledIconButton(
                        onClick = onSendMessage,
                        enabled = state.isConnected && state.messageInput.isNotBlank() && state.toJidInput.isNotBlank(),
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("send_message_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.action_send),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    onCopied: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var showRaw by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.incoming) Alignment.Start else Alignment.End,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .clickable { showRaw = !showRaw },
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (message.incoming) 4.dp else 16.dp,
                bottomEnd = if (message.incoming) 16.dp else 4.dp,
            ),
            color = if (message.incoming) scheme.surfaceContainerHigh else scheme.primaryContainer,
            border = BorderStroke(
                1.dp,
                if (message.incoming) scheme.outlineVariant else scheme.primary.copy(alpha = 0.45f),
            ),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TagBadge(
                        label = if (message.incoming) "RX <m>" else "TX <m>",
                        color = if (message.incoming) scheme.secondary else scheme.primary,
                        containerColor = if (message.incoming) scheme.secondaryContainer else scheme.surfaceContainerLowest.copy(alpha = 0.6f),
                    )
                    Text(
                        text = formatTime(message.timestampMs),
                        style = MonoCompactStyle,
                        color = scheme.onSurfaceVariant,
                    )
                    Icon(
                        imageVector = Icons.Outlined.Code,
                        contentDescription = "Ver XML",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = message.peerJid,
                    style = MonoCompactStyle,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = message.body,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (message.incoming) scheme.onSurface else scheme.onPrimaryContainer,
                )
                AnimatedVisibility(visible = showRaw) {
                    CodeBlock(
                        text = message.rawXml,
                        label = "STANZA ID: ${message.stanzaId}",
                        onCopied = onCopied,
                        scrollableHorizontally = true,
                    )
                }
            }
        }
        Spacer(Modifier.size(2.dp))
    }
}
