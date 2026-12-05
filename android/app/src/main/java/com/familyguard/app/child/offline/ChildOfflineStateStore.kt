/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 P0 — Child Mode Encrypted State Store, ADR-003 Verifier & Durable Outbox.
 */
package com.familyguard.app.child.offline

import android.content.Context
import android.os.SystemClock
import com.familyguard.app.child.policy.DeviceOwnerHelper
import com.familyguard.core.offline.ChildDeviceCloudSession
import com.familyguard.core.offline.ChildUnlockTokenCodec
import com.familyguard.core.offline.DurableOutboxEntry
import com.familyguard.core.offline.DurableOutboxQueue
import com.familyguard.core.offline.KeystoreEncryptedStore
import com.familyguard.core.offline.KeystoreOutboxPersistence
import com.familyguard.core.offline.OfflineAppUsageStat
import com.familyguard.core.offline.OfflineAuditEntry
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflineDnsEvent
import com.familyguard.core.offline.OfflineExtraTimeGrant
import com.familyguard.core.offline.OfflineExtraTimeRequest
import com.familyguard.core.offline.OfflineInstalledApp
import com.familyguard.core.offline.OfflinePolicySnapshot
import com.familyguard.core.offline.PairingInvitePayload
import com.familyguard.core.offline.ReconciliationHandshake
import com.familyguard.core.offline.SyncConnectionState
import com.familyguard.core.offline.SyncDiagnosticsSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class PairedDeviceIdentity(
    val familyId: String,
    val familyName: String,
    val childId: String,
    val childName: String,
    val deviceId: String,
    val hmacSecretHex: String,
    val parentHostHint: String?,
    val pairedAtMillis: Long,
    val policyPublicKeySpkiB64: String = ""
)

data class PinVerificationResult(
    val verified: Boolean,
    val lockedOut: Boolean = false,
    val remainingAttempts: Int = 5,
    val lockoutRemainingSeconds: Long = 0L,
    val reasonCode: String = "",
    val message: String = ""
)

data class ChildRuntimeUiState(
    val pairedIdentity: PairedDeviceIdentity? = null,
    val cloudSession: ChildDeviceCloudSession? = null,
    val policy: OfflinePolicySnapshot = OfflinePolicySnapshot(),
    val receivedPolicyVersion: Int = 0,
    val enforcedPolicyVersion: Int = 0,
    val provisioningMode: String = "STANDARD_COMPANION",
    val keystoreBacked: Boolean = false,
    val localIpAddress: String? = null,
    val vpnRunning: Boolean = false,
    val monitorRunning: Boolean = false,
    val usageStatsGranted: Boolean = false,
    val overlayGranted: Boolean = false,
    val vpnPrepared: Boolean = false,
    val batteryUnoptimized: Boolean = false,
    val batteryPercent: Int = 100,
    val charging: Boolean = false,
    val privateDnsActive: Boolean = false,
    val privateDnsServer: String = "",
    val todayTotalUsedMinutes: Int = 0,
    val topAppsUsage: List<OfflineAppUsageStat> = emptyList(),
    val installedApps: List<OfflineInstalledApp> = emptyList(),
    val dnsQueriesIntercepted: Long = 0L,
    val dnsQueriesBlocked: Long = 0L,
    val dnsEvents: List<OfflineDnsEvent> = emptyList(),
    val extraTimeRequests: List<OfflineExtraTimeRequest> = emptyList(),
    val activeGrants: List<OfflineExtraTimeGrant> = emptyList(),
    val tamperAlerts: List<OfflineAuditEntry> = emptyList(),
    val pendingOutboundAlertsCount: Int = 0,
    val syncDiagnostics: SyncDiagnosticsSnapshot = SyncDiagnosticsSnapshot(),
    val lastSyncMessage: String = "FamilyGuard v3.0 Child Mode Ready"
)

/**
 * Isolated Child Mode encrypted state store (`fg_v30_child_store`).
 * - Stores ONLY isolated ChildDeviceCloudSession + Guardian's ECDSA P-256 public key (ZERO Guardian tokens).
 * - Verifies incoming policies via ADR-003 AsymmetricPolicySigner + checksum + monotonic versioning.
 * - Uses DurableOutboxQueue (persist-before-send, ack-only deletion, bounded exponential backoff).
 */
class ChildOfflineStateStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val secureStore = KeystoreEncryptedStore(
        context = appContext,
        prefsName = "fg_v30_child_store",
        keyAlias = "fg_v30_child_master_key"
    )

    val outboxQueue = DurableOutboxQueue(
        persistence = KeystoreOutboxPersistence(secureStore, KEY_DURABLE_OUTBOX)
    )

    private var pinFailedAttempts: Int = 0
    private var pinLockoutUntilElapsedMs: Long = 0L

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<ChildRuntimeUiState> = _state.asStateFlow()

    private fun loadInitialState(): ChildRuntimeUiState {
        val pairedJson = secureStore.getEncryptedString(KEY_PAIRED_IDENTITY)
        val paired = pairedJson?.let { parsePairedIdentity(it) }

        val cloudJson = secureStore.getEncryptedString(KEY_CHILD_CLOUD_SESSION)
        val cloudSession = cloudJson?.let {
            runCatching { ChildDeviceCloudSession.fromJson(JSONObject(it))?.copy(guardianPinHash = "") }.getOrNull()
        }

        val policyJson = secureStore.getEncryptedString(KEY_POLICY_JSON)
        val policy = (policyJson?.let {
            runCatching { OfflinePolicySnapshot.fromJsonObject(JSONObject(it)) }.getOrNull()
        } ?: OfflinePolicySnapshot()).copy(guardianPinHash = "")

        val reqsJson = secureStore.getEncryptedString(KEY_REQUESTS_JSON)
        val requests = reqsJson?.let { parseRequests(it) } ?: emptyList()

        val alertsJson = secureStore.getEncryptedString(KEY_TAMPER_ALERTS)
        val alerts = alertsJson?.let { parseAuditEntries(it) } ?: emptyList()

        val storedReceived = secureStore.getInt(KEY_RECEIVED_POLICY_VER, if (paired != null) policy.version else 0)
        val storedEnforced = secureStore.getInt(KEY_ENFORCED_POLICY_VER, if (paired != null) policy.version else 0)
        val lastSyncMs = secureStore.getLong(KEY_LAST_SUCCESS_SYNC_MS, 0L)
        val privateDns = DeviceOwnerHelper.detectPrivateDnsState(appContext)

        return ChildRuntimeUiState(
            pairedIdentity = paired,
            cloudSession = cloudSession,
            policy = policy,
            receivedPolicyVersion = storedReceived,
            enforcedPolicyVersion = storedEnforced,
            provisioningMode = DeviceOwnerHelper.provisioningMode(appContext),
            keystoreBacked = secureStore.isKeystoreBacked(),
            localIpAddress = null,
            privateDnsActive = privateDns.active,
            privateDnsServer = privateDns.serverName,
            extraTimeRequests = requests,
            activeGrants = anchorGrantsMonotonic(policy.extraTimeGrants),
            tamperAlerts = alerts,
            pendingOutboundAlertsCount = outboxQueue.size(),
            syncDiagnostics = SyncDiagnosticsSnapshot(
                state = if (paired == null) SyncConnectionState.OFFLINE else SyncConnectionState.RECONNECTING,
                lastSuccessfulSyncMs = lastSyncMs,
                pendingOutboxCount = outboxQueue.size(),
                lastReconciledPolicyVersion = storedEnforced
            )
        )
    }

    private fun anchorGrantsMonotonic(grants: List<OfflineExtraTimeGrant>): List<OfflineExtraTimeGrant> {
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        return grants.map { grant ->
            if (grant.monotonicAnchorElapsedMs > 0L) {
                grant
            } else {
                val elapsedAlreadyMs = (nowWall - grant.grantedAtMillis).coerceAtLeast(0L)
                grant.copy(monotonicAnchorElapsedMs = (nowElapsed - elapsedAlreadyMs).coerceAtLeast(1L))
            }
        }
    }

    suspend fun refreshLocalIpAsync(): String? {
        val lanIp = withContext(Dispatchers.IO) {
            OfflineCryptoHelper.getLocalLanIpAddress()
        }
        synchronized(this) {
            if (_state.value.localIpAddress != lanIp) {
                _state.value = _state.value.copy(
                    localIpAddress = lanIp,
                    syncDiagnostics = _state.value.syncDiagnostics.copy(localIpAddress = lanIp ?: "")
                )
            }
        }
        return lanIp
    }

    @Synchronized
    fun updateSyncDiagnostics(transform: (SyncDiagnosticsSnapshot) -> SyncDiagnosticsSnapshot) {
        val cur = _state.value
        val updated = transform(cur.syncDiagnostics).copy(
            pendingOutboxCount = outboxQueue.size(),
            lastReconciledPolicyVersion = cur.enforcedPolicyVersion
        )
        if (updated.lastSuccessfulSyncMs > cur.syncDiagnostics.lastSuccessfulSyncMs) {
            secureStore.putLong(KEY_LAST_SUCCESS_SYNC_MS, updated.lastSuccessfulSyncMs)
        }
        _state.value = cur.copy(
            syncDiagnostics = updated,
            pendingOutboundAlertsCount = outboxQueue.size()
        )
    }

    @Synchronized
    fun resetOutboxBackoff() {
        outboxQueue.resetRetryTimers()
        _state.value = _state.value.copy(
            pendingOutboundAlertsCount = outboxQueue.size(),
            syncDiagnostics = _state.value.syncDiagnostics.copy(pendingOutboxCount = outboxQueue.size())
        )
    }

    fun buildReconciliationHandshake(): ReconciliationHandshake {
        val cur = _state.value
        val paired = cur.pairedIdentity
        return ReconciliationHandshake(
            familyId = paired?.familyId ?: "",
            childId = paired?.childId ?: "",
            deviceId = paired?.deviceId ?: "",
            policyVersion = cur.policy.version,
            policyChecksum = cur.policy.checksumSha256(),
            receivedPolicyVersion = cur.receivedPolicyVersion,
            enforcedPolicyVersion = cur.enforcedPolicyVersion,
            pendingEventIds = outboxQueue.allEntries().map { it.eventId },
            timestampMillis = System.currentTimeMillis()
        )
    }

    @Synchronized
    fun acknowledgeOutboxEvents(eventIds: List<String>) {
        var changed = false
        eventIds.forEach { id ->
            if (outboxQueue.markAcknowledged(id)) changed = true
        }
        if (changed) {
            _state.value = _state.value.copy(
                pendingOutboundAlertsCount = outboxQueue.size(),
                syncDiagnostics = _state.value.syncDiagnostics.copy(pendingOutboxCount = outboxQueue.size())
            )
        }
    }

    @Synchronized
    fun pairWithInvite(invite: PairingInvitePayload): PairedDeviceIdentity {
        val deviceId = _state.value.pairedIdentity?.deviceId ?: "child_${UUID.randomUUID().toString().take(8)}"
        val identity = PairedDeviceIdentity(
            familyId = invite.familyId,
            familyName = invite.familyName,
            childId = invite.childId,
            childName = invite.childName,
            deviceId = deviceId,
            hmacSecretHex = invite.hmacSecretHex,
            parentHostHint = invite.parentHostHint,
            pairedAtMillis = System.currentTimeMillis(),
            policyPublicKeySpkiB64 = invite.policyPublicKeySpkiB64
        )
        secureStore.putEncryptedString(KEY_PAIRED_IDENTITY, serializePairedIdentity(identity))

        val updatedPolicy = _state.value.policy.copy(
            familyId = invite.familyId,
            childId = invite.childId,
            guardianPinHash = ""
        )
        secureStore.putEncryptedString(KEY_POLICY_JSON, updatedPolicy.toJsonObject().toString())

        _state.value = _state.value.copy(
            pairedIdentity = identity,
            policy = updatedPolicy,
            lastSyncMessage = "Paired (AES-256-GCM LAN) with ${invite.familyName} (${invite.childName})"
        )
        return identity
    }

    @Synchronized
    fun applyChildDeviceCloudSession(session: ChildDeviceCloudSession): PairedDeviceIdentity {
        val scrubbedSession = session.copy(guardianPinHash = "")
        secureStore.putEncryptedString(KEY_CHILD_CLOUD_SESSION, scrubbedSession.toJson().toString())
        val existing = _state.value.pairedIdentity
        val secretHex = scrubbedSession.hmacSecretHex.ifBlank {
            existing?.hmacSecretHex ?: OfflineCryptoHelper.generateSecretHex(32)
        }
        val pubKey = scrubbedSession.policyPublicKeySpkiB64.ifBlank { existing?.policyPublicKeySpkiB64 ?: "" }
        val identity = PairedDeviceIdentity(
            familyId = scrubbedSession.familyId,
            familyName = scrubbedSession.familyName,
            childId = scrubbedSession.childId,
            childName = scrubbedSession.childName,
            deviceId = scrubbedSession.deviceId,
            hmacSecretHex = secretHex,
            parentHostHint = existing?.parentHostHint,
            pairedAtMillis = existing?.pairedAtMillis ?: System.currentTimeMillis(),
            policyPublicKeySpkiB64 = pubKey
        )
        secureStore.putEncryptedString(KEY_PAIRED_IDENTITY, serializePairedIdentity(identity))

        val updatedPolicy = _state.value.policy.copy(
            familyId = scrubbedSession.familyId,
            childId = scrubbedSession.childId,
            guardianPinHash = ""
        )
        secureStore.putEncryptedString(KEY_POLICY_JSON, updatedPolicy.toJsonObject().toString())

        _state.value = _state.value.copy(
            pairedIdentity = identity,
            cloudSession = scrubbedSession,
            policy = updatedPolicy,
            lastSyncMessage = "Isolated Cloud Device Bound (${scrubbedSession.familyName} · ${scrubbedSession.childName})"
        )
        return identity
    }

    @Synchronized
    fun updateChildCloudTokens(newToken: String?, newRefreshToken: String?, newExpiresAtMs: Long) {
        val current = _state.value.cloudSession ?: return
        if (newToken.isNullOrBlank()) return
        val updated = current.copy(
            deviceIdToken = newToken,
            deviceRefreshToken = newRefreshToken?.takeIf { it.isNotBlank() } ?: current.deviceRefreshToken,
            idTokenExpiresAtMs = if (newExpiresAtMs > 0L) newExpiresAtMs else current.idTokenExpiresAtMs
        )
        secureStore.putEncryptedString(KEY_CHILD_CLOUD_SESSION, updated.toJson().toString())
        _state.value = _state.value.copy(cloudSession = updated)
    }

    @Synchronized
    fun pairWithManualCode(pairingCode: String, secretHex: String, childName: String): PairedDeviceIdentity {
        val invite = PairingInvitePayload(
            familyId = "fam-${pairingCode.take(4)}",
            familyName = "FamilyGuard Home",
            childId = "child-offline-01",
            childName = childName.ifBlank { "Child Phone" },
            pairingCode = pairingCode,
            hmacSecretHex = secretHex,
            parentHostHint = null,
            createdAtMillis = System.currentTimeMillis(),
            expiresAtMillis = System.currentTimeMillis() + 900_000L
        )
        return pairWithInvite(invite)
    }

    @Synchronized
    fun unpair(reason: String = "Device unpaired cleanly") {
        secureStore.remove(KEY_PAIRED_IDENTITY)
        secureStore.remove(KEY_CHILD_CLOUD_SESSION)
        secureStore.remove(KEY_POLICY_JSON)
        secureStore.remove(KEY_REQUESTS_JSON)
        secureStore.remove(KEY_TAMPER_ALERTS)
        secureStore.remove(KEY_CONSUMED_UNLOCK_NONCES)
        outboxQueue.clear()
        secureStore.putInt(KEY_RECEIVED_POLICY_VER, 0)
        secureStore.putInt(KEY_ENFORCED_POLICY_VER, 0)
        pinFailedAttempts = 0
        pinLockoutUntilElapsedMs = 0L
        _state.value = ChildRuntimeUiState(
            provisioningMode = DeviceOwnerHelper.provisioningMode(appContext),
            keystoreBacked = secureStore.isKeystoreBacked(),
            localIpAddress = _state.value.localIpAddress,
            lastSyncMessage = reason
        )
    }

    /**
     * Phase 4: Paired Child devices NEVER hold a reusable Guardian PIN hash.
     * Protected actions always require a short-lived, single-use ECDSA P-256 Parent-signed unlock token.
     */
    fun requiresParentUnlockAuthorization(): Boolean = _state.value.pairedIdentity != null

    fun hasGuardianPin(): Boolean = requiresParentUnlockAuthorization()

    fun activeGuardianPinHash(): String = ""

    @Synchronized
    fun verifyAndConsumeParentUnlockToken(
        rawToken: String,
        requiredAction: String,
        nowMs: Long = System.currentTimeMillis()
    ): PinVerificationResult {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (pinLockoutUntilElapsedMs > nowElapsed) {
            val remainingSec = ((pinLockoutUntilElapsedMs - nowElapsed) / 1000L).coerceAtLeast(1L)
            return PinVerificationResult(
                verified = false,
                lockedOut = true,
                remainingAttempts = 0,
                lockoutRemainingSeconds = remainingSec,
                reasonCode = "LOCKED_OUT",
                message = "Unlock temporarily locked for ${remainingSec}s after 5 failed attempts."
            )
        }
        val paired = _state.value.pairedIdentity ?: return PinVerificationResult(
            verified = false,
            remainingAttempts = MAX_PIN_ATTEMPTS,
            reasonCode = "NOT_PAIRED",
            message = "Device is not paired."
        )
        val guardianPubKey = paired.policyPublicKeySpkiB64.ifBlank {
            _state.value.cloudSession?.policyPublicKeySpkiB64 ?: ""
        }
        val consumedMap = loadConsumedUnlockNonces(nowMs)
        val result = ChildUnlockTokenCodec.verifyOffline(
            rawToken = rawToken,
            guardianPublicKeySpkiB64 = guardianPubKey,
            expectedFamilyId = paired.familyId,
            expectedChildId = paired.childId,
            expectedDeviceId = paired.deviceId,
            requiredAction = requiredAction,
            consumedNonces = consumedMap.keys,
            nowMs = nowMs
        )
        if (result.valid && result.nonce.isNotBlank()) {
            recordConsumedUnlockNonce(result.nonce, result.expiresAtMs, nowMs)
            pinFailedAttempts = 0
            pinLockoutUntilElapsedMs = 0L
            return PinVerificationResult(
                verified = true,
                remainingAttempts = MAX_PIN_ATTEMPTS,
                reasonCode = result.reasonCode,
                message = result.userMessage
            )
        }
        pinFailedAttempts += 1
        val remaining = (MAX_PIN_ATTEMPTS - pinFailedAttempts).coerceAtLeast(0)
        if (pinFailedAttempts >= MAX_PIN_ATTEMPTS) {
            pinLockoutUntilElapsedMs = nowElapsed + PIN_LOCKOUT_MS
            pinFailedAttempts = 0
            recordTamperAlert(
                action = "UNLOCK_LOCKOUT_TRIGGERED",
                details = "5 failed Parent unlock token attempts detected on ${android.os.Build.MODEL}. Unlock entry locked for 5 minutes.",
                severity = "CRITICAL"
            )
            return PinVerificationResult(
                verified = false,
                lockedOut = true,
                remainingAttempts = 0,
                lockoutRemainingSeconds = PIN_LOCKOUT_MS / 1000L,
                reasonCode = "LOCKED_OUT",
                message = "Unlock temporarily locked for ${PIN_LOCKOUT_MS / 1000L}s after 5 failed attempts. Parent alerted."
            )
        }
        return PinVerificationResult(
            verified = false,
            lockedOut = false,
            remainingAttempts = remaining,
            lockoutRemainingSeconds = 0L,
            reasonCode = result.reasonCode,
            message = "${result.userMessage} ($remaining attempts remaining)."
        )
    }

    private fun loadConsumedUnlockNonces(nowMs: Long): MutableMap<String, Long> {
        val map = LinkedHashMap<String, Long>()
        val raw = secureStore.getEncryptedString(KEY_CONSUMED_UNLOCK_NONCES) ?: return map
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            // Keep consumed nonces at least 24h beyond expiry to defeat minor clock rollback replay
            val retentionFloor = nowMs - 24 * 60 * 60_000L
            while (keys.hasNext()) {
                val nonce = keys.next()
                val exp = obj.optLong(nonce, 0L)
                if (exp >= retentionFloor) {
                    map[nonce] = exp
                }
            }
        } catch (_: Throwable) {
        }
        return map
    }

    private fun recordConsumedUnlockNonce(nonce: String, expiresAtMs: Long, nowMs: Long) {
        val map = loadConsumedUnlockNonces(nowMs)
        map[nonce] = expiresAtMs
        val bounded = map.entries
            .sortedByDescending { it.value }
            .take(MAX_CONSUMED_NONCES)
        val out = JSONObject()
        bounded.forEach { (k, v) -> out.put(k, v) }
        secureStore.putEncryptedString(KEY_CONSUMED_UNLOCK_NONCES, out.toString())
    }

    @Synchronized
    fun recordTamperAlert(action: String, details: String, severity: String = "CRITICAL"): OfflineAuditEntry {
        val entry = OfflineAuditEntry(
            id = "alert_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(5)}",
            actorType = "CHILD_DEVICE",
            action = action,
            severity = severity,
            target = _state.value.pairedIdentity?.childName ?: android.os.Build.MODEL,
            details = details,
            timestampMillis = System.currentTimeMillis()
        )
        val updated = (listOf(entry) + _state.value.tamperAlerts).take(30)
        saveAuditEntries(updated)
        // P0-2 Persist-before-send into DurableOutboxQueue
        outboxQueue.enqueue(
            DurableOutboxEntry(
                eventId = entry.id,
                type = "AUDIT_ALERT",
                payloadJson = entry.toJson().toString(),
                createdAtMs = entry.timestampMillis
            )
        )
        _state.value = _state.value.copy(
            tamperAlerts = updated,
            pendingOutboundAlertsCount = outboxQueue.size(),
            syncDiagnostics = _state.value.syncDiagnostics.copy(pendingOutboxCount = outboxQueue.size())
        )
        return entry
    }

    @Synchronized
    fun applyPolicy(newPolicy: OfflinePolicySnapshot, sourceLabel: String): Boolean {
        if (newPolicy.remoteRevoked) {
            unpair("Device remotely unpaired by Guardian ($sourceLabel)")
            return true
        }
        val current = _state.value.policy
        val paired = _state.value.pairedIdentity

        if (paired != null && newPolicy.version < current.version) {
            return false
        }

        // ADR-003 Asymmetric ECDSA P-256 verification (with HMAC fallback for Web Console continuity)
        val guardianPubKey = paired?.policyPublicKeySpkiB64?.ifBlank {
            _state.value.cloudSession?.policyPublicKeySpkiB64 ?: ""
        } ?: ""
        val fallbackSecret = paired?.hmacSecretHex ?: ""
        val verified = newPolicy.verifyIntegrity(
            guardianPublicKeySpkiB64 = guardianPubKey,
            fallbackHmacSecretHex = fallbackSecret,
            allowLegacyHmacFallback = true
        ) || (
            sourceLabel.contains("Cloud", ignoreCase = true) &&
                newPolicy.policySignature.isBlank() &&
                (newPolicy.policyChecksum.isBlank() || newPolicy.policyChecksum.equals(newPolicy.checksumSha256(), ignoreCase = true))
            )
        if (!verified) {
            recordTamperAlert(
                action = "POLICY_SIGNATURE_INVALID",
                details = "Rejected invalid/tampered policy v${newPolicy.version} (${newPolicy.policyAlgorithm}) from $sourceLabel.",
                severity = "CRITICAL"
            )
            _state.value = _state.value.copy(
                lastSyncMessage = "Policy v${newPolicy.version} rejected: signature mismatch ($sourceLabel)"
            )
            return false
        }

        val anchoredGrants = anchorGrantsMonotonic(newPolicy.extraTimeGrants)
        val finalPolicy = newPolicy.copy(
            guardianPinHash = "",
            extraTimeGrants = anchoredGrants
        )
        secureStore.putEncryptedString(KEY_POLICY_JSON, finalPolicy.toJsonObject().toString())
        secureStore.putInt(KEY_RECEIVED_POLICY_VER, finalPolicy.version)

        val activeGrants = anchoredGrants.filter { isGrantStillActive(it) }
        val updatedRequests = _state.value.extraTimeRequests.map { req ->
            val matchedGrant = activeGrants.any { it.packageName == req.packageName || it.packageName == null }
            if (req.status == "PENDING" && matchedGrant) req.copy(status = "APPROVED") else req
        }
        saveRequests(updatedRequests)

        _state.value = _state.value.copy(
            policy = finalPolicy,
            receivedPolicyVersion = finalPolicy.version,
            activeGrants = activeGrants,
            extraTimeRequests = updatedRequests,
            lastSyncMessage = "Verified & received policy v${finalPolicy.version} ($sourceLabel)"
        )
        return true
    }

    @Synchronized
    fun markPolicyEnforced(version: Int) {
        if (version <= 0) return
        if (_state.value.enforcedPolicyVersion != version) {
            secureStore.putInt(KEY_ENFORCED_POLICY_VER, version)
            _state.value = _state.value.copy(
                enforcedPolicyVersion = version,
                syncDiagnostics = _state.value.syncDiagnostics.copy(lastReconciledPolicyVersion = version),
                lastSyncMessage = "Enforcing policy v$version (${_state.value.provisioningMode})"
            )
        }
    }

    @Synchronized
    fun recordDnsEvaluation(event: OfflineDnsEvent, allowed: Boolean) {
        val current = _state.value
        val updatedEvents = (listOf(event) + current.dnsEvents).take(40)
        _state.value = current.copy(
            dnsQueriesIntercepted = current.dnsQueriesIntercepted + 1L,
            dnsQueriesBlocked = current.dnsQueriesBlocked + if (allowed) 0L else 1L,
            dnsEvents = updatedEvents
        )
    }

    @Synchronized
    fun updateUsageAndPermissions(
        usageStatsGranted: Boolean,
        overlayGranted: Boolean,
        vpnPrepared: Boolean,
        vpnRunning: Boolean,
        monitorRunning: Boolean,
        batteryUnoptimized: Boolean,
        batteryPercent: Int,
        charging: Boolean = false,
        privateDnsActive: Boolean = false,
        privateDnsServer: String = "",
        provisioningMode: String = DeviceOwnerHelper.provisioningMode(appContext),
        todayTotalUsedMinutes: Int,
        topAppsUsage: List<OfflineAppUsageStat>,
        installedApps: List<OfflineInstalledApp>? = null
    ) {
        val cur = _state.value
        _state.value = cur.copy(
            localIpAddress = OfflineCryptoHelper.getLocalLanIpAddress() ?: cur.localIpAddress,
            provisioningMode = provisioningMode,
            usageStatsGranted = usageStatsGranted,
            overlayGranted = overlayGranted,
            vpnPrepared = vpnPrepared,
            vpnRunning = vpnRunning,
            monitorRunning = monitorRunning,
            batteryUnoptimized = batteryUnoptimized,
            batteryPercent = batteryPercent,
            charging = charging,
            privateDnsActive = privateDnsActive,
            privateDnsServer = privateDnsServer,
            todayTotalUsedMinutes = todayTotalUsedMinutes,
            topAppsUsage = topAppsUsage,
            installedApps = installedApps ?: cur.installedApps
        )
    }

    @Synchronized
    fun updateVpnRunning(running: Boolean) {
        _state.value = _state.value.copy(vpnRunning = running)
    }

    @Synchronized
    fun updateMonitorRunning(running: Boolean) {
        _state.value = _state.value.copy(monitorRunning = running)
    }

    @Synchronized
    fun updateSyncStatusMessage(message: String) {
        _state.value = _state.value.copy(lastSyncMessage = message)
    }

    @Synchronized
    fun submitExtraTimeRequest(packageName: String, appName: String, requestedMinutes: Int, reason: String?): OfflineExtraTimeRequest {
        val now = System.currentTimeMillis()
        val existing = _state.value.extraTimeRequests.firstOrNull {
            it.packageName == packageName && it.status == "PENDING" && it.expiresAtMillis > now
        }
        if (existing != null) return existing

        val request = OfflineExtraTimeRequest(
            requestId = "req_${UUID.randomUUID().toString().take(8)}",
            packageName = packageName,
            appName = appName,
            requestedMinutes = requestedMinutes,
            reason = reason,
            status = "PENDING",
            requestedAtMillis = now,
            expiresAtMillis = now + 15 * 60 * 1000L
        )
        val list = listOf(request) + _state.value.extraTimeRequests.take(20)
        saveRequests(list)
        // P0-2 Persist-before-send into DurableOutboxQueue
        outboxQueue.enqueue(
            DurableOutboxEntry(
                eventId = request.requestId,
                type = "EXTRA_TIME_REQUEST",
                payloadJson = request.toJson().toString(),
                createdAtMs = now
            )
        )
        _state.value = _state.value.copy(
            extraTimeRequests = list,
            pendingOutboundAlertsCount = outboxQueue.size(),
            syncDiagnostics = _state.value.syncDiagnostics.copy(pendingOutboxCount = outboxQueue.size()),
            lastSyncMessage = "Queued +$requestedMinutes min request for $appName"
        )
        return request
    }

    @Synchronized
    fun applyExtraTimeDecision(
        requestId: String?,
        approved: Boolean,
        packageName: String?,
        minutesGranted: Int
    ) {
        val now = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val updatedRequests = _state.value.extraTimeRequests.map { req ->
            if (requestId != null && req.requestId == requestId) {
                req.copy(status = if (approved) "APPROVED" else "REJECTED")
            } else {
                req
            }
        }
        saveRequests(updatedRequests)

        val currentGrants = _state.value.activeGrants.filter { isGrantStillActive(it) }.toMutableList()
        if (approved && minutesGranted > 0) {
            currentGrants.add(
                OfflineExtraTimeGrant(
                    grantId = "grant_${UUID.randomUUID().toString().take(8)}",
                    packageName = packageName,
                    minutesGranted = minutesGranted,
                    grantedAtMillis = now,
                    expiresAtMillis = now + minutesGranted * 60_000L,
                    monotonicAnchorElapsedMs = nowElapsed
                )
            )
        }

        val updatedPolicy = _state.value.policy.copy(extraTimeGrants = currentGrants)
        secureStore.putEncryptedString(KEY_POLICY_JSON, updatedPolicy.toJsonObject().toString())

        _state.value = _state.value.copy(
            extraTimeRequests = updatedRequests,
            activeGrants = currentGrants,
            policy = updatedPolicy,
            lastSyncMessage = if (approved) "Approved +$minutesGranted min bonus (monotonic timer)" else "Extra-time request rejected"
        )
    }

    /**
     * Reconciles Cloud Firestore extra-time decisions (APPROVED, DENIED) and Parent direct bonus grants
     * (GRANTED_DIRECT) idempotently over the internet.
     */
    @Synchronized
    fun reconcileCloudRequests(cloudRequests: List<OfflineExtraTimeRequest>) {
        if (cloudRequests.isEmpty()) return
        val now = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val existingById = _state.value.extraTimeRequests.associateBy { it.requestId }.toMutableMap()
        val currentGrants = _state.value.activeGrants.filter { isGrantStillActive(it) }.toMutableList()
        val existingGrantIds = currentGrants.map { it.grantId }.toMutableSet()
        var newlyGrantedLabel: String? = null

        for (cloudReq in cloudRequests) {
            val normalizedStatus = if (cloudReq.status.equals("DENIED", ignoreCase = true)) "REJECTED" else cloudReq.status
            existingById[cloudReq.requestId] = cloudReq.copy(status = normalizedStatus)

            val isPositiveGrant = cloudReq.status.equals("APPROVED", ignoreCase = true) ||
                cloudReq.status.equals("GRANTED_DIRECT", ignoreCase = true)
            val grantExpiry = cloudReq.requestedAtMillis + cloudReq.requestedMinutes.coerceAtLeast(5) * 60_000L
            val deterministicGrantId = "cloud_req_${cloudReq.requestId}"

            if (isPositiveGrant && grantExpiry > now && !existingGrantIds.contains(deterministicGrantId)) {
                val targetPkg = cloudReq.packageName.takeIf { it.isNotBlank() && it != "device.all" }
                val remainingMins = (((grantExpiry - now) + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
                currentGrants.add(
                    OfflineExtraTimeGrant(
                        grantId = deterministicGrantId,
                        packageName = targetPkg,
                        minutesGranted = remainingMins,
                        grantedAtMillis = now,
                        expiresAtMillis = grantExpiry,
                        monotonicAnchorElapsedMs = nowElapsed
                    )
                )
                existingGrantIds.add(deterministicGrantId)
                newlyGrantedLabel = "+${cloudReq.requestedMinutes}m ${cloudReq.appName} (Cloud)"
            }
        }

        val mergedRequests = existingById.values.sortedByDescending { it.requestedAtMillis }.take(30)
        saveRequests(mergedRequests)
        val updatedPolicy = _state.value.policy.copy(extraTimeGrants = currentGrants)
        secureStore.putEncryptedString(KEY_POLICY_JSON, updatedPolicy.toJsonObject().toString())

        _state.value = _state.value.copy(
            extraTimeRequests = mergedRequests,
            activeGrants = currentGrants,
            policy = updatedPolicy,
            lastSyncMessage = newlyGrantedLabel?.let { "Parent granted $it" } ?: _state.value.lastSyncMessage
        )
    }

    fun getRemainingBonusMinutes(packageName: String): Int {
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        return _state.value.activeGrants
            .filter { grant ->
                (grant.packageName == null || grant.packageName == packageName) && isGrantStillActive(grant)
            }
            .sumOf { grant ->
                val elapsedMinutes = if (grant.monotonicAnchorElapsedMs > 0L) {
                    ((nowElapsed - grant.monotonicAnchorElapsedMs) / 60_000L).toInt().coerceAtLeast(0)
                } else {
                    ((nowWall - grant.grantedAtMillis) / 60_000L).toInt().coerceAtLeast(0)
                }
                (grant.minutesGranted - elapsedMinutes).coerceAtLeast(0)
            }
    }

    private fun isGrantStillActive(grant: OfflineExtraTimeGrant): Boolean {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (grant.monotonicAnchorElapsedMs > 0L) {
            val elapsedMin = (nowElapsed - grant.monotonicAnchorElapsedMs) / 60_000L
            return elapsedMin < grant.minutesGranted
        }
        return grant.expiresAtMillis > System.currentTimeMillis()
    }

    private fun saveRequests(list: List<OfflineExtraTimeRequest>) {
        val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
        secureStore.putEncryptedString(KEY_REQUESTS_JSON, arr.toString())
    }

    private fun parseRequests(raw: String): List<OfflineExtraTimeRequest> {
        return try {
            val arr = JSONArray(raw)
            buildList { for (i in 0 until arr.length()) add(OfflineExtraTimeRequest.fromJson(arr.getJSONObject(i))) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveAuditEntries(list: List<OfflineAuditEntry>) {
        val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
        secureStore.putEncryptedString(KEY_TAMPER_ALERTS, arr.toString())
    }

    private fun parseAuditEntries(raw: String): List<OfflineAuditEntry> {
        return try {
            val arr = JSONArray(raw)
            buildList { for (i in 0 until arr.length()) add(OfflineAuditEntry.fromJson(arr.getJSONObject(i))) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun serializePairedIdentity(id: PairedDeviceIdentity): String {
        return JSONObject().apply {
            put("familyId", id.familyId)
            put("familyName", id.familyName)
            put("childId", id.childId)
            put("childName", id.childName)
            put("deviceId", id.deviceId)
            put("hmacSecretHex", id.hmacSecretHex)
            if (id.parentHostHint != null) put("parentHostHint", id.parentHostHint)
            put("pairedAtMillis", id.pairedAtMillis)
            if (id.policyPublicKeySpkiB64.isNotBlank()) put("pub", id.policyPublicKeySpkiB64)
        }.toString()
    }

    private fun parsePairedIdentity(raw: String): PairedDeviceIdentity? {
        return try {
            val obj = JSONObject(raw)
            PairedDeviceIdentity(
                familyId = obj.getString("familyId"),
                familyName = obj.optString("familyName", "FamilyGuard"),
                childId = obj.getString("childId"),
                childName = obj.optString("childName", "Child"),
                deviceId = obj.getString("deviceId"),
                hmacSecretHex = obj.getString("hmacSecretHex"),
                parentHostHint = obj.optString("parentHostHint").takeIf { it.isNotBlank() },
                pairedAtMillis = obj.optLong("pairedAtMillis", System.currentTimeMillis()),
                policyPublicKeySpkiB64 = obj.optString("pub", "")
            )
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val KEY_PAIRED_IDENTITY = "paired_identity_v30"
        private const val KEY_CHILD_CLOUD_SESSION = "child_device_cloud_session_v30"
        private const val KEY_POLICY_JSON = "policy_json_v30"
        private const val KEY_REQUESTS_JSON = "requests_json_v30"
        private const val KEY_TAMPER_ALERTS = "tamper_alerts_v30"
        private const val KEY_DURABLE_OUTBOX = "child_durable_outbox_v30"
        private const val KEY_RECEIVED_POLICY_VER = "received_policy_version_v30"
        private const val KEY_ENFORCED_POLICY_VER = "enforced_policy_version_v30"
        private const val KEY_LAST_SUCCESS_SYNC_MS = "last_success_sync_ms_v30"
        private const val KEY_CONSUMED_UNLOCK_NONCES = "consumed_unlock_nonces_v31"

        private const val MAX_PIN_ATTEMPTS = 5
        private const val PIN_LOCKOUT_MS = 5 * 60_000L
        private const val MAX_CONSUMED_NONCES = 100

        @Volatile
        private var instance: ChildOfflineStateStore? = null

        fun getInstance(context: Context): ChildOfflineStateStore {
            return instance ?: synchronized(this) {
                instance ?: ChildOfflineStateStore(context).also { instance = it }
            }
        }
    }
}
