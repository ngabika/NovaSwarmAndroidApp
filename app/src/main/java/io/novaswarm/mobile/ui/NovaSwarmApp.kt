package io.novaswarm.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stream
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Stream
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.novaswarm.mobile.security.BiometricHelper
import io.novaswarm.mobile.security.BiometricResult
import io.novaswarm.mobile.ui.screens.ApprovalsScreen
import io.novaswarm.mobile.ui.screens.EventsScreen
import io.novaswarm.mobile.ui.screens.OverviewScreen
import io.novaswarm.mobile.ui.screens.PairingScreen
import io.novaswarm.mobile.ui.screens.SettingsScreen
import io.novaswarm.mobile.ui.screens.WebViewScreen

private enum class MainTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    OVERVIEW("overview", "Állapot", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    APPROVALS("approvals", "Jóváhagy", Icons.Filled.PendingActions, Icons.Outlined.PendingActions),
    EVENTS("events", "Napló", Icons.Filled.Stream, Icons.Outlined.Stream),
    WEB("web", "Web", Icons.Filled.Language, Icons.Outlined.Language),
    SETTINGS("settings", "Beáll.", Icons.Filled.Settings, Icons.Outlined.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovaSwarmApp(
    viewModel: NovaSwarmViewModel,
    activity: FragmentActivity,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var currentTab by remember { mutableStateOf(MainTab.OVERVIEW) }

    // Surface banners / errors cleanly via Snackbar
    LaunchedEffect(state.bannerMessage, state.errorMessage) {
        val msg = state.errorMessage ?: state.bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissBanner()
        }
    }

    // Back navigation from secondary tabs returns to Overview
    if (currentTab != MainTab.OVERVIEW) {
        BackHandler { currentTab = MainTab.OVERVIEW }
    }

    // Optional biometric app lock gate
    if (state.isLockedByBiometric) {
        LaunchedEffect(Unit) {
            BiometricHelper.authenticate(
                activity = activity,
                title = "NovaSwarm zárolva",
                subtitle = "Igazold a személyazonosságodat a folytatáshoz",
                onResult = { res ->
                    if (res is BiometricResult.Success) viewModel.setAppUnlocked()
                },
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Fingerprint,
                    contentDescription = "Biometrikus zár",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(64.dp),
                )
                Text("NovaSwarm védett mód", style = MaterialTheme.typography.headlineSmall)
                Button(
                    onClick = {
                        BiometricHelper.authenticate(
                            activity = activity,
                            title = "NovaSwarm feloldása",
                            subtitle = "Ujjlenyomat vagy képernyőzár",
                            onResult = { res ->
                                if (res is BiometricResult.Success) viewModel.setAppUnlocked()
                            },
                        )
                    },
                    modifier = Modifier.height(48.dp).testTag("unlock_app_button"),
                ) {
                    Text("Feloldás biometriával")
                }
            }
        }
        return
    }

    // If not paired yet (or waiting for owner approval), show Pairing Wizard
    if (!state.isPaired || !state.isActiveDevice) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
        ) { innerPadding ->
            PairingScreen(
                state = state,
                onQrScanned = viewModel::parseQrJson,
                onDismissQr = viewModel::dismissPendingQr,
                onCompletePairing = viewModel::completePairing,
                onRefreshStatus = viewModel::refreshNow,
                onResetPairing = viewModel::unpairDevice,
                modifier = Modifier.padding(innerPadding),
            )
        }
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 640.dp
        val dotColor = when (state.connectionState) {
            ConnectionState.CONNECTED -> MaterialTheme.colorScheme.secondary
            ConnectionState.CONNECTING, ConnectionState.OFFLINE_BACKOFF -> MaterialTheme.colorScheme.tertiary
            ConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.error
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(dotColor),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "NovaSwarm",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = state.activeRoute?.route?.labelHu ?: state.connectionState.labelHu,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    actions = {
                        // Always-visible emergency stop shortcut in top bar
                        IconButton(
                            onClick = { viewModel.triggerEmergencyStop() },
                            modifier = Modifier.testTag("topbar_emergency_stop_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = "Azonnali vészleállítás",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    if (tab == MainTab.APPROVALS && state.overview.pendingApprovals > 0) {
                                        BadgedBox(
                                            badge = {
                                                Badge {
                                                    Text(state.overview.pendingApprovals.toString())
                                                }
                                            },
                                        ) {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label,
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label,
                                        )
                                    }
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_${tab.route}"),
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
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (currentTab) {
                        MainTab.OVERVIEW -> OverviewScreen(
                            state = state,
                            onRefresh = viewModel::refreshNow,
                            onReconnect = viewModel::reconnectNow,
                            onEmergencyStop = viewModel::triggerEmergencyStop,
                            onUnlockLockdown = {
                                viewModel.requestUnlockChallenge { challenge ->
                                    BiometricHelper.authenticate(
                                        activity = activity,
                                        title = "LOCKDOWN feloldása",
                                        subtitle = "Biometrikus step-up megerősítés",
                                        description = "Kihívás azonosító: ${challenge.id}",
                                        onResult = { res ->
                                            if (res is BiometricResult.Success) {
                                                viewModel.completeUnlockAfterBiometric(challenge)
                                            }
                                        },
                                    )
                                }
                            },
                            onSendSharedText = viewModel::sendSharedTextToServer,
                            onDismissSharedText = viewModel::clearSharedText,
                        )
                        MainTab.APPROVALS -> ApprovalsScreen(
                            state = state,
                            onDecide = viewModel::decideApproval,
                            onRefresh = viewModel::refreshNow,
                        )
                        MainTab.EVENTS -> EventsScreen(
                            state = state,
                            onReconnect = viewModel::reconnectNow,
                        )
                        MainTab.WEB -> WebViewScreen(
                            serverUrl = state.activeBaseUrl,
                        )
                        MainTab.SETTINGS -> SettingsScreen(
                            state = state,
                            onToggleAppLock = viewModel::setAppLockEnabled,
                            onSaveNotifications = viewModel::saveNotificationSettings,
                            onUnpair = viewModel::unpairDevice,
                        )
                    }
                }
            }
        }
    }
}
