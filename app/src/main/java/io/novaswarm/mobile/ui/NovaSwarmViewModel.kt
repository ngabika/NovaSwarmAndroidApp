package io.novaswarm.mobile.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import io.novaswarm.mobile.crypto.Ed25519Crypto
import io.novaswarm.mobile.data.AppPreferences
import io.novaswarm.mobile.data.NovaSwarmStore
import io.novaswarm.mobile.model.ApprovalItem
import io.novaswarm.mobile.model.ConnectionRoute
import io.novaswarm.mobile.model.DevicePairingStatus
import io.novaswarm.mobile.model.DeviceRole
import io.novaswarm.mobile.model.OverviewResponse
import io.novaswarm.mobile.model.PairCompleteRequest
import io.novaswarm.mobile.model.PairedServerConfig
import io.novaswarm.mobile.model.PairingQrPayload
import io.novaswarm.mobile.model.StepUpChallenge
import io.novaswarm.mobile.model.SwarmEvent
import io.novaswarm.mobile.model.VersionComparator
import io.novaswarm.mobile.network.ConnectionLadder
import io.novaswarm.mobile.network.IdempotencyKeyManager
import io.novaswarm.mobile.network.MdnsDiscovery
import io.novaswarm.mobile.network.NovaSwarmApiClient
import io.novaswarm.mobile.network.RouteCandidate
import io.novaswarm.mobile.network.SignedRequestContext
import io.novaswarm.mobile.pairing.PairingParseResult
import io.novaswarm.mobile.pairing.PairingQrParser
import io.novaswarm.mobile.system.NovaSwarmNotifier
import io.novaswarm.mobile.system.NovaSwarmWidgetProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class ConnectionState(val labelHu: String) {
    DISCONNECTED("Nincs kapcsolat"),
    CONNECTING("Csatlakozás…"),
    CONNECTED("Kapcsolódva"),
    OFFLINE_BACKOFF("Újrapróbálás…"),
}

data class MainUiState(
    val prefs: AppPreferences = AppPreferences(),
    val isLockedByBiometric: Boolean = false,
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val activeRoute: RouteCandidate? = null,
    val discoveredLanUrl: String? = null,
    val updateRequiredVersion: String? = null,
    val overview: OverviewResponse = OverviewResponse(),
    val approvals: List<ApprovalItem> = emptyList(),
    val events: List<SwarmEvent> = emptyList(),
    val sseConnected: Boolean = false,
    val isBusy: Boolean = false,
    val bannerMessage: String? = null,
    val errorMessage: String? = null,
    val pendingQrPayload: PairingQrPayload? = null,
    val pendingSharedText: String? = null,
    val pendingStepUpChallenge: StepUpChallenge? = null,
    val networkLabel: String = "Ismeretlen hálózat",
    val backoffSeconds: Int = 0,
) {
    val isPaired: Boolean get() = prefs.pairedConfig != null
    val isActiveDevice: Boolean get() = prefs.pairedConfig?.status == DevicePairingStatus.ACTIVE
    val activeBaseUrl: String? get() = activeRoute?.baseUrl
        ?: prefs.pairedConfig?.endpoints?.availableRoutes()?.firstOrNull()?.second
}

class NovaSwarmViewModel(application: Application) : AndroidViewModel(application) {
    private val store = NovaSwarmStore(application)
    private val apiClient = NovaSwarmApiClient()
    private val connectionLadder = ConnectionLadder()
    private val idempotencyManager = IdempotencyKeyManager()
    private val mdnsDiscovery = MdnsDiscovery(application)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var heartbeatJob: Job? = null
    private var sseJob: Job? = null
    private var mdnsJob: Job? = null
    private var initialLockEvaluated = false

