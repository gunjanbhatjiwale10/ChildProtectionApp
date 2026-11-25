package com.familyguard.app.child.policy

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.familyguard.app.child.pairing.ProvisioningMode
import com.familyguard.app.child.pairing.VerifiedCapabilityProfile
import com.familyguard.core.offline.OfflineScheduleWindow
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Data representation of local cached policy matching PostgreSQL schema policy_versions.
 */
data class CachedPolicy(
    val version: Int,
    val checksumSha256: String,
    val dailyTotalLimitMinutes: Int,
    val categoryLimits: Map<String, Int>,
    val appRules: List<AppRuleItem>,
    val bedtimeWeekdayStart: String,
    val bedtimeWeekdayEnd: String,
    val bedtimeWeekendStart: String,
    val bedtimeWeekendEnd: String,
    val bedtimeEnabled: Boolean,
    val scheduleWindows: List<OfflineScheduleWindow> = emptyList(),
    val instantLockActive: Boolean,
    val instantLockReason: String?,
    val syncedAtEpochMillis: Long
)

data class AppRuleItem(
    val packageName: String,
    val appName: String,
    val category: String,
    val limitMinutes: Int?,
    val isBlocked: Boolean,
    val isMandatory: Boolean
)

sealed class EnforcementAction {
    /** Native enterprise OS suspension (Device Owner mode only) */
    data class SuspendPackagesViaDpm(val packages: List<String>) : EnforcementAction()

    /** Reactive overlay intent for standard companion mode (Requires SYSTEM_ALERT_WINDOW) */
    data class ShowLockOverlay(val packageName: String, val reason: String) : EnforcementAction()

    /** Full device screen lockout (Bedtime or Guardian Instant Lock) */
    data class DeviceLockout(val reason: String, val canMakeEmergencyCalls: Boolean = true) : EnforcementAction()

    /** Normal operation permitted */
    object Allow : EnforcementAction()
}

/**
 * Android Child Policy Enforcer:
 * Strictly segregates Device Owner (managed) and Standard Companion (best-effort) mechanisms.
 * Evaluates active bedtime schedules, instant locks, and quota countdowns.
 */
