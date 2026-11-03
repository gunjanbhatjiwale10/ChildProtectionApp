package com.familyguard.parent.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.familyguard.core.theme.FamilyGuardColors

/**
 * 5 Persistent Parent Destinations (Section 4.1 UI Specification v1.0)
 */
sealed class ParentDestination(
    val route: String,
    val title: String,
    val icon: ImageVector,
    val screenCode: String
) {
    object Home : ParentDestination("parent_home", "Home", Icons.Default.Home, "P09")
    object Devices : ParentDestination("parent_devices", "Devices", Icons.Default.PhoneAndroid, "P10-P16")
    object Rules : ParentDestination("parent_rules", "Rules", Icons.Default.Rule, "P17-P27")
    object Requests : ParentDestination("parent_requests", "Requests", Icons.Default.Notifications, "P28-P31")
    object Settings : ParentDestination("parent_settings", "Settings", Icons.Default.Settings, "P32-P38")

    companion object {
        val items = listOf(Home, Devices, Rules, Requests, Settings)
    }
}

/**
 * Parent Bottom Navigation Bar with pending badges
 */
@Composable
fun FamilyGuardParentBottomNav(
    currentRoute: String,
    pendingRequestsCount: Int = 0,
    onNavigate: (ParentDestination) -> Unit
) {
    NavigationBar(
        containerColor = FamilyGuardColors.SurfaceWhite,
        contentColor = FamilyGuardColors.BodyText
    ) {
        ParentDestination.items.forEach { destination ->
            val isSelected = currentRoute == destination.route
            NavigationBarItem(
                selected = isSelected,
                onClick = { onNavigate(destination) },
                icon = {
                    BadgedBox(
                        badge = {
                            if (destination == ParentDestination.Requests && pendingRequestsCount > 0) {
                                Badge(containerColor = FamilyGuardColors.AccentBlue) {
                                    Text("$pendingRequestsCount")
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = destination.icon,
                            contentDescription = destination.title,
                            tint = if (isSelected) FamilyGuardColors.AccentBlue else FamilyGuardColors.SecondaryText
                        )
                    }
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

/**
 * Parent App Top Bar with dynamic child selector and notification icon
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParentTopBar(
    title: String,
    selectedChildName: String? = null,
    canNavigateBack: Boolean = false,
    onNavigateBack: () -> Unit = {},
    onNotificationClick: () -> Unit = {}
) {
    TopAppBar(
        title = {
            androidx.compose.foundation.layout.Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = FamilyGuardColors.PrimaryNavy
                )
                if (selectedChildName != null) {
                    Text(
                        text = "Active Child: $selectedChildName",
                        style = MaterialTheme.typography.bodySmall,
                        color = FamilyGuardColors.AccentBlue
                    )
                }
            }
        },
        navigationIcon = {
            if (canNavigateBack) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = "Navigate Back",
                        tint = FamilyGuardColors.PrimaryNavy
                    )
                }
            }
        },
        actions = {
            IconButton(onClick = onNotificationClick) {
                Icon(
                    imageVector = Icons.Default.NotificationsNone,
                    contentDescription = "Notifications",
                    tint = FamilyGuardColors.PrimaryNavy
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = FamilyGuardColors.SurfaceWhite
        )
    )
}
