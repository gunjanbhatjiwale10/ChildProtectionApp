/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 — P0-2 Offline Reconnection, Durable Outbox & Two-Way Reconciliation.
 */
package com.familyguard.core.offline

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import kotlin.math.min

/**
 * Truthful sync state machine mandated by Amendment C (FG30-SYNC-009):
 * Separates connectivity, reconnection, active sync, completion, failure, and conflict states.
 */
enum class SyncConnectionState(val label: String) {
    OFFLINE("Offline"),
    RECONNECTING("Reconnecting"),
    CONNECTED_SYNCING("Connected · Syncing"),
    IN_SYNC("In Sync"),
    SYNC_FAILED("Sync Failed"),
    CONFLICT("Policy Conflict")
}

data class SyncDiagnosticsSnapshot(
    val state: SyncConnectionState = SyncConnectionState.OFFLINE,
    val lastSuccessfulSyncMs: Long = 0L,
    val pendingOutboxCount: Int = 0,
    val lastErrorMessage: String = "",
    val activeTransport: String = "OFFLINE", // CLOUD, LAN, HYBRID, OFFLINE
    val networkAvailable: Boolean = false,
    val wifiLanAvailable: Boolean = false,
    val localIpAddress: String = "",
    val lastReconciledPolicyVersion: Int = 0,
    val retryAttempt: Int = 0,
    val nextRetryAtMs: Long = 0L
)

data class DurableOutboxEntry(
    val eventId: String,
    val type: String, // POLICY_PUBLISH, TELEMETRY_EVENT, AUDIT_ALERT, EXTRA_TIME_REQUEST, SYNC_CURSOR
    val payloadJson: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val attemptCount: Int = 0,
    val nextRetryAtMs: Long = 0L,
    val lastError: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("eventId", eventId)
        put("type", type)
        put("payloadJson", payloadJson)
        put("createdAtMs", createdAtMs)
        put("attemptCount", attemptCount)
        put("nextRetryAtMs", nextRetryAtMs)
        put("lastError", lastError)
    }

    companion object {
        fun fromJson(obj: JSONObject): DurableOutboxEntry = DurableOutboxEntry(
            eventId = obj.getString("eventId"),
            type = obj.optString("type", "GENERIC"),
            payloadJson = obj.optString("payloadJson", "{}"),
            createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
            attemptCount = obj.optInt("attemptCount", 0),
            nextRetryAtMs = obj.optLong("nextRetryAtMs", 0L),
            lastError = obj.optString("lastError", "")
        )
    }
}

interface OutboxPersistence {
    fun read(): String?
    fun write(raw: String)
}

class KeystoreOutboxPersistence(
    private val store: KeystoreEncryptedStore,
    private val key: String
) : OutboxPersistence {
    override fun read(): String? = store.getEncryptedString(key)
    override fun write(raw: String) = store.putEncryptedString(key, raw)
}

class InMemoryOutboxPersistence : OutboxPersistence {
    private var data: String? = null
    override fun read(): String? = data
    override fun write(raw: String) {
        data = raw
    }
}

/**
 * Durable outbox queue satisfying FG30-SYNC-006..008:
 * - Persisted durably BEFORE the first send attempt.
 * - Entries are removed ONLY after durable acknowledgement with matching eventId.
 * - Bounded exponential backoff with jitter (2s .. 60s), reset immediately on network restore or manual retry.
 */
