package com.familyguard.child.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.familyguard.child.offline.ChildOfflineStateStore

/**
 * Detects manual wall-clock manipulation or timezone shifts on the Child phone
 * and records an immutable tamper alert for Guardian review.
 */
class TimeChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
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
