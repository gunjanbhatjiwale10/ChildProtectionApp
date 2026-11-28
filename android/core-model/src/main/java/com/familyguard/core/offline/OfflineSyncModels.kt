/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 — Core Offline, Pairing & Policy Models.
 */
package com.familyguard.core.offline

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Legacy v2.0 CloudSyncSession retained for backward-compatible migration and Parent fallback.
 */
data class CloudSyncSession(
    val projectId: String,
    val databaseId: String,
    val familyId: String,
    val familyName: String,
    val ownerUid: String,
    val childId: String,
    val childName: String,
    val syncCode: String,
    val guardianPinHash: String = "",
    val idToken: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("pid", projectId)
        put("db", databaseId)
        put("fid", familyId)
        put("fn", familyName)
        put("uid", ownerUid)
        put("cid", childId)
        put("cn", childName)
        put("code", syncCode)
        put("pinHash", guardianPinHash)
        put("tok", idToken)
    }

    companion object {
        fun fromCloudQrString(raw: String): CloudSyncSession? {
            return try {
                val trimmed = raw.trim()
                if (!trimmed.startsWith("FGCLOUD2:")) return null
                val obj = JSONObject(trimmed.removePrefix("FGCLOUD2:"))
                val pid = obj.getString("pid")
                val db = obj.getString("db")
                val fid = obj.getString("fid")
                val uid = obj.getString("uid")
                val tok = obj.getString("tok")
                if (pid.isBlank() || db.isBlank() || fid.isBlank() || uid.isBlank() || tok.isBlank()) {
                    return null
                }
                CloudSyncSession(
                    projectId = pid,
                    databaseId = db,
                    familyId = fid,
                    familyName = obj.optString("fn", "FamilyGuard"),
                    ownerUid = uid,
                    childId = obj.optString("cid", "child-offline-01"),
                    childName = obj.optString("cn", "Child"),
                    syncCode = obj.optString("code", "SYNC00"),
                    guardianPinHash = obj.optString("pinHash", ""),
                    idToken = tok
                )
            } catch (_: Throwable) {
                null
            }
        }

        fun fromJson(obj: JSONObject): CloudSyncSession? {
            return try {
                CloudSyncSession(
                    projectId = obj.getString("pid"),
                    databaseId = obj.getString("db"),
                    familyId = obj.getString("fid"),
                    familyName = obj.optString("fn", "FamilyGuard"),
                    ownerUid = obj.getString("uid"),
                    childId = obj.optString("cid", "child-offline-01"),
                    childName = obj.optString("cn", "Child"),
                    syncCode = obj.optString("code", "SYNC00"),
                    guardianPinHash = obj.optString("pinHash", ""),
                    idToken = obj.getString("tok")
                )
            } catch (_: Throwable) {
                null
            }
        }
    }
}

/**
 * v3.0 Parent-Only Renewable Cloud Session (in-app Guardian Auth or QR prefix: FGPARENT2:).
 * Carries Guardian's renewable Firebase Auth refreshToken + Web API key + ECDSA P-256 public key.
 * NEVER shared with or persisted on Child devices.
 */
data class ParentCloudSession(
    val projectId: String,
    val databaseId: String,
    val apiKey: String,
    val familyId: String,
    val familyName: String,
    val ownerUid: String,
    val childId: String,
    val childName: String,
    val syncCode: String,
    val hmacSecretHex: String,
    val guardianPinHash: String = "",
    val refreshToken: String,
    val idToken: String,
    val idTokenExpiresAtMs: Long = System.currentTimeMillis() + 3_300_000L,
    val policyPublicKeySpkiB64: String = "",
    val email: String = "",
    val emailVerified: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("pid", projectId)
        put("db", databaseId)
        put("key", apiKey)
        put("fid", familyId)
        put("fn", familyName)
        put("uid", ownerUid)
        put("cid", childId)
        put("cn", childName)
        put("code", syncCode)
        put("sec", hmacSecretHex)
        put("pinHash", guardianPinHash)
        put("rtok", refreshToken)
        put("tok", idToken)
        put("exp", idTokenExpiresAtMs)
        if (policyPublicKeySpkiB64.isNotBlank()) put("pub", policyPublicKeySpkiB64)
        if (email.isNotBlank()) put("email", email)
        put("emailVerified", emailVerified)
    }

    fun toLegacyCloudSession(): CloudSyncSession = CloudSyncSession(
        projectId = projectId,
        databaseId = databaseId,
        familyId = familyId,
        familyName = familyName,
        ownerUid = ownerUid,
        childId = childId,
        childName = childName,
        syncCode = syncCode,
        guardianPinHash = guardianPinHash,
        idToken = idToken
    )

    companion object {
        fun fromQrString(raw: String): ParentCloudSession? {
            return try {
                val trimmed = raw.trim()
                if (!trimmed.startsWith("FGPARENT2:")) return null
                val obj = JSONObject(trimmed.removePrefix("FGPARENT2:"))
                fromJson(obj)
            } catch (_: Throwable) {
                null
            }
        }

        fun fromJson(obj: JSONObject): ParentCloudSession? {
            return try {
                val pid = obj.getString("pid")
                val db = obj.getString("db")
                val key = obj.optString("key", "")
                val fid = obj.getString("fid")
                val uid = obj.getString("uid")
                val tok = obj.optString("tok", "")
                val rtok = obj.optString("rtok", "")
                if (pid.isBlank() || db.isBlank() || fid.isBlank() || uid.isBlank()) return null
                if (tok.isBlank() && rtok.isBlank()) return null
                ParentCloudSession(
                    projectId = pid,
                    databaseId = db,
                    apiKey = key,
                    familyId = fid,
                    familyName = obj.optString("fn", "FamilyGuard"),
                    ownerUid = uid,
                    childId = obj.optString("cid", "child-offline-01"),
                    childName = obj.optString("cn", "Child"),
                    syncCode = obj.optString("code", "SYNC00"),
                    hmacSecretHex = obj.optString("sec", ""),
                    guardianPinHash = obj.optString("pinHash", ""),
                    refreshToken = rtok,
                    idToken = tok,
                    idTokenExpiresAtMs = obj.optLong("exp", System.currentTimeMillis() + 3_300_000L),
                    policyPublicKeySpkiB64 = obj.optString("pub", ""),
                    email = obj.optString("email", ""),
                    emailVerified = obj.optBoolean("emailVerified", true)
                )
            } catch (_: Throwable) {
                null
            }
        }
    }
}

/**
 * v3.0 Single-Use 15-Minute Child Pairing Payload (QR prefix: FGCHILD30: or legacy FGCHILD21:).
 * Rev 1.2: Uses a 256-bit CSPRNG pairingSecretHex (64 hex chars) generated directly by Parent Mode,
 * carries the Guardian's ECDSA P-256 public key (SPKI Base64), and contains ZERO Guardian tokens.
 */
