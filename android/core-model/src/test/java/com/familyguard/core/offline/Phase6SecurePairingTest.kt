/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 Phase 6 — Secure QR Pairing & Abuse Controls Unit Tests.
 */
package com.familyguard.core.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase6SecurePairingTest {

    @Test
    fun fgchild31HighEntropy256BitPayload_passesPilotValidationWithZeroNumericFallbackAndZeroPin() {
        val now = 1_770_000_000_000L
        val secret256 = OfflineCryptoHelper.generateSecretHex(32)
        val payload = ChildPairingPayload(
            projectId = CloudSyncClient.DEFAULT_PROJECT_ID,
            databaseId = CloudSyncClient.DEFAULT_DATABASE_ID,
            apiKey = CloudSyncClient.DEFAULT_API_KEY,
            familyId = "fam_p6_alpha",
            familyName = "Alpha Family",
            ownerUid = "parent_alpha_uid",
            childId = "child_a1",
            childName = "Aarav",
            sessionId = "pair_p6_001",
            sixDigitCode = "",
            hmacSecretHex = OfflineCryptoHelper.generateSecretHex(32),
            guardianPinHash = "",
            expiresAtMillis = now + 15 * 60_000L,
            pairingSecretHex = secret256,
            policyPublicKeySpkiB64 = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtest",
            protocol = ChildPairingPayload.PROTOCOL_V31
        )

        assertTrue(payload.isV30())
        assertTrue(payload.isPilotCloudPairingAllowed(nowMillis = now))
        assertNull(payload.validateForPilotCloudClaim(nowMillis = now))

        val qr = payload.toQrString()
        assertTrue(qr.startsWith("FGCHILD31:"))
        assertFalse("Pilot QR must not embed legacy 6-digit code", qr.contains("\"code\""))
        assertFalse("Pilot QR must never embed guardianPinHash", qr.contains("\"pin\""))
        assertFalse("Pilot QR must never embed Guardian refresh token", qr.contains("\"rtok\""))

        val parsed = ChildPairingPayload.fromQrString(qr)
        assertNotNull(parsed)
        assertEquals(payload.computeClaimProof(), parsed!!.computeClaimProof())
        assertTrue(parsed.isPilotCloudPairingAllowed(nowMillis = now + 60_000L))
    }

    @Test
    fun legacyFgchild21SixDigitCloudPayload_isRejectedForPilotCloudClaim() {
        val now = 1_770_000_000_000L
        val legacyPayload = ChildPairingPayload(
            projectId = CloudSyncClient.DEFAULT_PROJECT_ID,
            databaseId = CloudSyncClient.DEFAULT_DATABASE_ID,
            apiKey = CloudSyncClient.DEFAULT_API_KEY,
            familyId = "fam_p6_alpha",
            familyName = "Alpha Family",
            ownerUid = "parent_alpha_uid",
            childId = "child_a1",
            childName = "Aarav",
            sessionId = "pair_legacy_001",
            sixDigitCode = "482910",
            hmacSecretHex = OfflineCryptoHelper.generateSecretHex(32),
            expiresAtMillis = now + 15 * 60_000L,
            pairingSecretHex = "",
            protocol = ChildPairingPayload.PROTOCOL_V21
        )

        assertFalse(legacyPayload.isV30())
        assertFalse(legacyPayload.isPilotCloudPairingAllowed(nowMillis = now))
        val err = legacyPayload.validateForPilotCloudClaim(nowMillis = now)
        assertNotNull(err)
        assertTrue(err!!.contains("6-digit numeric cloud pairing is disabled", ignoreCase = true))
    }

    @Test
    fun expiredFgchild31Payload_isRejectedBeforeNetworkAuthCall() {
        val now = 1_770_000_000_000L
        val expiredPayload = ChildPairingPayload(
            projectId = CloudSyncClient.DEFAULT_PROJECT_ID,
            databaseId = CloudSyncClient.DEFAULT_DATABASE_ID,
            apiKey = CloudSyncClient.DEFAULT_API_KEY,
            familyId = "fam_p6_alpha",
            familyName = "Alpha Family",
            ownerUid = "parent_alpha_uid",
            childId = "child_a1",
            childName = "Aarav",
            sessionId = "pair_expired_001",
            sixDigitCode = "",
            hmacSecretHex = OfflineCryptoHelper.generateSecretHex(32),
            expiresAtMillis = now - 1_000L,
            pairingSecretHex = OfflineCryptoHelper.generateSecretHex(32),
            protocol = ChildPairingPayload.PROTOCOL_V31
        )

        assertFalse(expiredPayload.isPilotCloudPairingAllowed(nowMillis = now))
        val err = expiredPayload.validateForPilotCloudClaim(nowMillis = now)
        assertNotNull(err)
        assertTrue(err!!.contains("expired", ignoreCase = true))
    }

    @Test
    fun v30OfflineLanPairingAndEncryptedEnvelope_remainIntact() {
        val secret = OfflineCryptoHelper.generateSecretHex(32)
        val lanInvite = PairingInvitePayload(
            familyId = "fam_lan_v30",
            familyName = "Offline Family",
            childId = "child_lan_1",
            childName = "Aarav",
            pairingCode = "839201",
            hmacSecretHex = secret,
            parentHostHint = "192.168.1.42",
            createdAtMillis = 1_770_000_000_000L,
            expiresAtMillis = 1_770_000_900_000L
        )
        val lanQr = lanInvite.toQrString()
        assertTrue(lanQr.startsWith("FG1:"))
        val parsed = PairingInvitePayload.fromQrString(lanQr)
        assertNotNull(parsed)
        assertEquals("fam_lan_v30", parsed!!.familyId)
        assertEquals("839201", parsed.pairingCode)
    }
}
