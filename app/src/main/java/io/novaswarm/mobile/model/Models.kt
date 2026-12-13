package io.novaswarm.mobile.model

import com.squareup.moshi.JsonClass

enum class DeviceRole(val wireValue: String, val labelHu: String, val rank: Int) {
    FULL("full", "Teljes (full)", 4),
    OPERATOR("operator", "Operátor (operator)", 3),
    APPROVER("approver", "Jóváhagyó (approver)", 2),
    VIEWER("viewer", "Megfigyelő (viewer)", 1);

    fun satisfies(required: DeviceRole): Boolean = this.rank >= required.rank

    companion object {
        fun fromWire(value: String?): DeviceRole =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: VIEWER
    }
}

enum class ConnectionRoute(val wireValue: String, val labelHu: String, val priority: Int) {
    LAN("lan", "LAN (mDNS)", 1),
    TAILSCALE("tailscale", "Tailscale VPN", 2),
    WIREGUARD("wireguard", "WireGuard (/32)", 3),
    RELAY("relay", "E2E Relé", 4);

    companion object {
        fun fromWire(value: String?): ConnectionRoute? =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) }

        val ordered: List<ConnectionRoute> = entries.sortedBy { it.priority }
    }
}

enum class DevicePairingStatus(val wireValue: String, val labelHu: String) {
    UNPAIRED("unpaired", "Nincs párosítva"),
    PENDING("pending", "Jóváhagyásra vár"),
    ACTIVE("active", "Aktív"),
    REVOKED("revoked", "Visszavonva");

    companion object {
        fun fromWire(value: String?): DevicePairingStatus =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: UNPAIRED
    }
}

@JsonClass(generateAdapter = true)
data class DiscoveryManifest(
    val serverId: String,
    val serverVersion: String,
    val apiVersion: String,
    val minAppVersion: String,
    val capabilities: List<String> = emptyList(),
    val pairingWindowOpen: Boolean = false,
    val mdnsService: String = "_novaswarm._tcp",
    val fingerprint: String = "",
)

@JsonClass(generateAdapter = true)
data class PairingEndpoints(
    val lan: String? = null,
    val tailscale: String? = null,
    val wireguard: String? = null,
    val relay: String? = null,
) {
    fun urlFor(route: ConnectionRoute): String? = when (route) {
        ConnectionRoute.LAN -> lan
        ConnectionRoute.TAILSCALE -> tailscale
        ConnectionRoute.WIREGUARD -> wireguard
        ConnectionRoute.RELAY -> relay
    }?.trim()?.takeIf { it.isNotEmpty() }?.trimEnd('/')

    fun availableRoutes(): List<Pair<ConnectionRoute, String>> =
        ConnectionRoute.ordered.mapNotNull { route ->
            urlFor(route)?.let { route to it }
        }
}

@JsonClass(generateAdapter = true)
data class PairingQrPayload(
    val schema: String,
    val serverId: String,
    val serverVersion: String,
    val apiVersion: String,
    val minAppVersion: String,
    val serverPublicKeyPem: String,
    val serverFingerprint: String,
    val pairingToken: String,
    val expiresAt: String,
    val mdnsService: String = "_novaswarm._tcp",
    val endpoints: PairingEndpoints,
)

@JsonClass(generateAdapter = true)
data class PairCompleteRequest(
    val pairingToken: String,
    val deviceName: String,
    val devicePublicKeyPem: String,
    val platform: String = "android",
    val requestedRole: String,
)

@JsonClass(generateAdapter = true)
data class PairCompleteResponse(
    val deviceId: String? = null,
    val status: String? = null,
    val role: String? = null,
    val message: String? = null,
)

@JsonClass(generateAdapter = true)
data class OverviewResponse(
    val lockdownActive: Boolean = false,
    val pendingApprovals: Int = 0,
    val agentsCount: Int = 0,
    val missionsCount: Int = 0,
    val deviceStatus: String? = null,
    val role: String? = null,
    val serverVersion: String? = null,
    val minAppVersion: String? = null,
)

@JsonClass(generateAdapter = true)
data class ApprovalItem(
    val id: String,
    val title: String = "Jóváhagyási kérés",
    val summary: String = "",
    val agentName: String? = null,
    val riskLevel: String = "medium",
    val createdAt: String? = null,
    val scope: String? = null,
)

@JsonClass(generateAdapter = true)
data class ApprovalsResponse(
    val approvals: List<ApprovalItem> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class EmergencyStopRequest(
    val reason: String = "Mobil alkalmazás vészleállítás",
)

@JsonClass(generateAdapter = true)
data class EmergencyStopResponse(
    val ok: Boolean = true,
    val lockdownActive: Boolean = true,
    val message: String? = null,
)

@JsonClass(generateAdapter = true)
data class StepUpChallengeRequest(
    val scope: String = "unlock_lockdown",
)

@JsonClass(generateAdapter = true)
data class StepUpChallenge(
    val id: String,
    val scope: String,
    val nonce: String,
    val expiresAt: String,
)

@JsonClass(generateAdapter = true)
data class StepUpChallengeResponse(
    val challenge: StepUpChallenge,
)

@JsonClass(generateAdapter = true)
data class EmergencyUnlockRequest(
    val challengeId: String,
    val signatureBase64: String,
)

@JsonClass(generateAdapter = true)
data class IdempotentActionRequest(
    val action: String,
    val payload: Map<String, String> = emptyMap(),
)

@JsonClass(generateAdapter = true)
data class IdempotentActionResponse(
    val ok: Boolean = true,
    val idempotencyKey: String? = null,
    val result: String? = null,
    val deduplicated: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class MetaResponse(
    val serverId: String? = null,
    val serverVersion: String? = null,
    val apiVersion: String? = null,
    val minAppVersion: String? = null,
    val capabilities: List<String> = emptyList(),
)

data class SwarmEvent(
    val seq: Long,
    val eventType: String,
    val message: String,
    val timestamp: String,
    val severity: String = "info",
)

data class PairedServerConfig(
    val serverId: String,
    val serverVersion: String,
    val apiVersion: String,
    val minAppVersion: String,
    val serverPublicKeyPem: String,
    val serverFingerprint: String,
    val deviceId: String,
    val deviceName: String,
    val devicePublicKeyPem: String,
    val requestedRole: DeviceRole,
    val status: DevicePairingStatus,
    val endpoints: PairingEndpoints,
    val lastWorkingRoute: ConnectionRoute? = null,
    val mdnsService: String = "_novaswarm._tcp",
)

object VersionComparator {
    fun parse(version: String): List<Int> =
        version.trim()
            .substringBefore('-')
            .substringBefore('+')
            .split('.')
            .map { it.trim().toIntOrNull() ?: 0 }

    fun compare(a: String, b: String): Int {
        val pa = parse(a)
        val pb = parse(b)
        val maxLen = maxOf(pa.size, pb.size)
        for (i in 0 until maxLen) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    fun isCompatible(appVersion: String, minAppVersion: String): Boolean =
        compare(appVersion, minAppVersion) >= 0
}
