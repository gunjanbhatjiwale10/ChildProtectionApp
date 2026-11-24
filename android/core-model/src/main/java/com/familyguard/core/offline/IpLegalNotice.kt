/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 — Original source code and architecture.
 */
package com.familyguard.core.offline

object IpLegalNotice {
    const val PRODUCT_NAME = "FamilyGuard™"
    const val VERSION_NAME = "3.0.0-p0"
    const val APP_VERSION = VERSION_NAME
    const val VERSION_CODE = 5
    const val OWNER_NAME = "Gunjan Bhatjiwale"
    const val COPYRIGHT_YEAR = "2026"

    const val SHORT_COPYRIGHT =
        "Copyright © 2026 Gunjan Bhatjiwale. All rights reserved."
    const val COPYRIGHT_LINE = SHORT_COPYRIGHT

    const val TRADEMARK_NOTICE =
        "Trademark Notice: FamilyGuard™ is an unregistered trademark asserted by Gunjan Bhatjiwale. " +
            "Third-party marks (Android, Firebase, Google) belong to their respective owners."

    const val FULL_COPYRIGHT_NOTICE =
        "Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.\n\n" +
            "FamilyGuard™ and its original source code, architecture, security protocols, " +
            "and user interface designs are the proprietary intellectual property of Gunjan Bhatjiwale. " +
            "Unauthorized copying, redistribution, modification, or commercial use is prohibited " +
            "without prior written permission from the owner.\n\n" +
            TRADEMARK_NOTICE

    const val ZERO_COST_DISCLOSURE =
        "Zero-Cost Runtime Architecture: Runs exclusively on Firebase Starter Tier " +
            "(Firebase Auth + Firestore REST) and local encrypted Android LAN/NSD capabilities. " +
            "Zero Cloud Functions, zero paid third-party feeds, and zero automatic billing upgrades."

    val THIRD_PARTY_ATTRIBUTIONS_LIST = listOf(
        "AndroidX Core, Lifecycle, Activity & CameraX — Apache License 2.0",
        "Jetpack Compose & Material 3 — Apache License 2.0",
        "Kotlin Standard Library & Coroutines — Apache License 2.0",
        "ZXing Core (QR Code Generation & Decoding) — Apache License 2.0"
    )

    val THIRD_PARTY_ATTRIBUTIONS: String =
        "Open-Source Notices:\n" + THIRD_PARTY_ATTRIBUTIONS_LIST.joinToString("\n") { "• $it" }

    val FULL_ABOUT_LEGAL_TEXT: String =
        "$FULL_COPYRIGHT_NOTICE\n\n$ZERO_COST_DISCLOSURE\n\n$THIRD_PARTY_ATTRIBUTIONS"
}