data class ChildPairingPayload(
    val projectId: String,
    val databaseId: String,
    val apiKey: String,
    val familyId: String,
    val familyName: String,
    val ownerUid: String,
    val childId: String,
    val childName: String,
    val sessionId: String,
    val sixDigitCode: String,
    val hmacSecretHex: String,
    val guardianPinHash: String = "",
    val expiresAtMillis: Long = System.currentTimeMillis() + 900_000L,
    val pairingSecretHex: String = "",
    val policyPublicKeySpkiB64: String = "",
    val protocol: String = PROTOCOL_V30
) {
    fun isV30(): Boolean = (protocol == PROTOCOL_V31 || protocol == PROTOCOL_V30) && pairingSecretHex.length >= 64

    /**
     * Phase 6: 6-digit numeric cloud pairing (FGCHILD21) is strictly disabled for the external pilot.
     * Cloud pairing requires high-entropy 256-bit QR payloads (FGCHILD31 / FGCHILD30) within TTL.
     */
    fun validateForPilotCloudClaim(nowMillis: Long = System.currentTimeMillis()): String? {
        if (!isV30()) {
            return "6-digit numeric cloud pairing is disabled for the pilot. Scan a 256-bit FGCHILD31 QR code from Parent Mode."
        }
        if (expiresAtMillis > 0L && nowMillis > expiresAtMillis) {
            return "This 15-minute pairing QR has expired. Generate a fresh FGCHILD31 QR code in Parent Mode."
        }
        return null
    }

    fun isPilotCloudPairingAllowed(nowMillis: Long = System.currentTimeMillis()): Boolean =
        validateForPilotCloudClaim(nowMillis) == null

    fun computeClaimProof(): String = if (isV30()) {
        OfflineCryptoHelper.computeV30PairingClaimHash(sessionId, pairingSecretHex)
    } else {
        OfflineCryptoHelper.computePairingClaimHash(sessionId, sixDigitCode)
    }

    fun toQrString(): String {
        val useV30 = isV30()
        val obj = JSONObject().apply {
            put("pid", projectId)
            put("db", databaseId)
            put("key", apiKey)
            put("fid", familyId)
            put("fn", familyName)
            put("oid", ownerUid)
            put("cid", childId)
            put("cn", childName)
            put("sid", sessionId)
            if (useV30) {
                put("psec", pairingSecretHex)
                if (sixDigitCode.isNotBlank()) put("code", sixDigitCode)
                if (policyPublicKeySpkiB64.isNotBlank()) put("pub", policyPublicKeySpkiB64)
            } else {
                put("code", sixDigitCode)
            }
            put("sec", hmacSecretHex)
            // Phase 4: guardianPinHash is strictly guardian-only and NEVER emitted in Child pairing payloads
            put("exp", expiresAtMillis)
        }
        return when {
            protocol == PROTOCOL_V31 && useV30 -> "FGCHILD31:$obj"
            useV30 -> "FGCHILD30:$obj"
            else -> "FGCHILD21:$obj"
        }
    }

    companion object {
        const val PROTOCOL_V31 = "FGCHILD31"
        const val PROTOCOL_V30 = "FGCHILD30"
        const val PROTOCOL_V21 = "FGCHILD21"

        fun fromQrString(raw: String): ChildPairingPayload? {
            return try {
                val trimmed = raw.trim()
                val isV31 = trimmed.startsWith("FGCHILD31:")
                val isV30 = trimmed.startsWith("FGCHILD30:")
                val isV21 = trimmed.startsWith("FGCHILD21:")
                if (!isV31 && !isV30 && !isV21) return null
                val prefix = when {
                    isV31 -> "FGCHILD31:"
                    isV30 -> "FGCHILD30:"
                    else -> "FGCHILD21:"
                }
                val obj = JSONObject(trimmed.removePrefix(prefix))
                val pid = obj.getString("pid")
                val db = obj.getString("db")
                val key = obj.getString("key")
                val fid = obj.getString("fid")
                val oid = obj.getString("oid")
                val cid = obj.getString("cid")
                val sid = obj.getString("sid")
                val psec = obj.optString("psec", "")
                val code = obj.optString("code", "")
                if (pid.isBlank() || db.isBlank() || key.isBlank() || fid.isBlank() ||
                    oid.isBlank() || cid.isBlank() || sid.isBlank()
                ) {
                    return null
                }
                if ((isV31 || isV30) && psec.length < 64) return null
                if (!isV31 && !isV30 && code.isBlank()) return null
                ChildPairingPayload(
                    projectId = pid,
                    databaseId = db,
                    apiKey = key,
                    familyId = fid,
                    familyName = obj.optString("fn", "FamilyGuard"),
                    ownerUid = oid,
                    childId = cid,
                    childName = obj.optString("cn", "Child"),
                    sessionId = sid,
                    sixDigitCode = code.ifBlank { psec.take(8).uppercase() },
                    hmacSecretHex = obj.optString("sec", ""),
                    guardianPinHash = "",
                    expiresAtMillis = obj.optLong("exp", System.currentTimeMillis() + 900_000L),
                    pairingSecretHex = psec,
                    policyPublicKeySpkiB64 = obj.optString("pub", ""),
                    protocol = when {
                        isV31 -> PROTOCOL_V31
                        isV30 -> PROTOCOL_V30
                        else -> PROTOCOL_V21
                    }
                )
            } catch (_: Throwable) {
                null
            }
        }
    }
}

/**
 * Isolated Child Device Cloud Session persisted inside AndroidKeyStore on the Child phone
 * after completing atomic pairing session claim. Holds ONLY the Child device's own Firebase
 * Auth UID + renewable refresh token + Guardian ECDSA public key (never Guardian credentials).
 */
data class ChildDeviceCloudSession(
    val projectId: String,
    val databaseId: String,
    val apiKey: String,
    val familyId: String,
    val familyName: String,
    val ownerUid: String,
    val childId: String,
    val childName: String,
    val deviceId: String,
    val deviceAuthUid: String,
    val deviceRefreshToken: String,
    val deviceIdToken: String,
    val idTokenExpiresAtMs: Long,
    val hmacSecretHex: String,
    val guardianPinHash: String = "",
    val policyPublicKeySpkiB64: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("pid", projectId)
        put("db", databaseId)
        put("key", apiKey)
        put("fid", familyId)
        put("fn", familyName)
        put("oid", ownerUid)
        put("cid", childId)
        put("cn", childName)
        put("did", deviceId)
        put("duid", deviceAuthUid)
        put("rtok", deviceRefreshToken)
        put("tok", deviceIdToken)
        put("exp", idTokenExpiresAtMs)
        put("sec", hmacSecretHex)
        // Phase 4: ChildDeviceCloudSession never stores guardianPinHash
        if (policyPublicKeySpkiB64.isNotBlank()) put("pub", policyPublicKeySpkiB64)
    }

    companion object {
        fun fromJson(obj: JSONObject): ChildDeviceCloudSession? {
            return try {
                val pid = obj.getString("pid")
                val db = obj.getString("db")
                val key = obj.getString("key")
                val fid = obj.getString("fid")
                val oid = obj.getString("oid")
                val cid = obj.getString("cid")
                val did = obj.getString("did")
                val duid = obj.getString("duid")
                val rtok = obj.getString("rtok")
                val tok = obj.getString("tok")
                if (pid.isBlank() || fid.isBlank() || did.isBlank() || duid.isBlank()) return null
                ChildDeviceCloudSession(
                    projectId = pid,
                    databaseId = db,
                    apiKey = key,
                    familyId = fid,
                    familyName = obj.optString("fn", "FamilyGuard"),
                    ownerUid = oid,
                    childId = cid,
                    childName = obj.optString("cn", "Child"),
                    deviceId = did,
                    deviceAuthUid = duid,
                    deviceRefreshToken = rtok,
                    deviceIdToken = tok,
                    idTokenExpiresAtMs = obj.optLong("exp", System.currentTimeMillis() + 3_300_000L),
                    hmacSecretHex = obj.optString("sec", ""),
                    guardianPinHash = "",
                    policyPublicKeySpkiB64 = obj.optString("pub", "")
                )
            } catch (_: Throwable) {
                null
            }
        }
    }
}

