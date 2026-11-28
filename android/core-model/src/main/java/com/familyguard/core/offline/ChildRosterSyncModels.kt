/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Phase 5 Multi-Child Cloud Roster Sync & Offline Queue Reconciliation.
 */
package com.familyguard.core.offline

/**
 * Per-child cloud synchronization state tracked durably on the Parent device.
 */
enum class ChildCloudSyncState(val wireValue: String, val label: String) {
    SYNCED("SYNCED", "Synced"),
    PENDING_CREATE("PENDING_CREATE", "Pending Cloud Sync"),
    PENDING_UPDATE("PENDING_UPDATE", "Pending Cloud Sync"),
    PENDING_ARCHIVE("PENDING_ARCHIVE", "Pending Archive Sync");

    companion object {
        fun fromWire(raw: String?): ChildCloudSyncState {
            return entries.firstOrNull { it.wireValue == raw?.trim()?.uppercase() } ?: SYNCED
        }
    }
}

/**
 * Child profile document returned from paginated Firestore /families/{fid}/children queries.
 */
data class CloudChildRecord(
    val childId: String,
    val displayName: String,
    val ageBand: String,
    val avatarId: String = "avatar_default",
    val status: String = FamilyGovernanceConstants.CHILD_ACTIVE,
    val policy: OfflinePolicySnapshot,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
)

data class FamilyChildrenFetchResult(
    val success: Boolean,
    val children: List<CloudChildRecord> = emptyList(),
    val pagesFetched: Int = 0,
    val truncated: Boolean = false,
    val refreshedSession: ParentCloudSession? = null,
    val message: String = ""
)

data class ChildCreateCloudResult(
    val success: Boolean,
    val alreadyExisted: Boolean = false,
    val childId: String = "",
    val statusCode: Int = 0,
    val refreshedSession: ParentCloudSession? = null,
    val message: String = ""
)

/**
 * Pure-JVM projection of a local child profile used by [ChildRosterReconciler].
 */
data class LocalChildRosterSnapshot(
    val childId: String,
    val displayName: String,
    val ageBand: String,
    val avatarId: String = "avatar_default",
    val status: String = FamilyGovernanceConstants.CHILD_ACTIVE,
    val policy: OfflinePolicySnapshot,
    val cloudSyncState: ChildCloudSyncState = ChildCloudSyncState.SYNCED,
    val pendingCloudPublish: Boolean = false,
    val localModifiedAtMillis: Long = 0L,
    val lastCloudUpdatedAtMillis: Long = 0L,
    val hasMetadataConflict: Boolean = false
)

data class ChildRosterReconcileResult(
    val mergedChildren: List<LocalChildRosterSnapshot>,
    val addedFromCloud: List<String> = emptyList(),
    val promotedPendingCreates: List<String> = emptyList(),
    val preservedOfflineCreates: List<String> = emptyList(),
    val conflictingChildIds: List<String> = emptyList(),
    val removedDeletedIds: List<String> = emptyList()
)

/**
 * Deterministic multi-child roster helper & non-destructive conflict reconciler (Phase 5).
 */
object ChildRosterReconciler {
    const val OUTBOX_TYPE_CHILD_CREATE = "CHILD_CREATE"
    const val OUTBOX_TYPE_CHILD_METADATA = "CHILD_METADATA_UPDATE"

    fun buildIdempotentChildId(rawSeed: String): String {
        val cleaned = rawSeed.trim().replace(Regex("[^a-zA-Z0-9_-]"), "_").take(54)
        val suffix = cleaned.ifBlank { OfflineCryptoHelper.generateSecretHex(8) }
        return if (suffix.startsWith("child_")) suffix.take(64) else "child_$suffix".take(64)
    }

