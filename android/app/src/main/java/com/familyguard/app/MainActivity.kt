/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 — Unified Single-APK Launcher Activity.
 */
package com.familyguard.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.familyguard.app.child.ui.ChildAppRoot
import com.familyguard.app.parent.ui.ParentAppRoot
import com.familyguard.app.role.AppRole
import com.familyguard.app.role.AppRoleStore
import com.familyguard.app.role.RoleSelectionScreen
import com.familyguard.core.theme.FamilyGuardTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val roleStore = AppRoleStore.getInstance(this)
        setContent {
            FamilyGuardTheme {
                val activeRole by roleStore.role.collectAsState()
                when (activeRole) {
                    AppRole.UNSELECTED -> RoleSelectionScreen(
                        onSelectParent = { roleStore.selectRole(AppRole.PARENT) },
                        onSelectChild = { roleStore.selectRole(AppRole.CHILD) }
                    )
                    AppRole.PARENT -> ParentAppRoot(
                        onSwitchRole = { roleStore.resetRole() }
                    )
                    AppRole.CHILD -> ChildAppRoot(
                        onSwitchRoleConfirmed = { roleStore.resetRole() }
                    )
                }
            }
        }
    }
}
