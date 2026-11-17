package com.familyguard.parent.offline

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.familyguard.core.components.EnforcementStatus
import com.familyguard.core.offline.OfflineAppRule
import com.familyguard.core.offline.OfflineChildTelemetry
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflineExtraTimeGrant
import com.familyguard.core.offline.OfflineExtraTimeRequest
import com.familyguard.core.offline.OfflinePolicySnapshot
import com.familyguard.core.offline.PairingInvitePayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.UUID

data class ParentAppUiState(
    val familyId: String,
    val familyName: String,
    val childId: String,
    val childName: String,
    val invite: PairingInvitePayload,
    val policy: OfflinePolicySnapshot,
    val childHostIp: String = "",
    val childPort: Int = OfflineCryptoHelper.PEER_SYNC_PORT,
    val lastAppliedChildVersion: Int = 0,
    val enforcementStatus: EnforcementStatus = EnforcementStatus.CONFIGURED,
    val telemetry: OfflineChildTelemetry? = null,
    val syncStatusMessage: String = "Offline Ready — Pair child phone and connect on shared Wi-Fi/Hotspot",
    val lastSyncedAtMillis: Long? = null
)

class ParentOfflineStateStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = createSecurePrefs(appContext)

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<ParentAppUiState> = _state.asStateFlow()

    companion object {
        private const val KEY_FAMILY_ID = "family_id"
        private const val KEY_FAMILY_NAME = "family_name"
        private const val KEY_CHILD_ID = "child_id"
        private const val KEY_CHILD_NAME = "child_name"
        private const val KEY_PAIRING_CODE = "pairing_code"
        private const val KEY_POLICY_JSON = "policy_json"
        private const val KEY_CHILD_HOST = "child_host_ip"
        private const val KEY_CHILD_PORT = "child_port"
        private const val KEY_LAST_APPLIED_VER = "last_applied_child_ver"
        private const val KEY_TELEMETRY_JSON = "telemetry_json"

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

    private fun createSecurePrefs(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "familyguard_parent_secure_store",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            context.getSharedPreferences("familyguard_parent_fallback_store", Context.MODE_PRIVATE)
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
        val childId = prefs.getString(KEY_CHILD_ID, "child-offline-01") ?: "child-offline-01"
        val childName = prefs.getString(KEY_CHILD_NAME, "Arjun's Phone") ?: "Arjun's Phone"

        val invite = buildInvite(
            familyId = familyId,
            familyName = familyName,
            childId = childId,
            childName = childName,
            pairingCode = code
        )

        val policy = prefs.getString(KEY_POLICY_JSON, null)?.let { raw ->
            try {
                OfflinePolicySnapshot.fromJsonObject(JSONObject(raw))
            } catch (_: Exception) {
                OfflinePolicySnapshot(familyId = familyId, childId = childId)
            }
        } ?: OfflinePolicySnapshot(familyId = familyId, childId = childId).also {
            prefs.edit().putString(KEY_POLICY_JSON, it.toJsonObject().toString()).apply()
        }

        val telemetry = prefs.getString(KEY_TELEMETRY_JSON, null)?.let { raw ->
            try {
                OfflineChildTelemetry.fromJsonObject(JSONObject(raw))
            } catch (_: Exception) {
                null
            }
        }

        val childHost = prefs.getString(KEY_CHILD_HOST, "") ?: ""
        val childPort = prefs.getInt(KEY_CHILD_PORT, OfflineCryptoHelper.PEER_SYNC_PORT)
        val lastAppliedVer = prefs.getInt(KEY_LAST_APPLIED_VER, 0)

        val initialStatus = when {
            lastAppliedVer >= policy.version && lastAppliedVer > 0 -> EnforcementStatus.ENFORCED
            lastAppliedVer > 0 -> EnforcementStatus.PENDING
            else -> EnforcementStatus.CONFIGURED
        }

        return ParentAppUiState(
            familyId = familyId,
            familyName = familyName,
            childId = childId,
            childName = childName,
            invite = invite,
            policy = policy,
            childHostIp = childHost,
            childPort = childPort,
            lastAppliedChildVersion = lastAppliedVer,
            enforcementStatus = initialStatus,
            telemetry = telemetry
        )
    }

    private fun buildInvite(
        familyId: String,
        familyName: String,
        childId: String,
        childName: String,
        pairingCode: String
    ): PairingInvitePayload {
        // Deterministic PIN-derived secret ensures BOTH QR scanning and 6-digit manual entry
        // yield the exact same HMAC-SHA256 key on Parent & Child phones.
        val deterministicSecret = OfflineCryptoHelper.sha256Hex("FG-OFFLINE-PIN-$pairingCode")
        val now = System.currentTimeMillis()
        return PairingInvitePayload(
            version = 1,
            familyId = familyId,
            familyName = familyName,
            childId = childId,
            childName = childName,
            pairingCode = pairingCode,
            hmacSecretHex = deterministicSecret,
            parentHostHint = OfflineCryptoHelper.getLocalLanIpAddress(),
            createdAtMillis = now,
            expiresAtMillis = now + 24 * 60 * 60 * 1000L
        )
    }

    @Synchronized
    fun updateProfileNames(familyName: String, childName: String) {
        val cleanFamily = familyName.trim().ifBlank { "FamilyGuard Home" }
        val cleanChild = childName.trim().ifBlank { "Child Phone" }
        val cur = _state.value
        prefs.edit()
            .putString(KEY_FAMILY_NAME, cleanFamily)
            .putString(KEY_CHILD_NAME, cleanChild)
            .apply()
        val updatedInvite = buildInvite(cur.familyId, cleanFamily, cur.childId, cleanChild, cur.invite.pairingCode)
        _state.value = cur.copy(
            familyName = cleanFamily,
            childName = cleanChild,
            invite = updatedInvite,
            syncStatusMessage = "Updated family & child display labels"
        )
    }

    @Synchronized
    fun regeneratePairingInvite() {
        val cur = _state.value
        val newCode = OfflineCryptoHelper.generateSixDigitCode()
        val newFamilyId = "fam-${newCode.take(4)}"
        prefs.edit()
            .putString(KEY_PAIRING_CODE, newCode)
            .putString(KEY_FAMILY_ID, newFamilyId)
            .apply()

        val updatedInvite = buildInvite(newFamilyId, cur.familyName, cur.childId, cur.childName, newCode)
        val updatedPolicy = cur.policy.copy(
            version = cur.policy.version + 1,
            familyId = newFamilyId,
            issuedAtMillis = System.currentTimeMillis()
        )
        prefs.edit().putString(KEY_POLICY_JSON, updatedPolicy.toJsonObject().toString()).apply()

        _state.value = cur.copy(
            familyId = newFamilyId,
            invite = updatedInvite,
            policy = updatedPolicy,
            lastAppliedChildVersion = 0,
            enforcementStatus = EnforcementStatus.CONFIGURED,
            syncStatusMessage = "Generated new pairing code $newCode (QR updated)"
        )
    }

    @Synchronized
    fun setChildEndpoint(hostIp: String, port: Int = OfflineCryptoHelper.PEER_SYNC_PORT) {
        val cleanHost = hostIp.trim()
        prefs.edit()
            .putString(KEY_CHILD_HOST, cleanHost)
            .putInt(KEY_CHILD_PORT, port)
            .apply()
        _state.value = _state.value.copy(
            childHostIp = cleanHost,
            childPort = port
        )
    }

    @Synchronized
    fun toggleInstantLock(locked: Boolean, reason: String? = null) {
        mutatePolicy("Instant Lock ${if (locked) "Activated" else "Released"}") { p ->
            p.copy(
                instantLockActive = locked,
                instantLockReason = if (locked) (reason?.ifBlank { null } ?: "Paused remotely by Parent") else null
            )
        }
    }

    @Synchronized
    fun updateDailyLimit(minutes: Int) {
        val clamped = minutes.coerceIn(15, 720)
        mutatePolicy("Daily limit set to $clamped min") { p ->
            p.copy(dailyTotalLimitMinutes = clamped)
        }
    }

    @Synchronized
    fun upsertAppRule(
        packageName: String,
        appName: String,
        category: String = "CUSTOM",
        dailyLimitMinutes: Int?,
        blocked: Boolean
    ) {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isBlank()) return
        val cleanName = appName.trim().ifBlank { cleanPkg }
        mutatePolicy("Updated rule for $cleanName") { p ->
            val updatedList = p.appRules.toMutableList()
            val idx = updatedList.indexOfFirst { it.packageName == cleanPkg }
            val newRule = OfflineAppRule(
                packageName = cleanPkg,
                appName = cleanName,
                category = category,
                dailyLimitMinutes = dailyLimitMinutes,
                blocked = blocked
            )
            if (idx >= 0) {
                updatedList[idx] = newRule
            } else {
                updatedList.add(0, newRule)
            }
            p.copy(appRules = updatedList)
        }
    }

    @Synchronized
    fun toggleVpnFilter(enabled: Boolean) {
        mutatePolicy("VPN Web Shield ${if (enabled) "enabled" else "paused"}") { p ->
            p.copy(vpnFilterEnabled = enabled)
        }
    }

    @Synchronized
    fun toggleWebCategory(category: String, blocked: Boolean) {
        if (MANDATORY_WEB_CATEGORIES.contains(category)) return
        mutatePolicy("Category $category ${if (blocked) "blocked" else "allowed"}") { p ->
            val current = p.blockedCategories.toMutableSet()
            if (blocked) current.add(category) else current.remove(category)
            current.addAll(MANDATORY_WEB_CATEGORIES)
            p.copy(blockedCategories = current.toList())
        }
    }

    @Synchronized
    fun addCustomBlockedDomain(domain: String) {
        val clean = normalizeDomain(domain) ?: return
        mutatePolicy("Blocked domain $clean") { p ->
            val blocked = (p.customBlockedDomains + clean).distinct()
            val allowed = p.customAllowedDomains.filterNot { it.equals(clean, ignoreCase = true) }
            p.copy(customBlockedDomains = blocked, customAllowedDomains = allowed)
        }
    }

    @Synchronized
    fun removeCustomBlockedDomain(domain: String) {
        mutatePolicy("Removed blocked domain $domain") { p ->
            p.copy(customBlockedDomains = p.customBlockedDomains.filterNot { it.equals(domain, ignoreCase = true) })
        }
    }

    @Synchronized
    fun addCustomAllowedDomain(domain: String) {
        val clean = normalizeDomain(domain) ?: return
        mutatePolicy("Allowed domain $clean") { p ->
            val allowed = (p.customAllowedDomains + clean).distinct()
            val blocked = p.customBlockedDomains.filterNot { it.equals(clean, ignoreCase = true) }
            p.copy(customAllowedDomains = allowed, customBlockedDomains = blocked)
        }
    }

    @Synchronized
    fun removeCustomAllowedDomain(domain: String) {
        mutatePolicy("Removed allowed domain $domain") { p ->
            p.copy(customAllowedDomains = p.customAllowedDomains.filterNot { it.equals(domain, ignoreCase = true) })
        }
    }

    @Synchronized
    fun recordLocalExtraTimeGrant(request: OfflineExtraTimeRequest, approved: Boolean, minutes: Int) {
        val cur = _state.value
        val updatedTelemetry = cur.telemetry?.let { tel ->
            tel.copy(
                pendingRequests = tel.pendingRequests.filterNot { it.requestId == request.requestId }
            )
        }
        updatedTelemetry?.let {
            prefs.edit().putString(KEY_TELEMETRY_JSON, it.toJsonObject().toString()).apply()
        }

        if (approved && minutes > 0) {
            val now = System.currentTimeMillis()
            val grant = OfflineExtraTimeGrant(
                grantId = "grant-${UUID.randomUUID().toString().take(8)}",
                packageName = request.packageName,
                minutesGranted = minutes,
                grantedAtMillis = now,
                expiresAtMillis = now + 24 * 60 * 60 * 1000L
            )
            mutatePolicy("Approved +$minutes min for ${request.appName}") { p ->
                val active = p.extraTimeGrants.filter { it.expiresAtMillis > now }
                p.copy(extraTimeGrants = active + grant)
            }
            _state.value = _state.value.copy(telemetry = updatedTelemetry)
        } else {
            _state.value = cur.copy(
                telemetry = updatedTelemetry,
                syncStatusMessage = "Rejected extra-time request for ${request.appName}"
            )
        }
    }

    @Synchronized
    fun markPolicySynced(appliedVersion: Int, message: String) {
        prefs.edit().putInt(KEY_LAST_APPLIED_VER, appliedVersion).apply()
        val cur = _state.value
        _state.value = cur.copy(
            lastAppliedChildVersion = appliedVersion,
            enforcementStatus = if (appliedVersion >= cur.policy.version) {
                EnforcementStatus.ENFORCED
            } else {
                EnforcementStatus.PENDING
            },
            syncStatusMessage = message,
            lastSyncedAtMillis = System.currentTimeMillis()
        )
    }

    @Synchronized
    fun updateTelemetry(telemetry: OfflineChildTelemetry, sourceMessage: String) {
        prefs.edit()
            .putString(KEY_TELEMETRY_JSON, telemetry.toJsonObject().toString())
            .putInt(KEY_LAST_APPLIED_VER, telemetry.appliedPolicyVersion)
            .apply()

        val cur = _state.value
        val healthyPerms = telemetry.usageAccessGranted && telemetry.overlayGranted
        val status = when {
            !healthyPerms -> EnforcementStatus.DEGRADED
            telemetry.appliedPolicyVersion >= cur.policy.version -> EnforcementStatus.ENFORCED
            else -> EnforcementStatus.PENDING
        }

        _state.value = cur.copy(
            childName = telemetry.childName.ifBlank { cur.childName },
            lastAppliedChildVersion = telemetry.appliedPolicyVersion,
            enforcementStatus = status,
            telemetry = telemetry,
            syncStatusMessage = sourceMessage,
            lastSyncedAtMillis = System.currentTimeMillis()
        )
    }

    @Synchronized
    fun setSyncStatus(message: String, isError: Boolean = false) {
        val cur = _state.value
        _state.value = cur.copy(
            enforcementStatus = if (isError && cur.lastAppliedChildVersion == 0) {
                EnforcementStatus.PENDING
            } else {
                cur.enforcementStatus
            },
            syncStatusMessage = message
        )
    }

    @Synchronized
    fun resetFamily() {
        prefs.edit().clear().apply()
        _state.value = loadInitialState().copy(
            syncStatusMessage = "Local family state reset cleanly"
        )
    }

    private fun mutatePolicy(summary: String, transform: (OfflinePolicySnapshot) -> OfflinePolicySnapshot) {
        val cur = _state.value
        val updated = transform(cur.policy).copy(
            version = cur.policy.version + 1,
            issuedAtMillis = System.currentTimeMillis()
        )
        prefs.edit().putString(KEY_POLICY_JSON, updated.toJsonObject().toString()).apply()
        _state.value = cur.copy(
            policy = updated,
            enforcementStatus = EnforcementStatus.PENDING,
            syncStatusMessage = "$summary (v${updated.version} pending sync to Child)"
        )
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
