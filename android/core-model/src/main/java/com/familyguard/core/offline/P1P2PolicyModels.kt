/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 — P1 & P2 Policy, Schedule, Domain Import/Export,
 * Guardian Notification Preferences, and Usage Summary models.
 */
package com.familyguard.core.offline

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * FR-022: Recurring Focus / School / Homework time window enforced on Child devices.
 * Days follow ISO-8601 convention: 1 = Monday .. 7 = Sunday.
 */
data class OfflineScheduleWindow(
    val id: String,
    val label: String,
    val days: List<Int> = listOf(1, 2, 3, 4, 5),
    val startTime: String = "08:00",
    val endTime: String = "15:00",
    val mode: String = MODE_BLOCK_GAMES_SOCIAL, // BLOCK_ALL | BLOCK_GAMES_SOCIAL | ALLOW_EDUCATION_ONLY
    val enabled: Boolean = true
) {
    fun isActiveAt(isoDayOfWeek: Int, currentMinutesOfDay: Int): Boolean {
        if (!enabled || days.isEmpty()) return false
        val startMin = parseMinutes(startTime) ?: return false
        val endMin = parseMinutes(endTime) ?: return false
        if (startMin == endMin) return false
        return if (startMin < endMin) {
            isoDayOfWeek in days && currentMinutesOfDay in startMin until endMin
        } else {
            // Overnight window crossing midnight (e.g. 22:00 - 06:00)
            val prevDay = if (isoDayOfWeek == 1) 7 else isoDayOfWeek - 1
            (isoDayOfWeek in days && currentMinutesOfDay >= startMin) ||
                (prevDay in days && currentMinutesOfDay < endMin)
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("label", label)
        put("days", JSONArray(days.distinct().sorted()))
        put("startTime", startTime)
        put("endTime", endTime)
        put("mode", mode)
        put("enabled", enabled)
    }

    companion object {
        const val MODE_BLOCK_ALL = "BLOCK_ALL"
        const val MODE_BLOCK_GAMES_SOCIAL = "BLOCK_GAMES_SOCIAL"
        const val MODE_ALLOW_EDUCATION_ONLY = "ALLOW_EDUCATION_ONLY"

        val VALID_MODES = setOf(MODE_BLOCK_ALL, MODE_BLOCK_GAMES_SOCIAL, MODE_ALLOW_EDUCATION_ONLY)

        fun parseMinutes(hhmm: String): Int? {
            val parts = hhmm.trim().split(":")
            if (parts.size != 2) return null
            val h = parts[0].toIntOrNull() ?: return null
            val m = parts[1].toIntOrNull() ?: return null
            if (h !in 0..23 || m !in 0..59) return null
            return h * 60 + m
        }

        fun fromJson(obj: JSONObject): OfflineScheduleWindow {
            val daysArr = obj.optJSONArray("days")
            val parsedDays = buildList {
                if (daysArr != null) {
                    for (i in 0 until daysArr.length()) {
                        val d = daysArr.optInt(i, -1)
                        if (d in 1..7) add(d)
                    }
                }
            }.ifEmpty { listOf(1, 2, 3, 4, 5) }
            val rawMode = obj.optString("mode", MODE_BLOCK_GAMES_SOCIAL)
            return OfflineScheduleWindow(
                id = obj.optString("id", "sched-${System.currentTimeMillis()}"),
                label = obj.optString("label", "Focus Window").take(48),
                days = parsedDays.distinct().sorted(),
                startTime = obj.optString("startTime", "08:00"),
                endTime = obj.optString("endTime", "15:00"),
                mode = if (rawMode in VALID_MODES) rawMode else MODE_BLOCK_GAMES_SOCIAL,
                enabled = obj.optBoolean("enabled", true)
            )
        }

        fun presetSchoolHours(): OfflineScheduleWindow = OfflineScheduleWindow(
            id = "sched-school-hours",
            label = "School Hours",
            days = listOf(1, 2, 3, 4, 5),
            startTime = "08:00",
            endTime = "15:00",
            mode = MODE_ALLOW_EDUCATION_ONLY,
            enabled = true
        )

        fun presetHomeworkFocus(): OfflineScheduleWindow = OfflineScheduleWindow(
            id = "sched-homework-focus",
            label = "Homework Focus",
            days = listOf(1, 2, 3, 4, 5),
            startTime = "16:30",
            endTime = "18:30",
            mode = MODE_BLOCK_GAMES_SOCIAL,
            enabled = true
        )

        fun presetFamilyDinner(): OfflineScheduleWindow = OfflineScheduleWindow(
            id = "sched-family-dinner",
            label = "Family Dinner",
            days = listOf(1, 2, 3, 4, 5, 6, 7),
            startTime = "19:30",
            endTime = "20:30",
            mode = MODE_BLOCK_ALL,
            enabled = true
        )
    }
}

/**
 * Detects overlapping enabled schedule windows on shared days (FR-022 conflict preview).
 */
object ScheduleConflictEvaluator {
    fun findOverlaps(windows: List<OfflineScheduleWindow>): List<String> {
        val enabled = windows.filter { it.enabled }
        val warnings = mutableListOf<String>()
        for (i in enabled.indices) {
            for (j in i + 1 until enabled.size) {
                val a = enabled[i]
                val b = enabled[j]
                val sharedDays = a.days.intersect(b.days.toSet())
                if (sharedDays.isEmpty()) continue
                if (rangesOverlap(a.startTime, a.endTime, b.startTime, b.endTime)) {
                    warnings.add(
                        "Overlap: '${a.label}' (${a.startTime}–${a.endTime}) and '${b.label}' (${b.startTime}–${b.endTime}) — stricter rule wins."
                    )
                }
            }
        }
        return warnings
    }

    private fun rangesOverlap(s1: String, e1: String, s2: String, e2: String): Boolean {
        val aStart = OfflineScheduleWindow.parseMinutes(s1) ?: return false
        val aEnd = OfflineScheduleWindow.parseMinutes(e1) ?: return false
        val bStart = OfflineScheduleWindow.parseMinutes(s2) ?: return false
        val bEnd = OfflineScheduleWindow.parseMinutes(e2) ?: return false
        val segA = toSegments(aStart, aEnd)
        val segB = toSegments(bStart, bEnd)
        return segA.any { (as1, ae1) ->
            segB.any { (bs1, be1) -> as1 < be1 && bs1 < ae1 }
        }
    }

    private fun toSegments(start: Int, end: Int): List<Pair<Int, Int>> = when {
        start == end -> emptyList()
        start < end -> listOf(start to end)
        else -> listOf(start to 1440, 0 to end)
    }
}

/**
 * FR-034: Guardian Notification Preferences & Quiet Hours with Critical Safety Override.
 */
data class GuardianNotificationPrefs(
    val tamperAlerts: Boolean = true,
    val extraTimeRequests: Boolean = true,
    val heartbeatAlerts: Boolean = true,
    val quietHoursEnabled: Boolean = false,
    val quietStart: String = "22:00",
    val quietEnd: String = "07:00",
    val criticalOverride: Boolean = true
) {
    fun isInQuietHours(currentMinutesOfDay: Int): Boolean {
        if (!quietHoursEnabled) return false
        val start = OfflineScheduleWindow.parseMinutes(quietStart) ?: return false
        val end = OfflineScheduleWindow.parseMinutes(quietEnd) ?: return false
        if (start == end) return false
        return if (start < end) {
            currentMinutesOfDay in start until end
        } else {
            currentMinutesOfDay >= start || currentMinutesOfDay < end
        }
    }

    fun shouldDeliverAlert(
        category: String, // TAMPER | EXTRA_TIME | HEARTBEAT
        isCritical: Boolean,
        currentMinutesOfDay: Int
    ): Boolean {
        val categoryEnabled = when (category.uppercase(Locale.US)) {
            "TAMPER" -> tamperAlerts
            "EXTRA_TIME" -> extraTimeRequests
            "HEARTBEAT" -> heartbeatAlerts
            else -> true
        }
        if (!categoryEnabled) return false
        if (!isInQuietHours(currentMinutesOfDay)) return true
        return isCritical && criticalOverride
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("tamperAlerts", tamperAlerts)
        put("extraTimeRequests", extraTimeRequests)
        put("heartbeatAlerts", heartbeatAlerts)
        put("quietHoursEnabled", quietHoursEnabled)
        put("quietStart", quietStart)
        put("quietEnd", quietEnd)
        put("criticalOverride", criticalOverride)
    }

    companion object {
        fun fromJson(obj: JSONObject?): GuardianNotificationPrefs {
            if (obj == null) return GuardianNotificationPrefs()
            return GuardianNotificationPrefs(
                tamperAlerts = obj.optBoolean("tamperAlerts", true),
                extraTimeRequests = obj.optBoolean("extraTimeRequests", true),
                heartbeatAlerts = obj.optBoolean("heartbeatAlerts", true),
                quietHoursEnabled = obj.optBoolean("quietHoursEnabled", false),
                quietStart = obj.optString("quietStart", "22:00"),
                quietEnd = obj.optString("quietEnd", "07:00"),
                criticalOverride = obj.optBoolean("criticalOverride", true)
            )
        }
    }
}

/**
 * FR-033: Domain Rule Import / Export (CSV / JSON) with normalization, deduplication,
 * syntax validation, and mandatory safety category override protection.
 */
data class DomainRuleImportResult(
    val blockedDomains: List<String>,
    val allowedDomains: List<String>,
    val invalidEntries: List<String>,
    val safetyBlockedOverrides: List<String>,
    val duplicatesSkipped: Int
)

object DomainRuleImportExportHelper {
    private val DOMAIN_REGEX = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$")

    private val MANDATORY_SAFETY_KEYWORDS = listOf(
        "porn", "xxx", "xvideos", "pornhub", "xnxx", "redtube", "onlyfans",
        "bet365", "draftkings", "casino", "pokerstars", "gambling",
        "phishing", "malware", "ransomware", "darkweb"
    )

    fun normalizeDomain(raw: String): String {
        var d = raw.trim().lowercase(Locale.US)
        d = d.removePrefix("https://").removePrefix("http://")
        d = d.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
        d = d.removePrefix("*.").removePrefix("www.")
        d = d.trimEnd('.')
        return d
    }

    fun isValidDomain(domain: String): Boolean =
        domain.length in 3..120 && DOMAIN_REGEX.matches(domain)

    fun isMandatorySafetyRestricted(domain: String): Boolean {
        val clean = normalizeDomain(domain)
        return MANDATORY_SAFETY_KEYWORDS.any { kw -> clean.contains(kw) }
    }

    fun parseImport(
        rawText: String,
        existingBlocked: List<String> = emptyList(),
        existingAllowed: List<String> = emptyList()
    ): DomainRuleImportResult {
        val trimmed = rawText.trim()
        val parsedBlocked = mutableListOf<String>()
        val parsedAllowed = mutableListOf<String>()
        val invalid = mutableListOf<String>()
        val safetyRejected = mutableListOf<String>()
        var duplicates = 0

        val blockedSet = existingBlocked.map(::normalizeDomain).filter(::isValidDomain).toMutableSet()
        val allowedSet = existingAllowed.map(::normalizeDomain).filter(::isValidDomain).toMutableSet()

        fun addCandidate(rawDomain: String, action: String) {
            val normalized = normalizeDomain(rawDomain)
            if (normalized.isBlank()) return
            if (!isValidDomain(normalized)) {
                invalid.add(rawDomain.trim())
                return
            }
            if (action.equals("ALLOW", ignoreCase = true) || action.equals("ALLOWED", ignoreCase = true)) {
                if (isMandatorySafetyRestricted(normalized)) {
                    safetyRejected.add(normalized)
                    return
                }
                if (normalized in allowedSet) {
                    duplicates++
                    return
                }
                blockedSet.remove(normalized)
                allowedSet.add(normalized)
                parsedAllowed.add(normalized)
            } else {
                if (normalized in blockedSet) {
                    duplicates++
                    return
                }
                allowedSet.remove(normalized)
                blockedSet.add(normalized)
                parsedBlocked.add(normalized)
            }
        }

        if (trimmed.startsWith("{")) {
            try {
                val obj = JSONObject(trimmed)
                val blkArr = obj.optJSONArray("blockedDomains") ?: obj.optJSONArray("blocked")
                if (blkArr != null) {
                    for (i in 0 until blkArr.length()) addCandidate(blkArr.optString(i, ""), "BLOCK")
                }
                val allowArr = obj.optJSONArray("allowedDomains") ?: obj.optJSONArray("allowed")
                if (allowArr != null) {
                    for (i in 0 until allowArr.length()) addCandidate(allowArr.optString(i, ""), "ALLOW")
                }
            } catch (_: Throwable) {
                invalid.add("Malformed JSON payload")
            }
        } else {
            trimmed.lineSequence().forEach { line ->
                val cleanLine = line.trim()
                if (cleanLine.isBlank() || cleanLine.startsWith("#")) return@forEach
                val cols = cleanLine.split(',', ';', '\t').map { it.trim().trim('"') }
                if (cols.isEmpty()) return@forEach
                val firstLower = cols[0].lowercase(Locale.US)
                if (firstLower == "domain" || firstLower == "hostname") return@forEach
                val action = cols.getOrNull(1)?.uppercase(Locale.US) ?: "BLOCK"
                addCandidate(cols[0], if (action == "ALLOW" || action == "ALLOWED") "ALLOW" else "BLOCK")
            }
        }

        return DomainRuleImportResult(
            blockedDomains = blockedSet.sorted().take(50),
            allowedDomains = allowedSet.sorted().take(50),
            invalidEntries = invalid.distinct(),
            safetyBlockedOverrides = safetyRejected.distinct(),
            duplicatesSkipped = duplicates
        )
    }

    fun exportCsv(blockedDomains: List<String>, allowedDomains: List<String>): String {
        val sb = StringBuilder("domain,action\n")
        blockedDomains.map(::normalizeDomain).distinct().sorted().forEach { d ->
            if (d.isNotBlank()) sb.append("$d,BLOCK\n")
        }
        allowedDomains.map(::normalizeDomain).distinct().sorted().forEach { d ->
            if (d.isNotBlank()) sb.append("$d,ALLOW\n")
        }
        return sb.toString()
    }

    fun exportJson(blockedDomains: List<String>, allowedDomains: List<String>): String {
        return JSONObject().apply {
            put("schema", "familyguard-domain-rules-v3.0")
            put("blockedDomains", JSONArray(blockedDomains.map(::normalizeDomain).distinct().sorted()))
            put("allowedDomains", JSONArray(allowedDomains.map(::normalizeDomain).distinct().sorted()))
        }.toString(2)
    }
}

/**
 * FR-036: Daily & Category Usage Summary computed from real Child telemetry.
 */
data class CategoryUsageSummary(
    val category: String,
    val usedMinutes: Int,
    val limitMinutes: Int,
    val percentOfLimit: Int
)

data class ChildUsageSummaryReport(
    val totalUsedMinutes: Int,
    val dailyLimitMinutes: Int,
    val utilizationPercent: Int,
    val dnsBlockedCount: Long,
    val categoryBreakdown: List<CategoryUsageSummary>,
    val topApps: List<OfflineAppUsageStat>
)

object UsageSummaryAggregator {
    fun summarize(
        telemetry: OfflineChildTelemetry?,
        policy: OfflinePolicySnapshot
    ): ChildUsageSummaryReport {
        val usedTotal = telemetry?.todayTotalUsedMinutes ?: 0
        val limit = policy.dailyTotalLimitMinutes.coerceAtLeast(1)
        val utilPct = ((usedTotal * 100) / limit).coerceIn(0, 999)
        val apps = telemetry?.topAppsUsage?.sortedByDescending { it.usedMinutesToday } ?: emptyList()

        val perCategory = mutableMapOf(
            "GAMES" to 0,
            "SOCIAL" to 0,
            "ENTERTAINMENT" to 0,
            "EDUCATION" to 0,
            "GENERAL" to 0
        )
        apps.forEach { app ->
            val cat = app.category.uppercase(Locale.US)
            perCategory[cat] = (perCategory[cat] ?: 0) + app.usedMinutesToday
        }

        val breakdown = listOf("GAMES", "SOCIAL", "ENTERTAINMENT", "EDUCATION", "GENERAL").map { cat ->
            val used = perCategory[cat] ?: 0
            val catLimit = policy.categoryLimits[cat] ?: policy.dailyTotalLimitMinutes
            val pct = if (catLimit > 0) ((used * 100) / catLimit).coerceIn(0, 999) else 0
            CategoryUsageSummary(
                category = cat,
                usedMinutes = used,
                limitMinutes = catLimit,
                percentOfLimit = pct
            )
        }

        return ChildUsageSummaryReport(
            totalUsedMinutes = usedTotal,
            dailyLimitMinutes = policy.dailyTotalLimitMinutes,
            utilizationPercent = utilPct,
            dnsBlockedCount = telemetry?.dnsQueriesBlocked ?: 0L,
            categoryBreakdown = breakdown,
            topApps = apps.take(8)
        )
    }
}
