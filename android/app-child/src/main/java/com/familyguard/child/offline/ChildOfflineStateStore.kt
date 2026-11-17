package com.familyguard.child.offline

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.familyguard.core.offline.OfflineAppUsageStat
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflineDnsEvent
import com.familyguard.core.offline.OfflineExtraTimeGrant
import com.familyguard.core.offline.OfflineExtraTimeRequest
import com.familyguard.core.offline.OfflinePolicySnapshot
import com.familyguard.core.offline.PairingInvitePayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val pairedAtMillis: Long
)

data class ChildRuntimeUiState(
    val pairedIdentity: PairedDeviceIdentity? = null,
    val policy: OfflinePolicySnapshot = OfflinePolicySnapshot(),
    val localIpAddress: String? = null,
    val vpnRunning: Boolean = false,
    val monitorRunning: Boolean = false,
    val usageStatsGranted: Boolean = false,
    val overlayGranted: Boolean = false,
    val vpnPrepared: Boolean = false,
    val batteryPercent: Int = 100,
    val todayTotalUsedMinutes: Int = 0,
    val topAppsUsage: List<OfflineAppUsageStat> = emptyList(),
    val dnsQueriesIntercepted: Long = 0L,
    val dnsQueriesBlocked: Long = 0L,
    val dnsEvents: List<OfflineDnsEvent> = emptyList(),
    val extraTimeRequests: List<OfflineExtraTimeRequest> = emptyList(),
    val activeGrants: List<OfflineExtraTimeGrant> = emptyList(),
    val lastSyncMessage: String = "Standalone Offline Mode Ready"
)

class ChildOfflineStateStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = createSecurePrefs(appContext)

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<ChildRuntimeUiState> = _state.asStateFlow()

    private fun createSecurePrefs(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "familyguard_child_secure_store",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            context.getSharedPreferences("familyguard_child_fallback_store", Context.MODE_PRIVATE)
        }
    }

    private fun loadInitialState(): ChildRuntimeUiState {
        val pairedJson = prefs.getString(KEY_PAIRED_IDENTITY, null)
        val paired = pairedJson?.let { parsePairedIdentity(it) }

        val policyJson = prefs.getString(KEY_POLICY_JSON, null)
        val policy = policyJson?.let {
            try {
                OfflinePolicySnapshot.fromJsonObject(JSONObject(it))
            } catch (_: Exception) {
                OfflinePolicySnapshot()
            }
        } ?: OfflinePolicySnapshot()

        val reqsJson = prefs.getString(KEY_REQUESTS_JSON, null)
        val requests = reqsJson?.let { parseRequests(it) } ?: emptyList()

        return ChildRuntimeUiState(
            pairedIdentity = paired,
            policy = policy,
            localIpAddress = OfflineCryptoHelper.getLocalLanIpAddress(),
            extraTimeRequests = requests,
            activeGrants = policy.extraTimeGrants
        )
    }

    @Synchronized
    fun pairWithInvite(invite: PairingInvitePayload): PairedDeviceIdentity {
        val deviceId = _state.value.pairedIdentity?.deviceId ?: "child-${UUID.randomUUID().toString().take(8)}"
        val identity = PairedDeviceIdentity(
            familyId = invite.familyId,
            familyName = invite.familyName,
            childId = invite.childId,
            childName = invite.childName,
            deviceId = deviceId,
            hmacSecretHex = invite.hmacSecretHex,
            parentHostHint = invite.parentHostHint,
            pairedAtMillis = System.currentTimeMillis()
        )
        prefs.edit().putString(KEY_PAIRED_IDENTITY, serializePairedIdentity(identity)).apply()

        val updatedPolicy = _state.value.policy.copy(
            familyId = invite.familyId,
            childId = invite.childId
        )
        prefs.edit().putString(KEY_POLICY_JSON, updatedPolicy.toJsonObject().toString()).apply()

        _state.value = _state.value.copy(
            pairedIdentity = identity,
            policy = updatedPolicy,
            lastSyncMessage = "Paired with ${invite.familyName} (${invite.childName})"
        )
        return identity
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
    fun unpair() {
        prefs.edit()
            .remove(KEY_PAIRED_IDENTITY)
            .remove(KEY_POLICY_JSON)
            .remove(KEY_REQUESTS_JSON)
            .apply()
        _state.value = ChildRuntimeUiState(
            localIpAddress = OfflineCryptoHelper.getLocalLanIpAddress(),
            lastSyncMessage = "Device unpaired cleanly"
        )
    }

    @Synchronized
    fun applyPolicy(newPolicy: OfflinePolicySnapshot, sourceLabel: String): Boolean {
        val current = _state.value.policy
        // Reject stale versions unless resetting from default v1 unpaired baseline
        if (_state.value.pairedIdentity != null && newPolicy.version < current.version) {
            return false
        }
        prefs.edit().putString(KEY_POLICY_JSON, newPolicy.toJsonObject().toString()).apply()

        val grants = newPolicy.extraTimeGrants.filter { it.expiresAtMillis > System.currentTimeMillis() }
        // Update matching extra-time requests to APPROVED if grant exists
        val updatedRequests = _state.value.extraTimeRequests.map { req ->
            val matchedGrant = grants.any { it.packageName == req.packageName || it.packageName == null }
            if (req.status == "PENDING" && matchedGrant) req.copy(status = "APPROVED") else req
        }
        saveRequests(updatedRequests)

        _state.value = _state.value.copy(
            policy = newPolicy,
            activeGrants = grants,
            extraTimeRequests = updatedRequests,
            lastSyncMessage = "Applied policy v${newPolicy.version} ($sourceLabel)"
        )
        return true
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
        batteryPercent: Int,
        todayTotalUsedMinutes: Int,
        topAppsUsage: List<OfflineAppUsageStat>
    ) {
        _state.value = _state.value.copy(
            localIpAddress = OfflineCryptoHelper.getLocalLanIpAddress(),
            usageStatsGranted = usageStatsGranted,
            overlayGranted = overlayGranted,
            vpnPrepared = vpnPrepared,
            vpnRunning = vpnRunning,
            monitorRunning = monitorRunning,
            batteryPercent = batteryPercent,
            todayTotalUsedMinutes = todayTotalUsedMinutes,
            topAppsUsage = topAppsUsage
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
    fun submitExtraTimeRequest(packageName: String, appName: String, requestedMinutes: Int, reason: String?): OfflineExtraTimeRequest {
        val now = System.currentTimeMillis()
        val existing = _state.value.extraTimeRequests.firstOrNull {
            it.packageName == packageName && it.status == "PENDING" && it.expiresAtMillis > now
        }
        if (existing != null) return existing

        val request = OfflineExtraTimeRequest(
            requestId = "req-${UUID.randomUUID().toString().take(8)}",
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
        _state.value = _state.value.copy(
            extraTimeRequests = list,
            lastSyncMessage = "Requested +$requestedMinutes min for $appName"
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
        val updatedRequests = _state.value.extraTimeRequests.map { req ->
            if (requestId != null && req.requestId == requestId) {
                req.copy(status = if (approved) "APPROVED" else "REJECTED")
            } else {
                req
            }
        }
        saveRequests(updatedRequests)

        val currentGrants = _state.value.activeGrants.toMutableList()
        if (approved && minutesGranted > 0) {
            currentGrants.add(
                OfflineExtraTimeGrant(
                    grantId = "grant-${UUID.randomUUID().toString().take(8)}",
                    packageName = packageName,
                    minutesGranted = minutesGranted,
                    grantedAtMillis = now,
                    expiresAtMillis = now + 24 * 60 * 60 * 1000L
                )
            )
        }

        val updatedPolicy = _state.value.policy.copy(extraTimeGrants = currentGrants)
        prefs.edit().putString(KEY_POLICY_JSON, updatedPolicy.toJsonObject().toString()).apply()

        _state.value = _state.value.copy(
            extraTimeRequests = updatedRequests,
            activeGrants = currentGrants,
            policy = updatedPolicy,
            lastSyncMessage = if (approved) "Approved +$minutesGranted min extra time" else "Extra-time request rejected"
        )
    }

    fun getRemainingBonusMinutes(packageName: String): Int {
        val now = System.currentTimeMillis()
        return _state.value.activeGrants
            .filter { it.expiresAtMillis > now && (it.packageName == null || it.packageName == packageName) }
            .sumOf { grant ->
                val elapsedMinutes = ((now - grant.grantedAtMillis) / 60_000L).toInt().coerceAtLeast(0)
                (grant.minutesGranted - elapsedMinutes).coerceAtLeast(0)
            }
    }

    private fun saveRequests(list: List<OfflineExtraTimeRequest>) {
        val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
        prefs.edit().putString(KEY_REQUESTS_JSON, arr.toString()).apply()
    }

    private fun parseRequests(raw: String): List<OfflineExtraTimeRequest> {
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) add(OfflineExtraTimeRequest.fromJson(arr.getJSONObject(i)))
            }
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
                pairedAtMillis = obj.optLong("pairedAtMillis", System.currentTimeMillis())
            )
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val KEY_PAIRED_IDENTITY = "paired_identity"
        private const val KEY_POLICY_JSON = "policy_json"
        private const val KEY_REQUESTS_JSON = "requests_json"

        @Volatile
        private var instance: ChildOfflineStateStore? = null

        fun getInstance(context: Context): ChildOfflineStateStore {
            return instance ?: synchronized(this) {
                instance ?: ChildOfflineStateStore(context).also { instance = it }
            }
        }
    }
}
