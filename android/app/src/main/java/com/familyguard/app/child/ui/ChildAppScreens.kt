package com.familyguard.app.child.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.familyguard.app.child.filtering.VpnFilterService
import com.familyguard.app.child.offline.ChildOfflineStateStore
import com.familyguard.app.child.offline.PinVerificationResult
import com.familyguard.app.child.policy.DeviceOwnerHelper
import com.familyguard.app.child.service.GuardianMonitorService
import com.familyguard.app.child.ui.navigation.ChildDestination
import com.familyguard.app.child.ui.navigation.ChildTopBar
import com.familyguard.app.child.ui.navigation.FamilyGuardChildBottomNav
import com.familyguard.app.child.usage.UsageMonitorHelper
import com.familyguard.app.role.AboutLegalDialog
import com.familyguard.core.components.EnforcementStatus
import com.familyguard.core.components.MetricCard
import com.familyguard.core.components.StatusChip
import com.familyguard.core.components.UsageProgressBar
import com.familyguard.core.offline.ChildDeviceCloudSession
import com.familyguard.core.offline.ChildPairingPayload
import com.familyguard.core.offline.CloudDiagnosticCheckItem
import com.familyguard.core.offline.CloudSyncClient
import com.familyguard.core.offline.IpLegalNotice
import com.familyguard.core.offline.NumericPairingRateLimiter
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflinePolicySnapshot
import com.familyguard.core.offline.PairingInvitePayload
import com.familyguard.core.offline.SyncConnectionState
import com.familyguard.core.theme.FamilyGuardColors
import com.familyguard.core.theme.FamilyGuardTheme
import kotlinx.coroutines.launch
import java.util.UUID

private enum class ProtectedChildAction(val label: String) {
    PAUSE_VPN("Pause Local VPN Shield"),
    STOP_MONITOR("Stop Protection Monitor"),
    UNPAIR_DEVICE("Unpair / Reset Child Device"),
    SWITCH_ROLE("Switch Device Mode (Parent / Child)")
}

