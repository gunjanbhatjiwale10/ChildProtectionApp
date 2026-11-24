/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 P0 — Security, Reconnection, Outbox, Pairing & IP Verification Tests.
 */
package com.familyguard.core.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyGuardV30P0Test {

    @Test
    fun adr003_ecdsaP256_policySigningAndChildForgeryRejection() {
        val guardianKp = AsymmetricPolicySigner.generateSoftwareKeyPair()
        val guardianPubB64 = AsymmetricPolicySigner.encodePublicKeySpkiB64(guardianKp.public)
        val lanHmacSecret = OfflineCryptoHelper.generateSecretHex(32)

        val policy = OfflinePolicySnapshot(
            version = 4,
            familyId = "fam_test_30",
            childId = "child-primary-01",
            dailyTotalLimitMinutes = 90,
            instantLockActive = false,
            bedtimeEnabled = true
        ).signWithPrivateKey(guardianKp.private, actor = "PARENT_ANDROID")

        assertEquals(AsymmetricPolicySigner.ALGO_ECDSA_P256, policy.policyAlgorithm)
        assertTrue(policy.policySignature.startsWith(AsymmetricPolicySigner.SIG_PREFIX_ECDSA))

        // 1) Child with ONLY Guardian's public key verifies genuine policy
        assertTrue(
            policy.verifyIntegrity(
                guardianPublicKeySpkiB64 = guardianPubB64,
                fallbackHmacSecretHex = lanHmacSecret,
                allowLegacyHmacFallback = false
            )
        )

        // 2) Tampering with dailyTotalLimitMinutes invalidates signature & checksum
        val tampered = policy.copy(dailyTotalLimitMinutes = 720)
        assertFalse(
            tampered.verifyIntegrity(
                guardianPublicKeySpkiB64 = guardianPubB64,
                fallbackHmacSecretHex = lanHmacSecret,
                allowLegacyHmacFallback = false
            )
        )

        // 3) Compromised Child knowing lanHmacSecret tries to forge an ECDSA signature or HMAC signature
        val rogueKp = AsymmetricPolicySigner.generateSoftwareKeyPair()
        val forgedWithRogueEc = tampered.signWithPrivateKey(rogueKp.private, actor = "CHILD_FORGERY")
        assertFalse(
            forgedWithRogueEc.verifyIntegrity(
                guardianPublicKeySpkiB64 = guardianPubB64,
                fallbackHmacSecretHex = lanHmacSecret,
                allowLegacyHmacFallback = false
            )
        )

        val forgedWithHmac = tampered.signWith(lanHmacSecret, actor = "CHILD_HMAC_FORGERY")
        assertFalse(
            forgedWithHmac.verifyIntegrity(
                guardianPublicKeySpkiB64 = guardianPubB64,
                fallbackHmacSecretHex = lanHmacSecret,
                allowLegacyHmacFallback = false
            )
        )
    }

    @Test
    fun rev12_256bitPairingPayload_roundTripAndZeroGuardianTokens() {
        val guardianKp = AsymmetricPolicySigner.generateSoftwareKeyPair()
        val pubB64 = AsymmetricPolicySigner.encodePublicKeySpkiB64(guardianKp.public)
        val secret256 = OfflineCryptoHelper.generateSecretHex(32)
        assertEquals(64, secret256.length)

        val payload = ChildPairingPayload(
            projectId = CloudSyncClient.DEFAULT_PROJECT_ID,
            databaseId = CloudSyncClient.DEFAULT_DATABASE_ID,
            apiKey = CloudSyncClient.DEFAULT_API_KEY,
            familyId = "fam_v30_pair",
            familyName = "Bhatjiwale Family",
            ownerUid = "guardian_uid_01",
            childId = "child-primary-01",
            childName = "Aarav",
            sessionId = "pair_v30_test_001",
            sixDigitCode = secret256.take(8).uppercase(),
            hmacSecretHex = OfflineCryptoHelper.generateSecretHex(32),
            guardianPinHash = OfflineCryptoHelper.hashGuardianPin("4321", iterations = 15_000),
            expiresAtMillis = System.currentTimeMillis() + 900_000L,
            pairingSecretHex = secret256,
            policyPublicKeySpkiB64 = pubB64,
            protocol = ChildPairingPayload.PROTOCOL_V30
        )

        val qr = payload.toQrString()
        assertTrue(qr.startsWith("FGCHILD30:"))
        assertFalse("QR MUST NOT contain Guardian refreshToken", qr.contains("rtok"))
        assertFalse("QR MUST NOT contain Guardian idToken", qr.contains("\"tok\""))

        val parsed = ChildPairingPayload.fromQrString(qr)
        assertNotNull(parsed)
        assertTrue(parsed!!.isV30())
        assertEquals(secret256, parsed.pairingSecretHex)
        assertEquals(pubB64, parsed.policyPublicKeySpkiB64)
        assertEquals(
            OfflineCryptoHelper.computeV30PairingClaimHash(payload.sessionId, secret256),
            parsed.computeClaimProof()
        )
        // Tampering with secret produces a completely different claim hash
        val wrongHash = OfflineCryptoHelper.computeV30PairingClaimHash(payload.sessionId, OfflineCryptoHelper.generateSecretHex(32))
        assertFalse(wrongHash == parsed.computeClaimProof())
    }

    @Test
    fun p0_2_durableOutbox_persistBeforeSend_boundedBackoff_ackOnlyDeletion() {
        val store = InMemoryOutboxPersistence()
        val queue = DurableOutboxQueue(
            persistence = store,
            baseBackoffMs = 2_000L,
            maxBackoffMs = 60_000L,
            jitterProvider = { 0L }
        )

        val t0 = 1_700_000_000_000L
        queue.enqueue(
            DurableOutboxEntry(
                eventId = "evt-offline-001",
                type = "POLICY_PUBLISH",
                payloadJson = """{"version":5}""",
                createdAtMs = t0
            )
        )

        // Simulate app restart by instantiating a fresh queue over the same durable persistence
        val reloaded = DurableOutboxQueue(
            persistence = store,
            baseBackoffMs = 2_000L,
            maxBackoffMs = 60_000L,
            jitterProvider = { 0L }
        )
        assertEquals(1, reloaded.size())
        assertEquals(1, reloaded.dueEntries(t0).size)

        // Simulate 10 consecutive offline failures — entry MUST NOT be deleted and delay MUST be bounded <= 60s
        var now = t0
        for (attempt in 1..10) {
            val updated = reloaded.recordFailure("evt-offline-001", "Offline #$attempt", now)
            assertNotNull(updated)
            assertEquals(attempt, updated!!.attemptCount)
            val delay = updated.nextRetryAtMs - now
            assertTrue("Delay $delay must be <= 60000ms", delay in 2_000L..60_000L)
            assertEquals(1, reloaded.size())
            now += 1_000L
        }

        // Not due immediately after failure
        assertEquals(0, reloaded.dueEntries(now).size)

        // Network restoration resets backoff timers immediately
        reloaded.resetRetryTimers()
        assertEquals(1, reloaded.dueEntries(now).size)

        // Wrong eventId does NOT delete the entry
        assertFalse(reloaded.markAcknowledged("evt-wrong-id"))
        assertEquals(1, reloaded.size())

        // Matching durable acknowledgement removes the entry cleanly
        assertTrue(reloaded.markAcknowledged("evt-offline-001"))
        assertEquals(0, reloaded.size())
    }

    @Test
    fun p0_2_reconciliationEngine_twoWayDeltaDetection() {
        val staleChild = ReconciliationHandshake(
            familyId = "fam_30",
            childId = "child-1",
            deviceId = "dev-1",
            policyVersion = 3,
            policyChecksum = "abc123",
            receivedPolicyVersion = 3,
            enforcedPolicyVersion = 3,
            pendingEventIds = listOf("evt-1", "evt-2")
        )

        // 1) Parent has v5 while Child is at v3 + has 2 unacked events
        val plan1 = ReconciliationEngine.computePlan(
            parentFamilyId = "fam_30",
            parentChildId = "child-1",
            parentPolicyVersion = 5,
            parentPolicyChecksum = "def456",
            knownAckedEventIds = setOf("evt-1"),
            childHandshake = staleChild
        )
        assertTrue(plan1.familyMatched)
        assertTrue(plan1.shouldPushPolicyToChild)
        assertTrue(plan1.shouldPullTelemetryFromChild)
        assertEquals(listOf("evt-2"), plan1.unackedChildEventIds)
        assertFalse(plan1.inSync)

        // 2) Mismatched familyId is rejected immediately
        val roguePlan = ReconciliationEngine.computePlan(
            parentFamilyId = "fam_other",
            parentChildId = "child-1",
            parentPolicyVersion = 5,
            parentPolicyChecksum = "def456",
            knownAckedEventIds = emptySet(),
            childHandshake = staleChild
        )
        assertFalse(roguePlan.familyMatched)
        assertFalse(roguePlan.shouldPushPolicyToChild)

        // 3) After Child enforces v5 and Parent acknowledges all events, plan reports In Sync
        val syncedChild = staleChild.copy(
            policyVersion = 5,
            policyChecksum = "def456",
            receivedPolicyVersion = 5,
            enforcedPolicyVersion = 5,
            pendingEventIds = listOf("evt-1", "evt-2")
        )
        val planSynced = ReconciliationEngine.computePlan(
            parentFamilyId = "fam_30",
            parentChildId = "child-1",
            parentPolicyVersion = 5,
            parentPolicyChecksum = "def456",
            knownAckedEventIds = setOf("evt-1", "evt-2"),
            childHandshake = syncedChild
        )
        assertTrue(planSynced.familyMatched)
        assertFalse(planSynced.shouldPushPolicyToChild)
        assertTrue(planSynced.inSync)
    }

    @Test
    fun rev13_ipLegalNotice_declaresGunjanBhatjiwaleWithoutGrantedRegistrationClaim() {
        assertEquals("Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.", IpLegalNotice.COPYRIGHT_LINE)
        assertEquals("Gunjan Bhatjiwale", IpLegalNotice.OWNER_NAME)
        assertTrue(IpLegalNotice.TRADEMARK_NOTICE.contains("FamilyGuard™"))
        assertFalse("Must NOT claim granted ® trademark registration", IpLegalNotice.TRADEMARK_NOTICE.contains("®"))
        assertFalse("Must NOT claim granted ® in full statement", IpLegalNotice.FULL_ABOUT_LEGAL_TEXT.contains("®"))
    }
}
