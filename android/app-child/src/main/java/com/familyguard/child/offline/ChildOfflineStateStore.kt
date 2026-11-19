package com.familyguard.child.offline

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import com.familyguard.core.offline.CloudSyncSession
import com.familyguard.core.offline.OfflineAppUsageStat
import com.familyguard.core.offline.OfflineAuditEntry
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflineDnsEvent
import com.familyguard.core.offline.OfflineExtraTimeGrant
import com.familyguard.core.offline.OfflineExtraTimeRequest
import com.familyguard.core.offline.OfflineInstalledApp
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
    val cloudSession: CloudSyncSession? = null,
    val policy: OfflinePolicySnapshot = OfflinePolicySnapshot(),
    val localIpAddress: String? = null,
    val vpnRunning: Boolean = false,
    val monitorRunning: Boolean = false,
    val usageStatsGranted: Boolean = false,
    val overlayGranted: Boolean = false,
    val vpnPrepared: Boolean = false,
    val batteryUnoptimized: Boolean = false,
    val batteryPercent: Int = 100,
    val todayTotalUsedMinutes: Int = 0,
    val topAppsUsage: List<OfflineAppUsageStat> = emptyList(),
    val installedApps: List<OfflineInstalledApp> = emptyList(),
    val dnsQueriesIntercepted: Long = 0L,
    val dnsQueriesBlocked: Long = 0L,
    val dnsEvents: List<OfflineDnsEvent> = emptyList(),
    val extraTimeRequests: List<OfflineExtraTimeRequest> = emptyList(),
    val activeGrants: List<OfflineExtraTimeGrant> = emptyList(),
    val tamperAlerts: List<OfflineAuditEntry> = emptyList(),
    val lastSyncMessage: String = "Hybrid Cloud + LAN Mode Ready"
)

class ChildOfflineStateStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = createSecurePrefs(appContext)

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<ChildRuntimeUiState> = _state.asStateFlow()

    private fun createSecurePrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences("familyguard_child_store", Context.MODE_PRIVATE)
    }

    private fun loadInitialState(): ChildRuntimeUiState {
        val pairedJson = prefs.getString(KEY_PAIRED_IDENTITY, null)
        val paired = pairedJson?.let { parsePairedIdentity(it) }

        val cloudJson = prefs.getString(KEY_CLOUD_SESSION, null)
        val cloudSession = cloudJson?.let {
            try {
                CloudSyncSession.fromJson(JSONObject(it))
            } catch (_: Throwable) {
                null
            }
        }

        val policyJson = prefs.getString(KEY_POLICY_JSON, null)
        val policy = policyJson?.let {
            try {
                OfflinePolicySnapshot.fromJsonObject(JSONObject(it))
            } catch (_: Throwable) {
                OfflinePolicySnapshot()
            }
        } ?: OfflinePolicySnapshot()

        val reqsJson = prefs.getString(KEY_REQUESTS_JSON, null)
        val requests = reqsJson?.let { parseRequests(it) } ?: emptyList()

        val alertsJson = prefs.getString(KEY_TAMPER_ALERTS, null)
        val alerts = alertsJson?.let { parseAuditEntries(it) } ?: emptyList()

        return ChildRuntimeUiState(
            pairedIdentity = paired,
            cloudSession = cloudSession,
            policy = policy,
            localIpAddress = null,
            extraTimeRequests = requests,
            activeGrants = anchorGrantsMonotonic(policy.extraTimeGrants),
            tamperAlerts = alerts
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

    suspend fun refreshLocalIpAsync() {
        val lanIp = withContext(Dispatchers.IO) {
            OfflineCryptoHelper.getLocalLanIpAddress()
        } ?: return
        synchronized(this) {
            if (_state.value.localIpAddress != lanIp) {
                _state.value = _state.value.copy(localIpAddress = lanIp)
            }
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
            pairedAtMillis = System.currentTimeMillis()
        )
        prefs.edit().putString(KEY_PAIRED_IDENTITY, serializePairedIdentity(identity)).apply()

        val updatedPolicy = _state.value.policy.copy(
            familyId = invite.familyId,
            childId = invite.childId,
            guardianPinHash = invite.guardianPinHash.ifBlank { _state.value.policy.guardianPinHash }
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
    fun applyCloudSession(session: CloudSyncSession): PairedDeviceIdentity {
        prefs.edit().putString(KEY_CLOUD_SESSION, session.toJson().toString()).apply()
        val existing = _state.value.pairedIdentity
        val deviceId = existing?.deviceId ?: "child_${UUID.randomUUID().toString().take(8)}"
        val deterministicSecret = OfflineCryptoHelper.sha256Hex("FG-OFFLINE-PIN-${session.syncCode}")
        val identity = PairedDeviceIdentity(
            familyId = session.familyId,
            familyName = session.familyName,
            childId = session.childId,
            childName = session.childName,
            deviceId = deviceId,
            hmacSecretHex = existing?.hmacSecretHex ?: deterministicSecret,
            parentHostHint = existing?.parentHostHint,
            pairedAtMillis = existing?.pairedAtMillis ?: System.currentTimeMillis()
        )
        prefs.edit().putString(KEY_PAIRED_IDENTITY, serializePairedIdentity(identity)).apply()

        val updatedPolicy = _state.value.policy.copy(
            familyId = session.familyId,
            childId = session.childId,
            guardianPinHash = session.guardianPinHash.ifBlank { _state.value.policy.guardianPinHash }
        )
        prefs.edit().putString(KEY_POLICY_JSON, updatedPolicy.toJsonObject().toString()).apply()

        _state.value = _state.value.copy(
            pairedIdentity = identity,
            cloudSession = session,
            policy = updatedPolicy,
            lastSyncMessage = "Cloud Sync linked to ${session.familyName} (${session.childName})"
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
    fun unpair(reason: String = "Device unpaired cleanly") {
        prefs.edit()
            .remove(KEY_PAIRED_IDENTITY)
            .remove(KEY_CLOUD_SESSION)
            .remove(KEY_POLICY_JSON)
            .remove(KEY_REQUESTS_JSON)
            .apply()
        _state.value = ChildRuntimeUiState(
            localIpAddress = _state.value.localIpAddress,
            lastSyncMessage = reason
        )
    }

    fun hasGuardianPin(): Boolean {
        val hash = activeGuardianPinHash()
        return hash.isNotBlank()
    }

    fun activeGuardianPinHash(): String {
        val pHash = _state.value.policy.guardianPinHash
        if (pHash.isNotBlank()) return pHash
        return _state.value.cloudSession?.guardianPinHash ?: ""
    }

    fun verifyGuardianPin(pin: String): Boolean {
        val expected = activeGuardianPinHash()
        return OfflineCryptoHelper.verifyGuardianPin(pin, expected)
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
        _state.value = _state.value.copy(tamperAlerts = updated)
        return entry
    }

    @Synchronized
    fun applyPolicy(newPolicy: OfflinePolicySnapshot, sourceLabel: String): Boolean {
        if (newPolicy.remoteRevoked) {
            unpair("Device remotely unpaired by Guardian ($sourceLabel)")
            return true
        }
        val current = _state.value.policy
        if (_state.value.pairedIdentity != null && newPolicy.version < current.version) {
            return false
        }
        val preservedPin = newPolicy.guardianPinHash.ifBlank { current.guardianPinHash }
        val anchoredGrants = anchorGrantsMonotonic(newPolicy.extraTimeGrants)
        val finalPolicy = newPolicy.copy(
            guardianPinHash = preservedPin,
            extraTimeGrants = anchoredGrants
        )
        prefs.edit().putString(KEY_POLICY_JSON, finalPolicy.toJsonObject().toString()).apply()

        val activeGrants = anchoredGrants.filter { isGrantStillActive(it) }
        val updatedRequests = _state.value.extraTimeRequests.map { req ->
            val matchedGrant = activeGrants.any { it.packageName == req.packageName || it.packageName == null }
            if (req.status == "PENDING" && matchedGrant) req.copy(status = "APPROVED") else req
        }
        saveRequests(updatedRequests)

        _state.value = _state.value.copy(
            policy = finalPolicy,
            activeGrants = activeGrants,
            extraTimeRequests = updatedRequests,
            lastSyncMessage = "Applied policy v${finalPolicy.version} ($sourceLabel)"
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
        batteryUnoptimized: Boolean,
        batteryPercent: Int,
        todayTotalUsedMinutes: Int,
        topAppsUsage: List<OfflineAppUsageStat>,
        installedApps: List<OfflineInstalledApp>? = null
    ) {
        val cur = _state.value
        _state.value = cur.copy(
            localIpAddress = OfflineCryptoHelper.getLocalLanIpAddress() ?: cur.localIpAddress,
            usageStatsGranted = usageStatsGranted,
            overlayGranted = overlayGranted,
            vpnPrepared = vpnPrepared,
            vpnRunning = vpnRunning,
            monitorRunning = monitorRunning,
            batteryUnoptimized = batteryUnoptimized,
            batteryPercent = batteryPercent,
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
        prefs.edit().putString(KEY_POLICY_JSON, updatedPolicy.toJsonObject().toString()).apply()

        _state.value = _state.value.copy(
            extraTimeRequests = updatedRequests,
            activeGrants = currentGrants,
            policy = updatedPolicy,
            lastSyncMessage = if (approved) "Approved +$minutesGranted min bonus (monotonic timer)" else "Extra-time request rejected"
        )
    }

    /**
     * Tamper-resistant bonus remaining calculation using monotonic SystemClock.elapsedRealtime()
     * so manually rolling back the Android wall clock cannot extend bonus minutes.
     */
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

    private fun saveAuditEntries(list: List<OfflineAuditEntry>) {
        val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
        prefs.edit().putString(KEY_TAMPER_ALERTS, arr.toString()).apply()
    }

    private fun parseAuditEntries(raw: String): List<OfflineAuditEntry> {
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) add(OfflineAuditEntry.fromJson(arr.getJSONObject(i)))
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
        private const val KEY_CLOUD_SESSION = "cloud_session"
        private const val KEY_POLICY_JSON = "policy_json"
        private const val KEY_REQUESTS_JSON = "requests_json"
        private const val KEY_TAMPER_ALERTS = "tamper_alerts"

        @Volatile
        private var instance: ChildOfflineStateStore? = null

        fun getInstance(context: Context): ChildOfflineStateStore {
            return instance ?: synchronized(this) {
                instance ?: ChildOfflineStateStore(context).also { instance = it }
            }
        }
    }
}
