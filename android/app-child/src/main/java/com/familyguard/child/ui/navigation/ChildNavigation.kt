package com.familyguard.child.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.familyguard.core.theme.FamilyGuardColors

/**
 * Child Destination Navigation Models (UI Specification Section 5.1)
 * The Child app maintains a simple dashboard rather than a complex 5-tab structure.
 */
sealed class ChildDestination(
    val route: String,
    val title: String,
    val icon: ImageVector,
    val screenCode: String
) {
    object Status : ChildDestination("child_status", "Device Status", Icons.Default.Shield, "C04")
    object Usage : ChildDestination("child_usage", "Today's Usage", Icons.Default.Timer, "C05")
    object Help : ChildDestination("child_help", "Help & Support", Icons.Default.HelpOutline, "C10")
    object Privacy : ChildDestination("child_privacy", "Privacy Info", Icons.Default.Info, "C11")

    companion object {
        val items = listOf(Status, Usage, Help, Privacy)
    }
}

@Composable
fun FamilyGuardChildBottomNav(
    currentRoute: String,
    onNavigate: (ChildDestination) -> Unit
) {
    NavigationBar(
        containerColor = FamilyGuardColors.SurfaceWhite,
        contentColor = FamilyGuardColors.BodyText
    ) {
        ChildDestination.items.forEach { destination ->
            val isSelected = currentRoute == destination.route
            NavigationBarItem(
                selected = isSelected,
                onClick = { onNavigate(destination) },
                icon = {
                    Icon(
                        imageVector = destination.icon,
                        contentDescription = destination.title,
                        tint = if (isSelected) FamilyGuardColors.AccentBlue else FamilyGuardColors.SecondaryText
                    )
                },
                label = {
                    Text(
                        text = destination.title,
                        color = if (isSelected) FamilyGuardColors.AccentBlue else FamilyGuardColors.SecondaryText
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    indicatorColor = FamilyGuardColors.AccentBlueSubtle
                )
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChildTopBar(
    title: String,
    onHelpClick: () -> Unit = {}
) {
    TopAppBar(
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = FamilyGuardColors.PrimaryNavy
            )
        },
        actions = {
            IconButton(onClick = onHelpClick) {
                Icon(
                    imageVector = Icons.Default.HelpOutline,
                    contentDescription = "Help & Support",
                    tint = FamilyGuardColors.PrimaryNavy
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = FamilyGuardColors.SurfaceWhite
        )
    )
}