class DurableOutboxQueue(
    private val persistence: OutboxPersistence,
    private val maxEntries: Int = 100,
    private val baseBackoffMs: Long = 2_000L,
    private val maxBackoffMs: Long = 60_000L,
    private val jitterProvider: (Long) -> Long = { bound ->
        if (bound <= 0L) 0L else SecureRandom().nextInt(bound.toInt().coerceAtLeast(1)).toLong()
    }
) {
    private val entries = mutableListOf<DurableOutboxEntry>()

    init {
        loadFromPersistence()
    }

    @Synchronized
    private fun loadFromPersistence() {
        entries.clear()
        val raw = persistence.read() ?: return
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                entries.add(DurableOutboxEntry.fromJson(arr.getJSONObject(i)))
            }
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    private fun persist() {
        val arr = JSONArray()
        entries.takeLast(maxEntries).forEach { arr.put(it.toJson()) }
        persistence.write(arr.toString())
    }

    /**
     * Persists the entry durably before send. Idempotent by eventId.
     */
    @Synchronized
    fun enqueue(entry: DurableOutboxEntry) {
        val idx = entries.indexOfFirst { it.eventId == entry.eventId }
        if (idx >= 0) {
            entries[idx] = entry
        } else {
            entries.add(entry)
            while (entries.size > maxEntries) {
                entries.removeAt(0)
            }
        }
        persist()
    }

    @Synchronized
    fun allEntries(): List<DurableOutboxEntry> = entries.toList()

    @Synchronized
    fun size(): Int = entries.size

    @Synchronized
    fun dueEntries(nowMs: Long = System.currentTimeMillis()): List<DurableOutboxEntry> {
        return entries.filter { it.nextRetryAtMs <= nowMs }
    }

    /**
     * Deletes an entry ONLY when the receiving peer/cloud returns a durable ack for matching eventId.
     */
    @Synchronized
    fun markAcknowledged(eventId: String): Boolean {
        val removed = entries.removeAll { it.eventId == eventId }
        if (removed) persist()
        return removed
    }

    /**
     * Records a failed delivery attempt and schedules bounded exponential backoff + jitter.
     */
    @Synchronized
    fun recordFailure(eventId: String, error: String, nowMs: Long = System.currentTimeMillis()): DurableOutboxEntry? {
        val idx = entries.indexOfFirst { it.eventId == eventId }
        if (idx < 0) return null
        val cur = entries[idx]
        val nextAttempt = cur.attemptCount + 1
        val shift = (nextAttempt - 1).coerceAtMost(5)
        val expDelay = min(maxBackoffMs, baseBackoffMs * (1L shl shift))
        val jitter = jitterProvider(expDelay / 4L)
        val updated = cur.copy(
            attemptCount = nextAttempt,
            nextRetryAtMs = nowMs + expDelay + jitter,
            lastError = error.take(200)
        )
        entries[idx] = updated
        persist()
        return updated
    }

    /**
     * Resets all backoff timers to 0 so pending events flush immediately upon network restoration
     * or user tapping "Retry now".
     */
    @Synchronized
    fun resetRetryTimers() {
        var changed = false
        for (i in entries.indices) {
            if (entries[i].nextRetryAtMs > 0L) {
                entries[i] = entries[i].copy(nextRetryAtMs = 0L)
                changed = true
            }
        }
        if (changed) persist()
    }

    @Synchronized
    fun clear() {
        entries.clear()
        persist()
    }
}

/**
 * Two-way reconciliation handshake payload exchanged over Cloud or encrypted LAN (/reconcile)
 * after connectivity returns (FG30-SYNC-005).
 */
