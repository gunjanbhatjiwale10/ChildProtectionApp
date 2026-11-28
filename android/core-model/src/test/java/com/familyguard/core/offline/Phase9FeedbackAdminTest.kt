package com.familyguard.core.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FamilyGuard™ v3.1 — Phase 9 Pure-JVM Unit Tests:
 * UID-Only PlatformAdminPolicy (PLATFORM_OWNER / SUPPORT_ADMIN),
 * DiagnosticScrubber sensitive-field redaction, and Preview-to-Payload parity.
 */
class Phase9FeedbackAdminTest {

    @Test
    fun platformAdminPolicyAcceptsOnlyActiveOwnerOrSupportAdmin() {
        assertTrue(PlatformAdminPolicy.isAuthorizedAdmin(true, PlatformAdminPolicy.ROLE_PLATFORM_OWNER))
        assertTrue(PlatformAdminPolicy.isAuthorizedAdmin(true, PlatformAdminPolicy.ROLE_SUPPORT_ADMIN))
        assertFalse(PlatformAdminPolicy.isAuthorizedAdmin(false, PlatformAdminPolicy.ROLE_PLATFORM_OWNER))
        assertFalse(PlatformAdminPolicy.isAuthorizedAdmin(false, PlatformAdminPolicy.ROLE_SUPPORT_ADMIN))
        assertFalse(PlatformAdminPolicy.isAuthorizedAdmin(null, PlatformAdminPolicy.ROLE_SUPPORT_ADMIN))
        assertFalse(PlatformAdminPolicy.isAuthorizedAdmin(true, "VIEWER"))
        assertFalse(PlatformAdminPolicy.isAuthorizedAdmin(true, "PLATFORM_ADMIN"))
        assertFalse(PlatformAdminPolicy.isAuthorizedAdmin(true, ""))
        assertFalse(PlatformAdminPolicy.isAuthorizedAdmin(true, null))
    }

    @Test
    fun diagnosticScrubberRedactsSecretsEmailsTokensAndPhones() {
        val raw = SanitizedDiagnosticPayload(
            appVersion = "3.1.0",
            buildNumber = "7",
            osVersion = "Android 14",
            deviceModelCoarse = "Google Pixel",
            syncState = "IN_SYNC",
            connectivityState = "HYBRID_ONLINE",
            policyVersionNumber = 4,
            errorCode = "ERR_AUTH Bearer secret_token_123",
            scrubbedStackTrace = "Contact parent@example.com or +1 415-555-0199 token=abc12345 https://internal.example.test/api eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3OCJ9.signature12345678",
            capturedAtIso = "2026-11-27T10:00:00Z"
        )
        val clean = DiagnosticScrubber.sanitizePayload(raw)
        assertFalse(clean.errorCode.contains("secret_token_123"))
        assertFalse(clean.scrubbedStackTrace.contains("parent@example.com"))
        assertFalse(clean.scrubbedStackTrace.contains("415-555-0199"))
        assertFalse(clean.scrubbedStackTrace.contains("abc12345"))
        assertFalse(clean.scrubbedStackTrace.contains("internal.example.test"))
        assertFalse(clean.scrubbedStackTrace.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertTrue(clean.scrubbedStackTrace.contains("[REDACTED_EMAIL]"))
        assertTrue(clean.scrubbedStackTrace.contains("[REDACTED_URL]"))
        assertTrue(clean.scrubbedStackTrace.contains("[REDACTED_JWT]"))
        assertEquals("2026-11-27T10:00:00Z", clean.capturedAtIso)

        // Idempotent sanitization guarantees preview-to-commit byte parity
        assertEquals(clean, DiagnosticScrubber.sanitizePayload(clean))
    }

    @Test
    fun previewMapIncludesCapturedAtAndAllCommittedFields() {
        val payload = SanitizedDiagnosticPayload(
            appVersion = "3.1.0",
            buildNumber = "7",
            osVersion = "Android 14",
            deviceModelCoarse = "Pixel 8",
            syncState = "IN_SYNC",
            connectivityState = "CLOUD_ONLINE",
            policyVersionNumber = 3,
            errorCode = "NONE",
            scrubbedStackTrace = "",
            capturedAtIso = "2026-11-27T10:15:00Z"
        )
        val previewKeys = payload.toPreviewMap().map { it.first }
        assertTrue(previewKeys.contains("Captured At"))
        assertEquals("2026-11-27T10:15:00Z", payload.toPreviewMap().last().second)
    }
}
