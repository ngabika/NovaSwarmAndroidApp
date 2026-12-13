package io.novaswarm.mobile.pairing

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import io.novaswarm.mobile.model.ConnectionRoute
import io.novaswarm.mobile.model.PairingQrPayload
import java.net.URI
import java.time.Instant

sealed class PairingParseResult {
    data class Success(val payload: PairingQrPayload) : PairingParseResult()
    data class Error(val message: String) : PairingParseResult()
}

/**
 * Strict parser and validator for `novaswarm-pair-v1` QR JSON payloads.
 * Refuses insecure cleartext endpoints outside LAN/VPN private targets.
 */
object PairingQrParser {
    const val SUPPORTED_SCHEMA = "novaswarm-pair-v1"

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val adapter = moshi.adapter(PairingQrPayload::class.java)

    fun parse(rawJson: String, nowEpochMs: Long = System.currentTimeMillis()): PairingParseResult {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return PairingParseResult.Error("A QR-kód tartalma üres.")
        }

        val payload = try {
            adapter.fromJson(trimmed)
        } catch (_: Exception) {
            return PairingParseResult.Error("Érvénytelen JSON formátum a QR-kódban.")
        } ?: return PairingParseResult.Error("A QR-csomag nem dolgozható fel.")

        if (payload.schema != SUPPORTED_SCHEMA) {
            return PairingParseResult.Error(
                "Nem támogatott QR-séma: '${payload.schema}'. Várt: '$SUPPORTED_SCHEMA'.",
            )
        }
        if (payload.serverId.isBlank()) {
            return PairingParseResult.Error("Hiányzó szerverazonosító (serverId).")
        }
        if (payload.pairingToken.isBlank()) {
            return PairingParseResult.Error("Hiányzó párosítási token (pairingToken).")
        }
        if (payload.serverFingerprint.isBlank()) {
            return PairingParseResult.Error("Hiányzó szerver-ujjlenyomat (serverFingerprint).")
        }
        if (!payload.serverPublicKeyPem.contains("BEGIN PUBLIC KEY") ||
            !payload.serverPublicKeyPem.contains("END PUBLIC KEY")
        ) {
            return PairingParseResult.Error("Érvénytelen szerver nyilvános kulcs (PEM).")
        }

        val expiresMs = try {
            Instant.parse(payload.expiresAt.trim()).toEpochMilli()
        } catch (_: Exception) {
            return PairingParseResult.Error("Érvénytelen lejárati időbélyeg (expiresAt).")
        }
        if (expiresMs <= nowEpochMs) {
            return PairingParseResult.Error("A párosítási QR-kód lejárt. Generálj újat a webes felületen.")
        }

        val available = payload.endpoints.availableRoutes()
        if (available.isEmpty()) {
            return PairingParseResult.Error("A QR-csomag nem tartalmaz elérhető végpontot.")
        }

        for ((route, url) in available) {
            if (!isEndpointSchemeAllowed(route, url)) {
                return PairingParseResult.Error(
                    "Nem biztonságos végpont (${route.labelHu}): $url. Külső forgalomhoz TLS (https/wss) kötelező.",
                )
            }
        }

        return PairingParseResult.Success(payload)
    }

    fun isEndpointSchemeAllowed(route: ConnectionRoute, url: String): Boolean {
        val uri = try {
            URI(url)
        } catch (_: Exception) {
            return false
        }
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false

        if (route == ConnectionRoute.RELAY) {
            return scheme == "wss" || scheme == "https"
        }

        if (scheme == "https") return true
        if (scheme == "http") {
            return isPrivateOrVpnHost(host)
        }
        return false
    }

    fun isPrivateOrVpnHost(host: String): Boolean {
        val normalized = host.trim().lowercase()
        if (normalized == "localhost" || normalized == "127.0.0.1" || normalized == "10.66.0.1" || normalized == "10.0.2.2") {
            return true
        }
        if (normalized.endsWith(".local") || normalized.endsWith(".ts.net")) {
            return true
        }
        val octets = normalized.split('.').mapNotNull { it.toIntOrNull() }
        if (octets.size == 4 && octets.all { it in 0..255 }) {
            val (a, b) = octets[0] to octets[1]
            if (a == 10) return true
            if (a == 172 && b in 16..31) return true
            if (a == 192 && b == 168) return true
            if (a == 100 && b in 64..127) return true // Tailscale CGNAT 100.64.0.0/10
        }
        return false
    }
}
