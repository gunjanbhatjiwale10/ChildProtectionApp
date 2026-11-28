package com.familyguard.core.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val FamilyGuardLightColorScheme = lightColorScheme(
    primary = FamilyGuardColors.AccentBlue,
    onPrimary = FamilyGuardColors.SurfaceWhite,
    primaryContainer = FamilyGuardColors.AccentBlueSubtle,
    onPrimaryContainer = FamilyGuardColors.PrimaryNavyDark,
    secondary = FamilyGuardColors.PrimaryNavy,
    onSecondary = FamilyGuardColors.SurfaceWhite,
    secondaryContainer = FamilyGuardColors.AccentBlueSubtle,
    onSecondaryContainer = FamilyGuardColors.PrimaryNavyDark,
    background = FamilyGuardColors.NeutralBackground,
    onBackground = FamilyGuardColors.BodyText,
    surface = FamilyGuardColors.SurfaceWhite,
    onSurface = FamilyGuardColors.BodyText,
    surfaceVariant = FamilyGuardColors.NeutralBackground,
    onSurfaceVariant = FamilyGuardColors.SecondaryText,
    outline = FamilyGuardColors.MutedText,
    error = FamilyGuardColors.ErrorText,
    onError = FamilyGuardColors.SurfaceWhite
)

@Composable
fun FamilyGuardTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    // Light mode baseline per UI Specification v1.0 Section 2
    MaterialTheme(
        colorScheme = FamilyGuardLightColorScheme,
        typography = FamilyGuardTypography,
        content = content
    )
}
