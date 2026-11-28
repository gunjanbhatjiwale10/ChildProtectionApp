/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Phase 4 Guardian PIN Isolation & One-Time Child Unlock Token Tests.
 */
package com.familyguard.core.offline

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class Phase4PinIsolationAndUnlockTokenTest {

    @Test
    fun unlockToken_validSpecificAndWildcardScope_verifiesOfflineAndRejectsReplay() {
        val guardianKp = AsymmetricPolicySigner.generateSoftwareKeyPair()
        val guardianPubB64 = AsymmetricPolicySigner.encodePublicKeySpkiB64(guardianKp.public)
        val nowMs = 1_760_000_000_000L

        val token = ChildUnlockTokenCodec.issueWithPrivateKey(
            privateKey = guardianKp.private,
            familyId = "fam_phase4_01",
            childId = "child_a1",
            deviceId = "dev_a1",
            actionScope = ChildUnlockTokenCodec.ACTION_PAUSE_VPN,
            ttlMs = ChildUnlockTokenCodec.DEFAULT_TTL_MS,
            nowMs = nowMs
        )
        val encoded = ChildUnlockTokenCodec.encode(token)
        assertTrue(encoded.startsWith(ChildUnlockTokenCodec.TOKEN_PREFIX))

        val consumed = mutableSetOf<String>()
        val ok = ChildUnlockTokenCodec.verifyOffline(
            rawToken = encoded,
            guardianPublicKeySpkiB64 = guardianPubB64,
            expectedFamilyId = "fam_phase4_01",
            expectedChildId = "child_a1",
            expectedDeviceId = "dev_a1",
            requiredAction = ChildUnlockTokenCodec.ACTION_PAUSE_VPN,
            consumedNonces = consumed,
            nowMs = nowMs + 10_000L
        )
        assertTrue("Expected valid token verification", ok.valid)
        assertEquals("VERIFIED", ok.reasonCode)
        assertEquals(token.nonce, ok.nonce)

        // Persist nonce to single-use ledger -> replay MUST fail
        consumed.add(ok.nonce)
        val replay = ChildUnlockTokenCodec.verifyOffline(
            rawToken = encoded,
            guardianPublicKeySpkiB64 = guardianPubB64,
            expectedFamilyId = "fam_phase4_01",
            expectedChildId = "child_a1",
            expectedDeviceId = "dev_a1",
            requiredAction = ChildUnlockTokenCodec.ACTION_PAUSE_VPN,
            consumedNonces = consumed,
            nowMs = nowMs + 20_000L
        )
        assertFalse(replay.valid)
        assertEquals("TOKEN_REPLAYED", replay.reasonCode)
        assertFalse(replay.userMessage.contains(token.nonce))
        assertFalse(replay.userMessage.contains(token.signature))

        // Wildcard action + wildcard device token verifies for any valid protected action
        val wildcardToken = ChildUnlockTokenCodec.issueWithPrivateKey(
            privateKey = guardianKp.private,
            familyId = "fam_phase4_01",
            childId = "child_a1",
            deviceId = ChildUnlockTokenCodec.DEVICE_ANY,
            actionScope = ChildUnlockTokenCodec.ACTION_ANY,
            ttlMs = ChildUnlockTokenCodec.DEFAULT_TTL_MS,
            nowMs = nowMs
        )
        val wildcardOk = ChildUnlockTokenCodec.verifyOffline(
            rawToken = ChildUnlockTokenCodec.encode(wildcardToken),
            guardianPublicKeySpkiB64 = guardianPubB64,
            expectedFamilyId = "fam_phase4_01",
            expectedChildId = "child_a1",
            expectedDeviceId = "dev_other_child_phone",
            requiredAction = ChildUnlockTokenCodec.ACTION_UNPAIR_DEVICE,
            consumedNonces = emptySet(),
            nowMs = nowMs + 1_000L
        )
        assertTrue(wildcardOk.valid)
    }

    @Test
    fun unlockToken_failClosed_onWrongKeyTamperScopeExpirySkewAndMissingKey() {
        val guardianKp = AsymmetricPolicySigner.generateSoftwareKeyPair()
        val rogueKp = AsymmetricPolicySigner.generateSoftwareKeyPair()
        val guardianPubB64 = AsymmetricPolicySigner.encodePublicKeySpkiB64(guardianKp.public)
        val nowMs = 1_760_000_000_000L

        val validToken = ChildUnlockTokenCodec.issueWithPrivateKey(
            privateKey = guardianKp.private,
            familyId = "fam_p4",
            childId = "child_p4",
            deviceId = "dev_p4",
            actionScope = ChildUnlockTokenCodec.ACTION_STOP_MONITOR,
            ttlMs = 300_000L,
            nowMs = nowMs
        )
        val encodedValid = ChildUnlockTokenCodec.encode(validToken)

        // 1) Missing pinned Guardian public key
        val missingKey = ChildUnlockTokenCodec.verifyOffline(
            rawToken = encodedValid,
            guardianPublicKeySpkiB64 = "",
            expectedFamilyId = "fam_p4",
            expectedChildId = "child_p4",
            expectedDeviceId = "dev_p4",
            requiredAction = ChildUnlockTokenCodec.ACTION_STOP_MONITOR,
            consumedNonces = emptySet(),
            nowMs = nowMs + 1_000L
        )
        assertFalse(missingKey.valid)
        assertEquals("MISSING_GUARDIAN_PUBLIC_KEY", missingKey.reasonCode)

        // 2) Wrong ECDSA private key (rogue forgery)
        val rogueToken = ChildUnlockTokenCodec.issueWithPrivateKey(
            privateKey = rogueKp.private,
            familyId = "fam_p4",
            childId = "child_p4",
            deviceId = "dev_p4",
            actionScope = ChildUnlockTokenCodec.ACTION_STOP_MONITOR,
            ttlMs = 300_000L,
            nowMs = nowMs
        )
        val wrongKeyRes = ChildUnlockTokenCodec.verifyOffline(
            rawToken = ChildUnlockTokenCodec.encode(rogueToken),
            guardianPublicKeySpkiB64 = guardianPubB64,
            expectedFamilyId = "fam_p4",
            expectedChildId = "child_p4",
            expectedDeviceId = "dev_p4",
            requiredAction = ChildUnlockTokenCodec.ACTION_STOP_MONITOR,
            consumedNonces = emptySet(),
            nowMs = nowMs + 1_000L
        )
        assertFalse(wrongKeyRes.valid)
        assertEquals("INVALID_SIGNATURE", wrongKeyRes.reasonCode)

        // 3) Tampered payload (extending expiry without valid signature)
        val tamperedToken = validToken.copy(expiresAtMs = validToken.expiresAtMs + 60_000L)
        val tamperedRes = ChildUnlockTokenCodec.verifyOffline(
            rawToken = ChildUnlockTokenCodec.encode(tamperedToken),
            guardianPublicKeySpkiB64 = guardianPubB64,
            expectedFamilyId = "fam_p4",
            expectedChildId = "child_p4",
            expectedDeviceId = "dev_p4",
            requiredAction = ChildUnlockTokenCodec.ACTION_STOP_MONITOR,
            consumedNonces = emptySet(),
            nowMs = nowMs + 1_000L
        )
        assertFalse(tamperedRes.valid)
        assertEquals("INVALID_SIGNATURE", tamperedRes.reasonCode)

        // 4) Family mismatch
        assertEquals(
            "FAMILY_MISMATCH",
            ChildUnlockTokenCodec.verifyOffline(
                rawToken = encodedValid,
                guardianPublicKeySpkiB64 = guardianPubB64,
                expectedFamilyId = "fam_other",
                expectedChildId = "child_p4",
                expectedDeviceId = "dev_p4",
                requiredAction = ChildUnlockTokenCodec.ACTION_STOP_MONITOR,
                consumedNonces = emptySet(),
                nowMs = nowMs + 1_000L
            ).reasonCode
        )

        // 5) Child mismatch
        assertEquals(
            "CHILD_MISMATCH",
            ChildUnlockTokenCodec.verifyOffline(
                rawToken = encodedValid,
                guardianPublicKeySpkiB64 = guardianPubB64,
                expectedFamilyId = "fam_p4",
                expectedChildId = "child_other",
                expectedDeviceId = "dev_p4",
                requiredAction = ChildUnlockTokenCodec.ACTION_STOP_MONITOR,
                consumedNonces = emptySet(),
                nowMs = nowMs + 1_000L
            ).reasonCode
        )

        // 6) Device mismatch
        assertEquals(
            "DEVICE_MISMATCH",
            ChildUnlockTokenCodec.verifyOffline(
                rawToken = encodedValid,
                guardianPublicKeySpkiB64 = guardianPubB64,
                expectedFamilyId = "fam_p4",
                expectedChildId = "child_p4",
                expectedDeviceId = "dev_other",
                requiredAction = ChildUnlockTokenCodec.ACTION_STOP_MONITOR,
                consumedNonces = emptySet(),
                nowMs = nowMs + 1_000L
            ).reasonCode
        )

        // 7) Action scope mismatch
        assertEquals(
            "ACTION_SCOPE_MISMATCH",
            ChildUnlockTokenCodec.verifyOffline(
                rawToken = encodedValid,
                guardianPublicKeySpkiB64 = guardianPubB64,
                expectedFamilyId = "fam_p4",
                expectedChildId = "child_p4",
                expectedDeviceId = "dev_p4",
                requiredAction = ChildUnlockTokenCodec.ACTION_UNPAIR_DEVICE,
                consumedNonces = emptySet(),
                nowMs = nowMs + 1_000L
            ).reasonCode
        )

        // 8) Expired token
        assertEquals(
            "TOKEN_EXPIRED",
            ChildUnlockTokenCodec.verifyOffline(
                rawToken = encodedValid,
                guardianPublicKeySpkiB64 = guardianPubB64,
                expectedFamilyId = "fam_p4",
                expectedChildId = "child_p4",
                expectedDeviceId = "dev_p4",
                requiredAction = ChildUnlockTokenCodec.ACTION_STOP_MONITOR,
                consumedNonces = emptySet(),
                nowMs = nowMs + 300_001L
            ).reasonCode
        )

        // 9) Future clock skew > 60s
        assertEquals(
            "CLOCK_SKEW_FUTURE",
            ChildUnlockTokenCodec.verifyOffline(
                rawToken = encodedValid,
                guardianPublicKeySpkiB64 = guardianPubB64,
                expectedFamilyId = "fam_p4",
                expectedChildId = "child_p4",
                expectedDeviceId = "dev_p4",
                requiredAction = ChildUnlockTokenCodec.ACTION_STOP_MONITOR,
                consumedNonces = emptySet(),
                nowMs = nowMs - 120_000L
            ).reasonCode
        )

        // 10) Forged TTL exceeding 15-minute hard cap
        val longLivedObj = JSONObject().apply {
            put("v", 1)
            put("fid", "fam_p4")
            put("cid", "child_p4")
            put("did", "dev_p4")
            put("act", ChildUnlockTokenCodec.ACTION_STOP_MONITOR)
            put("n", OfflineCryptoHelper.generateSecretHex(16))
            put("iat", nowMs)
            put("exp", nowMs + 3_600_000L) // 1 hour > 15m cap
            put("sig", validToken.signature)
        }
        val longLivedRaw = ChildUnlockTokenCodec.TOKEN_PREFIX +
            Base64.getUrlEncoder().withoutPadding()
                .encodeToString(longLivedObj.toString().toByteArray(Charsets.UTF_8))
        assertEquals(
            "INVALID_LIFETIME",
            ChildUnlockTokenCodec.verifyOffline(
                rawToken = longLivedRaw,
                guardianPublicKeySpkiB64 = guardianPubB64,
                expectedFamilyId = "fam_p4",
                expectedChildId = "child_p4",
                expectedDeviceId = "dev_p4",
                requiredAction = ChildUnlockTokenCodec.ACTION_STOP_MONITOR,
                consumedNonces = emptySet(),
                nowMs = nowMs + 1_000L
            ).reasonCode
        )

        // 11) Malformed token never echoes raw input
        val malformed = ChildUnlockTokenCodec.verifyOffline(
            rawToken = "NOT_A_VALID_SECRET_TOKEN_XYZ123",
            guardianPublicKeySpkiB64 = guardianPubB64,
            expectedFamilyId = "fam_p4",
            expectedChildId = "child_p4",
            expectedDeviceId = "dev_p4",
            requiredAction = ChildUnlockTokenCodec.ACTION_STOP_MONITOR,
            consumedNonces = emptySet(),
            nowMs = nowMs
        )
        assertFalse(malformed.valid)
        assertEquals("MALFORMED_TOKEN", malformed.reasonCode)
        assertFalse(malformed.userMessage.contains("NOT_A_VALID_SECRET_TOKEN_XYZ123"))
    }

    @Test
    fun childPayloadsAndPolicies_neverEmitOrPersistGuardianPinHash() {
        val sensitivePinHash = OfflineCryptoHelper.hashGuardianPin("9876", iterations = 15_000)
        val guardianKp = AsymmetricPolicySigner.generateSoftwareKeyPair()
        val pubB64 = AsymmetricPolicySigner.encodePublicKeySpkiB64(guardianKp.public)
        val secret256 = OfflineCryptoHelper.generateSecretHex(32)

        // 1) ChildPairingPayload QR string
        val childPair = ChildPairingPayload(
            projectId = CloudSyncClient.DEFAULT_PROJECT_ID,
            databaseId = CloudSyncClient.DEFAULT_DATABASE_ID,
            apiKey = CloudSyncClient.DEFAULT_API_KEY,
            familyId = "fam_scrub",
            familyName = "Scrub Family",
            ownerUid = "owner_1",
            childId = "child_1",
            childName = "Aarav",
            sessionId = "pair_scrub_1",
            sixDigitCode = secret256.take(8).uppercase(),
            hmacSecretHex = OfflineCryptoHelper.generateSecretHex(32),
            guardianPinHash = sensitivePinHash,
            pairingSecretHex = secret256,
            policyPublicKeySpkiB64 = pubB64,
            protocol = ChildPairingPayload.PROTOCOL_V31
        )
        val childQr = childPair.toQrString()
        assertFalse(childQr.contains(sensitivePinHash))
        assertFalse(childQr.contains("\"pin\""))
        assertFalse(childQr.contains("guardianPinHash"))

        // Legacy QR containing a "pin" field must be scrubbed on parse
        val legacyChildQrObj = JSONObject(childQr.removePrefix("FGCHILD31:")).apply {
            put("pin", sensitivePinHash)
        }
        val parsedChildPair = ChildPairingPayload.fromQrString("FGCHILD31:$legacyChildQrObj")
        assertNotNull(parsedChildPair)
        assertEquals("", parsedChildPair!!.guardianPinHash)

        // 2) PairingInvitePayload (LAN v3) QR string
        val lanInvite = PairingInvitePayload(
            version = 3,
            familyId = "fam_scrub",
            familyName = "Scrub Family",
            childId = "child_1",
            childName = "Aarav",
            pairingCode = "ABCD1234",
            hmacSecretHex = OfflineCryptoHelper.generateSecretHex(32),
            parentHostHint = "192.168.1.10",
            guardianPinHash = sensitivePinHash,
            createdAtMillis = 1_760_000_000_000L,
            expiresAtMillis = 1_760_000_900_000L,
            policyPublicKeySpkiB64 = pubB64
        )
        val lanQr = lanInvite.toQrString()
        assertFalse(lanQr.contains(sensitivePinHash))
        assertFalse(lanQr.contains("\"pin\""))
        val parsedLan = PairingInvitePayload.fromQrString(lanQr)
        assertNotNull(parsedLan)
        assertEquals("", parsedLan!!.guardianPinHash)
        assertEquals(pubB64, parsedLan.policyPublicKeySpkiB64)

        // 3) ChildDeviceCloudSession JSON
        val childSession = ChildDeviceCloudSession(
            projectId = CloudSyncClient.DEFAULT_PROJECT_ID,
            databaseId = CloudSyncClient.DEFAULT_DATABASE_ID,
            apiKey = CloudSyncClient.DEFAULT_API_KEY,
            familyId = "fam_scrub",
            familyName = "Scrub Family",
            ownerUid = "owner_1",
            childId = "child_1",
            childName = "Aarav",
            deviceId = "dev_1",
            deviceAuthUid = "anon_uid_1",
            deviceRefreshToken = "rtok_1",
            deviceIdToken = "tok_1",
            idTokenExpiresAtMs = 1_760_003_600_000L,
            hmacSecretHex = OfflineCryptoHelper.generateSecretHex(32),
            guardianPinHash = sensitivePinHash,
            policyPublicKeySpkiB64 = pubB64
        )
        val sessionJson = childSession.toJson()
        assertFalse(sessionJson.toString().contains(sensitivePinHash))
        assertFalse(sessionJson.has("pin"))
        sessionJson.put("pin", sensitivePinHash) // simulate legacy persisted session
        val parsedSession = ChildDeviceCloudSession.fromJson(sessionJson)
        assertNotNull(parsedSession)
        assertEquals("", parsedSession!!.guardianPinHash)

        // 4) OfflinePolicySnapshot JSON
        val policy = OfflinePolicySnapshot(
            version = 3,
            familyId = "fam_scrub",
            childId = "child_1",
            guardianPinHash = sensitivePinHash
        )
        val policyJson = policy.toJsonObject()
        assertFalse(policyJson.toString().contains(sensitivePinHash))
        assertFalse(policyJson.has("guardianPinHash"))
        policyJson.put("guardianPinHash", sensitivePinHash) // simulate legacy policy JSON
        val parsedPolicy = OfflinePolicySnapshot.fromJsonObject(policyJson)
        assertEquals("", parsedPolicy.guardianPinHash)
    }
}
