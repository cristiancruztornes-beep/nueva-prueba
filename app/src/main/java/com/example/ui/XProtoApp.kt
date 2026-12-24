package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.components.StatusPill
import com.example.ui.components.TagBadge
import com.example.ui.screens.ConnectionScreen
import com.example.ui.screens.IqTurnScreen
import com.example.ui.screens.LogsToolsScreen
import com.example.ui.screens.MessagesScreen
import com.example.ui.screens.TunnelScreen
import com.example.xproto.AppTab
import com.example.xproto.XProtoViewModel

private data class NavDestination(
    val tab: AppTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val destinations = listOf(
    NavDestination(
        tab = AppTab.TUNNEL,
        labelRes = R.string.nav_tunnel,
        selectedIcon = Icons.Filled.VpnLock,
        unselectedIcon = Icons.Outlined.VpnLock,
        testTag = "nav_tunnel",
    ),
    NavDestination(
        tab = AppTab.CONNECTION,
        labelRes = R.string.nav_connection,
        selectedIcon = Icons.Filled.Hub,
        unselectedIcon = Icons.Outlined.Hub,
        testTag = "nav_connection",
    ),
    NavDestination(
        tab = AppTab.MESSAGES,
        labelRes = R.string.nav_messages,
        selectedIcon = Icons.Filled.Chat,
        unselectedIcon = Icons.Outlined.Chat,
        testTag = "nav_messages",
    ),
    NavDestination(
        tab = AppTab.IQ_TURN,
        labelRes = R.string.nav_iq_turn,
        selectedIcon = Icons.Filled.Dns,
        unselectedIcon = Icons.Outlined.Dns,
        testTag = "nav_iq_turn",
    ),
    NavDestination(
        tab = AppTab.LOGS,
        labelRes = R.string.nav_logs,
        selectedIcon = Icons.Filled.ReceiptLong,
        unselectedIcon = Icons.Outlined.ReceiptLong,
        testTag = "nav_logs",
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XProtoApp(
    viewModel: XProtoViewModel,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.startVpnTunnel()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            viewModel.startVpnTunnel()
        }
    }

    val launchVpnFlow: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val prepareIntent = VpnService.prepare(context)
            if (prepareIntent != null) {
                vpnPermissionLauncher.launch(prepareIntent)
            } else {
                viewModel.startVpnTunnel()
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    if (state.activeTab != AppTab.TUNNEL) {
        BackHandler {
            viewModel.selectTab(AppTab.TUNNEL)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 840.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.systemBars,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    actions = {
                        if (state.tunnelState.isActive) {
                            TagBadge(
                                label = "VPN ACTIVA",
                                color = MaterialTheme.colorScheme.primary,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.padding(end = 6.dp),
                            )
                        } else if (state.activeTab != AppTab.CONNECTION && state.activeTab != AppTab.TUNNEL) {
                            StatusPill(
                                state = state.connectionState,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                        }
                        IconButton(
                            onClick = onToggleTheme,
                            modifier = Modifier.testTag("toggle_theme_button"),
                        ) {
                            Icon(
                                imageVector = if (darkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                contentDescription = if (darkTheme) "Cambiar a tema claro" else "Cambiar a tema oscuro",
                            )
                        }
                    },
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        destinations.forEach { dest ->
                            val selected = state.activeTab == dest.tab
                            val badgeCount = if (dest.tab == AppTab.MESSAGES) state.unreadMessagesCount else 0
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(dest.tab) },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (badgeCount > 0) {
                                                Badge { Text(badgeCount.toString()) }
                                            }
                                        },
                                    ) {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes),
                                        )
                                    }
                                },
                                modifier = Modifier.testTag(dest.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            destinations.forEach { dest ->
                                val selected = state.activeTab == dest.tab
                                val badgeCount = if (dest.tab == AppTab.MESSAGES) state.unreadMessagesCount else 0
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(dest.tab) },
                                    label = { Text(stringResource(dest.labelRes), maxLines = 1) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    ),
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (badgeCount > 0) {
                                                    Badge { Text(badgeCount.toString()) }
                                                }
                                            },
                                        ) {
                                            Icon(
                                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                contentDescription = stringResource(dest.labelRes),
                                            )
                                        }
                                    },
                                    modifier = Modifier.testTag(dest.testTag),
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        when (state.activeTab) {
                            AppTab.TUNNEL -> TunnelScreen(
                                state = state,
                                onUpdateConfig = viewModel::updateConfig,
                                onUpdateTunnelConfig = viewModel::updateTunnelConfig,
                                onGenerateSecret = viewModel::generateRandomSecret,
                                onConnectVpnClicked = launchVpnFlow,
                                onDisconnectVpnClicked = viewModel::stopVpnTunnel,
                                onSendPing = viewModel::sendTunnelPing,
                                onRunProbe = viewModel::runTcpProbe,
                                onClearTrafficHistory = viewModel::clearTrafficHistory,
                                onCopied = viewModel::notifyCopied,
                            )

                            AppTab.CONNECTION -> ConnectionScreen(
                                state = state,
                                onUpdateConfig = viewModel::updateConfig,
                                onFillTestSecret = viewModel::fillTestSecretA32,
                                onFetchJwt = viewModel::fetchJwt,
                                onConnectXmpp = viewModel::connectXmpp,
                                onAuthAndConnect = viewModel::authAndConnect,
                                onDisconnect = viewModel::disconnect,
                                onSendPing = viewModel::sendPing,
                                onCopied = viewModel::notifyCopied,
                            )

                            AppTab.MESSAGES -> MessagesScreen(
                                state = state,
                                onUpdateToJid = viewModel::updateToJid,
                                onUpdateMessage = viewModel::updateMessageInput,
                                onSendMessage = viewModel::sendMessage,
                                onClearMessages = viewModel::clearMessages,
                                onCopied = viewModel::notifyCopied,
                            )

                            AppTab.IQ_TURN -> IqTurnScreen(
                                state = state,
                                onRequestTurn = viewModel::requestTurnCredentials,
                                onUpdateIqTo = viewModel::updateIqTo,
                                onUpdateIqType = viewModel::updateIqType,
                                onUpdateIqPayload = viewModel::updateIqPayload,
                                onSendIq = viewModel::sendCustomIq,
                                onClearHistory = viewModel::clearIqHistory,
                                onCopied = viewModel::notifyCopied,
                            )

                            AppTab.LOGS -> LogsToolsScreen(
                                state = state,
                                onClearLogs = viewModel::clearLogs,
                                onClearInbox = viewModel::clearInbox,
                                onCopied = viewModel::notifyCopied,
                            )
                        }
                }
            }
        }
    }
}
