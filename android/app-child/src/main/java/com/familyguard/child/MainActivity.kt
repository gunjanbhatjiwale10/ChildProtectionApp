package com.familyguard.child

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.familyguard.child.ui.ChildAppRoot
import com.familyguard.core.components.CrashSafeHelper

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashSafeHelper.installUncaughtHandler(this, MainActivity::class.java.name)
        try {
            setContent {
                ChildAppRoot()
            }
        } catch (t: Throwable) {
            CrashSafeHelper.showInlineRecoveryView(this, t, MainActivity::class.java.name)
        }
    }
}
