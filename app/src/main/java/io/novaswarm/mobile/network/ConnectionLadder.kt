package io.novaswarm.mobile.network

import io.novaswarm.mobile.model.ConnectionRoute
import io.novaswarm.mobile.model.PairingEndpoints
import kotlin.math.min
import kotlin.math.pow

data class RouteCandidate(
    val route: ConnectionRoute,
    val baseUrl: String,
    val isCachedLastWorking: Boolean = false,
)

/**
 * Pure-Kotlin connection ladder engine implementing the required route priority:
 * 1) LAN (mDNS _novaswarm._tcp) -> 2) Tailscale -> 3) WireGuard (/32) -> 4) E2E Relay.
 * Supports last-working-route promotion and capped exponential backoff (max 30 seconds).
 */
class ConnectionLadder(
    private val baseBackoffMs: Long = 1_000L,
    private val maxBackoffMs: Long = 30_000L,
) {
    fun orderedCandidates(
        endpoints: PairingEndpoints,
        lastWorkingRoute: ConnectionRoute? = null,
        discoveredLanUrl: String? = null,
    ): List<RouteCandidate> {
        val raw = mutableListOf<Pair<ConnectionRoute, String>>()

        // Prefer live mDNS LAN discovery if available
        val lanUrl = discoveredLanUrl?.trim()?.takeIf { it.isNotEmpty() }?.trimEnd('/')
            ?: endpoints.urlFor(ConnectionRoute.LAN)
        if (lanUrl != null) raw += ConnectionRoute.LAN to lanUrl

        endpoints.urlFor(ConnectionRoute.TAILSCALE)?.let { raw += ConnectionRoute.TAILSCALE to it }
        endpoints.urlFor(ConnectionRoute.WIREGUARD)?.let { raw += ConnectionRoute.WIREGUARD to it }
        endpoints.urlFor(ConnectionRoute.RELAY)?.let { raw += ConnectionRoute.RELAY to it }

        val sortedByPriority = raw.sortedBy { it.first.priority }
        if (lastWorkingRoute == null) {
            return sortedByPriority.map { RouteCandidate(it.first, it.second, false) }
        }

        val cached = sortedByPriority.firstOrNull { it.first == lastWorkingRoute }
        val others = sortedByPriority.filterNot { it.first == lastWorkingRoute }
        return buildList {
            if (cached != null) {
                add(RouteCandidate(cached.first, cached.second, isCachedLastWorking = true))
            }
            others.forEach { add(RouteCandidate(it.first, it.second, isCachedLastWorking = false)) }
        }
    }

    /** Computes exponential backoff in milliseconds for attempt >= 0, capped at [maxBackoffMs] (30s). */
    fun nextBackoffMs(attempt: Int): Long {
        if (attempt <= 0) return baseBackoffMs
        val exponent = min(attempt, 10)
        val raw = (baseBackoffMs * 2.0.pow(exponent.toDouble())).toLong()
        return min(raw, maxBackoffMs)
    }

    /**
     * Probes candidates sequentially using [probe] and returns the first healthy route.
     */
    suspend fun selectBestRoute(
        endpoints: PairingEndpoints,
        lastWorkingRoute: ConnectionRoute? = null,
        discoveredLanUrl: String? = null,
        probe: suspend (RouteCandidate) -> Boolean,
    ): RouteCandidate? {
        val candidates = orderedCandidates(endpoints, lastWorkingRoute, discoveredLanUrl)
        for (candidate in candidates) {
            if (probe(candidate)) {
                return candidate
            }
        }
        return null
    }
}
