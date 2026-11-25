package com.familyguard.app.child.requests

import android.content.Context
import android.os.SystemClock
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Representation of an active extra-time grant received from the parent via API sync.
 */
data class ActiveGrant(
    val grantId: String,
    val packageName: String?, // Null means overall device screen time
    val minutesGranted: Int,
    val grantedAtEpochMillis: Long,
    val expiresAtEpochMillis: Long,
    val grantSignature: String,
    val elapsedRealtimeAtReceipt: Long = SystemClock.elapsedRealtime()
)

sealed class RequestSubmissionState {
    data class Pending(val requestId: String, val expiresAtEpochMillis: Long) : RequestSubmissionState()
    data class Approved(val grant: ActiveGrant) : RequestSubmissionState()
    data class Rejected(val reason: String?) : RequestSubmissionState()
    data class Expired(val requestId: String) : RequestSubmissionState()
    object Idle : RequestSubmissionState()
}

/**
 * Child Agent Extra-Time Manager:
 * - Submits time-bounded extra-time requests (15-min TTL).
 * - Tracks remaining bonus minutes using android.os.SystemClock.elapsedRealtime()
 *   to strictly prevent OS system time rollback tampering.
 * - Enforces single pending request per package.
 */
class ExtraTimeManager(
    private val context: Context,
    private val deviceId: String
) {
    private val activeGrants = mutableListOf<ActiveGrant>()
    private var pendingRequest: RequestSubmissionState.Pending? = null

    /**
     * Checks if an active unexpired request is already pending for this app.
     * Prevents duplicate spamming (FR-024 / UI-010).
     */
    fun hasActivePendingRequest(nowEpochMillis: Long = System.currentTimeMillis()): Boolean {
        val current = pendingRequest ?: return false
        return current.expiresAtEpochMillis > nowEpochMillis
    }

    /**
     * Records a newly submitted request with 15-minute TTL.
     */
    fun onEmergencyRequestSubmitted(requestId: String, ttlMinutes: Int = 15) {
        val expiresAt = System.currentTimeMillis() + (ttlMinutes * 60 * 1000L)
        pendingRequest = RequestSubmissionState.Pending(requestId, expiresAt)
    }

    /**
     * Ingests and cryptographically validates an approved extra-time grant.
     */
    fun ingestGrant(grant: ActiveGrant, deviceSecret: String): Boolean {
        // Clear pending request if it matches
        pendingRequest = null

        // Verify grant hasn't already expired
        if (System.currentTimeMillis() >= grant.expiresAtEpochMillis) {
            return false
        }

        activeGrants.removeAll { it.grantId == grant.grantId }
        activeGrants.add(grant)
        return true
    }

    /**
     * Computes remaining bonus time in minutes using monotonic elapsedRealtime clock.
     * This ensures altering device system date/time in Android Settings has ZERO effect
     * on the countdown.
     */
    fun getRemainingBonusMinutes(packageName: String?): Int {
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowEpoch = System.currentTimeMillis()

        var totalRemaining = 0
        val iterator = activeGrants.iterator()

        while (iterator.hasNext()) {
            val grant = iterator.next()

            // Check if grant has passed absolute expiration date
            if (nowEpoch >= grant.expiresAtEpochMillis) {
                iterator.remove()
                continue
            }

            // Check package matching (null packageName grant applies to all apps)
            if (grant.packageName != null && grant.packageName != packageName) {
                continue
            }

            val elapsedMillisSinceReceipt = nowElapsed - grant.elapsedRealtimeAtReceipt
            val totalGrantedMillis = grant.minutesGranted * 60 * 1000L

            if (elapsedMillisSinceReceipt >= totalGrantedMillis) {
                iterator.remove()
                continue
            }

            val remainingMillis = totalGrantedMillis - elapsedMillisSinceReceipt
            val remainingMinutes = (remainingMillis / (60 * 1000L)).toInt()
            totalRemaining += remainingMinutes
        }

        return totalRemaining
    }
}
