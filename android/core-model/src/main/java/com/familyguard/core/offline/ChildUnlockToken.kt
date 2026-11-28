/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Phase 4 Parent-Signed One-Time ECDSA P-256 Child Unlock Tokens.
 */
package com.familyguard.core.offline

import org.json.JSONObject
import java.security.PrivateKey
import java.util.Base64

/**
 * Short-lived, single-use, ECDSA P-256 Parent-signed authorization token for Child protected actions
 * (PAUSE_VPN, STOP_MONITOR, UNPAIR_DEVICE, SWITCH_ROLE).
 *
 * Replaces reusable Guardian PIN hashes on Child devices:
 * - Child devices NEVER hold guardianPinHash in Firestore, QR payloads, or local storage.
 * - Parent Mode signs a fresh token offline with its non-exportable AndroidKeyStore ECDSA P-256 key.
 * - Child Mode verifies the token offline against the pinned Guardian SPKI public key, enforces
 *   family/child/device/action scope, expiry (default 5m, max 15m), and records the nonce in a
 *   persisted single-use consumed-nonce ledger.
 */
data class ParentSignedUnlockToken(
    val version: Int = 1,
    val familyId: String,
    val childId: String,
    val deviceId: String = ChildUnlockTokenCodec.DEVICE_ANY,
    val actionScope: String = ChildUnlockTokenCodec.ACTION_ANY,
    val nonce: String,
    val issuedAtMs: Long,
    val expiresAtMs: Long,
    val signature: String
) {
    fun canonicalPayload(): String = ChildUnlockTokenCodec.canonicalPayload(
        version = version,
        familyId = familyId,
        childId = childId,
        deviceId = deviceId,
        actionScope = actionScope,
        nonce = nonce,
        issuedAtMs = issuedAtMs,
        expiresAtMs = expiresAtMs
    )
}

data class UnlockTokenVerificationResult(
    val valid: Boolean,
    val reasonCode: String,
    val userMessage: String,
    val nonce: String = "",
    val expiresAtMs: Long = 0L
)

object ChildUnlockTokenCodec {
    const val TOKEN_PREFIX = "FGUNLOCK1:"
    const val VERSION = 1
    const val DEFAULT_TTL_MS = 5 * 60_000L
    const val MAX_TTL_MS = 15 * 60_000L
    const val MAX_CLOCK_SKEW_MS = 60_000L

    const val DEVICE_ANY = "*"
    const val ACTION_ANY = "ANY_PROTECTED_ACTION"
    const val ACTION_PAUSE_VPN = "PAUSE_VPN"
    const val ACTION_STOP_MONITOR = "STOP_MONITOR"
    const val ACTION_UNPAIR_DEVICE = "UNPAIR_DEVICE"
    const val ACTION_SWITCH_ROLE = "SWITCH_ROLE"

    val VALID_ACTIONS: Set<String> = setOf(
        ACTION_ANY,
        ACTION_PAUSE_VPN,
        ACTION_STOP_MONITOR,
        ACTION_UNPAIR_DEVICE,
        ACTION_SWITCH_ROLE
    )

    fun canonicalPayload(
        version: Int,
        familyId: String,
        childId: String,
        deviceId: String,
        actionScope: String,
        nonce: String,
        issuedAtMs: Long,
        expiresAtMs: Long
    ): String {
        return "FGUNLOCK|v=$version|fid=$familyId|cid=$childId|did=$deviceId|act=$actionScope|nonce=$nonce|iat=$issuedAtMs|exp=$expiresAtMs"
    }

    /**
     * Issues a Parent-signed one-time Child unlock token using the Guardian's non-exportable
     * AndroidKeyStore ECDSA P-256 private key. Returns null if AndroidKeyStore signing is unavailable.
     */
    fun issueWithGuardianKeyStore(
        familyId: String,
        childId: String,
        deviceId: String = DEVICE_ANY,
        actionScope: String = ACTION_ANY,
        ttlMs: Long = DEFAULT_TTL_MS,
        nowMs: Long = System.currentTimeMillis()
    ): ParentSignedUnlockToken? {
        val safeTtl = ttlMs.coerceIn(30_000L, MAX_TTL_MS)
        val safeAction = if (actionScope in VALID_ACTIONS) actionScope else ACTION_ANY
        val safeDevice = deviceId.trim().ifBlank { DEVICE_ANY }
        val nonce = OfflineCryptoHelper.generateSecretHex(16)
        val expiresAtMs = nowMs + safeTtl
        val canonical = canonicalPayload(
            version = VERSION,
            familyId = familyId.trim(),
            childId = childId.trim(),
            deviceId = safeDevice,
            actionScope = safeAction,
            nonce = nonce,
            issuedAtMs = nowMs,
            expiresAtMs = expiresAtMs
        )
        val sig = AsymmetricPolicySigner.signWithGuardianKeyStore(canonical)
        if (sig.isBlank()) return null
        return ParentSignedUnlockToken(
            version = VERSION,
            familyId = familyId.trim(),
            childId = childId.trim(),
            deviceId = safeDevice,
            actionScope = safeAction,
            nonce = nonce,
            issuedAtMs = nowMs,
            expiresAtMs = expiresAtMs,
            signature = sig
        )
    }