    private val connectivityManager =
        application.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            updateNetworkLabel()
            if (_uiState.value.isPaired) {
                reconnectNow()
            }
        }

        override fun onLost(network: Network) {
            updateNetworkLabel()
            _uiState.update { it.copy(connectionState = ConnectionState.OFFLINE_BACKOFF) }
        }
    }

    init {
        NovaSwarmNotifier.ensureChannels(application)
        updateNetworkLabel()
        registerNetworkCallback()
        startMdnsDiscovery()

        viewModelScope.launch {
            store.preferencesFlow.collect { prefs ->
                val lockOnStart = !initialLockEvaluated && prefs.appLockEnabled
                initialLockEvaluated = true
                _uiState.update { current ->
                    current.copy(
                        prefs = prefs,
                        isLockedByBiometric = if (lockOnStart) true else current.isLockedByBiometric,
                    )
                }
                if (prefs.pairedConfig != null && heartbeatJob == null) {
                    startConnectionLoops()
                } else if (prefs.pairedConfig == null) {
                    stopConnectionLoops()
                }
            }
        }
    }

    private fun registerNetworkCallback() {
        runCatching {
            connectivityManager?.registerDefaultNetworkCallback(networkCallback)
        }
    }

    private fun updateNetworkLabel() {
        val cm = connectivityManager ?: return
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val label = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN alagút"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobilnet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Online"
        }
        _uiState.update { it.copy(networkLabel = label) }
    }

    private fun startMdnsDiscovery() {
        mdnsJob?.cancel()
        mdnsJob = viewModelScope.launch {
            mdnsDiscovery.discover("_novaswarm._tcp")
                .catch { /* Ignore NSD errors on restricted devices */ }
                .collect { service ->
                    _uiState.update { it.copy(discoveredLanUrl = service.baseUrl) }
                }
        }
    }

    fun setAppUnlocked() {
        _uiState.update { it.copy(isLockedByBiometric = false) }
    }

    fun setSharedText(text: String?) {
        if (!text.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    pendingSharedText = text.trim(),
                    bannerMessage = "Megosztott szöveg készen áll a küldésre.",
                )
            }
        }
    }

    fun clearSharedText() {
        _uiState.update { it.copy(pendingSharedText = null) }
    }

    fun sendSharedTextToServer() {
        val text = _uiState.value.pendingSharedText ?: return
        viewModelScope.launch {
            val ctx = buildSignedContext() ?: run {
                _uiState.update { it.copy(errorMessage = "Nincs aktív kapcsolat a küldéshez.") }
                return@launch
            }
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val key = idempotencyManager.keyForAction("share:${text.hashCode()}")
            val result = apiClient.executeIdempotentAction(
                ctx = ctx,
                idempotencyKey = key,
                action = "inbox.share",
                payload = mapOf("content" to text),
            )
            result.fold(
                onSuccess = {
                    idempotencyManager.markCompleted("share:${text.hashCode()}")
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            pendingSharedText = null,
                            bannerMessage = "Sikeresen megosztva a NovaSwarm szerverrel.",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = "Megosztás sikertelen: ${err.message}")
                    }
                },
            )
        }
    }

    fun parseQrJson(rawJson: String) {
        when (val parsed = PairingQrParser.parse(rawJson)) {
            is PairingParseResult.Success -> {
                val payload = parsed.payload
                val incompatible = if (!VersionComparator.isCompatible(
                        BuildConfig.VERSION_NAME,
                        payload.minAppVersion,
                    )
                ) {
                    payload.minAppVersion
                } else {
                    null
                }
                _uiState.update {
                    it.copy(
                        pendingQrPayload = payload,
                        updateRequiredVersion = incompatible,
                        errorMessage = if (incompatible != null) {
                            "Frissítés szükséges: a szerver legalább $incompatible verziót vár."
                        } else {
                            null
                        },
                    )
                }
            }
            is PairingParseResult.Error -> {
                _uiState.update { it.copy(errorMessage = parsed.message, pendingQrPayload = null) }
            }
        }
    }

    fun dismissPendingQr() {
        _uiState.update { it.copy(pendingQrPayload = null, errorMessage = null) }
    }

    fun completePairing(deviceName: String, requestedRole: DeviceRole) {
        val qr = _uiState.value.pendingQrPayload ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, bannerMessage = null) }
            val (_, publicKeyPem) = store.getOrCreateDeviceKeyPair()
            val candidate = connectionLadder.selectBestRoute(
                endpoints = qr.endpoints,
                discoveredLanUrl = _uiState.value.discoveredLanUrl,
            ) { routeCandidate ->
                apiClient.fetchDiscovery(routeCandidate.baseUrl).isSuccess ||
                    apiClient.fetchMeta(routeCandidate.baseUrl).isSuccess
            } ?: connectionLadder.orderedCandidates(qr.endpoints).firstOrNull()

            if (candidate == null) {
                _uiState.update {
                    it.copy(isBusy = false, errorMessage = "Nem található elérhető szervervégpont.")
                }
                return@launch
            }

            // Optional discovery compatibility check before completing pairing
            apiClient.fetchDiscovery(candidate.baseUrl).onSuccess { manifest ->
                if (!VersionComparator.isCompatible(BuildConfig.VERSION_NAME, manifest.minAppVersion)) {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            updateRequiredVersion = manifest.minAppVersion,
                            errorMessage = "Frissítsd az alkalmazást legalább ${manifest.minAppVersion} verzióra.",
                        )
                    }
                    return@launch
                }
            }

            val req = PairCompleteRequest(
                pairingToken = qr.pairingToken,
                deviceName = deviceName.trim().ifBlank { "${Build.MANUFACTURER} ${Build.MODEL}" },
                devicePublicKeyPem = publicKeyPem,
                platform = "android",
                requestedRole = requestedRole.wireValue,
            )
            val result = apiClient.completePairing(candidate.baseUrl, req)
            result.fold(
                onSuccess = { resp ->
                    val status = DevicePairingStatus.fromWire(resp.status ?: "pending")
                    val config = PairedServerConfig(
                        serverId = qr.serverId,
                        serverVersion = qr.serverVersion,
                        apiVersion = qr.apiVersion,
                        minAppVersion = qr.minAppVersion,
                        serverPublicKeyPem = qr.serverPublicKeyPem,
                        serverFingerprint = qr.serverFingerprint,
                        deviceId = resp.deviceId?.takeIf { it.isNotBlank() } ?: "dev-${qr.serverId.take(8)}",
                        deviceName = req.deviceName,
                        devicePublicKeyPem = publicKeyPem,
                        requestedRole = DeviceRole.fromWire(resp.role ?: requestedRole.wireValue),
                        status = status,
                        endpoints = qr.endpoints,
                        lastWorkingRoute = candidate.route,
                        mdnsService = qr.mdnsService,
                    )
                    store.savePairedConfig(config)
                    NovaSwarmWidgetProvider.refreshAll(getApplication())
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            pendingQrPayload = null,
                            activeRoute = candidate,
                            connectionState = ConnectionState.CONNECTED,
                            bannerMessage = if (status == DevicePairingStatus.PENDING) {
                                "Párosítás elküldve. Hagyd jóvá az eszközt a NovaSwarm webes felületén!"
                            } else {
                                "Eszköz sikeresen párosítva és aktív."
                            },
                        )
                    }
                    startConnectionLoops()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = "Párosítás sikertelen: ${err.message}",
                        )
                    }
                },
            )
        }
    }

    fun reconnectNow() {
        stopConnectionLoops()
        startConnectionLoops()
    }

    private fun startConnectionLoops() {
        if (heartbeatJob?.isActive == true) return
        heartbeatJob = viewModelScope.launch {
            var attempt = 0
            while (isActive) {
                val paired = _uiState.value.prefs.pairedConfig ?: break
                _uiState.update { it.copy(connectionState = ConnectionState.CONNECTING) }
                val best = connectionLadder.selectBestRoute(
                    endpoints = paired.endpoints,
                    lastWorkingRoute = paired.lastWorkingRoute,
                    discoveredLanUrl = _uiState.value.discoveredLanUrl,
                ) { candidate ->
                    apiClient.fetchDiscovery(candidate.baseUrl).onSuccess { manifest ->
                        val minVer = manifest.minAppVersion
                        if (!VersionComparator.isCompatible(BuildConfig.VERSION_NAME, minVer)) {
                            _uiState.update { it.copy(updateRequiredVersion = minVer) }
                        } else {
                            _uiState.update { it.copy(updateRequiredVersion = null) }
                        }
                    }.isSuccess
                }

                if (best != null) {
                    attempt = 0
                    _uiState.update {
                        it.copy(
                            activeRoute = best,
                            connectionState = ConnectionState.CONNECTED,
                            backoffSeconds = 0,
                        )
                    }
                    if (paired.lastWorkingRoute != best.route) {
                        store.updateLastWorkingRoute(best.route)
                    }
                    refreshDataInternal(best)
                    ensureSseStreamRunning(best)
                    delay(15_000L)
                } else {
                    val waitMs = connectionLadder.nextBackoffMs(attempt++)
                    _uiState.update {
                        it.copy(
                            connectionState = ConnectionState.OFFLINE_BACKOFF,
                            backoffSeconds = (waitMs / 1000L).toInt(),
                            sseConnected = false,
                        )
                    }
                    delay(waitMs)
                }
            }
        }
    }

    private fun stopConnectionLoops() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        sseJob?.cancel()
        sseJob = null
    }

    private fun ensureSseStreamRunning(route: RouteCandidate) {
        if (sseJob?.isActive == true) return
        sseJob = viewModelScope.launch {
            var attempt = 0
            while (isActive) {
                val ctx = buildSignedContext(route) ?: break
                val since = _uiState.value.prefs.lastEventSeq
                try {
                    _uiState.update { it.copy(sseConnected = true) }
                    apiClient.streamEvents(ctx, since).collect { event ->
                        attempt = 0
                        if (event.seq > _uiState.value.prefs.lastEventSeq) {
                            store.updateLastEventSeq(event.seq)
                        }
                        _uiState.update { state ->
                            val updated = (listOf(event) + state.events)
                                .distinctBy { "${it.seq}:${it.eventType}:${it.message}" }
                                .take(120)
                            state.copy(events = updated, sseConnected = true)
                        }
                        if (event.severity == "critical") {
                            NovaSwarmNotifier.showEmergencyNotification(
                                getApplication(),
                                "NovaSwarm riasztás",
                                event.message,
                            )
                        }
                    }
                } catch (_: Exception) {
                    val waitMs = connectionLadder.nextBackoffMs(attempt++)
                    _uiState.update { it.copy(sseConnected = false) }
                    delay(waitMs)
                }
            }
        }
    }

    fun refreshNow() {
        val route = _uiState.value.activeRoute
        viewModelScope.launch {
            if (route != null) {
                refreshDataInternal(route)
            } else {
                reconnectNow()
            }
        }
    }

    private suspend fun refreshDataInternal(route: RouteCandidate) {
        val ctx = buildSignedContext(route) ?: return
        apiClient.fetchOverview(ctx).onSuccess { ov ->
            val newStatus = ov.deviceStatus?.let { DevicePairingStatus.fromWire(it) }
            val newRole = ov.role?.let { DeviceRole.fromWire(it) }
            if (newStatus != null) {
                store.updatePairingStatus(newStatus, newRole)
            }
            store.updateCachedOverview(ov.lockdownActive, ov.pendingApprovals)
            NovaSwarmWidgetProvider.refreshAll(getApplication())
            _uiState.update { it.copy(overview = ov, errorMessage = null) }
        }
        val role = _uiState.value.prefs.pairedConfig?.requestedRole ?: DeviceRole.VIEWER
        if (role.satisfies(DeviceRole.APPROVER)) {
            apiClient.fetchApprovals(ctx).onSuccess { resp ->
                _uiState.update { it.copy(approvals = resp.approvals) }
            }
        }
    }

    fun triggerEmergencyStop() {
        viewModelScope.launch {
            val ctx = buildSignedContext() ?: run {
                _uiState.update { it.copy(errorMessage = "Nincs elérhető kapcsolat a vészleállításhoz.") }
                return@launch
            }
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            apiClient.triggerEmergencyStop(ctx).fold(
                onSuccess = {
                    store.updateCachedOverview(lockdownActive = true, pendingApprovals = _uiState.value.overview.pendingApprovals)
                    NovaSwarmWidgetProvider.refreshAll(getApplication())
                    _uiState.update { state ->
                        state.copy(
                            isBusy = false,
                            overview = state.overview.copy(lockdownActive = true),
                            bannerMessage = "Vészleállítás aktiválva — LOCKDOWN mód él.",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = "Vészleállítás hiba: ${err.message}")
                    }
                },
            )
        }
    }

    /** Step 1 of biometric step-up unlock: request challenge from server. */
    fun requestUnlockChallenge(onReady: (StepUpChallenge) -> Unit) {
        viewModelScope.launch {
            val ctx = buildSignedContext() ?: run {
                _uiState.update { it.copy(errorMessage = "Nincs aktív kapcsolat a feloldáshoz.") }
                return@launch
            }
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            apiClient.requestStepUpChallenge(ctx, scope = "unlock_lockdown").fold(
                onSuccess = { resp ->
                    _uiState.update { it.copy(isBusy = false, pendingStepUpChallenge = resp.challenge) }
                    onReady(resp.challenge)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = "Step-up kihívás hiba: ${err.message}")
                    }
                },
            )
        }
    }

    /** Step 2 after successful BiometricPrompt: sign `STEPUP:<id>:<scope>:<nonce>` and unlock. */
    fun completeUnlockAfterBiometric(challenge: StepUpChallenge) {
        viewModelScope.launch {
            val ctx = buildSignedContext() ?: return@launch
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val sig = Ed25519Crypto.signStepUpChallenge(
                privateKeyBytes = ctx.privateKeyBytes,
                challengeId = challenge.id,
                scope = challenge.scope,
                nonce = challenge.nonce,
            )
            apiClient.submitEmergencyUnlock(ctx, challenge.id, sig).fold(
                onSuccess = {
                    store.updateCachedOverview(lockdownActive = false, pendingApprovals = _uiState.value.overview.pendingApprovals)
                    NovaSwarmWidgetProvider.refreshAll(getApplication())
                    _uiState.update { state ->
                        state.copy(
                            isBusy = false,
                            pendingStepUpChallenge = null,
                            overview = state.overview.copy(lockdownActive = false),
                            bannerMessage = "LOCKDOWN sikeresen feloldva biometrikus aláírással.",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            pendingStepUpChallenge = null,
                            errorMessage = "Feloldás elutasítva: ${err.message}",
                        )
                    }
                },
            )
        }
    }

    fun decideApproval(approvalId: String, approve: Boolean) {
        viewModelScope.launch {
            val ctx = buildSignedContext() ?: run {
                _uiState.update { it.copy(errorMessage = "Nincs kapcsolat a jóváhagyás elküldéséhez.") }
                return@launch
            }
            val opKey = "approval:$approvalId:$approve"
            val idempotencyKey = idempotencyManager.keyForAction(opKey)
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            apiClient.submitApprovalDecision(ctx, approvalId, approve, idempotencyKey).fold(
                onSuccess = {
                    idempotencyManager.markCompleted(opKey)
                    _uiState.update { state ->
                        state.copy(
                            isBusy = false,
                            approvals = state.approvals.filterNot { it.id == approvalId },
                            overview = state.overview.copy(
                                pendingApprovals = (state.overview.pendingApprovals - 1).coerceAtLeast(0),
                            ),
                            bannerMessage = if (approve) "Kérés jóváhagyva." else "Kérés elutasítva.",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = "Döntés sikertelen: ${err.message}")
                    }
                },
            )
        }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch { store.updateAppLockEnabled(enabled) }
    }

    fun saveNotificationSettings(ntfyUrl: String, ntfyTopic: String, fcmOptional: Boolean) {
        viewModelScope.launch {
            store.updateNotificationSettings(ntfyUrl, ntfyTopic, fcmOptional)
            _uiState.update { it.copy(bannerMessage = "Értesítési beállítások elmentve.") }
        }
    }

    fun unpairDevice() {
        viewModelScope.launch {
            stopConnectionLoops()
            store.unpairAndClear()
            NovaSwarmWidgetProvider.refreshAll(getApplication())
            _uiState.update {
                MainUiState(bannerMessage = "Eszköz párosítása törölve.")
            }
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(bannerMessage = null, errorMessage = null) }
    }

    private suspend fun buildSignedContext(routeOverride: RouteCandidate? = null): SignedRequestContext? {
        val paired = _uiState.value.prefs.pairedConfig ?: return null
        val route = routeOverride ?: _uiState.value.activeRoute ?: return null
        val privateKey = store.getPrivateKeyBytes() ?: return null
        return SignedRequestContext(
            baseUrl = route.baseUrl,
            route = route.route,
            deviceId = paired.deviceId,
            privateKeyBytes = privateKey,
        )
    }

    override fun onCleared() {
        super.onCleared()
        stopConnectionLoops()
        mdnsJob?.cancel()
        runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
    }
}
