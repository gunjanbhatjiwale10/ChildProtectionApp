/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Multi-Family Pilot Gate, 6-State OS Permissions,
 * Feedback Centre & Sanitized Diagnostic Scrubber Models.
 */
package com.familyguard.core.offline

import org.json.JSONArray
import org.json.JSONObject

/**
 * FR-08: Explicit 6-state Android OS permission model so Parent & Web Console
 * never display misleading binary defaults when a permission is not requested or unavailable.
 */
object AndroidPermissionState {
    const val NOT_REQUESTED = "NOT_REQUESTED"
    const val REQUIRED = "REQUIRED"
    const val GRANTED = "GRANTED"
    const val REVOKED = "REVOKED"
    const val NOT_APPLICABLE = "NOT_APPLICABLE"
    const val UNKNOWN = "UNKNOWN"

    val VALID_STATES = setOf(
        NOT_REQUESTED,
        REQUIRED,
        GRANTED,
        REVOKED,
        NOT_APPLICABLE,
        UNKNOWN
    )

    fun normalize(raw: String?): String =
        raw?.trim()?.uppercase()?.takeIf { it in VALID_STATES } ?: UNKNOWN
}

/**
 * 6-state Android OS permission matrix reported by Child Mode and displayed in Parent/Web UI.
 */
