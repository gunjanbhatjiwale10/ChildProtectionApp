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
import javax.crypto.spec.SecretKeySpec

data class PairingInvitePayload(
    val version: Int = 1,
    val familyId: String,
    val familyName: String,
    val childId: String,
    val childName: String,
    val pairingCode: String,
    val hmacSecretHex: String,
    val parentHostHint: String?,
    val createdAtMillis: Long,
    val expiresAtMillis: Long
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
            put("iat", createdAtMillis)
            put("exp", expiresAtMillis)
        }
        return "FG1:${json}"
    }

    companion object {
        fun fromQrString(raw: String): PairingInvitePayload? {
            return try {
                val clean = raw.trim().removePrefix("FG1:")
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
                    createdAtMillis = obj.optLong("iat", System.currentTimeMillis()),
                    expiresAtMillis = obj.optLong("exp", System.currentTimeMillis() + 900_000L)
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

data class OfflineExtraTimeGrant(
    val grantId: String,
    val packageName: String?,
    val minutesGranted: Int,
    val grantedAtMillis: Long,
    val expiresAtMillis: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("grantId", grantId)
        if (packageName != null) put("packageName", packageName)
        put("minutesGranted", minutesGranted)
        put("grantedAtMillis", grantedAtMillis)
        put("expiresAtMillis", expiresAtMillis)
    }

    companion object {
        fun fromJson(obj: JSONObject): OfflineExtraTimeGrant = OfflineExtraTimeGrant(
            grantId = obj.getString("grantId"),
            packageName = obj.optString("packageName").takeIf { it.isNotBlank() && it != "null" },
            minutesGranted = obj.getInt("minutesGranted"),
            grantedAtMillis = obj.getLong("grantedAtMillis"),
            expiresAtMillis = obj.getLong("expiresAtMillis")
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
    val appRules: List<OfflineAppRule> = defaultAppRules(),
    val blockedCategories: List<String> = listOf("ADULT", "GAMBLING", "MALWARE_PHISHING", "WEAPONS"),
    val customBlockedDomains: List<String> = listOf("tiktok.com", "omegle.com"),
    val customAllowedDomains: List<String> = listOf("wikipedia.org", "khanacademy.org", "duolingo.com"),
    val blockDirectIpAccess: Boolean = true,
    val vpnFilterEnabled: Boolean = true,
    val extraTimeGrants: List<OfflineExtraTimeGrant> = emptyList(),
    val issuedAtMillis: Long = System.currentTimeMillis()
) {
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
        put("appRules", JSONArray().apply { appRules.forEach { put(it.toJson()) } })
        put("blockedCategories", JSONArray(blockedCategories))
        put("customBlockedDomains", JSONArray(customBlockedDomains))
        put("customAllowedDomains", JSONArray(customAllowedDomains))
        put("blockDirectIpAccess", blockDirectIpAccess)
        put("vpnFilterEnabled", vpnFilterEnabled)
        put("extraTimeGrants", JSONArray().apply { extraTimeGrants.forEach { put(it.toJson()) } })
        put("issuedAtMillis", issuedAtMillis)
    }

    fun checksumSha256(): String = OfflineCryptoHelper.sha256Hex(toJsonObject().toString())

    fun toSignedQrString(hmacSecretHex: String): String {
        val payloadStr = toJsonObject().toString()
        val sig = OfflineCryptoHelper.signPayload(hmacSecretHex, payloadStr)
        val wrapper = JSONObject().apply {
            put("payload", payloadStr)
            put("sig", sig)
        }
        return "FGP1:$wrapper"
    }

    companion object {
        fun defaultAppRules(): List<OfflineAppRule> = listOf(
            OfflineAppRule("com.google.android.youtube", "YouTube", "ENTERTAINMENT", 30, blocked = false),
            OfflineAppRule("com.android.chrome", "Chrome Browser", "BROWSER", 60, blocked = false),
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
                appRules = rules.ifEmpty { defaultAppRules() },
                blockedCategories = cats,
                customBlockedDomains = blk,
                customAllowedDomains = allow,
                blockDirectIpAccess = obj.optBoolean("blockDirectIpAccess", true),
                vpnFilterEnabled = obj.optBoolean("vpnFilterEnabled", true),
                extraTimeGrants = grants,
                issuedAtMillis = obj.optLong("issuedAtMillis", System.currentTimeMillis())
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
    val usedMinutesToday: Int
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("packageName", packageName)
        put("appName", appName)
        put("usedMinutesToday", usedMinutesToday)
    }

    companion object {
        fun fromJson(obj: JSONObject): OfflineAppUsageStat = OfflineAppUsageStat(
            packageName = obj.getString("packageName"),
            appName = obj.optString("appName", obj.getString("packageName")),
            usedMinutesToday = obj.optInt("usedMinutesToday", 0)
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
    val batteryPercent: Int,
    val todayTotalUsedMinutes: Int,
    val topAppsUsage: List<OfflineAppUsageStat>,
    val dnsQueriesIntercepted: Long,
    val dnsQueriesBlocked: Long,
    val dnsBlockedEvents: List<OfflineDnsEvent>,
    val pendingRequests: List<OfflineExtraTimeRequest>,
    val timestampMillis: Long
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("deviceId", deviceId)
        put("deviceName", deviceName)
        put("childName", childName)
        put("provisioningMode", provisioningMode)
        put("appliedPolicyVersion", appliedPolicyVersion)
        put("usageAccessGranted", usageAccessGranted)
        put("overlayGranted", overlayGranted)
        put("vpnPrepared", vpnPrepared)
        put("vpnRunning", vpnRunning)
        put("batteryPercent", batteryPercent)
        put("todayTotalUsedMinutes", todayTotalUsedMinutes)
        put("topAppsUsage", JSONArray().apply { topAppsUsage.forEach { put(it.toJson()) } })
        put("dnsQueriesIntercepted", dnsQueriesIntercepted)
        put("dnsQueriesBlocked", dnsQueriesBlocked)
        put("dnsBlockedEvents", JSONArray().apply { dnsBlockedEvents.forEach { put(it.toJson()) } })
        put("pendingRequests", JSONArray().apply { pendingRequests.forEach { put(it.toJson()) } })
        put("timestampMillis", timestampMillis)
    }

    companion object {
        fun fromJsonObject(obj: JSONObject): OfflineChildTelemetry {
            val appsArr = obj.optJSONArray("topAppsUsage") ?: JSONArray()
            val apps = buildList {
                for (i in 0 until appsArr.length()) add(OfflineAppUsageStat.fromJson(appsArr.getJSONObject(i)))
            }
            val dnsArr = obj.optJSONArray("dnsBlockedEvents") ?: JSONArray()
            val dns = buildList {
                for (i in 0 until dnsArr.length()) add(OfflineDnsEvent.fromJson(dnsArr.getJSONObject(i)))
            }
            val reqArr = obj.optJSONArray("pendingRequests") ?: JSONArray()
            val reqs = buildList {
                for (i in 0 until reqArr.length()) add(OfflineExtraTimeRequest.fromJson(reqArr.getJSONObject(i)))
            }
            return OfflineChildTelemetry(
                deviceId = obj.getString("deviceId"),
                deviceName = obj.getString("deviceName"),
                childName = obj.getString("childName"),
                provisioningMode = obj.optString("provisioningMode", "STANDARD_COMPANION"),
                appliedPolicyVersion = obj.optInt("appliedPolicyVersion", 0),
                usageAccessGranted = obj.optBoolean("usageAccessGranted", false),
                overlayGranted = obj.optBoolean("overlayGranted", false),
                vpnPrepared = obj.optBoolean("vpnPrepared", false),
                vpnRunning = obj.optBoolean("vpnRunning", false),
                batteryPercent = obj.optInt("batteryPercent", 100),
                todayTotalUsedMinutes = obj.optInt("todayTotalUsedMinutes", 0),
                topAppsUsage = apps,
                dnsQueriesIntercepted = obj.optLong("dnsQueriesIntercepted", 0L),
                dnsQueriesBlocked = obj.optLong("dnsQueriesBlocked", 0L),
                dnsBlockedEvents = dns,
                pendingRequests = reqs,
                timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis())
            )
        }
    }
}

object OfflineCryptoHelper {
    const val PEER_SYNC_PORT = 8765
    const val NSD_SERVICE_TYPE = "_familyguard._tcp."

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
