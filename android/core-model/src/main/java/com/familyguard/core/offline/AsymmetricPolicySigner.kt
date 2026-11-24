/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 — ADR-003 Asymmetric ECDSA P-256 Policy Signing.
 */
package com.familyguard.core.offline

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * ADR-003 Asymmetric Policy Signing (ECDSA P-256 / SHA256withECDSA).
 * - Guardian private signing key is generated inside AndroidKeyStore on the Parent device
 *   and NEVER exported, NEVER stored in Firestore, and NEVER sent to Child Mode.
 * - Only the X.509 SPKI public key (Base64) is published to families/{familyId} and Child pairing payloads.
 * - Child Mode verifies every incoming policy signature using only the Guardian public key,
 *   ensuring a compromised Child APK cannot forge or self-sign parental policies.
 */
object AsymmetricPolicySigner {

    const val ALGO_ECDSA_P256 = "ECDSA_P256"
    const val ALGO_HMAC_SHA256 = "HMAC_SHA256"
    const val SIG_PREFIX_ECDSA = "ecdsa_p256:"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS_GUARDIAN = "fg_v30_guardian_ecdsa_p256"
    private const val SIGNATURE_ALGORITHM = "SHA256withECDSA"

    /**
     * Returns the Guardian's X.509 SPKI Base64 public key from AndroidKeyStore,
     * creating the non-exportable ECDSA P-256 keypair if it does not yet exist.
     */
    fun getOrCreateGuardianPublicKeySpkiB64(alias: String = KEY_ALIAS_GUARDIAN): String {
        val kp = getOrCreateKeyStoreKeyPair(alias) ?: return ""
        return encodePublicKeySpkiB64(kp.public)
    }

    /**
     * Signs canonical policy payload bytes using the non-exportable Guardian ECDSA P-256 private key.
     * Returns "ecdsa_p256:<base64-der-signature>" or empty string if AndroidKeyStore is unavailable.
     */
    fun signWithGuardianKeyStore(canonicalPayload: String, alias: String = KEY_ALIAS_GUARDIAN): String {
        val kp = getOrCreateKeyStoreKeyPair(alias) ?: return ""
        return signWithPrivateKey(kp.private, canonicalPayload)
    }

    /**
     * Pure-JVM ECDSA P-256 keypair generator (used by unit tests and non-KeyStore environments).
     */
    fun generateSoftwareKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        return kpg.generateKeyPair()
    }

    fun encodePublicKeySpkiB64(publicKey: PublicKey): String {
        return Base64.getEncoder().encodeToString(publicKey.encoded)
    }

    fun decodePublicKeySpkiB64(spkiB64: String): PublicKey? {
        if (spkiB64.isBlank()) return null
        return try {
            val bytes = Base64.getDecoder().decode(spkiB64.trim())
            KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
        } catch (_: Throwable) {
            null
        }
    }

    fun signWithPrivateKey(privateKey: PrivateKey, canonicalPayload: String): String {
        val sig = Signature.getInstance(SIGNATURE_ALGORITHM)
        sig.initSign(privateKey)
        sig.update(canonicalPayload.toByteArray(Charsets.UTF_8))
        val derBytes = sig.sign()
        return SIG_PREFIX_ECDSA + Base64.getEncoder().encodeToString(derBytes)
    }

    fun verifyEcdsaSignature(
        publicKeySpkiB64: String,
        canonicalPayload: String,
        signatureStr: String
    ): Boolean {
        if (publicKeySpkiB64.isBlank() || !signatureStr.startsWith(SIG_PREFIX_ECDSA)) return false
        val pubKey = decodePublicKeySpkiB64(publicKeySpkiB64) ?: return false
        return try {
            val derBytes = Base64.getDecoder().decode(signatureStr.removePrefix(SIG_PREFIX_ECDSA).trim())
            val verifier = Signature.getInstance(SIGNATURE_ALGORITHM)
            verifier.initVerify(pubKey)
            verifier.update(canonicalPayload.toByteArray(Charsets.UTF_8))
            verifier.verify(derBytes)
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Unified policy signature verifier enforcing ADR-003:
     * - ECDSA P-256 signatures MUST verify against the Guardian public key (fail-closed).
     * - If Guardian public key is pinned on Child and incoming signature is NOT ECDSA,
     *   accepts legacy HMAC ONLY when allowLegacyHmacFallback == true (for Web Console / upgrade continuity).
     */
    fun verifyPolicySignature(
        canonicalPayload: String,
        signatureStr: String,
        guardianPublicKeySpkiB64: String,
        fallbackHmacSecretHex: String,
        allowLegacyHmacFallback: Boolean = true
    ): Boolean {
        if (signatureStr.isBlank()) {
            // Unsigned policies are only tolerated if neither key is configured yet
            return guardianPublicKeySpkiB64.isBlank() && fallbackHmacSecretHex.isBlank()
        }
        if (signatureStr.startsWith(SIG_PREFIX_ECDSA)) {
            return verifyEcdsaSignature(guardianPublicKeySpkiB64, canonicalPayload, signatureStr)
        }
        if (allowLegacyHmacFallback && fallbackHmacSecretHex.isNotBlank()) {
            return OfflineCryptoHelper.verifySignature(fallbackHmacSecretHex, canonicalPayload, signatureStr)
        }
        return false
    }

    private fun getOrCreateKeyStoreKeyPair(alias: String): KeyPair? {
        return try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existingEntry = ks.getEntry(alias, null) as? KeyStore.PrivateKeyEntry
            if (existingEntry != null) {
                return KeyPair(existingEntry.certificate.publicKey, existingEntry.privateKey)
            }
            val kpg = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_EC,
                ANDROID_KEYSTORE
            )
            val spec = KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
            kpg.initialize(spec)
            kpg.generateKeyPair()
        } catch (_: Throwable) {
            null
        }
    }
}
