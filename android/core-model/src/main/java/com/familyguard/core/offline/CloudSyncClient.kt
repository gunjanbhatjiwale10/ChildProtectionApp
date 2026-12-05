/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 — Zero-Cost Firebase Starter Tier Auth & Firestore REST Client.
 */
package com.familyguard.core.offline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class CloudPolicyFetchResult(
    val success: Boolean,
    val policy: OfflinePolicySnapshot? = null,
    val guardianPinHash: String? = null,
    val refreshedToken: String? = null,
    val refreshedRefreshToken: String? = null,
    val refreshedExpiresAtMs: Long = 0L,
    val message: String = ""
)

data class CloudSyncResult(
    val success: Boolean,
    val statusCode: Int = 0,
    val revoked: Boolean = false,
    val refreshedToken: String? = null,
    val refreshedRefreshToken: String? = null,
    val refreshedExpiresAtMs: Long = 0L,
    val message: String = ""
)

data class AuthTokenResult(
    val success: Boolean,
    val uid: String = "",
    val idToken: String = "",
    val refreshToken: String = "",
    val expiresAtMs: Long = 0L,
    val email: String = "",
    val emailVerified: Boolean = false,
    val errorCode: String = "",
    val message: String = ""
)

data class GuardianBootstrapResult(
    val success: Boolean,
    val session: ParentCloudSession? = null,
    val emailVerificationRequired: Boolean = false,
    val pilotInvitationRequired: Boolean = false,
    val invalidAgeBand: Boolean = false,
    val multipleLegacyFamiliesDetected: Boolean = false,
    val legacyFamilyIds: List<String> = emptyList(),
    val message: String = ""
)

data class FeedbackHistoryFetchResult(
    val success: Boolean,
    val items: List<FeedbackRecord> = emptyList(),
    val refreshedSession: ParentCloudSession? = null,
    val message: String = ""
)

data class PairingSessionIssueResult(
    val success: Boolean,
    val payload: ChildPairingPayload? = null,
    val refreshedSession: ParentCloudSession? = null,
    val message: String = ""
)

data class PairingClaimResult(
    val success: Boolean,
    val childSession: ChildDeviceCloudSession? = null,
    val anonymousAuthDisabled: Boolean = false,
    val message: String = ""
)

data class PolicyPublishResult(
    val success: Boolean,
    val conflictDetected: Boolean = false,
    val remotePolicy: OfflinePolicySnapshot? = null,
    val refreshedSession: ParentCloudSession? = null,
    val message: String = ""
)

data class PolicyHistoryFetchResult(
    val success: Boolean,
    val history: List<PolicyHistoryEntry> = emptyList(),
    val refreshedSession: ParentCloudSession? = null,
    val message: String = ""
)

data class FamilyDevicesFetchResult(
    val success: Boolean,
    val devices: List<CloudDeviceStatus> = emptyList(),
    val refreshedSession: ParentCloudSession? = null,
    val message: String = ""
)

data class GuardianSecurityFetchResult(
    val success: Boolean,
    val exists: Boolean = false,
    val guardianPinHash: String = "",
    val kdfAlgorithm: String = "",
    val migrationVersion: Int = 0,
    val refreshedSession: ParentCloudSession? = null,
    val message: String = ""
)

data class GuardianPinMigrationResult(
    val success: Boolean,
    val securityDocConfirmed: Boolean = false,
    val cleanedChildIds: List<String> = emptyList(),
    val refreshedSession: ParentCloudSession? = null,
    val message: String = ""
)

data class FamilyRequestsFetchResult(
    val success: Boolean,
    val requests: List<OfflineExtraTimeRequest> = emptyList(),
    val refreshedSession: ParentCloudSession? = null,
    val message: String = ""
)

data class ChildRequestsFetchResult(
    val success: Boolean,
    val requests: List<OfflineExtraTimeRequest> = emptyList(),
    val refreshedToken: String? = null,
    val refreshedRefreshToken: String? = null,
    val refreshedExpiresAtMs: Long = 0L,
    val message: String = ""
)

data class CloudDiagnosticCheckItem(
    val id: String,
    val label: String,
    val status: String, // PASS, WARN, FAIL
    val detail: String,
    val fixHint: String = ""
)

/**
 * Renewable HTTPS Firebase Auth REST + Firestore REST v1 client for FamilyGuard v3.0 P0.
 * - Strictly Firebase Starter Tier zero-cost (no Cloud Functions, no paid services).
 * - Parent Mode authenticates directly in-app (Email/Password + verified email, or FGPARENT2: QR),
 *   publishes ECDSA P-256 signed policies with conflict preconditions, issues 256-bit FGCHILD30
 *   pairing credentials directly, and supports verifiable family deletion.
 * - Child Mode claims FGCHILD30/FGCHILD21 sessions with its own isolated Anonymous Firebase UID.
 */
object CloudSyncClient {

    private const val TIMEOUT_MS = 9000
    private const val REFRESH_BUFFER_MS = 180_000L
    const val AGENT_VERSION = "v3.1.0"

    // Default Firebase Starter Tier configuration matching firebase-applet-config.json
    const val DEFAULT_PROJECT_ID = "steam-tine-083d0"
    const val DEFAULT_DATABASE_ID = "ai-studio-parentalcontrolp-f972d27d-393b-4202-87ed-02bb6b8b2899"
    const val DEFAULT_API_KEY = "AIzaSyBlO560WDBd5A44ek8Q7H3OTCG2aqgKVmI"

    private const val PROD_FIRESTORE_API_ORIGIN = "https://firestore.googleapis.com"
    private const val PROD_IDENTITY_TOOLKIT_ORIGIN = "https://identitytoolkit.googleapis.com"
    private const val PROD_SECURE_TOKEN_ORIGIN = "https://securetoken.googleapis.com"

    @Volatile var firestoreApiOrigin: String = PROD_FIRESTORE_API_ORIGIN
    @Volatile var identityToolkitOrigin: String = PROD_IDENTITY_TOOLKIT_ORIGIN
    @Volatile var secureTokenOrigin: String = PROD_SECURE_TOKEN_ORIGIN

    /**
     * Points REST calls at local Firebase Auth & Firestore Emulators for automated integration tests.
     * Production defaults remain untouched unless explicitly configured by a test harness.
     */
    fun configureEmulators(host: String = "127.0.0.1", firestorePort: Int = 8080, authPort: Int = 9099) {
        firestoreApiOrigin = "http://$host:$firestorePort"
        identityToolkitOrigin = "http://$host:$authPort/identitytoolkit.googleapis.com"
        secureTokenOrigin = "http://$host:$authPort/securetoken.googleapis.com"
    }

    fun resetToProductionEndpoints() {
        firestoreApiOrigin = PROD_FIRESTORE_API_ORIGIN
        identityToolkitOrigin = PROD_IDENTITY_TOOLKIT_ORIGIN
        secureTokenOrigin = PROD_SECURE_TOKEN_ORIGIN
    }

    private fun docPath(projectId: String, databaseId: String, relative: String): String =
        "projects/$projectId/databases/$databaseId/documents/$relative"

    private fun baseUrl(projectId: String, databaseId: String): String =
        "$firestoreApiOrigin/v1/projects/$projectId/databases/$databaseId/documents"

    // -------------------------------------------------------------------------
    // Rev 1.2 In-App Guardian Auth REST (Zero Web Console Prerequisite)
    // -------------------------------------------------------------------------

    suspend fun signUpGuardianWithEmail(
        email: String,
        password: String,
        apiKey: String = DEFAULT_API_KEY
    ): AuthTokenResult = withContext(Dispatchers.IO) {
        try {
            val url = URL("$identityToolkitOrigin/v1/accounts:signUp?key=$apiKey")
            val payload = JSONObject()
                .put("email", email.trim())
                .put("password", password)
                .put("returnSecureToken", true)
                .toString()
            val (code, body) = executeRawRequest(url, "POST", mapOf("Content-Type" to "application/json"), payload)
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (code in 200..299 && json != null) {
                val uid = json.optString("localId", "")
                val idToken = json.optString("idToken", "")
                val refreshToken = json.optString("refreshToken", "")
                val expiresIn = json.optString("expiresIn", "3600").toLongOrNull() ?: 3600L
                if (uid.isNotBlank() && idToken.isNotBlank()) {
                    // Trigger email verification link immediately so Firestore verified-email rules pass
                    sendGuardianEmailVerification(idToken, apiKey)
                    return@withContext AuthTokenResult(
                        success = true,
                        uid = uid,
                        idToken = idToken,
                        refreshToken = refreshToken,
                        expiresAtMs = System.currentTimeMillis() + (expiresIn * 1000L),
                        email = json.optString("email", email.trim()),
                        emailVerified = false,
                        message = "Guardian account created. Please click the verification link sent to ${email.trim()}."
                    )
                }
            }
            val err = json?.optJSONObject("error")?.optString("message", "HTTP $code") ?: "HTTP $code"
            AuthTokenResult(false, errorCode = err, message = friendlyAuthError(err))
        } catch (t: Throwable) {
            AuthTokenResult(false, errorCode = "NETWORK", message = "Sign-up unreachable (${t.message ?: "offline"})")
        }
    }

    suspend fun signInGuardianWithEmail(
        email: String,
        password: String,
        apiKey: String = DEFAULT_API_KEY
    ): AuthTokenResult = withContext(Dispatchers.IO) {
        try {
            val url = URL("$identityToolkitOrigin/v1/accounts:signInWithPassword?key=$apiKey")
            val payload = JSONObject()
                .put("email", email.trim())
                .put("password", password)
                .put("returnSecureToken", true)
                .toString()
            val (code, body) = executeRawRequest(url, "POST", mapOf("Content-Type" to "application/json"), payload)
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (code in 200..299 && json != null) {
                val uid = json.optString("localId", "")
                val idToken = json.optString("idToken", "")
                val refreshToken = json.optString("refreshToken", "")
                val expiresIn = json.optString("expiresIn", "3600").toLongOrNull() ?: 3600L
                if (uid.isNotBlank() && idToken.isNotBlank()) {
                    val lookup = lookupGuardianAccount(idToken, apiKey)
                    val verified = if (lookup.success) lookup.emailVerified else false
                    return@withContext AuthTokenResult(
                        success = true,
                        uid = uid,
                        idToken = idToken,
                        refreshToken = refreshToken,
                        expiresAtMs = System.currentTimeMillis() + (expiresIn * 1000L),
                        email = json.optString("email", email.trim()),
                        emailVerified = verified,
                        message = if (verified) "Guardian signed in" else "Signed in — email verification required before cloud sync"
                    )
                }
            }
            val err = json?.optJSONObject("error")?.optString("message", "HTTP $code") ?: "HTTP $code"
            AuthTokenResult(false, errorCode = err, message = friendlyAuthError(err))
        } catch (t: Throwable) {
            AuthTokenResult(false, errorCode = "NETWORK", message = "Sign-in unreachable (${t.message ?: "offline"})")
        }
    }

    suspend fun sendGuardianEmailVerification(
        idToken: String,
        apiKey: String = DEFAULT_API_KEY
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            val url = URL("$identityToolkitOrigin/v1/accounts:sendOobCode?key=$apiKey")
            val bodyJson = JSONObject()
                .put("requestType", "VERIFY_EMAIL")
                .put("idToken", idToken)
                .toString()
            val (code, body) = executeRawRequest(url, "POST", mapOf("Content-Type" to "application/json"), bodyJson)
            CloudSyncResult(
                success = code in 200..299,
                statusCode = code,
                message = if (code in 200..299) "Verification email sent" else "Verification email HTTP $code: ${body.take(100)}"
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Verification email offline (${t.message})")
        }
    }

