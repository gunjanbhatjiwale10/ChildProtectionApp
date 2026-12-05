package com.familyguard.app.parent.offline

import android.content.Context
import com.familyguard.core.components.EnforcementStatus
import com.familyguard.core.offline.AsymmetricPolicySigner
import com.familyguard.core.offline.ChildAgeBand
import com.familyguard.core.offline.ChildCloudSyncState
import com.familyguard.core.offline.ChildPairingPayload
import com.familyguard.core.offline.ChildRosterReconciler
import com.familyguard.core.offline.ChildUnlockTokenCodec
import com.familyguard.core.offline.CloudChildRecord
import com.familyguard.core.offline.CloudDeviceStatus
import com.familyguard.core.offline.CloudSyncSession
import com.familyguard.core.offline.DiagnosticScrubber
import com.familyguard.core.offline.DomainRuleImportExportHelper
import com.familyguard.core.offline.DomainRuleImportResult
import com.familyguard.core.offline.DurableOutboxEntry
import com.familyguard.core.offline.DurableOutboxQueue
import com.familyguard.core.offline.FamilyGovernanceConstants
import com.familyguard.core.offline.FeedbackRecord
import com.familyguard.core.offline.GuardianNotificationPrefs
import com.familyguard.core.offline.IpLegalNotice
import com.familyguard.core.offline.KeystoreEncryptedStore
import com.familyguard.core.offline.KeystoreOutboxPersistence
import com.familyguard.core.offline.LocalChildRosterSnapshot
import com.familyguard.core.offline.OfflineAppRule
import com.familyguard.core.offline.OfflineAuditEntry
import com.familyguard.core.offline.OfflineChildTelemetry
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflineExtraTimeGrant
import com.familyguard.core.offline.OfflineExtraTimeRequest
import com.familyguard.core.offline.OfflinePolicySnapshot
import com.familyguard.core.offline.OfflineScheduleWindow
import com.familyguard.core.offline.PairingInvitePayload
import com.familyguard.core.offline.ParentCloudSession
import com.familyguard.core.offline.ParentSignedUnlockToken
import com.familyguard.core.offline.PolicyHistoryEntry
import com.familyguard.core.offline.SanitizedDiagnosticPayload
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

data class ManagedChildEntry(
    val childId: String,
    val displayName: String,
    val ageBand: String = "9_TO_12",
    val avatarId: String = "avatar_default",
    val status: String = FamilyGovernanceConstants.CHILD_ACTIVE,
    val policy: OfflinePolicySnapshot,
    val childHostIp: String = "",
    val childPort: Int = OfflineCryptoHelper.PEER_SYNC_PORT,
    val lastAppliedChildVersion: Int = 0,
    val receivedPolicyVersion: Int = 0,
    val enforcedPolicyVersion: Int = 0,
    val pendingCloudPublish: Boolean = false,
    val cloudSyncState: ChildCloudSyncState = ChildCloudSyncState.SYNCED,
    val localModifiedAtMillis: Long = 0L,
    val lastCloudUpdatedAtMillis: Long = 0L,
    val hasMetadataConflict: Boolean = false,
    val lastChangeSummary: String = "Policy initialized",
    val pendingRollbackFromVersion: Int = 0,
    val telemetry: OfflineChildTelemetry? = null
) {
    val isArchived: Boolean get() = status == FamilyGovernanceConstants.CHILD_ARCHIVED

    fun toRosterSnapshot(): LocalChildRosterSnapshot = LocalChildRosterSnapshot(
        childId = childId,
        displayName = displayName,
        ageBand = ageBand,
        avatarId = avatarId,
        status = status,
        policy = policy,
        cloudSyncState = cloudSyncState,
        pendingCloudPublish = pendingCloudPublish,
        localModifiedAtMillis = localModifiedAtMillis,
        lastCloudUpdatedAtMillis = lastCloudUpdatedAtMillis,
        hasMetadataConflict = hasMetadataConflict
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("childId", childId)
        put("displayName", displayName)
        put("ageBand", ageBand)
        put("avatarId", avatarId)
        put("status", status)
        put("policy", policy.toJsonObject())
        put("childHostIp", childHostIp)
        put("childPort", childPort)
        put("lastAppliedChildVersion", lastAppliedChildVersion)
        put("receivedPolicyVersion", receivedPolicyVersion)
        put("enforcedPolicyVersion", enforcedPolicyVersion)
        put("pendingCloudPublish", pendingCloudPublish)
        put("cloudSyncState", cloudSyncState.wireValue)
        put("localModifiedAtMillis", localModifiedAtMillis)
        put("lastCloudUpdatedAtMillis", lastCloudUpdatedAtMillis)
        put("hasMetadataConflict", hasMetadataConflict)
        put("lastChangeSummary", lastChangeSummary)
        put("pendingRollbackFromVersion", pendingRollbackFromVersion)
        if (telemetry != null) put("telemetry", telemetry.toJsonObject())
    }

    companion object {
        fun fromJson(obj: JSONObject): ManagedChildEntry {
            val applied = obj.optInt("lastAppliedChildVersion", 0)
            val rawStatus = obj.optString("status", FamilyGovernanceConstants.CHILD_ACTIVE)
            val safeStatus = if (rawStatus == FamilyGovernanceConstants.CHILD_ARCHIVED) {
                FamilyGovernanceConstants.CHILD_ARCHIVED
            } else {
                FamilyGovernanceConstants.CHILD_ACTIVE
            }
            return ManagedChildEntry(
                childId = obj.getString("childId"),
                displayName = obj.optString("displayName", "Child"),
                ageBand = obj.optString("ageBand", "9_TO_12"),
                avatarId = obj.optString("avatarId", "avatar_default"),
                status = safeStatus,
                policy = OfflinePolicySnapshot.fromJsonObject(obj.getJSONObject("policy")),
                childHostIp = obj.optString("childHostIp", ""),
                childPort = obj.optInt("childPort", OfflineCryptoHelper.PEER_SYNC_PORT),
                lastAppliedChildVersion = applied,
                receivedPolicyVersion = obj.optInt("receivedPolicyVersion", applied),
                enforcedPolicyVersion = obj.optInt("enforcedPolicyVersion", applied),
                pendingCloudPublish = obj.optBoolean("pendingCloudPublish", false),
                cloudSyncState = ChildCloudSyncState.fromWire(obj.optString("cloudSyncState", "SYNCED")),
                localModifiedAtMillis = obj.optLong("localModifiedAtMillis", 0L),
                lastCloudUpdatedAtMillis = obj.optLong("lastCloudUpdatedAtMillis", 0L),
                hasMetadataConflict = obj.optBoolean("hasMetadataConflict", false),
                lastChangeSummary = obj.optString("lastChangeSummary", "Policy updated"),
                pendingRollbackFromVersion = obj.optInt("pendingRollbackFromVersion", 0),
                telemetry = obj.optJSONObject("telemetry")?.let {
                    try {
                        OfflineChildTelemetry.fromJsonObject(it)
                    } catch (_: Throwable) {
                        null
                    }
                }
            )
        }
    }
}

data class ParentAppUiState(
    val onboardingCompleted: Boolean = false,
    val dpdpConsentAccepted: Boolean = false,
    val dpdpConsentTimestampMillis: Long = 0L,
    val guardianPinHash: String = "",
    val parentCloudSession: ParentCloudSession? = null,
    val keystoreBacked: Boolean = false,
    val familyId: String,
    val familyName: String,
    val children: List<ManagedChildEntry>,
    val selectedChildId: String,
    val invite: PairingInvitePayload,
    val activeChildPairingPayload: ChildPairingPayload? = null,
    val cloudDevices: List<CloudDeviceStatus> = emptyList(),
    val cloudRequests: List<OfflineExtraTimeRequest> = emptyList(),
    val policyHistory: List<PolicyHistoryEntry> = emptyList(),
    val auditLogs: List<OfflineAuditEntry> = emptyList(),
    val guardianPublicKeySpkiB64: String = "",
    val syncDiagnostics: SyncDiagnosticsSnapshot = SyncDiagnosticsSnapshot(),
    val pendingConflictRemotePolicy: OfflinePolicySnapshot? = null,
    val lastSyncedCloudPolicyVersion: Int = 0,
    val notificationPrefs: GuardianNotificationPrefs = GuardianNotificationPrefs(),
    val planTier: String = "FREE_STARTER",
    val feedbackHistory: List<FeedbackRecord> = emptyList(),
    val syncStatusMessage: String = "v3.1 Hybrid Ready (Zero-Cost Starter Tier)",
    val lastSyncedAtMillis: Long? = null
) {
    val activeChild: ManagedChildEntry
        get() = children.find { it.childId == selectedChildId } ?: children.first()

    val mergedRequests: List<OfflineExtraTimeRequest>
        get() {
            val byId = LinkedHashMap<String, OfflineExtraTimeRequest>()
            cloudRequests.forEach { byId[it.requestId] = it }
            telemetry?.pendingRequests?.forEach { lanReq ->
                if (!byId.containsKey(lanReq.requestId)) {
                    byId[lanReq.requestId] = lanReq
                }
            }
            return byId.values.sortedByDescending { it.requestedAtMillis }
        }

    val childId: String get() = activeChild.childId
    val childName: String get() = activeChild.displayName
    val policy: OfflinePolicySnapshot get() = activeChild.policy
    val childHostIp: String get() = activeChild.childHostIp
    val childPort: Int get() = activeChild.childPort
    val lastAppliedChildVersion: Int get() = activeChild.lastAppliedChildVersion
    val receivedPolicyVersion: Int get() = maxOf(activeChild.receivedPolicyVersion, activeCloudDevice?.receivedPolicyVersion ?: 0)
    val enforcedPolicyVersion: Int get() = maxOf(activeChild.enforcedPolicyVersion, activeCloudDevice?.enforcedPolicyVersion ?: 0)
    val telemetry: OfflineChildTelemetry? get() = activeChild.telemetry

    val activeCloudDevice: CloudDeviceStatus?
        get() = cloudDevices.firstOrNull { it.childId == selectedChildId && it.status != "REVOKED" }

    val connectivityLabel: String
        get() {
            val now = System.currentTimeMillis()
            val dev = activeCloudDevice
            if (dev != null && dev.lastSeenAtMillis > 0L) {
                val ageMs = now - dev.lastSeenAtMillis
                return when {
                    ageMs <= 10 * 60_000L -> "Cloud Online"
                    else -> "Heartbeat Missing (>10m)"
                }
            }
            if (childHostIp.isNotBlank() && lastSyncedAtMillis != null && (now - lastSyncedAtMillis) <= 10 * 60_000L) {
                return "Encrypted LAN Connected"
            }
            return if (parentCloudSession != null) "Cloud Linked · Awaiting Child" else "Offline / LAN Standby"
        }

    val isHeartbeatMissing: Boolean
        get() {
            val dev = activeCloudDevice ?: return false
            return dev.lastSeenAtMillis > 0L && (System.currentTimeMillis() - dev.lastSeenAtMillis) > 10 * 60_000L
        }

    val isPrivateDnsRiskActive: Boolean
        get() = (telemetry?.privateDnsActive == true) || (activeCloudDevice?.privateDnsActive == true)

    val activeProvisioningMode: String
        get() = activeCloudDevice?.provisioningMode ?: telemetry?.provisioningMode ?: "STANDARD_COMPANION"

    val enforcementStatus: EnforcementStatus
        get() {
            val tel = telemetry
            val dev = activeCloudDevice
            val healthy = when {
                dev != null -> dev.usageAccessGranted && dev.overlayGranted && dev.status != "DEGRADED"
                tel != null -> tel.usageAccessGranted && tel.overlayGranted
                else -> true
            }
            return when {
                !healthy -> EnforcementStatus.DEGRADED
                enforcedPolicyVersion >= policy.version && enforcedPolicyVersion > 0 -> EnforcementStatus.ENFORCED
                receivedPolicyVersion > 0 || lastAppliedChildVersion > 0 -> EnforcementStatus.PENDING
                else -> EnforcementStatus.CONFIGURED
            }
        }
}

class ParentOfflineStateStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val secureStore = KeystoreEncryptedStore(
        context = appContext,
        prefsName = "fg_v30_parent_store",
        keyAlias = "fg_v30_parent_master_key"
    )
    private val outboxQueue = DurableOutboxQueue(
        persistence = KeystoreOutboxPersistence(secureStore, "parent_durable_outbox_v30")
    )

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<ParentAppUiState> = _state.asStateFlow()

    companion object {
        private const val KEY_ONBOARDED = "onboarding_completed_v2"
        private const val KEY_DPDP_ACCEPTED = "dpdp_consent_accepted"
        private const val KEY_DPDP_TS = "dpdp_consent_ts"
        private const val KEY_GUARDIAN_PIN_HASH = "guardian_pin_hash"
        private const val KEY_PARENT_CLOUD_SESSION = "parent_cloud_session_v21"
        private const val KEY_LEGACY_CLOUD_SESSION = "cloud_session_json"
        private const val KEY_FAMILY_ID = "family_id"
        private const val KEY_FAMILY_NAME = "family_name"
        private const val KEY_PAIRING_CODE = "pairing_code"
        private const val KEY_CHILDREN_JSON = "children_roster_v2"
        private const val KEY_SELECTED_CHILD_ID = "selected_child_id"
        private const val KEY_AUDIT_LOGS = "audit_logs_v2"
        private const val KEY_POLICY_HISTORY = "policy_history_v21"
        private const val KEY_NOTIFICATION_PREFS = "guardian_notification_prefs_v3"
        private const val KEY_FEEDBACK_HISTORY = "feedback_history_v31"

        private const val LEGACY_CHILD_ID = "child_id"
        private const val LEGACY_CHILD_NAME = "child_name"
        private const val LEGACY_POLICY_JSON = "policy_json"
        private const val LEGACY_CHILD_HOST = "child_host_ip"

        val MANDATORY_WEB_CATEGORIES = setOf("ADULT", "GAMBLING", "MALWARE_PHISHING", "WEAPONS")
        val OPTIONAL_WEB_CATEGORIES = listOf("SOCIAL_MEDIA", "GAMING", "STREAMING")

        @Volatile
        private var instance: ParentOfflineStateStore? = null

        fun getInstance(context: Context): ParentOfflineStateStore {
            return instance ?: synchronized(this) {
                instance ?: ParentOfflineStateStore(context).also { instance = it }
            }
        }
    }

    private fun loadInitialState(): ParentAppUiState {
        val code = secureStore.getPlainString(KEY_PAIRING_CODE)
            ?: OfflineCryptoHelper.generateSixDigitCode().also {
                secureStore.putPlainString(KEY_PAIRING_CODE, it)
            }
        val familyId = secureStore.getPlainString(KEY_FAMILY_ID)
            ?: "fam-${code.take(4)}".also { secureStore.putPlainString(KEY_FAMILY_ID, it) }
        val familyName = secureStore.getPlainString(KEY_FAMILY_NAME, "FamilyGuard Home") ?: "FamilyGuard Home"
        val pinHash = secureStore.getEncryptedString(KEY_GUARDIAN_PIN_HASH, "") ?: ""
        val onboarded = secureStore.getBoolean(KEY_ONBOARDED, false)
        val dpdpAccepted = secureStore.getBoolean(KEY_DPDP_ACCEPTED, false)
        val dpdpTs = secureStore.getLong(KEY_DPDP_TS, 0L)

        val parentSession = loadParentCloudSession(code)
        val children = loadChildrenRoster(familyId, pinHash)
        val selectedId = secureStore.getPlainString(KEY_SELECTED_CHILD_ID)
            ?.takeIf { id -> children.any { it.childId == id } }
            ?: children.first().childId

        val active = children.first { it.childId == selectedId }
        val hmacSecret = parentSession?.hmacSecretHex?.takeIf { it.isNotBlank() }
            ?: OfflineCryptoHelper.sha256Hex("FG-OFFLINE-PIN-$code")
        val invite = buildInvite(
            familyId = familyId,
            familyName = familyName,
            childId = active.childId,
            childName = active.displayName,
            pairingCode = code,
            hmacSecretHex = hmacSecret,
            guardianPinHash = pinHash,
            hostHint = null
        )

        val audits = secureStore.getEncryptedString(KEY_AUDIT_LOGS)?.let { raw ->
            try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) add(OfflineAuditEntry.fromJson(arr.getJSONObject(i)))
                }
            } catch (_: Throwable) {
                emptyList()
            }
        } ?: emptyList()

        val history = secureStore.getEncryptedString(KEY_POLICY_HISTORY)?.let { raw ->
            try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) add(PolicyHistoryEntry.fromJson(arr.getJSONObject(i)))
                }
            } catch (_: Throwable) {
                emptyList()
            }
        } ?: emptyList()

        val guardianPubKey = AsymmetricPolicySigner.getOrCreateGuardianPublicKeySpkiB64()
        val effectiveSession = parentSession?.let {
            if (it.policyPublicKeySpkiB64.isBlank() && guardianPubKey.isNotBlank()) {
                it.copy(policyPublicKeySpkiB64 = guardianPubKey)
            } else it
        }

        val savedNotifPrefs = secureStore.getEncryptedString(KEY_NOTIFICATION_PREFS)?.let { raw ->
            try {
                GuardianNotificationPrefs.fromJson(JSONObject(raw))
            } catch (_: Throwable) {
                GuardianNotificationPrefs()
            }
        } ?: GuardianNotificationPrefs()

        val savedFeedback = secureStore.getEncryptedString(KEY_FEEDBACK_HISTORY)?.let { raw ->
            try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) add(FeedbackRecord.fromJson(arr.getJSONObject(i)))
                }
            } catch (_: Throwable) {
                emptyList()
            }
        } ?: emptyList()

        return ParentAppUiState(
            onboardingCompleted = onboarded,
            dpdpConsentAccepted = dpdpAccepted,
            dpdpConsentTimestampMillis = dpdpTs,
            guardianPinHash = pinHash,
            parentCloudSession = effectiveSession,
            keystoreBacked = secureStore.isKeystoreBacked(),
            familyId = familyId,
            familyName = familyName,
            children = children,
            selectedChildId = selectedId,
            invite = invite,
            policyHistory = history,
            auditLogs = audits,
            guardianPublicKeySpkiB64 = guardianPubKey,
            notificationPrefs = savedNotifPrefs,
            planTier = "FREE_STARTER",
            feedbackHistory = savedFeedback,
            syncDiagnostics = SyncDiagnosticsSnapshot(
                state = if (outboxQueue.size() > 0) SyncConnectionState.RECONNECTING else SyncConnectionState.OFFLINE,
                pendingOutboxCount = outboxQueue.size(),
                activeTransport = if (effectiveSession != null) "HYBRID" else "LAN",
                lastReconciledPolicyVersion = active.policy.version
            ),
            lastSyncedCloudPolicyVersion = active.policy.version
        )
    }

    private fun loadParentCloudSession(fallbackCode: String): ParentCloudSession? {
        secureStore.getEncryptedString(KEY_PARENT_CLOUD_SESSION)?.let { raw ->
            try {
                return ParentCloudSession.fromJson(JSONObject(raw))
            } catch (_: Throwable) {
            }
        }
        // Seamless v2.0 migration
        secureStore.getEncryptedString(KEY_LEGACY_CLOUD_SESSION)?.let { raw ->
            try {
                val legacy = CloudSyncSession.fromJson(JSONObject(raw)) ?: return null
                return ParentCloudSession(
                    projectId = legacy.projectId,
                    databaseId = legacy.databaseId,
                    apiKey = "",
                    familyId = legacy.familyId,
                    familyName = legacy.familyName,
                    ownerUid = legacy.ownerUid,
                    childId = legacy.childId,
                    childName = legacy.childName,
                    syncCode = legacy.syncCode,
                    hmacSecretHex = OfflineCryptoHelper.sha256Hex("FG-OFFLINE-PIN-$fallbackCode"),
                    guardianPinHash = legacy.guardianPinHash,
                    refreshToken = "",
                    idToken = legacy.idToken
                )
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun loadChildrenRoster(familyId: String, pinHash: String): List<ManagedChildEntry> {
        val rawRoster = secureStore.getEncryptedString(KEY_CHILDREN_JSON)
        if (!rawRoster.isNullOrBlank()) {
            try {
                val arr = JSONArray(rawRoster)
                val list = buildList {
                    for (i in 0 until arr.length()) add(ManagedChildEntry.fromJson(arr.getJSONObject(i)))
                }
                if (list.isNotEmpty()) return list
            } catch (_: Throwable) {
            }
        }

        val legacyChildId = secureStore.getPlainString(LEGACY_CHILD_ID, "child-offline-01") ?: "child-offline-01"
        val legacyChildName = secureStore.getPlainString(LEGACY_CHILD_NAME, "Aarav") ?: "Aarav"
        val legacyHost = secureStore.getPlainString(LEGACY_CHILD_HOST, "") ?: ""
        val legacyPolicy = secureStore.getEncryptedString(LEGACY_POLICY_JSON)?.let { raw ->
            try {
                OfflinePolicySnapshot.fromJsonObject(JSONObject(raw)).copy(guardianPinHash = "")
            } catch (_: Throwable) {
                null
            }
        } ?: OfflinePolicySnapshot(familyId = familyId, childId = legacyChildId, guardianPinHash = "")

        val initial = listOf(
            ManagedChildEntry(
                childId = legacyChildId,
                displayName = legacyChildName,
                ageBand = "9_TO_12",
                policy = legacyPolicy,
                childHostIp = legacyHost
            )
        )
        persistChildren(initial)
        return initial
    }

    private fun buildInvite(
        familyId: String,
        familyName: String,
        childId: String,
        childName: String,
        pairingCode: String,
        hmacSecretHex: String = OfflineCryptoHelper.sha256Hex("FG-OFFLINE-PIN-$pairingCode"),
        @Suppress("UNUSED_PARAMETER") guardianPinHash: String = "",
        hostHint: String? = _state.value.invite.parentHostHint
    ): PairingInvitePayload {
        val now = System.currentTimeMillis()
        val pubKey = AsymmetricPolicySigner.getOrCreateGuardianPublicKeySpkiB64()
        return PairingInvitePayload(
            version = 3,
            familyId = familyId,
            familyName = familyName,
            childId = childId,
            childName = childName,
            pairingCode = pairingCode,
            hmacSecretHex = hmacSecretHex,
            parentHostHint = hostHint,
            guardianPinHash = "",
            createdAtMillis = now,
            expiresAtMillis = now + 24 * 60 * 60 * 1000L,
            policyPublicKeySpkiB64 = pubKey
        )
    }

    suspend fun refreshLocalIpAsync() {
        val lanIp = withContext(Dispatchers.IO) {
            OfflineCryptoHelper.getLocalLanIpAddress()
        } ?: return
        synchronized(this) {
            val cur = _state.value
            if (cur.invite.parentHostHint != lanIp) {
                _state.value = cur.copy(invite = cur.invite.copy(parentHostHint = lanIp))
            }
        }
    }

    @Synchronized
    fun completeOnboarding(
        familyName: String,
        guardianPin: String,
        firstChildName: String,
        ageBand: String,
        cloudTokenRaw: String? = null
    ) {
        val validatedAgeBand = ChildAgeBand.requireValidOrNull(ageBand)
            ?: throw IllegalArgumentException("Invalid ageBand '$ageBand'. Expected UNDER_9, 9_TO_12, 13_TO_15, or 16_PLUS.")
        val cleanFamily = familyName.trim().ifBlank { "FamilyGuard Home" }
        val cleanChild = firstChildName.trim().ifBlank { "Aarav" }
        val pinHash = OfflineCryptoHelper.hashGuardianPin(guardianPin)
        val now = System.currentTimeMillis()
        val cur = _state.value

        val firstChild = createChildProfileObject(cur.familyId, cleanChild, validatedAgeBand, pinHash, existingId = cur.children.firstOrNull()?.childId)
        val updatedChildren = listOf(firstChild)

        secureStore.putBoolean(KEY_ONBOARDED, true)
        secureStore.putBoolean(KEY_DPDP_ACCEPTED, true)
        secureStore.putLong(KEY_DPDP_TS, now)
        secureStore.putPlainString(KEY_FAMILY_NAME, cleanFamily)
        secureStore.putEncryptedString(KEY_GUARDIAN_PIN_HASH, pinHash)
        secureStore.putPlainString(KEY_SELECTED_CHILD_ID, firstChild.childId)
        persistChildren(updatedChildren)

        val updatedInvite = buildInvite(
            cur.familyId,
            cleanFamily,
            firstChild.childId,
            firstChild.displayName,
            cur.invite.pairingCode,
            cur.invite.hmacSecretHex,
            pinHash
        )

        _state.value = cur.copy(
            onboardingCompleted = true,
            dpdpConsentAccepted = true,
            dpdpConsentTimestampMillis = now,
            guardianPinHash = pinHash,
            familyName = cleanFamily,
            children = updatedChildren,
            selectedChildId = firstChild.childId,
            invite = updatedInvite,
            syncStatusMessage = "Onboarding complete · PBKDF2 PIN + DPDP consent recorded"
        )

        appendAudit(
            action = "GUARDIAN_ONBOARDED",
            severity = "INFO",
            target = cleanChild,
            details = "DPDP Act 2023 consent accepted, PBKDF2 Guardian PIN set, child profile created ($ageBand)."
        )

        if (!cloudTokenRaw.isNullOrBlank()) {
            applyCloudToken(cloudTokenRaw)
        }
    }

    @Synchronized
    fun applyCloudToken(rawToken: String): Boolean {
        val trimmed = rawToken.trim()
        val parsed: ParentCloudSession = ParentCloudSession.fromQrString(trimmed)
            ?: CloudSyncSession.fromCloudQrString(trimmed)?.let { legacy ->
                ParentCloudSession(
                    projectId = legacy.projectId,
                    databaseId = legacy.databaseId,
                    apiKey = "",
                    familyId = legacy.familyId,
                    familyName = legacy.familyName,
                    ownerUid = legacy.ownerUid,
                    childId = legacy.childId,
                    childName = legacy.childName,
                    syncCode = legacy.syncCode,
                    hmacSecretHex = _state.value.invite.hmacSecretHex,
                    guardianPinHash = legacy.guardianPinHash,
                    refreshToken = "",
                    idToken = legacy.idToken
                )
            }
            ?: return false

        val cur = _state.value
        val secretHex = parsed.hmacSecretHex.ifBlank { cur.invite.hmacSecretHex }
        val normalizedSession = parsed.copy(hmacSecretHex = secretHex)
        secureStore.putEncryptedString(KEY_PARENT_CLOUD_SESSION, normalizedSession.toJson().toString())
        secureStore.putPlainString(KEY_FAMILY_ID, normalizedSession.familyId)
        secureStore.putPlainString(KEY_FAMILY_NAME, normalizedSession.familyName)

        val pinHash = normalizedSession.guardianPinHash.ifBlank { cur.guardianPinHash }
        if (pinHash.isNotBlank()) {
            secureStore.putEncryptedString(KEY_GUARDIAN_PIN_HASH, pinHash)
        }
        val updatedChildren = cur.children.map { child ->
            if (child.childId == cur.selectedChildId) {
                child.copy(
                    childId = normalizedSession.childId,
                    displayName = normalizedSession.childName,
                    policy = child.policy.copy(
                        familyId = normalizedSession.familyId,
                        childId = normalizedSession.childId,
                        guardianPinHash = ""
                    )
                )
            } else {
                child.copy(policy = child.policy.copy(familyId = normalizedSession.familyId, guardianPinHash = ""))
            }
        }
        persistChildren(updatedChildren)
        val active = updatedChildren.find { it.childId == normalizedSession.childId } ?: updatedChildren.first()
        val updatedInvite = buildInvite(
            normalizedSession.familyId,
            normalizedSession.familyName,
            active.childId,
            active.displayName,
            cur.invite.pairingCode,
            secretHex,
            pinHash
        )
        _state.value = cur.copy(
            parentCloudSession = normalizedSession,
            familyId = normalizedSession.familyId,
            familyName = normalizedSession.familyName,
            guardianPinHash = pinHash,
            children = updatedChildren,
            selectedChildId = active.childId,
            invite = updatedInvite,
            syncStatusMessage = "Renewable Guardian Cloud Session linked (${normalizedSession.familyName})"
        )
        appendAudit(
            action = "CLOUD_SYNC_LINKED",
            severity = "INFO",
            target = normalizedSession.familyName,
            details = "Linked Parent APK to Cloud Firestore (${normalizedSession.projectId}) with renewable refresh token."
        )
        return true
    }

    @Synchronized
    fun applyInAppGuardianSession(session: ParentCloudSession) {
        val cur = _state.value
        val pubKey = cur.guardianPublicKeySpkiB64.ifBlank {
            AsymmetricPolicySigner.getOrCreateGuardianPublicKeySpkiB64()
        }
        val normalized = session.copy(
            policyPublicKeySpkiB64 = session.policyPublicKeySpkiB64.ifBlank { pubKey },
            hmacSecretHex = session.hmacSecretHex.ifBlank { cur.invite.hmacSecretHex }
        )
        secureStore.putEncryptedString(KEY_PARENT_CLOUD_SESSION, normalized.toJson().toString())
        secureStore.putPlainString(KEY_FAMILY_ID, normalized.familyId)
        secureStore.putPlainString(KEY_FAMILY_NAME, normalized.familyName)
        val pinHash = normalized.guardianPinHash.ifBlank { cur.guardianPinHash }
        if (pinHash.isNotBlank()) secureStore.putEncryptedString(KEY_GUARDIAN_PIN_HASH, pinHash)
        val updatedChildren = cur.children.map { child ->
            if (child.childId == cur.selectedChildId) {
                child.copy(
                    childId = normalized.childId,
                    displayName = normalized.childName,
                    policy = child.policy.copy(
                        familyId = normalized.familyId,
                        childId = normalized.childId,
                        guardianPinHash = ""
                    )
                )
            } else {
                child.copy(policy = child.policy.copy(familyId = normalized.familyId, guardianPinHash = ""))
            }
        }
        persistChildren(updatedChildren)
        val active = updatedChildren.find { it.childId == normalized.childId } ?: updatedChildren.first()
        val updatedInvite = buildInvite(
            normalized.familyId,
            normalized.familyName,
            active.childId,
            active.displayName,
            cur.invite.pairingCode,
            normalized.hmacSecretHex,
            pinHash
        )
        _state.value = cur.copy(
            parentCloudSession = normalized,
            guardianPublicKeySpkiB64 = pubKey,
            familyId = normalized.familyId,
            familyName = normalized.familyName,
            guardianPinHash = pinHash,
            children = updatedChildren,
            selectedChildId = active.childId,
            invite = updatedInvite,
            syncStatusMessage = "In-app Guardian Auth active (${normalized.email.ifBlank { normalized.familyName }})"
        )
        appendAudit(
            action = "IN_APP_GUARDIAN_AUTH",
            severity = "INFO",
            target = normalized.familyName,
            details = "Guardian authenticated directly in-app (Rev 1.2) and published ECDSA P-256 public key."
        )
    }

    @Synchronized
    fun updateSyncDiagnostics(transform: (SyncDiagnosticsSnapshot) -> SyncDiagnosticsSnapshot) {
        val next = transform(_state.value.syncDiagnostics).copy(pendingOutboxCount = outboxQueue.size())
        _state.value = _state.value.copy(syncDiagnostics = next)
    }

    @Synchronized
    fun resetOutboxBackoff() {
        outboxQueue.resetRetryTimers()
        _state.value = _state.value.copy(
            syncDiagnostics = _state.value.syncDiagnostics.copy(
                pendingOutboxCount = outboxQueue.size(),
                nextRetryAtMs = 0L
            )
        )
    }

    @Synchronized
    fun markConflictDetected(remotePolicy: OfflinePolicySnapshot, message: String) {
        _state.value = _state.value.copy(
            pendingConflictRemotePolicy = remotePolicy,
            syncStatusMessage = message,
            syncDiagnostics = _state.value.syncDiagnostics.copy(
                state = SyncConnectionState.CONFLICT,
                lastErrorMessage = message
            )
        )
    }

    @Synchronized
    fun resolveConflictUseCloud() {
        val remote = _state.value.pendingConflictRemotePolicy ?: return
        mutateActiveChild {
            it.copy(
                policy = remote,
                pendingCloudPublish = false,
                pendingRollbackFromVersion = 0,
                lastChangeSummary = "Rebased to Cloud policy v${remote.version}"
            )
        }
        outboxQueue.clear()
        _state.value = _state.value.copy(
            pendingConflictRemotePolicy = null,
            lastSyncedCloudPolicyVersion = remote.version,
            syncStatusMessage = "Rebased cleanly to Cloud policy v${remote.version}",
            syncDiagnostics = _state.value.syncDiagnostics.copy(
                state = SyncConnectionState.IN_SYNC,
                pendingOutboxCount = 0,
                lastErrorMessage = "",
                lastReconciledPolicyVersion = remote.version
            )
        )
        appendAudit("POLICY_CONFLICT_REBASED", "INFO", _state.value.childName, "Rebased local draft to Cloud policy v${remote.version}.")
    }

    @Synchronized
    fun prepareConflictForceOverwrite(): OfflinePolicySnapshot {
        val cur = _state.value
        val remoteVer = cur.pendingConflictRemotePolicy?.version ?: cur.policy.version
        val bumped = cur.policy.copy(
            version = maxOf(cur.policy.version, remoteVer) + 1,
            issuedAtMillis = System.currentTimeMillis()
        ).signAsymmetric(cur.invite.hmacSecretHex, actor = "PARENT_ANDROID")
        mutateActiveChild {
            it.copy(
                policy = bumped,
                pendingCloudPublish = true,
                lastChangeSummary = "Force overwrite resolved conflict at v${bumped.version}"
            )
        }
        _state.value = _state.value.copy(
            pendingConflictRemotePolicy = null,
            syncStatusMessage = "Overwriting Cloud with local policy v${bumped.version}..."
        )
        return bumped
    }

    fun exportPrivacyJson(): String {
        val cur = _state.value
        return JSONObject().apply {
            put("exportSchema", "familyguard-privacy-export-v3.0")
            put("product", IpLegalNotice.PRODUCT_NAME)
            put("copyright", IpLegalNotice.COPYRIGHT_LINE)
            put("exportedAtMillis", System.currentTimeMillis())
            put("familyId", cur.familyId)
            put("familyName", cur.familyName)
            put("dpdpConsentAccepted", cur.dpdpConsentAccepted)
            put("dpdpConsentTimestampMillis", cur.dpdpConsentTimestampMillis)
            put("guardianPublicKeySpkiB64", cur.guardianPublicKeySpkiB64)
            put("secretsScrubbed", true)
            put("children", JSONArray().apply {
                cur.children.forEach { c ->
                    put(JSONObject().apply {
                        put("childId", c.childId)
                        put("displayName", c.displayName)
                        put("ageBand", c.ageBand)
                        put("policyVersion", c.policy.version)
                        put("dailyTotalLimitMinutes", c.policy.dailyTotalLimitMinutes)
                        put("bedtimeEnabled", c.policy.bedtimeEnabled)
                        put("vpnFilterEnabled", c.policy.vpnFilterEnabled)
                        put("enforcedPolicyVersion", c.enforcedPolicyVersion)
                    })
                }
            })
            put("auditLogs", JSONArray().apply {
                cur.auditLogs.forEach { log ->
                    put(JSONObject().apply {
                        put("id", log.id)
                        put("actorType", log.actorType)
                        put("action", log.action)
                        put("severity", log.severity)
                        put("target", log.target)
                        put("details", log.details)
                        put("timestampMillis", log.timestampMillis)
                    })
                }
            })
        }.toString(2)
    }

    @Synchronized
    fun updateParentCloudSession(updated: ParentCloudSession) {
        secureStore.putEncryptedString(KEY_PARENT_CLOUD_SESSION, updated.toJson().toString())
        _state.value = _state.value.copy(parentCloudSession = updated)
    }

    @Synchronized
    fun setActiveChildPairingPayload(payload: ChildPairingPayload?) {
        _state.value = _state.value.copy(activeChildPairingPayload = payload)
    }

    @Synchronized
    fun setCloudDevices(devices: List<CloudDeviceStatus>) {
        _state.value = _state.value.copy(cloudDevices = devices)
    }

    @Synchronized
    fun setCloudRequests(requests: List<OfflineExtraTimeRequest>) {
        _state.value = _state.value.copy(cloudRequests = requests)
    }

    @Synchronized
    fun setPolicyHistory(entries: List<PolicyHistoryEntry>) {
        val arr = JSONArray().apply { entries.take(30).forEach { put(it.toJson()) } }
        secureStore.putEncryptedString(KEY_POLICY_HISTORY, arr.toString())
        _state.value = _state.value.copy(policyHistory = entries)
    }

    @Synchronized
    fun markCloudPublishDone(message: String) {
        val publishedVer = _state.value.policy.version
        outboxQueue.markAcknowledged("policy_${_state.value.childId}_v$publishedVer")
        mutateActiveChild { it.copy(pendingCloudPublish = false, pendingRollbackFromVersion = 0) }
        val now = System.currentTimeMillis()
        _state.value = _state.value.copy(
            lastSyncedCloudPolicyVersion = publishedVer,
            pendingConflictRemotePolicy = null,
            syncStatusMessage = message,
            lastSyncedAtMillis = now,
            syncDiagnostics = _state.value.syncDiagnostics.copy(
                state = SyncConnectionState.IN_SYNC,
                lastSuccessfulSyncMs = now,
                pendingOutboxCount = outboxQueue.size(),
                lastErrorMessage = "",
                lastReconciledPolicyVersion = publishedVer
            )
        )
    }

    @Synchronized
    fun rollbackToRevision(entry: PolicyHistoryEntry) {
        val cur = _state.value
        val nextVer = cur.policy.version + 1
        val restored = cur.policy.copy(
            version = nextVer,
            dailyTotalLimitMinutes = entry.dailyTotalLimitMinutes,
            instantLockActive = entry.instantLockActive,
            instantLockReason = if (entry.instantLockActive) "Restored from policy v${entry.version}" else null,
            bedtimeEnabled = entry.bedtimeEnabled,
            bedtimeWeekdayStart = entry.bedtimeWeekdayStart,
            bedtimeWeekdayEnd = entry.bedtimeWeekdayEnd,
            bedtimeWeekendStart = entry.bedtimeWeekendStart,
            bedtimeWeekendEnd = entry.bedtimeWeekendEnd,
            categoryLimits = entry.categoryLimits,
            appRules = entry.appRules.ifEmpty { cur.policy.appRules },
            scheduleWindows = entry.scheduleWindows,
            customBlockedDomains = entry.blockedDomains,
            customAllowedDomains = entry.allowedDomains,
            vpnFilterEnabled = entry.vpnFilterEnabled,
            guardianPinHash = "",
            issuedAtMillis = System.currentTimeMillis()
        ).signAsymmetric(cur.invite.hmacSecretHex, actor = "PARENT_ANDROID")

        val summary = "Rolled back to v${entry.version} as v$nextVer"
        mutateActiveChild {
            it.copy(
                policy = restored,
                pendingCloudPublish = true,
                lastChangeSummary = summary,
                pendingRollbackFromVersion = entry.version
            )
        }
        recordLocalHistorySnapshot(restored, summary, rollbackFromVersion = entry.version)
        _state.value = _state.value.copy(syncStatusMessage = "$summary (publishing to Cloud & LAN)")
        appendAudit("POLICY_ROLLBACK", "WARNING", cur.childName, summary)
    }

    /**
     * Phase 5: Creates a child profile locally with a deterministic idempotent childId,
     * signs its initial age-band policy v1 (zero guardianPinHash), and — when Cloud-linked —
     * durably enqueues a CHILD_CREATE operation in the outbox BEFORE the first network attempt.
     */
    @Synchronized
    fun addChildProfile(name: String, ageBand: String): ManagedChildEntry? {
        val clean = name.trim().take(60).ifBlank { return null }
        val validBand = ChildAgeBand.fromWire(ageBand).wireValue
        val cur = _state.value
        val nowMs = System.currentTimeMillis()
        val idempotentId = ChildRosterReconciler.buildIdempotentChildId(
            "child_${nowMs.toString(36)}_${UUID.randomUUID().toString().take(6)}"
        )
        val baseEntry = createChildProfileObject(cur.familyId, clean, validBand, "", existingId = idempotentId)
        val signedPolicy = baseEntry.policy.copy(
            guardianPinHash = "",
            issuedAtMillis = nowMs
        ).signAsymmetric(cur.invite.hmacSecretHex, actor = "PARENT_ANDROID")
        val hasCloud = cur.parentCloudSession != null
        val newChild = baseEntry.copy(
            status = FamilyGovernanceConstants.CHILD_ACTIVE,
            policy = signedPolicy,
            cloudSyncState = if (hasCloud) ChildCloudSyncState.PENDING_CREATE else ChildCloudSyncState.SYNCED,
            localModifiedAtMillis = nowMs,
            lastChangeSummary = "Created child profile ($validBand)"
        )
        if (hasCloud) {
            outboxQueue.enqueue(
                DurableOutboxEntry(
                    eventId = "child_create_${newChild.childId}",
                    type = ChildRosterReconciler.OUTBOX_TYPE_CHILD_CREATE,
                    payloadJson = JSONObject()
                        .put("childId", newChild.childId)
                        .put("displayName", newChild.displayName)
                        .put("ageBand", newChild.ageBand)
                        .put("avatarId", newChild.avatarId)
                        .toString()
                )
            )
        }
        val nextList = cur.children + newChild
        persistChildren(nextList)
        secureStore.putPlainString(KEY_SELECTED_CHILD_ID, newChild.childId)
        val updatedInvite = buildInvite(
            cur.familyId,
            cur.familyName,
            newChild.childId,
            newChild.displayName,
            cur.invite.pairingCode,
            cur.invite.hmacSecretHex,
            ""
        )
        _state.value = cur.copy(
            children = nextList,
            selectedChildId = newChild.childId,
            invite = updatedInvite,
            activeChildPairingPayload = null,
            syncDiagnostics = cur.syncDiagnostics.copy(pendingOutboxCount = outboxQueue.size()),
            syncStatusMessage = if (hasCloud) {
                "Added $clean ($validBand) · Pending Cloud Sync..."
            } else {
                "Added child profile $clean ($validBand)"
            }
        )
        appendAudit("CHILD_ADDED", "INFO", clean, "Created child profile ($validBand) with age-appropriate defaults.")
        return newChild
    }

    @Synchronized
    fun markChildCreateSynced(childId: String, message: String) {
        val cur = _state.value
        val nowMs = System.currentTimeMillis()
        outboxQueue.markAcknowledged("child_create_$childId")
        val updated = cur.children.map {
            if (it.childId == childId) {
                it.copy(
                    cloudSyncState = ChildCloudSyncState.SYNCED,
                    lastCloudUpdatedAtMillis = maxOf(it.lastCloudUpdatedAtMillis, nowMs),
                    hasMetadataConflict = false
                )
            } else it
        }
        persistChildren(updated)
        _state.value = cur.copy(
            children = updated,
            syncDiagnostics = cur.syncDiagnostics.copy(
                pendingOutboxCount = outboxQueue.size(),
                lastSuccessfulSyncMs = nowMs
            ),
            syncStatusMessage = message,
            lastSyncedAtMillis = nowMs
        )
    }

    @Synchronized
    fun markChildCreateFailed(childId: String, error: String) {
        val cur = _state.value
        val updatedEntry = outboxQueue.recordFailure("child_create_$childId", error)
        val updated = cur.children.map {
            if (it.childId == childId) it.copy(cloudSyncState = ChildCloudSyncState.PENDING_CREATE) else it
        }
        persistChildren(updated)
        _state.value = cur.copy(
            children = updated,
            syncDiagnostics = cur.syncDiagnostics.copy(
                pendingOutboxCount = outboxQueue.size(),
                nextRetryAtMs = updatedEntry?.nextRetryAtMs ?: cur.syncDiagnostics.nextRetryAtMs,
                lastErrorMessage = error.take(200)
            ),
            syncStatusMessage = "Pending Cloud Sync: $error"
        )
    }

    /**
     * Phase 5: Explicitly archives or restores a child profile (`ACTIVE` <-> `ARCHIVED`)
     * without silently erasing bound devices or historical policy revisions.
     * Prevents archiving the last remaining ACTIVE child.
     */
    @Synchronized
    fun setChildArchived(childId: String, archive: Boolean): ManagedChildEntry? {
        val cur = _state.value
        val target = cur.children.find { it.childId == childId } ?: return null
        if (archive) {
            val snapshots = cur.children.map { it.toRosterSnapshot() }
            if (!ChildRosterReconciler.canArchiveChild(snapshots, childId)) {
                _state.value = cur.copy(
                    syncStatusMessage = "At least one active child profile must remain in the family."
                )
                return null
            }
        }
        val nowMs = System.currentTimeMillis()
        val nextStatus = if (archive) FamilyGovernanceConstants.CHILD_ARCHIVED else FamilyGovernanceConstants.CHILD_ACTIVE
        val hasCloud = cur.parentCloudSession != null
        val nextSyncState = when {
            !hasCloud -> ChildCloudSyncState.SYNCED
            target.cloudSyncState == ChildCloudSyncState.PENDING_CREATE -> ChildCloudSyncState.PENDING_CREATE
            archive -> ChildCloudSyncState.PENDING_ARCHIVE
            else -> ChildCloudSyncState.PENDING_UPDATE
        }
        val updatedTarget = target.copy(
            status = nextStatus,
            cloudSyncState = nextSyncState,
            localModifiedAtMillis = nowMs,
            hasMetadataConflict = false
        )
        if (hasCloud && target.cloudSyncState != ChildCloudSyncState.PENDING_CREATE) {
            outboxQueue.enqueue(
                DurableOutboxEntry(
                    eventId = "child_meta_$childId",
                    type = ChildRosterReconciler.OUTBOX_TYPE_CHILD_METADATA,
                    payloadJson = JSONObject()
                        .put("childId", childId)
                        .put("displayName", updatedTarget.displayName)
                        .put("ageBand", updatedTarget.ageBand)
                        .put("avatarId", updatedTarget.avatarId)
                        .put("status", nextStatus)
                        .toString()
                )
            )
        }
        val updatedList = cur.children.map { if (it.childId == childId) updatedTarget else it }
        val nextSelected = if (archive && cur.selectedChildId == childId) {
            updatedList.firstOrNull { !it.isArchived } ?: updatedTarget
        } else {
            updatedList.find { it.childId == cur.selectedChildId } ?: updatedList.first()
        }
        persistChildren(updatedList)
        secureStore.putPlainString(KEY_SELECTED_CHILD_ID, nextSelected.childId)
        val updatedInvite = buildInvite(
            cur.familyId,
            cur.familyName,
            nextSelected.childId,
            nextSelected.displayName,
            cur.invite.pairingCode,
            cur.invite.hmacSecretHex,
            ""
        )
        _state.value = cur.copy(
            children = updatedList,
            selectedChildId = nextSelected.childId,
            invite = updatedInvite,
            activeChildPairingPayload = null,
            syncDiagnostics = cur.syncDiagnostics.copy(pendingOutboxCount = outboxQueue.size()),
            syncStatusMessage = if (archive) {
                "Archived ${target.displayName} (devices & policy history preserved)"
            } else {
                "Restored ${target.displayName} to ACTIVE"
            }
        )
        appendAudit(
            action = if (archive) "CHILD_ARCHIVED" else "CHILD_RESTORED",
            severity = if (archive) "WARNING" else "INFO",
            target = target.displayName,
            details = if (archive) {
                "Archived child profile without erasing device bindings or policy history."
            } else {
                "Restored child profile to ACTIVE status."
            }
        )
        return updatedTarget
    }

    @Synchronized
    fun markChildMetadataSynced(childId: String, status: String, message: String) {
        val cur = _state.value
        val nowMs = System.currentTimeMillis()
        outboxQueue.markAcknowledged("child_meta_$childId")
        val updated = cur.children.map {
            if (it.childId == childId) {
                it.copy(
                    status = status,
                    cloudSyncState = ChildCloudSyncState.SYNCED,
                    lastCloudUpdatedAtMillis = maxOf(it.lastCloudUpdatedAtMillis, nowMs),
                    hasMetadataConflict = false
                )
            } else it
        }
        persistChildren(updated)
        _state.value = cur.copy(
            children = updated,
            syncDiagnostics = cur.syncDiagnostics.copy(
                pendingOutboxCount = outboxQueue.size(),
                lastSuccessfulSyncMs = nowMs
            ),
            syncStatusMessage = message,
            lastSyncedAtMillis = nowMs
        )
    }

    @Synchronized
    fun markChildMetadataFailed(childId: String, error: String) {
        val cur = _state.value
        val updatedEntry = outboxQueue.recordFailure("child_meta_$childId", error)
        _state.value = cur.copy(
            syncDiagnostics = cur.syncDiagnostics.copy(
                pendingOutboxCount = outboxQueue.size(),
                nextRetryAtMs = updatedEntry?.nextRetryAtMs ?: cur.syncDiagnostics.nextRetryAtMs,
                lastErrorMessage = error.take(200)
            ),
            syncStatusMessage = "Pending Cloud Sync: $error"
        )
    }

    @Synchronized
    fun dueChildOutboxEntries(nowMs: Long = System.currentTimeMillis()): List<DurableOutboxEntry> {
        return outboxQueue.dueEntries(nowMs).filter {
            it.type == ChildRosterReconciler.OUTBOX_TYPE_CHILD_CREATE ||
                it.type == ChildRosterReconciler.OUTBOX_TYPE_CHILD_METADATA
        }
    }

    /**
     * Phase 5: Non-destructively merges a paginated Cloud Firestore children roster into local state,
     * preserving offline PENDING_CREATE children, adding children created from Web Console / other
     * guardian phones, and surfacing conflicts without silently overwriting newer remote edits.
     */
    @Synchronized
    fun reconcileCloudChildrenRoster(
        remoteChildren: List<CloudChildRecord>,
        truncated: Boolean = false,
        message: String = ""
    ) {
        val cur = _state.value
        val localById = cur.children.associateBy { it.childId }
        val result = ChildRosterReconciler.reconcileRoster(
            localChildren = cur.children.map { it.toRosterSnapshot() },
            remoteChildren = remoteChildren,
            remoteFetchTruncated = truncated
        )
        // Acknowledge any PENDING_CREATE entries that already landed in Cloud
        result.promotedPendingCreates.forEach { promotedId ->
            outboxQueue.markAcknowledged("child_create_$promotedId")
        }

        val mergedEntries = result.mergedChildren.map { snap ->
            val existing = localById[snap.childId]
            if (existing != null) {
                existing.copy(
                    displayName = snap.displayName,
                    ageBand = snap.ageBand,
                    avatarId = snap.avatarId,
                    status = snap.status,
                    policy = snap.policy.copy(guardianPinHash = ""),
                    cloudSyncState = snap.cloudSyncState,
                    pendingCloudPublish = snap.pendingCloudPublish,
                    localModifiedAtMillis = snap.localModifiedAtMillis,
                    lastCloudUpdatedAtMillis = snap.lastCloudUpdatedAtMillis,
                    hasMetadataConflict = snap.hasMetadataConflict
                )
            } else {
                ManagedChildEntry(
                    childId = snap.childId,
                    displayName = snap.displayName,
                    ageBand = snap.ageBand,
                    avatarId = snap.avatarId,
                    status = snap.status,
                    policy = snap.policy.copy(guardianPinHash = ""),
                    cloudSyncState = snap.cloudSyncState,
                    localModifiedAtMillis = snap.localModifiedAtMillis,
                    lastCloudUpdatedAtMillis = snap.lastCloudUpdatedAtMillis,
                    hasMetadataConflict = snap.hasMetadataConflict,
                    lastChangeSummary = "Synced from Cloud Firestore"
                )
            }
        }
        if (mergedEntries.isEmpty()) return

        val selected = mergedEntries.find { it.childId == cur.selectedChildId }
            ?: mergedEntries.firstOrNull { !it.isArchived }
            ?: mergedEntries.first()

        persistChildren(mergedEntries)
        secureStore.putPlainString(KEY_SELECTED_CHILD_ID, selected.childId)
        val updatedInvite = buildInvite(
            cur.familyId,
            cur.familyName,
            selected.childId,
            selected.displayName,
            cur.invite.pairingCode,
            cur.invite.hmacSecretHex,
            ""
        )
        val statusMsg = when {
            result.conflictingChildIds.isNotEmpty() ->
                "Roster conflict detected on ${result.conflictingChildIds.size} child profile(s) — local edits preserved."
            result.addedFromCloud.isNotEmpty() ->
                "Synced ${result.addedFromCloud.size} new child profile(s) from Cloud."
            message.isNotBlank() -> message
            else -> cur.syncStatusMessage
        }
        _state.value = cur.copy(
            children = mergedEntries,
            selectedChildId = selected.childId,
            invite = updatedInvite,
            syncDiagnostics = cur.syncDiagnostics.copy(pendingOutboxCount = outboxQueue.size()),
            syncStatusMessage = statusMsg,
            lastSyncedAtMillis = System.currentTimeMillis()
        )
    }

    @Synchronized
    fun selectChild(childId: String) {
        val cur = _state.value
        val target = cur.children.find { it.childId == childId } ?: return
        secureStore.putPlainString(KEY_SELECTED_CHILD_ID, target.childId)
        val updatedInvite = buildInvite(
            cur.familyId,
            cur.familyName,
            target.childId,
            target.displayName,
            cur.invite.pairingCode,
            cur.invite.hmacSecretHex,
            ""
        )
        _state.value = cur.copy(
            selectedChildId = target.childId,
            invite = updatedInvite,
            activeChildPairingPayload = null,
            syncStatusMessage = "Switched to ${target.displayName}"
        )
    }

    /**
     * Backward-compatible alias that archives the child profile instead of silently erasing data.
     */
    @Synchronized
    fun removeChild(childId: String) {
        setChildArchived(childId, archive = true)
    }

    /**
     * Phase 4: Updates the Guardian PIN verifier strictly inside Parent's Keystore-encrypted vault.
     * NEVER stamps guardianPinHash into child policy snapshots or Child-readable documents.
     * Returns the salted PBKDF2 verifier so the caller can sync it to /families/{fid}/guardianSecurity/{uid}.
     */
    @Synchronized
    fun updateGuardianPin(newPin: String): String? {
        val clean = newPin.filter { it.isDigit() }
        if (clean.length !in 4..6) return null
        val hash = OfflineCryptoHelper.hashGuardianPin(clean)
        secureStore.putEncryptedString(KEY_GUARDIAN_PIN_HASH, hash)
        val cur = _state.value
        val updatedSession = cur.parentCloudSession?.copy(guardianPinHash = hash)
        if (updatedSession != null) {
            secureStore.putEncryptedString(KEY_PARENT_CLOUD_SESSION, updatedSession.toJson().toString())
        }
        _state.value = cur.copy(
            guardianPinHash = hash,
            parentCloudSession = updatedSession,
            syncStatusMessage = "Guardian PIN updated in guardian-only security vault."
        )
        appendAudit(
            "GUARDIAN_PIN_UPDATED",
            "WARNING",
            cur.familyName,
            "Updated salted PBKDF2-HMAC-SHA256 Guardian PIN in isolated guardian-only vault."
        )
        return hash
    }

    /**
     * Phase 4: Issues a short-lived (5-minute default), single-use, ECDSA P-256 Parent-signed
     * Child unlock token for offline authorization of Child protected actions.
     * Never logs raw token material, signatures, or nonces.
     */
    @Synchronized
    fun issueOneTimeChildUnlockToken(
        actionScope: String = ChildUnlockTokenCodec.ACTION_ANY,
        targetDeviceId: String = ChildUnlockTokenCodec.DEVICE_ANY,
        ttlMs: Long = ChildUnlockTokenCodec.DEFAULT_TTL_MS
    ): Pair<ParentSignedUnlockToken, String>? {
        val cur = _state.value
        val token = ChildUnlockTokenCodec.issueWithGuardianKeyStore(
            familyId = cur.familyId,
            childId = cur.childId,
            deviceId = targetDeviceId,
            actionScope = actionScope,
            ttlMs = ttlMs
        ) ?: return null
        val encoded = ChildUnlockTokenCodec.encode(token)
        appendAudit(
            action = "CHILD_UNLOCK_TOKEN_ISSUED",
            severity = "WARNING",
            target = cur.childName,
            details = "Issued single-use ECDSA P-256 Child unlock authorization (scope=$actionScope, valid ${(ttlMs / 60_000L).coerceAtLeast(1)}m)."
        )
        return token to encoded
    }

    @Synchronized
    fun updateProfileNames(familyName: String, childName: String) {
        val cleanFamily = familyName.trim().take(80).ifBlank { "FamilyGuard Home" }
        val cleanChild = childName.trim().take(60).ifBlank { "Child Phone" }
        val cur = _state.value
        val nowMs = System.currentTimeMillis()
        val hasCloud = cur.parentCloudSession != null
        secureStore.putPlainString(KEY_FAMILY_NAME, cleanFamily)
        val activeTarget = cur.activeChild
        val nextSyncState = when {
            !hasCloud -> ChildCloudSyncState.SYNCED
            activeTarget.cloudSyncState == ChildCloudSyncState.PENDING_CREATE -> ChildCloudSyncState.PENDING_CREATE
            else -> ChildCloudSyncState.PENDING_UPDATE
        }
        val updatedChildren = cur.children.map {
            if (it.childId == cur.selectedChildId) {
                it.copy(
                    displayName = cleanChild,
                    cloudSyncState = nextSyncState,
                    localModifiedAtMillis = nowMs
                )
            } else it
        }
        if (hasCloud && activeTarget.cloudSyncState != ChildCloudSyncState.PENDING_CREATE) {
            outboxQueue.enqueue(
                DurableOutboxEntry(
                    eventId = "child_meta_${activeTarget.childId}",
                    type = ChildRosterReconciler.OUTBOX_TYPE_CHILD_METADATA,
                    payloadJson = JSONObject()
                        .put("childId", activeTarget.childId)
                        .put("displayName", cleanChild)
                        .put("ageBand", activeTarget.ageBand)
                        .put("avatarId", activeTarget.avatarId)
                        .put("status", activeTarget.status)
                        .toString()
                )
            )
        }
        persistChildren(updatedChildren)
        val updatedInvite = buildInvite(cur.familyId, cleanFamily, cur.childId, cleanChild, cur.invite.pairingCode, cur.invite.hmacSecretHex, "")
        _state.value = cur.copy(
            familyName = cleanFamily,
            children = updatedChildren,
            invite = updatedInvite,
            syncDiagnostics = cur.syncDiagnostics.copy(pendingOutboxCount = outboxQueue.size()),
            syncStatusMessage = if (hasCloud) "Updating child label in Cloud..." else "Updated family & child display labels"
        )
    }

    @Synchronized
    fun regeneratePairingInvite() {
        val cur = _state.value
        val newCode = OfflineCryptoHelper.generateSixDigitCode()
        val newFamilyId = if (cur.parentCloudSession != null) cur.familyId else "fam-${newCode.take(4)}"
        val newSecret = cur.parentCloudSession?.hmacSecretHex?.takeIf { it.isNotBlank() }
            ?: OfflineCryptoHelper.sha256Hex("FG-OFFLINE-PIN-$newCode")
        secureStore.putPlainString(KEY_PAIRING_CODE, newCode)
        secureStore.putPlainString(KEY_FAMILY_ID, newFamilyId)

        val updatedChildren = cur.children.map { child ->
            if (child.childId == cur.selectedChildId) {
                child.copy(
                    lastAppliedChildVersion = 0,
                    policy = child.policy.copy(
                        version = child.policy.version + 1,
                        familyId = newFamilyId,
                        guardianPinHash = "",
                        issuedAtMillis = System.currentTimeMillis()
                    ).signWith(newSecret, actor = "PARENT_ANDROID")
                )
            } else {
                child
            }
        }
        persistChildren(updatedChildren)
        val active = updatedChildren.first { it.childId == cur.selectedChildId }
        val updatedInvite = buildInvite(newFamilyId, cur.familyName, active.childId, active.displayName, newCode, newSecret, cur.guardianPinHash)

        _state.value = cur.copy(
            familyId = newFamilyId,
            children = updatedChildren,
            invite = updatedInvite,
            syncStatusMessage = "Generated new encrypted LAN code $newCode (QR updated)"
        )
    }

    @Synchronized
    fun setChildEndpoint(hostIp: String, port: Int = OfflineCryptoHelper.PEER_SYNC_PORT) {
        val cleanHost = hostIp.trim()
        mutateActiveChild { it.copy(childHostIp = cleanHost, childPort = port) }
    }

    @Synchronized
    fun clearActiveChildDeviceAfterRevoke(message: String) {
        val targetName = _state.value.childName
        mutateActiveChild {
            it.copy(
                childHostIp = "",
                lastAppliedChildVersion = 0,
                receivedPolicyVersion = 0,
                enforcedPolicyVersion = 0,
                telemetry = null
            )
        }
        _state.value = _state.value.copy(syncStatusMessage = message)
        appendAudit("DEVICE_REVOKED", "CRITICAL", targetName, message)
    }

    @Synchronized
    fun toggleInstantLock(locked: Boolean, reason: String? = null) {
        mutatePolicy(
            summary = "Instant Lock ${if (locked) "Activated" else "Released"}",
            auditAction = if (locked) "INSTANT_LOCK_ON" else "INSTANT_LOCK_OFF",
            auditSeverity = if (locked) "WARNING" else "INFO"
        ) { p ->
            p.copy(
                instantLockActive = locked,
                instantLockReason = if (locked) (reason?.ifBlank { null } ?: "Paused remotely by Guardian") else null
            )
        }
    }

    @Synchronized
    fun grantDirectBonus(minutes: Int) {
        val now = System.currentTimeMillis()
        val grant = OfflineExtraTimeGrant(
            grantId = "bonus_${UUID.randomUUID().toString().take(8)}",
            packageName = null,
            minutesGranted = minutes,
            grantedAtMillis = now,
            expiresAtMillis = now + minutes * 60_000L
        )
        mutatePolicy(
            summary = "Granted +$minutes min spontaneous bonus",
            auditAction = "DIRECT_BONUS_GRANTED"
        ) { p ->
            val active = p.extraTimeGrants.filter { it.expiresAtMillis > now }
            p.copy(extraTimeGrants = active + grant)
        }
    }

    @Synchronized
    fun updateDailyLimit(minutes: Int) {
        val clamped = minutes.coerceIn(15, 720)
        mutatePolicy("Daily limit set to $clamped min", "DAILY_LIMIT_UPDATED") { p ->
            p.copy(dailyTotalLimitMinutes = clamped)
        }
    }

    @Synchronized
    fun updateBedtime(
        enabled: Boolean,
        weekdayStart: String,
        weekdayEnd: String,
        weekendStart: String,
        weekendEnd: String
    ) {
        mutatePolicy(
            summary = if (enabled) "Bedtime $weekdayStart–$weekdayEnd (Wknd $weekendStart–$weekendEnd)" else "Bedtime disabled",
            auditAction = "BEDTIME_UPDATED"
        ) { p ->
            p.copy(
                bedtimeEnabled = enabled,
                bedtimeWeekdayStart = weekdayStart,
                bedtimeWeekdayEnd = weekdayEnd,
                bedtimeWeekendStart = weekendStart,
                bedtimeWeekendEnd = weekendEnd
            )
        }
    }

    @Synchronized
    fun updateCategoryLimit(category: String, minutes: Int) {
        val clamped = minutes.coerceIn(0, 360)
        mutatePolicy(
            summary = "$category limit set to ${if (clamped == 0) "Blocked" else "${clamped}m/day"}",
            auditAction = "CATEGORY_LIMIT_UPDATED"
        ) { p ->
            val updated = p.categoryLimits.toMutableMap()
            updated[category] = clamped
            p.copy(categoryLimits = updated)
        }
    }

    @Synchronized
    fun upsertAppRule(
        packageName: String,
        appName: String,
        category: String = "GENERAL",
        dailyLimitMinutes: Int?,
        blocked: Boolean
    ) {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isBlank()) return
        val cleanName = appName.trim().ifBlank { cleanPkg }
        mutatePolicy("Updated rule for $cleanName", "APP_RULE_UPDATED") { p ->
            val updatedList = p.appRules.toMutableList()
            val idx = updatedList.indexOfFirst { it.packageName == cleanPkg }
            val newRule = OfflineAppRule(
                packageName = cleanPkg,
                appName = cleanName,
                category = category,
                dailyLimitMinutes = dailyLimitMinutes,
                blocked = blocked
            )
            if (idx >= 0) updatedList[idx] = newRule else updatedList.add(0, newRule)
            p.copy(appRules = updatedList)
        }
    }

    @Synchronized
    fun toggleVpnFilter(enabled: Boolean) {
        mutatePolicy("VPN Web Shield ${if (enabled) "enabled" else "paused"}", "VPN_FILTER_TOGGLED") { p ->
            p.copy(vpnFilterEnabled = enabled)
        }
    }

    @Synchronized
    fun toggleWebCategory(category: String, blocked: Boolean) {
        if (MANDATORY_WEB_CATEGORIES.contains(category)) return
        mutatePolicy("Web category $category ${if (blocked) "blocked" else "allowed"}", "WEB_CATEGORY_UPDATED") { p ->
            val current = p.blockedCategories.toMutableSet()
            if (blocked) current.add(category) else current.remove(category)
            current.addAll(MANDATORY_WEB_CATEGORIES)
            p.copy(blockedCategories = current.toList())
        }
    }

    @Synchronized
    fun addCustomBlockedDomain(domain: String) {
        val clean = normalizeDomain(domain) ?: return
        mutatePolicy("Blocked domain $clean", "DNS_DOMAIN_BLOCKED") { p ->
            val blocked = (p.customBlockedDomains + clean).distinct()
            val allowed = p.customAllowedDomains.filterNot { it.equals(clean, ignoreCase = true) }
            p.copy(customBlockedDomains = blocked, customAllowedDomains = allowed)
        }
    }

    @Synchronized
    fun removeCustomBlockedDomain(domain: String) {
        mutatePolicy("Removed blocked domain $domain", "DNS_DOMAIN_UNBLOCKED") { p ->
            p.copy(customBlockedDomains = p.customBlockedDomains.filterNot { it.equals(domain, ignoreCase = true) })
        }
    }

    @Synchronized
    fun addCustomAllowedDomain(domain: String) {
        val clean = normalizeDomain(domain) ?: return
        mutatePolicy("Allowed domain $clean", "DNS_DOMAIN_ALLOWED") { p ->
            val allowed = (p.customAllowedDomains + clean).distinct()
            val blocked = p.customBlockedDomains.filterNot { it.equals(clean, ignoreCase = true) }
            p.copy(customAllowedDomains = allowed, customBlockedDomains = blocked)
        }
    }

    @Synchronized
    fun removeCustomAllowedDomain(domain: String) {
        mutatePolicy("Removed allowed domain $domain", "DNS_DOMAIN_REMOVED") { p ->
            p.copy(customAllowedDomains = p.customAllowedDomains.filterNot { it.equals(domain, ignoreCase = true) })
        }
    }

    @Synchronized
    fun recordLocalExtraTimeGrant(request: OfflineExtraTimeRequest, approved: Boolean, minutes: Int) {
        mutateActiveChild { child ->
            val updatedTel = child.telemetry?.copy(
                pendingRequests = child.telemetry.pendingRequests.filterNot { it.requestId == request.requestId }
            )
            child.copy(telemetry = updatedTel)
        }
        val nextStatus = if (approved) "APPROVED" else "DENIED"
        _state.value = _state.value.copy(
            cloudRequests = _state.value.cloudRequests.map {
                if (it.requestId == request.requestId) it.copy(status = nextStatus) else it
            }
        )

        if (approved && minutes > 0) {
            val now = System.currentTimeMillis()
            val grant = OfflineExtraTimeGrant(
                grantId = "grant_${UUID.randomUUID().toString().take(8)}",
                packageName = request.packageName,
                minutesGranted = minutes,
                grantedAtMillis = now,
                expiresAtMillis = now + minutes * 60_000L
            )
            mutatePolicy("Approved +$minutes min for ${request.appName}", "EXTRA_TIME_APPROVED") { p ->
                val active = p.extraTimeGrants.filter { it.expiresAtMillis > now }
                p.copy(extraTimeGrants = active + grant)
            }
        } else {
            _state.value = _state.value.copy(syncStatusMessage = "Rejected extra-time request for ${request.appName}")
            appendAudit("EXTRA_TIME_DENIED", "INFO", _state.value.childName, "Rejected request for ${request.appName}")
        }
    }

    @Synchronized
    fun markPolicySynced(appliedVersion: Int, receivedVersion: Int, enforcedVersion: Int, message: String) {
        mutateActiveChild {
            it.copy(
                lastAppliedChildVersion = appliedVersion,
                receivedPolicyVersion = maxOf(it.receivedPolicyVersion, receivedVersion),
                enforcedPolicyVersion = maxOf(it.enforcedPolicyVersion, enforcedVersion)
            )
        }
        _state.value = _state.value.copy(
            syncStatusMessage = message,
            lastSyncedAtMillis = System.currentTimeMillis()
        )
    }

    @Synchronized
    fun applyCloudPolicyIfNewer(cloudPolicy: OfflinePolicySnapshot, sourceMessage: String) {
        val cur = _state.value
        if (!cur.activeChild.pendingCloudPublish && cloudPolicy.version > cur.policy.version) {
            mutateActiveChild { it.copy(policy = cloudPolicy) }
            _state.value = _state.value.copy(
                syncStatusMessage = sourceMessage,
                lastSyncedAtMillis = System.currentTimeMillis()
            )
        }
    }

    @Synchronized
    fun updateTelemetry(telemetry: OfflineChildTelemetry, sourceMessage: String) {
        mutateActiveChild { child ->
            child.copy(
                lastAppliedChildVersion = telemetry.appliedPolicyVersion,
                receivedPolicyVersion = maxOf(child.receivedPolicyVersion, telemetry.receivedPolicyVersion),
                enforcedPolicyVersion = maxOf(child.enforcedPolicyVersion, telemetry.enforcedPolicyVersion),
                telemetry = telemetry
            )
        }
        val existingIds = _state.value.auditLogs.map { it.id }.toSet()
        val newAlerts = telemetry.tamperAlerts.filterNot { existingIds.contains(it.id) }
        if (newAlerts.isNotEmpty()) {
            val merged = (newAlerts + _state.value.auditLogs).sortedByDescending { it.timestampMillis }.take(80)
            persistAuditLogs(merged)
            _state.value = _state.value.copy(auditLogs = merged)
        }
        _state.value = _state.value.copy(
            syncStatusMessage = sourceMessage,
            lastSyncedAtMillis = System.currentTimeMillis()
        )
    }

    @Synchronized
    fun setSyncStatus(message: String, isError: Boolean = false) {
        _state.value = _state.value.copy(syncStatusMessage = message)
    }

    @Synchronized
    fun resetFamily() {
        secureStore.edit { clear() }
        _state.value = loadInitialState().copy(
            syncStatusMessage = "Local family state reset cleanly"
        )
    }

    private fun createChildProfileObject(
        familyId: String,
        displayName: String,
        ageBand: String,
        pinHash: String,
        existingId: String? = null
    ): ManagedChildEntry {
        val childId = existingId ?: "child_${UUID.randomUUID().toString().take(8)}"
        val (dailyLimit, wkStart, wkEnd, wkndStart, wkndEnd, cats) = when (ageBand) {
            "UNDER_9" -> PresetConfig(60, "20:00", "07:00", "21:00", "08:00", mapOf("GAMES" to 20, "SOCIAL" to 0, "ENTERTAINMENT" to 30, "EDUCATION" to 60))
            "13_TO_15" -> PresetConfig(180, "22:00", "06:30", "23:00", "08:00", mapOf("GAMES" to 60, "SOCIAL" to 45, "ENTERTAINMENT" to 60, "EDUCATION" to 180))
            "16_PLUS" -> PresetConfig(240, "23:00", "06:30", "23:30", "08:30", mapOf("GAMES" to 90, "SOCIAL" to 90, "ENTERTAINMENT" to 90, "EDUCATION" to 240))
            else -> PresetConfig(120, "21:00", "07:00", "22:00", "08:00", mapOf("GAMES" to 45, "SOCIAL" to 20, "ENTERTAINMENT" to 45, "EDUCATION" to 120))
        }
        val policy = OfflinePolicySnapshot(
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
        return ManagedChildEntry(
            childId = childId,
            displayName = displayName,
            ageBand = ageBand,
            policy = policy
        )
    }

    private data class PresetConfig(
        val daily: Int,
        val wkStart: String,
        val wkEnd: String,
        val wkndStart: String,
        val wkndEnd: String,
        val cats: Map<String, Int>
    )

    private fun mutateActiveChild(transform: (ManagedChildEntry) -> ManagedChildEntry) {
        val cur = _state.value
        val updated = cur.children.map {
            if (it.childId == cur.selectedChildId) transform(it) else it
        }
        persistChildren(updated)
        _state.value = cur.copy(children = updated)
    }

    private fun mutatePolicy(
        summary: String,
        auditAction: String = "POLICY_UPDATED",
        auditSeverity: String = "INFO",
        transform: (OfflinePolicySnapshot) -> OfflinePolicySnapshot
    ) {
        val cur = _state.value
        val updatedPolicy = transform(cur.policy).copy(
            version = cur.policy.version + 1,
            guardianPinHash = "",
            issuedAtMillis = System.currentTimeMillis()
        ).signAsymmetric(cur.invite.hmacSecretHex, actor = "PARENT_ANDROID")
        outboxQueue.enqueue(
            DurableOutboxEntry(
                eventId = "policy_${cur.childId}_v${updatedPolicy.version}",
                type = "POLICY_PUBLISH",
                payloadJson = JSONObject()
                    .put("childId", cur.childId)
                    .put("version", updatedPolicy.version)
                    .put("summary", summary)
                    .toString()
            )
        )
        mutateActiveChild {
            it.copy(
                policy = updatedPolicy,
                pendingCloudPublish = true,
                lastChangeSummary = summary,
                pendingRollbackFromVersion = 0
            )
        }
        recordLocalHistorySnapshot(updatedPolicy, summary, rollbackFromVersion = 0)
        _state.value = _state.value.copy(
            syncStatusMessage = "$summary (v${updatedPolicy.version} ${updatedPolicy.policyAlgorithm}-signed · queued)",
            syncDiagnostics = _state.value.syncDiagnostics.copy(
                pendingOutboxCount = outboxQueue.size()
            )
        )
        appendAudit(auditAction, auditSeverity, cur.childName, "$summary (Policy v${updatedPolicy.version})")
    }

    private fun recordLocalHistorySnapshot(
        policy: OfflinePolicySnapshot,
        summary: String,
        rollbackFromVersion: Int
    ) {
        val entry = PolicyHistoryEntry(
            policyId = "${policy.childId}_v${policy.version}",
            childId = policy.childId,
            version = policy.version,
            summary = summary,
            publishedByActor = "PARENT_ANDROID",
            rollbackFromVersion = rollbackFromVersion,
            dailyTotalLimitMinutes = policy.dailyTotalLimitMinutes,
            instantLockActive = policy.instantLockActive,
            bedtimeEnabled = policy.bedtimeEnabled,
            bedtimeWeekdayStart = policy.bedtimeWeekdayStart,
            bedtimeWeekdayEnd = policy.bedtimeWeekdayEnd,
            bedtimeWeekendStart = policy.bedtimeWeekendStart,
            bedtimeWeekendEnd = policy.bedtimeWeekendEnd,
            categoryLimits = policy.categoryLimits,
            appRules = policy.appRules,
            scheduleWindows = policy.scheduleWindows,
            blockedDomains = policy.customBlockedDomains,
            allowedDomains = policy.customAllowedDomains,
            vpnFilterEnabled = policy.vpnFilterEnabled,
            policyChecksum = policy.policyChecksum,
            policySignature = policy.policySignature,
            createdAtMillis = System.currentTimeMillis()
        )
        val updated = (listOf(entry) + _state.value.policyHistory.filterNot { it.childId == entry.childId && it.version == entry.version }).take(30)
        val arr = JSONArray().apply { updated.forEach { put(it.toJson()) } }
        secureStore.putEncryptedString(KEY_POLICY_HISTORY, arr.toString())
        _state.value = _state.value.copy(policyHistory = updated)
    }

    private fun appendAudit(action: String, severity: String, target: String, details: String) {
        val entry = OfflineAuditEntry(
            id = "log_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(5)}",
            actorType = "GUARDIAN",
            action = action,
            severity = severity,
            target = target,
            details = details,
            timestampMillis = System.currentTimeMillis()
        )
        val next = (listOf(entry) + _state.value.auditLogs).take(80)
        persistAuditLogs(next)
        _state.value = _state.value.copy(auditLogs = next)
    }

    private fun persistChildren(list: List<ManagedChildEntry>) {
        val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
        secureStore.putEncryptedString(KEY_CHILDREN_JSON, arr.toString())
    }

    private fun persistAuditLogs(list: List<OfflineAuditEntry>) {
        val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
        secureStore.putEncryptedString(KEY_AUDIT_LOGS, arr.toString())
    }

    // -------------------------------------------------------------------------
    // P1 & P2 Operations: FR-022 Schedule Windows, FR-033 Domain Import/Export,
    // FR-034 Guardian Notification Preferences
    // -------------------------------------------------------------------------

    fun upsertScheduleWindow(window: OfflineScheduleWindow) {
        mutatePolicy(
            summary = "Saved schedule window '${window.label}' (${window.startTime}–${window.endTime})",
            auditAction = "SCHEDULE_WINDOW_UPDATED"
        ) { policy ->
            val next = (policy.scheduleWindows.filterNot { it.id == window.id } + window).take(12)
            policy.copy(scheduleWindows = next)
        }
    }

    fun toggleScheduleWindow(windowId: String, enabled: Boolean) {
        val label = _state.value.policy.scheduleWindows.find { it.id == windowId }?.label ?: windowId
        mutatePolicy(
            summary = "${if (enabled) "Enabled" else "Paused"} schedule '$label'",
            auditAction = "SCHEDULE_WINDOW_TOGGLED"
        ) { policy ->
            policy.copy(
                scheduleWindows = policy.scheduleWindows.map { w ->
                    if (w.id == windowId) w.copy(enabled = enabled) else w
                }
            )
        }
    }

    fun removeScheduleWindow(windowId: String) {
        val label = _state.value.policy.scheduleWindows.find { it.id == windowId }?.label ?: windowId
        mutatePolicy(
            summary = "Removed schedule '$label'",
            auditAction = "SCHEDULE_WINDOW_REMOVED"
        ) { policy ->
            policy.copy(scheduleWindows = policy.scheduleWindows.filterNot { it.id == windowId })
        }
    }

    fun importDomainRules(rawText: String): DomainRuleImportResult {
        val curPolicy = _state.value.policy
        val result = DomainRuleImportExportHelper.parseImport(
            rawText = rawText,
            existingBlocked = curPolicy.customBlockedDomains,
            existingAllowed = curPolicy.customAllowedDomains
        )
        mutatePolicy(
            summary = "Imported domain rules (${result.blockedDomains.size} blocked, ${result.allowedDomains.size} allowed)",
            auditAction = "DOMAIN_RULES_IMPORTED"
        ) { policy ->
            policy.copy(
                customBlockedDomains = result.blockedDomains,
                customAllowedDomains = result.allowedDomains
            )
        }
        return result
    }

    fun exportDomainRulesCsv(): String {
        val policy = _state.value.policy
        return DomainRuleImportExportHelper.exportCsv(
            policy.customBlockedDomains,
            policy.customAllowedDomains
        )
    }

    fun exportDomainRulesJson(): String {
        val policy = _state.value.policy
        return DomainRuleImportExportHelper.exportJson(
            policy.customBlockedDomains,
            policy.customAllowedDomains
        )
    }

    fun updateNotificationPrefs(prefs: GuardianNotificationPrefs) {
        secureStore.putEncryptedString(KEY_NOTIFICATION_PREFS, prefs.toJson().toString())
        _state.value = _state.value.copy(
            notificationPrefs = prefs,
            syncStatusMessage = "Updated notification preferences (Quiet Hours: ${if (prefs.quietHoursEnabled) "${prefs.quietStart}–${prefs.quietEnd}" else "Off"})"
        )
        appendAudit(
            action = "NOTIFICATION_PREFS_UPDATED",
            severity = "INFO",
            target = _state.value.familyName,
            details = "Tamper=${prefs.tamperAlerts}, Requests=${prefs.extraTimeRequests}, QuietHours=${prefs.quietHoursEnabled} (${prefs.quietStart}-${prefs.quietEnd}), CriticalOverride=${prefs.criticalOverride}"
        )
    }

    // -------------------------------------------------------------------------
    // v3.1 Operations: Device Rename, Feedback Centre & Sanitized Diagnostics
    // -------------------------------------------------------------------------

    @Synchronized
    fun renameCloudDeviceLocally(deviceId: String, newName: String) {
        val clean = newName.trim().take(80)
        if (clean.isBlank()) return
        val cur = _state.value
        val updated = cur.cloudDevices.map { d ->
            if (d.deviceId == deviceId) d.copy(deviceName = clean, deviceLabel = clean) else d
        }
        _state.value = cur.copy(
            cloudDevices = updated,
            syncStatusMessage = "Renamed device to '$clean'"
        )
        appendAudit("DEVICE_RENAMED", "INFO", clean, "Updated device label for $deviceId.")
    }

    fun buildSanitizedDiagnosticsPreview(): SanitizedDiagnosticPayload {
        val cur = _state.value
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        val raw = SanitizedDiagnosticPayload(
            appVersion = IpLegalNotice.VERSION_NAME,
            buildNumber = IpLegalNotice.VERSION_CODE.toString(),
            osVersion = "Android ${android.os.Build.VERSION.RELEASE}",
            deviceModelCoarse = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim(),
            syncState = cur.syncDiagnostics.state.name,
            connectivityState = cur.connectivityLabel,
            policyVersionNumber = cur.policy.version,
            errorCode = cur.syncDiagnostics.lastErrorMessage.take(60).ifBlank { "NONE" },
            scrubbedStackTrace = cur.syncDiagnostics.lastErrorMessage,
            capturedAtIso = sdf.format(java.util.Date())
        )
        return DiagnosticScrubber.sanitizePayload(raw)
    }

    @Synchronized
    fun recordFeedbackItem(record: FeedbackRecord) {
        val cur = _state.value
        val merged = (listOf(record) + cur.feedbackHistory.filterNot { it.feedbackId == record.feedbackId }).take(50)
        persistFeedbackHistory(merged)
        _state.value = cur.copy(feedbackHistory = merged)
    }

    @Synchronized
    fun mergeCloudFeedbackHistory(remoteItems: List<FeedbackRecord>) {
        val cur = _state.value
        val unsyncedLocal = cur.feedbackHistory.filter { !it.syncedToCloud }
        val byId = LinkedHashMap<String, FeedbackRecord>()
        unsyncedLocal.forEach { byId[it.feedbackId] = it }
        remoteItems.forEach { byId[it.feedbackId] = it }
        val merged = byId.values.sortedByDescending { it.createdAtMillis }.take(50)
        persistFeedbackHistory(merged)
        _state.value = cur.copy(feedbackHistory = merged)
    }

    private fun persistFeedbackHistory(list: List<FeedbackRecord>) {
        val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
        secureStore.putEncryptedString(KEY_FEEDBACK_HISTORY, arr.toString())
    }

    private fun normalizeDomain(raw: String): String? {
        val cleaned = raw.trim()
            .lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .removePrefix("www.")
        return cleaned.takeIf { it.contains(".") && !it.contains(" ") }
    }
}
