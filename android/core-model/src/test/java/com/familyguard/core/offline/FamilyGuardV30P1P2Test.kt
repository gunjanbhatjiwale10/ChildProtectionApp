/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 — Unit tests for P1 & P2 capabilities (FR-022, FR-033, FR-034, FR-036).
 */
package com.familyguard.core.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyGuardV30P1P2Test {

    @Test
    fun `FR-022 schedule window evaluates daytime, overnight, and overlap conflicts deterministically`() {
        val school = OfflineScheduleWindow.presetSchoolHours() // Mon-Fri 08:00-15:00
        assertTrue(school.isActiveAt(isoDayOfWeek = 1, currentMinutesOfDay = 9 * 60))
        assertFalse(school.isActiveAt(isoDayOfWeek = 6, currentMinutesOfDay = 9 * 60)) // Saturday
        assertFalse(school.isActiveAt(isoDayOfWeek = 1, currentMinutesOfDay = 15 * 60)) // exclusive end

        val overnight = OfflineScheduleWindow(
            id = "sched-night",
            label = "Late Study Lock",
            days = listOf(5), // Friday night -> Saturday early morning
            startTime = "22:00",
            endTime = "06:00",
            mode = OfflineScheduleWindow.MODE_BLOCK_ALL,
            enabled = true
        )
        assertTrue(overnight.isActiveAt(isoDayOfWeek = 5, currentMinutesOfDay = 23 * 60))
        assertTrue(overnight.isActiveAt(isoDayOfWeek = 6, currentMinutesOfDay = 2 * 60))
        assertFalse(overnight.isActiveAt(isoDayOfWeek = 6, currentMinutesOfDay = 7 * 60))

        val overlapping = OfflineScheduleWindow(
            id = "sched-overlap",
            label = "Midday Test",
            days = listOf(3),
            startTime = "12:00",
            endTime = "16:00",
            mode = OfflineScheduleWindow.MODE_BLOCK_ALL,
            enabled = true
        )
        val warnings = ScheduleConflictEvaluator.findOverlaps(listOf(school, overlapping))
        assertEquals(1, warnings.size)
        assertTrue(warnings.first().contains("School Hours"))
    }

    @Test
    fun `FR-022 scheduleWindows round-trip through OfflinePolicySnapshot JSON and canonical payload`() {
        val base = OfflinePolicySnapshot(version = 4, familyId = "fam1", childId = "child1")
        val withSched = base.copy(scheduleWindows = listOf(OfflineScheduleWindow.presetSchoolHours()))
        assertFalse(base.canonicalPayloadForSigning().contains("|sched="))
        assertTrue(withSched.canonicalPayloadForSigning().contains("|sched=sched-school-hours:true:1,2,3,4,5:08:00-15:00:ALLOW_EDUCATION_ONLY"))

        val parsed = OfflinePolicySnapshot.fromJsonObject(withSched.toJsonObject())
        assertEquals(1, parsed.scheduleWindows.size)
        assertEquals("School Hours", parsed.scheduleWindows.first().label)
        assertEquals(withSched.checksumSha256(), parsed.checksumSha256())
    }

    @Test
    fun `FR-033 domain rule import normalizes, deduplicates, exports, and blocks mandatory safety overrides`() {
        val csvInput = """
            domain,action
            https://www.TikTok.com/video/123,BLOCK
            tiktok.com,BLOCK
            khanacademy.org,ALLOW
            pornhub.com,ALLOW
            not a domain!!,BLOCK
        """.trimIndent()

        val result = DomainRuleImportExportHelper.parseImport(
            rawText = csvInput,
            existingBlocked = listOf("omegle.com"),
            existingAllowed = listOf("wikipedia.org")
        )
        assertTrue(result.blockedDomains.contains("tiktok.com"))
        assertTrue(result.blockedDomains.contains("omegle.com"))
        assertTrue(result.allowedDomains.contains("khanacademy.org"))
        assertFalse(result.allowedDomains.contains("pornhub.com"))
        assertEquals(listOf("pornhub.com"), result.safetyBlockedOverrides)
        assertEquals(1, result.duplicatesSkipped)
        assertEquals(1, result.invalidEntries.size)

        val exportedJson = DomainRuleImportExportHelper.exportJson(result.blockedDomains, result.allowedDomains)
        val reimported = DomainRuleImportExportHelper.parseImport(exportedJson)
        assertEquals(result.blockedDomains, reimported.blockedDomains)
        assertEquals(result.allowedDomains, reimported.allowedDomains)
    }

    @Test
    fun `FR-034 guardian notification preferences enforce quiet hours with critical safety override`() {
        val prefs = GuardianNotificationPrefs(
            tamperAlerts = true,
            extraTimeRequests = true,
            heartbeatAlerts = false,
            quietHoursEnabled = true,
            quietStart = "22:00",
            quietEnd = "07:00",
            criticalOverride = true
        )
        // Inside quiet hours (23:30)
        assertFalse(prefs.shouldDeliverAlert("EXTRA_TIME", isCritical = false, currentMinutesOfDay = 23 * 60 + 30))
        assertTrue(prefs.shouldDeliverAlert("TAMPER", isCritical = true, currentMinutesOfDay = 23 * 60 + 30))
        // Disabled category stays silent even outside quiet hours
        assertFalse(prefs.shouldDeliverAlert("HEARTBEAT", isCritical = false, currentMinutesOfDay = 12 * 60))
        // Normal alert delivered outside quiet hours
        assertTrue(prefs.shouldDeliverAlert("EXTRA_TIME", isCritical = false, currentMinutesOfDay = 14 * 60))
    }

    @Test
    fun `FR-036 usage summary aggregator computes daily utilization and category breakdown`() {
        val policy = OfflinePolicySnapshot(
            dailyTotalLimitMinutes = 120,
            categoryLimits = mapOf("GAMES" to 45, "SOCIAL" to 30, "ENTERTAINMENT" to 45, "EDUCATION" to 120)
        )
        val telemetry = OfflineChildTelemetry(
            deviceId = "dev1",
            deviceName = "Pixel Kid",
            childName = "Aarav",
            provisioningMode = "STANDARD_COMPANION",
            appliedPolicyVersion = 3,
            usageAccessGranted = true,
            overlayGranted = true,
            vpnPrepared = true,
            vpnRunning = true,
            batteryPercent = 84,
            todayTotalUsedMinutes = 60,
            topAppsUsage = listOf(
                OfflineAppUsageStat("com.roblox.client", "Roblox", 30, "GAMES"),
                OfflineAppUsageStat("com.duolingo", "Duolingo", 20, "EDUCATION"),
                OfflineAppUsageStat("com.instagram.android", "Instagram", 10, "SOCIAL")
            ),
            dnsQueriesIntercepted = 120L,
            dnsQueriesBlocked = 14L,
            dnsBlockedEvents = emptyList(),
            pendingRequests = emptyList(),
            timestampMillis = 1_700_000_000_000L
        )
        val report = UsageSummaryAggregator.summarize(telemetry, policy)
        assertEquals(60, report.totalUsedMinutes)
        assertEquals(50, report.utilizationPercent)
        assertEquals(14L, report.dnsBlockedCount)
        assertEquals(30, report.categoryBreakdown.first { it.category == "GAMES" }.usedMinutes)
        assertEquals(66, report.categoryBreakdown.first { it.category == "GAMES" }.percentOfLimit)
    }
}