/**
 * Immutable Cloud Policy History Entry for audit and one-click rollback.
 */
data class PolicyHistoryEntry(
    val policyId: String,
    val childId: String,
    val version: Int,
    val summary: String,
    val publishedByActor: String,
    val rollbackFromVersion: Int = 0,
    val dailyTotalLimitMinutes: Int,
    val instantLockActive: Boolean,
    val bedtimeEnabled: Boolean,
    val bedtimeWeekdayStart: String,
    val bedtimeWeekdayEnd: String,
    val bedtimeWeekendStart: String,
    val bedtimeWeekendEnd: String,
    val categoryLimits: Map<String, Int>,
    val appRules: List<OfflineAppRule>,
    val scheduleWindows: List<OfflineScheduleWindow> = emptyList(),
    val blockedDomains: List<String>,
    val allowedDomains: List<String>,
    val vpnFilterEnabled: Boolean,
    val policyChecksum: String = "",
    val policySignature: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("policyId", policyId)
        put("childId", childId)
        put("version", version)
        put("summary", summary)
        put("publishedByActor", publishedByActor)
        put("rollbackFromVersion", rollbackFromVersion)
        put("dailyTotalLimitMinutes", dailyTotalLimitMinutes)
        put("instantLockActive", instantLockActive)
        put("bedtimeEnabled", bedtimeEnabled)
        put("bedtimeWeekdayStart", bedtimeWeekdayStart)
        put("bedtimeWeekdayEnd", bedtimeWeekdayEnd)
        put("bedtimeWeekendStart", bedtimeWeekendStart)
        put("bedtimeWeekendEnd", bedtimeWeekendEnd)
        put("categoryLimits", JSONObject().apply { categoryLimits.forEach { (k, v) -> put(k, v) } })
        put("appRules", JSONArray().apply { appRules.forEach { put(it.toJson()) } })
        put("scheduleWindows", JSONArray().apply { scheduleWindows.forEach { put(it.toJson()) } })
        put("blockedDomains", JSONArray(blockedDomains))
        put("allowedDomains", JSONArray(allowedDomains))
        put("vpnFilterEnabled", vpnFilterEnabled)
        put("policyChecksum", policyChecksum)
        put("policySignature", policySignature)
        put("createdAtMillis", createdAtMillis)
    }

    companion object {
        fun fromJson(obj: JSONObject): PolicyHistoryEntry {
            val rulesArr = obj.optJSONArray("appRules") ?: JSONArray()
            val rules = buildList {
                for (i in 0 until rulesArr.length()) add(OfflineAppRule.fromJson(rulesArr.getJSONObject(i)))
            }
            val blkArr = obj.optJSONArray("blockedDomains") ?: JSONArray()
            val blk = buildList { for (i in 0 until blkArr.length()) add(blkArr.getString(i)) }
            val allowArr = obj.optJSONArray("allowedDomains") ?: JSONArray()
            val allow = buildList { for (i in 0 until allowArr.length()) add(allowArr.getString(i)) }
            val catObj = obj.optJSONObject("categoryLimits")
            val cats = OfflinePolicySnapshot.defaultCategoryLimits().toMutableMap()
            if (catObj != null) {
                listOf("GAMES", "SOCIAL", "ENTERTAINMENT", "EDUCATION").forEach { k ->
                    if (catObj.has(k)) cats[k] = catObj.optInt(k, cats[k] ?: 60)
                }
            }
            val schedArr = obj.optJSONArray("scheduleWindows") ?: JSONArray()
            val schedWindows = buildList {
                for (i in 0 until schedArr.length()) {
                    schedArr.optJSONObject(i)?.let { add(OfflineScheduleWindow.fromJson(it)) }
                }
            }
            return PolicyHistoryEntry(
                policyId = obj.optString("policyId", "v1"),
                childId = obj.optString("childId", ""),
                version = obj.optInt("version", 1),
                summary = obj.optString("summary", "Policy revision"),
                publishedByActor = obj.optString("publishedByActor", "WEB_CONSOLE"),
                rollbackFromVersion = obj.optInt("rollbackFromVersion", 0),
                dailyTotalLimitMinutes = obj.optInt("dailyTotalLimitMinutes", 120),
                instantLockActive = obj.optBoolean("instantLockActive", false),
                bedtimeEnabled = obj.optBoolean("bedtimeEnabled", false),
                bedtimeWeekdayStart = obj.optString("bedtimeWeekdayStart", "21:00"),
                bedtimeWeekdayEnd = obj.optString("bedtimeWeekdayEnd", "07:00"),
                bedtimeWeekendStart = obj.optString("bedtimeWeekendStart", "22:30"),
                bedtimeWeekendEnd = obj.optString("bedtimeWeekendEnd", "08:00"),
                categoryLimits = cats,
                appRules = rules,
                scheduleWindows = schedWindows,
                blockedDomains = blk,
                allowedDomains = allow,
                vpnFilterEnabled = obj.optBoolean("vpnFilterEnabled", true),
                policyChecksum = obj.optString("policyChecksum", ""),
                policySignature = obj.optString("policySignature", ""),
                createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis())
            )
        }
    }
}

data class CloudDeviceStatus(
    val deviceId: String,
    val deviceAuthUid: String,
    val childId: String,
    val deviceName: String,
    val status: String,
    val provisioningMode: String,
    val syncTransport: String,
    val batteryPercent: Int,
    val charging: Boolean,
    val todayUsedMinutes: Int,
    val usageAccessGranted: Boolean,
    val overlayGranted: Boolean,
    val vpnRunning: Boolean,
    val batteryUnoptimized: Boolean,
    val privateDnsActive: Boolean,
    val privateDnsServer: String,
    val receivedPolicyVersion: Int,
    val enforcedPolicyVersion: Int,
    val lastSeenAtMillis: Long,
    val deviceLabel: String = deviceName,
    val model: String = "",
    val connectivity: String = FamilyGovernanceConstants.CONN_HYBRID_ONLINE,
    val permissions: DevicePermissionMatrix = DevicePermissionMatrix.fromLegacyBooleans(
        usageAccessGranted = usageAccessGranted,
        overlayGranted = overlayGranted,
        vpnRunning = vpnRunning,
        batteryUnoptimized = batteryUnoptimized,
        provisioningMode = provisioningMode
    )
)

