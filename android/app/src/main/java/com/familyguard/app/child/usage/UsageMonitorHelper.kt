package com.familyguard.app.child.usage

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.familyguard.core.offline.OfflineAppUsageStat
import com.familyguard.core.offline.OfflineInstalledApp
import java.util.Calendar

data class UsageSnapshot(
    val todayTotalMinutes: Int,
    val appUsageMinutes: Map<String, Int>,
    val topApps: List<OfflineAppUsageStat>
)

class UsageMonitorHelper(private val context: Context) {

    private val usageStatsManager =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    fun hasUsageStatsPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(context)

    fun hasVpnPermission(): Boolean = VpnService.prepare(context) == null

    fun isBatteryOptimizationIgnored(): Boolean {
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
            pm.isIgnoringBatteryOptimizations(context.packageName)
        } catch (_: Throwable) {
            false
        }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun buildUsageAccessSettingsIntent(): Intent {
        return Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
    }

    fun buildOverlaySettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
    }

    @SuppressLint("BatteryLife")
    fun buildBatteryOptimizationIntent(): Intent {
        return try {
            Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            ).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
        } catch (_: Throwable) {
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
        }
    }

    fun getBatteryPercent(): Int {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) (level * 100) / scale else 100
    }

    fun getForegroundPackageName(): String? {
        if (!hasUsageStatsPermission() || usageStatsManager == null) return null
        val end = System.currentTimeMillis()
        val start = end - 30_000L
        val events = usageStatsManager.queryEvents(start, end) ?: return null
        val event = UsageEvents.Event()
        var lastPkg: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            @Suppress("DEPRECATION")
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            ) {
                lastPkg = event.packageName
            }
        }
        return lastPkg
    }

    fun queryTodayUsage(): UsageSnapshot {
        if (!hasUsageStatsPermission() || usageStatsManager == null) {
            return UsageSnapshot(0, emptyMap(), emptyList())
        }

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startOfDay = cal.timeInMillis
        val now = System.currentTimeMillis()

        val aggregated = usageStatsManager.queryAndAggregateUsageStats(startOfDay, now)
        if (aggregated.isNullOrEmpty()) {
            return UsageSnapshot(0, emptyMap(), emptyList())
        }

        val minutesByPkg = mutableMapOf<String, Int>()
        val items = mutableListOf<OfflineAppUsageStat>()
        var totalMillis = 0L

        for ((pkg, stats) in aggregated) {
            if (pkg == context.packageName || pkg.startsWith("com.android.systemui")) continue
            val fgMillis = stats.totalTimeInForeground
            if (fgMillis <= 0L) continue
            totalMillis += fgMillis
            val mins = (fgMillis / 60_000L).toInt().coerceAtLeast(if (fgMillis >= 30_000L) 1 else 0)
            minutesByPkg[pkg] = mins
            if (mins > 0) {
                items.add(
                    OfflineAppUsageStat(
                        packageName = pkg,
                        appName = resolveAppLabel(pkg),
                        usedMinutesToday = mins,
                        category = inferAppCategory(pkg)
                    )
                )
            }
        }

        val sorted = items.sortedByDescending { it.usedMinutesToday }.take(12)
        val totalMinutes = (totalMillis / 60_000L).toInt()
        return UsageSnapshot(totalMinutes, minutesByPkg, sorted)
    }

    /**
     * Queries all launchable user-facing apps installed on the Child phone so the Parent
     * can pick real apps instead of typing package names manually.
     */
    fun queryInstalledLaunchableApps(usageByPkg: Map<String, Int>): List<OfflineInstalledApp> {
        return try {
            val pm = context.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolved = pm.queryIntentActivities(launcherIntent, 0)
            val seen = LinkedHashMap<String, OfflineInstalledApp>()
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg == context.packageName || pkg.startsWith("com.android.settings")) continue
                if (seen.containsKey(pkg)) continue
                val label = try {
                    info.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrBlank() } ?: resolveAppLabel(pkg)
                } catch (_: Throwable) {
                    resolveAppLabel(pkg)
                }
                seen[pkg] = OfflineInstalledApp(
                    packageName = pkg,
                    appName = label.take(64),
                    category = inferAppCategory(pkg),
                    usedMinutesToday = usageByPkg[pkg] ?: 0
                )
            }
            seen.values
                .sortedWith(compareByDescending<OfflineInstalledApp> { it.usedMinutesToday }.thenBy { it.appName.lowercase() })
                .take(80)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun inferAppCategory(packageName: String): String {
        val lower = packageName.lowercase()
        when {
            lower.contains("roblox") || lower.contains("minecraft") || lower.contains("supercell") ||
                lower.contains("pubg") || lower.contains("bgmi") || lower.contains("freefire") ||
                lower.contains("game") || lower.contains("candycrush") || lower.contains("ludo") -> return "GAMES"

            lower.contains("instagram") || lower.contains("snapchat") || lower.contains("whatsapp") ||
                lower.contains("facebook") || lower.contains("twitter") || lower.contains("discord") ||
                lower.contains("telegram") || lower.contains("musically") || lower.contains("tiktok") ||
                lower.contains("reddit") -> return "SOCIAL"

            lower.contains("youtube") || lower.contains("netflix") || lower.contains("hotstar") ||
                lower.contains("primevideo") || lower.contains("spotify") || lower.contains("jio") ||
                lower.contains("twitch") || lower.contains("mxplayer") -> return "ENTERTAINMENT"

            lower.contains("duolingo") || lower.contains("khanacademy") || lower.contains("byjus") ||
                lower.contains("unacademy") || lower.contains("classroom") || lower.contains("wikipedia") ||
                lower.contains("coursera") || lower.contains("vedantu") -> return "EDUCATION"
        }

        return try {
            val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                when (appInfo.category) {
                    ApplicationInfo.CATEGORY_GAME -> "GAMES"
                    ApplicationInfo.CATEGORY_SOCIAL -> "SOCIAL"
                    ApplicationInfo.CATEGORY_VIDEO, ApplicationInfo.CATEGORY_AUDIO -> "ENTERTAINMENT"
                    ApplicationInfo.CATEGORY_PRODUCTIVITY -> "EDUCATION"
                    else -> "GENERAL"
                }
            } else {
                "GENERAL"
            }
        } catch (_: Throwable) {
            "GENERAL"
        }
    }

    fun resolveAppLabel(packageName: String): String {
        return try {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(appInfo).toString()
        } catch (_: Exception) {
            packageName.substringAfterLast('.')
        }
    }
}
