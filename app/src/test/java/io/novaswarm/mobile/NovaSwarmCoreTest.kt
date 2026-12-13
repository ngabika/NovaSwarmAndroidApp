package io.novaswarm.mobile

import io.novaswarm.mobile.crypto.Ed25519Crypto
import io.novaswarm.mobile.model.ConnectionRoute
import io.novaswarm.mobile.model.PairingEndpoints
import io.novaswarm.mobile.model.VersionComparator
import io.novaswarm.mobile.network.ConnectionLadder
import io.novaswarm.mobile.network.IdempotencyKeyManager
import io.novaswarm.mobile.pairing.PairingParseResult
import io.novaswarm.mobile.pairing.PairingQrParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class NovaSwarmCoreTest {

    @Test
    fun qrParser_acceptsValidPayload() {
        val future = Instant.now().plusSeconds(600).toString()
        val json = """
            {
              "schema": "novaswarm-pair-v1",
              "serverId": "srv-01",
              "serverVersion": "1.0.0",
              "apiVersion": "1.0.0",
              "minAppVersion": "0.1.0",
              "serverPublicKeyPem": "-----BEGIN PUBLIC KEY-----\nMCowBQYDK2VwAyEAtest\n-----END PUBLIC KEY-----",
              "serverFingerprint": "sha256:abcd1234",
              "pairingToken": "tok-xyz",
              "expiresAt": "$future",
              "mdnsService": "_novaswarm._tcp",
              "endpoints": {
                "lan": "http://192.168.1.50:3000",
                "tailscale": "http://node.tailnet.ts.net:3000",
                "wireguard": "http://10.66.0.1:3000",
                "relay": "wss://relay.example.com"
              }
            }
        """.trimIndent()

        val result = PairingQrParser.parse(json)
        assertTrue(result is PairingParseResult.Success)
        val payload = (result as PairingParseResult.Success).payload
        assertEquals("srv-01", payload.serverId)
        assertEquals(4, payload.endpoints.availableRoutes().size)
    }

    @Test
    fun qrParser_rejectsExpiredOrWrongSchemaOrInsecurePublicHttp() {
        val past = Instant.now().minusSeconds(60).toString()
        val expiredJson = """
            {
              "schema": "novaswarm-pair-v1",
              "serverId": "srv-01",
              "serverVersion": "1.0.0",
              "apiVersion": "1.0.0",
              "minAppVersion": "0.1.0",
              "serverPublicKeyPem": "-----BEGIN PUBLIC KEY-----\nABC\n-----END PUBLIC KEY-----",
              "serverFingerprint": "fp",
              "pairingToken": "tok",
              "expiresAt": "$past",
              "endpoints": { "lan": "http://192.168.1.2:3000" }
            }
        """.trimIndent()
        assertTrue(PairingQrParser.parse(expiredJson) is PairingParseResult.Error)

        val future = Instant.now().plusSeconds(600).toString()
        val wrongSchema = expiredJson
            .replace("novaswarm-pair-v1", "novaswarm-pair-v9")
            .replace(past, future)
        assertTrue(PairingQrParser.parse(wrongSchema) is PairingParseResult.Error)

        val insecurePublicHttp = expiredJson
            .replace(past, future)
            .replace("http://192.168.1.2:3000", "http://public.example.com:3000")
        assertTrue(PairingQrParser.parse(insecurePublicHttp) is PairingParseResult.Error)

        val insecureRelay = expiredJson
            .replace(past, future)
            .replace("\"lan\": \"http://192.168.1.2:3000\"", "\"relay\": \"ws://relay.example.com\"")
        assertTrue(PairingQrParser.parse(insecureRelay) is PairingParseResult.Error)
    }

    @Test
    fun ed25519_canonicalStringAndSignaturesVerify() {
        val keyPair = Ed25519Crypto.generateKeyPair()
        assertEquals(32, keyPair.privateKeyBytes.size)
        assertEquals(32, keyPair.publicKeyBytes.size)
        assertTrue(keyPair.publicKeyPem.startsWith("-----BEGIN PUBLIC KEY-----"))

        // GET strips query string and hashes empty body
        val getCanonical = Ed25519Crypto.buildCanonicalString(
            method = "get",
            pathWithOptionalQuery = "/api/v1/events?since=42",
            timestampMs = "1700000000000",
            nonce = "abcdef1234567890",
            bodyUtf8 = "ignored-for-get",
        )
        val expectedGet = "GET\n/api/v1/events\n1700000000000\nabcdef1234567890\n" +
            Ed25519Crypto.sha256Hex("")
        assertEquals(expectedGet, getCanonical)

        val sig = Ed25519Crypto.signCanonicalRequest(
            privateKeyBytes = keyPair.privateKeyBytes,
            method = "POST",
            pathWithOptionalQuery = "/api/v1/emergency-stop",
            timestampMs = "1700000000000",
            nonce = "12345678abcdef00",
            bodyUtf8 = """{"reason":"test"}""",
        )
        val postCanonical = Ed25519Crypto.buildCanonicalString(
            method = "POST",
            pathWithOptionalQuery = "/api/v1/emergency-stop",
            timestampMs = "1700000000000",
            nonce = "12345678abcdef00",
            bodyUtf8 = """{"reason":"test"}""",
        )
        assertTrue(Ed25519Crypto.verifyBase64(keyPair.publicKeyBytes, postCanonical, sig))
        assertFalse(Ed25519Crypto.verifyBase64(keyPair.publicKeyBytes, postCanonical + "!", sig))

        // Step-up payload signature
        val stepUpSig = Ed25519Crypto.signStepUpChallenge(
            privateKeyBytes = keyPair.privateKeyBytes,
            challengeId = "ch-1",
            scope = "unlock_lockdown",
            nonce = "nn-99",
        )
        assertTrue(
            Ed25519Crypto.verifyBase64(
                keyPair.publicKeyBytes,
                "STEPUP:ch-1:unlock_lockdown:nn-99",
                stepUpSig,
            ),
        )
    }

    @Test
    fun connectionLadder_priorityCachingAndBackoff() = runTest {
        val ladder = ConnectionLadder(baseBackoffMs = 1_000L, maxBackoffMs = 30_000L)
        val endpoints = PairingEndpoints(
            lan = "http://192.168.1.10:3000",
            tailscale = "http://host.ts.net:3000",
            wireguard = "http://10.66.0.1:3000",
            relay = "wss://relay.example.com",
        )

        val defaultOrder = ladder.orderedCandidates(endpoints).map { it.route }
        assertEquals(
            listOf(
                ConnectionRoute.LAN,
                ConnectionRoute.TAILSCALE,
                ConnectionRoute.WIREGUARD,
                ConnectionRoute.RELAY,
            ),
            defaultOrder,
        )

        // Cached last-working route moves to front
        val cachedOrder = ladder.orderedCandidates(
            endpoints = endpoints,
            lastWorkingRoute = ConnectionRoute.WIREGUARD,
            discoveredLanUrl = "http://192.168.1.99:3000",
        )
        assertEquals(ConnectionRoute.WIREGUARD, cachedOrder.first().route)
        assertTrue(cachedOrder.first().isCachedLastWorking)
        assertEquals(
            "http://192.168.1.99:3000",
            cachedOrder.first { it.route == ConnectionRoute.LAN }.baseUrl,
        )

        // Backoff capped at 30 seconds
        assertEquals(1_000L, ladder.nextBackoffMs(0))
        assertEquals(2_000L, ladder.nextBackoffMs(1))
        assertEquals(4_000L, ladder.nextBackoffMs(2))
        assertEquals(30_000L, ladder.nextBackoffMs(10))
        assertEquals(30_000L, ladder.nextBackoffMs(50))

        // selectBestRoute returns first healthy route
        val selected = ladder.selectBestRoute(endpoints) { it.route == ConnectionRoute.TAILSCALE }
        assertEquals(ConnectionRoute.TAILSCALE, selected?.route)
    }

    @Test
    fun idempotencyKeyManager_reusesKeyUntilCompleted() {
        val manager = IdempotencyKeyManager()
        val k1 = manager.keyForAction("op-1")
        val k2 = manager.keyForAction("op-1")
        assertEquals(k1, k2)
        assertTrue(manager.hasPending("op-1"))

        manager.markCompleted("op-1")
        assertFalse(manager.hasPending("op-1"))

        val k3 = manager.keyForAction("op-1")
        assertNotEquals(k1, k3)
    }

    @Test
    fun versionComparator_checksMinAppVersion() {
        assertTrue(VersionComparator.isCompatible("1.0.0", "0.1.0"))
        assertTrue(VersionComparator.isCompatible("1.0.0", "1.0.0"))
        assertFalse(VersionComparator.isCompatible("0.9.5", "1.0.0"))
    }
}