data class PairingInvitePayload(
    val version: Int = 3,
    val familyId: String,
    val familyName: String,
    val childId: String,
    val childName: String,
    val pairingCode: String,
    val hmacSecretHex: String,
    val parentHostHint: String?,
    val guardianPinHash: String = "",
    val createdAtMillis: Long,
    val expiresAtMillis: Long,
    val policyPublicKeySpkiB64: String = ""
) {
    fun toQrString(): String {
        val json = JSONObject().apply {
            put("v", version)
            put("fid", familyId)
            put("fn", familyName)
            put("cid", childId)
            put("cn", childName)
            put("code", pairingCode)
            put("sec", hmacSecretHex)
            if (!parentHostHint.isNullOrBlank()) put("host", parentHostHint)
            // Phase 4: LAN pairing invites never carry guardianPinHash
            if (policyPublicKeySpkiB64.isNotBlank()) put("pub", policyPublicKeySpkiB64)
            put("iat", createdAtMillis)
            put("exp", expiresAtMillis)
        }
        return "FG1:${json}"
    }

    companion object {
        fun fromQrString(raw: String): PairingInvitePayload? {
            return try {
                val trimmed = raw.trim()
                if (!trimmed.startsWith("FG1:")) return null
                val clean = trimmed.removePrefix("FG1:")
                val obj = JSONObject(clean)
                PairingInvitePayload(
                    version = obj.optInt("v", 1),
                    familyId = obj.getString("fid"),
                    familyName = obj.optString("fn", "FamilyGuard"),
                    childId = obj.getString("cid"),
                    childName = obj.optString("cn", "Child"),
                    pairingCode = obj.getString("code"),
                    hmacSecretHex = obj.getString("sec"),
                    parentHostHint = obj.optString("host").takeIf { it.isNotBlank() },
                    guardianPinHash = "",
                    createdAtMillis = obj.optLong("iat", System.currentTimeMillis()),
                    expiresAtMillis = obj.optLong("exp", System.currentTimeMillis() + 900_000L),
                    policyPublicKeySpkiB64 = obj.optString("pub", "")
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class OfflineAppRule(
    val packageName: String,
    val appName: String,
    val category: String,
    val dailyLimitMinutes: Int?,
    val blocked: Boolean,
    val mandatory: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("packageName", packageName)
        put("appName", appName)
        put("category", category)
        if (dailyLimitMinutes != null) put("dailyLimitMinutes", dailyLimitMinutes)
        put("blocked", blocked)
        put("mandatory", mandatory)
    }

    companion object {
        fun fromJson(obj: JSONObject): OfflineAppRule = OfflineAppRule(
            packageName = obj.getString("packageName"),
            appName = obj.optString("appName", obj.getString("packageName")),
            category = obj.optString("category", "GENERAL"),
            dailyLimitMinutes = if (obj.has("dailyLimitMinutes") && !obj.isNull("dailyLimitMinutes")) {
                obj.getInt("dailyLimitMinutes")
            } else {
                null
            },
            blocked = obj.optBoolean("blocked", false),
            mandatory = obj.optBoolean("mandatory", false)
        )
    }
}

data class OfflineInstalledApp(
    val packageName: String,
    val appName: String,
    val category: String = "GENERAL",
    val usedMinutesToday: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("packageName", packageName)
        put("appName", appName)
        put("category", category)
        put("usedMinutesToday", usedMinutesToday)
    }

    companion object {
        fun fromJson(obj: JSONObject): OfflineInstalledApp = OfflineInstalledApp(
            packageName = obj.getString("packageName"),
            appName = obj.optString("appName", obj.getString("packageName")),
            category = obj.optString("category", "GENERAL"),
            usedMinutesToday = obj.optInt("usedMinutesToday", 0)
        )
    }
}

data class OfflineAuditEntry(
    val id: String,
    val actorType: String, // GUARDIAN, CHILD_DEVICE, SYSTEM
    val action: String,
    val severity: String, // INFO, WARNING, CRITICAL
    val target: String,
    val details: String,
    val timestampMillis: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("actorType", actorType)
        put("action", action)
        put("severity", severity)
        put("target", target)
        put("details", details)
        put("timestampMillis", timestampMillis)
    }

    companion object {
        fun fromJson(obj: JSONObject): OfflineAuditEntry = OfflineAuditEntry(
            id = obj.optString("id", "audit-${System.currentTimeMillis()}"),
            actorType = obj.optString("actorType", "SYSTEM"),
            action = obj.optString("action", "EVENT"),
            severity = obj.optString("severity", "INFO"),
            target = obj.optString("target", "Device"),
            details = obj.optString("details", ""),
            timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis())
        )
    }
}

data class OfflineExtraTimeGrant(
    val grantId: String,
    val packageName: String?,
    val minutesGranted: Int,
    val grantedAtMillis: Long,
    val expiresAtMillis: Long,
    val monotonicAnchorElapsedMs: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("grantId", grantId)
        if (packageName != null) put("packageName", packageName)
        put("minutesGranted", minutesGranted)
        put("grantedAtMillis", grantedAtMillis)
        put("expiresAtMillis", expiresAtMillis)
        put("monotonicAnchorElapsedMs", monotonicAnchorElapsedMs)
    }

    companion object {
        fun fromJson(obj: JSONObject): OfflineExtraTimeGrant = OfflineExtraTimeGrant(
            grantId = obj.getString("grantId"),
            packageName = obj.optString("packageName").takeIf { it.isNotBlank() && it != "null" },
            minutesGranted = obj.getInt("minutesGranted"),
            grantedAtMillis = obj.getLong("grantedAtMillis"),
            expiresAtMillis = obj.getLong("expiresAtMillis"),
            monotonicAnchorElapsedMs = obj.optLong("monotonicAnchorElapsedMs", 0L)
        )
    }
}