@Composable
fun ChildAppRoot(
    onSwitchRoleConfirmed: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stateStore = remember { ChildOfflineStateStore.getInstance(context) }
    val usageHelper = remember { UsageMonitorHelper(context) }
    val runtimeState by stateStore.state.collectAsState()

    var currentRoute by remember { mutableStateOf(ChildDestination.Status.route) }
    var showScanner by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var isClaimingSession by remember { mutableStateOf(false) }
    var pendingPinAction by remember { mutableStateOf<ProtectedChildAction?>(null) }
    val pairingRateLimiter = remember { NumericPairingRateLimiter() }

    val vpnLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val vpnIntent = Intent(context, VpnFilterService::class.java).apply {
                action = VpnFilterService.ACTION_START_FILTER
            }
            ContextCompat.startForegroundService(context, vpnIntent)
            statusBanner = "Local VPN Web Shield started."
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    fun ensureMonitorRunning() {
        try {
            val svc = Intent(context, GuardianMonitorService::class.java).apply {
                action = GuardianMonitorService.ACTION_START_MONITOR
            }
            ContextCompat.startForegroundService(context, svc)
        } catch (t: Throwable) {
            statusBanner = "Monitor service waiting for permission: ${t.message ?: "check notifications/battery"}"
        }
    }

    fun stopMonitorNow() {
        try {
            val svc = Intent(context, GuardianMonitorService::class.java).apply {
                action = GuardianMonitorService.ACTION_STOP_MONITOR
            }
            context.startService(svc)
            statusBanner = "Guardian monitor stopped via verified one-time Parent authorization."
        } catch (_: Throwable) {
        }
    }

    fun startOrToggleVpn(enable: Boolean) {
        if (!enable) {
            try {
                val stopIntent = Intent(context, VpnFilterService::class.java).apply {
                    action = VpnFilterService.ACTION_STOP_FILTER
                }
                context.startService(stopIntent)
                statusBanner = "Local VPN Web Shield paused."
            } catch (_: Throwable) {
            }
            return
        }
        try {
            val prep = VpnService.prepare(context)
            if (prep != null) {
                vpnLauncher.launch(prep)
            } else {
                val vpnIntent = Intent(context, VpnFilterService::class.java).apply {
                    action = VpnFilterService.ACTION_START_FILTER
                }
                ContextCompat.startForegroundService(context, vpnIntent)
                statusBanner = "Local VPN Web Shield active."
            }
        } catch (t: Throwable) {
            statusBanner = "VPN permission required: ${t.message ?: "grant VPN access"}"
        }
    }

    fun forceSyncNow() {
        stateStore.resetOutboxBackoff()
        try {
            val svc = Intent(context, GuardianMonitorService::class.java).apply {
                action = GuardianMonitorService.ACTION_FORCE_SYNC
            }
            ContextCompat.startForegroundService(context, svc)
            statusBanner = "Manual sync & durable outbox flush triggered."
        } catch (t: Throwable) {
            statusBanner = "Sync trigger waiting for permission: ${t.message ?: "check monitor"}"
        }
    }

    fun executeProtectedAction(action: ProtectedChildAction) {
        when (action) {
            ProtectedChildAction.PAUSE_VPN -> startOrToggleVpn(false)
            ProtectedChildAction.STOP_MONITOR -> stopMonitorNow()
            ProtectedChildAction.UNPAIR_DEVICE -> {
                startOrToggleVpn(false)
                stopMonitorNow()
                stateStore.unpair("Unpaired via verified one-time Parent authorization")
            }
            ProtectedChildAction.SWITCH_ROLE -> {
                startOrToggleVpn(false)
                stopMonitorNow()
                onSwitchRoleConfirmed()
            }
        }
    }

    fun requestProtectedAction(action: ProtectedChildAction) {
        if (stateStore.requiresParentUnlockAuthorization()) {
            pendingPinAction = action
        } else {
            executeProtectedAction(action)
        }
    }

    fun handleIncomingQrOrPayload(raw: String) {
        val trimmed = raw.trim()

        // 0. Reject Guardian-only Parent tokens on Child phone (Security Boundary)
        if (trimmed.startsWith("FGPARENT2:") || trimmed.startsWith("FGCLOUD2:")) {
            statusBanner = "Guardian tokens cannot be imported on a Child phone. Generate a 15-min Single-Use Child Pairing QR (FGCHILD31:) from Parent Mode."
            return
        }

        // 1. v3.1 / v3.0 Isolated Single-Use 256-Bit Child Pairing Session (FGCHILD31:... or FGCHILD30:...)
        val childPair = ChildPairingPayload.fromQrString(trimmed)
        if (childPair != null) {
            val pilotValidationError = childPair.validateForPilotCloudClaim()
            if (pilotValidationError != null) {
                showScanner = false
                statusBanner = pilotValidationError
                return
            }
            showScanner = false
            isClaimingSession = true
            statusBanner = "Claiming single-use 15-min 256-bit QR pairing session with isolated Child identity..."
            scope.launch {
                val devId = runtimeState.pairedIdentity?.deviceId
                    ?: "child_${UUID.randomUUID().toString().take(8)}"
                val provMode = DeviceOwnerHelper.provisioningMode(context)
                val claimRes = CloudSyncClient.claimPairingSession(
                    payload = childPair,
                    deviceId = devId,
                    deviceName = Build.MODEL,
                    osVersion = "Android ${Build.VERSION.RELEASE}",
                    provisioningMode = provMode
                )
                isClaimingSession = false
                val claimedSession = claimRes.childSession
                if (claimRes.success && claimedSession != null) {
                    stateStore.applyChildDeviceCloudSession(claimedSession)
                    ensureMonitorRunning()
                    statusBanner = "Isolated Cloud Pairing Complete (${claimedSession.familyName} · ${claimedSession.childName})!"
                } else {
                    statusBanner = claimRes.message
                }
            }
            return
        }

        // 2. Offline Encrypted LAN Pairing Invite (FG1:...) from Parent APK
        val invite = PairingInvitePayload.fromQrString(trimmed)
        if (invite != null) {
            stateStore.pairWithInvite(invite)
            ensureMonitorRunning()
            showScanner = false
            statusBanner = "Paired cleanly over AES-256-GCM LAN with ${invite.familyName}!"
            return
        }

        // 3. Offline Signed Policy QR (FGP1:...)
        val secret = runtimeState.pairedIdentity?.hmacSecretHex
        if (secret != null && trimmed.startsWith("FGP1:")) {
            val policy = OfflinePolicySnapshot.fromSignedQrString(trimmed, secret)
            if (policy != null) {
                val applied = stateStore.applyPolicy(policy, "Offline Policy QR Scan")
                if (applied) {
                    stateStore.markPolicyEnforced(policy.version)
                    if (policy.vpnFilterEnabled) startOrToggleVpn(true)
                    showScanner = false
                    statusBanner = "Policy v${policy.version} verified & enforced via QR!"
                } else {
                    statusBanner = "Rejected policy QR: version rollback or signature mismatch."
                }
                return
            }
        }
        statusBanner = "Unrecognized or invalid signature on QR payload."
    }

    LaunchedEffect(Unit) {
        stateStore.refreshLocalIpAsync()
    }

    LaunchedEffect(runtimeState.pairedIdentity) {
        if (runtimeState.pairedIdentity != null) {
            ensureMonitorRunning()
        }
    }

    FamilyGuardTheme {
        Scaffold(
            containerColor = FamilyGuardColors.NeutralBackground,
            topBar = {
                val title = ChildDestination.items.find { it.route == currentRoute }?.title ?: "FamilyGuard Child"
                ChildTopBar(
                    title = title,
                    onHelpClick = { currentRoute = ChildDestination.Help.route }
                )
            },
            bottomBar = {
                if (runtimeState.pairedIdentity != null) {
                    FamilyGuardChildBottomNav(
                        currentRoute = currentRoute,
                        onNavigate = { currentRoute = it.route }
                    )
                }
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                if (runtimeState.pairedIdentity == null) {
                    ChildPairingOnboardingScreen(
                        showScanner = showScanner,
                        isClaiming = isClaimingSession,
                        statusBanner = statusBanner,
                        onOpenScanner = { showScanner = true },
                        onDismissScanner = { showScanner = false },
                        onQrScanned = { handleIncomingQrOrPayload(it) },
                        onManualPayload = { handleIncomingQrOrPayload(it) },
                        onManualPinPair = { pin, childName ->
                            if (!pairingRateLimiter.canAttempt()) {
                                val waitSec = pairingRateLimiter.remainingLockoutSeconds()
                                statusBanner = "Too many pairing attempts. Wait ${waitSec}s or scan a fresh Parent QR code."
                            } else if (pin.length != 6 || pin.any { !it.isDigit() }) {
                                pairingRateLimiter.recordFailure()
                                statusBanner = "Enter a valid 6-digit pairing code from the Parent app."
                            } else {
                                pairingRateLimiter.recordSuccess()
                                val derivedSecret = OfflineCryptoHelper.sha256Hex("FG-OFFLINE-PIN-$pin")
                                stateStore.pairWithManualCode(pin, derivedSecret, childName)
                                ensureMonitorRunning()
                                statusBanner = "LAN-Only Offline Paired via 6-digit code ($pin). Scan a Parent Cloud QR (FGCHILD31) anytime to enable remote Cloud sync."
                            }
                        },
                        onSwitchRole = onSwitchRoleConfirmed,
                        onShowAbout = { showAboutDialog = true }
                    )
                } else {
                    when (currentRoute) {
                        ChildDestination.Status.route -> ChildStatusDashboardScreen(
                            stateStore = stateStore,
                            usageHelper = usageHelper,
                            showScanner = showScanner,
                            isClaiming = isClaimingSession,
                            statusBanner = statusBanner,
                            onOpenPolicyQrScanner = { showScanner = true },
                            onDismissScanner = { showScanner = false },
                            onQrScanned = { handleIncomingQrOrPayload(it) },
                            onManualCloudLink = { handleIncomingQrOrPayload(it) },
                            onRequestNotifications = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            onStartMonitor = { ensureMonitorRunning() },
                            onForceSync = { forceSyncNow() },
                            onRequestStopMonitor = { requestProtectedAction(ProtectedChildAction.STOP_MONITOR) },
                            onToggleVpn = { enable ->
                                if (enable) {
                                    startOrToggleVpn(true)
                                } else {
                                    requestProtectedAction(ProtectedChildAction.PAUSE_VPN)
                                }
                            },
                            onRequestUnpair = { requestProtectedAction(ProtectedChildAction.UNPAIR_DEVICE) },
                            onRequestSwitchRole = { requestProtectedAction(ProtectedChildAction.SWITCH_ROLE) },
                            onShowAbout = { showAboutDialog = true }
                        )
                        ChildDestination.Usage.route -> ChildUsageScreen(stateStore = stateStore)
                        ChildDestination.Help.route -> ChildHelpScreen(
                            localIp = runtimeState.localIpAddress,
                            cloudSession = runtimeState.cloudSession,
                            localPolicyVersion = runtimeState.enforcedPolicyVersion,
                            provisioningMode = runtimeState.provisioningMode,
                            keystoreBacked = runtimeState.keystoreBacked,
                            onEnsureMonitor = { ensureMonitorRunning() },
                            onShowAbout = { showAboutDialog = true }
                        )
                        ChildDestination.Privacy.route -> ChildPrivacyScreen()
                    }
                }
            }
        }

        // Phase 4: Parent-Signed One-Time ECDSA P-256 Unlock Token Challenge with 5-Attempt Lockout
        val targetAction = pendingPinAction
        if (targetAction != null) {
            ParentUnlockTokenChallengeDialog(
                actionLabel = targetAction.label,
                onDismiss = { pendingPinAction = null },
                onVerify = { rawToken ->
                    val res = stateStore.verifyAndConsumeParentUnlockToken(
                        rawToken = rawToken,
                        requiredAction = targetAction.name
                    )
                    if (res.verified) {
                        pendingPinAction = null
                        executeProtectedAction(targetAction)
                    } else if (!res.lockedOut) {
                        stateStore.recordTamperAlert(
                            action = "CHILD_UNLOCK_FAILED",
                            details = "Rejected Parent unlock token (${res.reasonCode}) trying to: ${targetAction.label} (${res.remainingAttempts} left)",
                            severity = "CRITICAL"
                        )
                    }
                    res
                }
            )
        }

        if (showAboutDialog) {
            AboutLegalDialog(onDismiss = { showAboutDialog = false })
        }
    }
}

