package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.MonoCodeStyle
import com.example.xproto.ConnectionState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatTime(timestampMs: Long): String {
    val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    return sdf.format(Date(timestampMs))
}

/**
 * Custom geometric brand emblem echoing XProto's XML angle brackets + central radio pulse node.
 */
@Composable
fun XProtoBrandMark(
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface

    Canvas(modifier = modifier.size(28.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 2.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

        // Left angle bracket '<'
        val left = Path().apply {
            moveTo(w * 0.36f, h * 0.22f)
            lineTo(w * 0.12f, h * 0.50f)
            lineTo(w * 0.36f, h * 0.78f)
        }
        drawPath(path = left, color = onSurface, style = stroke)

        // Right angle bracket '>'
        val right = Path().apply {
            moveTo(w * 0.64f, h * 0.22f)
            lineTo(w * 0.88f, h * 0.50f)
            lineTo(w * 0.64f, h * 0.78f)
        }
        drawPath(path = right, color = onSurface, style = stroke)

        // Center neon signal node + concentric ring
        drawCircle(
            color = primary.copy(alpha = 0.35f),
            radius = w * 0.21f,
            center = Offset(w * 0.5f, h * 0.5f),
            style = Stroke(width = 1.6.dp.toPx()),
        )
        drawCircle(
            color = primary,
            radius = w * 0.10f,
            center = Offset(w * 0.5f, h * 0.5f),
        )
    }
}

/**
 * Subtle AMOLED radial cyan glow along the top edge of the viewport.
 */
@Composable
fun AmoledAtmosphereBox(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val glow = MaterialTheme.colorScheme.primary
    val secondaryGlow = MaterialTheme.colorScheme.secondary
    val bg = MaterialTheme.colorScheme.background

    Box(
        modifier = modifier
            .background(bg)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glow.copy(alpha = 0.11f),
                            secondaryGlow.copy(alpha = 0.04f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.5f, 0f),
                        radius = size.width * 0.95f,
                    ),
                    center = Offset(size.width * 0.5f, 0f),
                    radius = size.width * 0.95f,
                )
            },
    ) {
        content()
    }
}

data class PillNavItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val badgeCount: Int = 0,
    val testTag: String,
    val selected: Boolean,
    val onClick: () -> Unit,
)

/**
 * Stylized floating pill bottom navigation bar suspended above system navigation bar insets.
 */
@Composable
fun FloatingPillNavBar(
    items: List<PillNavItem>,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 580.dp)
                .fillMaxWidth()
                .shadow(
                    elevation = 16.dp,
                    shape = RoundedCornerShape(32.dp),
                    ambientColor = scheme.primary.copy(alpha = 0.22f),
                    spotColor = scheme.primary.copy(alpha = 0.22f),
                ),
            shape = RoundedCornerShape(32.dp),
            color = scheme.surfaceContainerLow.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, scheme.outline.copy(alpha = 0.65f)),
            tonalElevation = 4.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { item ->
                    val pillColor by animateColorAsState(
                        targetValue = if (item.selected) scheme.primary.copy(alpha = 0.16f) else Color.Transparent,
                        animationSpec = spring(),
                        label = "navPillBg",
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (item.selected) scheme.primary else scheme.onSurfaceVariant,
                        animationSpec = spring(),
                        label = "navPillContent",
                    )

                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minWidth = 48.dp, minHeight = 52.dp)
                            .clip(RoundedCornerShape(26.dp))
                            .clickable(
                                role = Role.Tab,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = ripple(bounded = true, color = scheme.primary),
                                onClick = item.onClick,
                            )
                            .testTag(item.testTag),
                        shape = RoundedCornerShape(26.dp),
                        color = pillColor,
                        border = if (item.selected) {
                            BorderStroke(1.dp, scheme.primary.copy(alpha = 0.35f))
                        } else {
                            null
                        },
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            BadgedBox(
                                badge = {
                                    if (item.badgeCount > 0) {
                                        Badge(
                                            containerColor = scheme.primary,
                                            contentColor = scheme.onPrimary,
                                        ) {
                                            Text(item.badgeCount.toString())
                                        }
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = if (item.selected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label,
                                    tint = contentColor,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 10.sp,
                                    fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun connectionStatusDisplay(state: ConnectionState): Triple<String, Color, Color> {
    val scheme = MaterialTheme.colorScheme
    return when (state) {
        ConnectionState.Disconnected -> Triple(
            stringResource(R.string.status_disconnected),
            scheme.onSurfaceVariant,
            scheme.surfaceContainerHighest,
        )
        ConnectionState.FetchingJwt -> Triple(
            stringResource(R.string.status_fetching_jwt),
            scheme.secondary,
            scheme.secondaryContainer,
        )
        ConnectionState.ConnectingTls -> Triple(
            stringResource(R.string.status_connecting_tls),
            scheme.secondary,
            scheme.secondaryContainer,
        )
        ConnectionState.Authenticating -> Triple(
            stringResource(R.string.status_authenticating),
            scheme.tertiary,
            scheme.tertiaryContainer,
        )
        ConnectionState.Binding -> Triple(
            stringResource(R.string.status_binding),
            scheme.primary,
            scheme.primaryContainer,
        )
        is ConnectionState.Connected -> Triple(
            stringResource(R.string.status_connected),
            scheme.primary,
            scheme.primaryContainer,
        )
        is ConnectionState.Error -> Triple(
            stringResource(R.string.status_error),
            scheme.error,
            scheme.errorContainer,
        )
    }
}

@Composable
fun StatusPill(
    state: ConnectionState,
    modifier: Modifier = Modifier,
) {
    val (label, dotColor, bgColor) = connectionStatusDisplay(state)
    Surface(
        modifier = modifier,
        color = bgColor,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.42f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = dotColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(5.dp)
                        .size(16.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun ConsoleCard(
    modifier: Modifier = Modifier,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
    ) {
        Box(modifier = Modifier.padding(16.dp)) {
            content()
        }
    }
}

@Composable
fun CodeBlock(
    text: String,
    onCopied: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    scrollableHorizontally: Boolean = false,
) {
    val clipboard = LocalClipboardManager.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.45f))
                    .padding(start = 12.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = label ?: "XML / RAW",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(text))
                        onCopied()
                    },
                    modifier = Modifier.testTag("copy_code_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.action_copy),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            SelectionContainer {
                Text(
                    text = text,
                    style = MonoCodeStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                        .let { if (scrollableHorizontally) it.horizontalScroll(rememberScrollState()) else it },
                )
            }
        }
    }
}

@Composable
fun TlsWarningBanner(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

@Composable
fun EmptyStatePanel(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(16.dp)
                    .size(28.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun TagBadge(
    label: String,
    color: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.42f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = color,
                maxLines = 1,
            )
        }
    }
}