data class OfflinePolicySnapshot(
    val version: Int = 1,
    val familyId: String = "offline-family",
    val childId: String = "offline-child",
    val dailyTotalLimitMinutes: Int = 120,
    val instantLockActive: Boolean = false,
    val instantLockReason: String? = null,
    val bedtimeEnabled: Boolean = false,
    val bedtimeWeekdayStart: String = "21:00",
    val bedtimeWeekdayEnd: String = "07:00",
    val bedtimeWeekendStart: String = "22:30",
    val bedtimeWeekendEnd: String = "08:00",
    val categoryLimits: Map<String, Int> = defaultCategoryLimits(),
    val appRules: List<OfflineAppRule> = defaultAppRules(),
    val scheduleWindows: List<OfflineScheduleWindow> = emptyList(),
    val blockedCategories: List<String> = listOf("ADULT", "GAMBLING", "MALWARE_PHISHING", "WEAPONS"),
    val customBlockedDomains: List<String> = listOf("tiktok.com", "omegle.com"),
    val customAllowedDomains: List<String> = listOf("wikipedia.org", "khanacademy.org", "duolingo.com"),
    val blockDirectIpAccess: Boolean = true,
    val vpnFilterEnabled: Boolean = true,
    val guardianPinHash: String = "",
    val remoteRevoked: Boolean = false,
    val extraTimeGrants: List<OfflineExtraTimeGrant> = emptyList(),
    val issuedAtMillis: Long = System.currentTimeMillis(),
    val policyChecksum: String = "",
    val policySignature: String = "",
    val policyAlgorithm: String = AsymmetricPolicySigner.ALGO_ECDSA_P256,
    val publishedByActor: String = "SYSTEM"
) {
    /**
     * Canonical deterministic payload string shared across Web Console, Parent Mode, and Child Mode
     * for SHA-256 checksum and ADR-003 ECDSA P-256 (or legacy HMAC-SHA256) signature verification.
     */
    fun canonicalPayloadForSigning(): String {
        val sortedCats = listOf("EDUCATION", "ENTERTAINMENT", "GAMES", "SOCIAL")
            .joinToString(",") { "$it=${categoryLimits[it] ?: 0}" }
        val sortedRules = appRules.sortedBy { it.packageName }.joinToString(";") {
            "${it.packageName}:${it.blocked}:${it.dailyLimitMinutes ?: -1}:${it.category}"
        }
        val sortedBlocked = customBlockedDomains.map { it.lowercase().trim() }.sorted().joinToString(",")
        val sortedAllowed = customAllowedDomains.map { it.lowercase().trim() }.sorted().joinToString(",")
        val parts = mutableListOf(
            "v=$version",
            "fid=$familyId",
            "cid=$childId",
            "daily=$dailyTotalLimitMinutes",
            "lock=$instantLockActive",
            "bed=$bedtimeEnabled|$bedtimeWeekdayStart-$bedtimeWeekdayEnd|$bedtimeWeekendStart-$bedtimeWeekendEnd",
            "cats=$sortedCats",
            "rules=$sortedRules",
            "blk=$sortedBlocked",
            "allow=$sortedAllowed",
            "vpn=$vpnFilterEnabled"
        )
        if (scheduleWindows.isNotEmpty()) {
            val sortedWindows = scheduleWindows.sortedBy { it.id }.joinToString(";") { w ->
                "${w.id}:${w.enabled}:${w.days.sorted().joinToString(",")}:${w.startTime}-${w.endTime}:${w.mode}"
            }
            parts.add("sched=$sortedWindows")
        }
        return parts.joinToString("|")
    }

    fun checksumSha256(): String = OfflineCryptoHelper.sha256Hex(canonicalPayloadForSigning())

    /**
     * Signs this policy asymmetrically using the Guardian's non-exportable AndroidKeyStore ECDSA P-256 key.
     * Falls back to HMAC-SHA256 only if AndroidKeyStore is unavailable (e.g., headless JVM test).
     */
    fun signAsymmetric(fallbackHmacSecretHex: String = "", actor: String = publishedByActor): OfflinePolicySnapshot {
        val canonical = canonicalPayloadForSigning()
        val checksum = OfflineCryptoHelper.sha256Hex(canonical)
        val ecdsaSig = AsymmetricPolicySigner.signWithGuardianKeyStore(canonical)
        if (ecdsaSig.isNotBlank()) {
            return copy(
                policyChecksum = checksum,
                policySignature = ecdsaSig,
                policyAlgorithm = AsymmetricPolicySigner.ALGO_ECDSA_P256,
                publishedByActor = actor
            )
        }
        return signWith(fallbackHmacSecretHex, actor)
    }

    fun signWithPrivateKey(privateKey: java.security.PrivateKey, actor: String = publishedByActor): OfflinePolicySnapshot {
        val canonical = canonicalPayloadForSigning()
        val checksum = OfflineCryptoHelper.sha256Hex(canonical)
        val ecdsaSig = AsymmetricPolicySigner.signWithPrivateKey(privateKey, canonical)
        return copy(
            policyChecksum = checksum,
            policySignature = ecdsaSig,
            policyAlgorithm = AsymmetricPolicySigner.ALGO_ECDSA_P256,
            publishedByActor = actor
        )
    }

    fun signWith(hmacSecretHex: String, actor: String = publishedByActor): OfflinePolicySnapshot {
        val canonical = canonicalPayloadForSigning()
        val checksum = OfflineCryptoHelper.sha256Hex(canonical)
        val sig = if (hmacSecretHex.isNotBlank()) {
            OfflineCryptoHelper.signPayload(hmacSecretHex, canonical)
        } else {
            ""
        }
        return copy(
            policyChecksum = checksum,
            policySignature = sig,
            policyAlgorithm = AsymmetricPolicySigner.ALGO_HMAC_SHA256,
            publishedByActor = actor
        )
    }

    /**
     * ADR-003 unified signature & checksum verifier.
     */
    fun verifyIntegrity(
        guardianPublicKeySpkiB64: String,
        fallbackHmacSecretHex: String,
        allowLegacyHmacFallback: Boolean = true
    ): Boolean {
        val canonical = canonicalPayloadForSigning()
        if (policyChecksum.isNotBlank()) {
            val expectedChecksum = OfflineCryptoHelper.sha256Hex(canonical)
            if (!expectedChecksum.equals(policyChecksum, ignoreCase = true)) return false
        }
        return AsymmetricPolicySigner.verifyPolicySignature(
            canonicalPayload = canonical,
            signatureStr = policySignature,
            guardianPublicKeySpkiB64 = guardianPublicKeySpkiB64,
            fallbackHmacSecretHex = fallbackHmacSecretHex,
            allowLegacyHmacFallback = allowLegacyHmacFallback
        )
    }

    fun verifySignature(hmacSecretHex: String): Boolean {
        if (policySignature.isBlank() || hmacSecretHex.isBlank()) return true
        return OfflineCryptoHelper.verifySignature(hmacSecretHex, canonicalPayloadForSigning(), policySignature)
    }

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("version", version)
        put("familyId", familyId)
        put("childId", childId)
        put("dailyTotalLimitMinutes", dailyTotalLimitMinutes)
        put("instantLockActive", instantLockActive)
        if (instantLockReason != null) put("instantLockReason", instantLockReason)
        put("bedtimeEnabled", bedtimeEnabled)
        put("bedtimeWeekdayStart", bedtimeWeekdayStart)
        put("bedtimeWeekdayEnd", bedtimeWeekdayEnd)
        put("bedtimeWeekendStart", bedtimeWeekendStart)
        put("bedtimeWeekendEnd", bedtimeWeekendEnd)
        put("categoryLimits", JSONObject().apply {
            categoryLimits.forEach { (k, v) -> put(k, v) }
        })
        put("appRules", JSONArray().apply { appRules.forEach { put(it.toJson()) } })
        put("scheduleWindows", JSONArray().apply { scheduleWindows.forEach { put(it.toJson()) } })
        put("blockedCategories", JSONArray(blockedCategories))
        put("customBlockedDomains", JSONArray(customBlockedDomains))
        put("customAllowedDomains", JSONArray(customAllowedDomains))
        put("blockDirectIpAccess", blockDirectIpAccess)
        put("vpnFilterEnabled", vpnFilterEnabled)
        // Phase 4: Policies never serialize guardianPinHash to Child devices
        put("remoteRevoked", remoteRevoked)
        put("extraTimeGrants", JSONArray().apply { extraTimeGrants.forEach { put(it.toJson()) } })
        put("issuedAtMillis", issuedAtMillis)
        put("policyChecksum", policyChecksum)
        put("policySignature", policySignature)
        put("policyAlgorithm", policyAlgorithm)
        put("publishedByActor", publishedByActor)
    }

    fun toSignedQrString(hmacSecretHex: String): String {
        val signed = if (policySignature.isBlank()) signAsymmetric(hmacSecretHex) else this
        val payloadStr = signed.toJsonObject().toString()
        val sig = OfflineCryptoHelper.signPayload(hmacSecretHex, payloadStr)
        val wrapper = JSONObject().apply {
            put("payload", payloadStr)
            put("sig", sig)
        }
        return "FGP1:$wrapper"
    }

    companion object {
        fun defaultCategoryLimits(): Map<String, Int> = mapOf(
            "GAMES" to 45,
            "SOCIAL" to 30,
            "ENTERTAINMENT" to 45,
            "EDUCATION" to 120
        )

        fun defaultAppRules(): List<OfflineAppRule> = listOf(
            OfflineAppRule("com.google.android.youtube", "YouTube", "ENTERTAINMENT", 30, blocked = false),
            OfflineAppRule("com.android.chrome", "Chrome Browser", "GENERAL", 60, blocked = false),
            OfflineAppRule("com.instagram.android", "Instagram", "SOCIAL", 20, blocked = false),
            OfflineAppRule("com.roblox.client", "Roblox", "GAMES", 30, blocked = false),
            OfflineAppRule("com.zhiliaoapp.musically", "TikTok", "SOCIAL", null, blocked = true)
        )

        fun fromJsonObject(obj: JSONObject): OfflinePolicySnapshot {
            val rulesArr = obj.optJSONArray("appRules") ?: JSONArray()
            val rules = buildList {
                for (i in 0 until rulesArr.length()) {
                    add(OfflineAppRule.fromJson(rulesArr.getJSONObject(i)))
                }
            }
            val catsArr = obj.optJSONArray("blockedCategories") ?: JSONArray()
            val cats = buildList {
                for (i in 0 until catsArr.length()) add(catsArr.getString(i))
            }
            val blkArr = obj.optJSONArray("customBlockedDomains") ?: JSONArray()
            val blk = buildList {
                for (i in 0 until blkArr.length()) add(blkArr.getString(i))
            }
            val allowArr = obj.optJSONArray("customAllowedDomains") ?: JSONArray()
            val allow = buildList {
                for (i in 0 until allowArr.length()) add(allowArr.getString(i))
            }
            val grantsArr = obj.optJSONArray("extraTimeGrants") ?: JSONArray()
            val grants = buildList {
                for (i in 0 until grantsArr.length()) {
                    add(OfflineExtraTimeGrant.fromJson(grantsArr.getJSONObject(i)))
                }
            }
            val catLimitsObj = obj.optJSONObject("categoryLimits")
            val parsedCatLimits = if (catLimitsObj != null) {
                val map = defaultCategoryLimits().toMutableMap()
                val keys = catLimitsObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    map[k] = catLimitsObj.optInt(k, map[k] ?: 60)
                }
                map
            } else {
                defaultCategoryLimits()
            }
            val schedArr = obj.optJSONArray("scheduleWindows") ?: JSONArray()
            val schedWindows = buildList {
                for (i in 0 until schedArr.length()) {
                    schedArr.optJSONObject(i)?.let { add(OfflineScheduleWindow.fromJson(it)) }
                }
            }
            return OfflinePolicySnapshot(
                version = obj.optInt("version", 1),
                familyId = obj.optString("familyId", "offline-family"),
                childId = obj.optString("childId", "offline-child"),
                dailyTotalLimitMinutes = obj.optInt("dailyTotalLimitMinutes", 120),
                instantLockActive = obj.optBoolean("instantLockActive", false),
                instantLockReason = obj.optString("instantLockReason").takeIf { it.isNotBlank() && it != "null" },
                bedtimeEnabled = obj.optBoolean("bedtimeEnabled", false),
                bedtimeWeekdayStart = obj.optString("bedtimeWeekdayStart", "21:00"),
                bedtimeWeekdayEnd = obj.optString("bedtimeWeekdayEnd", "07:00"),
                bedtimeWeekendStart = obj.optString("bedtimeWeekendStart", "22:30"),
                bedtimeWeekendEnd = obj.optString("bedtimeWeekendEnd", "08:00"),
                categoryLimits = parsedCatLimits,
                appRules = rules.ifEmpty { defaultAppRules() },
                scheduleWindows = schedWindows,
                blockedCategories = cats,
                customBlockedDomains = blk,
                customAllowedDomains = allow,
                blockDirectIpAccess = obj.optBoolean("blockDirectIpAccess", true),
                vpnFilterEnabled = obj.optBoolean("vpnFilterEnabled", true),
                guardianPinHash = "",
                remoteRevoked = obj.optBoolean("remoteRevoked", false),
                extraTimeGrants = grants,
                issuedAtMillis = obj.optLong("issuedAtMillis", System.currentTimeMillis()),
                policyChecksum = obj.optString("policyChecksum", ""),
                policySignature = obj.optString("policySignature", ""),
                policyAlgorithm = obj.optString("policyAlgorithm", AsymmetricPolicySigner.ALGO_HMAC_SHA256),
                publishedByActor = obj.optString("publishedByActor", "SYSTEM")
            )
        }

        fun fromSignedQrString(raw: String, hmacSecretHex: String): OfflinePolicySnapshot? {
            return try {
                val clean = raw.trim().removePrefix("FGP1:")
                val wrapper = JSONObject(clean)
                val payloadStr = wrapper.getString("payload")
                val sig = wrapper.getString("sig")
                if (!OfflineCryptoHelper.verifySignature(hmacSecretHex, payloadStr, sig)) {
                    return null
                }
                fromJsonObject(JSONObject(payloadStr))
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class OfflineAppUsageStat(
    val packageName: String,
    val appName: String,
    val usedMinutesToday: Int,
    val category: String = "GENERAL"
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("packageName", packageName)
        put("appName", appName)
        put("usedMinutesToday", usedMinutesToday)
        put("category", category)
    }

    companion object {
        fun fromJson(obj: JSONObject): OfflineAppUsageStat = OfflineAppUsageStat(
            packageName = obj.getString("packageName"),
            appName = obj.optString("appName", obj.getString("packageName")),
            usedMinutesToday = obj.optInt("usedMinutesToday", 0),
            category = obj.optString("category", "GENERAL")
        )
    }
}

data class OfflineDnsEvent(
    val domain: String,
    val action: String,
    val reason: String,
    val category: String?,
    val timestampMillis: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("domain", domain)
        put("action", action)
        put("reason", reason)
        if (category != null) put("category", category)
        put("timestampMillis", timestampMillis)
    }

    companion object {
        fun fromJson(obj: JSONObject): OfflineDnsEvent = OfflineDnsEvent(
            domain = obj.getString("domain"),
            action = obj.getString("action"),
            reason = obj.getString("reason"),
            category = obj.optString("category").takeIf { it.isNotBlank() && it != "null" },
            timestampMillis = obj.getLong("timestampMillis")
        )
    }
}

