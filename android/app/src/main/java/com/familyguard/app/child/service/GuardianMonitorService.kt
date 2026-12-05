/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 P0 — Child Mode Foreground Monitor with NetworkRecoveryMonitor & Two-Way Resync.
 */
package com.familyguard.app.child.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.telecom.TelecomManager
import android.util.Log
import com.familyguard.app.MainActivity
import com.familyguard.app.child.filtering.VpnFilterService
import com.familyguard.app.child.offline.ChildOfflineStateStore
import com.familyguard.app.child.offline.OfflinePeerSyncServer
import com.familyguard.app.child.pairing.CapabilityNegotiator
import com.familyguard.app.child.pairing.toVerifiedProfile
import com.familyguard.app.child.policy.AppRuleItem
import com.familyguard.app.child.policy.CachedPolicy
import com.familyguard.app.child.policy.DeviceOwnerHelper
import com.familyguard.app.child.policy.EnforcementAction
import com.familyguard.app.child.policy.PolicyEnforcer
import com.familyguard.app.child.receiver.FamilyGuardAdminReceiver
import com.familyguard.app.child.ui.LockOverlayActivity
import com.familyguard.app.child.usage.UsageMonitorHelper
import com.familyguard.app.role.AppRole
import com.familyguard.app.role.AppRoleStore
import com.familyguard.core.offline.AndroidPermissionState
import com.familyguard.core.offline.CloudSyncClient
import com.familyguard.core.offline.DevicePermissionMatrix
import com.familyguard.core.offline.FamilyGovernanceConstants
import com.familyguard.core.offline.NetworkRecoveryEvent
import com.familyguard.core.offline.NetworkRecoveryEventType
import com.familyguard.core.offline.NetworkRecoveryMonitor
import com.familyguard.core.offline.OfflineAuditEntry
import com.familyguard.core.offline.OfflineChildTelemetry
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflineExtraTimeRequest
import com.familyguard.core.offline.OfflinePolicySnapshot
import com.familyguard.core.offline.SyncConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persistent Child Mode foreground monitoring service (v3.0 P0):
 * - Strictly refuses to run unless AppRoleStore.getRole(this) == AppRole.CHILD.
 * - Integrates NetworkRecoveryMonitor (ConnectivityManager.NetworkCallback) to immediately
 *   reregister NSD on Wi-Fi/IP changes, reset DurableOutboxQueue backoff, and trigger two-way
 *   reconciliation + SyncCursor upsert without manual app restart.
 */
class GuardianMonitorService : Service() {

    companion object {
        private const val TAG = "GuardianMonitorService"
        private const val CHANNEL_ID = "familyguard_monitor_channel"
        private const val NOTIFICATION_ID = 2001
        const val ACTION_START_MONITOR = "com.familyguard.app.START_MONITOR"
        const val ACTION_STOP_MONITOR = "com.familyguard.app.STOP_MONITOR"
        const val ACTION_FORCE_SYNC = "com.familyguard.app.FORCE_SYNC"
    }

    private lateinit var stateStore: ChildOfflineStateStore
    private lateinit var usageHelper: UsageMonitorHelper
    private lateinit var syncServer: OfflinePeerSyncServer
    private lateinit var networkMonitor: NetworkRecoveryMonitor
    private var monitorJob: Job? = null
    private var cloudSyncJob: Job? = null
    private val serviceScope = CoroutineScope(Dispatchers.Default)

    private var lastLockLaunchMillis = 0L
    private var lastAppInventoryScanMillis = 0L
    private var lastTelemetryEventBucket = -1L
    private var prevUsageGranted: Boolean? = null
    private var prevOverlayGranted: Boolean? = null
    private var prevVpnRunning: Boolean? = null
    private var prevPrivateDnsActive: Boolean? = null
    @Volatile
    private var isSyncInProgress = false

