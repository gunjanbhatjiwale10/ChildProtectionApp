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
import com.familyguard.child.policy.EnforcementAction
import com.familyguard.child.policy.PolicyEnforcer
import com.familyguard.child.receiver.FamilyGuardAdminReceiver
import com.familyguard.child.ui.LockOverlayActivity
import com.familyguard.child.usage.UsageMonitorHelper
import com.familyguard.core.offline.CloudSyncClient
import com.familyguard.core.offline.OfflineChildTelemetry
import com.familyguard.core.offline.OfflinePolicySnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Persistent foreground monitoring service on the Child device (v2.0 Hybrid Cloud + LAN):
 * 1. Hosts OfflinePeerSyncServer for direct LAN policy updates from Parent phone.
 * 2. Runs automatic 25-second Cloud Firestore sync when a CloudSyncSession is linked.
 * 3. Polls foreground apps every 2s and enforces Instant Lock, Bedtime, App Rules, and Category Limits.
 * 4. Scans real installed launchable apps and emits tamper alerts if OS permissions are revoked.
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
    private var prevUsageGranted: Boolean? = null
    private var prevOverlayGranted: Boolean? = null
    private val syncedAlertIds = mutableSetOf<String>()
    private val syncedRequestIds = mutableSetOf<String>()

    override fun onCreate() {
        super.onCreate()
        stateStore = ChildOfflineStateStore.getInstance(this)
        usageHelper = UsageMonitorHelper(this)
        syncServer = OfflinePeerSyncServer(this, stateStore) { newPolicy ->
            applyVpnStateForPolicy(newPolicy)
        }
        createNotificationChannel()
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

        // 1. Pull latest policy from Firestore
        val policyRes = CloudSyncClient.fetchChildPolicy(session)
        val fetchedPolicy = policyRes.policy
        if (policyRes.success && fetchedPolicy != null) {
            val applied = stateStore.applyPolicy(fetchedPolicy, "Cloud Auto-Sync")
            if (applied) {
                applyVpnStateForPolicy(fetchedPolicy)
            }
        }

        // 2. Push telemetry + installed apps snapshot to Firestore
        val cap = CapabilityNegotiator(this).probeDeviceCapabilities()
        val latestState = stateStore.state.value
        val telemetry = OfflineChildTelemetry(
            deviceId = paired.deviceId,
            deviceName = Build.MODEL,
            childName = paired.childName,
            provisioningMode = cap.provisioningMode,
            appliedPolicyVersion = latestState.policy.version,
            usageAccessGranted = latestState.usageStatsGranted,
            overlayGranted = latestState.overlayGranted,
            vpnPrepared = latestState.vpnPrepared,
            vpnRunning = latestState.vpnRunning,
            batteryUnoptimized = latestState.batteryUnoptimized,
            batteryPercent = latestState.batteryPercent,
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
        val pushRes = CloudSyncClient.pushChildTelemetry(session, telemetry)
        if (pushRes.success) {
            stateStore.updateSyncStatusMessage("Hybrid Cloud Sync active (Policy v${latestState.policy.version})")
        }

        // 3. Push any new pending extra-time requests
        for (req in latestState.extraTimeRequests.filter { it.status == "PENDING" }) {
            if (syncedRequestIds.add(req.requestId)) {
                CloudSyncClient.pushExtraTimeRequest(session, req, paired.childName)
            }
        }

        // 4. Push any new tamper alerts to immutable Audit Log
        for (alert in latestState.tamperAlerts) {
            if (syncedAlertIds.add(alert.id)) {
                CloudSyncClient.pushAuditEntry(session, alert)
            }
        }
    }

    private fun evaluateCycle() {
        val usageGranted = usageHelper.hasUsageStatsPermission()
        val overlayGranted = usageHelper.hasOverlayPermission()
        val vpnPrepared = usageHelper.hasVpnPermission()
        val batteryUnoptimized = usageHelper.isBatteryOptimizationIgnored()
        val battery = usageHelper.getBatteryPercent()
        val snapshot = usageHelper.queryTodayUsage()

        val now = System.currentTimeMillis()
        val shouldScanInstalled = (now - lastAppInventoryScanMillis) > 60_000L || stateStore.state.value.installedApps.isEmpty()
        val installedApps = if (shouldScanInstalled) {
            lastAppInventoryScanMillis = now
            usageHelper.queryInstalledLaunchableApps(snapshot.appUsageMinutes)
        } else {
            null
        }

        // Detect permission revocation tampering while paired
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
        }
        prevUsageGranted = usageGranted
        prevOverlayGranted = overlayGranted

        stateStore.updateUsageAndPermissions(
            usageStatsGranted = usageGranted,
            overlayGranted = overlayGranted,
            vpnPrepared = vpnPrepared,
            vpnRunning = stateStore.state.value.vpnRunning,
            monitorRunning = true,
            batteryUnoptimized = batteryUnoptimized,
            batteryPercent = battery,
            todayTotalUsedMinutes = snapshot.todayTotalMinutes,
            topAppsUsage = snapshot.topApps,
            installedApps = installedApps
        )

        val currentState = stateStore.state.value
        val policy = currentState.policy
        if (currentState.pairedIdentity == null) return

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

        // Compute category usage totals for category daily quota enforcement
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
            .setContentText("Hybrid Cloud + LAN monitoring active")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }
}