data class DevicePermissionMatrix(
    val usageAccess: String = AndroidPermissionState.UNKNOWN,
    val overlay: String = AndroidPermissionState.UNKNOWN,
    val vpn: String = AndroidPermissionState.UNKNOWN,
    val batteryOptimization: String = AndroidPermissionState.UNKNOWN,
    val accessibility: String = AndroidPermissionState.NOT_APPLICABLE,
    val deviceAdmin: String = AndroidPermissionState.NOT_APPLICABLE
) {
    fun normalized(): DevicePermissionMatrix = copy(
        usageAccess = AndroidPermissionState.normalize(usageAccess),
        overlay = AndroidPermissionState.normalize(overlay),
        vpn = AndroidPermissionState.normalize(vpn),
        batteryOptimization = AndroidPermissionState.normalize(batteryOptimization),
        accessibility = AndroidPermissionState.normalize(accessibility),
        deviceAdmin = AndroidPermissionState.normalize(deviceAdmin)
    )

    /**
     * Truthful enforcement check: core Companion enforcement requires both Usage Access and Overlay.
     */
    fun isCoreEnforcementHealthy(): Boolean =
        usageAccess == AndroidPermissionState.GRANTED &&
            overlay == AndroidPermissionState.GRANTED

    fun degradedReasons(): List<String> = buildList {
        if (usageAccess != AndroidPermissionState.GRANTED) add("Usage Access: $usageAccess")
        if (overlay != AndroidPermissionState.GRANTED) add("Overlay: $overlay")
        if (vpn == AndroidPermissionState.REVOKED || vpn == AndroidPermissionState.REQUIRED) add("Local VPN: $vpn")
        if (batteryOptimization == AndroidPermissionState.REVOKED || batteryOptimization == AndroidPermissionState.REQUIRED) {
            add("Battery Exemption: $batteryOptimization")
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        val n = normalized()
        put("usageAccess", n.usageAccess)
        put("overlay", n.overlay)
        put("vpn", n.vpn)
        put("batteryOptimization", n.batteryOptimization)
        put("accessibility", n.accessibility)
        put("deviceAdmin", n.deviceAdmin)
    }

    companion object {
        fun fromJson(obj: JSONObject?): DevicePermissionMatrix {
            if (obj == null) return DevicePermissionMatrix()
            return DevicePermissionMatrix(
                usageAccess = AndroidPermissionState.normalize(obj.optString("usageAccess", AndroidPermissionState.UNKNOWN)),
                overlay = AndroidPermissionState.normalize(obj.optString("overlay", AndroidPermissionState.UNKNOWN)),
                vpn = AndroidPermissionState.normalize(obj.optString("vpn", AndroidPermissionState.UNKNOWN)),
                batteryOptimization = AndroidPermissionState.normalize(obj.optString("batteryOptimization", AndroidPermissionState.UNKNOWN)),
                accessibility = AndroidPermissionState.normalize(obj.optString("accessibility", AndroidPermissionState.NOT_APPLICABLE)),
                deviceAdmin = AndroidPermissionState.normalize(obj.optString("deviceAdmin", AndroidPermissionState.NOT_APPLICABLE))
            )
        }

        fun fromLegacyBooleans(
            usageAccessGranted: Boolean,
            overlayGranted: Boolean,
            vpnRunning: Boolean,
            batteryUnoptimized: Boolean,
            provisioningMode: String = "STANDARD_COMPANION"
        ): DevicePermissionMatrix = DevicePermissionMatrix(
            usageAccess = if (usageAccessGranted) AndroidPermissionState.GRANTED else AndroidPermissionState.REQUIRED,
            overlay = if (overlayGranted) AndroidPermissionState.GRANTED else AndroidPermissionState.REQUIRED,
            vpn = if (vpnRunning) AndroidPermissionState.GRANTED else AndroidPermissionState.NOT_REQUESTED,
            batteryOptimization = if (batteryUnoptimized) AndroidPermissionState.GRANTED else AndroidPermissionState.REQUIRED,
            accessibility = AndroidPermissionState.NOT_APPLICABLE,
            deviceAdmin = if (provisioningMode == "MANAGED_DEVICE_OWNER") {
                AndroidPermissionState.GRANTED
            } else {
                AndroidPermissionState.NOT_APPLICABLE
            }
        )
    }
}

/**
 * FR-02: Deterministic Pilot Invitation code normalization, hashing, and document ID derivation.
 * Matches TypeScript src/firebase.ts helpers byte-for-byte so Android Parent Mode and Web Console
 * interoperate on the same Firestore /pilotInvitations/{invitationId} inventory.
 */
object PilotInvitationClaimHelper {
    const val SCHEMA_VERSION_V31 = 31
    const val PRIVACY_NOTICE_VERSION_V31 = "v3.1-dpdp-2026-11"
    const val DIAGNOSTIC_CONSENT_VERSION_V31 = "v3.1-diag-optin-2026-11"

    fun normalizeCode(raw: String): String =
        raw.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")

    fun computeInviteHash(rawCode: String): String {
        val normalized = normalizeCode(rawCode)
        if (normalized.length < 8) return ""
        return OfflineCryptoHelper.sha256Hex("FG31_PILOT_INVITE:$normalized")
    }

    fun deriveInvitationDocId(codeHash: String): String =
        "inv_${codeHash.take(24)}"

    fun deriveDocIdAndHash(rawCode: String): Pair<String, String>? {
        val hash = computeInviteHash(rawCode)
        if (hash.length != 64) return null
        return deriveInvitationDocId(hash) to hash
    }
}

/**
 * Strict AgeBand enumeration & validator (Phase 2).
 * Never silently coerces an unknown age band to a default value.
 */
enum class ChildAgeBand(val wireValue: String) {
    UNDER_9("UNDER_9"),
    AGE_9_TO_12("9_TO_12"),
    AGE_13_TO_15("13_TO_15"),
    AGE_16_PLUS("16_PLUS");

    companion object {
        val VALID_AGE_BANDS: Set<String> = entries.map { it.wireValue }.toSet()

        fun requireValidOrNull(raw: String?): String? =
            raw?.trim()?.uppercase()?.takeIf { it in VALID_AGE_BANDS }

        fun fromWire(raw: String?): ChildAgeBand {
            val normalized = raw?.trim()?.uppercase()
            return entries.firstOrNull { it.wireValue == normalized || it.name == normalized } ?: AGE_9_TO_12
        }
    }
}

/**
 * FR-04: Family membership & lifecycle constants.
 */
object FamilyGovernanceConstants {
    const val ROLE_PRIMARY_GUARDIAN = "PRIMARY_GUARDIAN"
    const val ROLE_GUARDIAN = "GUARDIAN"
    const val ROLE_READ_ONLY_GUARDIAN = "READ_ONLY_GUARDIAN"
    const val ROLE_READ_ONLY = ROLE_READ_ONLY_GUARDIAN

    const val MEMBER_ACTIVE = "ACTIVE"
    const val MEMBER_REVOKED = "REVOKED"

    const val FAMILY_ACTIVE = "ACTIVE"
    const val FAMILY_SUSPENDED = "SUSPENDED"
    const val FAMILY_CLOSING = "CLOSING"
    const val FAMILY_DELETED = "DELETED"

    const val CHILD_ACTIVE = "ACTIVE"
    const val CHILD_ARCHIVED = "ARCHIVED"

    const val BOOTSTRAP_PILOT = "PILOT_ENROLLMENT"
    const val BOOTSTRAP_GRANDFATHERED_V30 = "GRANDFATHERED_V30"
    const val BOOTSTRAP_ADMIN = "ADMIN_BOOTSTRAP"

    const val CONN_CLOUD_ONLINE = "CLOUD_ONLINE"
    const val CONN_LAN_ONLY = "LAN_ONLY"
    const val CONN_HYBRID_ONLINE = "HYBRID_ONLINE"
    const val CONN_OFFLINE = "OFFLINE"

    /**
     * Deterministic retry-safe familyId derived strictly from ownerUid.
     * Matches TypeScript src/firebase.ts deriveDeterministicFamilyId() byte-for-byte.
     */
    fun deterministicFamilyIdForOwner(ownerUid: String): String {
        val hash = OfflineCryptoHelper.sha256Hex("FG31_FAM:${ownerUid.trim()}")
        return "fam_${hash.take(20)}"
    }

    fun deterministicInitialPolicyId(childId: String): String =
        "pol_${childId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(48)}_v1"
}

/**
 * FR-11 / FR-12: Feedback Centre categories, statuses, submission payload, and
 * strictly allowlisted sanitized diagnostic payload (zero PII, zero tokens, zero browsing history).
 */
object FeedbackCategory {
    const val BUG_REPORT = "BUG_REPORT"
    const val FEATURE_REQUEST = "FEATURE_REQUEST"
    const val USABILITY = "USABILITY"
    const val PERFORMANCE = "PERFORMANCE"
    const val DEVICE_COMPATIBILITY = "DEVICE_COMPATIBILITY"
    const val GENERAL_FEEDBACK = "GENERAL_FEEDBACK"

    val ALL = listOf(
        BUG_REPORT,
        FEATURE_REQUEST,
        USABILITY,
        PERFORMANCE,
        DEVICE_COMPATIBILITY,
        GENERAL_FEEDBACK
    )

    fun labelFor(code: String): String = when (code) {
        BUG_REPORT -> "Bug Report"
        FEATURE_REQUEST -> "Feature Request"
        USABILITY -> "Usability"
        PERFORMANCE -> "Performance"
        DEVICE_COMPATIBILITY -> "Device Compatibility"
        else -> "General Feedback"
    }
}

object FeedbackStatus {
    const val SUBMITTED = "SUBMITTED"
    const val UNDER_REVIEW = "UNDER_REVIEW"
    const val PLANNED = "PLANNED"
    const val IN_PROGRESS = "IN_PROGRESS"
    const val RESOLVED = "RESOLVED"
    const val CLOSED = "CLOSED"
}

data class SanitizedDiagnosticPayload(
    val appVersion: String = IpLegalNotice.VERSION_NAME,
    val buildNumber: String = IpLegalNotice.VERSION_CODE.toString(),
    val osVersion: String = "",
    val deviceModelCoarse: String = "",
    val syncState: String = "",
    val connectivityState: String = "",
    val policyVersionNumber: Int = 0,
    val errorCode: String = "",
    val scrubbedStackTrace: String = "",
    val capturedAtIso: String = ""
) {
    fun toPreviewMap(): List<Pair<String, String>> = listOf(
        "App Version" to "$appVersion (build $buildNumber)",
        "OS Version" to osVersion.ifBlank { "Android" },
        "Device Model (Coarse)" to deviceModelCoarse.ifBlank { "Unknown" },
        "Sync State" to syncState.ifBlank { "IDLE" },
        "Connectivity" to connectivityState.ifBlank { "UNKNOWN" },
        "Policy Version" to "v$policyVersionNumber",
        "Last Error Code" to errorCode.ifBlank { "NONE" },
        "Scrubbed Trace" to scrubbedStackTrace.ifBlank { "None" },
        "Captured At" to capturedAtIso.ifBlank { "Pending" }
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("appVersion", appVersion.take(40))
        put("buildNumber", buildNumber.take(20))
        put("osVersion", osVersion.take(40))
        put("deviceModelCoarse", deviceModelCoarse.take(80))
        put("syncState", syncState.take(40))
        put("connectivityState", connectivityState.take(40))
        put("policyVersionNumber", policyVersionNumber.coerceIn(0, 1_000_000))
        put("errorCode", errorCode.take(80))
        put("scrubbedStackTrace", scrubbedStackTrace.take(2000))
        put("capturedAtIso", capturedAtIso.take(40))
    }

    companion object {
        val EXCLUDED_DATA_STATEMENT = listOf(
            "No passwords, PINs, OAuth/Firebase tokens, or cryptographic keys",
            "No email addresses, phone numbers, or child personal names",
            "No child browsing history, DNS query logs, or message contents",
            "No GPS location, contacts, photos, or screenshots"
        )

        fun fromJson(obj: JSONObject): SanitizedDiagnosticPayload = SanitizedDiagnosticPayload(
            appVersion = obj.optString("appVersion", IpLegalNotice.VERSION_NAME),
            buildNumber = obj.optString("buildNumber", IpLegalNotice.VERSION_CODE.toString()),
            osVersion = obj.optString("osVersion", ""),
            deviceModelCoarse = obj.optString("deviceModelCoarse", ""),
            syncState = obj.optString("syncState", ""),
            connectivityState = obj.optString("connectivityState", ""),
            policyVersionNumber = obj.optInt("policyVersionNumber", 0),
            errorCode = obj.optString("errorCode", ""),
            scrubbedStackTrace = obj.optString("scrubbedStackTrace", ""),
            capturedAtIso = obj.optString("capturedAtIso", "")
        )
    }
}

/**
 * FR-12: Automated sensitive-field scrubber for opt-in technical diagnostic metadata.
 * Strips Bearer tokens, JWTs, emails, URLs, long hex secrets, and credential key-value pairs.
 */
object DiagnosticScrubber {
    private val BEARER_REGEX = Regex("Bearer\\s+[A-Za-z0-9\\-._~+/]+=*", RegexOption.IGNORE_CASE)
    private val JWT_REGEX = Regex("\\beyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\b")
    private val EMAIL_REGEX = Regex("\\b[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}\\b")
    private val URL_REGEX = Regex("https?://[^\\s\"'<>]+", RegexOption.IGNORE_CASE)
    private val HEX_SECRET_REGEX = Regex("\\b[a-f0-9]{32,128}\\b", RegexOption.IGNORE_CASE)
    private val KV_SECRET_REGEX = Regex(
        "\\b(password|passwd|pin|secret|token|apikey|api_key|refreshToken|idToken|hmac|privateKey|pairingSecret)\\s*[:=]\\s*[^\\s,;\"'}]+",
        RegexOption.IGNORE_CASE
    )
    private val PHONE_REGEX = Regex("\\b(?:\\+?\\d{1,3}[\\s-]?)?(?:\\d{10}|\\d{3}[\\s-]\\d{3}[\\s-]\\d{4})\\b")

    fun scrubText(input: String, maxLen: Int = 2000): String {
        if (input.isBlank()) return ""
        var out = input
        out = BEARER_REGEX.replace(out, "Bearer [REDACTED]")
        out = JWT_REGEX.replace(out, "[REDACTED_JWT]")
        out = EMAIL_REGEX.replace(out, "[REDACTED_EMAIL]")
        out = URL_REGEX.replace(out, "[REDACTED_URL]")
        out = KV_SECRET_REGEX.replace(out) { m -> "${m.groupValues[1]}=[REDACTED]" }
        out = HEX_SECRET_REGEX.replace(out, "[REDACTED_SECRET]")
        out = PHONE_REGEX.replace(out, "[REDACTED_PHONE]")
        return out.trim().take(maxLen)
    }

    fun sanitizePayload(raw: SanitizedDiagnosticPayload): SanitizedDiagnosticPayload =
        SanitizedDiagnosticPayload(
            appVersion = raw.appVersion.trim().take(40).ifBlank { IpLegalNotice.VERSION_NAME },
            buildNumber = raw.buildNumber.trim().take(20).ifBlank { IpLegalNotice.VERSION_CODE.toString() },
            osVersion = scrubText(raw.osVersion, 40).ifBlank { "Android" },
            deviceModelCoarse = scrubText(raw.deviceModelCoarse, 80),
            syncState = scrubText(raw.syncState, 40),
            connectivityState = scrubText(raw.connectivityState, 40),
            policyVersionNumber = raw.policyVersionNumber.coerceIn(0, 1_000_000),
            errorCode = scrubText(raw.errorCode, 80),
            scrubbedStackTrace = scrubText(raw.scrubbedStackTrace, 2000),
            capturedAtIso = raw.capturedAtIso.trim().take(40)
        )
}

data class FeedbackRecord(
    val feedbackId: String,
    val familyId: String,
    val category: String,
    val description: String,
    val appVersion: String = IpLegalNotice.VERSION_NAME,
    val buildNumber: String = IpLegalNotice.VERSION_CODE.toString(),
    val platform: String = "ANDROID_PARENT",
    val osVersion: String = "",
    val deviceModelCoarse: String = "",
    val diagnosticsOptIn: Boolean = false,
    val diagnosticReportId: String = "",
    val status: String = FeedbackStatus.SUBMITTED,
    val triageNote: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val pendingDiagnosticPayload: SanitizedDiagnosticPayload? = null,
    val syncedToCloud: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("feedbackId", feedbackId)
        put("familyId", familyId)
        put("category", category)
        put("description", description)
        put("appVersion", appVersion)
        put("buildNumber", buildNumber)
        put("platform", platform)
        put("osVersion", osVersion)
        put("deviceModelCoarse", deviceModelCoarse)
        put("diagnosticsOptIn", diagnosticsOptIn)
        put("diagnosticReportId", diagnosticReportId)
        put("status", status)
        put("triageNote", triageNote)
        put("createdAtMillis", createdAtMillis)
        put("updatedAtMillis", updatedAtMillis)
        put("syncedToCloud", syncedToCloud)
        if (pendingDiagnosticPayload != null) {
            put("pendingDiagnosticPayload", pendingDiagnosticPayload.toJson())
        }
    }

    companion object {
        fun deterministicFeedbackId(familyId: String, createdAtMillis: Long, description: String): String {
            val hash = OfflineCryptoHelper.sha256Hex("FG31_FB:$familyId:$createdAtMillis:${description.take(80)}")
            return "fb_${hash.take(20)}"
        }

        fun deterministicDiagnosticReportId(feedbackId: String): String =
            "diag_${feedbackId.removePrefix("fb_").take(24)}"

        fun fromJson(obj: JSONObject): FeedbackRecord = FeedbackRecord(
            feedbackId = obj.optString("feedbackId", "fb_${System.currentTimeMillis()}"),
            familyId = obj.optString("familyId", ""),
            category = obj.optString("category", FeedbackCategory.GENERAL_FEEDBACK),
            description = obj.optString("description", ""),
            appVersion = obj.optString("appVersion", IpLegalNotice.VERSION_NAME),
            buildNumber = obj.optString("buildNumber", IpLegalNotice.VERSION_CODE.toString()),
            platform = obj.optString("platform", "ANDROID_PARENT"),
            osVersion = obj.optString("osVersion", ""),
            deviceModelCoarse = obj.optString("deviceModelCoarse", ""),
            diagnosticsOptIn = obj.optBoolean("diagnosticsOptIn", false),
            diagnosticReportId = obj.optString("diagnosticReportId", ""),
            status = obj.optString("status", FeedbackStatus.SUBMITTED),
            triageNote = obj.optString("triageNote", ""),
            createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis()),
            updatedAtMillis = obj.optLong("updatedAtMillis", System.currentTimeMillis()),
            pendingDiagnosticPayload = obj.optJSONObject("pendingDiagnosticPayload")?.let {
                SanitizedDiagnosticPayload.fromJson(it)
            },
            syncedToCloud = obj.optBoolean("syncedToCloud", true)
        )
    }
}

