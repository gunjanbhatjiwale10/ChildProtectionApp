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
            val existingPin = fsString(fFields, "guardianPinHash")?.takeIf { it.isNotBlank() } ?: guardianPinHash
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

            var resolvedChildId = "child-primary-01"
            var resolvedChildName = childName.ifBlank { "Child" }
            val childrenUrl = URL("${baseUrl(projectId, databaseId)}/families/$existingFid/children?pageSize=5")
            val (cCode, cBody) = executeRequest(childrenUrl, "GET", auth.idToken, null)
            if (cCode == 200) {
                val cDocs = JSONObject(cBody).optJSONArray("documents")
                val firstChild = cDocs?.optJSONObject(0)
                if (firstChild != null) {
                    resolvedChildId = firstChild.optString("name", "").substringAfterLast('/').ifBlank { resolvedChildId }
                    resolvedChildName = fsString(firstChild.optJSONObject("fields"), "displayName") ?: resolvedChildName
                }
            }

            val session = ParentCloudSession(
                projectId = projectId,
                databaseId = databaseId,
                apiKey = apiKey,
                familyId = existingFid,
                familyName = existingFamName,
                ownerUid = auth.uid,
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
                guardianPinHash = guardianPinHash
            )
            val initialPolicy = basePolicy.copy(
                version = 1,
                familyId = newFamilyId,
                childId = newChildId,
                guardianPinHash = guardianPinHash
            ).signAsymmetric(newHmac, actor = "PARENT_ANDROID")

            val idxPath = docPath(projectId, databaseId, "guardianFamilyIndex/${auth.uid}")
            val famPath = docPath(projectId, databaseId, "families/$newFamilyId")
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
                .put("instantLockReason", strVal(initialPolicy.instantLockReason.take(120)))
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
                .put("guardianPinHash", strVal(guardianPinHash))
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
        childName: String
    ): PairingSessionIssueResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val sessionId = "pair_${System.currentTimeMillis().toString(36)}_${OfflineCryptoHelper.generateSecretHex(6)}"
            val pairingSecret256Hex = OfflineCryptoHelper.generateSecretHex(32)
            val sixDigitFallback = OfflineCryptoHelper.generateSixDigitCode()
            val claimCodeHash = OfflineCryptoHelper.computeV30PairingClaimHash(sessionId, pairingSecret256Hex)
            val numericCodeHash = OfflineCryptoHelper.computePairingClaimHash(sessionId, sixDigitFallback)
            val expiresAtMs = System.currentTimeMillis() + 15 * 60_000L

            val fullName = docPath(active.projectId, active.databaseId, "families/${active.familyId}/pairingSessions/$sessionId")
            val fields = JSONObject()
                .put("familyId", strVal(active.familyId))
                .put("ownerUid", strVal(active.ownerUid))
                .put("childId", strVal(childId))
                .put("childName", strVal(childName.take(60)))
                .put("claimCodeHash", strVal(claimCodeHash))
                .put("numericCodeHash", strVal(numericCodeHash))
                .put("claimProof", strVal(""))
                .put("status", strVal("OPEN"))
                .put("pairingProtocol", strVal(ChildPairingPayload.PROTOCOL_V31))
                .put("createdByUid", strVal(active.ownerUid))
                .put("claimedByDeviceUid", strVal(""))
                .put("claimedDeviceId", strVal(""))
                .put("expiresAt", timestampVal(expiresAtMs))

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
            if (code in 200..299) {
                val payload = ChildPairingPayload(
                    projectId = active.projectId,
                    databaseId = active.databaseId,
                    apiKey = active.apiKey,
                    familyId = active.familyId,
                    familyName = active.familyName,
                    ownerUid = active.ownerUid,
                    childId = childId,
                    childName = childName,
                    sessionId = sessionId,
                    sixDigitCode = sixDigitFallback,
                    hmacSecretHex = active.hmacSecretHex,
                    guardianPinHash = active.guardianPinHash,
                    expiresAtMillis = expiresAtMs,
                    pairingSecretHex = pairingSecret256Hex,
                    policyPublicKeySpkiB64 = active.policyPublicKeySpkiB64,
                    protocol = ChildPairingPayload.PROTOCOL_V31
                )
                PairingSessionIssueResult(
                    success = true,
                    payload = payload,
                    refreshedSession = active,
                    message = "15-minute single-use Child pairing QR created (FGCHILD31)"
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
                .put("guardianPinHash", strVal(signed.guardianPinHash.ifBlank { active.guardianPinHash }))
                .put("policyChecksum", strVal(signed.policyChecksum.take(64)))
                .put("policySignature", strVal(signed.policySignature.take(256)))
                .put("policyAlgorithm", strVal(signed.policyAlgorithm))
                .put("publishedByActor", strVal("PARENT_ANDROID"))
                .put("schemaVersion", intVal(3))

            val childMaskPaths = JSONArray().apply {
                listOf(
                    "displayName", "ageBand", "policyVersion", "dailyTotalLimitMinutes",
                    "instantLockActive", "instantLockReason",
                    "bedtimeEnabled", "bedtimeWeekdayStart", "bedtimeWeekdayEnd",
                    "bedtimeWeekendStart", "bedtimeWeekendEnd",
                    "categoryLimits", "appRules", "scheduleWindows", "blockedDomains", "allowedDomains",
                    "vpnFilterEnabled", "guardianPinHash",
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
                        .put("updateTransforms", JSONArray().put(serverTimeTransform("updatedAt")))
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
                    guardianPinHash = payload.guardianPinHash,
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
                    fallbackPinHash = active.guardianPinHash,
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

    /**
     * FG30-FR-030: Verifiable Family Data Deletion.
     * Deletes all subcollection documents under families/{fid} and finally the family document itself.
     */
    suspend fun deleteFamilyInCloud(parentSession: ParentCloudSession): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            var active = ensureFreshParentSession(parentSession)
            val subcollections = listOf(
                "syncCursors", "pairingSessions", "telemetry", "auditLogs",
                "requests", "policies", "devices", "deviceAuth", "children"
            )
            var deletedCount = 0
            for (sub in subcollections) {
                val listUrl = URL("${baseUrl(active.projectId, active.databaseId)}/families/${active.familyId}/$sub?pageSize=100")
                val (lCode, lBody) = executeRequest(listUrl, "GET", active.idToken, null)
                if (lCode == 200) {
                    val docs = JSONObject(lBody).optJSONArray("documents") ?: continue
                    val writes = JSONArray()
                    for (i in 0 until docs.length()) {
                        val name = docs.optJSONObject(i)?.optString("name", "") ?: ""
                        if (name.isNotBlank()) {
                            writes.put(JSONObject().put("delete", name))
                        }
                    }
                    if (writes.length() > 0) {
                        val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
                        val (dCode, _) = executeRequest(commitUrl, "POST", active.idToken, JSONObject().put("writes", writes).toString())
                        if (dCode in 200..299) deletedCount += writes.length()
                    }
                }
            }
            val rootDeleteWrites = JSONArray()
                .put(JSONObject().put("delete", docPath(active.projectId, active.databaseId, "families/${active.familyId}")))
                .put(JSONObject().put("delete", docPath(active.projectId, active.databaseId, "guardianFamilyIndex/${active.ownerUid}")))
            val commitUrl = URL("${baseUrl(active.projectId, active.databaseId)}:commit")
            val (fCode, fBody) = executeRequest(commitUrl, "POST", active.idToken, JSONObject().put("writes", rootDeleteWrites).toString())
            if (fCode in 200..299 || fCode == 404) {
                CloudSyncResult(true, statusCode = fCode, message = "Family & $deletedCount cloud records verifiably deleted")
            } else {
                CloudSyncResult(false, statusCode = fCode, message = friendlyFirestoreError(fCode, fBody))
            }
        } catch (t: Throwable) {
            CloudSyncResult(false, message = "Delete failed (${t.message ?: "offline"})")
        }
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
            var pinHash = session.guardianPinHash
            try {
                val famUrl = URL("${baseUrl(session.projectId, session.databaseId)}/families/${session.familyId}")
                val (fCode, fBody) = executeRequest(famUrl, "GET", session.idToken, null)
                if (fCode == 200) {
                    val fFields = JSONObject(fBody).optJSONObject("fields")
                    val fetchedPin = fsString(fFields, "guardianPinHash")
                    if (!fetchedPin.isNullOrBlank()) pinHash = fetchedPin
                }
            } catch (_: Throwable) {
            }
            parseChildPolicyDocument(body, session.familyId, session.childId, pinHash)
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
        fallbackPinHash: String,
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

        val pinHash = fsString(fields, "guardianPinHash")?.takeIf { it.isNotBlank() } ?: fallbackPinHash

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
            appRules = appRules.ifEmpty { OfflinePolicySnapshot.defaultAppRules() },
            scheduleWindows = scheduleWindows,
            customBlockedDomains = blockedDomains,
            customAllowedDomains = allowedDomains,
            vpnFilterEnabled = fsBool(fields, "vpnFilterEnabled") ?: true,
            guardianPinHash = pinHash,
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
            guardianPinHash = pinHash,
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
