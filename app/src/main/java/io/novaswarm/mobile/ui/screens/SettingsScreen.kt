package io.novaswarm.mobile.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.novaswarm.mobile.ui.MainUiState

@Composable
fun SettingsScreen(
    state: MainUiState,
    onToggleAppLock: (Boolean) -> Unit,
    onSaveNotifications: (ntfyUrl: String, ntfyTopic: String, fcmOptional: Boolean) -> Unit,
    onUnpair: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paired = state.prefs.pairedConfig
    var ntfyUrl by remember(state.prefs.ntfyServerUrl) { mutableStateOf(state.prefs.ntfyServerUrl) }
    var ntfyTopic by remember(state.prefs.ntfyTopic) { mutableStateOf(state.prefs.ntfyTopic) }
    var fcmOptional by remember(state.prefs.fcmOptionalEnabled) { mutableStateOf(state.prefs.fcmOptionalEnabled) }
    var confirmUnpair by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Result handled gracefully by system status */ }

    if (confirmUnpair) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            title = { Text("Párosítás törlése") },
            text = {
                Text("Biztosan eltávolítod a párosított szerver adatait és a gyorsítótárazott állapotot erről az eszközről?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmUnpair = false
                        onUnpair()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("confirm_unpair_button"),
                ) {
                    Text("Törlés")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnpair = false }) { Text("Mégse") }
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
            if (paired != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("Párosított szerver és eszköz", style = MaterialTheme.typography.titleMedium)
                        Text("Szerver ID: ${paired.serverId}", style = MaterialTheme.typography.labelSmall)
                        Text("Eszköz ID: ${paired.deviceId}", style = MaterialTheme.typography.labelSmall)
                        Text(
                            "Szerepkör: ${paired.requestedRole.labelHu}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            "Állapot: ${paired.status.labelHu}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                        Text(
                            "Ujjlenyomat: ${paired.serverFingerprint}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Security / Biometrics
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Biztonság és biometria", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Alkalmazás-zár indításkor", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "BiometricPrompt kérése minden megnyitáskor.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.prefs.appLockEnabled,
                            onCheckedChange = onToggleAppLock,
                            modifier = Modifier.testTag("app_lock_switch"),
                        )
                    }
                    Text(
                        "Nincs analitika, reklámkövető vagy telemetria. Az Ed25519 privát kulcsot Android Keystore AES-256-GCM mesterkulcs védi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Notifications (Google-free ntfy / UnifiedPush default)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Értesítések (ntfy / UnifiedPush)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Alapértelmezetten Google-mentes értesítési útvonal Jóváhagy / Elutasít / Vészleállítás műveletgombokkal.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = ntfyUrl,
                        onValueChange = { ntfyUrl = it },
                        label = { Text("ntfy szerver URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("ntfy_url_input"),
                    )
                    OutlinedTextField(
                        value = ntfyTopic,
                        onValueChange = { ntfyTopic = it },
                        label = { Text("ntfy / UnifiedPush topic") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("ntfy_topic_input"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Opcionális FCM flag", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Alapból kikapcsolva (csak külön kérésre).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = fcmOptional,
                            onCheckedChange = { fcmOptional = it },
                            modifier = Modifier.testTag("fcm_flag_switch"),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onSaveNotifications(ntfyUrl, ntfyTopic, fcmOptional) },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("save_notifications_button"),
                        ) {
                            Text("Mentés")
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            OutlinedButton(
                                onClick = {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                },
                                modifier = Modifier.height(48.dp),
                            ) {
                                Text("Engedély")
                            }
                        }
                    }
                }
            }

            if (paired != null) {
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = { confirmUnpair = true },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("unpair_device_button"),
                ) {
                    Text("Eszköz párosításának törlése")
                }
            }
        }
    }
}
