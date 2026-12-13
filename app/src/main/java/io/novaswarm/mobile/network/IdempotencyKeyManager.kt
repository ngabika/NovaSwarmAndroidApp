package io.novaswarm.mobile.network

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Generates and tracks `Idempotency-Key` headers for `POST /api/v1/idempotent-action`
 * so retried requests after network flaps reuse the same key safely.
 */
class IdempotencyKeyManager(
    private val keyGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    private val pendingKeys = ConcurrentHashMap<String, String>()

    fun keyForAction(logicalOperationId: String): String {
        val normalized = logicalOperationId.trim()
        require(normalized.isNotEmpty()) { "A műveletazonosító nem lehet üres." }
        return pendingKeys.computeIfAbsent(normalized) { keyGenerator() }
    }

    fun markCompleted(logicalOperationId: String) {
        pendingKeys.remove(logicalOperationId.trim())
    }

    fun hasPending(logicalOperationId: String): Boolean =
        pendingKeys.containsKey(logicalOperationId.trim())

    fun clearAll() {
        pendingKeys.clear()
    }

    fun createOneShotKey(): String = keyGenerator()
}