    /**
     * FR-01: In-app Guardian password reset via Firebase Identity Toolkit REST API.
     */
    suspend fun sendGuardianPasswordResetEmail(
        email: String,
        apiKey: String = DEFAULT_API_KEY
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            return@withContext CloudSyncResult(false, message = "Enter a valid Guardian email address first.")
        }
        try {
            val url = URL("$identityToolkitOrigin/v1/accounts:sendOobCode?key=$apiKey")
            val bodyJson = JSONObject()
                .put("requestType", "PASSWORD_RESET")
                .put("email", cleanEmail)
                .toString()
            val (code, body) = executeRawRequest(url, "POST", mapOf("Content-Type" to "application/json"), bodyJson)
            if (code in 200..299) {
                CloudSyncResult(true, statusCode = code, message = "Password reset link sent to $cleanEmail.")
            } else {
                val err = runCatching { JSONObject(body).optJSONObject("error")?.optString("message", "") }.getOrNull().orEmpty()
                CloudSyncResult(false, statusCode = code, message = friendlyAuthError(err.ifBlank { "HTTP_$code" }))
            }
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Password reset unreachable (${t.message ?: "offline"})")
        }
    }

    suspend fun lookupGuardianAccount(
        idToken: String,
        apiKey: String = DEFAULT_API_KEY
    ): AuthTokenResult = withContext(Dispatchers.IO) {
        try {
            val url = URL("$identityToolkitOrigin/v1/accounts:lookup?key=$apiKey")
            val payload = JSONObject().put("idToken", idToken).toString()
            val (code, body) = executeRawRequest(url, "POST", mapOf("Content-Type" to "application/json"), payload)
            val json = runCatching { JSONObject(body) }.getOrNull()
            val user = json?.optJSONArray("users")?.optJSONObject(0)
            if (code in 200..299 && user != null) {
                AuthTokenResult(
                    success = true,
                    uid = user.optString("localId", ""),
                    idToken = idToken,
                    email = user.optString("email", ""),
                    emailVerified = user.optBoolean("emailVerified", false),
                    message = "Account checked"
                )
            } else {
                AuthTokenResult(false, errorCode = "HTTP_$code", message = "Account lookup HTTP $code")
            }
        } catch (t: Throwable) {
            AuthTokenResult(false, errorCode = "NETWORK", message = "Lookup offline (${t.message})")
        }
    }

    /**
     * Phase 2 — Atomic Family Bootstrap & Owner Uniqueness.
     *
     * 1) Checks deterministic /guardianFamilyIndex/{uid} first.
     * 2) If absent, runs one-time v3.0 grandfathering reconciliation (limit: 2):
     *    - 1 owned family -> atomically creates guardianFamilyIndex/{uid} (GRANDFATHERED_V30) and hydrates it.
     *    - >1 owned families -> HALTS with explicit recovery error (never silently picks the first family).
     *    - 0 owned families -> provisions a fresh v3.1 family in ONE single atomic Firestore :commit
     *      containing pilotInvitations claim + guardianFamilyIndex/{uid} + families/{fid} +
     *      members/{uid} + initial children/{cid} (exact validated ageBand) + initial policies/{pid}.
     * 3) Strictly validates every HTTP status before returning a ParentCloudSession.
     */
    suspend fun bootstrapOrFetchGuardianFamily(
        auth: AuthTokenResult,
        familyName: String,
        childName: String,
        ageBand: String,
        guardianPinHash: String,
        policyPublicKeySpkiB64: String,
        initialPolicySnapshot: OfflinePolicySnapshot? = null,
        projectId: String = DEFAULT_PROJECT_ID,
        databaseId: String = DEFAULT_DATABASE_ID,
        apiKey: String = DEFAULT_API_KEY,
        pilotInvitationCode: String = "",
        privacyNoticeVersion: String = PilotInvitationClaimHelper.PRIVACY_NOTICE_VERSION_V31
    ): GuardianBootstrapResult = withContext(Dispatchers.IO) {
        if (!auth.success || auth.uid.isBlank() || auth.idToken.isBlank()) {
            return@withContext GuardianBootstrapResult(false, message = auth.message.ifBlank { "Guardian authentication required" })
        }
        val deterministicFamilyId = FamilyGovernanceConstants.deterministicFamilyIdForOwner(auth.uid)
        if (!auth.emailVerified) {
            val pendingSession = ParentCloudSession(
                projectId = projectId,
                databaseId = databaseId,
                apiKey = apiKey,
                familyId = deterministicFamilyId,
                familyName = familyName.ifBlank { "My Family" },
                ownerUid = auth.uid,
                childId = "child-primary-01",
                childName = childName.ifBlank { "Child" },
                syncCode = "PENDING",
                hmacSecretHex = OfflineCryptoHelper.generateSecretHex(32),
                guardianPinHash = guardianPinHash,
                refreshToken = auth.refreshToken,
                idToken = auth.idToken,
                idTokenExpiresAtMs = auth.expiresAtMs,
                policyPublicKeySpkiB64 = policyPublicKeySpkiB64,
                email = auth.email,
                emailVerified = false
            )
            return@withContext GuardianBootstrapResult(
                success = false,
                session = pendingSession,
                emailVerificationRequired = true,
                message = "Verify your email (${auth.email}) then tap 'I Verified — Refresh Session' to activate cloud sync."
            )
        }

        val commitUrl = URL("${baseUrl(projectId, databaseId)}:commit")

        suspend fun hydrateExistingFamily(existingFid: String, docObj: JSONObject): GuardianBootstrapResult {
            val fFields = docObj.optJSONObject("fields")
            val existingFamName = fsString(fFields, "familyName") ?: fsString(fFields, "name") ?: familyName
            val existingSyncCode = fsString(fFields, "syncCode") ?: "SYNC31"
            val existingHmac = fsString(fFields, "hmacSecretHex")?.takeIf { it.length >= 32 }
                ?: OfflineCryptoHelper.generateSecretHex(32)
            // Phase 4: Prefer isolated guardianSecurity/{ownerUid} vault; fallback to legacy families/{fid} only during migration
            var existingPin = ""
            try {
                val secUrl = URL("${baseUrl(projectId, databaseId)}/families/$existingFid/guardianSecurity/${auth.uid}")
                val (sCode, sBody) = executeRequest(secUrl, "GET", auth.idToken, null)
                if (sCode == 200) {
                    val sFields = runCatching { JSONObject(sBody).optJSONObject("fields") }.getOrNull()
                    existingPin = fsString(sFields, "guardianPinHash")?.takeIf { it.isNotBlank() } ?: ""
                }
            } catch (_: Throwable) {
            }
            if (existingPin.isBlank()) {
                existingPin = fsString(fFields, "guardianPinHash")?.takeIf { it.isNotBlank() } ?: guardianPinHash
            }
            val remotePubKey = fsString(fFields, "policyPublicKeySpkiB64") ?: ""

            val effectivePubKey = if (policyPublicKeySpkiB64.isNotBlank()) policyPublicKeySpkiB64 else remotePubKey
            if (policyPublicKeySpkiB64.isNotBlank() && remotePubKey != policyPublicKeySpkiB64) {
                val famPath = docPath(projectId, databaseId, "families/$existingFid")
                val patchCommit = JSONObject().put(
                    "writes",
                    JSONArray().put(
                        JSONObject()
                            .put(
                                "update",
                                JSONObject()
                                    .put("name", famPath)
                                    .put(
                                        "fields",
                                        JSONObject()
                                            .put("policyPublicKeySpkiB64", strVal(policyPublicKeySpkiB64))
                                            .put("schemaVersion", intVal(PilotInvitationClaimHelper.SCHEMA_VERSION_V31))
                                    )
                            )
                            .put(
                                "updateMask",
                                JSONObject().put(
                                    "fieldPaths",
                                    JSONArray().put("policyPublicKeySpkiB64").put("schemaVersion")
                                )
                            )
                            .put("updateTransforms", JSONArray().put(serverTimeTransform("updatedAt")))
                    )
                ).toString()
                val (pCode, pBody) = executeRequest(commitUrl, "POST", auth.idToken, patchCommit)
                if (pCode !in 200..299) {
                    return GuardianBootstrapResult(
                        success = false,
                        message = "Failed to sync Guardian public key (${friendlyFirestoreError(pCode, pBody)})"
                    )
                }
            }

            val existingOwnerUid = fsString(fFields, "ownerUid")?.takeIf { it.isNotBlank() } ?: auth.uid
            var resolvedChildId = "child-primary-01"
            var resolvedChildName = childName.ifBlank { "Child" }
            val provisionalSession = ParentCloudSession(
                projectId = projectId,
                databaseId = databaseId,
                apiKey = apiKey,
                familyId = existingFid,
                familyName = existingFamName,
                ownerUid = existingOwnerUid,
                childId = resolvedChildId,
                childName = resolvedChildName,
                syncCode = existingSyncCode,
                hmacSecretHex = existingHmac,
                guardianPinHash = existingPin,
                refreshToken = auth.refreshToken,
                idToken = auth.idToken,
                idTokenExpiresAtMs = auth.expiresAtMs,
                policyPublicKeySpkiB64 = effectivePubKey,
                email = auth.email,
                emailVerified = true
            )
            val rosterRes = fetchFamilyChildren(provisionalSession, pageSize = 25, maxPages = 10)
            val primaryChild = rosterRes.children.firstOrNull {
                it.status != FamilyGovernanceConstants.CHILD_ARCHIVED
            } ?: rosterRes.children.firstOrNull()
            if (primaryChild != null) {
                resolvedChildId = primaryChild.childId
                resolvedChildName = primaryChild.displayName
            }

            val session = provisionalSession.copy(
                childId = resolvedChildId,
                childName = resolvedChildName
            )
            return GuardianBootstrapResult(
                success = true,
                session = session,
                message = "Connected to existing family '$existingFamName' ($existingFid)"
            )
        }

        try {
            // Step 1: Deterministic ownership index lookup (/guardianFamilyIndex/{uid})
            val indexUrl = URL("${baseUrl(projectId, databaseId)}/guardianFamilyIndex/${auth.uid}")
            val (idxCode, idxBody) = executeRequest(indexUrl, "GET", auth.idToken, null)
            when {
                idxCode == 200 -> {
                    val idxFields = runCatching { JSONObject(idxBody).optJSONObject("fields") }.getOrNull()
                    val indexedFamilyId = fsString(idxFields, "familyId")?.trim().orEmpty()
                    if (indexedFamilyId.isBlank()) {
                        return@withContext GuardianBootstrapResult(
                            success = false,
                            message = "Corrupted guardianFamilyIndex record for ${auth.uid}. Manual recovery required."
                        )
                    }
                    val famGetUrl = URL("${baseUrl(projectId, databaseId)}/families/$indexedFamilyId")
                    val (fCode, fBody) = executeRequest(famGetUrl, "GET", auth.idToken, null)
                    if (fCode == 200) {
                        val famDoc = runCatching { JSONObject(fBody) }.getOrNull()
                            ?: return@withContext GuardianBootstrapResult(false, message = "Invalid family response payload")
                        return@withContext hydrateExistingFamily(indexedFamilyId, famDoc)
                    }
                    return@withContext GuardianBootstrapResult(
                        success = false,
                        message = if (fCode == 404) {
                            "Ownership index points to missing family '$indexedFamilyId'. Contact pilot support before creating a new family."
                        } else {
                            friendlyFirestoreError(fCode, fBody)
                        }
                    )
                }

                idxCode != 404 -> {
                    return@withContext GuardianBootstrapResult(
                        success = false,
                        message = "Unable to verify guardian ownership index (${friendlyFirestoreError(idxCode, idxBody)})"
                    )
                }
            }

            // Step 1b: One-time safe v3.0 Grandfathering reconciliation (limit: 2 to detect anomalies)
            val queryUrl = URL("${baseUrl(projectId, databaseId)}:runQuery")
            val queryBody = JSONObject().put(
                "structuredQuery",
                JSONObject()
                    .put("from", JSONArray().put(JSONObject().put("collectionId", "families")))
                    .put(
                        "where",
                        JSONObject().put(
                            "fieldFilter",
                            JSONObject()
                                .put("field", JSONObject().put("fieldPath", "ownerUid"))
                                .put("op", "EQUAL")
                                .put("value", strVal(auth.uid))
                        )
                    )
                    .put("limit", 2)
            ).toString()

            val (qCode, qBody) = executeRequest(queryUrl, "POST", auth.idToken, queryBody)
            if (qCode !in 200..299) {
                return@withContext GuardianBootstrapResult(
                    success = false,
                    message = "Unable to check existing family workspaces (${friendlyFirestoreError(qCode, qBody)})"
                )
            }

            val arr = runCatching { JSONArray(qBody) }.getOrNull() ?: JSONArray()
            val legacyDocs = mutableListOf<Pair<String, JSONObject>>()
            for (i in 0 until arr.length()) {
                val docObj = arr.optJSONObject(i)?.optJSONObject("document") ?: continue
                val fid = docObj.optString("name", "").substringAfterLast('/').trim()
                if (fid.isNotBlank()) legacyDocs.add(fid to docObj)
            }

            if (legacyDocs.size > 1) {
                val ids = legacyDocs.map { it.first }
                return@withContext GuardianBootstrapResult(
                    success = false,
                    multipleLegacyFamiliesDetected = true,
                    legacyFamilyIds = ids,
                    message = "Multiple legacy family workspaces detected (${ids.joinToString(", ")}). Automatic selection is blocked to prevent data loss — contact pilot support to reconcile your account."
                )
            }

            if (legacyDocs.size == 1) {
                val (existingFid, existingDoc) = legacyDocs.first()
                val idxPath = docPath(projectId, databaseId, "guardianFamilyIndex/${auth.uid}")
                val grandfatherCommit = JSONObject().put(
                    "writes",
                    JSONArray().put(
                        JSONObject()
                            .put(
                                "update",
                                JSONObject()
                                    .put("name", idxPath)
                                    .put(
                                        "fields",
                                        JSONObject()
                                            .put("ownerUid", strVal(auth.uid))
                                            .put("familyId", strVal(existingFid))
                                            .put("bootstrapMode", strVal(FamilyGovernanceConstants.BOOTSTRAP_GRANDFATHERED_V30))
                                    )
                            )
                            .put("currentDocument", JSONObject().put("exists", false))
                            .put(
                                "updateTransforms",
                                JSONArray()
                                    .put(serverTimeTransform("createdAt"))
                                    .put(serverTimeTransform("updatedAt"))
                            )
                    )
                ).toString()
                val (gCode, gBody) = executeRequest(commitUrl, "POST", auth.idToken, grandfatherCommit)
                if (gCode !in 200..299) {
                    // Check for benign concurrent grandfathering race on the exact same familyId
                    val (reCode, reBody) = executeRequest(indexUrl, "GET", auth.idToken, null)
                    val reFid = if (reCode == 200) {
                        fsString(runCatching { JSONObject(reBody).optJSONObject("fields") }.getOrNull(), "familyId")
                    } else null
                    if (reFid != existingFid) {
                        return@withContext GuardianBootstrapResult(
                            success = false,
                            message = "Failed to bind v3.0 ownership index (${friendlyFirestoreError(gCode, gBody)})"
                        )
                    }
                }
                return@withContext hydrateExistingFamily(existingFid, existingDoc)
            }

            // Step 2: New v3.1 family enrollment — strictly validate ageBand first (never silently coerce)
            val validatedAgeBand = ChildAgeBand.requireValidOrNull(ageBand)
                ?: return@withContext GuardianBootstrapResult(
                    success = false,
                    invalidAgeBand = true,
                    message = "Invalid child age band '$ageBand'. Select one of: UNDER_9, 9_TO_12, 13_TO_15, 16_PLUS."
                )

            val isBootstrappedOwner = auth.email.trim().equals("gunjan.bhatjiwale@gmail.com", ignoreCase = true)
            val invitePair = if (pilotInvitationCode.isNotBlank()) {
                PilotInvitationClaimHelper.deriveDocIdAndHash(pilotInvitationCode)
                    ?: return@withContext GuardianBootstrapResult(
                        success = false,
                        pilotInvitationRequired = true,
                        message = "Invalid Pilot Invitation Code format. Enter the full code provided by your pilot administrator (e.g., FG31-XXXX-XXXX-XXXX)."
                    )
            } else {
                if (!isBootstrappedOwner) {
                    return@withContext GuardianBootstrapResult(
                        success = false,
                        pilotInvitationRequired = true,
                        message = "Pilot Invitation Code required to create a new FamilyGuard™ v3.1 family workspace."
                    )
                }
                null
            }

            val newFamilyId = deterministicFamilyId
            val newChildId = "child-primary-01"
            val newPolicyId = FamilyGovernanceConstants.deterministicInitialPolicyId(newChildId)
            val newSyncCode = OfflineCryptoHelper.generateSixDigitCode()
            val newHmac = OfflineCryptoHelper.generateSecretHex(32)
            val safeFamilyName = familyName.ifBlank { "My FamilyGuard" }.take(80)
            val safeChildName = childName.ifBlank { "Child Device" }.take(60)
            val safeOwnerName = auth.email.substringBefore('@').ifBlank { "Guardian" }.take(80)
            val bootstrapMode = if (invitePair != null) {
                FamilyGovernanceConstants.BOOTSTRAP_PILOT
            } else {
                FamilyGovernanceConstants.BOOTSTRAP_ADMIN
            }

            val basePolicy = initialPolicySnapshot ?: OfflinePolicySnapshot(
                version = 1,
                familyId = newFamilyId,
                childId = newChildId,
                guardianPinHash = ""
            )
            val initialPolicy = basePolicy.copy(
                version = 1,
                familyId = newFamilyId,
                childId = newChildId,
                guardianPinHash = ""
            ).signAsymmetric(newHmac, actor = "PARENT_ANDROID")

            val idxPath = docPath(projectId, databaseId, "guardianFamilyIndex/${auth.uid}")
            val famPath = docPath(projectId, databaseId, "families/$newFamilyId")
            val guardianSecPath = docPath(projectId, databaseId, "families/$newFamilyId/guardianSecurity/${auth.uid}")
            val memberPath = docPath(projectId, databaseId, "families/$newFamilyId/members/${auth.uid}")
            val childPath = docPath(projectId, databaseId, "families/$newFamilyId/children/$newChildId")
            val policyPath = docPath(projectId, databaseId, "families/$newFamilyId/policies/$newPolicyId")

            val idxFields = JSONObject()
                .put("ownerUid", strVal(auth.uid))
                .put("familyId", strVal(newFamilyId))
                .put("bootstrapMode", strVal(bootstrapMode))

            val famFields = JSONObject()
                .put("ownerUid", strVal(auth.uid))
                .put("familyName", strVal(safeFamilyName))
                .put("guardianDisplayName", strVal(safeOwnerName))
                .put("status", strVal(FamilyGovernanceConstants.FAMILY_ACTIVE))
                .put("dpdpConsentAccepted", boolVal(true))
                .put("dpdpConsentVersion", strVal("DPDP-2023-v3.1"))
                .put("privacyNoticeVersion", strVal(privacyNoticeVersion.take(32)))
                .put("guardianPinHash", strVal(guardianPinHash))
                .put("syncCode", strVal(newSyncCode))
                .put("hmacSecretHex", strVal(newHmac))
                .put("policyPublicKeySpkiB64", strVal(policyPublicKeySpkiB64))
                .put("schemaVersion", intVal(PilotInvitationClaimHelper.SCHEMA_VERSION_V31))
                .put("planTier", strVal("FREE_STARTER"))
            if (invitePair != null) {
                famFields.put("pilotInvitationId", strVal(invitePair.first))
            }

            val memberFields = JSONObject()
                .put("familyId", strVal(newFamilyId))
                .put("ownerUid", strVal(auth.uid))
                .put("uid", strVal(auth.uid))
                .put("displayName", strVal(safeOwnerName))
                .put("role", strVal(FamilyGovernanceConstants.ROLE_PRIMARY_GUARDIAN))
                .put("status", strVal("ACTIVE"))
                .put("invitedBy", strVal(auth.uid))

            val childFields = JSONObject()
                .put("familyId", strVal(newFamilyId))
                .put("ownerUid", strVal(auth.uid))
                .put("displayName", strVal(safeChildName))
                .put("ageBand", strVal(validatedAgeBand))
                .put("avatarId", strVal("avatar_default"))
                .put("status", strVal(FamilyGovernanceConstants.CHILD_ACTIVE))
                .put("policyVersion", intVal(1))
                .put("dailyTotalLimitMinutes", intVal(initialPolicy.dailyTotalLimitMinutes.coerceIn(15, 720)))
                .put("instantLockActive", boolVal(initialPolicy.instantLockActive))
                .put("instantLockReason", strVal((initialPolicy.instantLockReason ?: "").take(120)))
                .put("bedtimeEnabled", boolVal(initialPolicy.bedtimeEnabled))
                .put("bedtimeWeekdayStart", strVal(initialPolicy.bedtimeWeekdayStart))
                .put("bedtimeWeekdayEnd", strVal(initialPolicy.bedtimeWeekdayEnd))
                .put("bedtimeWeekendStart", strVal(initialPolicy.bedtimeWeekendStart))
                .put("bedtimeWeekendEnd", strVal(initialPolicy.bedtimeWeekendEnd))
                .put("categoryLimits", buildCategoryLimitsValue(initialPolicy.categoryLimits))
                .put("appRules", buildAppRulesValue(initialPolicy.appRules))
                .put("blockedDomains", buildStringArrayValue(initialPolicy.customBlockedDomains))
                .put("allowedDomains", buildStringArrayValue(initialPolicy.customAllowedDomains))
                .put("vpnFilterEnabled", boolVal(initialPolicy.vpnFilterEnabled))
                .put("activeBonusMinutes", intVal(0))
                .put("activeBonusExpiresAtMs", intVal(0))
                .put("policyChecksum", strVal(initialPolicy.policyChecksum.take(64)))
                .put("policySignature", strVal(initialPolicy.policySignature.take(256)))
                .put("policyAlgorithm", strVal(initialPolicy.policyAlgorithm))
                .put("publishedByActor", strVal("PARENT_ANDROID"))
                .put("schemaVersion", intVal(PilotInvitationClaimHelper.SCHEMA_VERSION_V31))

            val policyFields = JSONObject()
                .put("familyId", strVal(newFamilyId))
                .put("ownerUid", strVal(auth.uid))
                .put("childId", strVal(newChildId))
                .put("version", intVal(1))
                .put("summary", strVal("Initial $validatedAgeBand policy (${initialPolicy.dailyTotalLimitMinutes.coerceIn(15, 720)}m/day)"))
                .put("publishedByActor", strVal("PARENT_ANDROID"))
                .put("rollbackFromVersion", intVal(0))
                .put("policyChecksum", strVal(initialPolicy.policyChecksum.take(64)))
                .put("policySignature", strVal(initialPolicy.policySignature.take(256)))
                .put("policyAlgorithm", strVal(initialPolicy.policyAlgorithm))
                .put("schemaVersion", intVal(PilotInvitationClaimHelper.SCHEMA_VERSION_V31))
                .put("dailyTotalLimitMinutes", intVal(initialPolicy.dailyTotalLimitMinutes.coerceIn(15, 720)))
                .put("instantLockActive", boolVal(initialPolicy.instantLockActive))
                .put("bedtimeEnabled", boolVal(initialPolicy.bedtimeEnabled))
                .put("bedtimeWeekdayStart", strVal(initialPolicy.bedtimeWeekdayStart))
                .put("bedtimeWeekdayEnd", strVal(initialPolicy.bedtimeWeekdayEnd))
                .put("bedtimeWeekendStart", strVal(initialPolicy.bedtimeWeekendStart))
                .put("bedtimeWeekendEnd", strVal(initialPolicy.bedtimeWeekendEnd))
                .put("categoryLimits", buildCategoryLimitsValue(initialPolicy.categoryLimits))
                .put("appRules", buildAppRulesValue(initialPolicy.appRules))
                .put("blockedDomains", buildStringArrayValue(initialPolicy.customBlockedDomains))
                .put("allowedDomains", buildStringArrayValue(initialPolicy.customAllowedDomains))
                .put("vpnFilterEnabled", boolVal(initialPolicy.vpnFilterEnabled))

            // SINGLE ATOMIC COMMIT: pilotInvitation claim + guardianFamilyIndex + family + primary member + initial child + initial policy v1
            val atomicWrites = JSONArray()
            if (invitePair != null) {
                val (invDocId, invHash) = invitePair
                val invPath = docPath(projectId, databaseId, "pilotInvitations/$invDocId")
                val invFields = JSONObject()
                    .put("status", strVal("CLAIMED"))
                    .put("claimProof", strVal(invHash))
                    .put("claimedByUid", strVal(auth.uid))
                    .put("claimedFamilyId", strVal(newFamilyId))
                atomicWrites.put(
                    JSONObject()
                        .put("update", JSONObject().put("name", invPath).put("fields", invFields))
                        .put(
                            "updateMask",
                            JSONObject().put(
                                "fieldPaths",
                                JSONArray()
                                    .put("status")
                                    .put("claimProof")
                                    .put("claimedByUid")
                                    .put("claimedFamilyId")
                            )
                        )
                        .put("currentDocument", JSONObject().put("exists", true))
                        .put(
                            "updateTransforms",
                            JSONArray()
                                .put(serverTimeTransform("claimedAt"))
                                .put(serverTimeTransform("updatedAt"))
                        )
                )
            }
            atomicWrites.put(
                JSONObject()
                    .put("update", JSONObject().put("name", idxPath).put("fields", idxFields))
                    .put("currentDocument", JSONObject().put("exists", false))
                    .put(
                        "updateTransforms",
                        JSONArray()
                            .put(serverTimeTransform("createdAt"))
                            .put(serverTimeTransform("updatedAt"))
                    )
            )
            atomicWrites.put(
                JSONObject()
                    .put("update", JSONObject().put("name", famPath).put("fields", famFields))
                    .put("currentDocument", JSONObject().put("exists", false))
                    .put(
                        "updateTransforms",
                        JSONArray()
                            .put(serverTimeTransform("consentTimestamp"))
                            .put(serverTimeTransform("createdAt"))
                            .put(serverTimeTransform("updatedAt"))
                    )
            )
            if (guardianPinHash.length >= 64) {
                val kdfAlgo = if (guardianPinHash.startsWith("pbkdf2_sha256$")) "PBKDF2_HMAC_SHA256" else "SHA256_LEGACY"
                val secFields = JSONObject()
                    .put("familyId", strVal(newFamilyId))
                    .put("ownerUid", strVal(auth.uid))
                    .put("guardianUid", strVal(auth.uid))
                    .put("guardianPinHash", strVal(guardianPinHash))
                    .put("kdfAlgorithm", strVal(kdfAlgo))
                    .put("migrationVersion", intVal(1))
                atomicWrites.put(
                    JSONObject()
                        .put("update", JSONObject().put("name", guardianSecPath).put("fields", secFields))
                        .put("currentDocument", JSONObject().put("exists", false))
                        .put(
                            "updateTransforms",
                            JSONArray()
                                .put(serverTimeTransform("createdAt"))
                                .put(serverTimeTransform("updatedAt"))
                        )
                )
            }
            atomicWrites.put(
                JSONObject()
                    .put("update", JSONObject().put("name", memberPath).put("fields", memberFields))
                    .put("currentDocument", JSONObject().put("exists", false))
                    .put(
                        "updateTransforms",
                        JSONArray()
                            .put(serverTimeTransform("createdAt"))
                            .put(serverTimeTransform("updatedAt"))
                    )
            )
            atomicWrites.put(
                JSONObject()
                    .put("update", JSONObject().put("name", childPath).put("fields", childFields))
                    .put("currentDocument", JSONObject().put("exists", false))
                    .put(
                        "updateTransforms",
                        JSONArray()
                            .put(serverTimeTransform("createdAt"))
                            .put(serverTimeTransform("updatedAt"))
                    )
            )
            atomicWrites.put(
                JSONObject()
                    .put("update", JSONObject().put("name", policyPath).put("fields", policyFields))
                    .put("currentDocument", JSONObject().put("exists", false))
                    .put(
                        "updateTransforms",
                        JSONArray().put(serverTimeTransform("createdAt"))
                    )
            )

            val (code, body) = executeRequest(commitUrl, "POST", auth.idToken, JSONObject().put("writes", atomicWrites).toString())
            if (code !in 200..299) {
                val msg = if ((code == 403 || code == 404) && invitePair != null) {
                    "Pilot Invitation Code was rejected (invalid, already claimed, revoked, expired, or account already owns a family). Verify your code with the pilot administrator."
                } else {
                    friendlyFirestoreError(code, body)
                }
                return@withContext GuardianBootstrapResult(
                    success = false,
                    pilotInvitationRequired = invitePair != null && (code == 403 || code == 404),
                    message = msg
                )
            }

            val session = ParentCloudSession(
                projectId = projectId,
                databaseId = databaseId,
                apiKey = apiKey,
                familyId = newFamilyId,
                familyName = safeFamilyName,
                ownerUid = auth.uid,
                childId = newChildId,
                childName = safeChildName,
                syncCode = newSyncCode,
                hmacSecretHex = newHmac,
                guardianPinHash = guardianPinHash,
                refreshToken = auth.refreshToken,
                idToken = auth.idToken,
                idTokenExpiresAtMs = auth.expiresAtMs,
                policyPublicKeySpkiB64 = policyPublicKeySpkiB64,
                email = auth.email,
                emailVerified = true
            )
            GuardianBootstrapResult(true, session = session, message = "Provisioned family '$safeFamilyName' ($validatedAgeBand) atomically from Parent Mode")
        } catch (t: Throwable) {
            GuardianBootstrapResult(false, message = "Family bootstrap offline (${t.message ?: "network"})")
        }
    }

    private fun friendlyAuthError(code: String): String = when {
        code.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ||
            code.contains("ADMIN_ONLY_OPERATION", ignoreCase = true) ->
            "Email/Password Sign-In is disabled in Firebase Console. Enable Authentication -> Sign-in method -> Email/Password, or import a Web Console QR."
        code.contains("EMAIL_EXISTS", ignoreCase = true) ->
            "An account with this email already exists. Switch to Sign In instead."
        code.contains("INVALID_LOGIN_CREDENTIALS", ignoreCase = true) ||
            code.contains("INVALID_PASSWORD", ignoreCase = true) ||
            code.contains("EMAIL_NOT_FOUND", ignoreCase = true) ->
            "Invalid email or password. Please verify your credentials."
        code.contains("WEAK_PASSWORD", ignoreCase = true) ->
            "Password must be at least 6 characters."
        code.contains("TOO_MANY_ATTEMPTS", ignoreCase = true) ->
            "Too many sign-in attempts. Please wait briefly before retrying."
        else -> "Guardian auth error: $code"
    }

    private fun friendlyFirestoreError(code: Int, body: String): String = when {
        code == 429 || body.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ->
            "Firebase Starter Tier daily quota reached (HTTP 429). Encrypted LAN sync remains active; cloud sync will auto-resume when quota resets."
        code == 403 ->
            "Cloud access denied (HTTP 403). Verify your Guardian email is confirmed and rules are active."
        else -> "Cloud HTTP $code: ${body.take(140)}"
    }

    // -------------------------------------------------------------------------
    // Firebase Auth REST: Anonymous Sign-In & Renewable Refresh Token Exchange
    // -------------------------------------------------------------------------

    suspend fun signInAnonymously(apiKey: String): AuthTokenResult = withContext(Dispatchers.IO) {
        try {
            val url = URL("$identityToolkitOrigin/v1/accounts:signUp?key=$apiKey")
            val (code, body) = executeRawRequest(
                url = url,
                method = "POST",
                headers = mapOf("Content-Type" to "application/json"),
                body = "{\"returnSecureToken\":true}"
            )
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (code in 200..299 && json != null) {
                val uid = json.optString("localId", "")
                val idToken = json.optString("idToken", "")
                val refreshToken = json.optString("refreshToken", "")
                val expiresIn = json.optString("expiresIn", "3600").toLongOrNull() ?: 3600L
                if (uid.isNotBlank() && idToken.isNotBlank() && refreshToken.isNotBlank()) {
                    return@withContext AuthTokenResult(
                        success = true,
                        uid = uid,
                        idToken = idToken,
                        refreshToken = refreshToken,
                        expiresAtMs = System.currentTimeMillis() + (expiresIn * 1000L),
                        message = "Isolated Child device identity provisioned"
                    )
                }
            }
            val errMsg = json?.optJSONObject("error")?.optString("message", "HTTP $code") ?: "HTTP $code"
            val friendly = if (errMsg.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ||
                errMsg.contains("ADMIN_ONLY_OPERATION", ignoreCase = true)
            ) {
                "Anonymous Sign-In is disabled in Firebase Console. Enable Authentication -> Sign-in method -> Anonymous for isolated Child cloud pairing, or use encrypted LAN sync."
            } else {
                "Child auth failed: $errMsg"
            }
            AuthTokenResult(false, errorCode = errMsg, message = friendly)
        } catch (t: Throwable) {
            AuthTokenResult(false, errorCode = "NETWORK", message = "Cloud unreachable (${t.message ?: "offline"})")
        }
    }

    suspend fun refreshFirebaseIdToken(apiKey: String, refreshToken: String): AuthTokenResult =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank() || refreshToken.isBlank()) {
                return@withContext AuthTokenResult(false, errorCode = "NO_REFRESH_TOKEN", message = "Missing refresh token")
            }
            try {
                val url = URL("$secureTokenOrigin/v1/token?key=$apiKey")
                val form = "grant_type=refresh_token&refresh_token=${URLEncoder.encode(refreshToken, "UTF-8")}"
                val (code, body) = executeRawRequest(
                    url = url,
                    method = "POST",
                    headers = mapOf("Content-Type" to "application/x-www-form-urlencoded"),
                    body = form
                )
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (code in 200..299 && json != null) {
                    val newToken = json.optString("id_token", "")
                    val newRefresh = json.optString("refresh_token", refreshToken)
                    val uid = json.optString("user_id", "")
                    val expiresIn = json.optString("expires_in", "3600").toLongOrNull() ?: 3600L
                    if (newToken.isNotBlank()) {
                        return@withContext AuthTokenResult(
                            success = true,
                            uid = uid,
                            idToken = newToken,
                            refreshToken = newRefresh,
                            expiresAtMs = System.currentTimeMillis() + (expiresIn * 1000L),
                            message = "Token refreshed"
                        )
                    }
                }
                val errMsg = json?.optJSONObject("error")?.optString("message", "HTTP $code") ?: "HTTP $code"
                AuthTokenResult(false, errorCode = errMsg, message = "Token refresh failed ($errMsg)")
            } catch (t: Throwable) {
                AuthTokenResult(false, errorCode = "NETWORK", message = "Token refresh offline (${t.message})")
            }
        }

    suspend fun ensureFreshParentSession(
        session: ParentCloudSession,
        forceRefresh: Boolean = false
    ): ParentCloudSession {
        val now = System.currentTimeMillis()
        if (!forceRefresh && session.idToken.isNotBlank() && session.idTokenExpiresAtMs > now + REFRESH_BUFFER_MS) {
            return session
        }
        if (session.apiKey.isBlank() || session.refreshToken.isBlank()) return session
        val refreshed = refreshFirebaseIdToken(session.apiKey, session.refreshToken)
        return if (refreshed.success) {
            session.copy(
                idToken = refreshed.idToken,
                refreshToken = refreshed.refreshToken,
                idTokenExpiresAtMs = refreshed.expiresAtMs
            )
        } else {
            session
        }
    }

    suspend fun ensureFreshChildSession(
        session: ChildDeviceCloudSession,
        forceRefresh: Boolean = false
    ): ChildDeviceCloudSession {
        val now = System.currentTimeMillis()
        if (!forceRefresh && session.deviceIdToken.isNotBlank() && session.idTokenExpiresAtMs > now + REFRESH_BUFFER_MS) {
            return session
        }
        if (session.apiKey.isBlank() || session.deviceRefreshToken.isBlank()) return session
        val refreshed = refreshFirebaseIdToken(session.apiKey, session.deviceRefreshToken)
        return if (refreshed.success) {
            session.copy(
                deviceIdToken = refreshed.idToken,
                deviceRefreshToken = refreshed.refreshToken,
                idTokenExpiresAtMs = refreshed.expiresAtMs
            )
        } else {
            session
        }
    }

    // -------------------------------------------------------------------------
    // Parent Android v2.1: Pairing Session Issuance, Direct Cloud Policy Publish,
    // Transactional Policy History & Synchronous Device Revocation
    // -------------------------------------------------------------------------

    suspend fun createPairingSession(
        parentSession: ParentCloudSession,
        childId: String,
        childName: String,
        ageBand: String = "9_TO_12",
        policySnapshot: OfflinePolicySnapshot? = null,
        avatarId: String = "avatar_default"
    ): PairingSessionIssueResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val safeChildId = ChildRosterReconciler.buildIdempotentChildId(childId.ifBlank { active.childId.ifBlank { "child-primary-01" } })
            val safeChildName = childName.trim().take(60).ifBlank { active.childName.trim().take(60).ifBlank { "Child" } }
            val sessionId = "pair_${System.currentTimeMillis().toString(36)}_${OfflineCryptoHelper.generateSecretHex(6)}"
            val pairingSecret256Hex = OfflineCryptoHelper.generateSecretHex(32)
            val claimCodeHash = OfflineCryptoHelper.computeV30PairingClaimHash(sessionId, pairingSecret256Hex)
            var expiresAtMs = System.currentTimeMillis() + 15 * 60_000L

            fun buildCommitBody(sess: ParentCloudSession, expMs: Long): String {
                val fullName = docPath(sess.projectId, sess.databaseId, "families/${sess.familyId}/pairingSessions/$sessionId")
                // Phase 6: 6-digit numeric cloud pairing fallback (numericCodeHash) is strictly disabled for the pilot.
                val fields = JSONObject()
                    .put("familyId", strVal(sess.familyId))
                    .put("ownerUid", strVal(sess.ownerUid))
                    .put("childId", strVal(safeChildId))
                    .put("childName", strVal(safeChildName))
                    .put("claimCodeHash", strVal(claimCodeHash))
                    .put("claimProof", strVal(""))
                    .put("status", strVal("OPEN"))
                    .put("pairingProtocol", strVal(ChildPairingPayload.PROTOCOL_V31))
                    .put("createdByUid", strVal(sess.ownerUid))
                    .put("claimedByDeviceUid", strVal(""))
                    .put("claimedDeviceId", strVal(""))
                    .put("expiresAt", timestampVal(expMs))

                return JSONObject().put(
                    "writes",
                    JSONArray().put(
                        JSONObject()
                            .put("update", JSONObject().put("name", fullName).put("fields", fields))
                            .put("currentDocument", JSONObject().put("exists", false))
                            .put(
                                "updateTransforms",
                                JSONArray()
                                    .put(serverTimeTransform("createdAt"))
                                    .put(serverTimeTransform("updatedAt"))
                            )
                    )
                ).toString()
            }

            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            var (code, body) = executeRequest(commitUrl, "POST", active.idToken, buildCommitBody(active, expiresAtMs))
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.idToken, buildCommitBody(active, expiresAtMs))
                code = retry.first
                body = retry.second
            }

            // Auto-heal HTTP 403 (unverified email, stale token, missing child doc in Firestore, or ownerUid mismatch)
            if (code == 403) {
                if (active.refreshToken.isNotBlank()) {
                    active = ensureFreshParentSession(active, forceRefresh = true)
                }
                // Check email verification explicitly so we never return a vague 403 if email isn't verified yet
                val acctCheck = lookupGuardianAccount(active.idToken, active.apiKey)
                if (acctCheck.success && !acctCheck.emailVerified) {
                    return@withContext PairingSessionIssueResult(
                        success = false,
                        refreshedSession = active.copy(emailVerified = false),
                        message = "Guardian email (${active.email.ifBlank { acctCheck.email }}) is not verified yet. Click the verification link in your inbox, then tap Generate QR again."
                    )
                }
                // Sync ownerUid from family doc if present
                try {
                    val famUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}")
                    val (fCode, fBody) = executeRequest(famUrl, "GET", active.idToken, null)
                    if (fCode == 200) {
                        val famOwner = fsString(runCatching { JSONObject(fBody).optJSONObject("fields") }.getOrNull(), "ownerUid")
                        if (!famOwner.isNullOrBlank() && famOwner != active.ownerUid) {
                            active = active.copy(ownerUid = famOwner)
                        }
                    }
                } catch (_: Throwable) {
                }

                // Ensure the selected child profile exists in Firestore (required by pairingSessions create rule)
                try {
                    val childUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/children/$safeChildId")
                    val (cCode, _) = executeRequest(childUrl, "GET", active.idToken, null)
                    if (cCode == 404) {
                        val fallbackPolicy = policySnapshot ?: OfflinePolicySnapshot(
                            familyId = active.familyId,
                            childId = safeChildId,
                            version = 1
                        )
                        val created = createChildProfileInCloud(
                            parentSession = active,
                            childId = safeChildId,
                            displayName = safeChildName,
                            ageBand = ageBand,
                            policy = fallbackPolicy,
                            avatarId = avatarId
                        )
                        created.refreshedSession?.let { active = it }
                    }
                } catch (_: Throwable) {
                }

                expiresAtMs = System.currentTimeMillis() + 14 * 60_000L
                val retry = executeRequest(commitUrl, "POST", active.idToken, buildCommitBody(active, expiresAtMs))
                code = retry.first
                body = retry.second
            }

            if (code in 200..299) {
                val payload = ChildPairingPayload(
                    projectId = active.projectId,
                    databaseId = active.databaseId,
                    apiKey = active.apiKey,
                    familyId = active.familyId,
                    familyName = active.familyName,
                    ownerUid = active.ownerUid,
                    childId = safeChildId,
                    childName = safeChildName,
                    sessionId = sessionId,
                    sixDigitCode = "",
                    hmacSecretHex = active.hmacSecretHex,
                    guardianPinHash = "",
                    expiresAtMillis = expiresAtMs,
                    pairingSecretHex = pairingSecret256Hex,
                    policyPublicKeySpkiB64 = active.policyPublicKeySpkiB64,
                    protocol = ChildPairingPayload.PROTOCOL_V31
                )
                PairingSessionIssueResult(
                    success = true,
                    payload = payload,
                    refreshedSession = active,
                    message = "15-minute single-use 256-bit Child pairing QR created (FGCHILD31)"
                )
            } else {
                PairingSessionIssueResult(false, refreshedSession = active, message = friendlyFirestoreError(code, body))
            }
        } catch (t: Throwable) {
            PairingSessionIssueResult(false, message = "Pairing issue offline (${t.message ?: "network"})")
        }
    }

    /**
     * FR-06: Cancel an active OPEN/PENDING pairing session immediately so it can never be claimed.
     */
    suspend fun cancelPairingSession(
        parentSession: ParentCloudSession,
        sessionId: String
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val safeSid = sessionId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(128)
            val fullName = docPath(active.projectId, active.databaseId, "families/${active.familyId}/pairingSessions/$safeSid")
            val commitBody = JSONObject().put(
                "writes",
                JSONArray().put(
                    JSONObject()
                        .put("update", JSONObject().put("name", fullName).put("fields", JSONObject().put("status", strVal("CANCELLED"))))
                        .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("status")))
                        .put(
                            "updateTransforms",
                            JSONArray()
                                .put(serverTimeTransform("cancelledAt"))
                                .put(serverTimeTransform("updatedAt"))
                        )
                )
            ).toString()
            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            var (code, body) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.idToken, commitBody)
                code = retry.first
                body = retry.second
            }
            CloudSyncResult(
                success = code in 200..299,
                statusCode = code,
                refreshedToken = active.idToken,
                refreshedRefreshToken = active.refreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = if (code in 200..299) "Pairing session cancelled" else friendlyFirestoreError(code, body)
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Cancel pairing offline (${t.message ?: "network"})")
        }
    }

    /**
     * Atomically updates children/{childId} via updateMask AND appends immutable policies/{childId}_v{N}
     * in a single Firestore :commit transaction.
     * Enforces FG30-FR-013 conflict detection when expectedRemoteVersion is supplied and !forceOverwrite.
     */
    suspend fun publishChildPolicy(
        parentSession: ParentCloudSession,
        childId: String,
        displayName: String,
        ageBand: String,
        policy: OfflinePolicySnapshot,
        summary: String,
        rollbackFromVersion: Int = 0,
        expectedRemoteVersion: Int? = null,
        forceOverwrite: Boolean = false
    ): PolicyPublishResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)

            // FG30-FR-013: Precondition conflict detection against remote policyVersion
            if (expectedRemoteVersion != null && !forceOverwrite) {
                val remoteFetch = fetchChildPolicy(active.copy(childId = childId))
                if (remoteFetch.success && remoteFetch.policy != null && remoteFetch.policy.version > expectedRemoteVersion) {
                    return@withContext PolicyPublishResult(
                        success = false,
                        conflictDetected = true,
                        remotePolicy = remoteFetch.policy,
                        refreshedSession = active,
                        message = "Policy conflict: Cloud is already at v${remoteFetch.policy.version} (expected v$expectedRemoteVersion). Rebase or force overwrite."
                    )
                }
            }

            // ADR-003: Sign asymmetrically with AndroidKeyStore ECDSA P-256 (HMAC fallback on headless JVM)
            val signed = policy.signAsymmetric(active.hmacSecretHex, actor = "PARENT_ANDROID")
            val childPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/children/$childId")
            val policyDocId = "${childId}_v${signed.version}_${System.currentTimeMillis().toString(36)}".take(96)
            val policyPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/policies/$policyDocId")

            val catMap = buildCategoryLimitsValue(signed.categoryLimits)
            val rulesArr = buildAppRulesValue(signed.appRules)
            val schedArr = buildScheduleWindowsValue(signed.scheduleWindows)
            val blockedArr = buildStringArrayValue(signed.customBlockedDomains)
            val allowedArr = buildStringArrayValue(signed.customAllowedDomains)

            val safeAgeBand = if (ageBand in listOf("UNDER_9", "9_TO_12", "13_TO_15", "16_PLUS")) ageBand else "9_TO_12"
            val childUpdateFields = JSONObject()
                .put("displayName", strVal(displayName.take(60)))
                .put("ageBand", strVal(safeAgeBand))
                .put("policyVersion", intVal(signed.version.coerceAtLeast(1)))
                .put("dailyTotalLimitMinutes", intVal(signed.dailyTotalLimitMinutes.coerceIn(15, 720)))
                .put("instantLockActive", boolVal(signed.instantLockActive))
                .put("instantLockReason", strVal((signed.instantLockReason ?: "").take(120)))
                .put("bedtimeEnabled", boolVal(signed.bedtimeEnabled))
                .put("bedtimeWeekdayStart", strVal(signed.bedtimeWeekdayStart))
                .put("bedtimeWeekdayEnd", strVal(signed.bedtimeWeekdayEnd))
                .put("bedtimeWeekendStart", strVal(signed.bedtimeWeekendStart))
                .put("bedtimeWeekendEnd", strVal(signed.bedtimeWeekendEnd))
                .put("categoryLimits", catMap)
                .put("appRules", rulesArr)
                .put("scheduleWindows", schedArr)
                .put("blockedDomains", blockedArr)
                .put("allowedDomains", allowedArr)
                .put("vpnFilterEnabled", boolVal(signed.vpnFilterEnabled))
                .put("policyChecksum", strVal(signed.policyChecksum.take(64)))
                .put("policySignature", strVal(signed.policySignature.take(256)))
                .put("policyAlgorithm", strVal(signed.policyAlgorithm))
                .put("publishedByActor", strVal("PARENT_ANDROID"))
                .put("schemaVersion", intVal(PilotInvitationClaimHelper.SCHEMA_VERSION_V31))

            val childMaskPaths = JSONArray().apply {
                listOf(
                    "displayName", "ageBand", "policyVersion", "dailyTotalLimitMinutes",
                    "instantLockActive", "instantLockReason",
                    "bedtimeEnabled", "bedtimeWeekdayStart", "bedtimeWeekdayEnd",
                    "bedtimeWeekendStart", "bedtimeWeekendEnd",
                    "categoryLimits", "appRules", "scheduleWindows", "blockedDomains", "allowedDomains",
                    "vpnFilterEnabled",
                    "policyChecksum", "policySignature", "policyAlgorithm", "publishedByActor", "schemaVersion"
                ).forEach { put(it) }
            }

            val revisionFields = JSONObject()
                .put("familyId", strVal(active.familyId))
                .put("ownerUid", strVal(active.ownerUid))
                .put("childId", strVal(childId))
                .put("version", intVal(signed.version.coerceAtLeast(1)))
                .put("summary", strVal(summary.ifBlank { "Policy v${signed.version} published from Parent Mode" }.take(200)))
                .put("publishedByActor", strVal("PARENT_ANDROID"))
                .put("rollbackFromVersion", intVal(rollbackFromVersion.coerceAtLeast(0)))
                .put("policyChecksum", strVal(signed.policyChecksum.take(64)))
                .put("policySignature", strVal(signed.policySignature.take(256)))
                .put("policyAlgorithm", strVal(signed.policyAlgorithm))
                .put("dailyTotalLimitMinutes", intVal(signed.dailyTotalLimitMinutes.coerceIn(15, 720)))
                .put("instantLockActive", boolVal(signed.instantLockActive))
                .put("bedtimeEnabled", boolVal(signed.bedtimeEnabled))
                .put("bedtimeWeekdayStart", strVal(signed.bedtimeWeekdayStart))
                .put("bedtimeWeekdayEnd", strVal(signed.bedtimeWeekdayEnd))
                .put("bedtimeWeekendStart", strVal(signed.bedtimeWeekendStart))
                .put("bedtimeWeekendEnd", strVal(signed.bedtimeWeekendEnd))
                .put("categoryLimits", catMap)
                .put("appRules", rulesArr)
                .put("scheduleWindows", schedArr)
                .put("blockedDomains", blockedArr)
                .put("allowedDomains", allowedArr)
                .put("vpnFilterEnabled", boolVal(signed.vpnFilterEnabled))

            val writes = JSONArray()
                .put(
                    JSONObject()
                        .put("update", JSONObject().put("name", childPath).put("fields", childUpdateFields))
                        .put("updateMask", JSONObject().put("fieldPaths", childMaskPaths))
                        .put("updateTransforms", JSONArray().put(serverTimeTransform("updatedAt")))
                )
                .put(
                    JSONObject()
                        .put("update", JSONObject().put("name", policyPath).put("fields", revisionFields))
                        .put("currentDocument", JSONObject().put("exists", false))
                        .put("updateTransforms", JSONArray().put(serverTimeTransform("createdAt")))
                )

            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            val commitBody = JSONObject().put("writes", writes).toString()
            var (code, body) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.idToken, commitBody)
                code = retry.first
                body = retry.second
            }

            // Auto-heal HTTP 403 (unverified email, missing child doc, legacy v3.0 guardianPinHash, or lower policyVersion)
            if (code == 403) {
                if (active.refreshToken.isNotBlank()) {
                    active = ensureFreshParentSession(active, forceRefresh = true)
                }
                val acctCheck = lookupGuardianAccount(active.idToken, active.apiKey)
                if (acctCheck.success && !acctCheck.emailVerified) {
                    return@withContext PolicyPublishResult(
                        success = false,
                        refreshedSession = active.copy(emailVerified = false),
                        message = "Guardian email (${active.email.ifBlank { acctCheck.email }}) is not verified yet. Open the verification email, then tap Sync Now."
                    )
                }

                // Sync ownerUid from family doc
                try {
                    val famUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}")
                    val (fCode, fBody) = executeRequest(famUrl, "GET", active.idToken, null)
                    if (fCode == 200) {
                        val famOwner = fsString(runCatching { JSONObject(fBody).optJSONObject("fields") }.getOrNull(), "ownerUid")
                        if (!famOwner.isNullOrBlank() && famOwner != active.ownerUid) {
                            active = active.copy(ownerUid = famOwner)
                        }
                    }
                } catch (_: Throwable) {
                }

                // Inspect remote child doc: create if 404, strip legacy v3.0 guardianPinHash, or bump version if behind
                var bumpedVersion = signed.version.coerceAtLeast(1)
                var childCreatedNow = false
                try {
                    val childUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/children/$childId")
                    val (cCode, cBody) = executeRequest(childUrl, "GET", active.idToken, null)
                    if (cCode == 404) {
                        val created = createChildProfileInCloud(
                            parentSession = active,
                            childId = childId,
                            displayName = displayName,
                            ageBand = safeAgeBand,
                            policy = signed
                        )
                        created.refreshedSession?.let { active = it }
                        if (created.success) {
                            childCreatedNow = true
                        }
                    } else if (cCode == 200) {
                        val cFields = runCatching { JSONObject(cBody).optJSONObject("fields") }.getOrNull()
                        val remoteVer = fsInt(cFields, "policyVersion") ?: 0
                        if (remoteVer > bumpedVersion) {
                            bumpedVersion = remoteVer + 1
                        }
                        if (cFields != null && cFields.has("guardianPinHash")) {
                            // Strip legacy v3.0 guardianPinHash from child doc & ensure guardianSecurity/{ownerUid} exists
                            val legacyPin = fsString(cFields, "guardianPinHash") ?: active.guardianPinHash
                            val secUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/guardianSecurity/${active.ownerUid}")
                            val (secCode, _) = executeRequest(secUrl, "GET", active.idToken, null)
                            val secPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/guardianSecurity/${active.ownerUid}")
                            val migWrites = JSONArray()
                            if (secCode == 404 && legacyPin.length >= 64) {
                                val kdfAlgo = if (legacyPin.startsWith("pbkdf2_sha256$")) "PBKDF2_HMAC_SHA256" else "SHA256_LEGACY"
                                val secFields = JSONObject()
                                    .put("familyId", strVal(active.familyId))
                                    .put("ownerUid", strVal(active.ownerUid))
                                    .put("guardianUid", strVal(active.ownerUid))
                                    .put("guardianPinHash", strVal(legacyPin))
                                    .put("kdfAlgorithm", strVal(kdfAlgo))
                                    .put("migrationVersion", intVal(1))
                                migWrites.put(
                                    JSONObject()
                                        .put("update", JSONObject().put("name", secPath).put("fields", secFields))
                                        .put("currentDocument", JSONObject().put("exists", false))
                                        .put(
                                            "updateTransforms",
                                            JSONArray()
                                                .put(serverTimeTransform("createdAt"))
                                                .put(serverTimeTransform("updatedAt"))
                                        )
                                )
                            }
                            migWrites.put(
                                JSONObject()
                                    .put("update", JSONObject().put("name", childPath).put("fields", JSONObject()))
                                    .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("guardianPinHash")))
                                    .put("updateTransforms", JSONArray().put(serverTimeTransform("updatedAt")))
                            )
                            executeRequest(commitUrl, "POST", active.idToken, JSONObject().put("writes", migWrites).toString())
                        }
                    }
                } catch (_: Throwable) {
                }

                if (childCreatedNow) {
                    return@withContext PolicyPublishResult(
                        success = true,
                        refreshedSession = active,
                        message = "Created child profile & published policy v${signed.version} to Cloud"
                    )
                }

                val retrySigned = if (bumpedVersion != signed.version) {
                    policy.copy(version = bumpedVersion).signAsymmetric(active.hmacSecretHex, actor = "PARENT_ANDROID")
                } else {
                    signed
                }
                childUpdateFields
                    .put("policyVersion", intVal(retrySigned.version.coerceAtLeast(1)))
                    .put("policyChecksum", strVal(retrySigned.policyChecksum.take(64)))
                    .put("policySignature", strVal(retrySigned.policySignature.take(256)))
                revisionFields
                    .put("ownerUid", strVal(active.ownerUid))
                    .put("version", intVal(retrySigned.version.coerceAtLeast(1)))
                    .put("policyChecksum", strVal(retrySigned.policyChecksum.take(64)))
                    .put("policySignature", strVal(retrySigned.policySignature.take(256)))

                val retryPolicyDocId = "${childId}_v${retrySigned.version}_${System.currentTimeMillis().toString(36)}".take(96)
                val retryPolicyPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/policies/$retryPolicyDocId")
                val retryWrites = JSONArray()
                    .put(
                        JSONObject()
                            .put("update", JSONObject().put("name", childPath).put("fields", childUpdateFields))
                            .put("updateMask", JSONObject().put("fieldPaths", childMaskPaths))
                            .put("updateTransforms", JSONArray().put(serverTimeTransform("updatedAt")))
                    )
                    .put(
                        JSONObject()
                            .put("update", JSONObject().put("name", retryPolicyPath).put("fields", revisionFields))
                            .put("currentDocument", JSONObject().put("exists", false))
                            .put("updateTransforms", JSONArray().put(serverTimeTransform("createdAt")))
                    )
                val retry = executeRequest(commitUrl, "POST", active.idToken, JSONObject().put("writes", retryWrites).toString())
                code = retry.first
                body = retry.second
            }

            if (code in 200..299) {
                PolicyPublishResult(
                    success = true,
                    refreshedSession = active,
                    message = "Published ${signed.policyAlgorithm}-signed policy v${signed.version} to Cloud"
                )
            } else {
                PolicyPublishResult(false, refreshedSession = active, message = friendlyFirestoreError(code, body))
            }
        } catch (t: Throwable) {
            PolicyPublishResult(false, message = "Cloud publish queued offline (${t.message ?: "network"})")
        }
    }

    suspend fun fetchPolicyHistory(
        parentSession: ParentCloudSession,
        childId: String
    ): PolicyHistoryFetchResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val url = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/policies?pageSize=35")
            var (code, body) = executeRequest(url, "GET", active.idToken, null)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(url, "GET", active.idToken, null)
                code = retry.first
                body = retry.second
            }
            if (code != 200) {
                return@withContext PolicyHistoryFetchResult(false, refreshedSession = active, message = "Policy history HTTP $code")
            }
            val docs = JSONObject(body).optJSONArray("documents") ?: JSONArray()
            val list = mutableListOf<PolicyHistoryEntry>()
            for (i in 0 until docs.length()) {
                val doc = docs.optJSONObject(i) ?: continue
                val fields = doc.optJSONObject("fields") ?: continue
                val docChildId = fsString(fields, "childId") ?: continue
                if (childId.isNotBlank() && docChildId != childId) continue
                val fullName = doc.optString("name", "")
                val policyId = fullName.substringAfterLast('/')
                list.add(
                    PolicyHistoryEntry(
                        policyId = policyId,
                        childId = docChildId,
                        version = fsInt(fields, "version") ?: 1,
                        summary = fsString(fields, "summary") ?: "Policy revision",
                        publishedByActor = fsString(fields, "publishedByActor") ?: "WEB_CONSOLE",
                        rollbackFromVersion = fsInt(fields, "rollbackFromVersion") ?: 0,
                        dailyTotalLimitMinutes = fsInt(fields, "dailyTotalLimitMinutes") ?: 120,
                        instantLockActive = fsBool(fields, "instantLockActive") ?: false,
                        bedtimeEnabled = fsBool(fields, "bedtimeEnabled") ?: false,
                        bedtimeWeekdayStart = fsString(fields, "bedtimeWeekdayStart") ?: "21:00",
                        bedtimeWeekdayEnd = fsString(fields, "bedtimeWeekdayEnd") ?: "07:00",
                        bedtimeWeekendStart = fsString(fields, "bedtimeWeekendStart") ?: "22:30",
                        bedtimeWeekendEnd = fsString(fields, "bedtimeWeekendEnd") ?: "08:00",
                        categoryLimits = parseCategoryLimits(fields),
                        appRules = parseAppRules(fields),
                        scheduleWindows = parseScheduleWindows(fields),
                        blockedDomains = fsStringList(fields, "blockedDomains"),
                        allowedDomains = fsStringList(fields, "allowedDomains"),
                        vpnFilterEnabled = fsBool(fields, "vpnFilterEnabled") ?: true,
                        policyChecksum = fsString(fields, "policyChecksum") ?: "",
                        policySignature = fsString(fields, "policySignature") ?: "",
                        createdAtMillis = fsTimestampMs(fields, "createdAt")
                    )
                )
            }
            val sorted = list.sortedByDescending { it.version }
            PolicyHistoryFetchResult(true, history = sorted, refreshedSession = active, message = "Loaded ${sorted.size} policy revisions")
        } catch (t: Throwable) {
            PolicyHistoryFetchResult(false, message = "History offline (${t.message ?: "network"})")
        }
    }

    suspend fun fetchFamilyDevices(
        parentSession: ParentCloudSession
    ): FamilyDevicesFetchResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val url = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/devices?pageSize=25")
            var (code, body) = executeRequest(url, "GET", active.idToken, null)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(url, "GET", active.idToken, null)
                code = retry.first
                body = retry.second
            }
            if (code != 200) {
                return@withContext FamilyDevicesFetchResult(false, refreshedSession = active, message = "Devices HTTP $code")
            }
            val docs = JSONObject(body).optJSONArray("documents") ?: JSONArray()
            val devices = mutableListOf<CloudDeviceStatus>()
            for (i in 0 until docs.length()) {
                val doc = docs.optJSONObject(i) ?: continue
                val fields = doc.optJSONObject("fields") ?: continue
                val devId = doc.optString("name", "").substringAfterLast('/')
                val applied = fsInt(fields, "appliedPolicyVersion") ?: 0
                val usageGranted = fsBool(fields, "usageAccessGranted") ?: false
                val overlayGranted = fsBool(fields, "overlayGranted") ?: false
                val vpnRunning = fsBool(fields, "vpnRunning") ?: false
                val batteryUnopt = fsBool(fields, "batteryUnoptimized") ?: false
                val provMode = fsString(fields, "provisioningMode") ?: "STANDARD_COMPANION"
                val parsedPerms = parseDevicePermissions(
                    fields = fields,
                    usageAccessGranted = usageGranted,
                    overlayGranted = overlayGranted,
                    vpnRunning = vpnRunning,
                    batteryUnoptimized = batteryUnopt,
                    provisioningMode = provMode
                )
                val devName = fsString(fields, "deviceName") ?: devId
                devices.add(
                    CloudDeviceStatus(
                        deviceId = devId,
                        deviceAuthUid = fsString(fields, "deviceAuthUid") ?: "",
                        childId = fsString(fields, "childId") ?: "",
                        deviceName = devName,
                        status = fsString(fields, "status") ?: "ACTIVE",
                        provisioningMode = provMode,
                        syncTransport = fsString(fields, "syncTransport") ?: "HYBRID",
                        batteryPercent = fsInt(fields, "batteryPercent") ?: 100,
                        charging = fsBool(fields, "charging") ?: false,
                        todayUsedMinutes = fsInt(fields, "todayUsedMinutes") ?: 0,
                        usageAccessGranted = usageGranted,
                        overlayGranted = overlayGranted,
                        vpnRunning = vpnRunning,
                        batteryUnoptimized = batteryUnopt,
                        privateDnsActive = fsBool(fields, "privateDnsActive") ?: false,
                        privateDnsServer = fsString(fields, "privateDnsServer") ?: "",
                        receivedPolicyVersion = fsInt(fields, "receivedPolicyVersion") ?: applied,
                        enforcedPolicyVersion = fsInt(fields, "enforcedPolicyVersion") ?: applied,
                        lastSeenAtMillis = fsTimestampMs(fields, "lastSeenAt"),
                        deviceLabel = fsString(fields, "deviceLabel") ?: devName,
                        model = fsString(fields, "model") ?: "",
                        connectivity = fsString(fields, "connectivity") ?: FamilyGovernanceConstants.CONN_HYBRID_ONLINE,
                        permissions = parsedPerms
                    )
                )
            }
            FamilyDevicesFetchResult(true, devices = devices, refreshedSession = active, message = "Fetched ${devices.size} devices")
        } catch (t: Throwable) {
            FamilyDevicesFetchResult(false, message = "Devices offline (${t.message ?: "network"})")
        }
    }

    /**
     * FR-08: Rename a paired Child device from Parent Mode (updates deviceName + deviceLabel).
     */
    suspend fun renameDeviceInCloud(
        parentSession: ParentCloudSession,
        deviceId: String,
        newName: String
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        val cleanName = newName.trim().take(80)
        if (cleanName.isBlank()) {
            return@withContext CloudSyncResult(false, message = "Device name cannot be empty.")
        }
        try {
            var active = ensureFreshParentSession(parentSession)
            val safeDev = deviceId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val devPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/devices/$safeDev")
            val fields = JSONObject()
                .put("deviceName", strVal(cleanName))
                .put("deviceLabel", strVal(cleanName))
            val commitBody = JSONObject().put(
                "writes",
                JSONArray().put(
                    JSONObject()
                        .put("update", JSONObject().put("name", devPath).put("fields", fields))
                        .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("deviceName").put("deviceLabel")))
                        .put("updateTransforms", JSONArray().put(serverTimeTransform("updatedAt")))
                )
            ).toString()
            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            var (code, body) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.idToken, commitBody)
                code = retry.first
                body = retry.second
            }
            CloudSyncResult(
                success = code in 200..299,
                statusCode = code,
                refreshedToken = active.idToken,
                refreshedRefreshToken = active.refreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = if (code in 200..299) "Device renamed to '$cleanName'" else friendlyFirestoreError(code, body)
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Device rename offline (${t.message ?: "network"})")
        }
    }

    /**
     * FR-05: Update child profile display name, age band, avatar, or archive status.
     */
    suspend fun updateChildProfileMetadata(
        parentSession: ParentCloudSession,
        childId: String,
        displayName: String,
        ageBand: String = "9_TO_12",
        avatarId: String = "avatar_default",
        status: String = FamilyGovernanceConstants.CHILD_ACTIVE
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        val cleanName = displayName.trim().take(60)
        if (cleanName.isBlank()) {
            return@withContext CloudSyncResult(false, message = "Child name cannot be empty.")
        }
        val safeAge = if (ageBand in listOf("UNDER_9", "9_TO_12", "13_TO_15", "16_PLUS")) ageBand else "9_TO_12"
        val safeStatus = if (status == FamilyGovernanceConstants.CHILD_ARCHIVED) {
            FamilyGovernanceConstants.CHILD_ARCHIVED
        } else {
            FamilyGovernanceConstants.CHILD_ACTIVE
        }
        try {
            var active = ensureFreshParentSession(parentSession)
            val safeChildId = childId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val childPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/children/$safeChildId")
            val fields = JSONObject()
                .put("displayName", strVal(cleanName))
                .put("ageBand", strVal(safeAge))
                .put("avatarId", strVal(avatarId.trim().take(40).ifBlank { "avatar_default" }))
                .put("status", strVal(safeStatus))
            val commitBody = JSONObject().put(
                "writes",
                JSONArray().put(
                    JSONObject()
                        .put("update", JSONObject().put("name", childPath).put("fields", fields))
                        .put(
                            "updateMask",
                            JSONObject().put(
                                "fieldPaths",
                                JSONArray().put("displayName").put("ageBand").put("avatarId").put("status")
                            )
                        )
                        .put("updateTransforms", JSONArray().put(serverTimeTransform("updatedAt")))
                )
            ).toString()
            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            var (code, body) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.idToken, commitBody)
                code = retry.first
                body = retry.second
            }
            CloudSyncResult(
                success = code in 200..299,
                statusCode = code,
                refreshedToken = active.idToken,
                refreshedRefreshToken = active.refreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = if (code in 200..299) "Updated child profile '$cleanName'" else friendlyFirestoreError(code, body)
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Profile update offline (${t.message ?: "network"})")
        }
    }

    /**
     * Phase 5: Idempotently creates a new child profile AND initial immutable policy revision v1
     * in a single atomic Firestore :commit transaction (with zero guardianPinHash).
     *
     * Retrying with the same deterministic [childId] after a dropped network response detects
     * HTTP 409 / precondition failure, verifies the existing child document via GET, and returns
     * `success = true, alreadyExisted = true` instead of creating duplicate child profiles.
     */
    suspend fun createChildProfileInCloud(
        parentSession: ParentCloudSession,
        childId: String,
        displayName: String,
        ageBand: String,
        policy: OfflinePolicySnapshot,
        avatarId: String = "avatar_default"
    ): ChildCreateCloudResult = withContext(Dispatchers.IO) {
        val cleanName = displayName.trim().take(60)
        if (cleanName.isBlank()) {
            return@withContext ChildCreateCloudResult(false, message = "Child name cannot be empty.")
        }
        val safeChildId = ChildRosterReconciler.buildIdempotentChildId(childId)
        val validAgeBand = ChildAgeBand.fromWire(ageBand).wireValue
        val safeAvatar = avatarId.trim().take(40).ifBlank { "avatar_default" }
        try {
            var active = ensureFreshParentSession(parentSession)
            val signed = policy.copy(
                version = policy.version.coerceAtLeast(1),
                familyId = active.familyId,
                childId = safeChildId,
                guardianPinHash = "",
                publishedByActor = "PARENT_ANDROID"
            ).let { snap ->
                if (snap.policySignature.isNotBlank() && snap.policyChecksum.isNotBlank()) snap
                else snap.signAsymmetric(active.hmacSecretHex, actor = "PARENT_ANDROID")
            }

            val catMap = buildCategoryLimitsValue(signed.categoryLimits)
            val rulesArr = buildAppRulesValue(signed.appRules)
            val schedArr = buildScheduleWindowsValue(signed.scheduleWindows)
            val blockedArr = buildStringArrayValue(signed.customBlockedDomains)
            val allowedArr = buildStringArrayValue(signed.customAllowedDomains)

            val childPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/children/$safeChildId")
            val policyDocId = "${safeChildId}_v${signed.version}"
            val policyPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/policies/$policyDocId")

            val childFields = JSONObject()
                .put("familyId", strVal(active.familyId))
                .put("ownerUid", strVal(active.ownerUid))
                .put("displayName", strVal(cleanName))
                .put("ageBand", strVal(validAgeBand))
                .put("avatarId", strVal(safeAvatar))
                .put("status", strVal(FamilyGovernanceConstants.CHILD_ACTIVE))
                .put("policyVersion", intVal(signed.version))
                .put("dailyTotalLimitMinutes", intVal(signed.dailyTotalLimitMinutes.coerceIn(15, 720)))
                .put("instantLockActive", boolVal(signed.instantLockActive))
                .put("instantLockReason", strVal((signed.instantLockReason ?: "").take(120)))
                .put("bedtimeEnabled", boolVal(signed.bedtimeEnabled))
                .put("bedtimeWeekdayStart", strVal(signed.bedtimeWeekdayStart))
                .put("bedtimeWeekdayEnd", strVal(signed.bedtimeWeekdayEnd))
                .put("bedtimeWeekendStart", strVal(signed.bedtimeWeekendStart))
                .put("bedtimeWeekendEnd", strVal(signed.bedtimeWeekendEnd))
                .put("categoryLimits", catMap)
                .put("appRules", rulesArr)
                .put("scheduleWindows", schedArr)
                .put("blockedDomains", blockedArr)
                .put("allowedDomains", allowedArr)
                .put("vpnFilterEnabled", boolVal(signed.vpnFilterEnabled))
                .put("activeBonusMinutes", intVal(0))
                .put("activeBonusExpiresAtMs", intVal(0))
                .put("policyChecksum", strVal(signed.policyChecksum.take(64)))
                .put("policySignature", strVal(signed.policySignature.take(256)))
                .put("policyAlgorithm", strVal(signed.policyAlgorithm))
                .put("publishedByActor", strVal("PARENT_ANDROID"))
                .put("schemaVersion", intVal(PilotInvitationClaimHelper.SCHEMA_VERSION_V31))

            val policyFields = JSONObject()
                .put("familyId", strVal(active.familyId))
                .put("ownerUid", strVal(active.ownerUid))
                .put("childId", strVal(safeChildId))
                .put("version", intVal(signed.version))
                .put("summary", strVal("Initial child profile ($validAgeBand, ${signed.dailyTotalLimitMinutes}m/day)".take(200)))
                .put("publishedByActor", strVal("PARENT_ANDROID"))
                .put("rollbackFromVersion", intVal(0))
                .put("policyChecksum", strVal(signed.policyChecksum.take(64)))
                .put("policySignature", strVal(signed.policySignature.take(256)))
                .put("policyAlgorithm", strVal(signed.policyAlgorithm))
                .put("schemaVersion", intVal(PilotInvitationClaimHelper.SCHEMA_VERSION_V31))
                .put("dailyTotalLimitMinutes", intVal(signed.dailyTotalLimitMinutes.coerceIn(15, 720)))
                .put("instantLockActive", boolVal(signed.instantLockActive))
                .put("bedtimeEnabled", boolVal(signed.bedtimeEnabled))
                .put("bedtimeWeekdayStart", strVal(signed.bedtimeWeekdayStart))
                .put("bedtimeWeekdayEnd", strVal(signed.bedtimeWeekdayEnd))
                .put("bedtimeWeekendStart", strVal(signed.bedtimeWeekendStart))
                .put("bedtimeWeekendEnd", strVal(signed.bedtimeWeekendEnd))
                .put("categoryLimits", catMap)
                .put("appRules", rulesArr)
                .put("scheduleWindows", schedArr)
                .put("blockedDomains", blockedArr)
                .put("allowedDomains", allowedArr)
                .put("vpnFilterEnabled", boolVal(signed.vpnFilterEnabled))

            val writes = JSONArray()
                .put(
                    JSONObject()
                        .put("update", JSONObject().put("name", childPath).put("fields", childFields))
                        .put("currentDocument", JSONObject().put("exists", false))
                        .put(
                            "updateTransforms",
                            JSONArray()
                                .put(serverTimeTransform("createdAt"))
                                .put(serverTimeTransform("updatedAt"))
                        )
                )
                .put(
                    JSONObject()
                        .put("update", JSONObject().put("name", policyPath).put("fields", policyFields))
                        .put("currentDocument", JSONObject().put("exists", false))
                        .put("updateTransforms", JSONArray().put(serverTimeTransform("createdAt")))
                )

            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            val commitBody = JSONObject().put("writes", writes).toString()
            var (code, body) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.idToken, commitBody)
                code = retry.first
                body = retry.second
            }

            if (code in 200..299) {
                runCatching {
                    pushAuditEntry(
                        session = active.toLegacyCloudSession(),
                        entry = OfflineAuditEntry(
                            id = "child_create_$safeChildId",
                            actorType = "GUARDIAN",
                            action = "CHILD_PROFILE_CREATED",
                            severity = "INFO",
                            target = cleanName,
                            details = "Created child profile ($validAgeBand) with signed policy v${signed.version}.",
                            timestampMillis = System.currentTimeMillis()
                        )
                    )
                }
                return@withContext ChildCreateCloudResult(
                    success = true,
                    alreadyExisted = false,
                    childId = safeChildId,
                    statusCode = code,
                    refreshedSession = active,
                    message = "Synced child '$cleanName' ($validAgeBand) to Cloud Firestore"
                )
            }

            // Idempotent retry verification: if the document already exists in this family, treat as reconciled
            if (code == 409 || code == 412 || (code == 400 && body.contains("ALREADY_EXISTS", ignoreCase = true))) {
                val verifyUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/children/$safeChildId")
                val (vCode, vBody) = executeRequest(verifyUrl, "GET", active.idToken, null)
                if (vCode == 200 && vBody.contains(safeChildId)) {
                    return@withContext ChildCreateCloudResult(
                        success = true,
                        alreadyExisted = true,
                        childId = safeChildId,
                        statusCode = vCode,
                        refreshedSession = active,
                        message = "Child '$cleanName' already synced in Cloud Firestore"
                    )
                }
            }

            ChildCreateCloudResult(
                success = false,
                childId = safeChildId,
                statusCode = code,
                refreshedSession = active,
                message = friendlyFirestoreError(code, body)
            )
        } catch (t: Throwable) {
            ChildCreateCloudResult(
                success = false,
                childId = safeChildId,
                message = "Saved offline — Pending Cloud Sync (${t.message ?: "network"})"
            )
        }
    }

    /**
     * Phase 5: Explicitly archives or restores a child profile (`ACTIVE` <-> `ARCHIVED`)
     * without silently erasing bound devices or immutable policy revisions.
     */
    suspend fun archiveOrRestoreChildInCloud(
        parentSession: ParentCloudSession,
        childId: String,
        displayName: String,
        ageBand: String,
        avatarId: String = "avatar_default",
        archive: Boolean
    ): CloudSyncResult {
        val nextStatus = if (archive) FamilyGovernanceConstants.CHILD_ARCHIVED else FamilyGovernanceConstants.CHILD_ACTIVE
        val res = updateChildProfileMetadata(
            parentSession = parentSession,
            childId = childId,
            displayName = displayName,
            ageBand = ageBand,
            avatarId = avatarId,
            status = nextStatus
        )
        if (res.success) {
            runCatching {
                val active = parentSession.copy(
                    idToken = res.refreshedToken ?: parentSession.idToken,
                    refreshToken = res.refreshedRefreshToken ?: parentSession.refreshToken,
                    idTokenExpiresAtMs = if (res.refreshedExpiresAtMs > 0L) res.refreshedExpiresAtMs else parentSession.idTokenExpiresAtMs
                )
                pushAuditEntry(
                    session = active.toLegacyCloudSession(),
                    entry = OfflineAuditEntry(
                        id = "child_${nextStatus.lowercase()}_${childId}_${System.currentTimeMillis() / 1000}",
                        actorType = "GUARDIAN",
                        action = if (archive) "CHILD_PROFILE_ARCHIVED" else "CHILD_PROFILE_RESTORED",
                        severity = if (archive) "WARNING" else "INFO",
                        target = displayName.take(60),
                        details = if (archive) {
                            "Archived child profile (bound devices and policy history preserved)."
                        } else {
                            "Restored child profile to ACTIVE status."
                        },
                        timestampMillis = System.currentTimeMillis()
                    )
                )
            }
        }
        return res
    }

    /**
     * Phase 5: Paginated Cloud Firestore fetch of all child profiles in `/families/{familyId}/children`
     * following `nextPageToken` until exhausted (or bounded by [maxPages]).
     */
    suspend fun fetchFamilyChildren(
        parentSession: ParentCloudSession,
        pageSize: Int = 25,
        maxPages: Int = 20
    ): FamilyChildrenFetchResult = withContext(Dispatchers.IO) {
        val safePageSize = pageSize.coerceIn(1, 100)
        val safeMaxPages = maxPages.coerceIn(1, 50)
        try {
            var active = ensureFreshParentSession(parentSession)
            val collected = mutableListOf<CloudChildRecord>()
            var nextPageToken: String? = null
            var pages = 0

            while (pages < safeMaxPages) {
                val queryPart = buildString {
                    append("?pageSize=").append(safePageSize)
                    if (!nextPageToken.isNullOrBlank()) {
                        append("&pageToken=").append(URLEncoder.encode(nextPageToken, "UTF-8"))
                    }
                }
                val url = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/children$queryPart")
                var (code, body) = executeRequest(url, "GET", active.idToken, null)
                if (code == 401 && active.refreshToken.isNotBlank()) {
                    active = ensureFreshParentSession(active, forceRefresh = true)
                    val retry = executeRequest(url, "GET", active.idToken, null)
                    code = retry.first
                    body = retry.second
                }
                if (code != 200) {
                    return@withContext FamilyChildrenFetchResult(
                        success = false,
                        children = collected,
                        pagesFetched = pages,
                        refreshedSession = active,
                        message = friendlyFirestoreError(code, body)
                    )
                }
                pages++
                val root = JSONObject(body)
                val docs = root.optJSONArray("documents") ?: JSONArray()
                for (i in 0 until docs.length()) {
                    val docObj = docs.optJSONObject(i) ?: continue
                    val parsed = parseCloudChildRecord(docObj, active.familyId) ?: continue
                    collected.add(parsed)
                }
                nextPageToken = root.optString("nextPageToken", "").takeIf { it.isNotBlank() }
                if (nextPageToken == null) break
            }

            val truncated = nextPageToken != null
            FamilyChildrenFetchResult(
                success = true,
                children = collected,
                pagesFetched = pages,
                truncated = truncated,
                refreshedSession = active,
                message = "Loaded ${collected.size} child profile(s) across $pages page(s)"
            )
        } catch (t: Throwable) {
            FamilyChildrenFetchResult(
                success = false,
                message = "Roster sync offline (${t.message ?: "network"})"
            )
        }
    }

    private fun parseCloudChildRecord(docObj: JSONObject, familyId: String): CloudChildRecord? {
        val fields = docObj.optJSONObject("fields") ?: return null
        val childId = docObj.optString("name", "").substringAfterLast('/').trim()
        if (childId.isBlank()) return null
        val displayName = fsString(fields, "displayName")?.takeIf { it.isNotBlank() } ?: "Child"
        val ageBand = ChildAgeBand.fromWire(fsString(fields, "ageBand")).wireValue
        val avatarId = fsString(fields, "avatarId")?.takeIf { it.isNotBlank() } ?: "avatar_default"
        val rawStatus = fsString(fields, "status") ?: FamilyGovernanceConstants.CHILD_ACTIVE
        val status = if (rawStatus == FamilyGovernanceConstants.CHILD_ARCHIVED) {
            FamilyGovernanceConstants.CHILD_ARCHIVED
        } else {
            FamilyGovernanceConstants.CHILD_ACTIVE
        }
        val parsedPolicy = parseChildPolicyDocument(
            body = docObj.toString(),
            familyId = familyId,
            childId = childId
        ).policy ?: ChildRosterReconciler.buildInitialChildPolicy(familyId, childId, ageBand)

        return CloudChildRecord(
            childId = childId,
            displayName = displayName,
            ageBand = ageBand,
            avatarId = avatarId,
            status = status,
            policy = parsedPolicy.copy(guardianPinHash = ""),
            createdAtMillis = fsTimestampMs(fields, "createdAt"),
            updatedAtMillis = fsTimestampMs(fields, "updatedAt")
        )
    }

    /**
     * Synchronously revokes BOTH devices/{deviceId} AND deviceAuth/{deviceAuthUid} in one atomic commit.
     */
    suspend fun revokeDeviceInCloud(
        parentSession: ParentCloudSession,
        deviceId: String,
        deviceAuthUid: String
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val safeDev = deviceId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val devPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/devices/$safeDev")

            val writes = JSONArray().put(
                JSONObject()
                    .put("update", JSONObject().put("name", devPath).put("fields", JSONObject().put("status", strVal("REVOKED"))))
                    .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("status")))
                    .put(
                        "updateTransforms",
                        JSONArray()
                            .put(serverTimeTransform("revokedAt"))
                            .put(serverTimeTransform("updatedAt"))
                    )
            )
            if (deviceAuthUid.isNotBlank()) {
                val authPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/deviceAuth/$deviceAuthUid")
                writes.put(
                    JSONObject()
                        .put("update", JSONObject().put("name", authPath).put("fields", JSONObject().put("status", strVal("REVOKED"))))
                        .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("status")))
                        .put("updateTransforms", JSONArray().put(serverTimeTransform("updatedAt")))
                )
            }
            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            val commitBody = JSONObject().put("writes", writes).toString()
            var (code, _) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.idToken, commitBody)
                code = retry.first
            }
            CloudSyncResult(
                success = code in 200..299,
                statusCode = code,
                refreshedToken = active.idToken,
                refreshedRefreshToken = active.refreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = if (code in 200..299) "Device & Auth binding revoked in Cloud" else "Cloud revoke HTTP $code"
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Revoke offline (${t.message})")
        }
    }

    // -------------------------------------------------------------------------
    // Phase 4: Guardian-Only PIN Verifier Vault (/families/{fid}/guardianSecurity/{uid})
    // -------------------------------------------------------------------------

    suspend fun fetchGuardianSecurityVerifier(
        parentSession: ParentCloudSession
    ): GuardianSecurityFetchResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val url = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/guardianSecurity/${active.ownerUid}")
            var (code, body) = executeRequest(url, "GET", active.idToken, null)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(url, "GET", active.idToken, null)
                code = retry.first
                body = retry.second
            }
            if (code == 404) {
                return@withContext GuardianSecurityFetchResult(
                    success = true,
                    exists = false,
                    refreshedSession = active,
                    message = "Guardian security vault not yet initialized."
                )
            }
            if (code != 200) {
                return@withContext GuardianSecurityFetchResult(
                    success = false,
                    refreshedSession = active,
                    message = friendlyFirestoreError(code, body)
                )
            }
            val fields = runCatching { JSONObject(body).optJSONObject("fields") }.getOrNull()
            GuardianSecurityFetchResult(
                success = true,
                exists = true,
                guardianPinHash = fsString(fields, "guardianPinHash") ?: "",
                kdfAlgorithm = fsString(fields, "kdfAlgorithm") ?: "PBKDF2_HMAC_SHA256",
                migrationVersion = fsInt(fields, "migrationVersion") ?: 1,
                refreshedSession = active,
                message = "Loaded guardian security vault."
            )
        } catch (t: Throwable) {
            GuardianSecurityFetchResult(false, message = "Guardian vault offline (${t.message ?: "network"})")
        }
    }

    /**
     * Phase 4: Writes Guardian PIN verifier strictly to /families/{fid}/guardianSecurity/{ownerUid}.
     * NEVER writes guardianPinHash to children/{childId} or any Child-readable document.
     */
    suspend fun updateGuardianSecurityPinHash(
        parentSession: ParentCloudSession,
        newPinHash: String
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        if (newPinHash.length < 64) {
            return@withContext CloudSyncResult(false, message = "Invalid Guardian PIN verifier format.")
        }
        try {
            var active = ensureFreshParentSession(parentSession)
            val existing = fetchGuardianSecurityVerifier(active)
            active = existing.refreshedSession ?: active
            if (!existing.success) {
                return@withContext CloudSyncResult(
                    success = false,
                    refreshedToken = active.idToken,
                    refreshedRefreshToken = active.refreshToken,
                    refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                    message = existing.message
                )
            }

            val secPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/guardianSecurity/${active.ownerUid}")
            val kdfAlgo = if (newPinHash.startsWith("pbkdf2_sha256$")) "PBKDF2_HMAC_SHA256" else "SHA256_LEGACY"
            val writeObj = if (existing.exists) {
                JSONObject()
                    .put(
                        "update",
                        JSONObject()
                            .put("name", secPath)
                            .put(
                                "fields",
                                JSONObject()
                                    .put("guardianPinHash", strVal(newPinHash))
                                    .put("kdfAlgorithm", strVal(kdfAlgo))
                                    .put("migrationVersion", intVal((existing.migrationVersion).coerceAtLeast(1)))
                            )
                    )
                    .put(
                        "updateMask",
                        JSONObject().put(
                            "fieldPaths",
                            JSONArray().put("guardianPinHash").put("kdfAlgorithm").put("migrationVersion")
                        )
                    )
                    .put("updateTransforms", JSONArray().put(serverTimeTransform("updatedAt")))
            } else {
                JSONObject()
                    .put(
                        "update",
                        JSONObject()
                            .put("name", secPath)
                            .put(
                                "fields",
                                JSONObject()
                                    .put("familyId", strVal(active.familyId))
                                    .put("ownerUid", strVal(active.ownerUid))
                                    .put("guardianUid", strVal(active.ownerUid))
                                    .put("guardianPinHash", strVal(newPinHash))
                                    .put("kdfAlgorithm", strVal(kdfAlgo))
                                    .put("migrationVersion", intVal(1))
                            )
                    )
                    .put("currentDocument", JSONObject().put("exists", false))
                    .put(
                        "updateTransforms",
                        JSONArray()
                            .put(serverTimeTransform("createdAt"))
                            .put(serverTimeTransform("updatedAt"))
                    )
            }

            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            val commitBody = JSONObject().put("writes", JSONArray().put(writeObj)).toString()
            var (code, body) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.idToken, commitBody)
                code = retry.first
                body = retry.second
            }
            CloudSyncResult(
                success = code in 200..299,
                statusCode = code,
                refreshedToken = active.idToken,
                refreshedRefreshToken = active.refreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = if (code in 200..299) {
                    "Guardian PIN verifier saved to guardian-only security vault."
                } else {
                    friendlyFirestoreError(code, body)
                }
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Guardian vault update offline (${t.message ?: "network"})")
        }
    }

    /**
     * Phase 4 Safe Idempotent Legacy PIN Migration:
     * Step 1: Ensure /families/{fid}/guardianSecurity/{ownerUid} exists and is verified via HTTP 200.
     * Step 2: ONLY AFTER confirmation, remove legacy `guardianPinHash` field from each children/{cid} doc.
     * Never deletes legacy verifier fields before the guardian-only vault document is confirmed.
     */
    suspend fun migrateLegacyGuardianPinVerifier(
        parentSession: ParentCloudSession,
        fallbackPinHash: String,
        childIds: List<String>
    ): GuardianPinMigrationResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val secCheck = fetchGuardianSecurityVerifier(active)
            active = secCheck.refreshedSession ?: active
            if (!secCheck.success) {
                return@withContext GuardianPinMigrationResult(
                    success = false,
                    securityDocConfirmed = false,
                    refreshedSession = active,
                    message = secCheck.message
                )
            }

            if (!secCheck.exists) {
                val verifierToMigrate = fallbackPinHash.ifBlank { active.guardianPinHash }
                if (verifierToMigrate.length < 64) {
                    return@withContext GuardianPinMigrationResult(
                        success = false,
                        securityDocConfirmed = false,
                        refreshedSession = active,
                        message = "No valid Guardian PIN verifier available to migrate."
                    )
                }
                val createRes = updateGuardianSecurityPinHash(active, verifierToMigrate)
                if (!createRes.success) {
                    return@withContext GuardianPinMigrationResult(
                        success = false,
                        securityDocConfirmed = false,
                        refreshedSession = active,
                        message = createRes.message
                    )
                }
                val confirmRes = fetchGuardianSecurityVerifier(active)
                active = confirmRes.refreshedSession ?: active
                if (!confirmRes.success || !confirmRes.exists || confirmRes.guardianPinHash.length < 64) {
                    return@withContext GuardianPinMigrationResult(
                        success = false,
                        securityDocConfirmed = false,
                        refreshedSession = active,
                        message = "Guardian security vault could not be verified before legacy cleanup."
                    )
                }
            }

            val cleaned = mutableListOf<String>()
            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            for (cid in childIds.distinct().filter { it.isNotBlank() }) {
                val childUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/children/$cid")
                val (gCode, gBody) = executeRequest(childUrl, "GET", active.idToken, null)
                if (gCode != 200) continue
                val fields = runCatching { JSONObject(gBody).optJSONObject("fields") }.getOrNull() ?: continue
                if (!fields.has("guardianPinHash")) {
                    cleaned.add(cid)
                    continue
                }
                val childPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/children/$cid")
                // Omitting guardianPinHash from fields while listing it in updateMask deletes that field atomically
                val stripWrite = JSONObject()
                    .put("update", JSONObject().put("name", childPath).put("fields", JSONObject()))
                    .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("guardianPinHash")))
                    .put("updateTransforms", JSONArray().put(serverTimeTransform("updatedAt")))
                val (sCode, _) = executeRequest(commitUrl, "POST", active.idToken, JSONObject().put("writes", JSONArray().put(stripWrite)).toString())
                if (sCode in 200..299) {
                    cleaned.add(cid)
                }
            }

            GuardianPinMigrationResult(
                success = true,
                securityDocConfirmed = true,
                cleanedChildIds = cleaned,
                refreshedSession = active,
                message = "Guardian security vault verified; ${cleaned.size} child profile(s) verified free of legacy PIN hashes."
            )
        } catch (t: Throwable) {
            GuardianPinMigrationResult(false, message = "Migration offline (${t.message ?: "network"})")
        }
    }

    // -------------------------------------------------------------------------
    // Child Android v2.1: Atomic Isolated Pairing Claim & Bound-Device Sync
    // -------------------------------------------------------------------------

    /**
     * Claims a 15-minute single-use pairing session using Child's own isolated Anonymous Firebase UID.
     * Atomically writes pairingSessions/{sid} (CLAIMED + claimProof), deviceAuth/{childUid}, and devices/{devId}.
     */
    suspend fun claimPairingSession(
        payload: ChildPairingPayload,
        deviceId: String,
        deviceName: String,
        osVersion: String,
        provisioningMode: String = "STANDARD_COMPANION"
    ): PairingClaimResult = withContext(Dispatchers.IO) {
        try {
            // Phase 6: Enforce 256-bit high-entropy QR pairing & TTL before allocating anonymous Firebase Auth UID
            val validationError = payload.validateForPilotCloudClaim()
            if (validationError != null) {
                return@withContext PairingClaimResult(success = false, message = validationError)
            }

            val authRes = signInAnonymously(payload.apiKey)
            if (!authRes.success) {
                val disabled = authRes.errorCode.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ||
                    authRes.errorCode.contains("ADMIN_ONLY_OPERATION", ignoreCase = true)
                return@withContext PairingClaimResult(
                    success = false,
                    anonymousAuthDisabled = disabled,
                    message = authRes.message
                )
            }

            val safeDeviceId = deviceId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val claimProof = payload.computeClaimProof()

            val pairPath = docPath(payload.projectId, payload.databaseId, "families/${payload.familyId}/pairingSessions/${payload.sessionId}")
            val authPath = docPath(payload.projectId, payload.databaseId, "families/${payload.familyId}/deviceAuth/${authRes.uid}")
            val devPath = docPath(payload.projectId, payload.databaseId, "families/${payload.familyId}/devices/$safeDeviceId")

            val pairUpdateFields = JSONObject()
                .put("status", strVal("CLAIMED"))
                .put("claimProof", strVal(claimProof))
                .put("claimedByDeviceUid", strVal(authRes.uid))
                .put("claimedDeviceId", strVal(safeDeviceId))

            val authBindingFields = JSONObject()
                .put("familyId", strVal(payload.familyId))
                .put("ownerUid", strVal(payload.ownerUid))
                .put("childId", strVal(payload.childId))
                .put("deviceId", strVal(safeDeviceId))
                .put("deviceAuthUid", strVal(authRes.uid))
                .put("pairingSessionId", strVal(payload.sessionId))
                .put("status", strVal("ACTIVE"))

            val deviceFields = JSONObject()
                .put("familyId", strVal(payload.familyId))
                .put("ownerUid", strVal(payload.ownerUid))
                .put("childId", strVal(payload.childId))
                .put("deviceAuthUid", strVal(authRes.uid))
                .put("provisioningMode", strVal(provisioningMode))
                .put("deviceName", strVal(deviceName.take(80)))
                .put("osVersion", strVal(osVersion.take(40)))
                .put("agentVersion", strVal(AGENT_VERSION))
                .put("syncTransport", strVal("HYBRID"))
                .put("status", strVal("ACTIVE"))
                .put("batteryPercent", intVal(100))
                .put("charging", boolVal(false))
                .put("todayUsedMinutes", intVal(0))
                .put("usageAccessGranted", boolVal(false))
                .put("overlayGranted", boolVal(false))
                .put("vpnRunning", boolVal(false))
                .put("batteryUnoptimized", boolVal(false))
                .put("privateDnsActive", boolVal(false))
                .put("privateDnsServer", strVal(""))
                .put("appliedPolicyVersion", intVal(0))
                .put("receivedPolicyVersion", intVal(0))
                .put("enforcedPolicyVersion", intVal(0))
                .put("installedApps", JSONObject().put("arrayValue", JSONObject().put("values", JSONArray())))

            val writes = JSONArray()
                .put(
                    JSONObject()
                        .put("update", JSONObject().put("name", pairPath).put("fields", pairUpdateFields))
                        .put(
                            "updateMask",
                            JSONObject().put(
                                "fieldPaths",
                                JSONArray()
                                    .put("status")
                                    .put("claimProof")
                                    .put("claimedByDeviceUid")
                                    .put("claimedDeviceId")
                            )
                        )
                        .put(
                            "updateTransforms",
                            JSONArray()
                                .put(serverTimeTransform("claimedAt"))
                                .put(serverTimeTransform("updatedAt"))
                        )
                )
                .put(
                    JSONObject()
                        .put("update", JSONObject().put("name", authPath).put("fields", authBindingFields))
                        .put("currentDocument", JSONObject().put("exists", false))
                        .put(
                            "updateTransforms",
                            JSONArray()
                                .put(serverTimeTransform("createdAt"))
                                .put(serverTimeTransform("updatedAt"))
                        )
                )
                .put(
                    JSONObject()
                        .put("update", JSONObject().put("name", devPath).put("fields", deviceFields))
                        .put("currentDocument", JSONObject().put("exists", false))
                        .put(
                            "updateTransforms",
                            JSONArray()
                                .put(serverTimeTransform("lastSeenAt"))
                                .put(serverTimeTransform("createdAt"))
                                .put(serverTimeTransform("updatedAt"))
                        )
                )

            val commitUrl = URL("${baseUrl(payload.projectId, payload.databaseId)}:commit")
            val (code, body) = executeRequest(commitUrl, "POST", authRes.idToken, JSONObject().put("writes", writes).toString())
            if (code in 200..299) {
                val childSession = ChildDeviceCloudSession(
                    projectId = payload.projectId,
                    databaseId = payload.databaseId,
                    apiKey = payload.apiKey,
                    familyId = payload.familyId,
                    familyName = payload.familyName,
                    ownerUid = payload.ownerUid,
                    childId = payload.childId,
                    childName = payload.childName,
                    deviceId = safeDeviceId,
                    deviceAuthUid = authRes.uid,
                    deviceRefreshToken = authRes.refreshToken,
                    deviceIdToken = authRes.idToken,
                    idTokenExpiresAtMs = authRes.expiresAtMs,
                    hmacSecretHex = payload.hmacSecretHex,
                    guardianPinHash = "",
                    policyPublicKeySpkiB64 = payload.policyPublicKeySpkiB64
                )
                PairingClaimResult(true, childSession = childSession, message = "Child device bound via isolated cloud identity (${payload.protocol})")
            } else {
                PairingClaimResult(false, message = "Pairing claim rejected (HTTP $code): session expired, already claimed, or invalid proof. ${body.take(120)}")
            }
        } catch (t: Throwable) {
            PairingClaimResult(false, message = "Claim failed (${t.message ?: "offline"})")
        }
    }

    /**
     * Bound Child fetches ONLY its own children/{childId} document (never /families/{fid}).
     * Automatically refreshes its isolated device ID token if expired or near expiry.
     */
    suspend fun fetchChildPolicyForDevice(session: ChildDeviceCloudSession): CloudPolicyFetchResult =
        withContext(Dispatchers.IO) {
            try {
                var active = ensureFreshChildSession(session)
                val url = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/children/${active.childId}")
                var (code, body) = executeRequest(url, "GET", active.deviceIdToken, null)
                if (code == 401 && active.deviceRefreshToken.isNotBlank()) {
                    active = ensureFreshChildSession(active, forceRefresh = true)
                    val retry = executeRequest(url, "GET", active.deviceIdToken, null)
                    code = retry.first
                    body = retry.second
                }
                if (code != 200) {
                    val msg = if (code == 403) "Device revoked or access denied (HTTP 403)" else "Cloud fetch HTTP $code"
                    return@withContext CloudPolicyFetchResult(
                        success = false,
                        refreshedToken = active.deviceIdToken,
                        refreshedRefreshToken = active.deviceRefreshToken,
                        refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                        message = msg
                    )
                }
                parseChildPolicyDocument(
                    body = body,
                    familyId = active.familyId,
                    childId = active.childId,
                    refreshedToken = active.deviceIdToken,
                    refreshedRefreshToken = active.deviceRefreshToken,
                    refreshedExpiresAtMs = active.idTokenExpiresAtMs
                )
            } catch (t: Throwable) {
                CloudPolicyFetchResult(false, message = "Cloud unreachable (${t.message ?: "offline"})")
            }
        }

    /**
     * Bound Child updates its own devices/{deviceId} document via updateMask so createdAt/ownerUid/deviceAuthUid remain intact.
     */
    suspend fun pushChildDeviceTelemetry(
        session: ChildDeviceCloudSession,
        telemetry: OfflineChildTelemetry
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshChildSession(session)
            val safeDeviceId = active.deviceId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val fullName = docPath(active.projectId, active.databaseId, "families/${active.familyId}/devices/$safeDeviceId")
            val statusStr = if (telemetry.usageAccessGranted && telemetry.overlayGranted) "ACTIVE" else "DEGRADED"

            val installedValues = JSONArray().apply {
                telemetry.installedApps.take(80).forEach { app ->
                    put(
                        JSONObject().put(
                            "mapValue",
                            JSONObject().put(
                                "fields",
                                JSONObject()
                                    .put("packageName", strVal(app.packageName.take(120)))
                                    .put("appName", strVal(app.appName.take(80)))
                                    .put("category", strVal(app.category.take(32)))
                                    .put("usedMinutesToday", intVal(app.usedMinutesToday))
                            )
                        )
                    )
                }
            }

            val normalizedPerms = telemetry.permissions.normalized()
            val coarseModel = telemetry.model.ifBlank { "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim() }.take(80)
            val safeConnectivity = if (telemetry.connectivity in listOf(
                    FamilyGovernanceConstants.CONN_CLOUD_ONLINE,
                    FamilyGovernanceConstants.CONN_LAN_ONLY,
                    FamilyGovernanceConstants.CONN_HYBRID_ONLINE,
                    FamilyGovernanceConstants.CONN_OFFLINE
                )
            ) telemetry.connectivity else FamilyGovernanceConstants.CONN_HYBRID_ONLINE

            val docFields = JSONObject()
                .put("deviceName", strVal(telemetry.deviceName.take(80)))
                .put("model", strVal(coarseModel))
                .put("osVersion", strVal("Android ${android.os.Build.VERSION.RELEASE}".take(40)))
                .put("agentVersion", strVal(AGENT_VERSION))
                .put("provisioningMode", strVal(telemetry.provisioningMode))
                .put("syncTransport", strVal("HYBRID"))
                .put("connectivity", strVal(safeConnectivity))
                .put("status", strVal(statusStr))
                .put("batteryPercent", intVal(telemetry.batteryPercent.coerceIn(0, 100)))
                .put("charging", boolVal(telemetry.charging))
                .put("todayUsedMinutes", intVal(telemetry.todayTotalUsedMinutes.coerceIn(0, 1440)))
                .put("usageAccessGranted", boolVal(telemetry.usageAccessGranted))
                .put("overlayGranted", boolVal(telemetry.overlayGranted))
                .put("vpnRunning", boolVal(telemetry.vpnRunning))
                .put("batteryUnoptimized", boolVal(telemetry.batteryUnoptimized))
                .put("permissions", buildDevicePermissionsValue(normalizedPerms))
                .put("privateDnsActive", boolVal(telemetry.privateDnsActive))
                .put("privateDnsServer", strVal(telemetry.privateDnsServer.take(120)))
                .put("appliedPolicyVersion", intVal(telemetry.enforcedPolicyVersion.coerceAtLeast(0)))
                .put("receivedPolicyVersion", intVal(telemetry.receivedPolicyVersion.coerceAtLeast(0)))
                .put("enforcedPolicyVersion", intVal(telemetry.enforcedPolicyVersion.coerceAtLeast(0)))
                .put("installedApps", JSONObject().put("arrayValue", JSONObject().put("values", installedValues)))

            val maskPaths = JSONArray().apply {
                listOf(
                    "deviceName", "model", "osVersion", "agentVersion", "provisioningMode", "syncTransport",
                    "connectivity", "status", "batteryPercent", "charging", "todayUsedMinutes",
                    "usageAccessGranted", "overlayGranted", "vpnRunning", "batteryUnoptimized", "permissions",
                    "privateDnsActive", "privateDnsServer", "appliedPolicyVersion", "receivedPolicyVersion",
                    "enforcedPolicyVersion", "installedApps"
                ).forEach { put(it) }
            }

            val transforms = JSONArray()
                .put(serverTimeTransform("lastSeenAt"))
                .put(serverTimeTransform("updatedAt"))
            if (telemetry.enforcedPolicyVersion > 0) {
                transforms.put(serverTimeTransform("enforcedAt"))
            }

            val commitBody = JSONObject().put(
                "writes",
                JSONArray().put(
                    JSONObject()
                        .put("update", JSONObject().put("name", fullName).put("fields", docFields))
                        .put("updateMask", JSONObject().put("fieldPaths", maskPaths))
                        .put("updateTransforms", transforms)
                )
            ).toString()

            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            var (code, _) = executeRequest(commitUrl, "POST", active.deviceIdToken, commitBody)
            if (code == 401 && active.deviceRefreshToken.isNotBlank()) {
                active = ensureFreshChildSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.deviceIdToken, commitBody)
                code = retry.first
            }
            CloudSyncResult(
                success = code in 200..299,
                statusCode = code,
                revoked = code == 403,
                refreshedToken = active.deviceIdToken,
                refreshedRefreshToken = active.deviceRefreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = when {
                    code in 200..299 -> "Telemetry synced to Cloud Firestore"
                    code == 403 -> "Device binding revoked (HTTP 403)"
                    else -> "Cloud telemetry HTTP $code"
                }
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Cloud offline (${t.message ?: "network"})")
        }
    }

    /**
     * Idempotent append-only telemetry snapshot in /families/{fid}/telemetry/{eventId}.
     * HTTP 409 ALREADY_EXISTS is treated as idempotent success.
     */
    suspend fun pushTelemetryEvent(
        session: ChildDeviceCloudSession,
        eventId: String,
        dateKey: String,
        telemetry: OfflineChildTelemetry
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshChildSession(session)
            val safeEventId = eventId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val fullName = docPath(active.projectId, active.databaseId, "families/${active.familyId}/telemetry/$safeEventId")

            val topAppsValues = JSONArray().apply {
                telemetry.topAppsUsage.take(15).forEach { app ->
                    put(
                        JSONObject().put(
                            "mapValue",
                            JSONObject().put(
                                "fields",
                                JSONObject()
                                    .put("packageName", strVal(app.packageName.take(120)))
                                    .put("appName", strVal(app.appName.take(80)))
                                    .put("usedMinutesToday", intVal(app.usedMinutesToday))
                                    .put("category", strVal(app.category.take(32)))
                            )
                        )
                    )
                }
            }

            val fields = JSONObject()
                .put("familyId", strVal(active.familyId))
                .put("ownerUid", strVal(active.ownerUid))
                .put("childId", strVal(active.childId))
                .put("deviceId", strVal(active.deviceId))
                .put("dateKey", strVal(dateKey.take(10)))
                .put("todayUsedMinutes", intVal(telemetry.todayTotalUsedMinutes.coerceIn(0, 1440)))
                .put("dnsBlockedCount", intVal(telemetry.dnsQueriesBlocked.coerceIn(0L, 1_000_000L).toInt()))
                .put("enforcedPolicyVersion", intVal(telemetry.enforcedPolicyVersion.coerceAtLeast(0)))
                .put("topApps", JSONObject().put("arrayValue", JSONObject().put("values", topAppsValues)))

            val commitBody = JSONObject().put(
                "writes",
                JSONArray().put(
                    JSONObject()
                        .put("update", JSONObject().put("name", fullName).put("fields", fields))
                        .put("currentDocument", JSONObject().put("exists", false))
                        .put("updateTransforms", JSONArray().put(serverTimeTransform("createdAt")))
                )
            ).toString()

            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            var (code, _) = executeRequest(commitUrl, "POST", active.deviceIdToken, commitBody)
            if (code == 401 && active.deviceRefreshToken.isNotBlank()) {
                active = ensureFreshChildSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.deviceIdToken, commitBody)
                code = retry.first
            }
            CloudSyncResult(
                success = code in 200..299 || code == 409,
                statusCode = code,
                revoked = code == 403,
                refreshedToken = active.deviceIdToken,
                refreshedRefreshToken = active.deviceRefreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = if (code == 409) "Telemetry event already deduplicated" else "Telemetry event HTTP $code"
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = t.message ?: "telemetry event offline")
        }
    }

    suspend fun pushChildAuditEntry(
        session: ChildDeviceCloudSession,
        entry: OfflineAuditEntry
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshChildSession(session)
            val safeId = entry.id.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val fullName = docPath(active.projectId, active.databaseId, "families/${active.familyId}/auditLogs/$safeId")
            val fields = JSONObject()
                .put("familyId", strVal(active.familyId))
                .put("ownerUid", strVal(active.ownerUid))
                .put("actorType", strVal("CHILD_DEVICE"))
                .put("action", strVal(entry.action.take(64)))
                .put("severity", strVal(entry.severity))
                .put("target", strVal(entry.target.take(100)))
                .put("details", strVal(entry.details.ifBlank { entry.action }.take(300)))

            val commitBody = JSONObject().put(
                "writes",
                JSONArray().put(
                    JSONObject()
                        .put("update", JSONObject().put("name", fullName).put("fields", fields))
                        .put("currentDocument", JSONObject().put("exists", false))
                        .put("updateTransforms", JSONArray().put(serverTimeTransform("createdAt")))
                )
            ).toString()

            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            var (code, _) = executeRequest(commitUrl, "POST", active.deviceIdToken, commitBody)
            if (code == 401 && active.deviceRefreshToken.isNotBlank()) {
                active = ensureFreshChildSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.deviceIdToken, commitBody)
                code = retry.first
            }
            CloudSyncResult(
                success = code in 200..299 || code == 409,
                statusCode = code,
                revoked = code == 403,
                refreshedToken = active.deviceIdToken,
                refreshedRefreshToken = active.deviceRefreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = "Audit sync HTTP $code"
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = t.message ?: "audit error")
        }
    }

    suspend fun pushChildExtraTimeRequest(
        session: ChildDeviceCloudSession,
        request: OfflineExtraTimeRequest,
        childName: String
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshChildSession(session)
            val safeId = request.requestId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val fullName = docPath(active.projectId, active.databaseId, "families/${active.familyId}/requests/$safeId")
            val fields = JSONObject()
                .put("familyId", strVal(active.familyId))
                .put("ownerUid", strVal(active.ownerUid))
                .put("childId", strVal(active.childId))
                .put("childName", strVal(childName.take(60)))
                .put("packageName", strVal(request.packageName.take(120)))
                .put("appName", strVal(request.appName.take(80)))
                .put("requestedMinutes", intVal(request.requestedMinutes.coerceIn(5, 120)))
                .put("reason", strVal((request.reason ?: "").take(200)))
                .put("status", strVal("PENDING"))

            val commitBody = JSONObject().put(
                "writes",
                JSONArray().put(
                    JSONObject()
                        .put("update", JSONObject().put("name", fullName).put("fields", fields))
                        .put("currentDocument", JSONObject().put("exists", false))
                        .put(
                            "updateTransforms",
                            JSONArray()
                                .put(serverTimeTransform("createdAt"))
                                .put(serverTimeTransform("updatedAt"))
                        )
                )
            ).toString()

            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            var (code, _) = executeRequest(commitUrl, "POST", active.deviceIdToken, commitBody)
            if (code == 401 && active.deviceRefreshToken.isNotBlank()) {
                active = ensureFreshChildSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.deviceIdToken, commitBody)
                code = retry.first
            }
            CloudSyncResult(
                success = code in 200..299 || code == 409,
                statusCode = code,
                revoked = code == 403,
                refreshedToken = active.deviceIdToken,
                refreshedRefreshToken = active.deviceRefreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = "Request sync HTTP $code"
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = t.message ?: "request sync error")
        }
    }

    /**
     * Verifies whether a Child device has truly been revoked by checking deviceAuth/{uid} and devices/{deviceId}.
     * Prevents false-positive unpairing on transient HTTP 403 token/schema errors.
     */
    suspend fun verifyChildDeviceRevoked(session: ChildDeviceCloudSession): Boolean = withContext(Dispatchers.IO) {
        try {
            val active = ensureFreshChildSession(session, forceRefresh = true)
            val authUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/deviceAuth/${active.deviceAuthUid}")
            val (aCode, aBody) = executeRequest(authUrl, "GET", active.deviceIdToken, null)
            if (aCode == 404) return@withContext true
            if (aCode == 200) {
                val status = fsString(runCatching { JSONObject(aBody).optJSONObject("fields") }.getOrNull(), "status")
                if (status.equals("REVOKED", ignoreCase = true)) return@withContext true
            }
            val safeDev = active.deviceId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val devUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/devices/$safeDev")
            val (dCode, dBody) = executeRequest(devUrl, "GET", active.deviceIdToken, null)
            if (dCode == 404) return@withContext true
            if (dCode == 200) {
                val status = fsString(runCatching { JSONObject(dBody).optJSONObject("fields") }.getOrNull(), "status")
                if (status.equals("REVOKED", ignoreCase = true)) return@withContext true
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Parent pulls extra-time requests & direct bonus grants from /families/{fid}/requests over Cloud Firestore.
     */
    suspend fun fetchFamilyRequests(
        parentSession: ParentCloudSession,
        childId: String = ""
    ): FamilyRequestsFetchResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val url = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/requests?pageSize=35")
            var (code, body) = executeRequest(url, "GET", active.idToken, null)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(url, "GET", active.idToken, null)
                code = retry.first
                body = retry.second
            }
            if (code != 200) {
                return@withContext FamilyRequestsFetchResult(
                    success = false,
                    refreshedSession = active,
                    message = friendlyFirestoreError(code, body)
                )
            }
            val docs = JSONObject(body).optJSONArray("documents") ?: JSONArray()
            val list = mutableListOf<OfflineExtraTimeRequest>()
            for (i in 0 until docs.length()) {
                val doc = docs.optJSONObject(i) ?: continue
                val fields = doc.optJSONObject("fields") ?: continue
                val docChildId = fsString(fields, "childId") ?: continue
                if (childId.isNotBlank() && docChildId != childId) continue
                val reqId = doc.optString("name", "").substringAfterLast('/')
                if (reqId.isBlank()) continue
                val createdMs = fsTimestampMs(fields, "createdAt").takeIf { it > 0L } ?: System.currentTimeMillis()
                list.add(
                    OfflineExtraTimeRequest(
                        requestId = reqId,
                        packageName = fsString(fields, "packageName") ?: "device.all",
                        appName = fsString(fields, "appName") ?: "Screen Time",
                        requestedMinutes = fsInt(fields, "requestedMinutes") ?: 15,
                        reason = fsString(fields, "reason")?.takeIf { it.isNotBlank() },
                        status = fsString(fields, "status") ?: "PENDING",
                        requestedAtMillis = createdMs,
                        expiresAtMillis = createdMs + 15 * 60_000L
                    )
                )
            }
            val sorted = list.sortedByDescending { it.requestedAtMillis }
            FamilyRequestsFetchResult(
                success = true,
                requests = sorted,
                refreshedSession = active,
                message = "Loaded ${sorted.size} cloud extra-time requests"
            )
        } catch (t: Throwable) {
            FamilyRequestsFetchResult(false, message = "Cloud requests offline (${t.message ?: "network"})")
        }
    }

    /**
     * Parent approves or denies a pending extra-time request directly in Cloud Firestore.
     * Enforces firestore.rules affectedKeys().hasOnly(['status', 'updatedAt']).
     */
    suspend fun resolveExtraTimeRequest(
        parentSession: ParentCloudSession,
        requestId: String,
        approved: Boolean
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val safeId = requestId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val fullName = docPath(active.projectId, active.databaseId, "families/${active.familyId}/requests/$safeId")
            val nextStatus = if (approved) "APPROVED" else "DENIED"
            val fields = JSONObject().put("status", strVal(nextStatus))
            val commitBody = JSONObject().put(
                "writes",
                JSONArray().put(
                    JSONObject()
                        .put("update", JSONObject().put("name", fullName).put("fields", fields))
                        .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("status")))
                        .put("updateTransforms", JSONArray().put(serverTimeTransform("updatedAt")))
                )
            ).toString()
            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            var (code, body) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.idToken, commitBody)
                code = retry.first
                body = retry.second
            }
            CloudSyncResult(
                success = code in 200..299,
                statusCode = code,
                refreshedToken = active.idToken,
                refreshedRefreshToken = active.refreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = when {
                    code in 200..299 -> if (approved) "Approved request over Cloud Firestore" else "Denied request over Cloud Firestore"
                    code == 403 && approved -> "Request approval denied (HTTP 403): 15-min approval window may have expired. Use Direct Bonus Time instead."
                    else -> friendlyFirestoreError(code, body)
                }
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Cloud decision offline (${t.message ?: "network"})")
        }
    }

    /**
     * Parent sends a direct bonus time grant (GRANTED_DIRECT) over Cloud Firestore without waiting for a Child request.
     */
    suspend fun createDirectBonusGrantInCloud(
        parentSession: ParentCloudSession,
        childId: String,
        childName: String,
        packageName: String,
        appName: String,
        minutes: Int,
        reason: String
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val safeChildId = ChildRosterReconciler.buildIdempotentChildId(childId)
            val reqId = "direct_${System.currentTimeMillis().toString(36)}_${OfflineCryptoHelper.generateSecretHex(4)}"
            val fullName = docPath(active.projectId, active.databaseId, "families/${active.familyId}/requests/$reqId")
            val safePkg = packageName.trim().ifBlank { "device.all" }.take(120)
            val safeApp = appName.trim().ifBlank { "All Apps Bonus" }.take(80)
            val safeMins = minutes.coerceIn(5, 120)
            val fields = JSONObject()
                .put("familyId", strVal(active.familyId))
                .put("ownerUid", strVal(active.ownerUid))
                .put("childId", strVal(safeChildId))
                .put("childName", strVal(childName.trim().ifBlank { "Child" }.take(60)))
                .put("packageName", strVal(safePkg))
                .put("appName", strVal(safeApp))
                .put("requestedMinutes", intVal(safeMins))
                .put("reason", strVal(reason.trim().ifBlank { "Direct bonus time granted by parent" }.take(200)))
                .put("status", strVal("GRANTED_DIRECT"))
            val commitBody = JSONObject().put(
                "writes",
                JSONArray().put(
                    JSONObject()
                        .put("update", JSONObject().put("name", fullName).put("fields", fields))
                        .put("currentDocument", JSONObject().put("exists", false))
                        .put(
                            "updateTransforms",
                            JSONArray()
                                .put(serverTimeTransform("createdAt"))
                                .put(serverTimeTransform("updatedAt"))
                        )
                )
            ).toString()
            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            var (code, body) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.idToken, commitBody)
                code = retry.first
                body = retry.second
            }
            CloudSyncResult(
                success = code in 200..299,
                statusCode = code,
                refreshedToken = active.idToken,
                refreshedRefreshToken = active.refreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = if (code in 200..299) {
                    "Sent +${safeMins}m direct bonus time ($safeApp) over Cloud"
                } else {
                    friendlyFirestoreError(code, body)
                }
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Direct bonus offline (${t.message ?: "network"})")
        }
    }

    /**
     * Bound Child queries its own scoped requests (APPROVED, DENIED, GRANTED_DIRECT) over Cloud Firestore
     * using structuredQuery filtering familyId == active.familyId && childId == active.childId.
     */
    suspend fun fetchChildRequestsForDevice(
        session: ChildDeviceCloudSession
    ): ChildRequestsFetchResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshChildSession(session)
            val queryUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}:runQuery")
            val structuredQuery = JSONObject().put(
                "structuredQuery",
                JSONObject()
                    .put("from", JSONArray().put(JSONObject().put("collectionId", "requests")))
                    .put(
                        "where",
                        JSONObject().put(
                            "compositeFilter",
                            JSONObject()
                                .put("op", "AND")
                                .put(
                                    "filters",
                                    JSONArray()
                                        .put(
                                            JSONObject().put(
                                                "fieldFilter",
                                                JSONObject()
                                                    .put("field", JSONObject().put("fieldPath", "familyId"))
                                                    .put("op", "EQUAL")
                                                    .put("value", strVal(active.familyId))
                                            )
                                        )
                                        .put(
                                            JSONObject().put(
                                                "fieldFilter",
                                                JSONObject()
                                                    .put("field", JSONObject().put("fieldPath", "childId"))
                                                    .put("op", "EQUAL")
                                                    .put("value", strVal(active.childId))
                                            )
                                        )
                                )
                        )
                    )
                    .put("limit", 25)
            ).toString()

            var (code, body) = executeRequest(queryUrl, "POST", active.deviceIdToken, structuredQuery)
            if (code == 401 && active.deviceRefreshToken.isNotBlank()) {
                active = ensureFreshChildSession(active, forceRefresh = true)
                val retry = executeRequest(queryUrl, "POST", active.deviceIdToken, structuredQuery)
                code = retry.first
                body = retry.second
            }
            if (code !in 200..299) {
                return@withContext ChildRequestsFetchResult(
                    success = false,
                    refreshedToken = active.deviceIdToken,
                    refreshedRefreshToken = active.deviceRefreshToken,
                    refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                    message = "Child requests HTTP $code"
                )
            }
            val arr = runCatching { JSONArray(body) }.getOrNull() ?: JSONArray()
            val list = mutableListOf<OfflineExtraTimeRequest>()
            for (i in 0 until arr.length()) {
                val doc = arr.optJSONObject(i)?.optJSONObject("document") ?: continue
                val fields = doc.optJSONObject("fields") ?: continue
                val reqId = doc.optString("name", "").substringAfterLast('/')
                if (reqId.isBlank()) continue
                val createdMs = fsTimestampMs(fields, "createdAt").takeIf { it > 0L } ?: System.currentTimeMillis()
                list.add(
                    OfflineExtraTimeRequest(
                        requestId = reqId,
                        packageName = fsString(fields, "packageName") ?: "device.all",
                        appName = fsString(fields, "appName") ?: "Screen Time",
                        requestedMinutes = fsInt(fields, "requestedMinutes") ?: 15,
                        reason = fsString(fields, "reason")?.takeIf { it.isNotBlank() },
                        status = fsString(fields, "status") ?: "PENDING",
                        requestedAtMillis = createdMs,
                        expiresAtMillis = createdMs + 15 * 60_000L
                    )
                )
            }
            ChildRequestsFetchResult(
                success = true,
                requests = list.sortedByDescending { it.requestedAtMillis },
                refreshedToken = active.deviceIdToken,
                refreshedRefreshToken = active.deviceRefreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = "Synced ${list.size} cloud request updates"
            )
        } catch (t: Throwable) {
            ChildRequestsFetchResult(false, message = "Child requests offline (${t.message ?: "network"})")
        }
    }

    /**
     * Live 5-Point Firebase Auth & Cloud Sync Diagnostic Probe for Parent & Child Android Modes.
     */
    suspend fun runLiveAuthAndSyncDiagnostic(
        parentSession: ParentCloudSession? = null,
        childSession: ChildDeviceCloudSession? = null,
        activeChildId: String = "",
        localPolicyVersion: Int = 0,
        apiKey: String = DEFAULT_API_KEY
    ): List<CloudDiagnosticCheckItem> = withContext(Dispatchers.IO) {
        val checks = mutableListOf<CloudDiagnosticCheckItem>()
        val probeKey = parentSession?.apiKey?.ifBlank { apiKey }
            ?: childSession?.apiKey?.ifBlank { apiKey }
            ?: apiKey

        // 1. Auth & Verification Check
        var freshParent: ParentCloudSession? = parentSession
        var freshChild: ChildDeviceCloudSession? = childSession
        if (parentSession != null) {
            freshParent = ensureFreshParentSession(parentSession, forceRefresh = true)
            val acct = lookupGuardianAccount(freshParent.idToken, freshParent.apiKey)
            if (acct.success && acct.emailVerified) {
                checks.add(
                    CloudDiagnosticCheckItem(
                        id = "auth_verify",
                        label = "Guardian Email Verification",
                        status = "PASS",
                        detail = "Verified Guardian (${acct.email.ifBlank { freshParent.email }})"
                    )
                )
            } else if (acct.success && !acct.emailVerified) {
                checks.add(
                    CloudDiagnosticCheckItem(
                        id = "auth_verify",
                        label = "Guardian Email Verification",
                        status = "FAIL",
                        detail = "Email (${acct.email.ifBlank { freshParent.email }}) is NOT verified yet — Firestore blocks all writes & QR generation with HTTP 403.",
                        fixHint = "Open the verification email sent by Firebase Auth, click the link, then tap Sync Now."
                    )
                )
            } else {
                checks.add(
                    CloudDiagnosticCheckItem(
                        id = "auth_verify",
                        label = "Guardian Email Verification",
                        status = "WARN",
                        detail = "Could not verify account status (${acct.message}).",
                        fixHint = "Check internet connectivity or sign out and sign back in."
                    )
                )
            }
        } else if (childSession != null) {
            freshChild = ensureFreshChildSession(childSession, forceRefresh = true)
            val ok = freshChild.deviceIdToken.isNotBlank() && freshChild.deviceAuthUid.isNotBlank()
            checks.add(
                CloudDiagnosticCheckItem(
                    id = "auth_verify",
                    label = "Isolated Child Device Identity",
                    status = if (ok) "PASS" else "FAIL",
                    detail = if (ok) "Active Anonymous UID (${freshChild.deviceAuthUid.take(10)}...) · Token refreshed." else "Missing device auth token.",
                    fixHint = if (ok) "" else "Re-scan a 15-minute FGCHILD31 QR code from Parent Mode."
                )
            )
        } else {
            checks.add(
                CloudDiagnosticCheckItem(
                    id = "auth_verify",
                    label = "Cloud Session",
                    status = "FAIL",
                    detail = "No active cloud session linked on this device.",
                    fixHint = "Sign in (Parent) or scan a 15-minute FGCHILD31 QR code (Child)."
                )
            )
        }

        // 2. Firebase Anonymous Sign-In Availability Probe (required for Child QR claiming)
        val anonProbe = signInAnonymously(probeKey)
        if (anonProbe.success) {
            checks.add(
                CloudDiagnosticCheckItem(
                    id = "anon_auth",
                    label = "Anonymous Sign-In (Child QR Claiming)",
                    status = "PASS",
                    detail = "Enabled in Firebase Authentication — Child phones can claim FGCHILD31 QR sessions."
                )
            )
        } else {
            val disabled = anonProbe.errorCode.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ||
                anonProbe.errorCode.contains("ADMIN_ONLY_OPERATION", ignoreCase = true)
            checks.add(
                CloudDiagnosticCheckItem(
                    id = "anon_auth",
                    label = "Anonymous Sign-In (Child QR Claiming)",
                    status = if (disabled) "FAIL" else "WARN",
                    detail = if (disabled) {
                        "Anonymous Sign-In is DISABLED in Firebase Console (${anonProbe.errorCode}). Child QR pairing cannot succeed over internet."
                    } else {
                        "Anonymous auth probe returned: ${anonProbe.message}"
                    },
                    fixHint = if (disabled) {
                        "Open Firebase Console -> Authentication -> Sign-in method -> Enable 'Anonymous'."
                    } else {
                        "Verify internet connectivity and Firebase API key."
                    }
                )
            )
        }

        // 3. Family & Binding Integrity
        if (freshParent != null) {
            val famUrl = URL("${baseUrl(freshParent.projectId, freshParent.databaseId)}/families/${freshParent.familyId}")
            val (fCode, fBody) = executeRequest(famUrl, "GET", freshParent.idToken, null)
            val memUrl = URL("${baseUrl(freshParent.projectId, freshParent.databaseId)}/families/${freshParent.familyId}/members/${freshParent.ownerUid}")
            val (mCode, _) = executeRequest(memUrl, "GET", freshParent.idToken, null)
            if (fCode == 200) {
                val famOwner = fsString(runCatching { JSONObject(fBody).optJSONObject("fields") }.getOrNull(), "ownerUid") ?: ""
                val ownerMatch = famOwner == freshParent.ownerUid
                checks.add(
                    CloudDiagnosticCheckItem(
                        id = "family_integrity",
                        label = "Family & Guardian Membership",
                        status = if (ownerMatch) "PASS" else "WARN",
                        detail = "Family ${freshParent.familyId} accessible · ownerUid ${if (ownerMatch) "matches" else "differs ($famOwner)"} · member doc HTTP $mCode.",
                        fixHint = if (ownerMatch) "" else "Tap Sync Now to align ownerUid."
                    )
                )
            } else {
                checks.add(
                    CloudDiagnosticCheckItem(
                        id = "family_integrity",
                        label = "Family & Guardian Membership",
                        status = "FAIL",
                        detail = "Family read returned HTTP $fCode (${friendlyFirestoreError(fCode, fBody)}).",
                        fixHint = "Verify Guardian email is confirmed and Firestore rules are deployed."
                    )
                )
            }
        } else if (freshChild != null) {
            val authUrl = URL("${baseUrl(freshChild.projectId, freshChild.databaseId)}/families/${freshChild.familyId}/deviceAuth/${freshChild.deviceAuthUid}")
            val (aCode, aBody) = executeRequest(authUrl, "GET", freshChild.deviceIdToken, null)
            val status = fsString(runCatching { JSONObject(aBody).optJSONObject("fields") }.getOrNull(), "status") ?: "UNKNOWN"
            checks.add(
                CloudDiagnosticCheckItem(
                    id = "family_integrity",
                    label = "Child Device Cloud Binding",
                    status = if (aCode == 200 && status == "ACTIVE") "PASS" else "FAIL",
                    detail = if (aCode == 200) "deviceAuth status = $status for family ${freshChild.familyId}." else "deviceAuth lookup HTTP $aCode.",
                    fixHint = if (aCode == 200 && status == "ACTIVE") "" else "Generate a fresh FGCHILD31 QR on Parent and re-pair."
                )
            )
        }

        // 4. Child Profile & Policy Parity
        val targetCid = activeChildId.ifBlank { freshParent?.childId ?: freshChild?.childId ?: "" }
        if (freshParent != null && targetCid.isNotBlank()) {
            val cUrl = URL("${baseUrl(freshParent.projectId, freshParent.databaseId)}/families/${freshParent.familyId}/children/$targetCid")
            val (cCode, cBody) = executeRequest(cUrl, "GET", freshParent.idToken, null)
            if (cCode == 200) {
                val cFields = runCatching { JSONObject(cBody).optJSONObject("fields") }.getOrNull()
                val remoteVer = fsInt(cFields, "policyVersion") ?: 0
                val hasLegacyPin = cFields?.has("guardianPinHash") == true
                checks.add(
                    CloudDiagnosticCheckItem(
                        id = "child_policy",
                        label = "Child Profile & Policy Parity",
                        status = if (!hasLegacyPin) "PASS" else "WARN",
                        detail = "Cloud child '$targetCid' found · Cloud v$remoteVer vs Local v$localPolicyVersion" +
                            if (hasLegacyPin) " · Legacy v3.0 PIN field detected (auto-migrates on Sync Now)." else ".",
                        fixHint = if (hasLegacyPin) "Tap Sync Now once to auto-strip legacy PIN field." else ""
                    )
                )
            } else {
                checks.add(
                    CloudDiagnosticCheckItem(
                        id = "child_policy",
                        label = "Child Profile & Policy Parity",
                        status = "FAIL",
                        detail = "Child profile '$targetCid' returned HTTP $cCode (missing child doc blocks QR generation).",
                        fixHint = "Tap Sync Now or Generate QR to auto-provision the missing child profile in Firestore."
                    )
                )
            }
        } else if (freshChild != null) {
            val pRes = fetchChildPolicyForDevice(freshChild)
            checks.add(
                CloudDiagnosticCheckItem(
                    id = "child_policy",
                    label = "Child Cloud Policy Fetch",
                    status = if (pRes.success) "PASS" else "FAIL",
                    detail = if (pRes.success && pRes.policy != null) {
                        "Fetched Cloud policy v${pRes.policy.version} (${pRes.policy.policyAlgorithm}) · Local v$localPolicyVersion."
                    } else {
                        "Cloud policy fetch failed: ${pRes.message}"
                    },
                    fixHint = if (pRes.success) "" else "Check internet access and ensure Parent has published a policy."
                )
            )
        }

        // 5. Device Heartbeat & Requests Channel
        if (freshParent != null) {
            val devRes = fetchFamilyDevices(freshParent)
            val reqRes = fetchFamilyRequests(freshParent, targetCid)
            val activeDevs = devRes.devices.filter { it.status != "REVOKED" }
            val ok = devRes.success && reqRes.success
            checks.add(
                CloudDiagnosticCheckItem(
                    id = "sync_channel",
                    label = "Devices & Cloud Requests Channel",
                    status = when {
                        !ok -> "FAIL"
                        activeDevs.isEmpty() -> "WARN"
                        else -> "PASS"
                    },
                    detail = if (ok) {
                        "Devices reachable (${activeDevs.size} active) · Cloud requests reachable (${reqRes.requests.size} total)."
                    } else {
                        "Devices: ${devRes.message} · Requests: ${reqRes.message}"
                    },
                    fixHint = when {
                        !ok -> "Ensure latest Firestore rules are deployed and Guardian email is verified."
                        activeDevs.isEmpty() -> "No active Child device linked yet — scan the 15-min FGCHILD31 QR on the Child phone."
                        else -> ""
                    }
                )
            )
        } else if (freshChild != null) {
            val reqRes = fetchChildRequestsForDevice(freshChild)
            checks.add(
                CloudDiagnosticCheckItem(
                    id = "sync_channel",
                    label = "Cloud Requests & Heartbeat Channel",
                    status = if (reqRes.success) "PASS" else "FAIL",
                    detail = if (reqRes.success) {
                        "Two-way Cloud requests channel active (${reqRes.requests.size} records synced)."
                    } else {
                        "Child requests query failed: ${reqRes.message}"
                    },
                    fixHint = if (reqRes.success) "" else "Ensure latest Firestore rules are deployed and tap Sync Now."
                )
            )
        }

        checks
    }

    /**
     * P0-2 SyncCursor upsert for Child Mode (/families/{fid}/syncCursors/{deviceId}).
     */
    suspend fun upsertChildSyncCursor(
        session: ChildDeviceCloudSession,
        lastReconciledPolicyVersion: Int,
        lastPolicyChecksum: String,
        lastAckedEventId: String,
        pendingOutboxCount: Int,
        transportMode: String
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshChildSession(session)
            val safeDev = active.deviceId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val fullName = docPath(active.projectId, active.databaseId, "families/${active.familyId}/syncCursors/$safeDev")
            val safeTransport = transportMode.uppercase().let {
                if (it in listOf("CLOUD", "LAN", "HYBRID", "OFFLINE")) it else "CLOUD"
            }
            val fields = JSONObject()
                .put("familyId", strVal(active.familyId))
                .put("ownerUid", strVal(active.ownerUid))
                .put("deviceId", strVal(safeDev))
                .put("role", strVal("CHILD"))
                .put("lastReconciledPolicyVersion", intVal(lastReconciledPolicyVersion.coerceAtLeast(0)))
                .put("lastPolicyChecksum", strVal(lastPolicyChecksum.take(64)))
                .put("lastAckedEventId", strVal(lastAckedEventId.take(128)))
                .put("pendingOutboxCount", intVal(pendingOutboxCount.coerceIn(0, 1000)))
                .put("transportMode", strVal(safeTransport))
                .put("schemaVersion", intVal(3))
            val commitBody = JSONObject().put(
                "writes",
                JSONArray().put(
                    JSONObject()
                        .put("update", JSONObject().put("name", fullName).put("fields", fields))
                        .put(
                            "updateTransforms",
                            JSONArray()
                                .put(serverTimeTransform("lastSyncAt"))
                                .put(serverTimeTransform("updatedAt"))
                        )
                )
            ).toString()
            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            var (code, _) = executeRequest(commitUrl, "POST", active.deviceIdToken, commitBody)
            if (code == 401 && active.deviceRefreshToken.isNotBlank()) {
                active = ensureFreshChildSession(active, forceRefresh = true)
                code = executeRequest(commitUrl, "POST", active.deviceIdToken, commitBody).first
            }
            CloudSyncResult(
                success = code in 200..299,
                statusCode = code,
                revoked = code == 403,
                refreshedToken = active.deviceIdToken,
                refreshedRefreshToken = active.deviceRefreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = "Child syncCursor HTTP $code"
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "syncCursor offline (${t.message})")
        }
    }

    /**
     * P0-2 SyncCursor upsert for Parent Mode (/families/{fid}/syncCursors/parent_{uid}).
     */
    suspend fun upsertParentSyncCursor(
        parentSession: ParentCloudSession,
        lastReconciledPolicyVersion: Int,
        lastPolicyChecksum: String,
        lastAckedEventId: String,
        pendingOutboxCount: Int,
        transportMode: String
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val safeDev = "parent_${active.ownerUid.take(24)}".replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val fullName = docPath(active.projectId, active.databaseId, "families/${active.familyId}/syncCursors/$safeDev")
            val safeTransport = transportMode.uppercase().let {
                if (it in listOf("CLOUD", "LAN", "HYBRID", "OFFLINE")) it else "CLOUD"
            }
            val fields = JSONObject()
                .put("familyId", strVal(active.familyId))
                .put("ownerUid", strVal(active.ownerUid))
                .put("deviceId", strVal(safeDev))
                .put("role", strVal("PARENT"))
                .put("lastReconciledPolicyVersion", intVal(lastReconciledPolicyVersion.coerceAtLeast(0)))
                .put("lastPolicyChecksum", strVal(lastPolicyChecksum.take(64)))
                .put("lastAckedEventId", strVal(lastAckedEventId.take(128)))
                .put("pendingOutboxCount", intVal(pendingOutboxCount.coerceIn(0, 1000)))
                .put("transportMode", strVal(safeTransport))
                .put("schemaVersion", intVal(3))
            val commitBody = JSONObject().put(
                "writes",
                JSONArray().put(
                    JSONObject()
                        .put("update", JSONObject().put("name", fullName).put("fields", fields))
                        .put(
                            "updateTransforms",
                            JSONArray()
                                .put(serverTimeTransform("lastSyncAt"))
                                .put(serverTimeTransform("updatedAt"))
                        )
                )
            ).toString()
            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            var (code, _) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                code = executeRequest(commitUrl, "POST", active.idToken, commitBody).first
            }
            CloudSyncResult(
                success = code in 200..299,
                statusCode = code,
                refreshedToken = active.idToken,
                refreshedRefreshToken = active.refreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = "Parent syncCursor HTTP $code"
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "syncCursor offline (${t.message})")
        }
    }

    private fun updateFamilyDeletionCheckpoint(
        active: ParentCloudSession,
        checkpoint: String,
        setClosingStatus: Boolean
    ): Pair<Int, String> {
        val famPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}")
        val fields = JSONObject().put("deletionCheckpoint", strVal(checkpoint.take(120)))
        val maskPaths = JSONArray().put("deletionCheckpoint")
        val transforms = JSONArray().put(serverTimeTransform("updatedAt"))
        if (setClosingStatus) {
            fields.put("status", strVal(FamilyGovernanceConstants.FAMILY_CLOSING))
            maskPaths.put("status")
            transforms.put(serverTimeTransform("closingInitiatedAt"))
        }
        val write = JSONObject()
            .put("update", JSONObject().put("name", famPath).put("fields", fields))
            .put("updateMask", JSONObject().put("fieldPaths", maskPaths))
            .put("currentDocument", JSONObject().put("exists", true))
            .put("updateTransforms", transforms)
        val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
        return executeRequest(commitUrl, "POST", active.idToken, JSONObject().put("writes", JSONArray().put(write)).toString())
    }

    /**
     * Phase 8 (FR-15 / FG30-FR-030): Complete, Resumable, Verified Family Closure.
     * Stage 1: Irreversible CLOSING lifecycle lock (blocks all operational writes server-side).
     * Stage 2: Paginated revocation of all active bound devices + deviceAuth bindings.
     * Stage 3: Paginated nextPageToken deletion across all 13 listable subcollections + deterministic guardianSecurity/{ownerUid}.
     * Stage 4: Post-delete paginated verification pass across all 14 subcollections (fail-closed if any doc remains).
     * Stage 5: Atomic commit deleting families/{familyId} and guardianFamilyIndex/{ownerUid}.
     */
    suspend fun deleteFamilyInCloudVerified(parentSession: ParentCloudSession): FamilyDeletionResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            val famUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}")
            val (famGetCode, famGetBody) = executeRequest(famUrl, "GET", active.idToken, null)

            if (famGetCode == 404) {
                // Family root already gone; clean up ownership index if still present
                val idxDelete = JSONArray().put(
                    JSONObject().put("delete", docPath(active.projectId, active.databaseId, "guardianFamilyIndex/${active.ownerUid}"))
                )
                val (idxCode, idxBody) = executeRequest(commitUrl, "POST", active.idToken, JSONObject().put("writes", idxDelete).toString())
                return@withContext if (idxCode in 200..299 || idxCode == 404) {
                    FamilyDeletionResult(
                        success = true,
                        closingLockApplied = true,
                        rootAndIndexDeleted = true,
                        lastCheckpoint = "COMPLETED",
                        statusCode = idxCode,
                        message = "Family workspace already removed; ownership index finalized."
                    )
                } else {
                    FamilyDeletionResult(
                        success = false,
                        resumable = true,
                        statusCode = idxCode,
                        message = friendlyFirestoreError(idxCode, idxBody)
                    )
                }
            }
            if (famGetCode != 200) {
                return@withContext FamilyDeletionResult(
                    success = false,
                    resumable = true,
                    statusCode = famGetCode,
                    message = friendlyFirestoreError(famGetCode, famGetBody)
                )
            }

            // Stage 1: Apply (or resume) irreversible CLOSING lock on family root
            val existingStatus = runCatching {
                JSONObject(famGetBody).optJSONObject("fields")?.optJSONObject("status")?.optString("stringValue", "") ?: ""
            }.getOrDefault("")
            var lastCheckpoint = FamilyDeletionSubcollections.checkpoint("REVOKING_DEVICES")
            val (lockCode, lockBody) = updateFamilyDeletionCheckpoint(
                active = active,
                checkpoint = lastCheckpoint,
                setClosingStatus = existingStatus != FamilyGovernanceConstants.FAMILY_CLOSING
            )
            if (lockCode !in 200..299) {
                return@withContext FamilyDeletionResult(
                    success = false,
                    closingLockApplied = existingStatus == FamilyGovernanceConstants.FAMILY_CLOSING,
                    resumable = true,
                    lastCheckpoint = lastCheckpoint,
                    statusCode = lockCode,
                    message = "Failed to lock family in CLOSING state: ${friendlyFirestoreError(lockCode, lockBody)}"
                )
            }

            // Stage 2: Paginated revocation of active devices and deviceAuth bindings
            var devicesRevoked = 0
            for (revSub in listOf("devices", "deviceAuth")) {
                var pageToken = ""
                var pageNum = 0
                do {
                    pageNum++
                    val tokenParam = if (pageToken.isNotBlank()) "&pageToken=${URLEncoder.encode(pageToken, "UTF-8")}" else ""
                    val listUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/$revSub?pageSize=${FamilyDeletionSubcollections.DEFAULT_PAGE_SIZE}$tokenParam")
                    val (lCode, lBody) = executeRequest(listUrl, "GET", active.idToken, null)
                    if (lCode != 200) break
                    val resp = JSONObject(lBody)
                    val docs = resp.optJSONArray("documents")
                    val revWrites = JSONArray()
                    if (docs != null) {
                        for (i in 0 until docs.length()) {
                            val docObj = docs.optJSONObject(i) ?: continue
                            val name = docObj.optString("name", "")
                            val curStatus = docObj.optJSONObject("fields")?.optJSONObject("status")?.optString("stringValue", "") ?: ""
                            if (name.isNotBlank() && curStatus != "REVOKED") {
                                val transforms = JSONArray().put(serverTimeTransform("updatedAt"))
                                if (revSub == "devices") {
                                    transforms.put(serverTimeTransform("revokedAt"))
                                }
                                revWrites.put(
                                    JSONObject()
                                        .put("update", JSONObject().put("name", name).put("fields", JSONObject().put("status", strVal("REVOKED"))))
                                        .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("status")))
                                        .put("currentDocument", JSONObject().put("exists", true))
                                        .put("updateTransforms", transforms)
                                )
                            }
                        }
                    }
                    if (revWrites.length() > 0) {
                        val (rCode, _) = executeRequest(commitUrl, "POST", active.idToken, JSONObject().put("writes", revWrites).toString())
                        if (rCode in 200..299 && revSub == "devices") {
                            devicesRevoked += revWrites.length()
                        }
                    }
                    pageToken = resp.optString("nextPageToken", "")
                } while (pageToken.isNotBlank() && pageNum < FamilyDeletionSubcollections.MAX_PAGES_PER_SUBCOLLECTION)
            }

            // Stage 3: Paginated deletion across all 13 listable subcollections
            var deletedCount = 0
            var totalPages = 0
            for (sub in FamilyDeletionSubcollections.LISTABLE_SUBCOLLECTIONS) {
                var pageNum = 0
                var pageToken = ""
                do {
                    pageNum++
                    totalPages++
                    lastCheckpoint = FamilyDeletionSubcollections.checkpoint("DELETING", "$sub:p$pageNum")
                    val tokenParam = if (pageToken.isNotBlank()) "&pageToken=${URLEncoder.encode(pageToken, "UTF-8")}" else ""
                    val listUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/$sub?pageSize=${FamilyDeletionSubcollections.DEFAULT_PAGE_SIZE}$tokenParam")
                    val (lCode, lBody) = executeRequest(listUrl, "GET", active.idToken, null)
                    if (lCode == 404) break
                    if (lCode != 200) {
                        updateFamilyDeletionCheckpoint(active, lastCheckpoint, setClosingStatus = false)
                        return@withContext FamilyDeletionResult(
                            success = false,
                            closingLockApplied = true,
                            devicesRevoked = devicesRevoked,
                            deletedDocumentCount = deletedCount,
                            pagesProcessed = totalPages,
                            residualSubcollections = listOf(sub),
                            resumable = true,
                            lastCheckpoint = lastCheckpoint,
                            statusCode = lCode,
                            message = "Paginated list failed on $sub: ${friendlyFirestoreError(lCode, lBody)}"
                        )
                    }
                    val resp = JSONObject(lBody)
                    val docs = resp.optJSONArray("documents")
                    val writes = JSONArray()
                    if (docs != null) {
                        for (i in 0 until docs.length()) {
                            val name = docs.optJSONObject(i)?.optString("name", "") ?: ""
                            if (name.isNotBlank()) {
                                writes.put(JSONObject().put("delete", name))
                            }
                        }
                    }
                    if (writes.length() > 0) {
                        val (dCode, dBody) = executeRequest(commitUrl, "POST", active.idToken, JSONObject().put("writes", writes).toString())
                        if (dCode !in 200..299) {
                            updateFamilyDeletionCheckpoint(active, lastCheckpoint, setClosingStatus = false)
                            return@withContext FamilyDeletionResult(
                                success = false,
                                closingLockApplied = true,
                                devicesRevoked = devicesRevoked,
                                deletedDocumentCount = deletedCount,
                                pagesProcessed = totalPages,
                                residualSubcollections = listOf(sub),
                                resumable = true,
                                lastCheckpoint = lastCheckpoint,
                                statusCode = dCode,
                                message = "Batch delete failed on $sub (page $pageNum): ${friendlyFirestoreError(dCode, dBody)}"
                            )
                        }
                        deletedCount += writes.length()
                    }
                    pageToken = resp.optString("nextPageToken", "")
                } while (pageToken.isNotBlank() && pageNum < FamilyDeletionSubcollections.MAX_PAGES_PER_SUBCOLLECTION)
                updateFamilyDeletionCheckpoint(active, FamilyDeletionSubcollections.checkpoint("CLEARED", sub), setClosingStatus = false)
            }

            // Stage 3b: Deterministic deletion of non-listable guardianSecurity/{ownerUid} vault
            val secUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/${FamilyDeletionSubcollections.GUARDIAN_SECURITY_SUBCOLLECTION}/${active.ownerUid}")
            val (secDelCode, secDelBody) = executeRequest(secUrl, "DELETE", active.idToken, null)
            if (secDelCode in 200..299) {
                deletedCount += 1
            } else if (secDelCode != 404) {
                return@withContext FamilyDeletionResult(
                    success = false,
                    closingLockApplied = true,
                    devicesRevoked = devicesRevoked,
                    deletedDocumentCount = deletedCount,
                    pagesProcessed = totalPages,
                    residualSubcollections = listOf(FamilyDeletionSubcollections.GUARDIAN_SECURITY_SUBCOLLECTION),
                    resumable = true,
                    lastCheckpoint = FamilyDeletionSubcollections.checkpoint("DELETING", "guardianSecurity"),
                    statusCode = secDelCode,
                    message = "Failed to delete guardianSecurity vault: ${friendlyFirestoreError(secDelCode, secDelBody)}"
                )
            }

            // Stage 4: Post-delete paginated verification across all 14 subcollections (fail-closed)
            lastCheckpoint = FamilyDeletionSubcollections.checkpoint("VERIFYING_EMPTY")
            updateFamilyDeletionCheckpoint(active, lastCheckpoint, setClosingStatus = false)
            val verifiedEmpty = mutableListOf<String>()
            val residual = mutableListOf<String>()
            for (sub in FamilyDeletionSubcollections.LISTABLE_SUBCOLLECTIONS) {
                val verifyUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/$sub?pageSize=1")
                val (vCode, vBody) = executeRequest(verifyUrl, "GET", active.idToken, null)
                if (vCode == 200) {
                    val docs = JSONObject(vBody).optJSONArray("documents")
                    if (docs != null && docs.length() > 0) {
                        residual.add(sub)
                    } else {
                        verifiedEmpty.add(sub)
                    }
                } else if (vCode == 404) {
                    verifiedEmpty.add(sub)
                } else {
                    residual.add(sub)
                }
            }
            val (secVerifyCode, _) = executeRequest(secUrl, "GET", active.idToken, null)
            if (secVerifyCode == 404) {
                verifiedEmpty.add(FamilyDeletionSubcollections.GUARDIAN_SECURITY_SUBCOLLECTION)
            } else {
                residual.add(FamilyDeletionSubcollections.GUARDIAN_SECURITY_SUBCOLLECTION)
            }

            if (residual.isNotEmpty()) {
                return@withContext FamilyDeletionResult(
                    success = false,
                    closingLockApplied = true,
                    devicesRevoked = devicesRevoked,
                    deletedDocumentCount = deletedCount,
                    pagesProcessed = totalPages,
                    verifiedEmptySubcollections = verifiedEmpty,
                    residualSubcollections = residual,
                    rootAndIndexDeleted = false,
                    resumable = true,
                    lastCheckpoint = FamilyDeletionSubcollections.checkpoint("RESIDUAL", residual.joinToString(",")),
                    message = "Post-delete verification detected residual documents in: ${residual.joinToString(", ")}. Family remains in CLOSING lock; retry deletion to finish cleanly."
                )
            }

            // Stage 5: Atomic deletion of family root + deterministic guardianFamilyIndex/{ownerUid}
            val rootDeleteWrites = JSONArray()
                .put(JSONObject().put("delete", docPath(active.projectId, active.databaseId, "families/${active.familyId}")))
                .put(JSONObject().put("delete", docPath(active.projectId, active.databaseId, "guardianFamilyIndex/${active.ownerUid}")))
            val (fCode, fBody) = executeRequest(commitUrl, "POST", active.idToken, JSONObject().put("writes", rootDeleteWrites).toString())
            if (fCode in 200..299 || fCode == 404) {
                FamilyDeletionResult(
                    success = true,
                    closingLockApplied = true,
                    devicesRevoked = devicesRevoked,
                    deletedDocumentCount = deletedCount,
                    pagesProcessed = totalPages,
                    verifiedEmptySubcollections = verifiedEmpty,
                    residualSubcollections = emptyList(),
                    rootAndIndexDeleted = true,
                    resumable = false,
                    lastCheckpoint = "COMPLETED",
                    statusCode = fCode,
                    message = "Family locked (CLOSING), $devicesRevoked devices revoked, $deletedCount records deleted across ${verifiedEmpty.size} verified subcollections, and root/index erased."
                )
            } else {
                FamilyDeletionResult(
                    success = false,
                    closingLockApplied = true,
                    devicesRevoked = devicesRevoked,
                    deletedDocumentCount = deletedCount,
                    pagesProcessed = totalPages,
                    verifiedEmptySubcollections = verifiedEmpty,
                    rootAndIndexDeleted = false,
                    resumable = true,
                    lastCheckpoint = "ROOT_DELETE_RETRY",
                    statusCode = fCode,
                    message = friendlyFirestoreError(fCode, fBody)
                )
            }
        } catch (t: Throwable) {
            FamilyDeletionResult(
                success = false,
                resumable = true,
                message = "Family deletion interrupted (${t.message ?: "offline"}). Reconnect and retry to resume cleanly."
            )
        }
    }

    /**
     * Backward-compatible wrapper returning CloudSyncResult for verified family deletion.
     */
    suspend fun deleteFamilyInCloud(parentSession: ParentCloudSession): CloudSyncResult {
        val verified = deleteFamilyInCloudVerified(parentSession)
        return CloudSyncResult(
            success = verified.success && verified.rootAndIndexDeleted,
            statusCode = verified.statusCode,
            message = verified.message
        )
    }

    /**
     * Phase 8: Recent Firebase Auth re-authentication via Identity Toolkit REST
     * required immediately prior to irreversible account deletion.
     */
    suspend fun reauthenticateParentWithPassword(
        parentSession: ParentCloudSession,
        password: String
    ): AuthReauthenticationResult = withContext(Dispatchers.IO) {
        if (parentSession.email.isBlank() || password.isBlank()) {
            return@withContext AuthReauthenticationResult(
                success = false,
                message = "Email and current password are required for re-authentication."
            )
        }
        try {
            val url = URL("$identityToolkitOrigin/v1/accounts:signInWithPassword?key=${parentSession.apiKey}")
            val payload = JSONObject()
                .put("email", parentSession.email.trim())
                .put("password", password)
                .put("returnSecureToken", true)
                .toString()
            val (code, body) = executeRawRequest(url, "POST", mapOf("Content-Type" to "application/json"), payload)
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (code in 200..299 && json != null) {
                val uid = json.optString("localId", "")
                val idToken = json.optString("idToken", "")
                val refreshToken = json.optString("refreshToken", "")
                val expiresIn = json.optString("expiresIn", "3600").toLongOrNull() ?: 3600L
                if (uid != parentSession.ownerUid) {
                    return@withContext AuthReauthenticationResult(
                        success = false,
                        statusCode = code,
                        message = "Re-authenticated account UID does not match the active guardian session."
                    )
                }
                return@withContext AuthReauthenticationResult(
                    success = true,
                    uid = uid,
                    email = json.optString("email", parentSession.email.trim()),
                    idToken = idToken,
                    refreshToken = refreshToken,
                    expiresAtMs = System.currentTimeMillis() + (expiresIn * 1000L),
                    statusCode = code,
                    message = "Guardian identity recently re-authenticated."
                )
            }
            val (_, msg) = FirebaseAuthErrorClassifier.friendlyAccountDeletionError(code, body)
            AuthReauthenticationResult(success = false, statusCode = code, message = msg)
        } catch (t: Throwable) {
            AuthReauthenticationResult(
                success = false,
                message = "Re-authentication failed (${t.message ?: "offline"})."
            )
        }
    }

    /**
     * Phase 8: Distinct Firebase Auth account deletion via Identity Toolkit `accounts:delete`.
     * Handles CREDENTIAL_TOO_OLD_LOGIN_AGAIN cleanly with requiresRecentLogin = true.
     */
    suspend fun deleteParentFirebaseAuthAccount(
        idToken: String,
        apiKey: String = DEFAULT_API_KEY
    ): AccountDeletionResult = withContext(Dispatchers.IO) {
        if (idToken.isBlank()) {
            return@withContext AccountDeletionResult(
                success = false,
                requiresRecentLogin = true,
                message = "Missing fresh ID token. Please re-authenticate before deleting your account."
            )
        }
        try {
            val url = URL("$identityToolkitOrigin/v1/accounts:delete?key=$apiKey")
            val payload = JSONObject().put("idToken", idToken).toString()
            val (code, body) = executeRawRequest(url, "POST", mapOf("Content-Type" to "application/json"), payload)
            if (code in 200..299) {
                AccountDeletionResult(
                    success = true,
                    authAccountDeleted = true,
                    statusCode = code,
                    message = "Firebase Auth account permanently deleted."
                )
            } else {
                val (requiresRecent, msg) = FirebaseAuthErrorClassifier.friendlyAccountDeletionError(code, body)
                AccountDeletionResult(
                    success = false,
                    requiresRecentLogin = requiresRecent,
                    authAccountDeleted = false,
                    statusCode = code,
                    message = msg
                )
            }
        } catch (t: Throwable) {
            AccountDeletionResult(
                success = false,
                message = "Account deletion unreachable (${t.message ?: "offline"})."
            )
        }
    }

    /**
     * Phase 8: Full two-step re-authenticated account deletion coordinator.
     * Step 1: Fresh password re-authentication (proves recent login before any destructive action).
     * Step 2: Optional verified 5-stage family deletion (aborts before Auth deletion if incomplete).
     * Step 3: Firebase Auth `accounts:delete`.
     */
    suspend fun reauthenticateAndDeleteParentAccount(
        parentSession: ParentCloudSession,
        password: String,
        deleteOwnedFamilyFirst: Boolean
    ): AccountDeletionResult = withContext(Dispatchers.IO) {
        val reauth = reauthenticateParentWithPassword(parentSession, password)
        if (!reauth.success || reauth.idToken.isBlank()) {
            return@withContext AccountDeletionResult(
                success = false,
                requiresRecentLogin = true,
                statusCode = reauth.statusCode,
                message = reauth.message
            )
        }
        val freshSession = parentSession.copy(
            idToken = reauth.idToken,
            refreshToken = reauth.refreshToken.ifBlank { parentSession.refreshToken },
            idTokenExpiresAtMs = reauth.expiresAtMs
        )
        var familyDeleted = false
        if (deleteOwnedFamilyFirst) {
            val famRes = deleteFamilyInCloudVerified(freshSession)
            if (!famRes.success || !famRes.rootAndIndexDeleted) {
                return@withContext AccountDeletionResult(
                    success = false,
                    familyDeletedFirst = false,
                    authAccountDeleted = false,
                    statusCode = famRes.statusCode,
                    message = "Account was NOT deleted because family deletion did not finish: ${famRes.message}"
                )
            }
            familyDeleted = true
        }
        val authRes = deleteParentFirebaseAuthAccount(reauth.idToken, freshSession.apiKey)
        authRes.copy(familyDeletedFirst = familyDeleted)
    }

    // -------------------------------------------------------------------------
    // Legacy v2.0 Overloads (retained for Parent fallback & smooth upgrades)
    // -------------------------------------------------------------------------

    suspend fun fetchChildPolicy(session: ParentCloudSession): CloudPolicyFetchResult =
        withContext(Dispatchers.IO) {
            var active = ensureFreshParentSession(session)
            val res = fetchChildPolicy(active.toLegacyCloudSession())
            if (!res.success && res.message.contains("401") && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = fetchChildPolicy(active.toLegacyCloudSession())
                return@withContext retry.copy(
                    refreshedToken = active.idToken,
                    refreshedRefreshToken = active.refreshToken,
                    refreshedExpiresAtMs = active.idTokenExpiresAtMs
                )
            }
            res.copy(
                refreshedToken = active.idToken,
                refreshedRefreshToken = active.refreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs
            )
        }

    suspend fun fetchChildPolicy(session: CloudSyncSession): CloudPolicyFetchResult = withContext(Dispatchers.IO) {
        try {
            val childUrl = URL("${baseUrl(session.projectId, session.databaseId)}/families/${session.familyId}/children/${session.childId}")
            val (code, body) = executeRequest(childUrl, "GET", session.idToken, null)
            if (code != 200) {
                return@withContext CloudPolicyFetchResult(false, message = "Cloud fetch HTTP $code")
            }
            // Phase 4: Child policy fetch never propagates guardianPinHash into policy documents
            parseChildPolicyDocument(body, session.familyId, session.childId)
        } catch (t: Throwable) {
            CloudPolicyFetchResult(false, message = "Cloud unreachable (${t.message ?: "offline"})")
        }
    }

    suspend fun pushAuditEntry(
        session: ParentCloudSession,
        entry: OfflineAuditEntry
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        var active = ensureFreshParentSession(session)
        val res = pushAuditEntry(active.toLegacyCloudSession(), entry)
        res.copy(
            refreshedToken = active.idToken,
            refreshedRefreshToken = active.refreshToken,
            refreshedExpiresAtMs = active.idTokenExpiresAtMs
        )
    }

    suspend fun pushAuditEntry(
        session: CloudSyncSession,
        entry: OfflineAuditEntry
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            val safeId = entry.id.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val fullName = docPath(session.projectId, session.databaseId, "families/${session.familyId}/auditLogs/$safeId")
            val fields = JSONObject()
                .put("familyId", strVal(session.familyId))
                .put("ownerUid", strVal(session.ownerUid))
                .put("actorType", strVal(entry.actorType))
                .put("action", strVal(entry.action.take(64)))
                .put("severity", strVal(entry.severity))
                .put("target", strVal(entry.target.take(100)))
                .put("details", strVal(entry.details.ifBlank { entry.action }.take(300)))

            val commitBody = JSONObject().put(
                "writes",
                JSONArray().put(
                    JSONObject()
                        .put("update", JSONObject().put("name", fullName).put("fields", fields))
                        .put("currentDocument", JSONObject().put("exists", false))
                        .put("updateTransforms", JSONArray().put(serverTimeTransform("createdAt")))
                )
            ).toString()

            val commitUrl = URL("${baseUrl(session.projectId, session.databaseId)}:commit")
            val (code, _) = executeRequest(commitUrl, "POST", session.idToken, commitBody)
            CloudSyncResult(code in 200..299 || code == 409, statusCode = code, message = "Audit sync HTTP $code")
        } catch (t: Throwable) {
            CloudSyncResult(false, message = t.message ?: "audit error")
        }
    }

    // -------------------------------------------------------------------------
    // Internal Parsing & HTTP Helpers
    // -------------------------------------------------------------------------

    private fun parseChildPolicyDocument(
        body: String,
        familyId: String,
        childId: String,
        refreshedToken: String? = null,
        refreshedRefreshToken: String? = null,
        refreshedExpiresAtMs: Long = 0L
    ): CloudPolicyFetchResult {
        val root = JSONObject(body)
        val fields = root.optJSONObject("fields")
            ?: return CloudPolicyFetchResult(false, message = "Empty child policy document")

        val catLimits = parseCategoryLimits(fields)
        val appRules = parseAppRules(fields)
        val scheduleWindows = parseScheduleWindows(fields)
        val blockedDomains = fsStringList(fields, "blockedDomains")
        val allowedDomains = fsStringList(fields, "allowedDomains")

        val activeBonusMinutes = fsInt(fields, "activeBonusMinutes") ?: 0
        val activeBonusExpiresAtMs = fsLong(fields, "activeBonusExpiresAtMs") ?: 0L
        val grants = if (activeBonusMinutes > 0 && activeBonusExpiresAtMs > System.currentTimeMillis()) {
            listOf(
                OfflineExtraTimeGrant(
                    grantId = "cloud-bonus-$activeBonusExpiresAtMs",
                    packageName = null,
                    minutesGranted = activeBonusMinutes,
                    grantedAtMillis = activeBonusExpiresAtMs - activeBonusMinutes * 60_000L,
                    expiresAtMillis = activeBonusExpiresAtMs
                )
            )
        } else {
            emptyList()
        }

        val policy = OfflinePolicySnapshot(
            version = fsInt(fields, "policyVersion") ?: 1,
            familyId = familyId,
            childId = childId,
            dailyTotalLimitMinutes = fsInt(fields, "dailyTotalLimitMinutes") ?: 120,
            instantLockActive = fsBool(fields, "instantLockActive") ?: false,
            instantLockReason = fsString(fields, "instantLockReason")?.takeIf { it.isNotBlank() },
            bedtimeEnabled = fsBool(fields, "bedtimeEnabled") ?: false,
            bedtimeWeekdayStart = fsString(fields, "bedtimeWeekdayStart") ?: "21:00",
            bedtimeWeekdayEnd = fsString(fields, "bedtimeWeekdayEnd") ?: "07:00",
            bedtimeWeekendStart = fsString(fields, "bedtimeWeekendStart") ?: "22:30",
            bedtimeWeekendEnd = fsString(fields, "bedtimeWeekendEnd") ?: "08:00",
            categoryLimits = catLimits,
            appRules = appRules,
            scheduleWindows = scheduleWindows,
            customBlockedDomains = blockedDomains,
            customAllowedDomains = allowedDomains,
            vpnFilterEnabled = fsBool(fields, "vpnFilterEnabled") ?: true,
            guardianPinHash = "",
            extraTimeGrants = grants,
            issuedAtMillis = System.currentTimeMillis(),
            policyChecksum = fsString(fields, "policyChecksum") ?: "",
            policySignature = fsString(fields, "policySignature") ?: "",
            policyAlgorithm = fsString(fields, "policyAlgorithm") ?: AsymmetricPolicySigner.ALGO_HMAC_SHA256,
            publishedByActor = fsString(fields, "publishedByActor") ?: "WEB_CONSOLE"
        )

        return CloudPolicyFetchResult(
            success = true,
            policy = policy,
            guardianPinHash = null,
            refreshedToken = refreshedToken,
            refreshedRefreshToken = refreshedRefreshToken,
            refreshedExpiresAtMs = refreshedExpiresAtMs,
            message = "Synced policy v${policy.version} from Cloud Firestore"
        )
    }

    private fun parseCategoryLimits(fields: JSONObject): Map<String, Int> {
        val catLimits = mutableMapOf(
            "GAMES" to 45,
            "SOCIAL" to 30,
            "ENTERTAINMENT" to 45,
            "EDUCATION" to 120
        )
        val catMap = fields.optJSONObject("categoryLimits")?.optJSONObject("mapValue")?.optJSONObject("fields")
        if (catMap != null) {
            listOf("GAMES", "SOCIAL", "ENTERTAINMENT", "EDUCATION").forEach { key ->
                fsInt(catMap, key)?.let { catLimits[key] = it }
            }
        }
        return catLimits
    }

    private fun parseAppRules(fields: JSONObject): List<OfflineAppRule> {
        val appRules = mutableListOf<OfflineAppRule>()
        val rulesArr = fields.optJSONObject("appRules")?.optJSONObject("arrayValue")?.optJSONArray("values")
        if (rulesArr != null) {
            for (i in 0 until rulesArr.length()) {
                val m = rulesArr.optJSONObject(i)?.optJSONObject("mapValue")?.optJSONObject("fields") ?: continue
                val pkg = fsString(m, "packageName") ?: continue
                appRules.add(
                    OfflineAppRule(
                        packageName = pkg,
                        appName = fsString(m, "appName") ?: pkg,
                        category = fsString(m, "category") ?: "GENERAL",
                        dailyLimitMinutes = fsInt(m, "dailyLimitMinutes"),
                        blocked = fsBool(m, "blocked") ?: false
                    )
                )
            }
        }
        return appRules
    }

    private fun buildCategoryLimitsValue(limits: Map<String, Int>): JSONObject {
        val fields = JSONObject()
        listOf("GAMES", "SOCIAL", "ENTERTAINMENT", "EDUCATION").forEach { k ->
            fields.put(k, intVal((limits[k] ?: 60).coerceIn(0, 720)))
        }
        return JSONObject().put("mapValue", JSONObject().put("fields", fields))
    }

    private fun buildAppRulesValue(rules: List<OfflineAppRule>): JSONObject {
        val values = JSONArray()
        rules.take(50).forEach { r ->
            val fields = JSONObject()
                .put("packageName", strVal(r.packageName.take(120)))
                .put("appName", strVal(r.appName.take(80)))
                .put("category", strVal(r.category.take(32)))
                .put("blocked", boolVal(r.blocked))
            if (r.dailyLimitMinutes != null) {
                fields.put("dailyLimitMinutes", intVal(r.dailyLimitMinutes.coerceIn(0, 720)))
            } else {
                fields.put("dailyLimitMinutes", JSONObject().put("nullValue", JSONObject.NULL))
            }
            values.put(JSONObject().put("mapValue", JSONObject().put("fields", fields)))
        }
        return JSONObject().put("arrayValue", JSONObject().put("values", values))
    }

    private fun buildStringArrayValue(items: List<String>): JSONObject {
        val values = JSONArray()
        items.take(50).forEach { item ->
            if (item.isNotBlank()) values.put(strVal(item.take(120)))
        }
        return JSONObject().put("arrayValue", JSONObject().put("values", values))
    }

    private fun parseScheduleWindows(fields: JSONObject): List<OfflineScheduleWindow> {
        val arr = fields.optJSONObject("scheduleWindows")?.optJSONObject("arrayValue")?.optJSONArray("values")
            ?: return emptyList()
        val list = mutableListOf<OfflineScheduleWindow>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i)?.optJSONObject("mapValue")?.optJSONObject("fields") ?: continue
            val id = fsString(m, "id") ?: continue
            val daysArr = m.optJSONObject("days")?.optJSONObject("arrayValue")?.optJSONArray("values")
            val days = buildList {
                if (daysArr != null) {
                    for (dIdx in 0 until daysArr.length()) {
                        val d = daysArr.optJSONObject(dIdx)?.optString("integerValue")?.toIntOrNull()
                        if (d != null && d in 1..7) add(d)
                    }
                }
            }.ifEmpty { listOf(1, 2, 3, 4, 5) }
            val rawMode = fsString(m, "mode") ?: OfflineScheduleWindow.MODE_BLOCK_GAMES_SOCIAL
            list.add(
                OfflineScheduleWindow(
                    id = id.take(64),
                    label = (fsString(m, "label") ?: "Focus Window").take(48),
                    days = days.distinct().sorted(),
                    startTime = fsString(m, "startTime") ?: "08:00",
                    endTime = fsString(m, "endTime") ?: "15:00",
                    mode = if (rawMode in OfflineScheduleWindow.VALID_MODES) rawMode else OfflineScheduleWindow.MODE_BLOCK_GAMES_SOCIAL,
                    enabled = fsBool(m, "enabled") ?: true
                )
            )
        }
        return list.take(12)
    }

    private fun buildScheduleWindowsValue(windows: List<OfflineScheduleWindow>): JSONObject {
        val values = JSONArray()
        windows.take(12).forEach { w ->
            val dayVals = JSONArray()
            w.days.filter { it in 1..7 }.distinct().sorted().forEach { day ->
                dayVals.put(intVal(day))
            }
            val fields = JSONObject()
                .put("id", strVal(w.id.take(64)))
                .put("label", strVal(w.label.take(48)))
                .put("days", JSONObject().put("arrayValue", JSONObject().put("values", dayVals)))
                .put("startTime", strVal(w.startTime.take(5)))
                .put("endTime", strVal(w.endTime.take(5)))
                .put("mode", strVal(if (w.mode in OfflineScheduleWindow.VALID_MODES) w.mode else OfflineScheduleWindow.MODE_BLOCK_GAMES_SOCIAL))
                .put("enabled", boolVal(w.enabled))
            values.put(JSONObject().put("mapValue", JSONObject().put("fields", fields)))
        }
        return JSONObject().put("arrayValue", JSONObject().put("values", values))
    }

    /**
     * FR-034: Persist Guardian Notification Preferences & Quiet Hours to families/{fid}.notificationPrefs.
     */
    suspend fun updateFamilyNotificationPrefs(
        parentSession: ParentCloudSession,
        prefs: GuardianNotificationPrefs
    ): PolicyPublishResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val famPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}")
            val prefsMap = JSONObject()
                .put("tamperAlerts", boolVal(prefs.tamperAlerts))
                .put("extraTimeRequests", boolVal(prefs.extraTimeRequests))
                .put("heartbeatAlerts", boolVal(prefs.heartbeatAlerts))
                .put("quietHoursEnabled", boolVal(prefs.quietHoursEnabled))
                .put("quietStart", strVal(prefs.quietStart))
                .put("quietEnd", strVal(prefs.quietEnd))
                .put("criticalOverride", boolVal(prefs.criticalOverride))
            val fields = JSONObject()
                .put("notificationPrefs", JSONObject().put("mapValue", JSONObject().put("fields", prefsMap)))
            val write = JSONObject()
                .put("update", JSONObject().put("name", famPath).put("fields", fields))
                .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("notificationPrefs")))
                .put("updateTransforms", JSONArray().put(serverTimeTransform("updatedAt")))
            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            val commitBody = JSONObject().put("writes", JSONArray().put(write)).toString()
            var (code, body) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.idToken, commitBody)
                code = retry.first
                body = retry.second
            }
            if (code in 200..299) {
                PolicyPublishResult(true, refreshedSession = active, message = "Saved notification preferences to Cloud")
            } else {
                PolicyPublishResult(false, refreshedSession = active, message = friendlyFirestoreError(code, body))
            }
        } catch (t: Throwable) {
            PolicyPublishResult(false, message = "Saved locally; cloud notification sync offline (${t.message ?: "network"})")
        }
    }

    // -------------------------------------------------------------------------
    // FR-11 / FR-12: In-App Parent Feedback Centre & Opt-In Sanitized Diagnostics
    // -------------------------------------------------------------------------

    suspend fun submitFeedbackWithOptionalDiagnostics(
        parentSession: ParentCloudSession,
        record: FeedbackRecord,
        diagnosticPayload: SanitizedDiagnosticPayload? = null
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        val desc = record.description.trim().take(2000)
        if (desc.length < 5) {
            return@withContext CloudSyncResult(false, message = "Please describe your feedback in at least 5 characters.")
        }
        try {
            var active = ensureFreshParentSession(parentSession)
            val safeFeedbackId = record.feedbackId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(128)
            val safeCategory = if (record.category in FeedbackCategory.ALL) record.category else FeedbackCategory.GENERAL_FEEDBACK
            val attachDiag = record.diagnosticsOptIn && diagnosticPayload != null
            val reportId = if (attachDiag) {
                record.diagnosticReportId.ifBlank { FeedbackRecord.deterministicDiagnosticReportId(safeFeedbackId) }
                    .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                    .take(128)
            } else {
                ""
            }

            val fbPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/feedback/$safeFeedbackId")
            val fbFields = JSONObject()
                .put("familyId", strVal(active.familyId))
                .put("ownerUid", strVal(active.ownerUid))
                .put("submittedByUid", strVal(active.ownerUid))
                .put("category", strVal(safeCategory))
                .put("description", strVal(desc))
                .put("appVersion", strVal(record.appVersion.take(40).ifBlank { IpLegalNotice.VERSION_NAME }))
                .put("buildNumber", strVal(record.buildNumber.take(20).ifBlank { IpLegalNotice.VERSION_CODE.toString() }))
                .put("platform", strVal("ANDROID_PARENT"))
                .put("osVersion", strVal(record.osVersion.take(40).ifBlank { "Android ${android.os.Build.VERSION.RELEASE}" }))
                .put("deviceModelCoarse", strVal(record.deviceModelCoarse.take(80)))
                .put("diagnosticsOptIn", boolVal(attachDiag))
                .put("status", strVal(FeedbackStatus.SUBMITTED))
            if (reportId.isNotBlank()) {
                fbFields.put("diagnosticReportId", strVal(reportId))
            }

            val writes = JSONArray().put(
                JSONObject()
                    .put("update", JSONObject().put("name", fbPath).put("fields", fbFields))
                    .put("currentDocument", JSONObject().put("exists", false))
                    .put(
                        "updateTransforms",
                        JSONArray()
                            .put(serverTimeTransform("createdAt"))
                            .put(serverTimeTransform("updatedAt"))
                    )
            )

            if (attachDiag && diagnosticPayload != null) {
                val scrubbed = DiagnosticScrubber.sanitizePayload(diagnosticPayload)
                val diagPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/diagnosticReports/$reportId")
                val retentionMs = System.currentTimeMillis() + 90L * 24L * 3_600_000L
                val payloadFields = JSONObject()
                    .put("appVersion", strVal(scrubbed.appVersion))
                    .put("buildNumber", strVal(scrubbed.buildNumber))
                    .put("osVersion", strVal(scrubbed.osVersion))
                    .put("deviceModelCoarse", strVal(scrubbed.deviceModelCoarse))
                    .put("syncState", strVal(scrubbed.syncState))
                    .put("connectivityState", strVal(scrubbed.connectivityState))
                    .put("policyVersionNumber", intVal(scrubbed.policyVersionNumber))
                    .put("errorCode", strVal(scrubbed.errorCode))
                    .put("scrubbedStackTrace", strVal(scrubbed.scrubbedStackTrace))
                    .put("capturedAtIso", strVal(scrubbed.capturedAtIso))

                val diagFields = JSONObject()
                    .put("familyId", strVal(active.familyId))
                    .put("ownerUid", strVal(active.ownerUid))
                    .put("submittedByUid", strVal(active.ownerUid))
                    .put("feedbackId", strVal(safeFeedbackId))
                    .put("consentVersion", strVal(PilotInvitationClaimHelper.DIAGNOSTIC_CONSENT_VERSION_V31))
                    .put(
                        "dataCategories",
                        buildStringArrayValue(
                            listOf("APP_VERSION", "OS_AND_DEVICE_COARSE", "SYNC_AND_CONNECTIVITY", "POLICY_VERSION_NUMBER", "SCRUBBED_ERROR_TRACE")
                        )
                    )
                    .put("sanitizedPayload", JSONObject().put("mapValue", JSONObject().put("fields", payloadFields)))
                    .put("retentionUntil", timestampVal(retentionMs))
                    .put("deletionStatus", strVal("ACTIVE"))

                writes.put(
                    JSONObject()
                        .put("update", JSONObject().put("name", diagPath).put("fields", diagFields))
                        .put("currentDocument", JSONObject().put("exists", false))
                        .put("updateTransforms", JSONArray().put(serverTimeTransform("createdAt")))
                )
            }

            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            val commitBody = JSONObject().put("writes", writes).toString()
            var (code, body) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(commitUrl, "POST", active.idToken, commitBody)
                code = retry.first
                body = retry.second
            }
            val idempotentSuccess = code in 200..299 || code == 409
            CloudSyncResult(
                success = idempotentSuccess,
                statusCode = code,
                refreshedToken = active.idToken,
                refreshedRefreshToken = active.refreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = when {
                    code == 409 -> "Feedback already submitted (idempotent sync)"
                    code in 200..299 && attachDiag -> "Feedback & sanitized diagnostics submitted"
                    code in 200..299 -> "Feedback submitted to FamilyGuard™ support"
                    else -> friendlyFirestoreError(code, body)
                }
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Saved in offline feedback queue (${t.message ?: "network"})")
        }
    }

    suspend fun fetchFamilyFeedbackHistory(
        parentSession: ParentCloudSession
    ): FeedbackHistoryFetchResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val url = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/feedback?pageSize=50")
            var (code, body) = executeRequest(url, "GET", active.idToken, null)
            if (code == 401 && active.refreshToken.isNotBlank()) {
                active = ensureFreshParentSession(active, forceRefresh = true)
                val retry = executeRequest(url, "GET", active.idToken, null)
                code = retry.first
                body = retry.second
            }
            if (code !in 200..299) {
                return@withContext FeedbackHistoryFetchResult(
                    success = false,
                    refreshedSession = active,
                    message = friendlyFirestoreError(code, body)
                )
            }
            val docs = JSONObject(body).optJSONArray("documents") ?: JSONArray()
            val items = mutableListOf<FeedbackRecord>()
            for (i in 0 until docs.length()) {
                val doc = docs.optJSONObject(i) ?: continue
                val fields = doc.optJSONObject("fields") ?: continue
                val id = doc.optString("name", "").substringAfterLast('/')
                items.add(
                    FeedbackRecord(
                        feedbackId = id,
                        familyId = fsString(fields, "familyId") ?: active.familyId,
                        category = fsString(fields, "category") ?: FeedbackCategory.GENERAL_FEEDBACK,
                        description = fsString(fields, "description") ?: "",
                        appVersion = fsString(fields, "appVersion") ?: IpLegalNotice.VERSION_NAME,
                        buildNumber = fsString(fields, "buildNumber") ?: IpLegalNotice.VERSION_CODE.toString(),
                        platform = fsString(fields, "platform") ?: "ANDROID_PARENT",
                        osVersion = fsString(fields, "osVersion") ?: "",
                        deviceModelCoarse = fsString(fields, "deviceModelCoarse") ?: "",
                        diagnosticsOptIn = fsBool(fields, "diagnosticsOptIn") ?: false,
                        diagnosticReportId = fsString(fields, "diagnosticReportId") ?: "",
                        status = fsString(fields, "status") ?: FeedbackStatus.SUBMITTED,
                        triageNote = fsString(fields, "triageNote") ?: "",
                        createdAtMillis = fsTimestampMs(fields, "createdAt"),
                        updatedAtMillis = fsTimestampMs(fields, "updatedAt"),
                        syncedToCloud = true
                    )
                )
            }
            val sorted = items.sortedByDescending { it.createdAtMillis }
            FeedbackHistoryFetchResult(true, items = sorted, refreshedSession = active, message = "Loaded ${sorted.size} feedback items")
        } catch (t: Throwable) {
            FeedbackHistoryFetchResult(false, message = "Feedback history offline (${t.message ?: "network"})")
        }
    }

    // -------------------------------------------------------------------------
    // Phase 7: Multi-Guardian Membership Lifecycle (Invitations, Acceptance, RBAC & Revocation)
    // -------------------------------------------------------------------------

    /**
     * Primary Guardian creates a single-use, time-limited (max 7d TTL) secondary guardian invitation
     * storing strictly the SHA-256 hash of a 256-bit secret and returning an out-of-band FGGUARD1: token.
     */
    suspend fun createGuardianInvitation(
        session: ParentCloudSession,
        role: String,
        targetEmailHint: String = "",
        ttlMillis: Long = GuardianInvitePayload.DEFAULT_TTL_MILLIS
    ): GuardianInviteIssueResult = withContext(Dispatchers.IO) {
        if (!GuardianRoleCapabilities.isValidSecondaryRole(role)) {
            return@withContext GuardianInviteIssueResult(
                success = false,
                message = "Only GUARDIAN or READ_ONLY_GUARDIAN roles can be invited."
            )
        }
        val active = ensureFreshParentSession(session)
        val clampedTtl = ttlMillis.coerceIn(5 * 60_000L, GuardianInvitePayload.MAX_TTL_MILLIS - 60_000L)
        val nowMs = System.currentTimeMillis()
        val expiresAtMs = nowMs + clampedTtl
        val inviteId = "ginv_${OfflineCryptoHelper.generateSecretHex(8)}"
        val secretHex = OfflineCryptoHelper.generateSecretHex(32)
        val inviteCodeHash = GuardianInvitePayload.computeGuardianInviteClaimHash(inviteId, secretHex)
        val cleanHint = targetEmailHint.trim().take(120)

        try {
            val invPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/guardianInvitations/$inviteId")
            val auditId = "audit_${nowMs}_${OfflineCryptoHelper.generateSecretHex(4)}"
            val auditPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/auditLogs/$auditId")

            val invFields = JSONObject()
                .put("familyId", strVal(active.familyId))
                .put("ownerUid", strVal(active.ownerUid))
                .put("invitedBy", strVal(active.ownerUid))
                .put("role", strVal(role))
                .put("inviteCodeHash", strVal(inviteCodeHash))
                .put("claimProof", strVal(""))
                .put("status", strVal("OPEN"))
                .put("claimedByUid", strVal(""))
                .put("expiresAt", timestampVal(expiresAtMs))
            if (cleanHint.isNotBlank()) {
                invFields.put("targetEmailHint", strVal(cleanHint))
            }

            val auditFields = JSONObject()
                .put("familyId", strVal(active.familyId))
                .put("ownerUid", strVal(active.ownerUid))
                .put("actorType", strVal("GUARDIAN"))
                .put("actorUid", strVal(active.ownerUid))
                .put("action", strVal("GUARDIAN_INVITE_CREATED"))
                .put("severity", strVal("INFO"))
                .put("target", strVal(inviteId))
                .put("targetType", strVal("GUARDIAN_INVITATION"))
                .put("targetId", strVal(inviteId))
                .put("details", strVal("Issued single-use $role invitation ($inviteId).".take(300)))

            val commitBody = JSONObject().put(
                "writes",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("update", JSONObject().put("name", invPath).put("fields", invFields))
                            .put("currentDocument", JSONObject().put("exists", false))
                            .put(
                                "updateTransforms",
                                JSONArray()
                                    .put(serverTimeTransform("createdAt"))
                                    .put(serverTimeTransform("updatedAt"))
                            )
                    )
                    .put(
                        JSONObject()
                            .put("update", JSONObject().put("name", auditPath).put("fields", auditFields))
                            .put("currentDocument", JSONObject().put("exists", false))
                            .put("updateTransforms", JSONArray().put(serverTimeTransform("createdAt")))
                    )
            ).toString()

            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            val (code, body) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            if (code !in 200..299) {
                return@withContext GuardianInviteIssueResult(
                    success = false,
                    refreshedSession = active,
                    message = "Failed to issue guardian invitation (${friendlyFirestoreError(code, body)})"
                )
            }

            val payload = GuardianInvitePayload(
                familyId = active.familyId,
                ownerUid = active.ownerUid,
                inviteId = inviteId,
                secretHex = secretHex,
                role = role,
                familyName = active.familyName,
                expiresAtMs = expiresAtMs,
                projectId = active.projectId,
                databaseId = active.databaseId
            )
            val invitation = CloudGuardianInvitation(
                inviteId = inviteId,
                familyId = active.familyId,
                ownerUid = active.ownerUid,
                invitedBy = active.ownerUid,
                role = role,
                status = "OPEN",
                targetEmailHint = cleanHint,
                expiresAtMs = expiresAtMs,
                createdAtMs = nowMs,
                updatedAtMs = nowMs
            )
            GuardianInviteIssueResult(
                success = true,
                payload = payload,
                invitation = invitation,
                refreshedSession = active,
                message = "Guardian invitation created ($role)"
            )
        } catch (t: Throwable) {
            GuardianInviteIssueResult(false, refreshedSession = active, message = "Invite offline (${t.message ?: "network"})")
        }
    }

    /**
     * Verified secondary guardian atomically accepts an FGGUARD1: invitation:
     * updates guardianInvitations/{inviteId} (OPEN -> ACCEPTED with claimProof)
     * and creates members/{uid} (status ACTIVE, matching role) in ONE Firestore :commit.
     */
    suspend fun acceptGuardianInvitation(
        auth: AuthTokenResult,
        rawInvitePayload: String,
        displayName: String = ""
    ): GuardianInviteAcceptResult = withContext(Dispatchers.IO) {
        if (!auth.success || auth.uid.isBlank() || auth.idToken.isBlank()) {
            return@withContext GuardianInviteAcceptResult(false, message = "Verified Guardian authentication required.")
        }
        if (!auth.emailVerified) {
            return@withContext GuardianInviteAcceptResult(false, message = "Verify your email address before accepting a family invitation.")
        }
        val payload = GuardianInvitePayload.decodeOrNull(rawInvitePayload)
            ?: return@withContext GuardianInviteAcceptResult(false, message = "Invalid guardian invitation code (expected FGGUARD1: payload).")
        val validationError = payload.validateForAcceptance()
        if (validationError != null) {
            return@withContext GuardianInviteAcceptResult(false, message = validationError)
        }
        if (auth.uid == payload.ownerUid) {
            return@withContext GuardianInviteAcceptResult(false, message = "Primary Guardian cannot accept their own secondary guardian invitation.")
        }

        val claimProof = payload.computeClaimProof()
        val safeName = displayName.ifBlank { auth.email.substringBefore('@').ifBlank { "Co-Guardian" } }.take(80)

        try {
            val invPath = docPath(payload.projectId, payload.databaseId, "families/${payload.familyId}/guardianInvitations/${payload.inviteId}")
            val memberPath = docPath(payload.projectId, payload.databaseId, "families/${payload.familyId}/members/${auth.uid}")

            val invPatch = JSONObject()
                .put("status", strVal("ACCEPTED"))
                .put("claimProof", strVal(claimProof))
                .put("claimedByUid", strVal(auth.uid))

            val memberFields = JSONObject()
                .put("familyId", strVal(payload.familyId))
                .put("ownerUid", strVal(payload.ownerUid))
                .put("uid", strVal(auth.uid))
                .put("displayName", strVal(safeName))
                .put("role", strVal(payload.role))
                .put("status", strVal(FamilyGovernanceConstants.MEMBER_ACTIVE))
                .put("invitedBy", strVal(payload.ownerUid))
                .put("invitationId", strVal(payload.inviteId))

            val commitBody = JSONObject().put(
                "writes",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("update", JSONObject().put("name", invPath).put("fields", invPatch))
                            .put(
                                "updateMask",
                                JSONObject().put(
                                    "fieldPaths",
                                    JSONArray().put("status").put("claimProof").put("claimedByUid")
                                )
                            )
                            .put("currentDocument", JSONObject().put("exists", true))
                            .put(
                                "updateTransforms",
                                JSONArray()
                                    .put(serverTimeTransform("claimedAt"))
                                    .put(serverTimeTransform("updatedAt"))
                            )
                    )
                    .put(
                        JSONObject()
                            .put("update", JSONObject().put("name", memberPath).put("fields", memberFields))
                            .put("currentDocument", JSONObject().put("exists", false))
                            .put(
                                "updateTransforms",
                                JSONArray()
                                    .put(serverTimeTransform("createdAt"))
                                    .put(serverTimeTransform("updatedAt"))
                            )
                    )
            ).toString()

            val commitUrl = URL("${baseUrl(payload.projectId, payload.databaseId)}:commit")
            val (code, body) = executeRequest(commitUrl, "POST", auth.idToken, commitBody)
            if (code !in 200..299) {
                return@withContext GuardianInviteAcceptResult(
                    success = false,
                    message = "Invitation acceptance rejected (${friendlyFirestoreError(code, body)})"
                )
            }

            val nowMs = System.currentTimeMillis()
            val member = CloudGuardianMember(
                uid = auth.uid,
                familyId = payload.familyId,
                ownerUid = payload.ownerUid,
                displayName = safeName,
                role = payload.role,
                status = FamilyGovernanceConstants.MEMBER_ACTIVE,
                invitedBy = payload.ownerUid,
                invitationId = payload.inviteId,
                createdAtMs = nowMs,
                updatedAtMs = nowMs
            )
            GuardianInviteAcceptResult(
                success = true,
                member = member,
                familyId = payload.familyId,
                ownerUid = payload.ownerUid,
                role = payload.role,
                message = "Joined '${payload.familyName}' as ${payload.role}"
            )
        } catch (t: Throwable) {
            GuardianInviteAcceptResult(false, message = "Accept invite offline (${t.message ?: "network"})")
        }
    }

    /**
     * Paginated fetch of all guardian members in a family workspace.
     */
    suspend fun fetchFamilyMembers(
        session: ParentCloudSession,
        pageSize: Int = 25,
        maxPages: Int = 10
    ): GuardianMembersFetchResult = withContext(Dispatchers.IO) {
        val active = ensureFreshParentSession(session)
        try {
            val clampedSize = pageSize.coerceIn(1, 100)
            val all = mutableListOf<CloudGuardianMember>()
            var pageToken = ""
            var pages = 0
            while (pages < maxPages) {
                pages += 1
                val tokenParam = if (pageToken.isNotBlank()) "&pageToken=${URLEncoder.encode(pageToken, "UTF-8")}" else ""
                val url = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/members?pageSize=$clampedSize$tokenParam")
                val (code, body) = executeRequest(url, "GET", active.idToken, null)
                if (code !in 200..299) {
                    return@withContext GuardianMembersFetchResult(
                        success = false,
                        refreshedSession = active,
                        message = friendlyFirestoreError(code, body)
                    )
                }
                val respObj = JSONObject(body)
                val docs = respObj.optJSONArray("documents") ?: JSONArray()
                for (i in 0 until docs.length()) {
                    val doc = docs.optJSONObject(i) ?: continue
                    val fields = doc.optJSONObject("fields") ?: continue
                    val uid = doc.optString("name", "").substringAfterLast('/')
                    all.add(
                        CloudGuardianMember(
                            uid = fsString(fields, "uid") ?: uid,
                            familyId = fsString(fields, "familyId") ?: active.familyId,
                            ownerUid = fsString(fields, "ownerUid") ?: active.ownerUid,
                            displayName = fsString(fields, "displayName") ?: uid,
                            role = fsString(fields, "role") ?: FamilyGovernanceConstants.ROLE_READ_ONLY,
                            status = fsString(fields, "status") ?: FamilyGovernanceConstants.MEMBER_REVOKED,
                            invitedBy = fsString(fields, "invitedBy") ?: active.ownerUid,
                            invitationId = fsString(fields, "invitationId") ?: "",
                            createdAtMs = fsTimestampMs(fields, "createdAt"),
                            updatedAtMs = fsTimestampMs(fields, "updatedAt"),
                            revokedAtMs = fsTimestampMs(fields, "revokedAt")
                        )
                    )
                }
                pageToken = respObj.optString("nextPageToken", "")
                if (pageToken.isBlank()) break
            }
            GuardianMembersFetchResult(true, members = all, refreshedSession = active, message = "Loaded ${all.size} members")
        } catch (t: Throwable) {
            GuardianMembersFetchResult(false, refreshedSession = active, message = "Members offline (${t.message ?: "network"})")
        }
    }

    /**
     * Paginated fetch of guardian invitations (Primary Guardian only).
     */
    suspend fun fetchGuardianInvitations(
        session: ParentCloudSession,
        pageSize: Int = 25,
        maxPages: Int = 10
    ): GuardianInvitationsFetchResult = withContext(Dispatchers.IO) {
        val active = ensureFreshParentSession(session)
        try {
            val clampedSize = pageSize.coerceIn(1, 100)
            val all = mutableListOf<CloudGuardianInvitation>()
            var pageToken = ""
            var pages = 0
            while (pages < maxPages) {
                pages += 1
                val tokenParam = if (pageToken.isNotBlank()) "&pageToken=${URLEncoder.encode(pageToken, "UTF-8")}" else ""
                val url = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/guardianInvitations?pageSize=$clampedSize$tokenParam")
                val (code, body) = executeRequest(url, "GET", active.idToken, null)
                if (code !in 200..299) {
                    return@withContext GuardianInvitationsFetchResult(
                        success = false,
                        refreshedSession = active,
                        message = friendlyFirestoreError(code, body)
                    )
                }
                val respObj = JSONObject(body)
                val docs = respObj.optJSONArray("documents") ?: JSONArray()
                for (i in 0 until docs.length()) {
                    val doc = docs.optJSONObject(i) ?: continue
                    val fields = doc.optJSONObject("fields") ?: continue
                    val inviteId = doc.optString("name", "").substringAfterLast('/')
                    all.add(
                        CloudGuardianInvitation(
                            inviteId = inviteId,
                            familyId = fsString(fields, "familyId") ?: active.familyId,
                            ownerUid = fsString(fields, "ownerUid") ?: active.ownerUid,
                            invitedBy = fsString(fields, "invitedBy") ?: active.ownerUid,
                            role = fsString(fields, "role") ?: FamilyGovernanceConstants.ROLE_READ_ONLY,
                            status = fsString(fields, "status") ?: "EXPIRED",
                            targetEmailHint = fsString(fields, "targetEmailHint") ?: "",
                            claimedByUid = fsString(fields, "claimedByUid") ?: "",
                            expiresAtMs = fsTimestampMs(fields, "expiresAt"),
                            createdAtMs = fsTimestampMs(fields, "createdAt"),
                            updatedAtMs = fsTimestampMs(fields, "updatedAt"),
                            claimedAtMs = fsTimestampMs(fields, "claimedAt"),
                            revokedAtMs = fsTimestampMs(fields, "revokedAt")
                        )
                    )
                }
                pageToken = respObj.optString("nextPageToken", "")
                if (pageToken.isBlank()) break
            }
            GuardianInvitationsFetchResult(true, invitations = all, refreshedSession = active, message = "Loaded ${all.size} invitations")
        } catch (t: Throwable) {
            GuardianInvitationsFetchResult(false, refreshedSession = active, message = "Invitations offline (${t.message ?: "network"})")
        }
    }

    /**
     * Primary Guardian updates a secondary guardian's role (GUARDIAN <-> READ_ONLY_GUARDIAN).
     */
    suspend fun updateGuardianMemberRole(
        session: ParentCloudSession,
        targetMemberUid: String,
        newRole: String
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        if (!GuardianRoleCapabilities.isValidSecondaryRole(newRole)) {
            return@withContext CloudSyncResult(false, message = "Invalid secondary guardian role: $newRole")
        }
        val active = ensureFreshParentSession(session)
        try {
            val memberPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/members/$targetMemberUid")
            val auditId = "audit_${System.currentTimeMillis()}_${OfflineCryptoHelper.generateSecretHex(4)}"
            val auditPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/auditLogs/$auditId")

            val commitBody = JSONObject().put(
                "writes",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("update", JSONObject().put("name", memberPath).put("fields", JSONObject().put("role", strVal(newRole))))
                            .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("role")))
                            .put("currentDocument", JSONObject().put("exists", true))
                            .put("updateTransforms", JSONArray().put(serverTimeTransform("updatedAt")))
                    )
                    .put(
                        JSONObject()
                            .put(
                                "update",
                                JSONObject().put("name", auditPath).put(
                                    "fields",
                                    JSONObject()
                                        .put("familyId", strVal(active.familyId))
                                        .put("ownerUid", strVal(active.ownerUid))
                                        .put("actorType", strVal("GUARDIAN"))
                                        .put("actorUid", strVal(active.ownerUid))
                                        .put("action", strVal("GUARDIAN_ROLE_UPDATED"))
                                        .put("severity", strVal("WARNING"))
                                        .put("target", strVal(targetMemberUid))
                                        .put("details", strVal("Updated guardian $targetMemberUid role to $newRole.".take(300)))
                                )
                            )
                            .put("currentDocument", JSONObject().put("exists", false))
                            .put("updateTransforms", JSONArray().put(serverTimeTransform("createdAt")))
                    )
            ).toString()

            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            val (code, body) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            CloudSyncResult(
                success = code in 200..299,
                statusCode = code,
                refreshedToken = active.idToken,
                refreshedRefreshToken = active.refreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = if (code in 200..299) "Updated role to $newRole" else friendlyFirestoreError(code, body)
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Role update offline (${t.message ?: "network"})")
        }
    }

    /**
     * Primary Guardian revokes a secondary guardian (status -> REVOKED).
     * Immediately severs all Firestore read and write access for the revoked UID.
     */
    suspend fun revokeGuardianMember(
        session: ParentCloudSession,
        targetMemberUid: String
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        val active = ensureFreshParentSession(session)
        try {
            val memberPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/members/$targetMemberUid")
            val auditId = "audit_${System.currentTimeMillis()}_${OfflineCryptoHelper.generateSecretHex(4)}"
            val auditPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/auditLogs/$auditId")

            val commitBody = JSONObject().put(
                "writes",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("update", JSONObject().put("name", memberPath).put("fields", JSONObject().put("status", strVal(FamilyGovernanceConstants.MEMBER_REVOKED))))
                            .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("status")))
                            .put("currentDocument", JSONObject().put("exists", true))
                            .put(
                                "updateTransforms",
                                JSONArray()
                                    .put(serverTimeTransform("revokedAt"))
                                    .put(serverTimeTransform("updatedAt"))
                            )
                    )
                    .put(
                        JSONObject()
                            .put(
                                "update",
                                JSONObject().put("name", auditPath).put(
                                    "fields",
                                    JSONObject()
                                        .put("familyId", strVal(active.familyId))
                                        .put("ownerUid", strVal(active.ownerUid))
                                        .put("actorType", strVal("GUARDIAN"))
                                        .put("actorUid", strVal(active.ownerUid))
                                        .put("action", strVal("GUARDIAN_MEMBER_REVOKED"))
                                        .put("severity", strVal("CRITICAL"))
                                        .put("target", strVal(targetMemberUid))
                                        .put("details", strVal("Revoked secondary guardian membership ($targetMemberUid).".take(300)))
                                )
                            )
                            .put("currentDocument", JSONObject().put("exists", false))
                            .put("updateTransforms", JSONArray().put(serverTimeTransform("createdAt")))
                    )
            ).toString()

            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            val (code, body) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            CloudSyncResult(
                success = code in 200..299,
                statusCode = code,
                refreshedToken = active.idToken,
                refreshedRefreshToken = active.refreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = if (code in 200..299) "Guardian access revoked immediately" else friendlyFirestoreError(code, body)
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Revocation offline (${t.message ?: "network"})")
        }
    }

    /**
     * Primary Guardian revokes an OPEN secondary guardian invitation.
     */
    suspend fun revokeGuardianInvitation(
        session: ParentCloudSession,
        inviteId: String
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        val active = ensureFreshParentSession(session)
        try {
            val invPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/guardianInvitations/$inviteId")
            val auditId = "audit_${System.currentTimeMillis()}_${OfflineCryptoHelper.generateSecretHex(4)}"
            val auditPath = docPath(active.projectId, active.databaseId, "families/${active.familyId}/auditLogs/$auditId")

            val commitBody = JSONObject().put(
                "writes",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("update", JSONObject().put("name", invPath).put("fields", JSONObject().put("status", strVal("REVOKED"))))
                            .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("status")))
                            .put("currentDocument", JSONObject().put("exists", true))
                            .put(
                                "updateTransforms",
                                JSONArray()
                                    .put(serverTimeTransform("revokedAt"))
                                    .put(serverTimeTransform("updatedAt"))
                            )
                    )
                    .put(
                        JSONObject()
                            .put(
                                "update",
                                JSONObject().put("name", auditPath).put(
                                    "fields",
                                    JSONObject()
                                        .put("familyId", strVal(active.familyId))
                                        .put("ownerUid", strVal(active.ownerUid))
                                        .put("actorType", strVal("GUARDIAN"))
                                        .put("actorUid", strVal(active.ownerUid))
                                        .put("action", strVal("GUARDIAN_INVITE_REVOKED"))
                                        .put("severity", strVal("WARNING"))
                                        .put("target", strVal(inviteId))
                                        .put("details", strVal("Revoked open guardian invitation ($inviteId).".take(300)))
                                )
                            )
                            .put("currentDocument", JSONObject().put("exists", false))
                            .put("updateTransforms", JSONArray().put(serverTimeTransform("createdAt")))
                    )
            ).toString()

            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            val (code, body) = executeRequest(commitUrl, "POST", active.idToken, commitBody)
            CloudSyncResult(
                success = code in 200..299,
                statusCode = code,
                refreshedToken = active.idToken,
                refreshedRefreshToken = active.refreshToken,
                refreshedExpiresAtMs = active.idTokenExpiresAtMs,
                message = if (code in 200..299) "Invitation revoked" else friendlyFirestoreError(code, body)
            )
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Revoke invite offline (${t.message ?: "network"})")
        }
    }

    /**
     * Re-checks server-authoritative membership status for the signed-in guardian UID.
     * If revoked (HTTP 403/404 or status != ACTIVE), reports revoked = true so local session is locked immediately.
     */
    suspend fun verifyActiveMembership(
        session: ParentCloudSession,
        currentGuardianUid: String
    ): GuardianMembershipVerifyResult = withContext(Dispatchers.IO) {
        val active = ensureFreshParentSession(session)
        try {
            val memberUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/members/$currentGuardianUid")
            val (code, body) = executeRequest(memberUrl, "GET", active.idToken, null)
            if (code == 200) {
                val fields = runCatching { JSONObject(body).optJSONObject("fields") }.getOrNull()
                val role = fsString(fields, "role") ?: ""
                val status = fsString(fields, "status") ?: FamilyGovernanceConstants.MEMBER_REVOKED
                val caps = GuardianRoleCapabilities(role = role, status = status)
                return@withContext GuardianMembershipVerifyResult(
                    active = caps.isActive,
                    revoked = !caps.isActive,
                    role = role,
                    status = status,
                    capabilities = caps,
                    refreshedSession = active,
                    message = if (caps.isActive) "Active $role" else "Membership is $status"
                )
            }
            if (code == 403 || code == 404) {
                return@withContext GuardianMembershipVerifyResult(
                    active = false,
                    revoked = true,
                    status = FamilyGovernanceConstants.MEMBER_REVOKED,
                    capabilities = GuardianRoleCapabilities("", FamilyGovernanceConstants.MEMBER_REVOKED),
                    refreshedSession = active,
                    message = "Guardian membership revoked or removed on server (HTTP $code)."
                )
            }
            GuardianMembershipVerifyResult(
                active = false,
                revoked = false,
                refreshedSession = active,
                message = "Unable to verify membership (${friendlyFirestoreError(code, body)})"
            )
        } catch (t: Throwable) {
            GuardianMembershipVerifyResult(
                active = false,
                revoked = false,
                refreshedSession = active,
                message = "Membership check offline (${t.message ?: "network"})"
            )
        }
    }

    private fun buildDevicePermissionsValue(perms: DevicePermissionMatrix): JSONObject {
        val n = perms.normalized()
        val fields = JSONObject()
            .put("usageAccess", strVal(n.usageAccess))
            .put("overlay", strVal(n.overlay))
            .put("vpn", strVal(n.vpn))
            .put("batteryOptimization", strVal(n.batteryOptimization))
            .put("accessibility", strVal(n.accessibility))
            .put("deviceAdmin", strVal(n.deviceAdmin))
        return JSONObject().put("mapValue", JSONObject().put("fields", fields))
    }

    private fun parseDevicePermissions(
        fields: JSONObject,
        usageAccessGranted: Boolean,
        overlayGranted: Boolean,
        vpnRunning: Boolean,
        batteryUnoptimized: Boolean,
        provisioningMode: String
    ): DevicePermissionMatrix {
        val mapFields = fields.optJSONObject("permissions")?.optJSONObject("mapValue")?.optJSONObject("fields")
            ?: return DevicePermissionMatrix.fromLegacyBooleans(
                usageAccessGranted = usageAccessGranted,
                overlayGranted = overlayGranted,
                vpnRunning = vpnRunning,
                batteryUnoptimized = batteryUnoptimized,
                provisioningMode = provisioningMode
            )
        return DevicePermissionMatrix(
            usageAccess = AndroidPermissionState.normalize(fsString(mapFields, "usageAccess")),
            overlay = AndroidPermissionState.normalize(fsString(mapFields, "overlay")),
            vpn = AndroidPermissionState.normalize(fsString(mapFields, "vpn")),
            batteryOptimization = AndroidPermissionState.normalize(fsString(mapFields, "batteryOptimization")),
            accessibility = AndroidPermissionState.normalize(fsString(mapFields, "accessibility")),
            deviceAdmin = AndroidPermissionState.normalize(fsString(mapFields, "deviceAdmin"))
        )
    }

    private fun executeRequest(
        url: URL,
        method: String,
        bearerToken: String,
        jsonBody: String?
    ): Pair<Int, String> {
        val headers = mutableMapOf("Authorization" to "Bearer $bearerToken")
        if (jsonBody != null) headers["Content-Type"] = "application/json"
        return executeRawRequest(url, method, headers, jsonBody)
    }

    private fun executeRawRequest(
        url: URL,
        method: String,
        headers: Map<String, String>,
        body: String?
    ): Pair<Int, String> {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) doOutput = true
        }
        if (body != null) {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body)
                writer.flush()
            }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = if (stream != null) {
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        } else {
            ""
        }
        conn.disconnect()
        return code to text
    }

    private fun strVal(v: String) = JSONObject().put("stringValue", v)
    private fun intVal(v: Int) = JSONObject().put("integerValue", v.toString())
    private fun boolVal(v: Boolean) = JSONObject().put("booleanValue", v)
    private fun timestampVal(epochMillis: Long): JSONObject {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return JSONObject().put("timestampValue", sdf.format(Date(epochMillis)))
    }

    private fun serverTimeTransform(field: String) = JSONObject()
        .put("fieldPath", field)
        .put("setToServerValue", "REQUEST_TIME")

    private fun fsString(fields: JSONObject?, key: String): String? =
        fields?.optJSONObject(key)?.optString("stringValue")?.takeIf { fields.optJSONObject(key)?.has("stringValue") == true }

    private fun fsBool(fields: JSONObject?, key: String): Boolean? =
        if (fields?.optJSONObject(key)?.has("booleanValue") == true) {
            fields.optJSONObject(key)?.optBoolean("booleanValue")
        } else null

    private fun fsInt(fields: JSONObject?, key: String): Int? =
        fields?.optJSONObject(key)?.optString("integerValue")?.toIntOrNull()

    private fun fsLong(fields: JSONObject?, key: String): Long? =
        fields?.optJSONObject(key)?.optString("integerValue")?.toLongOrNull()

    private fun fsTimestampMs(fields: JSONObject?, key: String): Long {
        val raw = fields?.optJSONObject(key)?.optString("timestampValue") ?: return 0L
        if (raw.isBlank()) return 0L
        return try {
            val clean = raw.replace(Regex("\\.\\d+Z$"), "Z")
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            sdf.parse(clean)?.time ?: 0L
        } catch (_: Throwable) {
            0L
        }
    }

    private fun fsStringList(fields: JSONObject?, key: String): List<String> {
        val arr = fields?.optJSONObject(key)?.optJSONObject("arrayValue")?.optJSONArray("values")
            ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i)?.optString("stringValue")
                if (!s.isNullOrBlank()) add(s)
            }
        }
    }
}