data class OfflineExtraTimeRequest(
    val requestId: String,
    val packageName: String,
    val appName: String,
    val requestedMinutes: Int,
    val reason: String?,
    val status: String, // PENDING, APPROVED, REJECTED, EXPIRED
    val requestedAtMillis: Long,
    val expiresAtMillis: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("requestId", requestId)
        put("packageName", packageName)
        put("appName", appName)
        put("requestedMinutes", requestedMinutes)
        if (reason != null) put("reason", reason)
        put("status", status)
        put("requestedAtMillis", requestedAtMillis)
        put("expiresAtMillis", expiresAtMillis)
    }

    companion object {
        fun fromJson(obj: JSONObject): OfflineExtraTimeRequest = OfflineExtraTimeRequest(
            requestId = obj.getString("requestId"),
            packageName = obj.getString("packageName"),
            appName = obj.optString("appName", obj.getString("packageName")),
            requestedMinutes = obj.getInt("requestedMinutes"),
            reason = obj.optString("reason").takeIf { it.isNotBlank() && it != "null" },
            status = obj.optString("status", "PENDING"),
            requestedAtMillis = obj.getLong("requestedAtMillis"),
            expiresAtMillis = obj.getLong("expiresAtMillis")
        )
    }
}

data class OfflineChildTelemetry(
    val deviceId: String,
    val deviceName: String,
    val childName: String,
    val provisioningMode: String,
    val appliedPolicyVersion: Int,
    val usageAccessGranted: Boolean,
    val overlayGranted: Boolean,
    val vpnPrepared: Boolean,
    val vpnRunning: Boolean,
    val batteryUnoptimized: Boolean = false,
    val batteryPercent: Int,
    val todayTotalUsedMinutes: Int,
    val topAppsUsage: List<OfflineAppUsageStat>,
    val installedApps: List<OfflineInstalledApp> = emptyList(),
    val dnsQueriesIntercepted: Long,
    val dnsQueriesBlocked: Long,
    val dnsBlockedEvents: List<OfflineDnsEvent>,
    val pendingRequests: List<OfflineExtraTimeRequest>,
    val tamperAlerts: List<OfflineAuditEntry> = emptyList(),
    val timestampMillis: Long,
    val receivedPolicyVersion: Int = appliedPolicyVersion,
    val enforcedPolicyVersion: Int = appliedPolicyVersion,
    val charging: Boolean = false,
    val privateDnsActive: Boolean = false,
    val privateDnsServer: String = "",
    val eventId: String = "",
    val permissions: DevicePermissionMatrix = DevicePermissionMatrix.fromLegacyBooleans(
        usageAccessGranted = usageAccessGranted,
        overlayGranted = overlayGranted,
        vpnRunning = vpnRunning,
        batteryUnoptimized = batteryUnoptimized,
        provisioningMode = provisioningMode
    ),
    val connectivity: String = FamilyGovernanceConstants.CONN_HYBRID_ONLINE,
    val model: String = ""
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("deviceId", deviceId)
        put("deviceName", deviceName)
        put("childName", childName)
        put("provisioningMode", provisioningMode)
        put("appliedPolicyVersion", appliedPolicyVersion)
        put("receivedPolicyVersion", receivedPolicyVersion)
        put("enforcedPolicyVersion", enforcedPolicyVersion)
        put("usageAccessGranted", usageAccessGranted)
        put("overlayGranted", overlayGranted)
        put("vpnPrepared", vpnPrepared)
        put("vpnRunning", vpnRunning)
        put("batteryUnoptimized", batteryUnoptimized)
        put("batteryPercent", batteryPercent)
        put("charging", charging)
        put("privateDnsActive", privateDnsActive)
        put("privateDnsServer", privateDnsServer)
        put("todayTotalUsedMinutes", todayTotalUsedMinutes)
        put("topAppsUsage", JSONArray().apply { topAppsUsage.forEach { put(it.toJson()) } })
        put("installedApps", JSONArray().apply { installedApps.take(80).forEach { put(it.toJson()) } })
        put("dnsQueriesIntercepted", dnsQueriesIntercepted)
        put("dnsQueriesBlocked", dnsQueriesBlocked)
        put("dnsBlockedEvents", JSONArray().apply { dnsBlockedEvents.forEach { put(it.toJson()) } })
        put("pendingRequests", JSONArray().apply { pendingRequests.forEach { put(it.toJson()) } })
        put("tamperAlerts", JSONArray().apply { tamperAlerts.take(20).forEach { put(it.toJson()) } })
        put("timestampMillis", timestampMillis)
        put("eventId", eventId)
        put("permissions", permissions.toJson())
        put("connectivity", connectivity)
        put("model", model)
    }

    companion object {
        fun fromJsonObject(obj: JSONObject): OfflineChildTelemetry {
            val appsArr = obj.optJSONArray("topAppsUsage") ?: JSONArray()
            val apps = buildList {
                for (i in 0 until appsArr.length()) add(OfflineAppUsageStat.fromJson(appsArr.getJSONObject(i)))
            }
            val instArr = obj.optJSONArray("installedApps") ?: JSONArray()
            val inst = buildList {
                for (i in 0 until instArr.length()) add(OfflineInstalledApp.fromJson(instArr.getJSONObject(i)))
            }
            val dnsArr = obj.optJSONArray("dnsBlockedEvents") ?: JSONArray()
            val dns = buildList {
                for (i in 0 until dnsArr.length()) add(OfflineDnsEvent.fromJson(dnsArr.getJSONObject(i)))
            }
            val reqArr = obj.optJSONArray("pendingRequests") ?: JSONArray()
            val reqs = buildList {
                for (i in 0 until reqArr.length()) add(OfflineExtraTimeRequest.fromJson(reqArr.getJSONObject(i)))
            }
            val alertArr = obj.optJSONArray("tamperAlerts") ?: JSONArray()
            val alerts = buildList {
                for (i in 0 until alertArr.length()) add(OfflineAuditEntry.fromJson(alertArr.getJSONObject(i)))
            }
            val appliedVer = obj.optInt("appliedPolicyVersion", 0)
            val usageGranted = obj.optBoolean("usageAccessGranted", false)
            val overlayGranted = obj.optBoolean("overlayGranted", false)
            val vpnRunning = obj.optBoolean("vpnRunning", false)
            val batteryUnopt = obj.optBoolean("batteryUnoptimized", false)
            val provMode = obj.optString("provisioningMode", "STANDARD_COMPANION")
            val parsedPerms = obj.optJSONObject("permissions")?.let { DevicePermissionMatrix.fromJson(it) }
                ?: DevicePermissionMatrix.fromLegacyBooleans(
                    usageAccessGranted = usageGranted,
                    overlayGranted = overlayGranted,
                    vpnRunning = vpnRunning,
                    batteryUnoptimized = batteryUnopt,
                    provisioningMode = provMode
                )
            return OfflineChildTelemetry(
                deviceId = obj.getString("deviceId"),
                deviceName = obj.getString("deviceName"),
                childName = obj.getString("childName"),
                provisioningMode = provMode,
                appliedPolicyVersion = appliedVer,
                receivedPolicyVersion = obj.optInt("receivedPolicyVersion", appliedVer),
                enforcedPolicyVersion = obj.optInt("enforcedPolicyVersion", appliedVer),
                usageAccessGranted = usageGranted,
                overlayGranted = overlayGranted,
                vpnPrepared = obj.optBoolean("vpnPrepared", false),
                vpnRunning = vpnRunning,
                batteryUnoptimized = batteryUnopt,
                batteryPercent = obj.optInt("batteryPercent", 100),
                charging = obj.optBoolean("charging", false),
                privateDnsActive = obj.optBoolean("privateDnsActive", false),
                privateDnsServer = obj.optString("privateDnsServer", ""),
                todayTotalUsedMinutes = obj.optInt("todayTotalUsedMinutes", 0),
                topAppsUsage = apps,
                installedApps = inst,
                dnsQueriesIntercepted = obj.optLong("dnsQueriesIntercepted", 0L),
                dnsQueriesBlocked = obj.optLong("dnsQueriesBlocked", 0L),
                dnsBlockedEvents = dns,
                pendingRequests = reqs,
                tamperAlerts = alerts,
                timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis()),
                eventId = obj.optString("eventId", ""),
                permissions = parsedPerms,
                connectivity = obj.optString("connectivity", FamilyGovernanceConstants.CONN_HYBRID_ONLINE),
                model = obj.optString("model", "")
            )
        }
    }
}

