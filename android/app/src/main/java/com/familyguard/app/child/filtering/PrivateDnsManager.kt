package com.familyguard.app.child.filtering

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log

/**
 * PrivateDnsManager
 * 
 * Manages Android 9+ (API 28+) Private DNS (DNS-over-TLS) configuration.
 * 
 * ENFORCEMENT PATHS:
 * 1. DEVICE_OWNER MODE (Enterprise Admin):
 *    - Uses `DevicePolicyManager.setGlobalPrivateDnsModeSpecifiedHost()` (API 29+)
 *    - Seamless, zero-touch: Guardian can lock device to FamilyGuard secure DoT resolver
 *      (e.g., `dns.familyguard.net`) without child intervention or ability to disable in Settings.
 * 
 * 2. STANDARD_COMPANION MODE (Consumer User-Space):
 *    - Direct programmatic mutation of global private DNS is prohibited without WRITE_SECURE_SETTINGS.
 *    - App reads current mode via `Settings.Global.getString(resolver, "private_dns_mode")`.
 *    - Guides guardian via explicit Settings Intent (`Settings.ACTION_WIRELESS_SETTINGS`).
 */
class PrivateDnsManager(
    private val context: Context,
    private val isDeviceOwner: Boolean,
    private val adminComponent: ComponentName? = null
) {
    companion object {
        private const val TAG = "PrivateDnsManager"
        const val FAMILYGUARD_DOT_HOSTNAME = "family-safe.dns.familyguard.net"

        // Mode constants from Settings.Global
        const val MODE_OFF = "off"
        const val MODE_OPPORTUNISTIC = "opportunistic"
        const val MODE_PROVIDER_HOSTNAME = "hostname"
    }

    data class DnsStatus(
        val isConfigured: Boolean,
        val currentMode: String,
        val configuredHost: String?,
        val canAutoEnforce: Boolean,
        val activeResolver: String
    )

    /**
     * Checks current Private DNS configuration state.
     */
    fun checkStatus(): DnsStatus {
        val resolver = context.contentResolver
        val currentMode = Settings.Global.getString(resolver, "private_dns_mode") ?: MODE_OPPORTUNISTIC
        val currentHost = Settings.Global.getString(resolver, "private_dns_specifier")

        val isConfigured = currentMode == MODE_PROVIDER_HOSTNAME && currentHost == FAMILYGUARD_DOT_HOSTNAME

        return DnsStatus(
            isConfigured = isConfigured,
            currentMode = currentMode,
            configuredHost = currentHost,
            canAutoEnforce = isDeviceOwner && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
            activeResolver = if (isConfigured) FAMILYGUARD_DOT_HOSTNAME else (currentHost ?: "System Default ($currentMode)")
        )
    }

    /**
     * Enforces Private DNS mode using DevicePolicyManager if Device Owner.
     * Returns true if successfully set or false if manual setup is required.
     */
    fun enforceDoT(): Boolean {
        if (!isDeviceOwner || adminComponent == null) {
            Log.w(TAG, "Standard Companion Mode: Cannot programmatically set Private DNS without Device Owner privileges.")
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            try {
                val resultCode = dpm.setGlobalPrivateDnsModeSpecifiedHost(adminComponent, FAMILYGUARD_DOT_HOSTNAME)
                val success = resultCode == DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR
                Log.i(TAG, "Device Owner Private DNS enforcement resultCode: $resultCode (success=$success)")
                return success
            } catch (e: SecurityException) {
                Log.e(TAG, "SecurityException enforcing Private DNS: ${e.message}")
                return false
            }
        } else {
            Log.w(TAG, "Device SDK_INT (${Build.VERSION.SDK_INT}) < Android 10 (29). Cannot set specified host via DPM.")
            return false
        }
    }

    /**
     * Creates intent to guide guardian to Android network settings in Standard Companion mode.
     */
    fun createManualSetupIntent(): Intent {
        return Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
    }
}
