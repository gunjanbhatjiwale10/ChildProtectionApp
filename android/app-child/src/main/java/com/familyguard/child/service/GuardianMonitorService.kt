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
import com.familyguard.core.offline.OfflinePolicySnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Persistent foreground monitoring service on the Child device:
 * 1. Hosts OfflinePeerSyncServer for direct LAN policy updates from Parent phone.
 * 2. Polls foreground apps via UsageStatsManager every 2 seconds.
 * 3. Evaluates PolicyEnforcer (Instant Lock, Bedtime, App Quotas minus bonus grants).
 * 4. Launches LockOverlayActivity when a rule or instant lock triggers.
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
    private val serviceScope = CoroutineScope(Dispatchers.Default)

    private var lastLockLaunchMillis = 0L

    override fun onCreate() {
        super.onCreate()
        stateStore = ChildOfflineStateStore.getInstance(this)
        usageHelper = UsageMonitorHelper(this)
        syncServer = OfflinePeerSyncServer(this, stateStore) { newPolicy ->
            // Refresh VPN filter service whenever parent pushes updated rules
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
        createNotificationChannel()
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

    private fun evaluateCycle() {
        val usageGranted = usageHelper.hasUsageStatsPermission()
        val overlayGranted = usageHelper.hasOverlayPermission()
        val vpnPrepared = usageHelper.hasVpnPermission()
        val battery = usageHelper.getBatteryPercent()
        val snapshot = usageHelper.queryTodayUsage()

        stateStore.updateUsageAndPermissions(
            usageStatsGranted = usageGranted,
            overlayGranted = overlayGranted,
            vpnPrepared = vpnPrepared,
            vpnRunning = stateStore.state.value.vpnRunning,
            monitorRunning = true,
            batteryPercent = battery,
            todayTotalUsedMinutes = snapshot.todayTotalMinutes,
            topAppsUsage = snapshot.topApps
        )

        val currentState = stateStore.state.value
        val policy = currentState.policy
        if (currentState.pairedIdentity == null) return

        val foregroundPkg = usageHelper.getForegroundPackageName() ?: ""
        // Never lock out our own UI or emergency dialer / system installer settings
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

        // Check overall device daily limit as well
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
            enforcer.evaluatePackage(foregroundPkg, effectiveUsed, cached)
        } else if (policy.instantLockActive) {
            EnforcementAction.DeviceLockout(
                reason = policy.instantLockReason ?: "Locked remotely by parent",
                canMakeEmergencyCalls = true
            )
        } else {
            EnforcementAction.Allow
        }

        val now = System.currentTimeMillis()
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
            categoryLimits = emptyMap(),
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
        syncServer.stop()
        stateStore.updateMonitorRunning(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        monitorJob?.cancel()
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
            .setContentText("Monitoring usage & waiting for parent updates")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }
}