object OfflineCryptoHelper {
    const val PEER_SYNC_PORT = 8765
    const val NSD_SERVICE_TYPE = "_familyguard._tcp."
    const val PBKDF2_ITERATIONS = 120_000
    private const val PBKDF2_KEY_BITS = 256

    fun generateSecretHex(numBytes: Int = 32): String {
        val bytes = ByteArray(numBytes)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun generateSixDigitCode(): String {
        val num = 100000 + SecureRandom().nextInt(900000)
        return num.toString()
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Legacy v2.1 proof-of-secret hash stored in /families/{fid}/pairingSessions/{sid}.claimCodeHash.
     */
    fun computePairingClaimHash(sessionId: String, sixDigitCode: String): String {
        return sha256Hex("FG21_PAIR:${sessionId.trim()}:${sixDigitCode.trim()}")
    }

    /**
     * Rev 1.2 v3.0 256-bit high-entropy proof-of-secret hash stored in claimCodeHash.
     * Child proves possession of the 256-bit pairing secret (never stored in Firestore) via SHA-256 claimProof.
     */
    fun computeV30PairingClaimHash(sessionId: String, secret256Hex: String): String {
        return sha256Hex("FG30_PAIR:${sessionId.trim()}:${secret256Hex.trim().lowercase()}")
    }

    /**
     * Deterministic idempotent document ID for telemetry snapshots (prevents retry duplicates).
     */
    fun deterministicTelemetryEventId(deviceId: String, dateKey: String, bucketIndex: Long): String {
        val cleanDev = deviceId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32)
        val cleanDate = dateKey.replace("-", "")
        return "tel_${cleanDev}_${cleanDate}_b$bucketIndex"
    }

    /**
     * Salted PBKDF2-HMAC-SHA256 Guardian PIN verifier interoperable with Web Crypto API.
     * Format: pbkdf2_sha256$<iterations>$<32-hex-salt>$<64-hex-derived-key>
     */
    fun hashGuardianPin(pin: String, iterations: Int = PBKDF2_ITERATIONS): String {
        val clean = pin.trim()
        if (clean.isBlank()) return ""
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val derived = derivePbkdf2(clean, salt, iterations)
        val saltHex = salt.joinToString("") { "%02x".format(it) }
        val hashHex = derived.joinToString("") { "%02x".format(it) }
        return "pbkdf2_sha256\$$iterations\$$saltHex\$$hashHex"
    }

    /**
     * Verifies a Guardian PIN against either a v2.1 PBKDF2 verifier or a legacy v2.0 SHA-256 hash.
     */
    fun verifyGuardianPin(pin: String, expectedVerifier: String): Boolean {
        if (expectedVerifier.isBlank()) return true
        val clean = pin.trim()
        if (expectedVerifier.startsWith("pbkdf2_sha256$")) {
            val parts = expectedVerifier.split('$')
            if (parts.size != 4) return false
            val iterations = parts[1].toIntOrNull() ?: return false
            if (iterations < 10_000 || iterations > 600_000) return false
            val salt = hexToBytes(parts[2]) ?: return false
            val expectedBytes = hexToBytes(parts[3]) ?: return false
            val computed = derivePbkdf2(clean, salt, iterations)
            return MessageDigest.isEqual(computed, expectedBytes)
        }
        // Backward-compatible verification for v2.0 64-hex SHA-256 PIN hashes
        val computedLegacy = sha256Hex("FG2_PIN:$clean")
        return MessageDigest.isEqual(
            computedLegacy.lowercase().toByteArray(Charsets.UTF_8),
            expectedVerifier.lowercase().toByteArray(Charsets.UTF_8)
        )
    }

    private fun derivePbkdf2(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, PBKDF2_KEY_BITS)
        val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return skf.generateSecret(spec).encoded
    }

