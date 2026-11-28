/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Phase 7 Multi-Guardian Membership Lifecycle & RBAC Models.
 */
package com.familyguard.core.offline

import org.json.JSONObject

/**
 * Capability matrix for FamilyGuard™ v3.1 Guardian roles (Phase 7).
 * Mirrors Firestore server-side RBAC rules strictly so UI and client mutations stay aligned.
 */
data class GuardianRoleCapabilities(
    val role: String,
    val status: String
) {
    val isActive: Boolean
        get() = status == FamilyGovernanceConstants.MEMBER_ACTIVE

    val isPrimary: Boolean
        get() = isActive && role == FamilyGovernanceConstants.ROLE_PRIMARY_GUARDIAN

    val canReadFamily: Boolean
        get() = isActive && role in ALLOWED_ROLES

    val canModifyPoliciesAndChildren: Boolean
        get() = isActive && role in WRITE_ROLES

    val canManageDevicesAndPairing: Boolean
        get() = isActive && role in WRITE_ROLES

    val canSubmitFeedback: Boolean
        get() = isActive && role in WRITE_ROLES

    val canManageGuardianMembers: Boolean
        get() = isPrimary

    val canManageGuardianSecurity: Boolean
        get() = isPrimary

    val canUpdateFamilyGovernance: Boolean
        get() = isPrimary

    val canDeleteFamily: Boolean
        get() = isPrimary

    companion object {
        val ALLOWED_ROLES = setOf(
            FamilyGovernanceConstants.ROLE_PRIMARY_GUARDIAN,
            FamilyGovernanceConstants.ROLE_GUARDIAN,
            FamilyGovernanceConstants.ROLE_READ_ONLY
        )
        val SECONDARY_INVITE_ROLES = setOf(
            FamilyGovernanceConstants.ROLE_GUARDIAN,
            FamilyGovernanceConstants.ROLE_READ_ONLY
        )
        val WRITE_ROLES = setOf(
            FamilyGovernanceConstants.ROLE_PRIMARY_GUARDIAN,
            FamilyGovernanceConstants.ROLE_GUARDIAN
        )

        fun isValidSecondaryRole(role: String): Boolean = role in SECONDARY_INVITE_ROLES
    }
}

/**
 * Out-of-band single-use guardian invitation token (FGGUARD1:{json}).
 * The raw 256-bit secretHex NEVER leaves the out-of-band share channel;
 * Firestore stores strictly SHA-256("FG31_GINV:${inviteId}:${secretHex}").
 */
