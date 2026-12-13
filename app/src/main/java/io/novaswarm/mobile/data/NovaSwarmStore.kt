package io.novaswarm.mobile.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.novaswarm.mobile.crypto.Ed25519Crypto
import io.novaswarm.mobile.crypto.KeystoreVault
import io.novaswarm.mobile.model.ConnectionRoute
import io.novaswarm.mobile.model.DevicePairingStatus
import io.novaswarm.mobile.model.DeviceRole
import io.novaswarm.mobile.model.PairedServerConfig
import io.novaswarm.mobile.model.PairingEndpoints
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.novaSwarmDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "novaswarm_secure_prefs",
)

data class AppPreferences(
    val pairedConfig: PairedServerConfig? = null,
    val appLockEnabled: Boolean = false,
    val ntfyServerUrl: String = "https://ntfy.sh",
    val ntfyTopic: String = "",
    val unifiedPushEndpoint: String = "",
    val fcmOptionalEnabled: Boolean = false,
    val lastEventSeq: Long = 0L,
    val cachedStatusText: String = "Nincs párosítva",
    val cachedLockdownActive: Boolean = false,
)

class NovaSwarmStore(
    private val context: Context,
    private val vault: KeystoreVault = KeystoreVault(),
) {
    private object Keys {
        val SERVER_ID = stringPreferencesKey("server_id")
        val SERVER_VERSION = stringPreferencesKey("server_version")
        val API_VERSION = stringPreferencesKey("api_version")
        val MIN_APP_VERSION = stringPreferencesKey("min_app_version")
        val SERVER_PUBLIC_KEY_PEM = stringPreferencesKey("server_public_key_pem")
        val SERVER_FINGERPRINT = stringPreferencesKey("server_fingerprint")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val DEVICE_PUBLIC_KEY_PEM = stringPreferencesKey("device_public_key_pem")
        val DEVICE_PRIVATE_KEY_ENC = stringPreferencesKey("device_private_key_enc")
        val REQUESTED_ROLE = stringPreferencesKey("requested_role")
        val PAIRING_STATUS = stringPreferencesKey("pairing_status")
        val ENDPOINT_LAN = stringPreferencesKey("endpoint_lan")
        val ENDPOINT_TAILSCALE = stringPreferencesKey("endpoint_tailscale")
        val ENDPOINT_WIREGUARD = stringPreferencesKey("endpoint_wireguard")
        val ENDPOINT_RELAY = stringPreferencesKey("endpoint_relay")
        val LAST_WORKING_ROUTE = stringPreferencesKey("last_working_route")
        val MDNS_SERVICE = stringPreferencesKey("mdns_service")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val NTFY_SERVER_URL = stringPreferencesKey("ntfy_server_url")
        val NTFY_TOPIC = stringPreferencesKey("ntfy_topic")
        val UNIFIED_PUSH_ENDPOINT = stringPreferencesKey("unified_push_endpoint")
        val FCM_OPTIONAL_ENABLED = booleanPreferencesKey("fcm_optional_enabled")
        val LAST_EVENT_SEQ = longPreferencesKey("last_event_seq")
        val CACHED_STATUS_TEXT = stringPreferencesKey("cached_status_text")
        val CACHED_LOCKDOWN_ACTIVE = booleanPreferencesKey("cached_lockdown_active")
    }

    val preferencesFlow: Flow<AppPreferences> = context.novaSwarmDataStore.data.map { prefs ->
        val serverId = prefs[Keys.SERVER_ID]
        val deviceId = prefs[Keys.DEVICE_ID]
        val paired = if (!serverId.isNullOrBlank() && !deviceId.isNullOrBlank()) {
            PairedServerConfig(
                serverId = serverId,
                serverVersion = prefs[Keys.SERVER_VERSION].orEmpty(),
                apiVersion = prefs[Keys.API_VERSION].orEmpty(),
                minAppVersion = prefs[Keys.MIN_APP_VERSION].orEmpty(),
                serverPublicKeyPem = prefs[Keys.SERVER_PUBLIC_KEY_PEM].orEmpty(),
                serverFingerprint = prefs[Keys.SERVER_FINGERPRINT].orEmpty(),
                deviceId = deviceId,
                deviceName = prefs[Keys.DEVICE_NAME].orEmpty(),
                devicePublicKeyPem = prefs[Keys.DEVICE_PUBLIC_KEY_PEM].orEmpty(),
                requestedRole = DeviceRole.fromWire(prefs[Keys.REQUESTED_ROLE]),
                status = DevicePairingStatus.fromWire(prefs[Keys.PAIRING_STATUS]),
                endpoints = PairingEndpoints(
                    lan = prefs[Keys.ENDPOINT_LAN],
                    tailscale = prefs[Keys.ENDPOINT_TAILSCALE],
                    wireguard = prefs[Keys.ENDPOINT_WIREGUARD],
                    relay = prefs[Keys.ENDPOINT_RELAY],
                ),
                lastWorkingRoute = ConnectionRoute.fromWire(prefs[Keys.LAST_WORKING_ROUTE]),
                mdnsService = prefs[Keys.MDNS_SERVICE] ?: "_novaswarm._tcp",
            )
        } else {
            null
        }
        AppPreferences(
            pairedConfig = paired,
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            ntfyServerUrl = prefs[Keys.NTFY_SERVER_URL] ?: "https://ntfy.sh",
            ntfyTopic = prefs[Keys.NTFY_TOPIC].orEmpty(),
            unifiedPushEndpoint = prefs[Keys.UNIFIED_PUSH_ENDPOINT].orEmpty(),
            fcmOptionalEnabled = prefs[Keys.FCM_OPTIONAL_ENABLED] ?: false,
            lastEventSeq = prefs[Keys.LAST_EVENT_SEQ] ?: 0L,
            cachedStatusText = prefs[Keys.CACHED_STATUS_TEXT] ?: "Nincs párosítva",
            cachedLockdownActive = prefs[Keys.CACHED_LOCKDOWN_ACTIVE] ?: false,
        )
    }

    suspend fun getOrCreateDeviceKeyPair(): Pair<ByteArray, String> {
        val prefs = context.novaSwarmDataStore.data.first()
        val encPriv = prefs[Keys.DEVICE_PRIVATE_KEY_ENC]
        val pubPem = prefs[Keys.DEVICE_PUBLIC_KEY_PEM]
        if (!encPriv.isNullOrBlank() && !pubPem.isNullOrBlank()) {
            return runCatching {
                vault.decrypt(encPriv) to pubPem
            }.getOrElse {
                generateAndPersistKeyPair()
            }
        }
        return generateAndPersistKeyPair()
    }

    suspend fun getPrivateKeyBytes(): ByteArray? {
        val prefs = context.novaSwarmDataStore.data.first()
        val encPriv = prefs[Keys.DEVICE_PRIVATE_KEY_ENC] ?: return null
        return runCatching { vault.decrypt(encPriv) }.getOrNull()
    }

    private suspend fun generateAndPersistKeyPair(): Pair<ByteArray, String> {
        val pair = Ed25519Crypto.generateKeyPair()
        val encrypted = vault.encrypt(pair.privateKeyBytes)
        context.novaSwarmDataStore.edit { prefs ->
            prefs[Keys.DEVICE_PRIVATE_KEY_ENC] = encrypted
            prefs[Keys.DEVICE_PUBLIC_KEY_PEM] = pair.publicKeyPem
        }
        return pair.privateKeyBytes to pair.publicKeyPem
    }

    suspend fun savePairedConfig(config: PairedServerConfig) {
        context.novaSwarmDataStore.edit { prefs ->
            prefs[Keys.SERVER_ID] = config.serverId
            prefs[Keys.SERVER_VERSION] = config.serverVersion
            prefs[Keys.API_VERSION] = config.apiVersion
            prefs[Keys.MIN_APP_VERSION] = config.minAppVersion
            prefs[Keys.SERVER_PUBLIC_KEY_PEM] = config.serverPublicKeyPem
            prefs[Keys.SERVER_FINGERPRINT] = config.serverFingerprint
            prefs[Keys.DEVICE_ID] = config.deviceId
            prefs[Keys.DEVICE_NAME] = config.deviceName
            prefs[Keys.DEVICE_PUBLIC_KEY_PEM] = config.devicePublicKeyPem
            prefs[Keys.REQUESTED_ROLE] = config.requestedRole.wireValue
            prefs[Keys.PAIRING_STATUS] = config.status.wireValue
            prefs[Keys.MDNS_SERVICE] = config.mdnsService
            config.endpoints.lan?.let { prefs[Keys.ENDPOINT_LAN] = it } ?: prefs.remove(Keys.ENDPOINT_LAN)
            config.endpoints.tailscale?.let { prefs[Keys.ENDPOINT_TAILSCALE] = it } ?: prefs.remove(Keys.ENDPOINT_TAILSCALE)
            config.endpoints.wireguard?.let { prefs[Keys.ENDPOINT_WIREGUARD] = it } ?: prefs.remove(Keys.ENDPOINT_WIREGUARD)
            config.endpoints.relay?.let { prefs[Keys.ENDPOINT_RELAY] = it } ?: prefs.remove(Keys.ENDPOINT_RELAY)
            config.lastWorkingRoute?.let { prefs[Keys.LAST_WORKING_ROUTE] = it.wireValue }
            prefs[Keys.CACHED_STATUS_TEXT] = config.status.labelHu
        }
    }

    suspend fun updatePairingStatus(status: DevicePairingStatus, role: DeviceRole? = null) {
        context.novaSwarmDataStore.edit { prefs ->
            prefs[Keys.PAIRING_STATUS] = status.wireValue
            if (role != null) prefs[Keys.REQUESTED_ROLE] = role.wireValue
            prefs[Keys.CACHED_STATUS_TEXT] = status.labelHu
        }
    }

    suspend fun updateLastWorkingRoute(route: ConnectionRoute) {
        context.novaSwarmDataStore.edit { prefs ->
            prefs[Keys.LAST_WORKING_ROUTE] = route.wireValue
        }
    }

    suspend fun updateCachedOverview(lockdownActive: Boolean, pendingApprovals: Int) {
        context.novaSwarmDataStore.edit { prefs ->
            prefs[Keys.CACHED_LOCKDOWN_ACTIVE] = lockdownActive
            prefs[Keys.CACHED_STATUS_TEXT] = if (lockdownActive) {
                "LOCKDOWN aktív"
            } else {
                "Aktív • $pendingApprovals jóváhagyás"
            }
        }
    }

    suspend fun updateLastEventSeq(seq: Long) {
        context.novaSwarmDataStore.edit { prefs ->
            prefs[Keys.LAST_EVENT_SEQ] = seq
        }
    }

    suspend fun updateAppLockEnabled(enabled: Boolean) {
        context.novaSwarmDataStore.edit { prefs ->
            prefs[Keys.APP_LOCK_ENABLED] = enabled
        }
    }

    suspend fun updateNotificationSettings(ntfyUrl: String, ntfyTopic: String, fcmOptional: Boolean) {
        context.novaSwarmDataStore.edit { prefs ->
            prefs[Keys.NTFY_SERVER_URL] = ntfyUrl.trim().ifBlank { "https://ntfy.sh" }
            prefs[Keys.NTFY_TOPIC] = ntfyTopic.trim()
            prefs[Keys.FCM_OPTIONAL_ENABLED] = fcmOptional
        }
    }

    suspend fun updateUnifiedPushEndpoint(endpoint: String) {
        context.novaSwarmDataStore.edit { prefs ->
            prefs[Keys.UNIFIED_PUSH_ENDPOINT] = endpoint
        }
    }

    suspend fun unpairAndClear() {
        context.novaSwarmDataStore.edit { prefs ->
            prefs.remove(Keys.SERVER_ID)
            prefs.remove(Keys.SERVER_VERSION)
            prefs.remove(Keys.API_VERSION)
            prefs.remove(Keys.MIN_APP_VERSION)
            prefs.remove(Keys.SERVER_PUBLIC_KEY_PEM)
            prefs.remove(Keys.SERVER_FINGERPRINT)
            prefs.remove(Keys.DEVICE_ID)
            prefs.remove(Keys.REQUESTED_ROLE)
            prefs.remove(Keys.PAIRING_STATUS)
            prefs.remove(Keys.ENDPOINT_LAN)
            prefs.remove(Keys.ENDPOINT_TAILSCALE)
            prefs.remove(Keys.ENDPOINT_WIREGUARD)
            prefs.remove(Keys.ENDPOINT_RELAY)
            prefs.remove(Keys.LAST_WORKING_ROUTE)
            prefs[Keys.LAST_EVENT_SEQ] = 0L
            prefs[Keys.CACHED_LOCKDOWN_ACTIVE] = false
            prefs[Keys.CACHED_STATUS_TEXT] = "Nincs párosítva"
        }
    }
}