    private fun hexToBytes(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        return try {
            ByteArray(hex.length / 2) { i ->
                hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun signPayload(secretHex: String, data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        val keySpec = SecretKeySpec(secretHex.toByteArray(Charsets.UTF_8), "HmacSHA256")
        mac.init(keySpec)
        val raw = mac.doFinal(data.toByteArray(Charsets.UTF_8))
        return raw.joinToString("") { "%02x".format(it) }
    }

    fun verifySignature(secretHex: String, data: String, expectedHex: String): Boolean {
        val computed = signPayload(secretHex, data)
        return MessageDigest.isEqual(
            computed.lowercase().toByteArray(Charsets.UTF_8),
            expectedHex.lowercase().toByteArray(Charsets.UTF_8)
        )
    }

    fun getLocalLanIpAddress(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement() ?: continue
                val up = try {
                    iface.isUp && !iface.isLoopback
                } catch (_: Throwable) {
                    false
                }
                if (!up) continue
                val addrs = try {
                    iface.inetAddresses
                } catch (_: Throwable) {
                    null
                } ?: continue
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress
                        if (!host.isNullOrBlank() && !host.startsWith("10.0.0.2")) {
                            return host
                        }
                    }
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }
}

object QrCodeGenerator {
    fun generateQrBitmap(content: String, sizePx: Int = 640): Bitmap? {
        return try {
            val hints = mapOf(EncodeHintType.MARGIN to 1)
            val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val width = bitMatrix.width
            val height = bitMatrix.height
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                val offset = y * width
                for (x in 0 until width) {
                    pixels[offset + x] = if (bitMatrix[x, y]) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, width, 0, 0, width, height)
            }
        } catch (_: Throwable) {
            null
        }
    }
}
