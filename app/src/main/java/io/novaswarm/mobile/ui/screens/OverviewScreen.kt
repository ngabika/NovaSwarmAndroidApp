package io.novaswarm.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.novaswarm.mobile.model.ConnectionRoute
import io.novaswarm.mobile.model.DeviceRole
import io.novaswarm.mobile.ui.ConnectionState
import io.novaswarm.mobile.ui.MainUiState

@Composable
fun OverviewScreen(
    state: MainUiState,
    onRefresh: () -> Unit,
    onReconnect: () -> Unit,
    onEmergencyStop: () -> Unit,
    onUnlockLockdown: () -> Unit,
    onSendSharedText: () -> Unit,
    onDismissSharedText: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmStopDialog by remember { mutableStateOf(false) }
    val paired = state.prefs.pairedConfig
    val ov = state.overview

    if (confirmStopDialog) {
        AlertDialog(
            onDismissRequest = { confirmStopDialog = false },
            icon = {
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text("Vészleállítás megerősítése") },
            text = {
                Text(
                    "Azonnal aktiválja a LOCKDOWN üzemmódot a NovaSwarm szerveren. A feloldáshoz biometrikus step-up aláírás szükséges.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmStopDialog = false
                        onEmergencyStop()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("confirm_emergency_stop_dialog_button"),
                ) {
                    Text("Vészleállítás indítása")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmStopDialog = false }) {
                    Text("Mégse")
                }
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Version incompatibility banner
            if (!state.updateRequiredVersion.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Frissítés szükséges: a szerver minimum ${state.updateRequiredVersion} alkalmazásverziót igényel.",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            // Share-to-NovaSwarm pending intent banner
            if (!state.pendingSharedText.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.Share,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Megosztás NovaSwarmba",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Text(
                            text = state.pendingSharedText.take(240),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onSendSharedText,
                                modifier = Modifier.testTag("send_shared_text_button"),
                            ) {
                                Text("Küldés")
                            }
                            TextButton(onClick = onDismissSharedText) {
                                Text("Elvetés")
                            }
                        }
                    }
                }
            }

            // Prominent always-visible Emergency Stop / Lockdown card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (ov.lockdownActive) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                ),
                border = BorderStroke(
                    width = 1.5.dp,
                    color = if (ov.lockdownActive) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                    },
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (ov.lockdownActive) Icons.Filled.Warning else Icons.Filled.Shield,
                                contentDescription = null,
                                tint = if (ov.lockdownActive) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                },
                                modifier = Modifier.size(28.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = if (ov.lockdownActive) "LOCKDOWN AKTÍV" else "Rendszer készenlétben",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (ov.lockdownActive) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                                Text(
                                    text = if (ov.lockdownActive) {
                                        "Minden autonóm művelet leállítva."
                                    } else {
                                        "A vészleállító csatorna LOCKDOWN alatt is elérhető."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { confirmStopDialog = true },
                        enabled = !state.isBusy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("emergency_stop_button"),
                    ) {
                        Icon(Icons.Filled.Warning, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "VÉSZLEÁLLÍTÁS",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }

                    val canUnlock = paired?.requestedRole?.satisfies(DeviceRole.FULL) == true
                    if (ov.lockdownActive && canUnlock) {
                        OutlinedButton(
                            onClick = onUnlockLockdown,
                            enabled = !state.isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("biometric_unlock_button"),
                        ) {
                            Icon(Icons.Filled.Fingerprint, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Lockdown feloldása (biometria)")
                        }
                    }
                }
            }

            // KPI grid
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                MetricTile(
                    icon = Icons.Filled.Hub,
                    label = "Aktív ágensek",
                    value = ov.agentsCount.toString(),
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    icon = Icons.Filled.RocketLaunch,
                    label = "Küldetések",
                    value = ov.missionsCount.toString(),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                MetricTile(
                    icon = Icons.Filled.PendingActions,
                    label = "Jóváhagyások",
                    value = ov.pendingApprovals.toString(),
                    highlight = ov.pendingApprovals > 0,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    icon = Icons.Outlined.Lan,
                    label = "Hálózat",
                    value = state.networkLabel,
                    modifier = Modifier.weight(1f),
                )
            }

            // Connection ladder diagnostics card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Elérhetőségi lépcső",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = if (state.connectionState == ConnectionState.OFFLINE_BACKOFF) {
                                "Újrapróbálás (${state.backoffSeconds}s)"
                            } else {
                                state.connectionState.labelHu
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.connectionState == ConnectionState.CONNECTED) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.tertiary
                            },
                        )
                    }

                    ConnectionRoute.ordered.forEach { route ->
                        val url = if (route == ConnectionRoute.LAN) {
                            state.discoveredLanUrl ?: paired?.endpoints?.urlFor(route)
                        } else {
                            paired?.endpoints?.urlFor(route)
                        }
                        val isActive = state.activeRoute?.route == route
                        Surface(
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                            } else {
                                MaterialTheme.colorScheme.background
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${route.priority}. ${route.labelHu}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isActive) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    Text(
                                        text = url ?: "Nincs konfigurálva",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = when {
                                        isActive -> "AKTÍV"
                                        url != null -> "KÉSZ"
                                        else -> "—"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onRefresh,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("overview_refresh_button"),
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Frissítés")
                        }
                        OutlinedButton(
                            onClick = onReconnect,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("overview_reconnect_button"),
                        ) {
                            Text("Útvonal újramérése")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    highlight: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (highlight) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
        ),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlight) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
