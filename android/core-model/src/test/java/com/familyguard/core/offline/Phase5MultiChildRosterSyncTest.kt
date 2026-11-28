/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Phase 5 Multi-Child Cloud Roster Sync & Offline Queue Unit Tests.
 */
package com.familyguard.core.offline

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase5MultiChildRosterSyncTest {

    @Test
    fun idempotentChildIdAndAgeBandPresets_areDeterministicAndScrubPinHash() {
        val id1 = ChildRosterReconciler.buildIdempotentChildId("child_abc-123!@#")
        val id2 = ChildRosterReconciler.buildIdempotentChildId("child_abc-123!@#")
        assertEquals(id1, id2)
        assertTrue(id1.matches(Regex("^[a-zA-Z0-9_-]{1,64}$")))

        val under9 = ChildRosterReconciler.buildInitialChildPolicy("fam_1", id1, "UNDER_9")
        assertEquals(60, under9.dailyTotalLimitMinutes)
        assertEquals("20:00", under9.bedtimeWeekdayStart)
        assertEquals("", under9.guardianPinHash)

        val teen = ChildRosterReconciler.buildInitialChildPolicy("fam_1", id1, "16_PLUS")
        assertEquals(240, teen.dailyTotalLimitMinutes)
        assertEquals("23:00", teen.bedtimeWeekdayStart)
        assertEquals("", teen.guardianPinHash)
    }

    @Test
    fun reconcileRoster_mergesWebConsoleChildren_preservesOfflineCreates_andPromotesIdempotentRetry() {
        val localExisting = LocalChildRosterSnapshot(
            childId = "child_a1",
            displayName = "Aarav",
            ageBand = "9_TO_12",
            status = FamilyGovernanceConstants.CHILD_ACTIVE,
            policy = ChildRosterReconciler.buildInitialChildPolicy("fam_1", "child_a1", "9_TO_12"),
            cloudSyncState = ChildCloudSyncState.SYNCED,
            lastCloudUpdatedAtMillis = 1_000L
        )
        // Created offline; not yet in Cloud
        val localOfflineOnly = LocalChildRosterSnapshot(
            childId = "child_offline_new",
            displayName = "Offline Kid",
            ageBand = "UNDER_9",
            status = FamilyGovernanceConstants.CHILD_ACTIVE,
            policy = ChildRosterReconciler.buildInitialChildPolicy("fam_1", "child_offline_new", "UNDER_9"),
            cloudSyncState = ChildCloudSyncState.PENDING_CREATE,
            localModifiedAtMillis = 2_000L
        )
        // Created offline, HTTP response dropped, but server commit actually succeeded
        val localDroppedAck = LocalChildRosterSnapshot(
            childId = "child_dropped_ack",
            displayName = "Retry Kid",
            ageBand = "13_TO_15",
            status = FamilyGovernanceConstants.CHILD_ACTIVE,
            policy = ChildRosterReconciler.buildInitialChildPolicy("fam_1", "child_dropped_ack", "13_TO_15"),
            cloudSyncState = ChildCloudSyncState.PENDING_CREATE,
            localModifiedAtMillis = 2_500L
        )

        val remoteChildren = listOf(
            CloudChildRecord(
                childId = "child_a1",
                displayName = "Aarav Updated",
                ageBand = "9_TO_12",
                status = FamilyGovernanceConstants.CHILD_ACTIVE,
                policy = ChildRosterReconciler.buildInitialChildPolicy("fam_1", "child_a1", "9_TO_12")
                    .copy(version = 2, dailyTotalLimitMinutes = 90),
                updatedAtMillis = 3_000L
            ),
            CloudChildRecord(
                childId = "child_dropped_ack",
                displayName = "Retry Kid",
                ageBand = "13_TO_15",
                status = FamilyGovernanceConstants.CHILD_ACTIVE,
                policy = ChildRosterReconciler.buildInitialChildPolicy("fam_1", "child_dropped_ack", "13_TO_15"),
                updatedAtMillis = 2_600L
            ),
            CloudChildRecord(
                childId = "child_web_created",
                displayName = "Diya (Web)",
                ageBand = "16_PLUS",
                status = FamilyGovernanceConstants.CHILD_ACTIVE,
                policy = ChildRosterReconciler.buildInitialChildPolicy("fam_1", "child_web_created", "16_PLUS"),
                updatedAtMillis = 3_100L
            )
        )

        val res = ChildRosterReconciler.reconcileRoster(
            localChildren = listOf(localExisting, localOfflineOnly, localDroppedAck),
            remoteChildren = remoteChildren,
            remoteFetchTruncated = false
        )

        assertEquals(4, res.mergedChildren.size)
        assertEquals(listOf("child_web_created"), res.addedFromCloud)
        assertEquals(listOf("child_dropped_ack"), res.promotedPendingCreates)
        assertEquals(listOf("child_offline_new"), res.preservedOfflineCreates)
        assertTrue(res.conflictingChildIds.isEmpty())

        val byId = res.mergedChildren.associateBy { it.childId }
        assertEquals("Aarav Updated", byId["child_a1"]?.displayName)
        assertEquals(2, byId["child_a1"]?.policy?.version)
        assertEquals(ChildCloudSyncState.SYNCED, byId["child_dropped_ack"]?.cloudSyncState)
        assertEquals(ChildCloudSyncState.PENDING_CREATE, byId["child_offline_new"]?.cloudSyncState)
        assertEquals("Diya (Web)", byId["child_web_created"]?.displayName)
    }

    @Test
    fun reconcileRoster_flagsNonDestructiveConflict_whenRemoteAdvancedDuringLocalOfflineEdit() {
        val localPendingRename = LocalChildRosterSnapshot(
            childId = "child_conflict",
            displayName = "Local Rename",
            ageBand = "9_TO_12",
            status = FamilyGovernanceConstants.CHILD_ACTIVE,
            policy = ChildRosterReconciler.buildInitialChildPolicy("fam_1", "child_conflict", "9_TO_12"),
            cloudSyncState = ChildCloudSyncState.PENDING_UPDATE,
            localModifiedAtMillis = 2_000L,
            lastCloudUpdatedAtMillis = 1_000L
        )
        val remoteNewer = CloudChildRecord(
            childId = "child_conflict",
            displayName = "Other Guardian Rename",
            ageBand = "13_TO_15",
            status = FamilyGovernanceConstants.CHILD_ACTIVE,
            policy = ChildRosterReconciler.buildInitialChildPolicy("fam_1", "child_conflict", "13_TO_15"),
            updatedAtMillis = 5_000L
        )

        val res = ChildRosterReconciler.reconcileRoster(
            localChildren = listOf(localPendingRename),
            remoteChildren = listOf(remoteNewer)
        )

        assertEquals(listOf("child_conflict"), res.conflictingChildIds)
        val entry = res.mergedChildren.single()
        assertTrue("Expected conflict flag set", entry.hasMetadataConflict)
        // Local edit preserved non-destructively instead of silently clobbered
        assertEquals("Local Rename", entry.displayName)
        assertEquals(ChildCloudSyncState.PENDING_UPDATE, entry.cloudSyncState)
    }

    @Test
    fun canArchiveChild_enforcesAtLeastOneActiveChildInvariant() {
        val c1 = LocalChildRosterSnapshot(
            childId = "child_1",
            displayName = "Aarav",
            ageBand = "9_TO_12",
            status = FamilyGovernanceConstants.CHILD_ACTIVE,
            policy = ChildRosterReconciler.buildInitialChildPolicy("fam_1", "child_1", "9_TO_12")
        )
        val c2 = LocalChildRosterSnapshot(
            childId = "child_2",
            displayName = "Diya",
            ageBand = "13_TO_15",
            status = FamilyGovernanceConstants.CHILD_ACTIVE,
            policy = ChildRosterReconciler.buildInitialChildPolicy("fam_1", "child_2", "13_TO_15")
        )

        // Cannot archive the only active child
        assertFalse(ChildRosterReconciler.canArchiveChild(listOf(c1), "child_1"))
        // Can archive when another active child exists
        assertTrue(ChildRosterReconciler.canArchiveChild(listOf(c1, c2), "child_1"))
        // Cannot archive c2 if c1 is already archived
        val c1Archived = c1.copy(status = FamilyGovernanceConstants.CHILD_ARCHIVED)
        assertFalse(ChildRosterReconciler.canArchiveChild(listOf(c1Archived, c2), "child_2"))
    }

    @Test
    fun durableOutbox_persistsChildCreateAndArchiveUntilCloudAck() {
        val persistence = InMemoryOutboxPersistence()
        val queue = DurableOutboxQueue(persistence = persistence, jitterProvider = { 0L })

        queue.enqueue(
            DurableOutboxEntry(
                eventId = "child_create_child_offline_1",
                type = ChildRosterReconciler.OUTBOX_TYPE_CHILD_CREATE,
                payloadJson = JSONObject()
                    .put("childId", "child_offline_1")
                    .put("displayName", "Aarav")
                    .put("ageBand", "9_TO_12")
                    .toString()
            )
        )
        queue.enqueue(
            DurableOutboxEntry(
                eventId = "child_meta_child_a2",
                type = ChildRosterReconciler.OUTBOX_TYPE_CHILD_METADATA,
                payloadJson = JSONObject()
                    .put("childId", "child_a2")
                    .put("status", FamilyGovernanceConstants.CHILD_ARCHIVED)
                    .toString()
            )
        )

        // Simulating process restart reloads both pending entries durably
        val reloaded = DurableOutboxQueue(persistence = persistence, jitterProvider = { 0L })
        assertEquals(2, reloaded.size())

        // Network failure schedules backoff without dropping the entry
        reloaded.recordFailure("child_create_child_offline_1", "offline", nowMs = 10_000L)
        assertEquals(2, reloaded.size())
        assertEquals(1, reloaded.dueEntries(nowMs = 10_500L).size)

        // Network restore resets retry timers so both are immediately due
        reloaded.resetRetryTimers()
        assertEquals(2, reloaded.dueEntries(nowMs = 10_500L).size)

        // Entries removed ONLY upon explicit cloud acknowledgement
        assertTrue(reloaded.markAcknowledged("child_create_child_offline_1"))
        assertEquals(1, reloaded.size())
        assertTrue(reloaded.markAcknowledged("child_meta_child_a2"))
        assertEquals(0, reloaded.size())
    }
}