    /**
     * Pure-JVM issuance helper using an explicit ECDSA P-256 PrivateKey (for deterministic unit tests).
     */
    fun issueWithPrivateKey(
        privateKey: PrivateKey,
        familyId: String,
        childId: String,
        deviceId: String = DEVICE_ANY,
        actionScope: String = ACTION_ANY,
        ttlMs: Long = DEFAULT_TTL_MS,
        nowMs: Long = System.currentTimeMillis(),
        nonceOverride: String? = null
    ): ParentSignedUnlockToken {
        val safeTtl = ttlMs.coerceIn(30_000L, MAX_TTL_MS)
        val safeAction = if (actionScope in VALID_ACTIONS) actionScope else ACTION_ANY
        val safeDevice = deviceId.trim().ifBlank { DEVICE_ANY }
        val nonce = nonceOverride?.takeIf { it.length >= 16 } ?: OfflineCryptoHelper.generateSecretHex(16)
        val expiresAtMs = nowMs + safeTtl
        val canonical = canonicalPayload(
            version = VERSION,
            familyId = familyId.trim(),
            childId = childId.trim(),
            deviceId = safeDevice,
            actionScope = safeAction,
            nonce = nonce,
            issuedAtMs = nowMs,
            expiresAtMs = expiresAtMs
        )
        val sig = AsymmetricPolicySigner.signWithPrivateKey(privateKey, canonical)
        return ParentSignedUnlockToken(
            version = VERSION,
            familyId = familyId.trim(),
            childId = childId.trim(),
            deviceId = safeDevice,
            actionScope = safeAction,
            nonce = nonce,
            issuedAtMs = nowMs,
            expiresAtMs = expiresAtMs,
            signature = sig
        )
    }

    fun encode(token: ParentSignedUnlockToken): String {
        val json = JSONObject().apply {
            put("v", token.version)
            put("fid", token.familyId)
            put("cid", token.childId)
            put("did", token.deviceId)
            put("act", token.actionScope)
            put("n", token.nonce)
            put("iat", token.issuedAtMs)
            put("exp", token.expiresAtMs)
            put("sig", token.signature)
        }
        val b64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(json.toString().toByteArray(Charsets.UTF_8))
        return TOKEN_PREFIX + b64
    }

