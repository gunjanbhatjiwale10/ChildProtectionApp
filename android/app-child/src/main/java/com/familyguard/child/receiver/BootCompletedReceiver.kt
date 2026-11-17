package com.familyguard.child.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.familyguard.child.offline.ChildOfflineStateStore
import com.familyguard.child.service.GuardianMonitorService

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val store = ChildOfflineStateStore.getInstance(context)
            if (store.state.value.pairedIdentity != null) {
                val svc = Intent(context, GuardianMonitorService::class.java)
                ContextCompat.startForegroundService(context, svc)
            }
        }
    }
}
