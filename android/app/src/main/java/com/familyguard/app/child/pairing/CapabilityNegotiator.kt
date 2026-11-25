package com.familyguard.app.child.pairing

import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.net.VpnService
import android.os.Build
import android.os.Process
import com.familyguard.core.model.DeviceCapabilityProfile

/**
 * CapabilityNegotiator — Probes actual Android OS environment facts.
 * Conforms to Refined Build Plan Section 1.2:
 * "The child agent must report a capability profile rather than a user-selected label...
 * The backend must not infer device-owner privileges merely because the user selected managed mode."
 */
class CapabilityNegotiator(private val context: Context) {

    fun probeDeviceCapabilities(agentVersion: String = "3.0.0-p0"): DeviceCapabilityProfile {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        val adminComponent = ComponentName(context, "com.familyguard.app.child.receiver.FamilyGuardAdminReceiver")

        val isDeviceOwner = dpm?.isDeviceOwnerApp(context.packageName) ?: false
        val isProfileOwner = dpm?.isProfileOwnerApp(context.packageName) ?: false

        val provisioningMode = when {
            isDeviceOwner -> "DEVICE_OWNER"
            isProfileOwner -> "PROFILE_OWNER"
            else -> "STANDARD_COMPANION"
        }

        // Check Usage Access permission via AppOpsManager
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && appOps != null) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            appOps?.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            ) ?: AppOpsManager.MODE_DEFAULT
        }
        val usageAccessGranted = mode == AppOpsManager.MODE_ALLOWED

        // Check VPN preparation state
        val vpnIntent = VpnService.prepare(context)
        val vpnPrepared = (vpnIntent == null)

        // Determine inventory method based on Android API level and DPC privileges
        val inventoryMethod = when {
            isDeviceOwner -> "DPC_PACKAGE_MANAGER"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> "USAGE_STATS_QUERY"
            else -> "QUERY_ALL_PACKAGES"
        }

        return DeviceCapabilityProfile(
            provisioningMode = provisioningMode,
            isDeviceOwner = isDeviceOwner,
            isProfileOwner = isProfileOwner,
            androidVersion = "Android ${Build.VERSION.RELEASE}",
            sdkInt = Build.VERSION.SDK_INT,
            hardwareModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            manufacturer = Build.MANUFACTURER,
            appInventoryMethod = inventoryMethod,
            usageAccessGranted = usageAccessGranted,
            vpnPrepared = vpnPrepared,
            canBlockUninstall = isDeviceOwner,
            canSetApplicationRestrictions = isDeviceOwner || isProfileOwner,
            canSetUserRestrictions = isDeviceOwner,
            canControlAlwaysOnVpn = isDeviceOwner,
            agentVersion = agentVersion,
            policySchemaVersion = "3.0"
        )
    }
}