    fun decode(raw: String): ParentSignedUnlockToken? {
        return try {
            val trimmed = raw.trim()
            if (!trimmed.startsWith(TOKEN_PREFIX)) return null
            val b64 = trimmed.removePrefix(TOKEN_PREFIX).trim()
            if (b64.isBlank()) return null
            val jsonStr = String(Base64.getUrlDecoder().decode(b64), Charsets.UTF_8)
            val obj = JSONObject(jsonStr)
            val version = obj.optInt("v", 0)
            val fid = obj.optString("fid", "").trim()
            val cid = obj.optString("cid", "").trim()
            val did = obj.optString("did", DEVICE_ANY).trim().ifBlank { DEVICE_ANY }
            val act = obj.optString("act", "").trim()
            val nonce = obj.optString("n", "").trim()
            val iat = obj.optLong("iat", 0L)
            val exp = obj.optLong("exp", 0L)
            val sig = obj.optString("sig", "").trim()
            if (version != VERSION || fid.isBlank() || cid.isBlank() || act.isBlank() ||
                nonce.length < 16 || iat <= 0L || exp <= 0L || sig.isBlank()
            ) {
                return null
            }
            ParentSignedUnlockToken(
                version = version,
                familyId = fid,
                childId = cid,
                deviceId = did,
                actionScope = act,
                nonce = nonce,
                issuedAtMs = iat,
                expiresAtMs = exp,
                signature = sig
            )
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Fail-closed offline verification of a Parent-signed one-time Child unlock token.
     * Note: Never includes raw token contents, signatures, or nonces in user-facing messages.
     */
    fun verifyOffline(
        rawToken: String,
        guardianPublicKeySpkiB64: String,
        expectedFamilyId: String,
        expectedChildId: String,
        expectedDeviceId: String,
        requiredAction: String,
        consumedNonces: Set<String>,
        nowMs: Long = System.currentTimeMillis()
    ): UnlockTokenVerificationResult {
        if (guardianPublicKeySpkiB64.isBlank()) {
            return UnlockTokenVerificationResult(
                valid = false,
                reasonCode = "MISSING_GUARDIAN_PUBLIC_KEY",
                userMessage = "Parent signing key is not pinned on this device. Re-pair with a fresh Parent QR code."
            )
        }
        val token = decode(rawToken) ?: return UnlockTokenVerificationResult(
            valid = false,
            reasonCode = "MALFORMED_TOKEN",
            userMessage = "Invalid unlock code format. Generate a fresh code in Parent Mode."
        )
        if (token.actionScope !in VALID_ACTIONS) {
            return UnlockTokenVerificationResult(
                valid = false,
                reasonCode = "INVALID_ACTION_SCOPE",
                userMessage = "Unlock code has an unrecognized action scope."
            )
        }
        if (token.expiresAtMs <= token.issuedAtMs || (token.expiresAtMs - token.issuedAtMs) > MAX_TTL_MS) {
            return UnlockTokenVerificationResult(
                valid = false,
                reasonCode = "INVALID_LIFETIME",
                userMessage = "Unlock code lifetime exceeds the 15-minute security limit."
            )
        }
        if (token.issuedAtMs > nowMs + MAX_CLOCK_SKEW_MS) {
            return UnlockTokenVerificationResult(
                valid = false,
                reasonCode = "CLOCK_SKEW_FUTURE",
                userMessage = "Unlock code timestamp is ahead of device clock. Check device date & time."
            )
        }
        if (nowMs > token.expiresAtMs) {
            return UnlockTokenVerificationResult(
                valid = false,
                reasonCode = "TOKEN_EXPIRED",
                userMessage = "Unlock code has expired. Generate a new 5-minute code in Parent Mode."
            )
        }
        if (token.familyId != expectedFamilyId) {
            return UnlockTokenVerificationResult(
                valid = false,
                reasonCode = "FAMILY_MISMATCH",
                userMessage = "Unlock code does not belong to this family."
            )
        }
        if (token.childId != expectedChildId) {
            return UnlockTokenVerificationResult(
                valid = false,
                reasonCode = "CHILD_MISMATCH",
                userMessage = "Unlock code was issued for a different child profile."
            )
        }
        if (token.deviceId != DEVICE_ANY && expectedDeviceId.isNotBlank() && token.deviceId != expectedDeviceId) {
            return UnlockTokenVerificationResult(
                valid = false,
                reasonCode = "DEVICE_MISMATCH",
                userMessage = "Unlock code is bound to a different Child device."
            )
        }
        if (token.actionScope != ACTION_ANY && token.actionScope != requiredAction) {
            return UnlockTokenVerificationResult(
                valid = false,
                reasonCode = "ACTION_SCOPE_MISMATCH",
                userMessage = "Unlock code is not authorized for this protected action."
            )
        }
        if (token.nonce in consumedNonces) {
            return UnlockTokenVerificationResult(
                valid = false,
                reasonCode = "TOKEN_REPLAYED",
                userMessage = "Unlock code has already been used. Generate a fresh one-time code in Parent Mode."
            )
        }
        val sigValid = AsymmetricPolicySigner.verifyEcdsaSignature(
            publicKeySpkiB64 = guardianPublicKeySpkiB64,
            canonicalPayload = token.canonicalPayload(),
            signatureStr = token.signature
        )
        if (!sigValid) {
            return UnlockTokenVerificationResult(
                valid = false,
                reasonCode = "INVALID_SIGNATURE",
                userMessage = "Unlock code signature verification failed."
            )
        }
        return UnlockTokenVerificationResult(
            valid = true,
            reasonCode = "VERIFIED",
            userMessage = "One-time Parent authorization verified.",
            nonce = token.nonce,
            expiresAtMs = token.expiresAtMs
        )
    }
}