@Composable
private fun ParentUnlockTokenChallengeDialog(
    actionLabel: String,
    onDismiss: () -> Unit,
    onVerify: (String) -> PinVerificationResult
) {
    var tokenInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = FamilyGuardColors.ErrorText)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Parent Unlock Code Required", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Child devices never store your Guardian PIN. To authorize '$actionLabel', open Parent Mode → Settings → One-Time Child Unlock Authorization and paste the 5-minute single-use FGUNLOCK1 code below (verifies completely offline).",
                    fontSize = 12.sp,
                    color = FamilyGuardColors.SecondaryText
                )
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = {
                        tokenInput = it.trim()
                        errorMsg = null
                    },
                    label = { Text("One-Time Parent Unlock Code (FGUNLOCK1:...)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg != null) {
                    Text(
                        text = errorMsg!!,
                        fontSize = 12.sp,
                        color = FamilyGuardColors.ErrorText,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val res = onVerify(tokenInput)
                    if (!res.verified) {
                        errorMsg = res.message.ifBlank {
                            if (res.lockedOut) {
                                "Unlock temporarily locked for ${res.lockoutRemainingSeconds}s after 5 failed attempts. Parent alerted."
                            } else {
                                "Invalid or expired Parent unlock code (${res.remainingAttempts} attempts remaining). Alert logged."
                            }
                        }
                        tokenInput = ""
                    }
                },
                enabled = tokenInput.startsWith("FGUNLOCK1:") && tokenInput.length > 20
            ) {
                Text("Verify & Authorize")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun ChildPairingOnboardingScreen(
    showScanner: Boolean,
    isClaiming: Boolean,
    statusBanner: String?,
    onOpenScanner: () -> Unit,
    onDismissScanner: () -> Unit,
    onQrScanned: (String) -> Unit,
    onManualPayload: (String) -> Unit,
    onManualPinPair: (pin: String, childName: String) -> Unit,
    onSwitchRole: () -> Unit,
    onShowAbout: () -> Unit
) {
    var manualText by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf("") }
    var childNameInput by remember { mutableStateOf("Aarav's Phone") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.PrimaryNavy)
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Pair Child Phone (${IpLegalNotice.PRODUCT_NAME} v3.1)",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Scan the 15-minute single-use Child Pairing QR (FGCHILD31:) generated in Parent Mode. Zero Guardian credentials are ever stored on this device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFCBD5E1)
                    )
                }
            }
        }

        if (statusBanner != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.AccentBlueSubtle),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = statusBanner,
                        modifier = Modifier.padding(12.dp),
                        color = FamilyGuardColors.PrimaryNavyDark,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        if (isClaiming) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Provisioning isolated Child device identity...", fontSize = 13.sp)
                }
            }
        }

        if (showScanner) {
            item {
                OfflineQrScannerBox(
                    onQrScanned = onQrScanned,
                    onDismiss = onDismissScanner
                )
            }
        } else {
            item {
                Button(
                    onClick = onOpenScanner,
                    enabled = !isClaiming,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.AccentBlue)
                ) {
                    Icon(Icons.Default.Search, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Scan Child Pairing QR (Cloud or LAN)", fontWeight = FontWeight.Bold)
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Alternative: Paste 256-Bit Cloud Token or Offline LAN Pairing",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    OutlinedTextField(
                        value = manualText,
                        onValueChange = { manualText = it },
                        label = { Text("Paste 256-Bit Cloud Token (FGCHILD31:...) or LAN (FG1:...)") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3
                    )
                    Button(
                        onClick = { onManualPayload(manualText) },
                        enabled = manualText.isNotBlank() && !isClaiming,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Claim Cloud / LAN Pairing Token")
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    Text(
                        text = "Offline Local Wi-Fi LAN Only (6-digit cloud fallback is disabled for pilot security)",
                        fontSize = 11.sp,
                        color = FamilyGuardColors.SecondaryText
                    )
                    OutlinedTextField(
                        value = childNameInput,
                        onValueChange = { childNameInput = it },
                        label = { Text("Offline LAN Device Label") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.filter { ch -> ch.isDigit() }.take(6) },
                        label = { Text("6-Digit Offline LAN Code (Local Wi-Fi Only)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        onClick = { onManualPinPair(pinInput, childNameInput) },
                        enabled = pinInput.length == 6 && !isClaiming,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Pair Offline LAN with 6-Digit Code")
                    }
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onSwitchRole,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Switch Device Mode (Parent / Child)")
            }
        }

        item {
            TextButton(
                onClick = onShowAbout,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("${IpLegalNotice.COPYRIGHT_LINE} · IP Notices", fontSize = 11.sp)
            }
        }
    }
}

@Composable
fun ChildStatusDashboardScreen(
    stateStore: ChildOfflineStateStore,
    usageHelper: UsageMonitorHelper,
    showScanner: Boolean,
    isClaiming: Boolean,
    statusBanner: String?,
    onOpenPolicyQrScanner: () -> Unit,
    onDismissScanner: () -> Unit,
    onQrScanned: (String) -> Unit,
    onManualCloudLink: (String) -> Unit,
    onRequestNotifications: () -> Unit,
    onStartMonitor: () -> Unit,
    onForceSync: () -> Unit,
    onRequestStopMonitor: () -> Unit,
    onToggleVpn: (Boolean) -> Unit,
    onRequestUnpair: () -> Unit,
    onRequestSwitchRole: () -> Unit,
    onShowAbout: () -> Unit
) {
    val context = LocalContext.current
    val runtime by stateStore.state.collectAsState()
    val policy = runtime.policy
    var cloudTokenInput by remember { mutableStateOf("") }

    val allCorePermissionsReady = runtime.usageStatsGranted && runtime.overlayGranted && runtime.vpnPrepared
    val remainingBonus = stateStore.getRemainingBonusMinutes("")
    val isDeviceOwner = runtime.provisioningMode == "MANAGED_DEVICE_OWNER"

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (statusBanner != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.AccentBlueSubtle),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = statusBanner,
                        modifier = Modifier.padding(12.dp),
                        fontSize = 12.sp,
                        color = FamilyGuardColors.PrimaryNavyDark,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Private DNS Bypass Risk Warning Banner
        if (runtime.privateDnsActive) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.ErrorSurface),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = FamilyGuardColors.ErrorText)
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Private DNS Bypass Risk Detected",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = FamilyGuardColors.ErrorText
                            )
                            Text(
                                text = "Android Private DNS${if (runtime.privateDnsServer.isNotBlank()) " (${runtime.privateDnsServer})" else ""} is enabled and can bypass local UDP 53 web filtering. Guardian alerted.",
                                fontSize = 11.sp,
                                color = FamilyGuardColors.ErrorText
                            )
                        }
                    }
                }
            }
        }

        if (showScanner) {
            item {
                OfflineQrScannerBox(
                    onQrScanned = onQrScanned,
                    onDismiss = onDismissScanner
                )
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = runtime.pairedIdentity?.familyName ?: "FamilyGuard",
                                style = MaterialTheme.typography.titleMedium,
                                color = FamilyGuardColors.PrimaryNavy,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Child: ${runtime.pairedIdentity?.childName} · Received v${runtime.receivedPolicyVersion} / Enforced v${runtime.enforcedPolicyVersion}",
                                style = MaterialTheme.typography.bodySmall,
                                color = FamilyGuardColors.SecondaryText
                            )
                        }
                        StatusChip(
                            status = if (allCorePermissionsReady && runtime.monitorRunning) {
                                EnforcementStatus.ENFORCED
                            } else {
                                EnforcementStatus.DEGRADED
                            }
                        )
                    }

                    // Truthful Provisioning Mode Badge
                    Text(
                        text = if (isDeviceOwner) {
                            "Mode: Managed Device Owner Active (OS Suspension + Uninstall Block)"
                        } else {
                            "Mode: Standard Companion (Overlay + Local DNS · No Uninstall Lock)"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDeviceOwner) FamilyGuardColors.StatusEnforcedText else FamilyGuardColors.SecondaryText
                    )

                    val enrollmentLabel = if (runtime.cloudSession != null) {
                        "Cloud Enrolled (Isolated UID) · Hybrid Cloud + LAN (${runtime.localIpAddress ?: "Wi-Fi"}:${OfflineCryptoHelper.PEER_SYNC_PORT})"
                    } else {
                        "LAN-Only Offline Paired (Cloud Enrollment Pending) · ${runtime.localIpAddress ?: "Wi-Fi/Hotspot"}:${OfflineCryptoHelper.PEER_SYNC_PORT}"
                    }
                    Text(
                        text = enrollmentLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (runtime.cloudSession != null) FamilyGuardColors.StatusEnforcedText else Color(0xFFB45309)
                    )

                    Text(
                        text = "${runtime.lastSyncMessage} · ${runtime.installedApps.size} apps · Keystore: ${if (runtime.keystoreBacked) "AES-GCM" else "Local"}",
                        fontSize = 11.sp,
                        color = FamilyGuardColors.MutedText
                    )

                    if (stateStore.hasGuardianPin()) {
                        Text(
                            text = "Anti-Tamper PBKDF2 Guardian PIN Gate: ACTIVE (5-Attempt Lockout)",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = FamilyGuardColors.StatusEnforcedText
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onOpenPolicyQrScanner,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Scan QR", fontSize = 12.sp)
                        }

                        OutlinedButton(
                            onClick = {
                                if (runtime.monitorRunning) onRequestStopMonitor() else onStartMonitor()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(if (runtime.monitorRunning) "Stop Monitor" else "Start Monitor", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // P0-2 Truthful Sync Diagnostics & Auto-Reconnect Card
        item {
            val diag = runtime.syncDiagnostics
            val stateColor = when (diag.state) {
                SyncConnectionState.IN_SYNC -> FamilyGuardColors.StatusEnforcedText
                SyncConnectionState.CONNECTED_SYNCING, SyncConnectionState.RECONNECTING -> FamilyGuardColors.AccentBlue
                SyncConnectionState.OFFLINE, SyncConnectionState.SYNC_FAILED, SyncConnectionState.CONFLICT -> FamilyGuardColors.ErrorText
            }
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Sync & Reconnection Status",
                            style = MaterialTheme.typography.titleSmall,
                            color = FamilyGuardColors.PrimaryNavy,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = diag.state.label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = stateColor
                        )
                    }
                    Text(
                        text = "Transport: ${diag.activeTransport} · Outbox Queue: ${diag.pendingOutboxCount} pending · Reconciled v${diag.lastReconciledPolicyVersion}",
                        fontSize = 11.sp,
                        color = FamilyGuardColors.SecondaryText
                    )
                    if (diag.lastErrorMessage.isNotBlank()) {
                        Text(
                            text = "Last notice: ${diag.lastErrorMessage}",
                            fontSize = 11.sp,
                            color = FamilyGuardColors.ErrorText
                        )
                    }
                    OutlinedButton(
                        onClick = onForceSync,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Retry Sync Now", fontSize = 12.sp)
                    }
                }
            }
        }

        // Daily Screen Time, Bedtime & Monotonic Bonus Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Daily Screen Time & Schedules",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    UsageProgressBar(
                        usedMinutes = runtime.todayTotalUsedMinutes,
                        limitMinutes = policy.dailyTotalLimitMinutes
                    )
                    if (remainingBonus > 0) {
                        Text(
                            text = "Active Bonus Time: +$remainingBonus min remaining (monotonic clock)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = FamilyGuardColors.StatusEnforcedText
                        )
                    }
                    if (policy.bedtimeEnabled) {
                        Text(
                            text = "Bedtime Curfew: Weekdays ${policy.bedtimeWeekdayStart}–${policy.bedtimeWeekdayEnd} · Weekends ${policy.bedtimeWeekendStart}–${policy.bedtimeWeekendEnd}",
                            fontSize = 12.sp,
                            color = FamilyGuardColors.SecondaryText
                        )
                    }
                    if (policy.scheduleWindows.any { it.enabled }) {
                        val activeSchedText = policy.scheduleWindows
                            .filter { it.enabled }
                            .joinToString("\n") { w ->
                                "• ${w.label}: ${w.startTime}–${w.endTime} (${w.mode.replace('_', ' ')})"
                            }
                        Text(
                            text = "Focus Schedules:\n$activeSchedText",
                            fontSize = 11.sp,
                            color = FamilyGuardColors.AccentBlue,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (policy.categoryLimits.isNotEmpty()) {
                        val summary = policy.categoryLimits.entries.joinToString(" · ") { (k, v) ->
                            "$k ${if (v == 0) "Blocked" else "${v}m"}"
                        }
                        Text(
                            text = "Category Caps: $summary",
                            fontSize = 11.sp,
                            color = FamilyGuardColors.MutedText
                        )
                    }
                    Text(
                        text = if (isDeviceOwner) {
                            "Capability Disclosure: Managed Device Owner active — OS app suspension and uninstall restriction enabled."
                        } else {
                            "Capability Disclosure: Standard Companion mode — reactive overlay lock & local DNS filtering active. Uninstall protection requires Managed Device Owner provisioning."
                        },
                        fontSize = 11.sp,
                        color = FamilyGuardColors.MutedText
                    )
                    if (policy.instantLockActive) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(FamilyGuardColors.ErrorSurface, RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = FamilyGuardColors.ErrorText)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Instant Lock Active: ${policy.instantLockReason ?: "Locked by Parent"}",
                                color = FamilyGuardColors.ErrorText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // 5-Item OS Permission & Background Reliability Checklist
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Protection & Background Stability Checklist",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )

                    PermissionRow(
                        title = "1. Usage Access (PACKAGE_USAGE_STATS)",
                        description = "Tracks app & category quotas in real time.",
                        granted = runtime.usageStatsGranted,
                        actionLabel = "Grant",
                        onAction = { context.startActivity(usageHelper.buildUsageAccessSettingsIntent()) }
                    )

                    PermissionRow(
                        title = "2. Display Over Other Apps",
                        description = "Shows Lock Shield over limited apps.",
                        granted = runtime.overlayGranted,
                        actionLabel = "Grant",
                        onAction = { context.startActivity(usageHelper.buildOverlaySettingsIntent()) }
                    )

                    PermissionRow(
                        title = "3. Local VPN Web Shield",
                        description = "Filters DNS UDP 53 locally (Zero HTTPS decryption).",
                        granted = runtime.vpnRunning,
                        actionLabel = if (runtime.vpnRunning) "Pause VPN" else "Enable VPN",
                        onAction = { onToggleVpn(!runtime.vpnRunning) }
                    )

                    PermissionRow(
                        title = "4. Protection Notifications",
                        description = "Keeps monitor active on Android 13+.",
                        granted = usageHelper.hasNotificationPermission(),
                        actionLabel = "Allow",
                        onAction = onRequestNotifications
                    )

                    PermissionRow(
                        title = "5. Exempt from Battery Optimization",
                        description = "Prevents OEM battery killers from halting sync.",
                        granted = runtime.batteryUnoptimized,
                        actionLabel = if (runtime.batteryUnoptimized) "Exempted" else "Exempt",
                        onAction = { context.startActivity(usageHelper.buildBatteryOptimizationIntent()) }
                    )
                }
            }
        }

        // Optional Isolated Cloud Pairing Upgrade if currently LAN-only
        if (runtime.cloudSession == null) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Link Isolated Cloud Auto-Sync (Optional)",
                            style = MaterialTheme.typography.titleSmall,
                            color = FamilyGuardColors.PrimaryNavy,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedTextField(
                            value = cloudTokenInput,
                            onValueChange = { cloudTokenInput = it },
                            label = { Text("Paste FGCHILD30:... single-use pairing token") },
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 2
                        )
                        Button(
                            onClick = {
                                onManualCloudLink(cloudTokenInput)
                                cloudTokenInput = ""
                            },
                            enabled = (cloudTokenInput.trim().startsWith("FGCHILD30:") || cloudTokenInput.trim().startsWith("FGCHILD21:")) && !isClaiming,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (isClaiming) "Claiming Session..." else "Bind Isolated Child Cloud Identity")
                        }
                    }
                }
            }
        }

        item {
            MetricCard(
                title = "Local DNS Web Shield",
                value = "${runtime.dnsQueriesBlocked} Blocked / ${runtime.dnsQueriesIntercepted} DNS",
                subtitle = if (runtime.vpnRunning) {
                    "Local VPN TUN (10.0.0.2) intercepting UDP 53"
                } else {
                    "Tap Enable VPN above to start domain filtering"
                },
                freshnessTimestamp = "Live"
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onRequestSwitchRole,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = FamilyGuardColors.PrimaryNavy, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Switch Device Mode (Parent / Child · Guardian PIN)", color = FamilyGuardColors.PrimaryNavy)
                }

                OutlinedButton(
                    onClick = onRequestUnpair,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = FamilyGuardColors.ErrorText, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Unpair / Reset Child Device (Guardian PIN)", color = FamilyGuardColors.ErrorText)
                }

                TextButton(
                    onClick = onShowAbout,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("About ${IpLegalNotice.PRODUCT_NAME} & IP Notices", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(FamilyGuardColors.NeutralBackground, RoundedCornerShape(10.dp))
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (granted) FamilyGuardColors.StatusEnforcedText else FamilyGuardColors.WarningText,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FamilyGuardColors.PrimaryNavy)
            }
            Text(description, fontSize = 11.sp, color = FamilyGuardColors.SecondaryText)
        }
        Button(
            onClick = onAction,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            shape = RoundedCornerShape(8.dp)
        ) {
            Text(actionLabel, fontSize = 11.sp)
        }
    }
}