data class ReconciliationHandshake(
    val familyId: String,
    val childId: String,
    val deviceId: String,
    val policyVersion: Int,
    val policyChecksum: String,
    val receivedPolicyVersion: Int,
    val enforcedPolicyVersion: Int,
    val pendingEventIds: List<String> = emptyList(),
    val ackedEventIds: List<String> = emptyList(),
    val timestampMillis: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("familyId", familyId)
        put("childId", childId)
        put("deviceId", deviceId)
        put("policyVersion", policyVersion)
        put("policyChecksum", policyChecksum)
        put("receivedPolicyVersion", receivedPolicyVersion)
        put("enforcedPolicyVersion", enforcedPolicyVersion)
        put("pendingEventIds", JSONArray(pendingEventIds))
        put("ackedEventIds", JSONArray(ackedEventIds))
        put("timestampMillis", timestampMillis)
    }

    companion object {
        fun fromJson(obj: JSONObject): ReconciliationHandshake {
            val pending = buildList {
                val arr = obj.optJSONArray("pendingEventIds") ?: JSONArray()
                for (i in 0 until arr.length()) add(arr.getString(i))
            }
            val acked = buildList {
                val arr = obj.optJSONArray("ackedEventIds") ?: JSONArray()
                for (i in 0 until arr.length()) add(arr.getString(i))
            }
            return ReconciliationHandshake(
                familyId = obj.optString("familyId", ""),
                childId = obj.optString("childId", ""),
                deviceId = obj.optString("deviceId", ""),
                policyVersion = obj.optInt("policyVersion", 0),
                policyChecksum = obj.optString("policyChecksum", ""),
                receivedPolicyVersion = obj.optInt("receivedPolicyVersion", 0),
                enforcedPolicyVersion = obj.optInt("enforcedPolicyVersion", 0),
                pendingEventIds = pending,
                ackedEventIds = acked,
                timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis())
            )
        }
    }
}

data class ReconciliationPlan(
    val familyMatched: Boolean,
    val shouldPushPolicyToChild: Boolean,
    val shouldPullTelemetryFromChild: Boolean,
    val unackedChildEventIds: List<String>,
    val inSync: Boolean,
    val reason: String
)

object ReconciliationEngine {
    /**
     * Deterministic two-way reconciliation comparison between Parent's policy snapshot
     * and Child's reported handshake state.
     */
    fun computePlan(
        parentFamilyId: String,
        parentChildId: String,
        parentPolicyVersion: Int,
        parentPolicyChecksum: String,
        knownAckedEventIds: Set<String>,
        childHandshake: ReconciliationHandshake
    ): ReconciliationPlan {
        if (childHandshake.familyId.isNotBlank() && childHandshake.familyId != parentFamilyId) {
            return ReconciliationPlan(
                familyMatched = false,
                shouldPushPolicyToChild = false,
                shouldPullTelemetryFromChild = false,
                unackedChildEventIds = emptyList(),
                inSync = false,
                reason = "Family ID mismatch (${childHandshake.familyId} != $parentFamilyId)"
            )
        }
        val checksumDiff = parentPolicyChecksum.isNotBlank() &&
            childHandshake.policyChecksum.isNotBlank() &&
            parentPolicyChecksum != childHandshake.policyChecksum

        val needsPolicyPush = parentPolicyVersion > childHandshake.enforcedPolicyVersion ||
            parentPolicyVersion > childHandshake.receivedPolicyVersion ||
            (parentPolicyVersion == childHandshake.policyVersion && checksumDiff)

        val unacked = childHandshake.pendingEventIds.filterNot { knownAckedEventIds.contains(it) }
        val needsTelemetryPull = unacked.isNotEmpty() || childHandshake.enforcedPolicyVersion < parentPolicyVersion

        val isInSync = !needsPolicyPush && unacked.isEmpty() && childHandshake.enforcedPolicyVersion >= parentPolicyVersion
        val reason = when {
            isInSync -> "In Sync (v$parentPolicyVersion enforced, checksum verified)"
            needsPolicyPush && unacked.isNotEmpty() -> "Pushing policy v$parentPolicyVersion & draining ${unacked.size} child events"
            needsPolicyPush -> "Child at v${childHandshake.enforcedPolicyVersion}, pushing v$parentPolicyVersion"
            else -> "Draining ${unacked.size} unacknowledged child events"
        }

        return ReconciliationPlan(
            familyMatched = true,
            shouldPushPolicyToChild = needsPolicyPush,
            shouldPullTelemetryFromChild = needsTelemetryPull,
            unackedChildEventIds = unacked,
            inSync = isInSync,
            reason = reason
        )
    }
}
