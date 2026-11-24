package com.familyguard.child.service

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
import com.familyguard.child.MainActivity
import com.familyguard.child.filtering.VpnFilterService
import com.familyguard.child.offline.ChildOfflineStateStore
import com.familyguard.child.offline.OfflinePeerSyncServer
import com.familyguard.child.pairing.CapabilityNegotiator
import com.familyguard.child.pairing.toVerifiedProfile
import com.familyguard.child.policy.AppRuleItem
import com.familyguard.child.policy.CachedPolicy
import com.familyguard.child.policy.DeviceOwnerHelper
import com.familyguard.child.policy.EnforcementAction
import com.familyguard.child.policy.PolicyEnforcer
import com.familyguard.child.receiver.FamilyGuardAdminReceiver
import com.familyguard.child.ui.LockOverlayActivity
import com.familyguard.child.usage.UsageMonitorHelper
import com.familyguard.core.offline.CloudSyncClient
import com.familyguard.core.offline.OfflineChildTelemetry
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflinePolicySnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persistent foreground monitoring service on the Child device (v2.1 Secure Hybrid):
 * 1. Hosts AES-256-GCM encrypted OfflinePeerSyncServer on port 8765 with replay protection.
 * 2. Syncs every 25s over HTTPS Firestore REST using Child's isolated deviceAuthUid + auto-refresh token.
 * 3. Detects Private DNS bypass risk, VPN stop, Usage/Overlay revocation, and clock tampering.
 * 4. Truthfully applies Managed Device Owner suspension when active or Standard Companion Lock Overlay.
 * 5. Flushes persisted offline outbound audit/request queues and idempotent telemetry snapshots.
 */
class GuardianMonitorService : Service() {

    companion object {
        private const val TAG = "GuardianMonitorService"
        private const val CHANNEL_ID = "familyguard_monitor_channel"
        private const val NOTIFICATION_ID = 2001
        const val ACTION_START_MONITOR = "com.familyguard.child.START_MONITOR"
        const val ACTION_STOP_MONITOR = "com.familyguard.child.STOP_MONITOR"
    }

    private lateinit var stateStore: ChildOfflineStateStore
    private lateinit var usageHelper: UsageMonitorHelper
    private lateinit var syncServer: OfflinePeerSyncServer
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
    private val syncedRequestIds = mutableSetOf<String>()