@Composable
fun ChildUsageScreen(stateStore: ChildOfflineStateStore) {
    val runtime by stateStore.state.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "Today's Real App Usage (${runtime.installedApps.size} installed apps)",
                style = MaterialTheme.typography.titleMedium,
                color = FamilyGuardColors.PrimaryNavy
            )
        }

        if (runtime.topAppsUsage.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)) {
                    Text(
                        text = if (runtime.usageStatsGranted) {
                            "No foreground app usage recorded yet today."
                        } else {
                            "Grant Usage Access permission on the Device Status tab to inspect app usage."
                        },
                        modifier = Modifier.padding(16.dp),
                        color = FamilyGuardColors.SecondaryText
                    )
                }
            }
        } else {
            items(runtime.topAppsUsage) { app ->
                val rule = runtime.policy.appRules.find { it.packageName == app.packageName }
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.appName, fontWeight = FontWeight.SemiBold, color = FamilyGuardColors.PrimaryNavy)
                            Text("${app.category} · ${app.packageName}", fontSize = 11.sp, color = FamilyGuardColors.MutedText)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${app.usedMinutesToday} min", fontWeight = FontWeight.Bold, color = FamilyGuardColors.AccentBlue)
                            if (rule?.blocked == true) {
                                Text("BLOCKED", fontSize = 10.sp, color = FamilyGuardColors.ErrorText, fontWeight = FontWeight.Bold)
                            } else if (rule?.dailyLimitMinutes != null) {
                                Text("Limit: ${rule.dailyLimitMinutes}m", fontSize = 11.sp, color = FamilyGuardColors.SecondaryText)
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Recent DNS Filter Events",
                style = MaterialTheme.typography.titleMedium,
                color = FamilyGuardColors.PrimaryNavy
            )
        }

        items(runtime.dnsEvents.take(15)) { evt ->
            Card(
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(evt.domain, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("${evt.reason} (${evt.category ?: "GENERAL"})", fontSize = 11.sp, color = FamilyGuardColors.SecondaryText)
                    }
                    Text(
                        text = evt.action,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (evt.action == "BLOCKED") FamilyGuardColors.ErrorText else FamilyGuardColors.StatusEnforcedText
                    )
                }
            }
        }
    }
}

