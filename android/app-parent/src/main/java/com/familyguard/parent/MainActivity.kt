package com.familyguard.parent

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.familyguard.core.components.CrashSafeHelper
import com.familyguard.parent.ui.ParentAppRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashSafeHelper.installUncaughtHandler(this, MainActivity::class.java.name)
        try {
            setContent {
                ParentAppRoot()
            }
        } catch (t: Throwable) {
            CrashSafeHelper.showInlineRecoveryView(this, t, MainActivity::class.java.name)
        }
    }
}
