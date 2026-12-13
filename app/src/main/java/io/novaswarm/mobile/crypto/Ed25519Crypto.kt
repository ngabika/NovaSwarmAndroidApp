package io.novaswarm.mobile.crypto

import org.bouncycastle.asn1.ASN1ObjectIdentifier
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

data class Ed25519KeyPairData(
    val privateKeyBytes: ByteArray,
    val publicKeyBytes: ByteArray,
    val publicKeyPem: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Ed25519KeyPairData) return false
        return privateKeyBytes.contentEquals(other.privateKeyBytes) &&
            publicKeyBytes.contentEquals(other.publicKeyBytes) &&
            publicKeyPem == other.publicKeyPem
    }

    override fun hashCode(): Int {
        var result = privateKeyBytes.contentHashCode()
        result = 31 * result + publicKeyBytes.contentHashCode()
        result = 31 * result + publicKeyPem.hashCode()
        return result
    }
}

/**
 * Audited BouncyCastle Ed25519 implementation compatible across all Android API levels (24+)
 * and JVM unit tests. Private keys are never persisted in plaintext; callers wrap them with
 * [KeystoreVault] (Android Keystore AES-256-GCM).
 */
object Ed25519Crypto {
    private val secureRandom = SecureRandom()
    private val b64Encoder = Base64.getEncoder()
    private val b64Decoder = Base64.getDecoder()
    private val mimeEncoder = Base64.getMimeEncoder(64, "\n".toByteArray(StandardCharsets.UTF_8))

    fun generateKeyPair(random: SecureRandom = secureRandom): Ed25519KeyPairData {
        val generator = Ed25519KeyPairGenerator()
        generator.init(Ed25519KeyGenerationParameters(random))
        val pair = generator.generateKeyPair()
        val priv = pair.private as Ed25519PrivateKeyParameters
        val pub = pair.public as Ed25519PublicKeyParameters
        val pubBytes = pub.encoded
        return Ed25519KeyPairData(
            privateKeyBytes = priv.encoded,
            publicKeyBytes = pubBytes,
            publicKeyPem = encodePublicKeyPem(pubBytes),
        )
    }

    fun encodePublicKeyPem(rawPublicKey: ByteArray): String {
        require(rawPublicKey.size == 32) { "Ed25519 nyilvános kulcsnak pontosan 32 bájtnak kell lennie." }
        val spki = SubjectPublicKeyInfo(
            AlgorithmIdentifier(ASN1ObjectIdentifier("1.3.101.112")),
            rawPublicKey,
        )
        val b64 = mimeEncoder.encodeToString(spki.encoded)
        return "-----BEGIN PUBLIC KEY-----\n$b64\n-----END PUBLIC KEY-----"
    }

    fun sha256Hex(content: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(content)
        val hex = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            hex.append(Character.forDigit(v ushr 4, 16))
            hex.append(Character.forDigit(v and 0x0F, 16))
        }
        return hex.toString()
    }

    fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(StandardCharsets.UTF_8))

    /**
     * Exact server contract canonical string:
     * <METHOD_UPPERCASE>\n<PATH_WITHOUT_QUERY>\n<TIMESTAMP>\n<NONCE>\n<SHA256_HEX_OF_BODY>
     */
    fun buildCanonicalString(
        method: String,
        pathWithOptionalQuery: String,
        timestampMs: String,
        nonce: String,
        bodyUtf8: String,
    ): String {
        val upperMethod = method.trim().uppercase()
        val pathWithoutQuery = pathWithOptionalQuery.substringBefore('?').ifBlank { "/" }
        val effectiveBody = if (upperMethod == "GET" || upperMethod == "HEAD") "" else bodyUtf8
        val bodyHash = sha256Hex(effectiveBody)
        return listOf(upperMethod, pathWithoutQuery, timestampMs, nonce, bodyHash).joinToString("\n")
    }

    fun buildStepUpPayload(challengeId: String, scope: String, nonce: String): String =
        "STEPUP:$challengeId:$scope:$nonce"

    /** Generates a cryptographically secure nonce (32 hex chars, within 8–128 server window). */
    fun generateNonce(byteLength: Int = 16): String {
        require(byteLength in 4..64) { "Nonce hossz 4..64 bájt lehet." }
        val bytes = ByteArray(byteLength)
        secureRandom.nextBytes(bytes)
        val hex = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            hex.append(Character.forDigit(v ushr 4, 16))
            hex.append(Character.forDigit(v and 0x0F, 16))
        }
        return hex.toString()
    }

    fun signBase64(privateKeyBytes: ByteArray, messageUtf8: String): String {
        require(privateKeyBytes.size == 32) { "Érvénytelen Ed25519 privát kulcs hossz." }
        val privParams = Ed25519PrivateKeyParameters(privateKeyBytes, 0)
        val signer = Ed25519Signer()
        signer.init(true, privParams)
        val msgBytes = messageUtf8.toByteArray(StandardCharsets.UTF_8)
        signer.update(msgBytes, 0, msgBytes.size)
        return b64Encoder.encodeToString(signer.generateSignature())
    }

    fun verifyBase64(publicKeyBytes: ByteArray, messageUtf8: String, signatureBase64: String): Boolean {
        if (publicKeyBytes.size != 32) return false
        return try {
            val pubParams = Ed25519PublicKeyParameters(publicKeyBytes, 0)
            val verifier = Ed25519Signer()
            verifier.init(false, pubParams)
            val msgBytes = messageUtf8.toByteArray(StandardCharsets.UTF_8)
            verifier.update(msgBytes, 0, msgBytes.size)
            verifier.verifySignature(b64Decoder.decode(signatureBase64))
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    fun signCanonicalRequest(
        privateKeyBytes: ByteArray,
        method: String,
        pathWithOptionalQuery: String,
        timestampMs: String,
        nonce: String,
        bodyUtf8: String,
    ): String {
        val canonical = buildCanonicalString(method, pathWithOptionalQuery, timestampMs, nonce, bodyUtf8)
        return signBase64(privateKeyBytes, canonical)
    }

    fun signStepUpChallenge(
        privateKeyBytes: ByteArray,
        challengeId: String,
        scope: String,
        nonce: String,
    ): String = signBase64(privateKeyBytes, buildStepUpPayload(challengeId, scope, nonce))
}
