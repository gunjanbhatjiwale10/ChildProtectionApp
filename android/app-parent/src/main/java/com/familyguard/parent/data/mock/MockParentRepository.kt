package com.familyguard.parent.data.mock

import com.familyguard.core.components.EnforcementStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Domain entity models for Parent App
 */
data class ParentDashboardSummary(
    val familyName: String,
    val childName: String,
    val deviceModel: String,
    val isOnline: Boolean,
    val lastSyncFormatted: String,
    val todayUsedMinutes: Int,
    val todayLimitMinutes: Int,
    val topApps: List<AppUsageItem>,
    val deviceHealthStatus: EnforcementStatus,
    val webFilterStatus: EnforcementStatus,
    val pendingRequestsCount: Int,
    val isMockData: Boolean = true // Explicitly labeled per Coding Rule 5
)

data class AppUsageItem(
    val packageName: String,
    val appName: String,
    val category: String,
    val usedMinutes: Int,
    val status: EnforcementStatus
)

data class EnrolledDeviceItem(
    val deviceId: String,
    val deviceName: String,
    val childName: String,
    val hardwareModel: String,
    val osVersion: String,
    val mode: String, // "Standard Companion" or "Managed Mode (Device Owner)"
    val status: EnforcementStatus,
    val lastSyncFormatted: String,
    val isMockData: Boolean = true
)

interface ParentRepository {
    fun getDashboardSummary(familyId: String): Flow<ParentDashboardSummary>
    fun getEnrolledDevices(familyId: String): Flow<List<EnrolledDeviceItem>>
}

/**
 * Isolated Mock Implementation clearly labeled as MOCK (Milestone 1 requirement)
 */
class MockParentRepository : ParentRepository {
    override fun getDashboardSummary(familyId: String): Flow<ParentDashboardSummary> {
        return flowOf(
            ParentDashboardSummary(
                familyName = "Sharma Family [MOCK]",
                childName = "Aarav (Age 11)",
                deviceModel = "Samsung Galaxy A54 (Android 14)",
                isOnline = true,
                lastSyncFormatted = "2 minutes ago",
                todayUsedMinutes = 135,
                todayLimitMinutes = 180,
                topApps = listOf(
                    AppUsageItem("com.google.android.youtube", "YouTube", "Entertainment", 55, EnforcementStatus.ENFORCED),
                    AppUsageItem("com.android.chrome", "Chrome Browser", "Browser", 40, EnforcementStatus.ENFORCED),
                    AppUsageItem("com.roblox.client", "Roblox", "Games", 30, EnforcementStatus.PENDING)
                ),
                deviceHealthStatus = EnforcementStatus.ENFORCED,
                webFilterStatus = EnforcementStatus.ACKNOWLEDGED,
                pendingRequestsCount = 2,
                isMockData = true
            )
        )
    }

    override fun getEnrolledDevices(familyId: String): Flow<List<EnrolledDeviceItem>> {
        return flowOf(
            listOf(
                EnrolledDeviceItem(
                    deviceId = "dev-01",
                    deviceName = "Aarav's Phone",
                    childName = "Aarav",
                    hardwareModel = "Samsung Galaxy A54",
                    osVersion = "Android 14 (API 34)",
                    mode = "Standard Companion Mode",
                    status = EnforcementStatus.ENFORCED,
                    lastSyncFormatted = "2 minutes ago",
                    isMockData = true
                ),
                EnrolledDeviceItem(
                    deviceId = "dev-02",
                    deviceName = "Ananya's Tablet",
                    childName = "Ananya",
                    hardwareModel = "Lenovo Tab M10",
                    osVersion = "Android 12 (API 31)",
                    mode = "Managed Mode (Device Owner)",
                    status = EnforcementStatus.DEGRADED,
                    lastSyncFormatted = "4 hours ago",
                    isMockData = true
                )
            )
        )
    }
}
