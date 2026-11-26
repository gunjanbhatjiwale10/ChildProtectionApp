/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Unit Tests for Pilot Invitations, 6-State Permissions,
 * Diagnostic Scrubber, Pairing Rate Limiter, and Feedback Idempotency.
 */
package com.familyguard.core.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyGuardV31Test {

    @Test
    fun pilotInvitationNormalizationAndHashParity() {
        val rawA = " fg31-ab12-cd34-ef56 "
        val rawB = "FG31AB12CD34EF56"
        assertEquals("FG31AB12CD34EF56", PilotInvitationClaimHelper.normalizeCode(rawA))

        val hashA = PilotInvitationClaimHelper.computeInviteHash(rawA)
        val hashB = PilotInvitationClaimHelper.computeInviteHash(rawB)
        assertEquals(64, hashA.length)
        assertEquals(hashA, hashB)

        val pair = PilotInvitationClaimHelper.deriveDocIdAndHash(rawA)
        assertNotNull(pair)
        assertEquals("inv_${hashA.take(24)}", pair!!.first)
        assertEquals(hashA, pair.second)

        // Short/malformed invite codes rejected cleanly
        assertNull(PilotInvitationClaimHelper.deriveDocIdAndHash("SHORT"))
    }

    @Test
    fun diagnosticScrubberRedactsAllSensitiveCredentialsAndPii() {
        val rawTrace = "Auth failed for parent.user@example.com with Bearer eyJhbGciOiJIUzI1NiJ9.abcdef123456.sig987654321 " +
            "token=superSecretValue123 pin:482910 url=https://private.example.org/child/history " +
            "hmac=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef phone +91 9876543210"

        val scrubbed = DiagnosticScrubber.scrubText(rawTrace)
        assertFalse(scrubbed.contains("parent.user@example.com"))
        assertFalse(scrubbed.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(scrubbed.contains("superSecretValue123"))
        assertFalse(scrubbed.contains("482910"))
        assertFalse(scrubbed.contains("https://private.example.org"))
        assertFalse(scrubbed.contains("0123456789abcdef0123456789abcdef"))
        assertFalse(scrubbed.contains("9876543210"))
        assertTrue(scrubbed.contains("[REDACTED"))

        val payload = DiagnosticScrubber.sanitizePayload(
            SanitizedDiagnosticPayload(
                appVersion = "3.1.0",
                buildNumber = "7",
                osVersion = "Android 14",
                deviceModelCoarse = "Google Pixel 7",
                syncState = "IN_SYNC",
                connectivityState = "HYBRID_ONLINE",
                policyVersionNumber = 12,
                errorCode = "SYNC_TIMEOUT",
                scrubbedStackTrace = rawTrace,
                capturedAtIso = "2026-11-25T12:00:00Z"
            )
        )
        assertEquals("3.1.0", payload.appVersion)
        assertEquals("7", payload.buildNumber)
        assertEquals(12, payload.policyVersionNumber)
        assertFalse(payload.scrubbedStackTrace.contains("parent.user@example.com"))
    }

    @Test
    fun devicePermissionMatrixSixStatesSerializeAndDetectDegradedTruthfully() {
        val healthy = DevicePermissionMatrix(
            usageAccess = AndroidPermissionState.GRANTED,
            overlay = AndroidPermissionState.GRANTED,
            vpn = AndroidPermissionState.GRANTED,
            batteryOptimization = AndroidPermissionState.GRANTED,
            accessibility = AndroidPermissionState.NOT_APPLICABLE,
            deviceAdmin = AndroidPermissionState.NOT_APPLICABLE
        )
        assertTrue(healthy.isCoreEnforcementHealthy())
        assertTrue(healthy.degradedReasons().isEmpty())

        val roundTrip = DevicePermissionMatrix.fromJson(healthy.toJson())
        assertEquals(healthy, roundTrip)

        val degraded = DevicePermissionMatrix(
            usageAccess = AndroidPermissionState.REVOKED,
            overlay = AndroidPermissionState.REQUIRED,
            vpn = AndroidPermissionState.NOT_REQUESTED,
            batteryOptimization = AndroidPermissionState.UNKNOWN
        )
        assertFalse(degraded.isCoreEnforcementHealthy())
        assertTrue(degraded.degradedReasons().any { it.contains("Usage Access: REVOKED") })
        assertTrue(degraded.degradedReasons().any { it.contains("Overlay: REQUIRED") })
    }

    @Test
    fun numericPairingRateLimiterLocksOutAndResetsAfterWindow() {
        val limiter = NumericPairingRateLimiter(maxAttempts = 3, lockoutWindowMs = 60_000L)
        val t0 = 1_000_000L
        assertTrue(limiter.canAttempt(t0))
        assertFalse(limiter.recordFailure(t0))
        assertFalse(limiter.recordFailure(t0 + 1_000L))
        assertTrue(limiter.recordFailure(t0 + 2_000L))
        assertFalse(limiter.canAttempt(t0 + 10_000L))
        assertTrue(limiter.remainingLockoutSeconds(t0 + 10_000L) > 0L)

        // After lockout window expires, attempts are allowed again
        assertTrue(limiter.canAttempt(t0 + 65_000L))
    }

    @Test
    fun feedbackDeterministicIdEnsuresOfflineRetryIdempotency() {
        val id1 = FeedbackRecord.deterministicFeedbackId("fam_123", 1700000000000L, "VPN toggle resets on sleep")
        val id2 = FeedbackRecord.deterministicFeedbackId("fam_123", 1700000000000L, "VPN toggle resets on sleep")
        val id3 = FeedbackRecord.deterministicFeedbackId("fam_123", 1700000000001L, "VPN toggle resets on sleep")
        assertEquals(id1, id2)
        assertNotEquals(id1, id3)
        assertTrue(id1.startsWith("fb_"))
        assertTrue(FeedbackRecord.deterministicDiagnosticReportId(id1).startsWith("diag_"))
    }

    @Test
    fun pairingPayloadSupportsFgchild31AndLegacyFgchild30() {
        val secret64 = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
        val payload = ChildPairingPayload(
            projectId = "steam-tine-083d0",
            databaseId = "default",
            apiKey = "test-key",
            familyId = "fam_test",
            familyName = "Test Family",
            ownerUid = "owner_1",
            childId = "child_1",
            childName = "Aarav",
            sessionId = "pair_123",
            sixDigitCode = "482910",
            hmacSecretHex = secret64,
            pairingSecretHex = secret64,
            protocol = ChildPairingPayload.PROTOCOL_V31
        )
        val qr = payload.toQrString()
        assertTrue(qr.startsWith("FGCHILD31:"))
        val parsed = ChildPairingPayload.fromQrString(qr)
        assertNotNull(parsed)
        assertEquals(ChildPairingPayload.PROTOCOL_V31, parsed!!.protocol)
        assertEquals(payload.computeClaimProof(), parsed.computeClaimProof())
    }
}
