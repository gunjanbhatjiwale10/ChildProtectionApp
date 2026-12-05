package com.familyguard.app.child.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.familyguard.app.child.offline.ChildOfflineStateStore
import com.familyguard.app.child.service.GuardianMonitorService
import com.familyguard.core.theme.FamilyGuardColors
import com.familyguard.core.theme.FamilyGuardTheme

class LockOverlayActivity : ComponentActivity() {

    companion object {
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
        const val EXTRA_APP_NAME = "extra_app_name"
        const val EXTRA_REASON = "extra_reason"
        const val EXTRA_DEVICE_WIDE_LOCK = "extra_device_wide_lock"
    }

    private var blockedPackage: String? = null
    private var appName: String = "App"
    private var reasonText: String = "Locked by FamilyGuard"
    private var isDeviceWideLock: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        extractExtras(intent)

        // Prevent Back button from bypassing active lock screen
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!isDeviceWideLock) {
                    goHome()
                }
            }
        })

        val store = ChildOfflineStateStore.getInstance(this)

        setContent {
            val state by store.state.collectAsState()
            var requestSent by remember { mutableStateOf(false) }

            // Automatically unlock and close if parent turned off instant lock and this was a device lock
            LaunchedEffect(state.policy.instantLockActive) {
                if (isDeviceWideLock && !state.policy.instantLockActive &&
                    reasonText.contains("Locked", ignoreCase = true)
                ) {
                    finish()
                }
            }

            FamilyGuardTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = FamilyGuardColors.PrimaryNavyDark
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(88.dp)
                                .clip(CircleShape)
                                .background(FamilyGuardColors.ErrorSurface.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Locked",
                                tint = Color(0xFFFCA5A5),
                                modifier = Modifier.size(44.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        Text(
                            text = if (isDeviceWideLock) "Device Locked" else "$appName Paused",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = reasonText,
                            fontSize = 15.sp,
                            color = Color(0xFFCBD5E1),
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(28.dp))

                        if (!isDeviceWideLock && !blockedPackage.isNullOrBlank()) {
                            Button(
                                onClick = {
                                    store.submitExtraTimeRequest(
                                        packageName = blockedPackage!!,
                                        appName = appName,
                                        requestedMinutes = 15,
                                        reason = "Need 15 more minutes"
                                    )
                                    try {
                                        val syncIntent = Intent(this@LockOverlayActivity, GuardianMonitorService::class.java).apply {
                                            action = GuardianMonitorService.ACTION_FORCE_SYNC
                                        }
                                        ContextCompat.startForegroundService(this@LockOverlayActivity, syncIntent)
                                    } catch (_: Throwable) {
                                    }
                                    requestSent = true
                                },
                                enabled = !requestSent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.AccentBlue)
                            ) {
                                Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (requestSent) "Extra Time Requested (+15 min)" else "Ask Parent for +15 Min",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            OutlinedButton(
                                onClick = { goHome() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Home, contentDescription = null, tint = Color.White)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Return to Home Screen", color = Color.White)
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        TextButton(
                            onClick = {
                                val dialIntent = Intent(Intent.ACTION_DIAL)
                                startActivity(dialIntent)
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Call,
                                contentDescription = "Emergency Call",
                                tint = Color(0xFF86EFAC),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Emergency Call",
                                color = Color(0xFF86EFAC),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractExtras(intent)
    }

    private fun extractExtras(intent: Intent?) {
        blockedPackage = intent?.getStringExtra(EXTRA_PACKAGE_NAME)
        appName = intent?.getStringExtra(EXTRA_APP_NAME) ?: "App"
        reasonText = intent?.getStringExtra(EXTRA_REASON) ?: "Paused by FamilyGuard parental policy"
        isDeviceWideLock = intent?.getBooleanExtra(EXTRA_DEVICE_WIDE_LOCK, false) ?: false
    }

    private fun goHome() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(homeIntent)
        finish()
    }
}
