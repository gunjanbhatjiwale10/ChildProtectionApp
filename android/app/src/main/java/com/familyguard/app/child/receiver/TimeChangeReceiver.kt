/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 — Child Mode Clock Tamper Receiver (Strictly Role-Gated).
 */
package com.familyguard.app.child.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.familyguard.app.child.offline.ChildOfflineStateStore
import com.familyguard.app.role.AppRole
import com.familyguard.app.role.AppRoleStore

class TimeChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (AppRoleStore.getRole(context) != AppRole.CHILD) return
        val action = intent.action ?: return
        if (action == Intent.ACTION_TIME_CHANGED || action == Intent.ACTION_TIMEZONE_CHANGED) {
            val store = ChildOfflineStateStore.getInstance(context)
            if (store.state.value.pairedIdentity != null) {
                val label = if (action == Intent.ACTION_TIME_CHANGED) {
                    "SYSTEM_CLOCK_MODIFIED"
                } else {
                    "TIMEZONE_MODIFIED"
                }
                store.recordTamperAlert(
                    action = label,
                    details = "System time or timezone was modified on ${Build.MODEL}. Monotonic bonus timers remain anchored.",
                    severity = "WARNING"
                )
            }
        }
    }
}
