package com.familyguard.parent.offline

import android.content.Context
import android.content.SharedPreferences
import com.familyguard.core.components.EnforcementStatus
import com.familyguard.core.offline.CloudSyncSession
import com.familyguard.core.offline.OfflineAppRule
import com.familyguard.core.offline.OfflineAuditEntry
import com.familyguard.core.offline.OfflineChildTelemetry
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflineExtraTimeGrant
import com.familyguard.core.offline.OfflineExtraTimeRequest
import com.familyguard.core.offline.OfflinePolicySnapshot
import com.familyguard.core.offline.PairingInvitePayload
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
    val policy: OfflinePolicySnapshot,
    val childHostIp: String = "",
    val childPort: Int = OfflineCryptoHelper.PEER_SYNC_PORT,
    val lastAppliedChildVersion: Int = 0,
    val telemetry: OfflineChildTelemetry? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("childId", childId)
        put("displayName", displayName)
        put("ageBand", ageBand)
        put("policy", policy.toJsonObject())
        put("childHostIp", childHostIp)
        put("childPort", childPort)
        put("lastAppliedChildVersion", lastAppliedChildVersion)
        if (telemetry != null) put("telemetry", telemetry.toJsonObject())
    }

    companion object {
        fun fromJson(obj: JSONObject): ManagedChildEntry = ManagedChildEntry(
            childId = obj.getString("childId"),
            displayName = obj.optString("displayName", "Child"),
            ageBand = obj.optString("ageBand", "9_TO_12"),
            policy = OfflinePolicySnapshot.fromJsonObject(obj.getJSONObject("policy")),
            childHostIp = obj.optString("childHostIp", ""),
            childPort = obj.optInt("childPort", OfflineCryptoHelper.PEER_SYNC_PORT),
            lastAppliedChildVersion = obj.optInt("lastAppliedChildVersion", 0),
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

data class ParentAppUiState(
    val onboardingCompleted: Boolean = false,
    val dpdpConsentAccepted: Boolean = false,
    val dpdpConsentTimestampMillis: Long = 0L,
    val guardianPinHash: String = "",
    val cloudSession: CloudSyncSession? = null,
    val familyId: String,
    val familyName: String,
    val children: List<ManagedChildEntry>,
    val selectedChildId: String,
    val invite: PairingInvitePayload,
    val auditLogs: List<OfflineAuditEntry> = emptyList(),
    val syncStatusMessage: String = "Hybrid Cloud + LAN Ready",
    val lastSyncedAtMillis: Long? = null
) {
    val activeChild: ManagedChildEntry
        get() = children.find { it.childId == selectedChildId } ?: children.first()

    val childId: String get() = activeChild.childId
    val childName: String get() = activeChild.displayName
    val policy: OfflinePolicySnapshot get() = activeChild.policy
    val childHostIp: String get() = activeChild.childHostIp
    val childPort: Int get() = activeChild.childPort
    val lastAppliedChildVersion: Int get() = activeChild.lastAppliedChildVersion
    val telemetry: OfflineChildTelemetry? get() = activeChild.telemetry

    val enforcementStatus: EnforcementStatus
        get() {
            val tel = telemetry
            val healthy = tel == null || (tel.usageAccessGranted && tel.overlayGranted)
            return when {
                !healthy -> EnforcementStatus.DEGRADED
                lastAppliedChildVersion >= policy.version && lastAppliedChildVersion > 0 -> EnforcementStatus.ENFORCED
                lastAppliedChildVersion > 0 -> EnforcementStatus.PENDING
                else -> EnforcementStatus.CONFIGURED
            }
        }
}

class ParentOfflineStateStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("familyguard_parent_store", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<ParentAppUiState> = _state.asStateFlow()

    companion object {
        private const val KEY_ONBOARDED = "onboarding_completed_v2"
        private const val KEY_DPDP_ACCEPTED = "dpdp_consent_accepted"
        private const val KEY_DPDP_TS = "dpdp_consent_ts"
        private const val KEY_GUARDIAN_PIN_HASH = "guardian_pin_hash"
        private const val KEY_CLOUD_SESSION = "cloud_session_json"
        private const val KEY_FAMILY_ID = "family_id"
        private const val KEY_FAMILY_NAME = "family_name"
        private const val KEY_PAIRING_CODE = "pairing_code"
        private const val KEY_CHILDREN_JSON = "children_roster_v2"
        private const val KEY_SELECTED_CHILD_ID = "selected_child_id"
        private const val KEY_AUDIT_LOGS = "audit_logs_v2"
        // Legacy v1 keys for smooth migration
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
        val code = prefs.getString(KEY_PAIRING_CODE, null)
            ?: OfflineCryptoHelper.generateSixDigitCode().also {
                prefs.edit().putString(KEY_PAIRING_CODE, it).apply()
            }
        val familyId = prefs.getString(KEY_FAMILY_ID, null)
            ?: "fam-${code.take(4)}".also { prefs.edit().putString(KEY_FAMILY_ID, it).apply() }
        val familyName = prefs.getString(KEY_FAMILY_NAME, "FamilyGuard Home") ?: "FamilyGuard Home"
        val pinHash = prefs.getString(KEY_GUARDIAN_PIN_HASH, "") ?: ""
        val onboarded = prefs.getBoolean(KEY_ONBOARDED, false)
        val dpdpAccepted = prefs.getBoolean(KEY_DPDP_ACCEPTED, false)
        val dpdpTs = prefs.getLong(KEY_DPDP_TS, 0L)

        val cloudSession = prefs.getString(KEY_CLOUD_SESSION, null)?.let {
            try {
                CloudSyncSession.fromJson(JSONObject(it))
            } catch (_: Throwable) {
                null
            }
        }

        val children = loadChildrenRoster(familyId, pinHash)
        val selectedId = prefs.getString(KEY_SELECTED_CHILD_ID, null)
            ?.takeIf { id -> children.any { it.childId == id } }
            ?: children.first().childId

        val active = children.first { it.childId == selectedId }
        val invite = buildInvite(
            familyId = familyId,
            familyName = familyName,
            childId = active.childId,
            childName = active.displayName,
            pairingCode = code,
            guardianPinHash = pinHash,
            hostHint = null
        )

        val audits = prefs.getString(KEY_AUDIT_LOGS, null)?.let { raw ->
            try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) add(OfflineAuditEntry.fromJson(arr.getJSONObject(i)))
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
            cloudSession = cloudSession,
            familyId = familyId,
            familyName = familyName,
            children = children,
            selectedChildId = selectedId,
            invite = invite,
            auditLogs = audits
        )
    }

    private fun loadChildrenRoster(familyId: String, pinHash: String): List<ManagedChildEntry> {
        val rawRoster = prefs.getString(KEY_CHILDREN_JSON, null)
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

        // Migrate v1 single-child preference if present
        val legacyChildId = prefs.getString(LEGACY_CHILD_ID, "child-offline-01") ?: "child-offline-01"
        val legacyChildName = prefs.getString(LEGACY_CHILD_NAME, "Aarav") ?: "Aarav"
        val legacyHost = prefs.getString(LEGACY_CHILD_HOST, "") ?: ""
        val legacyPolicy = prefs.getString(LEGACY_POLICY_JSON, null)?.let { raw ->
            try {
                OfflinePolicySnapshot.fromJsonObject(JSONObject(raw)).copy(guardianPinHash = pinHash)
            } catch (_: Throwable) {
                null
            }
        } ?: OfflinePolicySnapshot(familyId = familyId, childId = legacyChildId, guardianPinHash = pinHash)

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
        guardianPinHash: String,
        hostHint: String? = _state.value.invite.parentHostHint
    ): PairingInvitePayload {
        val deterministicSecret = OfflineCryptoHelper.sha256Hex("FG-OFFLINE-PIN-$pairingCode")
        val now = System.currentTimeMillis()
        return PairingInvitePayload(
            version = 2,
            familyId = familyId,
            familyName = familyName,
            childId = childId,
            childName = childName,
            pairingCode = pairingCode,
            hmacSecretHex = deterministicSecret,
            parentHostHint = hostHint,
            guardianPinHash = guardianPinHash,
            createdAtMillis = now,
            expiresAtMillis = now + 24 * 60 * 60 * 1000L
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
        val cleanFamily = familyName.trim().ifBlank { "FamilyGuard Home" }
        val cleanChild = firstChildName.trim().ifBlank { "Aarav" }
        val pinHash = OfflineCryptoHelper.hashGuardianPin(guardianPin)
        val now = System.currentTimeMillis()
        val cur = _state.value

        val firstChild = createChildProfileObject(cur.familyId, cleanChild, ageBand, pinHash, existingId = cur.children.firstOrNull()?.childId)
        val updatedChildren = listOf(firstChild)

        prefs.edit()
            .putBoolean(KEY_ONBOARDED, true)
            .putBoolean(KEY_DPDP_ACCEPTED, true)
            .putLong(KEY_DPDP_TS, now)
            .putString(KEY_FAMILY_NAME, cleanFamily)
            .putString(KEY_GUARDIAN_PIN_HASH, pinHash)
            .putString(KEY_SELECTED_CHILD_ID, firstChild.childId)
            .apply()
        persistChildren(updatedChildren)

        val updatedInvite = buildInvite(
            cur.familyId,
            cleanFamily,
            firstChild.childId,
            firstChild.displayName,
            cur.invite.pairingCode,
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
            syncStatusMessage = "Onboarding complete • DPDP consent recorded"
        )

        appendAudit(
            action = "GUARDIAN_ONBOARDED",
            severity = "INFO",
            target = cleanChild,
            details = "DPDP Act 2023 consent accepted, Guardian anti-tamper PIN set, child profile created ($ageBand)."
        )

        if (!cloudTokenRaw.isNullOrBlank()) {
            applyCloudToken(cloudTokenRaw)
        }
    }

    @Synchronized
    fun applyCloudToken(rawToken: String): Boolean {
        val session = CloudSyncSession.fromCloudQrString(rawToken) ?: return false
        prefs.edit()
            .putString(KEY_CLOUD_SESSION, session.toJson().toString())
            .putString(KEY_FAMILY_ID, session.familyId)
            .putString(KEY_FAMILY_NAME, session.familyName)
            .apply()
        val cur = _state.value
        val pinHash = session.guardianPinHash.ifBlank { cur.guardianPinHash }
        if (pinHash.isNotBlank()) {
            prefs.edit().putString(KEY_GUARDIAN_PIN_HASH, pinHash).apply()
        }
        val updatedChildren = cur.children.map { child ->
            if (child.childId == cur.selectedChildId) {
                child.copy(
                    childId = session.childId,
                    displayName = session.childName,
                    policy = child.policy.copy(
                        familyId = session.familyId,
                        childId = session.childId,
                        guardianPinHash = pinHash
                    )
                )
            } else {
                child.copy(policy = child.policy.copy(familyId = session.familyId, guardianPinHash = pinHash))
            }
        }
        persistChildren(updatedChildren)
        val active = updatedChildren.find { it.childId == session.childId } ?: updatedChildren.first()
        val updatedInvite = buildInvite(
            session.familyId,
            session.familyName,
            active.childId,
            active.displayName,
            cur.invite.pairingCode,
            pinHash
        )
        _state.value = cur.copy(
            cloudSession = session,
            familyId = session.familyId,
            familyName = session.familyName,
            guardianPinHash = pinHash,
            children = updatedChildren,
            selectedChildId = active.childId,
            invite = updatedInvite,
            syncStatusMessage = "Hybrid Cloud Sync linked to ${session.familyName}"
        )
        appendAudit(
            action = "CLOUD_SYNC_LINKED",
            severity = "INFO",
            target = session.familyName,
            details = "Linked Parent APK to Cloud Firestore (${session.projectId})."
        )
        return true
    }

    @Synchronized
    fun addChildProfile(name: String, ageBand: String) {
        val clean = name.trim().ifBlank { return }
        val cur = _state.value
        val newChild = createChildProfileObject(cur.familyId, clean, ageBand, cur.guardianPinHash)
        val nextList = cur.children + newChild
        persistChildren(nextList)
        prefs.edit().putString(KEY_SELECTED_CHILD_ID, newChild.childId).apply()
        val updatedInvite = buildInvite(
            cur.familyId,
            cur.familyName,
            newChild.childId,
            newChild.displayName,
            cur.invite.pairingCode,
            cur.guardianPinHash
        )
        _state.value = cur.copy(
            children = nextList,
            selectedChildId = newChild.childId,
            invite = updatedInvite,
            syncStatusMessage = "Added child profile $clean ($ageBand)"
        )
        appendAudit("CHILD_ADDED", "INFO", clean, "Created child profile ($ageBand) with age-appropriate defaults.")
    }

    @Synchronized
    fun selectChild(childId: String) {
        val cur = _state.value
        val target = cur.children.find { it.childId == childId } ?: return
        prefs.edit().putString(KEY_SELECTED_CHILD_ID, target.childId).apply()
        val updatedInvite = buildInvite(
            cur.familyId,
            cur.familyName,
            target.childId,
            target.displayName,
            cur.invite.pairingCode,
            cur.guardianPinHash
        )
        _state.value = cur.copy(
            selectedChildId = target.childId,
            invite = updatedInvite,
            syncStatusMessage = "Switched to ${target.displayName}"
        )
    }

    @Synchronized
    fun removeChild(childId: String) {
        val cur = _state.value
        if (cur.children.size <= 1) return
        val removed = cur.children.find { it.childId == childId } ?: return
        val remaining = cur.children.filterNot { it.childId == childId }
        val nextSelected = remaining.first()
        persistChildren(remaining)
        prefs.edit().putString(KEY_SELECTED_CHILD_ID, nextSelected.childId).apply()
        val updatedInvite = buildInvite(
            cur.familyId,
            cur.familyName,
            nextSelected.childId,
            nextSelected.displayName,
            cur.invite.pairingCode,
            cur.guardianPinHash
        )
        _state.value = cur.copy(
            children = remaining,
            selectedChildId = nextSelected.childId,
            invite = updatedInvite,
            syncStatusMessage = "Removed child profile ${removed.displayName}"
        )
        appendAudit("CHILD_REMOVED", "WARNING", removed.displayName, "Removed child profile from family.")
    }

    @Synchronized
    fun updateGuardianPin(newPin: String) {
        val clean = newPin.filter { it.isDigit() }
        if (clean.length !in 4..6) return
        val hash = OfflineCryptoHelper.hashGuardianPin(clean)
        prefs.edit().putString(KEY_GUARDIAN_PIN_HASH, hash).apply()
        val cur = _state.value
        val updatedChildren = cur.children.map { child ->
            child.copy(
                policy = child.policy.copy(
                    version = child.policy.version + 1,
                    guardianPinHash = hash,
                    issuedAtMillis = System.currentTimeMillis()
                )
            )
        }
        persistChildren(updatedChildren)
        val active = updatedChildren.first { it.childId == cur.selectedChildId }
        val updatedInvite = buildInvite(
            cur.familyId,
            cur.familyName,
            active.childId,
            active.displayName,
            cur.invite.pairingCode,
            hash
        )
        _state.value = cur.copy(
            guardianPinHash = hash,
            children = updatedChildren,
            invite = updatedInvite,
            syncStatusMessage = "Guardian anti-tamper PIN updated (syncing to Child devices)"
        )
        appendAudit("GUARDIAN_PIN_UPDATED", "WARNING", cur.familyName, "Updated salted SHA-256 Guardian PIN across all child devices.")
    }

    @Synchronized
    fun updateProfileNames(familyName: String, childName: String) {
        val cleanFamily = familyName.trim().ifBlank { "FamilyGuard Home" }
        val cleanChild = childName.trim().ifBlank { "Child Phone" }
        val cur = _state.value
        prefs.edit().putString(KEY_FAMILY_NAME, cleanFamily).apply()
        val updatedChildren = cur.children.map {
            if (it.childId == cur.selectedChildId) it.copy(displayName = cleanChild) else it
        }
        persistChildren(updatedChildren)
        val updatedInvite = buildInvite(cur.familyId, cleanFamily, cur.childId, cleanChild, cur.invite.pairingCode, cur.guardianPinHash)
        _state.value = cur.copy(
            familyName = cleanFamily,
            children = updatedChildren,
            invite = updatedInvite,
            syncStatusMessage = "Updated family & child display labels"
        )
    }

    @Synchronized
    fun regeneratePairingInvite() {
        val cur = _state.value
        val newCode = OfflineCryptoHelper.generateSixDigitCode()
        val newFamilyId = if (cur.cloudSession != null) cur.familyId else "fam-${newCode.take(4)}"
        prefs.edit()
            .putString(KEY_PAIRING_CODE, newCode)
            .putString(KEY_FAMILY_ID, newFamilyId)
            .apply()

        val updatedChildren = cur.children.map { child ->
            if (child.childId == cur.selectedChildId) {
                child.copy(
                    lastAppliedChildVersion = 0,
                    policy = child.policy.copy(
                        version = child.policy.version + 1,
                        familyId = newFamilyId,
                        guardianPinHash = cur.guardianPinHash,
                        issuedAtMillis = System.currentTimeMillis()
                    )
                )
            } else {
                child
            }
        }
        persistChildren(updatedChildren)
        val active = updatedChildren.first { it.childId == cur.selectedChildId }
        val updatedInvite = buildInvite(newFamilyId, cur.familyName, active.childId, active.displayName, newCode, cur.guardianPinHash)

        _state.value = cur.copy(
            familyId = newFamilyId,
            children = updatedChildren,
            invite = updatedInvite,
            syncStatusMessage = "Generated new pairing code $newCode (QR updated)"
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
            it.copy(childHostIp = "", lastAppliedChildVersion = 0, telemetry = null)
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
    fun markPolicySynced(appliedVersion: Int, message: String) {
        mutateActiveChild { it.copy(lastAppliedChildVersion = appliedVersion) }
        _state.value = _state.value.copy(
            syncStatusMessage = message,
            lastSyncedAtMillis = System.currentTimeMillis()
        )
    }

    @Synchronized
    fun applyCloudPolicyIfNewer(cloudPolicy: OfflinePolicySnapshot, sourceMessage: String) {
        val cur = _state.value
        if (cloudPolicy.version > cur.policy.version) {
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
                telemetry = telemetry
            )
        }
        // Merge any new Child tamper alerts into Parent Audit Log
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
        prefs.edit().clear().apply()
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
            guardianPinHash = pinHash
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
            guardianPinHash = cur.guardianPinHash,
            issuedAtMillis = System.currentTimeMillis()
        )
        mutateActiveChild { it.copy(policy = updatedPolicy) }
        _state.value = _state.value.copy(
            syncStatusMessage = "$summary (v${updatedPolicy.version} queued for sync)"
        )
        appendAudit(auditAction, auditSeverity, cur.childName, "$summary (Policy v${updatedPolicy.version})")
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
        prefs.edit().putString(KEY_CHILDREN_JSON, arr.toString()).apply()
    }

    private fun persistAuditLogs(list: List<OfflineAuditEntry>) {
        val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
        prefs.edit().putString(KEY_AUDIT_LOGS, arr.toString()).apply()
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
