/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 — Unified Single-APK Strict Role Isolation Store (Rev 1.1).
 */
package com.familyguard.app.role

import android.content.Context
import com.familyguard.core.offline.KeystoreEncryptedStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppRole(val code: String) {
    UNSELECTED("UNSELECTED"),
    PARENT("PARENT"),
    CHILD("CHILD");

    companion object {
        fun fromCode(raw: String?): AppRole = entries.firstOrNull { it.code == raw } ?: UNSELECTED
    }
}

/**
 * Isolated role lock persisted in its own AndroidKeyStore preference namespace (`fg_v30_role_lock`).
 * - Prevents cross-role state leakage between Parent Mode and Child Mode.
 * - BootCompletedReceiver, TimeChangeReceiver, and GuardianMonitorService strictly refuse to run
 *   unless getRole(context) == AppRole.CHILD.
 */
class AppRoleStore private constructor(context: Context) {
    private val secureStore = KeystoreEncryptedStore(
        context = context.applicationContext,
        prefsName = "fg_v30_role_lock",
        keyAlias = "fg_v30_role_lock_key"
    )

    private val _role = MutableStateFlow(loadRole())
    val role: StateFlow<AppRole> = _role.asStateFlow()

    private fun loadRole(): AppRole {
        val raw = secureStore.getEncryptedString(KEY_ACTIVE_ROLE)
            ?: secureStore.getPlainString(KEY_ACTIVE_ROLE)
        return AppRole.fromCode(raw)
    }

    @Synchronized
    fun selectRole(newRole: AppRole) {
        secureStore.putEncryptedString(KEY_ACTIVE_ROLE, newRole.code)
        secureStore.putPlainString(KEY_ACTIVE_ROLE, newRole.code)
        _role.value = newRole
    }

    @Synchronized
    fun resetRole() {
        secureStore.remove(KEY_ACTIVE_ROLE)
        _role.value = AppRole.UNSELECTED
    }

    companion object {
        private const val KEY_ACTIVE_ROLE = "active_app_role_v30"

        @Volatile
        private var instance: AppRoleStore? = null

        fun getInstance(context: Context): AppRoleStore {
            return instance ?: synchronized(this) {
                instance ?: AppRoleStore(context).also { instance = it }
            }
        }

        fun getRole(context: Context): AppRole = getInstance(context).role.value
    }
}
