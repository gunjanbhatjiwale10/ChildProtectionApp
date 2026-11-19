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

data class CloudPolicyFetchResult(
    val success: Boolean,
    val policy: OfflinePolicySnapshot? = null,
    val guardianPinHash: String? = null,
    val message: String = ""
)

data class CloudSyncResult(
    val success: Boolean,
    val message: String = ""
)

/**
 * Lightweight HTTPS Firestore REST v1 client used by both Parent and Child v2.0 APKs
 * when a Hybrid CloudSyncSession is linked from the FamilyGuard Web Console.
 * Uses server-validated REQUEST_TIME transforms so all writes pass hardened firestore.rules.
 */
object CloudSyncClient {

    private const val TIMEOUT_MS = 6000

    private fun docPath(session: CloudSyncSession, relative: String): String {
        return "projects/${session.projectId}/databases/${session.databaseId}/documents/$relative"
    }

    private fun baseUrl(session: CloudSyncSession): String {
        return "https://firestore.googleapis.com/v1/projects/${session.projectId}/databases/${session.databaseId}/documents"
    }

    suspend fun fetchChildPolicy(session: CloudSyncSession): CloudPolicyFetchResult = withContext(Dispatchers.IO) {
        try {
            val childUrl = URL("${baseUrl(session)}/families/${session.familyId}/children/${session.childId}")
            val (code, body) = executeRequest(childUrl, "GET", session.idToken, null)
            if (code != 200) {
                return@withContext CloudPolicyFetchResult(false, message = "Cloud fetch HTTP $code")
            }
            val root = JSONObject(body)
            val fields = root.optJSONObject("fields")
                ?: return@withContext CloudPolicyFetchResult(false, message = "Empty child policy document")

            // Optionally fetch family doc to refresh guardianPinHash
            var pinHash = session.guardianPinHash
            try {
                val famUrl = URL("${baseUrl(session)}/families/${session.familyId}")
                val (fCode, fBody) = executeRequest(famUrl, "GET", session.idToken, null)
                if (fCode == 200) {
                    val fFields = JSONObject(fBody).optJSONObject("fields")
                    val fetchedPin = fsString(fFields, "guardianPinHash")
                    if (fetchedPin != null) pinHash = fetchedPin
                }
            } catch (_: Throwable) {
            }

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
                familyId = session.familyId,
                childId = session.childId,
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
                customBlockedDomains = blockedDomains,
                customAllowedDomains = allowedDomains,
                vpnFilterEnabled = fsBool(fields, "vpnFilterEnabled") ?: true,
                guardianPinHash = pinHash,
                extraTimeGrants = grants,
                issuedAtMillis = System.currentTimeMillis()
            )

            CloudPolicyFetchResult(
                success = true,
                policy = policy,
                guardianPinHash = pinHash,
                message = "Synced policy v${policy.version} from Cloud Firestore"
            )
        } catch (t: Throwable) {
            CloudPolicyFetchResult(false, message = "Cloud unreachable (${t.message ?: "offline"})")
        }
    }

    suspend fun pushChildTelemetry(
        session: CloudSyncSession,
        telemetry: OfflineChildTelemetry
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            val safeDeviceId = telemetry.deviceId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val fullName = docPath(session, "families/${session.familyId}/devices/$safeDeviceId")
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

            val docFields = JSONObject()
                .put("familyId", strVal(session.familyId))
                .put("ownerUid", strVal(session.ownerUid))
                .put("childId", strVal(session.childId))
                .put("deviceName", strVal(telemetry.deviceName.take(80)))
                .put("osVersion", strVal("Android ${android.os.Build.VERSION.RELEASE}".take(40)))
                .put("agentVersion", strVal("v2.0.0-full-hybrid"))
                .put("syncTransport", strVal("HYBRID"))
                .put("status", strVal(statusStr))
                .put("batteryPercent", intVal(telemetry.batteryPercent.coerceIn(0, 100)))
                .put("todayUsedMinutes", intVal(telemetry.todayTotalUsedMinutes.coerceIn(0, 1440)))
                .put("usageAccessGranted", boolVal(telemetry.usageAccessGranted))
                .put("overlayGranted", boolVal(telemetry.overlayGranted))
                .put("vpnRunning", boolVal(telemetry.vpnRunning))
                .put("batteryUnoptimized", boolVal(telemetry.batteryUnoptimized))
                .put("appliedPolicyVersion", intVal(telemetry.appliedPolicyVersion.coerceAtLeast(0)))
                .put("installedApps", JSONObject().put("arrayValue", JSONObject().put("values", installedValues)))

            val transforms = JSONArray()
                .put(serverTimeTransform("lastSeenAt"))
                .put(serverTimeTransform("updatedAt"))
                .put(serverTimeTransform("createdAt"))

            val commitBody = JSONObject().put(
                "writes",
                JSONArray().put(
                    JSONObject()
                        .put("update", JSONObject().put("name", fullName).put("fields", docFields))
                        .put("updateTransforms", transforms)
                )
            ).toString()

            val commitUrl = URL("${baseUrl(session)}:commit")
            val (code, _) = executeRequest(commitUrl, "POST", session.idToken, commitBody)
            if (code in 200..299) {
                CloudSyncResult(true, "Telemetry synced to Cloud Firestore")
            } else {
                CloudSyncResult(false, "Cloud telemetry HTTP $code")
            }
        } catch (t: Throwable) {
            CloudSyncResult(false, "Cloud offline (${t.message ?: "network"})")
        }
    }

    suspend fun pushAuditEntry(
        session: CloudSyncSession,
        entry: OfflineAuditEntry
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            val safeId = entry.id.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val fullName = docPath(session, "families/${session.familyId}/auditLogs/$safeId")
            val fields = JSONObject()
                .put("familyId", strVal(session.familyId))
                .put("ownerUid", strVal(session.ownerUid))
                .put("actorType", strVal(entry.actorType))
                .put("action", strVal(entry.action.take(64)))
                .put("severity", strVal(entry.severity))
                .put("target", strVal(entry.target.take(100)))
                .put("details", strVal(entry.details.take(300)))

            val commitBody = JSONObject().put(
                "writes",
                JSONArray().put(
                    JSONObject()
                        .put("update", JSONObject().put("name", fullName).put("fields", fields))
                        .put("currentDocument", JSONObject().put("exists", false))
                        .put("updateTransforms", JSONArray().put(serverTimeTransform("createdAt")))
                )
            ).toString()

            val commitUrl = URL("${baseUrl(session)}:commit")
            val (code, _) = executeRequest(commitUrl, "POST", session.idToken, commitBody)
            CloudSyncResult(code in 200..299, "Audit sync HTTP $code")
        } catch (t: Throwable) {
            CloudSyncResult(false, t.message ?: "audit error")
        }
    }

    suspend fun pushExtraTimeRequest(
        session: CloudSyncSession,
        request: OfflineExtraTimeRequest,
        childName: String
    ): CloudSyncResult = withContext(Dispatchers.IO) {
        try {
            val safeId = request.requestId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
            val fullName = docPath(session, "families/${session.familyId}/requests/$safeId")
            val fields = JSONObject()
                .put("familyId", strVal(session.familyId))
                .put("ownerUid", strVal(session.ownerUid))
                .put("childId", strVal(session.childId))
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

            val commitUrl = URL("${baseUrl(session)}:commit")
            val (code, _) = executeRequest(commitUrl, "POST", session.idToken, commitBody)
            CloudSyncResult(code in 200..299, "Request sync HTTP $code")
        } catch (t: Throwable) {
            CloudSyncResult(false, t.message ?: "request sync error")
        }
    }

    private fun executeRequest(
        url: URL,
        method: String,
        bearerToken: String,
        jsonBody: String?
    ): Pair<Int, String> {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Authorization", "Bearer $bearerToken")
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        if (jsonBody != null) {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(jsonBody)
                writer.flush()
            }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = if (stream != null) {
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        } else {
            ""
        }
        conn.disconnect()
        return code to body
    }

    private fun strVal(v: String) = JSONObject().put("stringValue", v)
    private fun intVal(v: Int) = JSONObject().put("integerValue", v.toString())
    private fun boolVal(v: Boolean) = JSONObject().put("booleanValue", v)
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
