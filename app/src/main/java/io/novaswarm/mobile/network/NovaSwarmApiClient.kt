package io.novaswarm.mobile.network

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import io.novaswarm.mobile.crypto.Ed25519Crypto
import io.novaswarm.mobile.model.ApprovalsResponse
import io.novaswarm.mobile.model.ConnectionRoute
import io.novaswarm.mobile.model.DiscoveryManifest
import io.novaswarm.mobile.model.EmergencyStopRequest
import io.novaswarm.mobile.model.EmergencyStopResponse
import io.novaswarm.mobile.model.EmergencyUnlockRequest
import io.novaswarm.mobile.model.IdempotentActionRequest
import io.novaswarm.mobile.model.IdempotentActionResponse
import io.novaswarm.mobile.model.MetaResponse
import io.novaswarm.mobile.model.OverviewResponse
import io.novaswarm.mobile.model.PairCompleteRequest
import io.novaswarm.mobile.model.PairCompleteResponse
import io.novaswarm.mobile.model.StepUpChallengeRequest
import io.novaswarm.mobile.model.StepUpChallengeResponse
import io.novaswarm.mobile.model.SwarmEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.time.Instant
import java.util.concurrent.TimeUnit

data class SignedRequestContext(
    val baseUrl: String,
    val route: ConnectionRoute,
    val deviceId: String,
    val privateKeyBytes: ByteArray,
)

class NovaSwarmApiException(
    val code: Int,
    override val message: String,
) : IOException(message)

/**
 * Exact HTTP + SSE client for the NovaSwarm server mobile API.
 * Every protected `/api/v1/` request carries:
 * - x-ns-device-id
 * - x-ns-timestamp
 * - x-ns-nonce
 * - x-ns-route
 * - x-ns-signature (Ed25519 over canonical string)
 */
class NovaSwarmApiClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build(),
    private val sseClient: OkHttpClient = httpClient.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build(),
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build(),
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun fetchDiscovery(baseUrl: String): Result<DiscoveryManifest> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${baseUrl.trimEnd('/')}/.well-known/novaswarm.json"
            val request = Request.Builder().url(url).get().build()
            executeJson(request, DiscoveryManifest::class.java)
        }
    }

    suspend fun fetchMeta(baseUrl: String): Result<MetaResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${baseUrl.trimEnd('/')}/api/v1/meta"
            val request = Request.Builder().url(url).get().build()
            executeJson(request, MetaResponse::class.java)
        }
    }

    suspend fun completePairing(
        baseUrl: String,
        body: PairCompleteRequest,
    ): Result<PairCompleteResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val json = moshi.adapter(PairCompleteRequest::class.java).toJson(body)
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/v1/pair/complete")
                .post(json.toRequestBody(jsonMediaType))
                .build()
            executeJson(request, PairCompleteResponse::class.java)
        }
    }

    suspend fun fetchOverview(ctx: SignedRequestContext): Result<OverviewResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val request = buildSignedRequest(ctx, "GET", "/api/v1/overview", "")
            executeJson(request, OverviewResponse::class.java)
        }
    }

    suspend fun fetchApprovals(ctx: SignedRequestContext): Result<ApprovalsResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val request = buildSignedRequest(ctx, "GET", "/api/v1/approvals", "")
            executeJson(request, ApprovalsResponse::class.java)
        }
    }

    suspend fun triggerEmergencyStop(
        ctx: SignedRequestContext,
        reason: String = "Mobil alkalmazás vészleállítás",
    ): Result<EmergencyStopResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val json = moshi.adapter(EmergencyStopRequest::class.java).toJson(EmergencyStopRequest(reason))
            val request = buildSignedRequest(ctx, "POST", "/api/v1/emergency-stop", json)
            executeJson(request, EmergencyStopResponse::class.java)
        }
    }

    suspend fun requestStepUpChallenge(
        ctx: SignedRequestContext,
        scope: String = "unlock_lockdown",
    ): Result<StepUpChallengeResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val json = moshi.adapter(StepUpChallengeRequest::class.java).toJson(StepUpChallengeRequest(scope))
            val request = buildSignedRequest(ctx, "POST", "/api/v1/step-up/challenge", json)
            executeJson(request, StepUpChallengeResponse::class.java)
        }
    }

    suspend fun submitEmergencyUnlock(
        ctx: SignedRequestContext,
        challengeId: String,
        signatureBase64: String,
    ): Result<EmergencyStopResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val json = moshi.adapter(EmergencyUnlockRequest::class.java).toJson(
                EmergencyUnlockRequest(challengeId = challengeId, signatureBase64 = signatureBase64),
            )
            val request = buildSignedRequest(ctx, "POST", "/api/v1/emergency-unlock", json)
            executeJson(request, EmergencyStopResponse::class.java)
        }
    }

    suspend fun executeIdempotentAction(
        ctx: SignedRequestContext,
        idempotencyKey: String,
        action: String,
        payload: Map<String, String> = emptyMap(),
    ): Result<IdempotentActionResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val json = moshi.adapter(IdempotentActionRequest::class.java).toJson(
                IdempotentActionRequest(action = action, payload = payload),
            )
            val request = buildSignedRequest(
                ctx = ctx,
                method = "POST",
                path = "/api/v1/idempotent-action",
                bodyUtf8 = json,
                extraHeaders = mapOf("Idempotency-Key" to idempotencyKey),
            )
            executeJson(request, IdempotentActionResponse::class.java)
        }
    }

    suspend fun submitApprovalDecision(
        ctx: SignedRequestContext,
        approvalId: String,
        approve: Boolean,
        idempotencyKey: String,
    ): Result<IdempotentActionResponse> = executeIdempotentAction(
        ctx = ctx,
        idempotencyKey = idempotencyKey,
        action = if (approve) "approval.approve" else "approval.reject",
        payload = mapOf("approvalId" to approvalId),
    )

    /**
     * Resumable Server-Sent Events stream (`GET /api/v1/events`) sending both
     * `Last-Event-ID` header and `?since=<seq>` query parameter on reconnect.
     */
    fun streamEvents(
        ctx: SignedRequestContext,
        sinceSeq: Long,
    ): Flow<SwarmEvent> = flow {
        val pathForSigning = "/api/v1/events"
        val pathWithQuery = if (sinceSeq > 0L) "$pathForSigning?since=$sinceSeq" else pathForSigning
        val extra = if (sinceSeq > 0L) mapOf("Last-Event-ID" to sinceSeq.toString()) else emptyMap()
        val request = buildSignedRequest(
            ctx = ctx,
            method = "GET",
            path = pathWithQuery,
            bodyUtf8 = "",
            extraHeaders = extra + ("Accept" to "text/event-stream"),
        )
        sseClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw NovaSwarmApiException(response.code, "SSE hiba: HTTP ${response.code}")
            }
            val body = response.body ?: return@use
            BufferedReader(InputStreamReader(body.byteStream())).use { reader ->
                var currentId = sinceSeq
                var currentEvent = "message"
                val dataBuffer = StringBuilder()

                while (currentCoroutineContext().isActive) {
                    val line = reader.readLine() ?: break
                    when {
                        line.startsWith("id:") -> {
                            currentId = line.removePrefix("id:").trim().toLongOrNull() ?: currentId
                        }
                        line.startsWith("event:") -> {
                            currentEvent = line.removePrefix("event:").trim().ifBlank { "message" }
                        }
                        line.startsWith("data:") -> {
                            if (dataBuffer.isNotEmpty()) dataBuffer.append('\n')
                            dataBuffer.append(line.removePrefix("data:").trim())
                        }
                        line.isEmpty() -> {
                            if (dataBuffer.isNotEmpty()) {
                                val text = dataBuffer.toString()
                                emit(
                                    SwarmEvent(
                                        seq = currentId,
                                        eventType = currentEvent,
                                        message = text,
                                        timestamp = Instant.now().toString(),
                                        severity = when {
                                            currentEvent.contains("lockdown", ignoreCase = true) -> "critical"
                                            currentEvent.contains("approval", ignoreCase = true) -> "warning"
                                            else -> "info"
                                        },
                                    ),
                                )
                                dataBuffer.clear()
                                currentEvent = "message"
                            }
                        }
                    }
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    fun buildSignedRequest(
        ctx: SignedRequestContext,
        method: String,
        path: String,
        bodyUtf8: String,
        extraHeaders: Map<String, String> = emptyMap(),
        timestampMs: String = System.currentTimeMillis().toString(),
        nonce: String = Ed25519Crypto.generateNonce(),
    ): Request {
        val upperMethod = method.trim().uppercase()
        val normalizedPath = if (path.startsWith("/")) path else "/$path"
        val signature = Ed25519Crypto.signCanonicalRequest(
            privateKeyBytes = ctx.privateKeyBytes,
            method = upperMethod,
            pathWithOptionalQuery = normalizedPath,
            timestampMs = timestampMs,
            nonce = nonce,
            bodyUtf8 = bodyUtf8,
        )

        val builder = Request.Builder()
            .url("${ctx.baseUrl.trimEnd('/')}$normalizedPath")
            .header("x-ns-device-id", ctx.deviceId)
            .header("x-ns-timestamp", timestampMs)
            .header("x-ns-nonce", nonce)
            .header("x-ns-route", ctx.route.wireValue)
            .header("x-ns-signature", signature)

        extraHeaders.forEach { (k, v) -> builder.header(k, v) }

        when (upperMethod) {
            "GET" -> builder.get()
            "HEAD" -> builder.head()
            else -> builder.method(upperMethod, bodyUtf8.toRequestBody(jsonMediaType))
        }
        return builder.build()
    }

    private fun <T> executeJson(request: Request, clazz: Class<T>): T {
        httpClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val msg = raw.take(240).ifBlank { "HTTP ${response.code}" }
                throw NovaSwarmApiException(response.code, msg)
            }
            val adapter = moshi.adapter(clazz)
            return adapter.fromJson(raw)
                ?: throw NovaSwarmApiException(response.code, "Üres vagy érvénytelen válasz a szervertől.")
        }
    }
}
