package com.familyguard.core.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for FamilyGuard™ v3.1 Phase 8 —
 * Complete Family Closure, Paginated Deletion Subcollection Coverage,
 * Re-authenticated Account Deletion Error Classification & 90-Day Retention Policy.
 */
class Phase8LifecycleDeletionTest {

    @Test
    fun listableSubcollectionsCoversAllThirteenFamilySubcollectionsWithMembersLast() {
        val subs = FamilyDeletionSubcollections.LISTABLE_SUBCOLLECTIONS
        assertEquals(13, subs.size)
        assertEquals(subs.distinct().size, subs.size)
        val expected = setOf(
            "syncCursors",
            "pairingSessions",
            "telemetry",
            "requests",
            "policies",
            "devices",
            "deviceAuth",
            "children",
            "diagnosticReports",
            "feedback",
            "guardianInvitations",
            "auditLogs",
            "members"
        )
        assertEquals(expected, subs.toSet())
        assertEquals("members", subs.last())
        assertFalse(subs.contains(FamilyDeletionSubcollections.GUARDIAN_SECURITY_SUBCOLLECTION))
    }

    @Test
    fun checkpointFormattingRespectsFirestore120CharLimit() {
        val normal = FamilyDeletionSubcollections.checkpoint("DELETING", "telemetry:p3")
        assertEquals("DELETING:telemetry:p3", normal)

        val oversized = FamilyDeletionSubcollections.checkpoint("DELETING", "x".repeat(200))
        assertEquals(120, oversized.length)
    }

    @Test
    fun recentLoginClassifierDetectsCredentialTooOldAndTokenErrors() {
        val (reqRecent1, msg1) = FirebaseAuthErrorClassifier.friendlyAccountDeletionError(
            400,
            """{"error":{"code":400,"message":"CREDENTIAL_TOO_OLD_LOGIN_AGAIN"}}"""
        )
        assertTrue(reqRecent1)
        assertTrue(msg1.contains("Recent sign-in required"))

        val (reqRecent2, _) = FirebaseAuthErrorClassifier.friendlyAccountDeletionError(
            400,
            """{"error":{"code":400,"message":"INVALID_ID_TOKEN"}}"""
        )
        assertTrue(reqRecent2)

        val (reqRecent3, msg3) = FirebaseAuthErrorClassifier.friendlyAccountDeletionError(
            400,
            """{"error":{"code":400,"message":"INVALID_LOGIN_CREDENTIALS"}}"""
        )
        assertFalse(reqRecent3)
        assertTrue(msg3.contains("incorrect"))
    }

    @Test
    fun diagnosticRetentionPolicyMatchesNinetyDayManualAdminPurgeBoundary() {
        val createdAt = 1_700_000_000_000L
        val retentionUntil = DiagnosticRetentionPolicy.computeRetentionUntilMs(createdAt)
        assertEquals(createdAt + 90L * 86_400_000L, retentionUntil)

        // Day 89 ACTIVE report is NOT eligible for admin manual purge
        assertFalse(
            DiagnosticRetentionPolicy.isEligibleForManualAdminPurge(
                retentionUntilMs = retentionUntil,
                deletionStatus = "ACTIVE",
                nowMs = retentionUntil - 1_000L
            )
        )

        // Day 90+ ACTIVE report IS eligible for admin manual purge
        assertTrue(
            DiagnosticRetentionPolicy.isEligibleForManualAdminPurge(
                retentionUntilMs = retentionUntil,
                deletionStatus = "ACTIVE",
                nowMs = retentionUntil
            )
        )

        // Explicitly flagged PENDING_DELETION report IS eligible
        assertTrue(
            DiagnosticRetentionPolicy.isEligibleForManualAdminPurge(
                retentionUntilMs = retentionUntil,
                deletionStatus = "PENDING_DELETION",
                nowMs = createdAt + 1_000L
            )
        )
    }
}