class PolicyEnforcer(
    private val context: Context,
    private val capabilityProfile: VerifiedCapabilityProfile,
    private val adminComponent: ComponentName? = null
) {
    private val dpm: DevicePolicyManager? =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager

    /**
     * Verifies cryptographic integrity of the synced policy payload against SHA-256 checksum.
     */
    fun verifyChecksum(jsonPayload: String, expectedChecksum: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(jsonPayload.toByteArray(Charsets.UTF_8))
        val computedHex = hashBytes.joinToString("") { "%02x".format(it) }
        return computedHex.equals(expectedChecksum, ignoreCase = true)
    }

    /**
     * Determines whether the device is currently within the configured Bedtime / Curfew window.
     */
    fun isBedtimeActive(policy: CachedPolicy, now: LocalDateTime = LocalDateTime.now()): Boolean {
        if (!policy.bedtimeEnabled) return false

        val day = now.dayOfWeek
        val isWeekend = (day == DayOfWeek.FRIDAY || day == DayOfWeek.SATURDAY)

        val startTimeStr = if (isWeekend) policy.bedtimeWeekendStart else policy.bedtimeWeekdayStart
        val endTimeStr = if (isWeekend) policy.bedtimeWeekendEnd else policy.bedtimeWeekdayEnd

        val startTime = LocalTime.parse(startTimeStr, DateTimeFormatter.ofPattern("HH:mm"))
        val endTime = LocalTime.parse(endTimeStr, DateTimeFormatter.ofPattern("HH:mm"))
        val currentTime = now.toLocalTime()

        return if (startTime.isAfter(endTime)) {
            // Window spans overnight (e.g., 21:00 -> 07:00)
            currentTime.isAfter(startTime) || currentTime.isBefore(endTime)
        } else {
            currentTime.isAfter(startTime) && currentTime.isBefore(endTime)
        }
    }

    /**
     * Evaluates enforcement action required for an application package.
     *
     * @param packageName Package being launched or foregrounded
     * @param usedMinutesToday Aggregated usage for this app today (via UsageStatsManager)
     * @param policy Active cached policy
     */
    fun evaluatePackage(
        packageName: String,
        usedMinutesToday: Int,
        policy: CachedPolicy,
        now: LocalDateTime = LocalDateTime.now(),
        appCategory: String = "GENERAL",
        categoryUsedMinutes: Int = 0
    ): EnforcementAction {
        // 1. Instant Lock Override (P08)
        if (policy.instantLockActive) {
            return EnforcementAction.DeviceLockout(
                reason = policy.instantLockReason ?: "Locked remotely by parent",
                canMakeEmergencyCalls = true
            )
        }

        // 2. Bedtime / Curfew Window (P20)
        if (isBedtimeActive(policy, now)) {
            return EnforcementAction.DeviceLockout(
                reason = "Bedtime schedule active. Device is locked for rest.",
                canMakeEmergencyCalls = true
            )
        }

        // Resolve app rule and effective category once for schedule + quota evaluation
        val rule = policy.appRules.find { it.packageName == packageName }
        val effectiveCategory = rule?.category?.takeIf { it.isNotBlank() && it != "APP" } ?: appCategory

        // 2.5. FR-022 Recurring Focus / School / Homework Schedule Windows (strictest window wins)
        val activeWindow = findActiveScheduleWindow(policy, now)
        if (activeWindow != null) {
            when (activeWindow.mode) {
                OfflineScheduleWindow.MODE_BLOCK_ALL -> {
                    return EnforcementAction.DeviceLockout(
                        reason = "Focus schedule active: ${activeWindow.label} (${activeWindow.startTime}–${activeWindow.endTime})",
                        canMakeEmergencyCalls = true
                    )
                }
                OfflineScheduleWindow.MODE_ALLOW_EDUCATION_ONLY -> {
                    if (!effectiveCategory.equals("EDUCATION", ignoreCase = true)) {
                        return enforceBlock(
                            packageName,
                            "Study schedule (${activeWindow.label}): Education apps only until ${activeWindow.endTime}"
                        )
                    }
                }
                OfflineScheduleWindow.MODE_BLOCK_GAMES_SOCIAL -> {
                    if (effectiveCategory.uppercase() in setOf("GAMES", "SOCIAL", "ENTERTAINMENT")) {
                        return enforceBlock(
                            packageName,
                            "Focus schedule (${activeWindow.label}): $effectiveCategory blocked until ${activeWindow.endTime}"
                        )
                    }
                }
            }
        }

        // 3. App-Specific Rules
        // Mandatory safety blocks (Casino, Adult, or guardian permanently blocked)
        if (rule != null && rule.isBlocked) {
            return enforceBlock(packageName, "App is blocked by parental policy")
        }

        // App-specific quota exceeded
        if (rule?.limitMinutes != null && usedMinutesToday >= rule.limitMinutes) {
            return enforceBlock(packageName, "Daily time limit reached (${rule.limitMinutes} min)")
        }

        // 4. Category Daily Limit Enforcement (GAMES, SOCIAL, ENTERTAINMENT, EDUCATION)
        val categoryCap = policy.categoryLimits[effectiveCategory]
        if (categoryCap != null && (categoryCap == 0 || categoryUsedMinutes >= categoryCap)) {
            val msg = if (categoryCap == 0) {
                "$effectiveCategory apps are blocked by category limit"
            } else {
                "$effectiveCategory daily category limit reached ($categoryCap min)"
            }
            return enforceBlock(packageName, msg)
        }

        return EnforcementAction.Allow
    }

    /**
     * FR-022: Returns the strictest active schedule window at [now], if any.
     * Precedence on overlap: BLOCK_ALL > ALLOW_EDUCATION_ONLY > BLOCK_GAMES_SOCIAL.
     */
    fun findActiveScheduleWindow(
        policy: CachedPolicy,
        now: LocalDateTime = LocalDateTime.now()
    ): OfflineScheduleWindow? {
        if (policy.scheduleWindows.isEmpty()) return null
        val isoDay = now.dayOfWeek.value // 1=Mon .. 7=Sun
        val minutesOfDay = now.hour * 60 + now.minute
        val matching = policy.scheduleWindows.filter { it.isActiveAt(isoDay, minutesOfDay) }
        if (matching.isEmpty()) return null
        return matching.minByOrNull { w ->
            when (w.mode) {
                OfflineScheduleWindow.MODE_BLOCK_ALL -> 0
                OfflineScheduleWindow.MODE_ALLOW_EDUCATION_ONLY -> 1
                else -> 2
            }
        }
    }

    /**
     * Applies dual-mode enforcement:
     * - In DEVICE_OWNER mode: executes native OS package suspension.
     * - In STANDARD_COMPANION mode: renders reactive overlay if SYSTEM_ALERT_WINDOW is granted.
     */
    private fun enforceBlock(packageName: String, reason: String): EnforcementAction {
        return if (capabilityProfile.provisioningMode == ProvisioningMode.DEVICE_OWNER) {
            if (dpm != null && adminComponent != null) {
                try {
                    // Real enterprise API: disables launcher icon and prevents process start
                    dpm.setPackagesSuspended(adminComponent, arrayOf(packageName), true)
                    EnforcementAction.SuspendPackagesViaDpm(listOf(packageName))
                } catch (e: SecurityException) {
                    // Fall back to overlay if DPM privilege unexpectedly degraded
                    EnforcementAction.ShowLockOverlay(packageName, reason)
                }
            } else {
                EnforcementAction.ShowLockOverlay(packageName, reason)
            }
        } else {
            // Standard companion: Android does NOT permit apps to stop other apps from launching.
            // Honesty guarantee: We return reactive overlay action only.
            EnforcementAction.ShowLockOverlay(packageName, reason)
        }
    }
}
