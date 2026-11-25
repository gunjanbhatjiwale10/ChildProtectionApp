package com.familyguard.app.child.filtering

import android.util.Log

/**
 * WebFilterEngine
 * 
 * Authoritative local domain evaluation engine running on child companion device.
 * Operates at the DNS hostname resolution boundary.
 * 
 * CORE ARCHITECTURAL DIRECTIVE:
 * - ZERO HTTPS DECRYPTION: This engine does not inspect, terminate, or decrypt TLS/HTTPS traffic.
 * - Modern Android security features (Certificate Transparency, Network Security Config,
 *   Certificate Pinning) make MitM decryption fragile and user-privacy invasive.
 * - Enforcement occurs strictly at the domain/DNS query boundary (UDP 53 or DoT).
 */
class WebFilterEngine(
    private val childId: String,
    private val isDeviceOwner: Boolean = false
) {
    companion object {
        private const val TAG = "WebFilterEngine"

        // Mandatory child protection categories (CANNOT be overridden by parent allowlist)
        val MANDATORY_SAFETY_CATEGORIES = setOf("ADULT", "GAMBLING", "MALWARE_PHISHING", "WEAPONS")

        // Curated local domain database for deterministic offline enforcement
        val LOCAL_DOMAIN_CATEGORIES = mapOf(
            "ADULT" to listOf(
                "pornhub.com", "xvideos.com", "onlyfans.com", "chaturbate.com", 
                "adult-site.com", "stripchat.com", "redtube.com"
            ),
            "GAMBLING" to listOf(
                "bet365.com", "stake.com", "draftkings.com", "betting123.com", 
                "pokerstars.com", "roobet.com", "bovada.lv"
            ),
            "MALWARE_PHISHING" to listOf(
                "malware-drop.com", "phishing-bank.xyz", "crypto-drainer.cc", 
                "exploit-kit.biz", "ransomware-c2.net"
            ),
            "WEAPONS" to listOf(
                "darkweb-arms.onion", "illegal-firearms.com", "ghostguns-schematics.biz"
            ),
            "SOCIAL_MEDIA" to listOf(
                "tiktok.com", "instagram.com", "snapchat.com", "facebook.com", 
                "twitter.com", "x.com", "reddit.com", "discord.com"
            ),
            "GAMING" to listOf(
                "roblox.com", "epicgames.com", "steampowered.com", "twitch.tv", 
                "minecraft.net", "fortnite.com"
            ),
            "STREAMING" to listOf(
                "netflix.com", "youtube.com", "disneyplus.com", "hulu.com", 
                "primevideo.com", "twitch.tv"
            )
        )
    }

    data class FilterDecision(
        val domain: String,
        val isAllowed: Boolean,
        val dnsResponseCode: String, // "NOERROR" or "NXDOMAIN" / "REFUSED"
        val reason: String,
        val category: String? = null,
        val isMandatory: Boolean = false
    )

    data class DomainPolicy(
        val blockedCategories: Set<String> = setOf("ADULT", "GAMBLING", "WEAPONS", "MALWARE_PHISHING"),
        val customBlockedDomains: Set<String> = emptySet(),
        val customAllowedDomains: Set<String> = emptySet(),
        val blockDirectIpAccess: Boolean = true,
        val safeSearchEnforced: Boolean = true
    )

    private var activePolicy = DomainPolicy()

    fun updatePolicy(policy: DomainPolicy) {
        this.activePolicy = policy
        Log.i(TAG, "Updated local web filter policy: ${policy.blockedCategories.size} blocked categories, ${policy.customBlockedDomains.size} blocked domains, ${policy.customAllowedDomains.size} allowed domains")
    }

    /**
     * Evaluates a domain or host against active rules.
     * Hierarchy of Precedence:
     * 1. Direct IP Check (if blockDirectIpAccess is true)
     * 2. Mandatory Safety Blocklist (Cannot be bypassed even if in customAllowedDomains)
     * 3. Parent Custom Blocklist
     * 4. Parent Custom Allowlist (Overrides non-mandatory category rules)
     * 5. Parent Category Rules
     * 6. Default Allow
     */
    fun evaluate(rawHost: String): FilterDecision {
        val cleanHost = rawHost.lowercase()
            .replace(Regex("^(https?://)?(www\\.)?"), "")
            .replace(Regex("/.*$"), "")
            .trim()

        // 1. Direct IP check
        val isDirectIp = cleanHost.matches(Regex("^(\\d{1,3}\\.){3}\\d{1,3}$")) || cleanHost.contains(":")
        if (isDirectIp && activePolicy.blockDirectIpAccess) {
            return FilterDecision(
                domain = cleanHost,
                isAllowed = false,
                dnsResponseCode = "REFUSED",
                reason = "DIRECT_IP_BLOCKED",
                category = "NETWORK_SECURITY"
            )
        }

        // Match category from local database
        val matchedCategory = findCategory(cleanHost)

        // 2. Mandatory Safety Blocklist (Child safety non-negotiable)
        if (matchedCategory != null && MANDATORY_SAFETY_CATEGORIES.contains(matchedCategory)) {
            return FilterDecision(
                domain = cleanHost,
                isAllowed = false,
                dnsResponseCode = "NXDOMAIN",
                reason = "MANDATORY_SAFETY_BLOCK",
                category = matchedCategory,
                isMandatory = true
            )
        }

        // 3. Parent Custom Blocklist
        if (activePolicy.customBlockedDomains.any { cleanHost == it || cleanHost.endsWith(".$it") }) {
            return FilterDecision(
                domain = cleanHost,
                isAllowed = false,
                dnsResponseCode = "NXDOMAIN",
                reason = "PARENT_CUSTOM_BLOCK",
                category = matchedCategory
            )
        }

        // 4. Parent Custom Allowlist (Overrides non-mandatory category blocks)
        if (activePolicy.customAllowedDomains.any { cleanHost == it || cleanHost.endsWith(".$it") }) {
            return FilterDecision(
                domain = cleanHost,
                isAllowed = true,
                dnsResponseCode = "NOERROR",
                reason = "PARENT_CUSTOM_ALLOW",
                category = matchedCategory
            )
        }

        // 5. Parent Category Rules
        if (matchedCategory != null && activePolicy.blockedCategories.contains(matchedCategory)) {
            return FilterDecision(
                domain = cleanHost,
                isAllowed = false,
                dnsResponseCode = "NXDOMAIN",
                reason = "PARENT_CATEGORY_RULE",
                category = matchedCategory
            )
        }

        // 6. Default Allow
        return FilterDecision(
            domain = cleanHost,
            isAllowed = true,
            dnsResponseCode = "NOERROR",
            reason = "DEFAULT_ALLOW",
            category = matchedCategory ?: "GENERAL"
        )
    }

    private fun findCategory(host: String): String? {
        for ((cat, domains) in LOCAL_DOMAIN_CATEGORIES) {
            if (domains.any { host == it || host.endsWith(".$it") }) {
                return cat
            }
        }
        return null
    }
}
