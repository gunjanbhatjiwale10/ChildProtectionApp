package com.familyguard.app.child.policy

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.Build

data class PrivateDnsStatus(
    val active: Boolean,
    val serverName: String
)

/**
 * Truthful Managed Device Owner & Bypass-Risk Detection Helper.
 * Never falsely claims Device Owner enforcement; checks live DevicePolicyManager state
 * and detects Android Private DNS (DoT) that could bypass local UDP 53 VPN DNS filtering.
 */
object DeviceOwnerHelper {

    fun isDeviceOwner(context: Context): Boolean {
        return try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return false
            dpm.isDeviceOwnerApp(context.packageName)
        } catch (_: Throwable) {
            false
        }
    }

    fun provisioningMode(context: Context): String {
        return if (isDeviceOwner(context)) "MANAGED_DEVICE_OWNER" else "STANDARD_COMPANION"
    }

    /**
     * Suspends blocked packages and unsuspends allowed packages ONLY when genuinely Device Owner.
     */
    fun applyManagedSuspension(
        context: Context,
        adminComponent: ComponentName,
        blockedPackages: List<String>,
        unblockedPackages: List<String> = emptyList()
    ): Boolean {
        if (!isDeviceOwner(context)) return false
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return false
        return try {
            val safeBlocked = blockedPackages
                .filter { it.isNotBlank() && it != context.packageName && !it.startsWith("com.android.phone") }
                .distinct()
            if (safeBlocked.isNotEmpty()) {
                dpm.setPackagesSuspended(adminComponent, safeBlocked.toTypedArray(), true)
            }
            val safeUnblocked = unblockedPackages
                .filter { it.isNotBlank() && it != context.packageName }
                .distinct()
            if (safeUnblocked.isNotEmpty()) {
                dpm.setPackagesSuspended(adminComponent, safeUnblocked.toTypedArray(), false)
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun applyUninstallProtection(
        context: Context,
        adminComponent: ComponentName,
        blocked: Boolean
    ): Boolean {
        if (!isDeviceOwner(context)) return false
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return false
        return try {
            dpm.setUninstallBlocked(adminComponent, context.packageName, blocked)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Detects Android Private DNS (DNS-over-TLS) on the active network (Android 9+ / API 28+).
     * Private DNS bypasses local UDP port 53 VPN DNS filtering, so Guardians are alerted immediately.
     */
    fun detectPrivateDnsState(context: Context): PrivateDnsStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return PrivateDnsStatus(active = false, serverName = "")
        }
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return PrivateDnsStatus(false, "")
            val network = cm.activeNetwork ?: return PrivateDnsStatus(false, "")
            val props = cm.getLinkProperties(network) ?: return PrivateDnsStatus(false, "")
            val active = props.isPrivateDnsActive
            val server = props.privateDnsServerName ?: ""
            PrivateDnsStatus(active = active, serverName = server)
        } catch (_: Throwable) {
            PrivateDnsStatus(false, "")
        }
    }

    fun isBatteryCharging(context: Context): Boolean {
        return try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        } catch (_: Throwable) {
            false
        }
    }
}
