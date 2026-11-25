package com.familyguard.app.child.pairing

import com.familyguard.core.model.DeviceCapabilityProfile

enum class ProvisioningMode {
    STANDARD_COMPANION,
    PROFILE_OWNER,
    DEVICE_OWNER
}

data class VerifiedCapabilityProfile(
    val provisioningMode: ProvisioningMode,
    val isDeviceOwner: Boolean,
    val usageAccessGranted: Boolean,
    val vpnPrepared: Boolean
)

fun DeviceCapabilityProfile.toVerifiedProfile(): VerifiedCapabilityProfile {
    val mode = when (provisioningMode) {
        "DEVICE_OWNER" -> ProvisioningMode.DEVICE_OWNER
        "PROFILE_OWNER" -> ProvisioningMode.PROFILE_OWNER
        else -> ProvisioningMode.STANDARD_COMPANION
    }
    return VerifiedCapabilityProfile(
        provisioningMode = mode,
        isDeviceOwner = isDeviceOwner,
        usageAccessGranted = usageAccessGranted,
        vpnPrepared = vpnPrepared
    )
}
