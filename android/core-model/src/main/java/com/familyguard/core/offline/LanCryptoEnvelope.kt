package com.familyguard.core.offline

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import java.util.LinkedHashMap
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Application-layer AES-256-GCM authenticated encryption for Local LAN Sync on port 8765.
 * Derives a dedicated 256-bit LAN AEAD key from the family HMAC secret via HKDF-SHA256,
 * binds familyId + route as AAD, and protects against replay via random 128-bit nonces
 * and a bounded ±60s timestamp window.
 */
object LanCryptoEnvelope {
    const val HEADER_PROTOCOL = "X-FG-Enc"
    const val PROTOCOL_VERSION = "v21-gcm"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12
    private const val MAX_CLOCK_SKEW_MS = 60_000L

    private val secureRandom = SecureRandom()

    /**
     * Derives a 32-byte AES-256 key using HKDF-Extract + HKDF-Expand (RFC 5869) with SHA-256.
     */
    fun deriveLanAeadKey(hmacSecretHex: String): ByteArray {
        val ikm = hmacSecretHex.trim().toByteArray(Charsets.UTF_8)
        val salt = "FamilyGuard-v21-LAN-Salt".toByteArray(Charsets.UTF_8)
        val info = "FG21-LAN-AEAD-KEY-v1".toByteArray(Charsets.UTF_8)

        val extractMac = Mac.getInstance("HmacSHA256")
        extractMac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = extractMac.doFinal(ikm)

        val expandMac = Mac.getInstance("HmacSHA256")
        expandMac.init(SecretKeySpec(prk, "HmacSHA256"))
        expandMac.update(info)
        expandMac.update(0x01.toByte())
        return expandMac.doFinal() // 32 bytes = 256-bit AES key
    }

    /**
     * Encrypts a plaintext JSON/UTF-8 payload into a signed+encrypted AES-256-GCM JSON envelope.
     */
    fun encrypt(
        hmacSecretHex: String,
        familyId: String,
        route: String,
        plaintext: String,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val keyBytes = deriveLanAeadKey(hmacSecretHex)
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val nonceBytes = ByteArray(16).also { secureRandom.nextBytes(it) }
        val nonceHex = nonceBytes.joinToString("") { "%02x".format(it) }

        val inner = JSONObject().apply {
            put("nonce", nonceHex)
            put("ts", nowMillis)
            put("route", route)
            put("payload", plaintext)
        }.toString()

        val aad = "$familyId|$route|$PROTOCOL_VERSION".toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        cipher.updateAAD(aad)
        val cipherText = cipher.doFinal(inner.toByteArray(Charsets.UTF_8))

        val encoder = Base64.getEncoder()
        return JSONObject().apply {
            put("v", PROTOCOL_VERSION)
            put("fid", familyId)
            put("iv", encoder.encodeToString(iv))
            put("ct", encoder.encodeToString(cipherText))
        }.toString()
    }

    data class DecryptedEnvelope(
        val success: Boolean,
        val payload: String = "",
        val nonce: String = "",
        val timestampMillis: Long = 0L,
        val errorCode: String = ""
    )

    /**
     * Decrypts and verifies an AES-256-GCM LAN envelope.
     * Validates AAD (familyId + route), GCM authentication tag, ±60s timestamp freshness,
     * and optional monotonic nonce replay guard.
     */
    fun decrypt(
        hmacSecretHex: String,
        expectedFamilyId: String,
        expectedRoute: String,
        envelopeJson: String,
        replayGuard: LanReplayGuard? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): DecryptedEnvelope {
        return try {
            val env = JSONObject(envelopeJson)
            if (env.optString("v") != PROTOCOL_VERSION) {
                return DecryptedEnvelope(false, errorCode = "UNSUPPORTED_VERSION")
            }
            val fid = env.optString("fid")
            if (fid != expectedFamilyId) {
                return DecryptedEnvelope(false, errorCode = "FAMILY_MISMATCH")
            }
            val decoder = Base64.getDecoder()
            val iv = decoder.decode(env.getString("iv"))
            val ct = decoder.decode(env.getString("ct"))
            if (iv.size != IV_BYTES) {
                return DecryptedEnvelope(false, errorCode = "INVALID_IV")
            }

            val keyBytes = deriveLanAeadKey(hmacSecretHex)
            val aad = "$expectedFamilyId|$expectedRoute|$PROTOCOL_VERSION".toByteArray(Charsets.UTF_8)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            cipher.updateAAD(aad)
            val plainBytes = cipher.doFinal(ct)
            val inner = JSONObject(String(plainBytes, Charsets.UTF_8))

            val nonce = inner.getString("nonce")
            val ts = inner.getLong("ts")
            val innerRoute = inner.getString("route")
            val payload = inner.getString("payload")

            if (innerRoute != expectedRoute) {
                return DecryptedEnvelope(false, errorCode = "ROUTE_MISMATCH")
            }
            if (kotlin.math.abs(nowMillis - ts) > MAX_CLOCK_SKEW_MS) {
                return DecryptedEnvelope(false, errorCode = "TIMESTAMP_OUT_OF_WINDOW")
            }
            if (replayGuard != null && !replayGuard.checkAndRecord(nonce, ts, nowMillis)) {
                return DecryptedEnvelope(false, errorCode = "REPLAY_DETECTED")
            }
            DecryptedEnvelope(
                success = true,
                payload = payload,
                nonce = nonce,
                timestampMillis = ts
            )
        } catch (_: Throwable) {
            DecryptedEnvelope(false, errorCode = "DECRYPT_AUTH_FAILED")
        }
    }
}

/**
 * Thread-safe bounded nonce replay cache rejecting duplicate nonces within the active window.
 */
class LanReplayGuard(
    private val maxEntries: Int = 500,
    private val maxSkewMs: Long = 60_000L
) {
    private val seenNonces = object : LinkedHashMap<String, Long>(maxEntries + 1, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
            return size > maxEntries
        }
    }

    @Synchronized
    fun checkAndRecord(
        nonce: String,
        timestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (nonce.length < 16) return false
        if (kotlin.math.abs(nowMillis - timestampMillis) > maxSkewMs) return false
        // Prune expired entries opportunistically
        val expiryCutoff = nowMillis - (maxSkewMs * 2)
        val iter = seenNonces.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (entry.value < expiryCutoff) {
                iter.remove()
            } else {
                break
            }
        }
        if (seenNonces.containsKey(nonce)) {
            return false
        }
        seenNonces[nonce] = timestampMillis
        return true
    }
}