    override fun onCreate() {
        super.onCreate()
        stateStore = ChildOfflineStateStore.getInstance(this)
        usageHelper = UsageMonitorHelper(this)
        syncServer = OfflinePeerSyncServer(this, stateStore) { newPolicy ->
            enforceReceivedPolicy(newPolicy)
        }
        createNotificationChannel()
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
        if (intent?.action == ACTION_STOP_MONITOR) {
            stopMonitoring()
            return START_NOT_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification())
        stateStore.updateMonitorRunning(true)
        syncServer.start()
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
                    performCloudSyncTick()
                } catch (e: Throwable) {
                    Log.w(TAG, "Cloud sync tick error: ${e.message}")
                }
                delay(25_000L)
            }
        }
    }

    private suspend fun performCloudSyncTick() {
        val current = stateStore.state.value
        val session = current.cloudSession ?: return
        val paired = current.pairedIdentity ?: return

        // 1. Pull latest signed policy using isolated Child deviceAuthUid + auto-refresh token
        val policyRes = CloudSyncClient.fetchChildPolicyForDevice(session)
        if (!policyRes.refreshedToken.isNullOrBlank()) {
            stateStore.updateChildCloudTokens(
                policyRes.refreshedToken,
                policyRes.refreshedRefreshToken,
                policyRes.refreshedExpiresAtMs
            )
        }
        val fetchedPolicy = policyRes.policy
        if (policyRes.success && fetchedPolicy != null) {
            val applied = stateStore.applyPolicy(fetchedPolicy, "Cloud Auto-Sync")
            if (applied) {
                enforceReceivedPolicy(fetchedPolicy)
            }
        }

        // Refresh session handle in case token was renewed above
        val activeSession = stateStore.state.value.cloudSession ?: return
        val latestState = stateStore.state.value
        val privateDns = DeviceOwnerHelper.detectPrivateDnsState(this)
        val charging = DeviceOwnerHelper.isBatteryCharging(this)
        val provMode = DeviceOwnerHelper.provisioningMode(this)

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
            timestampMillis = System.currentTimeMillis()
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
            stateStore.unpair("Device binding revoked remotely by Guardian")
            return
        }
        if (pushRes.success) {
            stateStore.updateSyncStatusMessage(
                "Cloud Sync OK · Received v${latestState.receivedPolicyVersion} / Enforced v${latestState.enforcedPolicyVersion}"
            )
        }

        // 3. Emit idempotent deduplicated telemetry event every 10 minutes
        val nowMs = System.currentTimeMillis()
        val bucket = nowMs / 600_000L
        if (bucket != lastTelemetryEventBucket) {
            val dateKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))
            val eventId = OfflineCryptoHelper.deterministicTelemetryEventId(activeSession.deviceId, dateKey, bucket)
            val evtRes = CloudSyncClient.pushTelemetryEvent(activeSession, eventId, dateKey, telemetry)
            if (evtRes.success) {
                lastTelemetryEventBucket = bucket
            }
        }

        // 4. Flush pending extra-time requests
        for (req in latestState.extraTimeRequests.filter { it.status == "PENDING" }) {
            if (!syncedRequestIds.contains(req.requestId)) {
                val res = CloudSyncClient.pushChildExtraTimeRequest(activeSession, req, paired.childName)
                if (res.success) {
                    syncedRequestIds.add(req.requestId)
                }
            }
        }

        // 5. Flush persisted offline outbound tamper/audit alerts queue
        for (alert in stateStore.getPendingOutboundAlerts()) {
            val res = CloudSyncClient.pushChildAuditEntry(activeSession, alert)
            if (res.success) {
                stateStore.markOutboundAlertSynced(alert.id)
            }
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

        // Detect permission revocation, VPN drop, and Private DNS bypass risks while paired
        if (stateStore.state.value.pairedIdentity != null) {
            if (prevUsageGranted == true && !usageGranted) {
                stateStore.recordTamperAlert(
                    action = "USAGE_ACCESS_REVOKED",
                    details = "Usage Access permission was revoked on ${Build.MODEL}.",
                    severity = "CRITICAL"
                )
            }
            if (prevOverlayGranted == true && !overlayGranted) {
                stateStore.recordTamperAlert(
                    action = "OVERLAY_PERMISSION_REVOKED",
                    details = "Display Over Other Apps permission was revoked on ${Build.MODEL}.",
                    severity = "CRITICAL"
                )
            }
            if (prevVpnRunning == true && !currentVpnRunning && stateStore.state.value.policy.vpnFilterEnabled) {
                stateStore.recordTamperAlert(
                    action = "VPN_FILTER_STOPPED",
                    details = "Local VPN Web Shield stopped unexpectedly on ${Build.MODEL}.",
                    severity = "CRITICAL"
                )
            }
            if (privateDns.active && prevPrivateDnsActive != true) {
                val hostDesc = if (privateDns.serverName.isNotBlank()) " (${privateDns.serverName})" else ""
                stateStore.recordTamperAlert(
                    action = "PRIVATE_DNS_BYPASS_RISK",
                    details = "Android Private DNS$hostDesc is enabled on ${Build.MODEL}, which can bypass local UDP 53 DNS filtering.",
                    severity = "WARNING"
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

        // Confirm enforcedPolicyVersion once active monitor cycle evaluates received policy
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
            instantLockActive = instantLockActive,
            instantLockReason = instantLockReason,
            syncedAtEpochMillis = issuedAtMillis
        )
    }

    private fun stopMonitoring() {
        monitorJob?.cancel()
        cloudSyncJob?.cancel()
        syncServer.stop()
        stateStore.updateMonitorRunning(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        cloudSyncJob?.cancel()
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
            .setContentTitle("FamilyGuard Child Protection Active")
            .setContentText("v2.1 Secure Hybrid Cloud + Encrypted LAN monitoring active")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }
}