    fun buildInitialChildPolicy(
        familyId: String,
        childId: String,
        ageBand: String
    ): OfflinePolicySnapshot {
        val validAge = ChildAgeBand.fromWire(ageBand)
        val (dailyLimit, wkStart, wkEnd, wkndStart, wkndEnd, cats) = when (validAge) {
            ChildAgeBand.UNDER_9 -> AgePreset(60, "20:00", "07:00", "21:00", "08:00", mapOf("GAMES" to 20, "SOCIAL" to 0, "ENTERTAINMENT" to 30, "EDUCATION" to 60))
            ChildAgeBand.AGE_13_TO_15 -> AgePreset(180, "22:00", "06:30", "23:00", "08:00", mapOf("GAMES" to 60, "SOCIAL" to 45, "ENTERTAINMENT" to 60, "EDUCATION" to 180))
            ChildAgeBand.AGE_16_PLUS -> AgePreset(240, "23:00", "06:30", "23:30", "08:30", mapOf("GAMES" to 90, "SOCIAL" to 90, "ENTERTAINMENT" to 90, "EDUCATION" to 240))
            ChildAgeBand.AGE_9_TO_12 -> AgePreset(120, "21:00", "07:00", "22:00", "08:00", mapOf("GAMES" to 45, "SOCIAL" to 20, "ENTERTAINMENT" to 45, "EDUCATION" to 120))
        }
        return OfflinePolicySnapshot(
            version = 1,
            familyId = familyId,
            childId = childId,
            dailyTotalLimitMinutes = dailyLimit,
            bedtimeEnabled = true,
            bedtimeWeekdayStart = wkStart,
            bedtimeWeekdayEnd = wkEnd,
            bedtimeWeekendStart = wkndStart,
            bedtimeWeekendEnd = wkndEnd,
            categoryLimits = cats,
            guardianPinHash = ""
        )
    }

    /**
     * Prevents archiving the last remaining ACTIVE child profile in a family.
     */
    fun canArchiveChild(children: List<LocalChildRosterSnapshot>, targetChildId: String): Boolean {
        val activeOthers = children.count {
            it.childId != targetChildId && it.status != FamilyGovernanceConstants.CHILD_ARCHIVED
        }
        return activeOthers >= 1
    }

