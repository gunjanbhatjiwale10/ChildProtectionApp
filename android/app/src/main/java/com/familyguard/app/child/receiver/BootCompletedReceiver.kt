/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 — Child Mode Boot Receiver (Strictly Role-Gated).
 */
package com.familyguard.app.child.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import com.familyguard.app.child.filtering.VpnFilterService
import com.familyguard.app.child.offline.ChildOfflineStateStore
import com.familyguard.app.child.service.GuardianMonitorService
import com.familyguard.app.role.AppRole
import com.familyguard.app.role.AppRoleStore

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (AppRoleStore.getRole(context) != AppRole.CHILD) return
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            val store = ChildOfflineStateStore.getInstance(context)
            val runtime = store.state.value
            if (runtime.pairedIdentity != null) {
                try {
                    val svc = Intent(context, GuardianMonitorService::class.java).apply {
                        action = GuardianMonitorService.ACTION_START_MONITOR
                    }
                    ContextCompat.startForegroundService(context, svc)
                } catch (_: Throwable) {
                }

                if (runtime.policy.vpnFilterEnabled && VpnService.prepare(context) == null) {
                    try {
                        val vpnIntent = Intent(context, VpnFilterService::class.java).apply {
                            action = VpnFilterService.ACTION_START_FILTER
                        }
                        ContextCompat.startForegroundService(context, vpnIntent)
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    }
}
