package com.familyguard.core.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyGuardV21SecurityTest {

    @Test
    fun pbkdf2PinHashingAndVerification_supportsSaltedAndLegacy() {
        val hash1 = OfflineCryptoHelper.hashGuardianPin("4829")
        val hash2 = OfflineCryptoHelper.hashGuardianPin("4829")

        assertTrue(hash1.startsWith("pbkdf2_sha256$120000$"))
        assertNotEquals("Salted PBKDF2 hashes must differ for same PIN", hash1, hash2)
        assertTrue(OfflineCryptoHelper.verifyGuardianPin("4829", hash1))
        assertTrue(OfflineCryptoHelper.verifyGuardianPin("4829", hash2))
        assertFalse(OfflineCryptoHelper.verifyGuardianPin("0000", hash1))

        // Backward-compatible legacy v2.0 SHA-256 hash verification
        val legacy = OfflineCryptoHelper.sha256Hex("FG2_PIN:1234")
        assertTrue(OfflineCryptoHelper.verifyGuardianPin("1234", legacy))
        assertFalse(OfflineCryptoHelper.verifyGuardianPin("9999", legacy))
    }

    @Test
    fun lanAes256GcmEnvelope_roundTripTamperAndReplayDefense() {
        val secret = OfflineCryptoHelper.generateSecretHex(32)
        val familyId = "fam_test_21"
        val route = "/policy"
        val now = 1_750_000_000_000L
        val guard = LanReplayGuard(maxEntries = 100)

        val encrypted = LanCryptoEnvelope.encrypt(
            hmacSecretHex = secret,
            familyId = familyId,
            route = route,
            plaintext = "{\"version\":5,\"dailyTotalLimitMinutes\":90}",
            nowMillis = now
        )
        assertFalse("Ciphertext must not expose plaintext JSON", encrypted.contains("dailyTotalLimitMinutes"))

        val firstDecrypt = LanCryptoEnvelope.decrypt(
            hmacSecretHex = secret,
            expectedFamilyId = familyId,
            expectedRoute = route,
            envelopeJson = encrypted,
            replayGuard = guard,
            nowMillis = now + 5_000L
        )
        assertTrue(firstDecrypt.success)
        assertEquals("{\"version\":5,\"dailyTotalLimitMinutes\":90}", firstDecrypt.payload)

        // Exact replay of same envelope MUST fail
        val replayDecrypt = LanCryptoEnvelope.decrypt(
            hmacSecretHex = secret,
            expectedFamilyId = familyId,
            expectedRoute = route,
            envelopeJson = encrypted,
            replayGuard = guard,
            nowMillis = now + 6_000L
        )
        assertFalse(replayDecrypt.success)
        assertEquals("REPLAY_DETECTED", replayDecrypt.errorCode)

        // Wrong route AAD MUST fail authentication
        val wrongRoute = LanCryptoEnvelope.decrypt(
            hmacSecretHex = secret,
            expectedFamilyId = familyId,
            expectedRoute = "/revoke",
            envelopeJson = encrypted,
            replayGuard = null,
            nowMillis = now + 1_000L
        )
        assertFalse(wrongRoute.success)

        // Timestamp older than 60s MUST fail
        val expiredDecrypt = LanCryptoEnvelope.decrypt(
            hmacSecretHex = secret,
            expectedFamilyId = familyId,
            expectedRoute = route,
            envelopeJson = encrypted,
            replayGuard = null,
            nowMillis = now + 90_000L
        )
        assertFalse(expiredDecrypt.success)
        assertEquals("TIMESTAMP_OUT_OF_WINDOW", expiredDecrypt.errorCode)
    }

    @Test
    fun policySignature_detectsTampering() {
        val secret = OfflineCryptoHelper.generateSecretHex(32)
        val policy = OfflinePolicySnapshot(
            version = 7,
            familyId = "fam_abc",
            childId = "child_01",
            dailyTotalLimitMinutes = 90,
            bedtimeEnabled = true
        ).signWith(secret, actor = "PARENT_ANDROID")

        assertTrue(policy.policyChecksum.length == 64)
        assertTrue(policy.policySignature.length == 64)
        assertTrue(policy.verifySignature(secret))

        val tampered = policy.copy(dailyTotalLimitMinutes = 360)
        assertFalse("Tampered daily limit must fail HMAC verification", tampered.verifySignature(secret))
    }

    @Test
    fun childPairingPayload_containsNoGuardianTokenAndRoundTrips() {
        val payload = ChildPairingPayload(
            projectId = "steam-tine-083d0",
            databaseId = "ai-studio-db",
            apiKey = "AIzaTestKey",
            familyId = "fam_123",
            familyName = "Sharma Family",
            ownerUid = "uid_guardian",
            childId = "child_aarav",
            childName = "Aarav",
            sessionId = "pair_abc123",
            sixDigitCode = "749201",
            hmacSecretHex = OfflineCryptoHelper.generateSecretHex(32),
            guardianPinHash = OfflineCryptoHelper.hashGuardianPin("2580")
        )
        val qr = payload.toQrString()
        assertTrue(qr.startsWith("FGCHILD21:"))
        assertFalse(qr.contains("\"tok\""))
        assertFalse(qr.contains("\"rtok\""))

        val parsed = ChildPairingPayload.fromQrString(qr)
        assertNotNull(parsed)
        assertEquals("pair_abc123", parsed?.sessionId)
        assertEquals("749201", parsed?.sixDigitCode)

        val claimHash1 = OfflineCryptoHelper.computePairingClaimHash("pair_abc123", "749201")
        val claimHash2 = OfflineCryptoHelper.computePairingClaimHash("pair_abc123", "749201")
        assertEquals(64, claimHash1.length)
        assertEquals(claimHash1, claimHash2)
    }

    @Test
    fun telemetryEventId_isDeterministicForDeduplication() {
        val id1 = OfflineCryptoHelper.deterministicTelemetryEventId("dev-pixel-7a", "2026-11-20", 42L)
        val id2 = OfflineCryptoHelper.deterministicTelemetryEventId("dev-pixel-7a", "2026-11-20", 42L)
        val id3 = OfflineCryptoHelper.deterministicTelemetryEventId("dev-pixel-7a", "2026-11-20", 43L)
        assertEquals(id1, id2)
        assertNotEquals(id1, id3)
    }
}