    /**
     * Non-destructively reconciles local multi-child state against a paginated Cloud Firestore roster:
     * - Adds remote children created on other Parent devices or Web Console.
     * - Preserves offline PENDING_CREATE children not yet visible in Cloud.
     * - Promotes PENDING_CREATE -> SYNCED when an idempotent retry already landed in Cloud.
     * - Flags metadata/policy conflicts instead of silently overwriting newer remote edits.
     */
    fun reconcileRoster(
        localChildren: List<LocalChildRosterSnapshot>,
        remoteChildren: List<CloudChildRecord>,
        remoteFetchTruncated: Boolean = false
    ): ChildRosterReconcileResult {
        val localById = localChildren.associateBy { it.childId }
        val remoteById = remoteChildren.associateBy { it.childId }

        val merged = mutableListOf<LocalChildRosterSnapshot>()
        val addedFromCloud = mutableListOf<String>()
        val promotedPendingCreates = mutableListOf<String>()
        val preservedOfflineCreates = mutableListOf<String>()
        val conflictingChildIds = mutableListOf<String>()
        val removedDeletedIds = mutableListOf<String>()

        // 1) Process all remote children
        for (remote in remoteChildren) {
            val local = localById[remote.childId]
            if (local == null) {
                addedFromCloud.add(remote.childId)
                merged.add(
                    LocalChildRosterSnapshot(
                        childId = remote.childId,
                        displayName = remote.displayName,
                        ageBand = remote.ageBand,
                        avatarId = remote.avatarId,
                        status = remote.status,
                        policy = remote.policy.copy(guardianPinHash = ""),
                        cloudSyncState = ChildCloudSyncState.SYNCED,
                        pendingCloudPublish = false,
                        localModifiedAtMillis = 0L,
                        lastCloudUpdatedAtMillis = remote.updatedAtMillis,
                        hasMetadataConflict = false
                    )
                )
                continue
            }

            when (local.cloudSyncState) {
                ChildCloudSyncState.PENDING_CREATE -> {
                    // Idempotent create already succeeded remotely (e.g., dropped HTTP response)
                    promotedPendingCreates.add(remote.childId)
                    merged.add(
                        local.copy(
                            displayName = remote.displayName,
                            ageBand = remote.ageBand,
                            avatarId = remote.avatarId,
                            status = remote.status,
                            policy = if (remote.policy.version >= local.policy.version) {
                                remote.policy.copy(guardianPinHash = "")
                            } else {
                                local.policy.copy(guardianPinHash = "")
                            },
                            cloudSyncState = ChildCloudSyncState.SYNCED,
                            pendingCloudPublish = false,
                            lastCloudUpdatedAtMillis = remote.updatedAtMillis,
                            hasMetadataConflict = false
                        )
                    )
                }

                ChildCloudSyncState.PENDING_UPDATE,
                ChildCloudSyncState.PENDING_ARCHIVE -> {
                    val remoteAdvanced =
                        (remote.updatedAtMillis > 0L && local.lastCloudUpdatedAtMillis > 0L && remote.updatedAtMillis > local.lastCloudUpdatedAtMillis) ||
                            (remote.updatedAtMillis > 0L && local.localModifiedAtMillis > 0L && remote.updatedAtMillis > local.localModifiedAtMillis) ||
                            (remote.policy.version > local.policy.version)
                    val metadataDiffers =
                        remote.displayName != local.displayName ||
                            remote.ageBand != local.ageBand ||
                            remote.status != local.status

                    if (remoteAdvanced && metadataDiffers) {
                        // Non-destructive conflict: preserve local pending edit AND flag conflict instead of silently overwriting remote
                        conflictingChildIds.add(remote.childId)
                        merged.add(
                            local.copy(
                                lastCloudUpdatedAtMillis = maxOf(local.lastCloudUpdatedAtMillis, remote.updatedAtMillis),
                                hasMetadataConflict = true
                            )
                        )
                    } else {
                        // Safe to keep local pending change for outbox drain
                        merged.add(
                            local.copy(
                                lastCloudUpdatedAtMillis = maxOf(local.lastCloudUpdatedAtMillis, remote.updatedAtMillis),
                                hasMetadataConflict = false
                            )
                        )
                    }
                }

                ChildCloudSyncState.SYNCED -> {
                    if (local.pendingCloudPublish && remote.policy.version > local.policy.version) {
                        conflictingChildIds.add(remote.childId)
                        merged.add(
                            local.copy(
                                displayName = remote.displayName,
                                ageBand = remote.ageBand,
                                avatarId = remote.avatarId,
                                status = remote.status,
                                lastCloudUpdatedAtMillis = remote.updatedAtMillis,
                                hasMetadataConflict = true
                            )
                        )
                    } else {
                        val adoptedPolicy = if (!local.pendingCloudPublish && remote.policy.version >= local.policy.version) {
                            remote.policy.copy(guardianPinHash = "")
                        } else {
                            local.policy.copy(guardianPinHash = "")
                        }
                        merged.add(
                            local.copy(
                                displayName = remote.displayName,
                                ageBand = remote.ageBand,
                                avatarId = remote.avatarId,
                                status = remote.status,
                                policy = adoptedPolicy,
                                lastCloudUpdatedAtMillis = maxOf(local.lastCloudUpdatedAtMillis, remote.updatedAtMillis),
                                hasMetadataConflict = false
                            )
                        )
                    }
                }
            }
        }

        // 2) Preserve local-only pending-create children (and local entries if fetch was truncated)
        for (local in localChildren) {
            if (local.childId in remoteById) continue
            if (local.cloudSyncState == ChildCloudSyncState.PENDING_CREATE || remoteFetchTruncated) {
                preservedOfflineCreates.add(local.childId)
                merged.add(local)
            } else {
                removedDeletedIds.add(local.childId)
            }
        }

        // Never return an empty roster if local had entries and remote was unexpectedly empty
        val finalMerged = if (merged.isEmpty() && localChildren.isNotEmpty()) {
            localChildren
        } else {
            merged
        }

        return ChildRosterReconcileResult(
            mergedChildren = finalMerged,
            addedFromCloud = addedFromCloud,
            promotedPendingCreates = promotedPendingCreates,
            preservedOfflineCreates = preservedOfflineCreates,
            conflictingChildIds = conflictingChildIds,
            removedDeletedIds = removedDeletedIds
        )
    }

    private data class AgePreset(
        val daily: Int,
        val wkStart: String,
        val wkEnd: String,
        val wkndStart: String,
        val wkndEnd: String,
        val cats: Map<String, Int>
    )
}