data class GuardianInvitePayload(
    val version: Int = 1,
    val familyId: String,
    val ownerUid: String,
    val inviteId: String,
    val secretHex: String,
    val role: String,
    val familyName: String,
    val expiresAtMs: Long,
    val projectId: String = CloudSyncClient.DEFAULT_PROJECT_ID,
    val databaseId: String = CloudSyncClient.DEFAULT_DATABASE_ID
) {
    fun computeClaimProof(): String =
        computeGuardianInviteClaimHash(inviteId, secretHex)

    fun validateForAcceptance(nowMs: Long = System.currentTimeMillis()): String? {
        if (familyId.isBlank() || !ID_REGEX.matches(familyId)) {
            return "Invalid family identifier in guardian invitation."
        }
        if (ownerUid.isBlank() || !ID_REGEX.matches(ownerUid)) {
            return "Invalid primary guardian identifier in invitation."
        }
        if (inviteId.isBlank() || !ID_REGEX.matches(inviteId)) {
            return "Invalid invitation identifier."
        }
        if (!SECRET_HEX_REGEX.matches(secretHex.trim().lowercase())) {
            return "Invitation secret is malformed (expected 256-bit hex)."
        }
        if (!GuardianRoleCapabilities.isValidSecondaryRole(role)) {
            return "Invitation role '$role' is not allowed. Only GUARDIAN or READ_ONLY_GUARDIAN may be invited."
        }
        if (expiresAtMs <= nowMs) {
            return "This guardian invitation has expired. Request a fresh invitation from the Primary Guardian."
        }
        return null
    }

    fun encode(): String {
        val json = JSONObject()
            .put("v", version)
            .put("f", familyId)
            .put("o", ownerUid)
            .put("i", inviteId)
            .put("s", secretHex.trim().lowercase())
            .put("r", role)
            .put("n", familyName.take(80))
            .put("e", expiresAtMs)
            .put("p", projectId)
            .put("d", databaseId)
        return "$PREFIX$json"
    }

    companion object {
        const val PREFIX = "FGGUARD1:"
        const val MAX_TTL_MILLIS = 7L * 24L * 60L * 60L * 1000L
        const val DEFAULT_TTL_MILLIS = 72L * 60L * 60L * 1000L
        private val ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,128}$")
        private val SECRET_HEX_REGEX = Regex("^[a-f0-9]{64}$")

        /**
         * Deterministic SHA-256 claim proof hash — byte-for-byte identical to
         * Web Console computeGuardianInviteClaimHash(inviteId, secretHex).
         */
        fun computeGuardianInviteClaimHash(inviteId: String, secretHex: String): String =
            OfflineCryptoHelper.sha256Hex("FG31_GINV:${inviteId.trim()}:${secretHex.trim().lowercase()}")

        fun decodeOrNull(raw: String): GuardianInvitePayload? {
            val trimmed = raw.trim()
            if (!trimmed.startsWith(PREFIX)) return null
            val body = trimmed.removePrefix(PREFIX).trim()
            val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
            val familyId = json.optString("f", "").trim()
            val ownerUid = json.optString("o", "").trim()
            val inviteId = json.optString("i", "").trim()
            val secretHex = json.optString("s", "").trim().lowercase()
            val role = json.optString("r", "").trim()
            if (familyId.isBlank() || ownerUid.isBlank() || inviteId.isBlank() || secretHex.isBlank() || role.isBlank()) {
                return null
            }
            return GuardianInvitePayload(
                version = json.optInt("v", 1),
                familyId = familyId,
                ownerUid = ownerUid,
                inviteId = inviteId,
                secretHex = secretHex,
                role = role,
                familyName = json.optString("n", "FamilyGuard Workspace").take(80),
                expiresAtMs = json.optLong("e", 0L),
                projectId = json.optString("p", CloudSyncClient.DEFAULT_PROJECT_ID).ifBlank { CloudSyncClient.DEFAULT_PROJECT_ID },
                databaseId = json.optString("d", CloudSyncClient.DEFAULT_DATABASE_ID).ifBlank { CloudSyncClient.DEFAULT_DATABASE_ID }
            )
        }
    }
}

data class CloudGuardianMember(
    val uid: String,
    val familyId: String,
    val ownerUid: String,
    val displayName: String,
    val role: String,
    val status: String,
    val invitedBy: String,
    val invitationId: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val revokedAtMs: Long = 0L
) {
    val capabilities: GuardianRoleCapabilities
        get() = GuardianRoleCapabilities(role = role, status = status)
}

data class CloudGuardianInvitation(
    val inviteId: String,
    val familyId: String,
    val ownerUid: String,
    val invitedBy: String,
    val role: String,
    val status: String,
    val targetEmailHint: String = "",
    val claimedByUid: String = "",
    val expiresAtMs: Long = 0L,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val claimedAtMs: Long = 0L,
    val revokedAtMs: Long = 0L
)

data class GuardianInviteIssueResult(
    val success: Boolean,
    val payload: GuardianInvitePayload? = null,
    val invitation: CloudGuardianInvitation? = null,
    val refreshedSession: ParentCloudSession? = null,
    val message: String = ""
)

data class GuardianInviteAcceptResult(
    val success: Boolean,
    val member: CloudGuardianMember? = null,
    val familyId: String = "",
    val ownerUid: String = "",
    val role: String = "",
    val message: String = ""
)

data class GuardianMembersFetchResult(
    val success: Boolean,
    val members: List<CloudGuardianMember> = emptyList(),
    val refreshedSession: ParentCloudSession? = null,
    val message: String = ""
)

data class GuardianInvitationsFetchResult(
    val success: Boolean,
    val invitations: List<CloudGuardianInvitation> = emptyList(),
    val refreshedSession: ParentCloudSession? = null,
    val message: String = ""
)

data class GuardianMembershipVerifyResult(
    val active: Boolean,
    val revoked: Boolean = false,
    val role: String = "",
    val status: String = "",
    val capabilities: GuardianRoleCapabilities = GuardianRoleCapabilities("", "REVOKED"),
    val refreshedSession: ParentCloudSession? = null,
    val message: String = ""
)
