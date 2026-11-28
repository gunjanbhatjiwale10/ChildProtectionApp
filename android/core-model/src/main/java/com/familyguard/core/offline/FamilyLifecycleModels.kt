package com.familyguard.core.offline

/**
 * FamilyGuard™ v3.1 (Phase 8) — Verifiable Family Closure, Paginated Deletion,
 * Distinct Firebase Auth Account Deletion & 90-Day Diagnostic Retention Models.
 */
object FamilyDeletionSubcollections {
    /**
     * All 13 listable family subcollections deleted in dependency-safe order
     * using paginated `nextPageToken` loops before removing the family root.
     *
     * Note: `members` is deleted last among listable subcollections so primary
     * owner context remains auditable throughout; `guardianSecurity/{ownerUid}`
     * is non-listable (`allow list: if false`) and deleted by deterministic path.
     */
    val LISTABLE_SUBCOLLECTIONS: List<String> = listOf(
        "syncCursors",
        "pairingSessions",
        "telemetry",
        "requests",
        "policies",
        "devices",
        "deviceAuth",
        "children",
        "diagnosticReports",
        "feedback",
        "guardianInvitations",
        "auditLogs",
        "members"
    )

    const val GUARDIAN_SECURITY_SUBCOLLECTION: String = "guardianSecurity"
    const val DEFAULT_PAGE_SIZE: Int = 100
    const val MAX_PAGES_PER_SUBCOLLECTION: Int = 250

    fun checkpoint(stage: String, detail: String = ""): String {
        val raw = if (detail.isBlank()) stage else "$stage:$detail"
        return raw.take(120)
    }
}

data class FamilyDeletionResult(
    val success: Boolean,
    val closingLockApplied: Boolean = false,
    val devicesRevoked: Int = 0,
    val deletedDocumentCount: Int = 0,
    val pagesProcessed: Int = 0,
    val verifiedEmptySubcollections: List<String> = emptyList(),
    val residualSubcollections: List<String> = emptyList(),
    val rootAndIndexDeleted: Boolean = false,
    val resumable: Boolean = false,
    val lastCheckpoint: String = "",
    val statusCode: Int = 0,
    val message: String
)

data class AuthReauthenticationResult(
    val success: Boolean,
    val uid: String = "",
    val email: String = "",
    val idToken: String = "",
    val refreshToken: String = "",
    val expiresAtMs: Long = 0L,
    val statusCode: Int = 0,
    val message: String
)

data class AccountDeletionResult(
    val success: Boolean,
    val requiresRecentLogin: Boolean = false,
    val familyDeletedFirst: Boolean = false,
    val authAccountDeleted: Boolean = false,
    val statusCode: Int = 0,
    val message: String
)

object FirebaseAuthErrorClassifier {
    private val RECENT_LOGIN_CODES = setOf(
        "CREDENTIAL_TOO_OLD_LOGIN_AGAIN",
        "TOKEN_EXPIRED",
        "INVALID_ID_TOKEN",
        "USER_TOKEN_EXPIRED"
    )

    fun isRecentLoginRequired(rawErrorBody: String): Boolean {
        val upper = rawErrorBody.uppercase()
        return RECENT_LOGIN_CODES.any { upper.contains(it) }
    }

    fun friendlyAccountDeletionError(statusCode: Int, rawErrorBody: String): Pair<Boolean, String> {
        val upper = rawErrorBody.uppercase()
        return when {
            isRecentLoginRequired(upper) ->
                true to "Recent sign-in required. Re-enter your current password to confirm account deletion."
            upper.contains("INVALID_LOGIN_CREDENTIALS") || upper.contains("INVALID_PASSWORD") ->
                false to "Current password is incorrect. Re-authentication failed."
            upper.contains("USER_NOT_FOUND") ->
                false to "Firebase Auth account was not found or has already been deleted."
            upper.contains("TOO_MANY_ATTEMPTS_TRY_LATER") ->
                false to "Too many authentication attempts. Wait a few minutes and try again."
            else ->
                false to "Account deletion failed (HTTP $statusCode). Please retry."
        }
    }
}

object DiagnosticRetentionPolicy {
    const val RETENTION_DAYS: Long = 90L
    const val RETENTION_MILLIS: Long = RETENTION_DAYS * 24L * 60L * 60L * 1000L

    fun computeRetentionUntilMs(createdAtMs: Long): Long = createdAtMs + RETENTION_MILLIS

    /**
     * Mirrors `firestore.rules` diagnosticReports admin manual purge rule:
     * Platform Admin may delete strictly when retentionUntil <= now OR deletionStatus == PENDING_DELETION.
     * Primary Owners may delete/withdraw their family's diagnostic reports at any time.
     */
    fun isEligibleForManualAdminPurge(
        retentionUntilMs: Long,
        deletionStatus: String,
        nowMs: Long
    ): Boolean {
        return retentionUntilMs <= nowMs || deletionStatus == "PENDING_DELETION"
    }
}