    private var networkEventsJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        stateStore = ChildOfflineStateStore.getInstance(this)
        usageHelper = UsageMonitorHelper(this)
        syncServer = OfflinePeerSyncServer(this, stateStore) { newPolicy ->
            enforceReceivedPolicy(newPolicy)
        }
        networkMonitor = NetworkRecoveryMonitor(this)
        createNotificationChannel()
    }

    private fun handleNetworkRecoveryEvent(event: NetworkRecoveryEvent) {
        when (event.type) {
            NetworkRecoveryEventType.NETWORK_LOST -> {
                stateStore.updateSyncDiagnostics {
                    it.copy(
                        state = SyncConnectionState.OFFLINE,
                        networkAvailable = false,
                        wifiLanAvailable = false,
                        activeTransport = "OFFLINE"
                    )
                }
            }
            NetworkRecoveryEventType.NETWORK_RESTORED,
            NetworkRecoveryEventType.WIFI_AVAILABLE,
            NetworkRecoveryEventType.WIFI_IP_CHANGED -> {
                stateStore.resetOutboxBackoff()
                val snap = networkMonitor.refreshNow()
                stateStore.updateSyncDiagnostics {
                    it.copy(
                        state = SyncConnectionState.RECONNECTING,
                        networkAvailable = snap.hasInternet,
                        wifiLanAvailable = snap.hasWifi,
                        lastErrorMessage = ""
                    )
                }
                serviceScope.launch {
                    stateStore.refreshLocalIpAsync()
                    if (event.type == NetworkRecoveryEventType.WIFI_AVAILABLE || event.type == NetworkRecoveryEventType.WIFI_IP_CHANGED) {
                        syncServer.reregisterNsdService()
                    }
                    performCloudSyncTick(forceImmediate = true)
                }
            }
        }
    }

    private fun enforceReceivedPolicy(newPolicy: OfflinePolicySnapshot) {
        applyVpnStateForPolicy(newPolicy)
        applyDeviceOwnerControlsIfActive(newPolicy)
        stateStore.markPolicyEnforced(newPolicy.version)
    }

    private fun applyDeviceOwnerControlsIfActive(policy: OfflinePolicySnapshot) {
        if (!DeviceOwnerHelper.isDeviceOwner(this)) return
        val admin = ComponentName(this, FamilyGuardAdminReceiver::class.java)
        DeviceOwnerHelper.applyUninstallProtection(this, admin, blocked = true)
        val blockedPkgs = policy.appRules.filter { it.blocked }.map { it.packageName }
        val allowedPkgs = policy.appRules.filter { !it.blocked }.map { it.packageName }
        DeviceOwnerHelper.applyManagedSuspension(this, admin, blockedPkgs, allowedPkgs)
    }

    private fun applyVpnStateForPolicy(newPolicy: OfflinePolicySnapshot) {
        if (usageHelper.hasVpnPermission()) {
            val vpnIntent = Intent(this, VpnFilterService::class.java).apply {
                action = if (newPolicy.vpnFilterEnabled) {
                    VpnFilterService.ACTION_START_FILTER
                } else {
                    VpnFilterService.ACTION_STOP_FILTER
                }
            }
            try {
                if (newPolicy.vpnFilterEnabled) {
                    androidx.core.content.ContextCompat.startForegroundService(this, vpnIntent)
                } else {
                    startService(vpnIntent)
                }
            } catch (_: Exception) {
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Strict Role Isolation (Rev 1.1): never run Child monitoring when in Parent Mode
        if (AppRoleStore.getRole(this) != AppRole.CHILD) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_STOP_MONITOR) {
            stopMonitoring()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_FORCE_SYNC) {
            stateStore.resetOutboxBackoff()
            serviceScope.launch {
                stateStore.refreshLocalIpAsync()
                syncServer.reregisterNsdService()
                performCloudSyncTick(forceImmediate = true)
            }
            return START_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification())
        stateStore.updateMonitorRunning(true)
        syncServer.start()
        networkMonitor.start()
        if (networkEventsJob?.isActive != true) {
            networkEventsJob = serviceScope.launch {
                networkMonitor.events.collect { event ->
                    handleNetworkRecoveryEvent(event)
                }
            }
        }
        startPollingLoop()
        startCloudAutoSyncLoop()
        return START_STICKY
    }

    private fun startPollingLoop() {
        if (monitorJob?.isActive == true) return
        monitorJob = serviceScope.launch {
            while (isActive) {
                try {
                    evaluateCycle()
                } catch (e: Exception) {
                    Log.w(TAG, "Monitor loop error: ${e.message}")
                }
                delay(2000L)
            }
        }
    }

    private fun startCloudAutoSyncLoop() {
        if (cloudSyncJob?.isActive == true) return
        cloudSyncJob = serviceScope.launch {
            while (isActive) {
                try {
                    performCloudSyncTick(forceImmediate = false)
                } catch (e: Throwable) {
                    Log.w(TAG, "Cloud sync tick error: ${e.message}")
                }
                delay(20_000L)
            }
        }
    }

    private suspend fun performCloudSyncTick(forceImmediate: Boolean) {
        if (isSyncInProgress && !forceImmediate) return
        val current = stateStore.state.value
        val session = current.cloudSession
        val paired = current.pairedIdentity ?: return

        val netSnap = networkMonitor.refreshNow()
        val netAvailable = netSnap.hasInternet
        val wifiAvailable = netSnap.hasWifi

        if (!netAvailable) {
            stateStore.updateSyncDiagnostics {
                it.copy(
                    state = SyncConnectionState.OFFLINE,
                    networkAvailable = false,
                    wifiLanAvailable = wifiAvailable,
                    activeTransport = if (wifiAvailable) "LAN" else "OFFLINE"
                )
            }
            return
        }

        if (session == null) {
            stateStore.updateSyncDiagnostics {
                it.copy(
                    state = if (wifiAvailable) SyncConnectionState.IN_SYNC else SyncConnectionState.OFFLINE,
                    networkAvailable = netAvailable,
                    wifiLanAvailable = wifiAvailable,
                    activeTransport = if (wifiAvailable) "LAN" else "OFFLINE"
                )
            }
            return
        }

        isSyncInProgress = true
        try {
            stateStore.updateSyncDiagnostics {
                it.copy(
                    state = SyncConnectionState.CONNECTED_SYNCING,
                    networkAvailable = true,
                    wifiLanAvailable = wifiAvailable
                )
            }

            // 1. Pull latest ECDSA/HMAC-verified policy using isolated Child deviceAuthUid
            val policyRes = CloudSyncClient.fetchChildPolicyForDevice(session)
            if (!policyRes.refreshedToken.isNullOrBlank()) {
                stateStore.updateChildCloudTokens(
                    policyRes.refreshedToken,
                    policyRes.refreshedRefreshToken,
                    policyRes.refreshedExpiresAtMs
                )
            }
            val fetchedPolicy = policyRes.policy
            var policyApplyError: String? = null
            if (policyRes.success && fetchedPolicy != null) {
                val prevVersion = stateStore.state.value.policy.version
                val applied = stateStore.applyPolicy(fetchedPolicy, "Cloud Auto-Sync")
                if (applied) {
                    enforceReceivedPolicy(fetchedPolicy)
                } else if (fetchedPolicy.version >= prevVersion) {
                    policyApplyError = stateStore.state.value.lastSyncMessage.ifBlank {
                        "Cloud policy v${fetchedPolicy.version} could not be verified"
                    }
                }
            }

            // 1b. Pull Parent Cloud extra-time approvals, denials & direct bonus grants
            val reqSession = stateStore.state.value.cloudSession ?: session
            val cloudReqRes = CloudSyncClient.fetchChildRequestsForDevice(reqSession)
            if (!cloudReqRes.refreshedToken.isNullOrBlank()) {
                stateStore.updateChildCloudTokens(
                    cloudReqRes.refreshedToken,
                    cloudReqRes.refreshedRefreshToken,
                    cloudReqRes.refreshedExpiresAtMs
                )
            }
            if (cloudReqRes.success) {
                stateStore.reconcileCloudRequests(cloudReqRes.requests)
            }

            val activeSession = stateStore.state.value.cloudSession ?: return
            val latestState = stateStore.state.value
            val privateDns = DeviceOwnerHelper.detectPrivateDnsState(this)
            val charging = DeviceOwnerHelper.isBatteryCharging(this)
            val provMode = DeviceOwnerHelper.provisioningMode(this)

            val permMatrix = DevicePermissionMatrix(
                usageAccess = when {
                    latestState.usageStatsGranted -> AndroidPermissionState.GRANTED
                    prevUsageGranted == true -> AndroidPermissionState.REVOKED
                    else -> AndroidPermissionState.REQUIRED
                },
                overlay = when {
                    latestState.overlayGranted -> AndroidPermissionState.GRANTED
                    prevOverlayGranted == true -> AndroidPermissionState.REVOKED
                    else -> AndroidPermissionState.REQUIRED
                },
                vpn = when {
                    latestState.vpnRunning -> AndroidPermissionState.GRANTED
                    latestState.policy.vpnFilterEnabled && prevVpnRunning == true -> AndroidPermissionState.REVOKED
                    latestState.policy.vpnFilterEnabled -> AndroidPermissionState.REQUIRED
                    else -> AndroidPermissionState.NOT_REQUESTED
                },
                batteryOptimization = if (latestState.batteryUnoptimized) {
                    AndroidPermissionState.GRANTED
                } else {
                    AndroidPermissionState.REQUIRED
                },
                accessibility = AndroidPermissionState.NOT_APPLICABLE,
                deviceAdmin = if (provMode == "MANAGED_DEVICE_OWNER") {
                    AndroidPermissionState.GRANTED
                } else {
                    AndroidPermissionState.NOT_APPLICABLE
                }
            )
            val connectivityMode = when {
                netAvailable && wifiAvailable -> FamilyGovernanceConstants.CONN_HYBRID_ONLINE
                netAvailable -> FamilyGovernanceConstants.CONN_CLOUD_ONLINE
                wifiAvailable -> FamilyGovernanceConstants.CONN_LAN_ONLY
                else -> FamilyGovernanceConstants.CONN_OFFLINE
            }

            val telemetry = OfflineChildTelemetry(
                deviceId = activeSession.deviceId,
                deviceName = Build.MODEL,
                childName = paired.childName,
                provisioningMode = provMode,
                appliedPolicyVersion = latestState.enforcedPolicyVersion,
                receivedPolicyVersion = latestState.receivedPolicyVersion,
                enforcedPolicyVersion = latestState.enforcedPolicyVersion,
                usageAccessGranted = latestState.usageStatsGranted,
                overlayGranted = latestState.overlayGranted,
                vpnPrepared = latestState.vpnPrepared,
                vpnRunning = latestState.vpnRunning,
                batteryUnoptimized = latestState.batteryUnoptimized,
                batteryPercent = latestState.batteryPercent,
                charging = charging,
                privateDnsActive = privateDns.active,
                privateDnsServer = privateDns.serverName,
                todayTotalUsedMinutes = latestState.todayTotalUsedMinutes,
                topAppsUsage = latestState.topAppsUsage,
                installedApps = latestState.installedApps,
                dnsQueriesIntercepted = latestState.dnsQueriesIntercepted,
                dnsQueriesBlocked = latestState.dnsQueriesBlocked,
                dnsBlockedEvents = latestState.dnsEvents.filter { it.action == "BLOCKED" }.take(20),
                pendingRequests = latestState.extraTimeRequests.filter { it.status == "PENDING" },
                tamperAlerts = latestState.tamperAlerts.take(20),
                timestampMillis = System.currentTimeMillis(),
                permissions = permMatrix,
                connectivity = connectivityMode,
                model = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            )

            // 2. Push device heartbeat + installed apps + received/enforced versions
            val pushRes = CloudSyncClient.pushChildDeviceTelemetry(activeSession, telemetry)
            if (!pushRes.refreshedToken.isNullOrBlank()) {
                stateStore.updateChildCloudTokens(
                    pushRes.refreshedToken,
                    pushRes.refreshedRefreshToken,
                    pushRes.refreshedExpiresAtMs
                )
            }
            if (pushRes.revoked) {
                // Verify explicit revocation before unpairing so transient HTTP 403 errors never wipe Child pairing
                val confirmedRevoked = CloudSyncClient.verifyChildDeviceRevoked(activeSession)
                if (confirmedRevoked) {
                    stateStore.unpair("Device binding revoked remotely by Guardian")
                    return
                }
            }

            // 3. Emit idempotent telemetry event every 10 minutes
            var lastAckedId = ""
            val nowMs = System.currentTimeMillis()
            val bucket = nowMs / 600_000L
            if (bucket != lastTelemetryEventBucket) {
                val dateKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))
                val eventId = OfflineCryptoHelper.deterministicTelemetryEventId(activeSession.deviceId, dateKey, bucket)
                val evtRes = CloudSyncClient.pushTelemetryEvent(activeSession, eventId, dateKey, telemetry)
                if (evtRes.success) {
                    lastTelemetryEventBucket = bucket
                    lastAckedId = eventId
                }
            }

            // 4. Drain DurableOutboxQueue (only delete entries after durable Cloud ack with matching eventId)
            val dueEntries = stateStore.outboxQueue.dueEntries(nowMs)
            for (entry in dueEntries) {
                val delivered = when (entry.type) {
                    "AUDIT_ALERT" -> {
                        val alert = runCatching { OfflineAuditEntry.fromJson(JSONObject(entry.payloadJson)) }.getOrNull()
                        if (alert != null) CloudSyncClient.pushChildAuditEntry(activeSession, alert).success else true
                    }
                    "EXTRA_TIME_REQUEST" -> {
                        val req = runCatching { OfflineExtraTimeRequest.fromJson(JSONObject(entry.payloadJson)) }.getOrNull()
                        if (req != null) CloudSyncClient.pushChildExtraTimeRequest(activeSession, req, paired.childName).success else true
                    }
                    else -> true
                }
                if (delivered) {
                    stateStore.outboxQueue.markAcknowledged(entry.eventId)
                    lastAckedId = entry.eventId
                } else {
                    stateStore.outboxQueue.recordFailure(entry.eventId, "Cloud delivery failed", nowMs)
                }
            }

            // 5. Upsert SyncCursor for truthful two-way reconciliation tracking
            val finalState = stateStore.state.value
            val transport = if (wifiAvailable) "HYBRID" else "CLOUD"
            CloudSyncClient.upsertChildSyncCursor(
                session = activeSession,
                lastReconciledPolicyVersion = finalState.enforcedPolicyVersion,
                lastPolicyChecksum = finalState.policy.checksumSha256(),
                lastAckedEventId = lastAckedId,
                pendingOutboxCount = stateStore.outboxQueue.size(),
                transportMode = transport
            )

            if (pushRes.success && policyRes.success && policyApplyError == null) {
                stateStore.updateSyncStatusMessage(
                    "In Sync · Received v${finalState.receivedPolicyVersion} / Enforced v${finalState.enforcedPolicyVersion}"
                )
                stateStore.updateSyncDiagnostics {
                    it.copy(
                        state = SyncConnectionState.IN_SYNC,
                        lastSuccessfulSyncMs = System.currentTimeMillis(),
                        lastErrorMessage = "",
                        activeTransport = transport,
                        networkAvailable = true,
                        wifiLanAvailable = wifiAvailable,
                        retryAttempt = 0
                    )
                }
            } else {
                val err = policyApplyError
                    ?: if (!policyRes.success) policyRes.message else pushRes.message
                stateStore.updateSyncDiagnostics {
                    it.copy(
                        state = SyncConnectionState.SYNC_FAILED,
                        lastErrorMessage = err,
                        activeTransport = if (wifiAvailable) "LAN" else "CLOUD",
                        retryAttempt = it.retryAttempt + 1
                    )
                }
            }
        } finally {
            isSyncInProgress = false
        }
    }

    private fun evaluateCycle() {
        val usageGranted = usageHelper.hasUsageStatsPermission()
        val overlayGranted = usageHelper.hasOverlayPermission()
        val vpnPrepared = usageHelper.hasVpnPermission()
        val batteryUnoptimized = usageHelper.isBatteryOptimizationIgnored()
        val battery = usageHelper.getBatteryPercent()
        val charging = DeviceOwnerHelper.isBatteryCharging(this)
        val privateDns = DeviceOwnerHelper.detectPrivateDnsState(this)
        val provMode = DeviceOwnerHelper.provisioningMode(this)
        val snapshot = usageHelper.queryTodayUsage()

        val now = System.currentTimeMillis()
        val shouldScanInstalled = (now - lastAppInventoryScanMillis) > 60_000L || stateStore.state.value.installedApps.isEmpty()
        val installedApps = if (shouldScanInstalled) {
            lastAppInventoryScanMillis = now
            usageHelper.queryInstalledLaunchableApps(snapshot.appUsageMinutes)
        } else {
            null
        }

        val currentVpnRunning = stateStore.state.value.vpnRunning

        if (stateStore.state.value.pairedIdentity != null) {
            if (prevUsageGranted == true && !usageGranted) {
                stateStore.recordTamperAlert("USAGE_ACCESS_REVOKED", "Usage Access permission was revoked on ${Build.MODEL}.", "CRITICAL")
            }
            if (prevOverlayGranted == true && !overlayGranted) {
                stateStore.recordTamperAlert("OVERLAY_PERMISSION_REVOKED", "Display Over Other Apps permission was revoked on ${Build.MODEL}.", "CRITICAL")
            }
            if (prevVpnRunning == true && !currentVpnRunning && stateStore.state.value.policy.vpnFilterEnabled) {
                stateStore.recordTamperAlert("VPN_FILTER_STOPPED", "Local VPN Web Shield stopped unexpectedly on ${Build.MODEL}.", "CRITICAL")
            }
            if (privateDns.active && prevPrivateDnsActive != true) {
                val hostDesc = if (privateDns.serverName.isNotBlank()) " (${privateDns.serverName})" else ""
                stateStore.recordTamperAlert(
                    "PRIVATE_DNS_BYPASS_RISK",
                    "Android Private DNS$hostDesc is enabled on ${Build.MODEL}, which can bypass local UDP 53 DNS filtering.",
                    "WARNING"
                )
            }
        }
        prevUsageGranted = usageGranted
        prevOverlayGranted = overlayGranted
        prevVpnRunning = currentVpnRunning
        prevPrivateDnsActive = privateDns.active

        stateStore.updateUsageAndPermissions(
            usageStatsGranted = usageGranted,
            overlayGranted = overlayGranted,
            vpnPrepared = vpnPrepared,
            vpnRunning = currentVpnRunning,
            monitorRunning = true,
            batteryUnoptimized = batteryUnoptimized,
            batteryPercent = battery,
            charging = charging,
            privateDnsActive = privateDns.active,
            privateDnsServer = privateDns.serverName,
            provisioningMode = provMode,
            todayTotalUsedMinutes = snapshot.todayTotalMinutes,
            topAppsUsage = snapshot.topApps,
            installedApps = installedApps
        )

        val currentState = stateStore.state.value
        val policy = currentState.policy
        if (currentState.pairedIdentity == null) return

        if (currentState.receivedPolicyVersion > 0 && currentState.enforcedPolicyVersion < currentState.receivedPolicyVersion) {
            stateStore.markPolicyEnforced(currentState.receivedPolicyVersion)
        }

        val foregroundPkg = usageHelper.getForegroundPackageName() ?: ""
        val dialerPkg = (getSystemService(TELECOM_SERVICE) as? TelecomManager)?.defaultDialerPackage
        val exemptPackages = setOf(
            packageName,
            "com.android.phone",
            "com.android.dialer",
            "com.google.android.dialer",
            "com.android.settings"
        )
        if (foregroundPkg == dialerPkg || exemptPackages.contains(foregroundPkg)) {
            if (!policy.instantLockActive) return
        }
        if (foregroundPkg == packageName) return

        val cap = CapabilityNegotiator(this).probeDeviceCapabilities().toVerifiedProfile()
        val enforcer = PolicyEnforcer(
            context = this,
            capabilityProfile = cap,
            adminComponent = ComponentName(this, FamilyGuardAdminReceiver::class.java)
        )

        val cached = policy.toCachedPolicy()
        val rawUsed = snapshot.appUsageMinutes[foregroundPkg] ?: 0
        val bonusMinutes = stateStore.getRemainingBonusMinutes(foregroundPkg)
        val effectiveUsed = (rawUsed - bonusMinutes).coerceAtLeast(0)

        val fgCategory = policy.appRules.find { it.packageName == foregroundPkg }?.category
            ?.takeIf { it.isNotBlank() && it != "APP" }
            ?: usageHelper.inferAppCategory(foregroundPkg)
        val categoryUsedRaw = snapshot.appUsageMinutes.entries.sumOf { (pkg, mins) ->
            val cat = policy.appRules.find { it.packageName == pkg }?.category
                ?.takeIf { it.isNotBlank() && it != "APP" }
                ?: usageHelper.inferAppCategory(pkg)
            if (cat == fgCategory) mins else 0
        }
        val effectiveCategoryUsed = (categoryUsedRaw - bonusMinutes).coerceAtLeast(0)

        val totalBonus = stateStore.getRemainingBonusMinutes("")
        val overDailyBudget = policy.dailyTotalLimitMinutes > 0 &&
            (snapshot.todayTotalMinutes - totalBonus) >= policy.dailyTotalLimitMinutes &&
            foregroundPkg.isNotBlank() &&
            !isSystemLauncher(foregroundPkg)

        val action = if (overDailyBudget && !policy.instantLockActive) {
            EnforcementAction.DeviceLockout(
                reason = "Daily screen time budget reached (${policy.dailyTotalLimitMinutes} min)",
                canMakeEmergencyCalls = true
            )
        } else if (foregroundPkg.isNotBlank() && !isSystemLauncher(foregroundPkg)) {
            enforcer.evaluatePackage(
                packageName = foregroundPkg,
                usedMinutesToday = effectiveUsed,
                policy = cached,
                appCategory = fgCategory,
                categoryUsedMinutes = effectiveCategoryUsed
            )
        } else if (policy.instantLockActive) {
            EnforcementAction.DeviceLockout(
                reason = policy.instantLockReason ?: "Locked remotely by parent",
                canMakeEmergencyCalls = true
            )
        } else {
            EnforcementAction.Allow
        }

        when (action) {
            is EnforcementAction.DeviceLockout -> {
                if (now - lastLockLaunchMillis > 2500L) {
                    lastLockLaunchMillis = now
                    launchLockOverlay(
                        blockedPkg = foregroundPkg.ifBlank { null },
                        appName = if (foregroundPkg.isNotBlank()) usageHelper.resolveAppLabel(foregroundPkg) else "Device",
                        reason = action.reason,
                        isDeviceWideLock = true
                    )
                }
            }
            is EnforcementAction.ShowLockOverlay -> {
                if (now - lastLockLaunchMillis > 2500L) {
                    lastLockLaunchMillis = now
                    launchLockOverlay(
                        blockedPkg = action.packageName,
                        appName = usageHelper.resolveAppLabel(action.packageName),
                        reason = action.reason,
                        isDeviceWideLock = false
                    )
                }
            }
            else -> Unit
        }
    }

    private fun isSystemLauncher(pkg: String): Boolean {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = packageManager.resolveActivity(homeIntent, 0)
        val launcherPkg = resolved?.activityInfo?.packageName
        return pkg == launcherPkg || pkg == "com.android.systemui"
    }

    private fun launchLockOverlay(
        blockedPkg: String?,
        appName: String,
        reason: String,
        isDeviceWideLock: Boolean
    ) {
        val intent = Intent(this, LockOverlayActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(LockOverlayActivity.EXTRA_PACKAGE_NAME, blockedPkg)
            putExtra(LockOverlayActivity.EXTRA_APP_NAME, appName)
            putExtra(LockOverlayActivity.EXTRA_REASON, reason)
            putExtra(LockOverlayActivity.EXTRA_DEVICE_WIDE_LOCK, isDeviceWideLock)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to launch LockOverlayActivity: ${e.message}")
        }
    }

    private fun OfflinePolicySnapshot.toCachedPolicy(): CachedPolicy {
        return CachedPolicy(
            version = version,
            checksumSha256 = checksumSha256(),
            dailyTotalLimitMinutes = dailyTotalLimitMinutes,
            categoryLimits = categoryLimits,
            appRules = appRules.map {
                AppRuleItem(
                    packageName = it.packageName,
                    appName = it.appName,
                    category = it.category,
                    limitMinutes = it.dailyLimitMinutes,
                    isBlocked = it.blocked,
                    isMandatory = it.mandatory
                )
            },
            bedtimeWeekdayStart = bedtimeWeekdayStart,
            bedtimeWeekdayEnd = bedtimeWeekdayEnd,
            bedtimeWeekendStart = bedtimeWeekendStart,
            bedtimeWeekendEnd = bedtimeWeekendEnd,
            bedtimeEnabled = bedtimeEnabled,
            scheduleWindows = scheduleWindows,
            instantLockActive = instantLockActive,
            instantLockReason = instantLockReason,
            syncedAtEpochMillis = issuedAtMillis
        )
    }

    private fun stopMonitoring() {
        monitorJob?.cancel()
        cloudSyncJob?.cancel()
        networkMonitor.stop()
        syncServer.stop()
        stateStore.updateMonitorRunning(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        cloudSyncJob?.cancel()
        networkMonitor.stop()
        syncServer.stop()
        stateStore.updateMonitorRunning(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "FamilyGuard Protection Service",
                NotificationManager.IMPORTANCE_LOW
            )
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("FamilyGuard™ Child Protection Active")
            .setContentText("v3.0 Auto-Reconnect Cloud + Encrypted LAN monitoring active")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }
}
