package com.familyguard.core.theme

import androidx.compose.ui.graphics.Color

/**
 * FamilyGuard Material 3 Design Tokens
 * Direction: Modern Premium
 * Reconciled from Screen-by-Screen UI Specification v1.0
 */
object FamilyGuardColors {
    // Primary Brand Palette
    val PrimaryNavy = Color(0xFF173B70)
    val PrimaryNavyDark = Color(0xFF0F264A)
    val PrimaryNavyLight = Color(0xFF234F94)

    val AccentBlue = Color(0xFF2878D0)
    val AccentBlueHover = Color(0xFF1F63AF)
    val AccentBlueSubtle = Color(0xFFE8F1FA)

    // Semantic Surfaces & Indicators
    val SuccessSurface = Color(0xFFE8F5EF)
    val SuccessText = Color(0xFF0D6832)
    val SuccessBorder = Color(0xFFB7E4CD)

    val WarningSurface = Color(0xFFFFF0D8)
    val WarningText = Color(0xFF8C4A00)
    val WarningBorder = Color(0xFFFFD699)

    val ErrorSurface = Color(0xFFFDE8E8)
    val ErrorText = Color(0xFF9B1C1C)
    val ErrorBorder = Color(0xFFF8B4B4)

    // Neutral Surfaces & Typography
    val NeutralBackground = Color(0xFFF2F6FC)
    val SurfaceWhite = Color(0xFFFFFFFF)
    val CardBackground = Color(0xFFFFFFFF)

    val BodyText = Color(0xFF172B4D)
    val SecondaryText = Color(0xFF667085)
    val MutedText = Color(0xFF98A2B3)
    val DividerBorder = Color(0xFFE4E7EC)

    // Status Chip Colors
    val StatusConfiguredBg = Color(0xFFF2F4F7)
    val StatusConfiguredText = Color(0xFF344054)

    val StatusPendingBg = Color(0xFFFEF0C7)
    val StatusPendingText = Color(0xFF93370D)

    val StatusAckBg = Color(0xFFEFF8FF)
    val StatusAckText = Color(0xFF175CD3)

    val StatusEnforcedBg = Color(0xFFECFDF3)
    val StatusEnforcedText = Color(0xFF027A48)

    val StatusDegradedBg = Color(0xFFFFFAEB)
    val StatusDegradedText = Color(0xFFB54708)

    val StatusUnsupportedBg = Color(0xFFF8F9FA)
    val StatusUnsupportedText = Color(0xFF6C757D)
}

object FamilyGuardDimens {
    val SpacingUnit = 8
    val CardCornerRadius = 14
    val ButtonHeightMin = 48
    val IconTouchTargetMin = 48
}