@Composable
fun ChildHelpScreen(
    localIp: String?,
    cloudSession: ChildDeviceCloudSession?,
    localPolicyVersion: Int,
    provisioningMode: String,
    keystoreBacked: Boolean,
    onEnsureMonitor: () -> Unit,
    onShowAbout: () -> Unit
) {
    val cloudLinked = cloudSession != null
    val diagScope = rememberCoroutineScope()
    var isRunningDiag by remember { mutableStateOf(false) }
    var diagItems by remember { mutableStateOf<List<CloudDiagnosticCheckItem>>(emptyList()) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${IpLegalNotice.PRODUCT_NAME} v3.1 Secure Hybrid Guide", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                    Text("• Cloud Auto-Sync: ${if (cloudLinked) "ACTIVE (isolated deviceAuthUid + auto-refresh token)" else "Not linked (scan FGCHILD31 QR from Parent Mode or Web Console)"}", fontSize = 13.sp)
                    Text("• Encrypted LAN Endpoint: ${localIp ?: "Unavailable"}:${OfflineCryptoHelper.PEER_SYNC_PORT} (AES-256-GCM + Replay Guard + /reconcile)", fontSize = 13.sp)
                    Text("• Policy Trust: Asymmetric ECDSA P-256 + HMAC-SHA256 verification (ADR-003).", fontSize = 13.sp)
                    Text("• Provisioning Mode: $provisioningMode", fontSize = 13.sp)
                    Text("• Local Credential Storage: ${if (keystoreBacked) "AndroidKeyStore AES-256-GCM (isolated child store)" else "Private SharedPreferences"}", fontSize = 13.sp)
                    Text("• Anti-Tamper Unlock: Parent-signed one-time ECDSA P-256 tokens (FGUNLOCK1) with 5-attempt lockout.", fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onEnsureMonitor,
                            colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.AccentBlue)
                        ) {
                            Text("Restart Monitor")
                        }
                        OutlinedButton(onClick = onShowAbout) {
                            Text("About & IP Notices")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            isRunningDiag = true
                            diagScope.launch {
                                diagItems = CloudSyncClient.runLiveAuthAndSyncDiagnostic(
                                    childSession = cloudSession,
                                    localPolicyVersion = localPolicyVersion
                                )
                                isRunningDiag = false
                            }
                        },
                        enabled = !isRunningDiag,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isRunningDiag) "Running Live Firebase Auth & Sync Check..." else "Run Live Auth & Cloud Sync Diagnostic")
                    }
                    if (diagItems.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(FamilyGuardColors.NeutralBackground, RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Live 5-Point Firebase Auth & Sync Diagnostics",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = FamilyGuardColors.PrimaryNavy
                            )
                            diagItems.forEach { item ->
                                val badgeColor = when (item.status) {
                                    "PASS" -> FamilyGuardColors.StatusEnforcedText
                                    "WARN" -> FamilyGuardColors.WarningText
                                    else -> FamilyGuardColors.ErrorText
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("[${item.status}] ${item.label}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = badgeColor)
                                    Text(item.detail, fontSize = 11.sp, color = FamilyGuardColors.BodyText)
                                    if (item.fixHint.isNotBlank()) {
                                        Text("Fix: ${item.fixHint}", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = FamilyGuardColors.AccentBlue)
                                    }
                                }
                            }
                        }
                    }
                    Text(IpLegalNotice.COPYRIGHT_LINE, fontSize = 11.sp, color = FamilyGuardColors.MutedText)
                }
            }
        }
    }
}

@Composable
fun ChildPrivacyScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = FamilyGuardColors.AccentBlue)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("DPDP Act 2023 & Zero TLS Decryption", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                }
                Text("• FamilyGuard inspects only domain lookups (UDP port 53 DNS) locally on your device.", fontSize = 13.sp)
                Text("• It NEVER installs root certificates or decrypts HTTPS traffic, messages, or passwords.", fontSize = 13.sp)
                Text("• This Child phone holds only its own isolated device credential — never the parent's account token.", fontSize = 13.sp)
                Text("• Local LAN synchronization is encrypted with AES-256-GCM and replay-protected.", fontSize = 13.sp)
                Text("• Emergency calls remain accessible even during Bedtime or Instant Lock.", fontSize = 13.sp)
            }
        }
    }
}
