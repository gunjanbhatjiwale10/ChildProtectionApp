/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Phase 7 Multi-Guardian Membership Lifecycle Pure-JVM Unit Tests.
 */
package com.familyguard.core.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase7MultiGuardianTest {

    @Test
    fun `guardian invite payload round-trips cleanly and computes deterministic claim proof`() {
        val secret = "a".repeat(64)
        val futureMs = System.currentTimeMillis() + 3_600_000L
        val payload = GuardianInvitePayload(
            familyId = "fam_alpha",
            ownerUid = "owner_uid_1",
            inviteId = "ginv_001",
            secretHex = secret,
            role = FamilyGovernanceConstants.ROLE_GUARDIAN,
            familyName = "Alpha Family",
            expiresAtMs = futureMs
        )

        val encoded = payload.encode()
        assertTrue(encoded.startsWith(GuardianInvitePayload.PREFIX))

        val decoded = GuardianInvitePayload.decodeOrNull(encoded)
        assertNotNull(decoded)
        assertEquals(payload.familyId, decoded!!.familyId)
        assertEquals(payload.ownerUid, decoded.ownerUid)
        assertEquals(payload.inviteId, decoded.inviteId)
        assertEquals(payload.secretHex, decoded.secretHex)
        assertEquals(payload.role, decoded.role)
        assertEquals(payload.expiresAtMs, decoded.expiresAtMs)
        assertNull(decoded.validateForAcceptance())

        val expectedProof = OfflineCryptoHelper.sha256Hex("FG31_GINV:ginv_001:$secret")
        assertEquals(expectedProof, decoded.computeClaimProof())
    }

    @Test
    fun `guardian invite rejects PRIMARY_GUARDIAN escalation and expired payloads`() {
        val secret = "b".repeat(64)
        val futureMs = System.currentTimeMillis() + 3_600_000L
        val primaryAttempt = GuardianInvitePayload(
            familyId = "fam_alpha",
            ownerUid = "owner_uid_1",
            inviteId = "ginv_escalate",
            secretHex = secret,
            role = FamilyGovernanceConstants.ROLE_PRIMARY_GUARDIAN,
            familyName = "Alpha Family",
            expiresAtMs = futureMs
        )
        assertNotNull(primaryAttempt.validateForAcceptance())

        val expiredAttempt = GuardianInvitePayload(
            familyId = "fam_alpha",
            ownerUid = "owner_uid_1",
            inviteId = "ginv_expired",
            secretHex = secret,
            role = FamilyGovernanceConstants.ROLE_READ_ONLY,
            familyName = "Alpha Family",
            expiresAtMs = System.currentTimeMillis() - 10_000L
        )
        assertNotNull(expiredAttempt.validateForAcceptance())
    }

    @Test
    fun `capability matrix enforces PRIMARY vs GUARDIAN vs READ_ONLY vs REVOKED`() {
        val primary = GuardianRoleCapabilities(
            role = FamilyGovernanceConstants.ROLE_PRIMARY_GUARDIAN,
            status = FamilyGovernanceConstants.MEMBER_ACTIVE
        )
        assertTrue(primary.canReadFamily)
        assertTrue(primary.canModifyPoliciesAndChildren)
        assertTrue(primary.canManageGuardianMembers)
        assertTrue(primary.canManageGuardianSecurity)
        assertTrue(primary.canDeleteFamily)

        val guardian = GuardianRoleCapabilities(
            role = FamilyGovernanceConstants.ROLE_GUARDIAN,
            status = FamilyGovernanceConstants.MEMBER_ACTIVE
        )
        assertTrue(guardian.canReadFamily)
        assertTrue(guardian.canModifyPoliciesAndChildren)
        assertTrue(guardian.canManageDevicesAndPairing)
        assertTrue(guardian.canSubmitFeedback)
        assertFalse(guardian.canManageGuardianMembers)
        assertFalse(guardian.canManageGuardianSecurity)
        assertFalse(guardian.canUpdateFamilyGovernance)
        assertFalse(guardian.canDeleteFamily)

        val readOnly = GuardianRoleCapabilities(
            role = FamilyGovernanceConstants.ROLE_READ_ONLY,
            status = FamilyGovernanceConstants.MEMBER_ACTIVE
        )
        assertTrue(readOnly.canReadFamily)
        assertFalse(readOnly.canModifyPoliciesAndChildren)
        assertFalse(readOnly.canManageDevicesAndPairing)
        assertFalse(readOnly.canSubmitFeedback)
        assertFalse(readOnly.canManageGuardianMembers)
        assertFalse(readOnly.canDeleteFamily)

        val revoked = GuardianRoleCapabilities(
            role = FamilyGovernanceConstants.ROLE_GUARDIAN,
            status = FamilyGovernanceConstants.MEMBER_REVOKED
        )
        assertFalse(revoked.isActive)
        assertFalse(revoked.canReadFamily)
        assertFalse(revoked.canModifyPoliciesAndChildren)
        assertFalse(revoked.canManageGuardianMembers)
        assertFalse(revoked.canDeleteFamily)
    }

    @Test
    fun `malformed or wrong prefix invite strings decode to null`() {
        assertNull(GuardianInvitePayload.decodeOrNull("FGCHILD31:{\"f\":\"fam_1\"}"))
        assertNull(GuardianInvitePayload.decodeOrNull("FGGUARD1:not-json"))
        assertNull(GuardianInvitePayload.decodeOrNull("FGGUARD1:{\"f\":\"fam_1\"}"))
    }
}