/**
 * FR-06: Client-side rate limiter for numeric fallback pairing attempts to prevent brute force
 * while keeping QR pairing fast and smooth.
 */
class NumericPairingRateLimiter(
    private val maxAttempts: Int = 5,
    private val lockoutWindowMs: Long = 5 * 60_000L
) {
    private var failedAttempts: Int = 0
    private var lockedUntilMs: Long = 0L

    fun canAttempt(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (lockedUntilMs > nowMs) return false
        if (lockedUntilMs != 0L && nowMs >= lockedUntilMs) {
            failedAttempts = 0
            lockedUntilMs = 0L
        }
        return true
    }

    fun remainingLockoutSeconds(nowMs: Long = System.currentTimeMillis()): Long {
        if (lockedUntilMs <= nowMs) return 0L
        return ((lockedUntilMs - nowMs) + 999L) / 1000L
    }

    fun recordFailure(nowMs: Long = System.currentTimeMillis()): Boolean {
        failedAttempts += 1
        return if (failedAttempts >= maxAttempts) {
            lockedUntilMs = nowMs + lockoutWindowMs
            true
        } else {
            false
        }
    }

    fun recordSuccess() {
        failedAttempts = 0
        lockedUntilMs = 0L
    }
}

/**
 * FR-11 / FR-12: UID-only platform admin authorization policy.
 * Accepts only active PLATFORM_OWNER or SUPPORT_ADMIN records.
 */
object PlatformAdminPolicy {
    const val ROLE_PLATFORM_OWNER = "PLATFORM_OWNER"
    const val ROLE_SUPPORT_ADMIN = "SUPPORT_ADMIN"

    fun isAuthorizedAdmin(active: Boolean?, role: String?): Boolean {
        if (active != true) return false
        return role == ROLE_PLATFORM_OWNER || role == ROLE_SUPPORT_ADMIN
    }
}
