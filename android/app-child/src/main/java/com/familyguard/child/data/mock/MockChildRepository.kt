package com.familyguard.child.data.mock

import com.familyguard.core.components.EnforcementStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

data class ChildDeviceOverview(
    val deviceName: String,
    val isConnected: Boolean,
    val policyVersion: Int,
    val lastSyncFormatted: String,
    val todayUsedMinutes: Int,
    val todayLimitMinutes: Int,
    val activeRulesSummary: String,
    val filterStatus: EnforcementStatus,
    val isMockData: Boolean = true
)

data class ExtraTimeRequestSubmission(
    val appId: String,
    val durationMinutes: Int,
    val optionalReason: String?
)

interface ChildRepository {
    fun getDeviceOverview(): Flow<ChildDeviceOverview>
    suspend fun submitExtraTimeRequest(request: ExtraTimeRequestSubmission): Boolean
}

class MockChildRepository : ChildRepository {
    override fun getDeviceOverview(): Flow<ChildDeviceOverview> {
        return flowOf(
            ChildDeviceOverview(
                deviceName = "My Phone (Samsung Galaxy A54)",
                isConnected = true,
                policyVersion = 14,
                lastSyncFormatted = "Just now",
                todayUsedMinutes = 135,
                todayLimitMinutes = 180,
                activeRulesSummary = "Bedtime schedule starts at 9:00 PM",
                filterStatus = EnforcementStatus.ENFORCED,
                isMockData = true
            )
        )
    }

    override suspend fun submitExtraTimeRequest(request: ExtraTimeRequestSubmission): Boolean {
        // Mock submission response (Always clearly labeled)
        return true
    }
}
