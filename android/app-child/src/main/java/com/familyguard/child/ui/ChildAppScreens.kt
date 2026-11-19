package com.familyguard.child.ui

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
import androidx.compose.material.icons.filled.Lock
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
import com.familyguard.child.filtering.VpnFilterService
import com.familyguard.child.offline.ChildOfflineStateStore
import com.familyguard.child.service.GuardianMonitorService
import com.familyguard.child.ui.navigation.ChildDestination
import com.familyguard.child.ui.navigation.ChildTopBar
import com.familyguard.child.ui.navigation.FamilyGuardChildBottomNav
import com.familyguard.child.usage.UsageMonitorHelper
import com.familyguard.core.components.EnforcementStatus
import com.familyguard.core.components.MetricCard
import com.familyguard.core.components.StatusChip
import com.familyguard.core.components.UsageProgressBar
import com.familyguard.core.offline.CloudSyncSession
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflinePolicySnapshot
import com.familyguard.core.offline.PairingInvitePayload
import com.familyguard.core.theme.FamilyGuardColors
import com.familyguard.core.theme.FamilyGuardTheme

private enum class ProtectedChildAction(val label: String) {
    PAUSE_VPN("Pause Local VPN Shield"),
    STOP_MONITOR("Stop Protection Monitor"),
    UNPAIR_DEVICE("Unpair / Reset Child Device")
}

@Composable
fun ChildAppRoot() {
    val context = LocalContext.current
    val stateStore = remember { ChildOfflineStateStore.getInstance(context) }
    val usageHelper = remember { UsageMonitorHelper(context) }
    val runtimeState by stateStore.state.collectAsState()

    var currentRoute by remember { mutableStateOf(ChildDestination.Status.route) }
    var showScanner by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var pendingPinAction by remember { mutableStateOf<ProtectedChildAction?>(null) }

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
            statusBanner = "Guardian monitor stopped by verified Guardian PIN."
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

    fun executeProtectedAction(action: ProtectedChildAction) {
        when (action) {
            ProtectedChildAction.PAUSE_VPN -> startOrToggleVpn(false)
            ProtectedChildAction.STOP_MONITOR -> stopMonitorNow()
            ProtectedChildAction.UNPAIR_DEVICE -> {
                startOrToggleVpn(false)
                stopMonitorNow()
                stateStore.unpair("Unpaired by verified Guardian PIN")
            }
        }
    }

    fun requestProtectedAction(action: ProtectedChildAction) {
        if (stateStore.hasGuardianPin()) {
            pendingPinAction = action
        } else {
            executeProtectedAction(action)
        }
    }

    fun handleIncomingQrOrPayload(raw: String) {
        val trimmed = raw.trim()

        // 1. Hybrid Cloud Sync Token (FGCLOUD2:...) from Web Live Cloud Console
        val cloudSession = CloudSyncSession.fromCloudQrString(trimmed)
        if (cloudSession != null) {
            stateStore.applyCloudSession(cloudSession)
            ensureMonitorRunning()
            showScanner = false
            statusBanner = "Linked to Cloud Sync (${cloudSession.familyName} • ${cloudSession.childName})!"
            return
        }

        // 2. Offline LAN Pairing Invite (FG1:...) from Parent APK
        val invite = PairingInvitePayload.fromQrString(trimmed)
        if (invite != null) {
            stateStore.pairWithInvite(invite)
            ensureMonitorRunning()
            showScanner = false
            statusBanner = "Paired cleanly with ${invite.familyName}!"
            return
        }

        // 3. Offline Signed Policy QR (FGP1:...)
        val secret = runtimeState.pairedIdentity?.hmacSecretHex
        if (secret != null && trimmed.startsWith("FGP1:")) {
            val policy = OfflinePolicySnapshot.fromSignedQrString(trimmed, secret)
            if (policy != null) {
                stateStore.applyPolicy(policy, "Offline Policy QR Scan")
                if (policy.vpnFilterEnabled) {
                    startOrToggleVpn(true)
                }
                showScanner = false
                statusBanner = "Policy v${policy.version} verified & enforced via QR!"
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
                        statusBanner = statusBanner,
                        onOpenScanner = { showScanner = true },
                        onDismissScanner = { showScanner = false },
                        onQrScanned = { handleIncomingQrOrPayload(it) },
                        onManualPayload = { handleIncomingQrOrPayload(it) },
                        onManualPinPair = { pin, childName ->
                            val derivedSecret = OfflineCryptoHelper.sha256Hex("FG-OFFLINE-PIN-$pin")
                            stateStore.pairWithManualCode(pin, derivedSecret, childName)
                            ensureMonitorRunning()
                            statusBanner = "Paired via manual 6-digit PIN ($pin)."
                        }
                    )
                } else {
                    when (currentRoute) {
                        ChildDestination.Status.route -> ChildStatusDashboardScreen(
                            stateStore = stateStore,
                            usageHelper = usageHelper,
                            showScanner = showScanner,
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
                            onRequestStopMonitor = { requestProtectedAction(ProtectedChildAction.STOP_MONITOR) },
                            onToggleVpn = { enable ->
                                if (enable) {
                                    startOrToggleVpn(true)
                                } else {
                                    requestProtectedAction(ProtectedChildAction.PAUSE_VPN)
                                }
                            },
                            onRequestUnpair = { requestProtectedAction(ProtectedChildAction.UNPAIR_DEVICE) }
                        )
                        ChildDestination.Usage.route -> ChildUsageScreen(stateStore = stateStore)
                        ChildDestination.Help.route -> ChildHelpScreen(
                            localIp = runtimeState.localIpAddress,
                            cloudLinked = runtimeState.cloudSession != null,
                            onEnsureMonitor = { ensureMonitorRunning() }
                        )
                        ChildDestination.Privacy.route -> ChildPrivacyScreen()
                    }
                }
            }
        }

        // Anti-Tamper Guardian PIN Challenge Dialog
        val targetAction = pendingPinAction
        if (targetAction != null) {
            GuardianPinChallengeDialog(
                actionLabel = targetAction.label,
                onDismiss = { pendingPinAction = null },
                onVerify = { pin ->
                    val ok = stateStore.verifyGuardianPin(pin)
                    if (ok) {
                        pendingPinAction = null
                        executeProtectedAction(targetAction)
                    } else {
                        stateStore.recordTamperAlert(
                            action = "CHILD_PIN_FAILED",
                            details = "Failed Guardian PIN attempt trying to: ${targetAction.label}",
                            severity = "CRITICAL"
                        )
                    }
                    ok
                }
            )
        }
    }
}

@Composable
private fun GuardianPinChallengeDialog(
    actionLabel: String,
    onDismiss: () -> Unit,
    onVerify: (String) -> Boolean
) {
    var pinInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = FamilyGuardColors.ErrorText)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Guardian PIN Required", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter the 4–6 digit Guardian anti-tamper PIN to authorize: $actionLabel",
                    fontSize = 13.sp,
                    color = FamilyGuardColors.SecondaryText
                )
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = {
                        pinInput = it.filter { ch -> ch.isDigit() }.take(6)
                        errorMsg = null
                    },
                    label = { Text("Guardian PIN") },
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
                    if (!onVerify(pinInput)) {
                        errorMsg = "Incorrect Guardian PIN. Alert logged for parent."
                        pinInput = ""
                    }
                },
                enabled = pinInput.length >= 4
            ) {
                Text("Verify PIN")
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
    statusBanner: String?,
    onOpenScanner: () -> Unit,
    onDismissScanner: () -> Unit,
    onQrScanned: (String) -> Unit,
    onManualPayload: (String) -> Unit,
    onManualPinPair: (pin: String, childName: String) -> Unit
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
                        text = "Pair Child Phone (v2.0 Hybrid)",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Scan the Cloud Sync QR from the Web Console, OR scan/enter the Offline LAN QR / 6-digit PIN from the Parent app.",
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.AccentBlue)
                ) {
                    Icon(Icons.Default.Search, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Scan Parent or Cloud Sync QR", fontWeight = FontWeight.Bold)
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
                        text = "Alternative: Manual 6-Digit Code or Cloud Token",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    OutlinedTextField(
                        value = childNameInput,
                        onValueChange = { childNameInput = it },
                        label = { Text("Device Label") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.filter { ch -> ch.isDigit() }.take(6) },
                        label = { Text("6-Digit Code from Parent App") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        onClick = { onManualPinPair(pinInput, childNameInput) },
                        enabled = pinInput.length == 6,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Pair Offline with 6-Digit Code")
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    OutlinedTextField(
                        value = manualText,
                        onValueChange = { manualText = it },
                        label = { Text("Paste Cloud Token (FGCLOUD2:...) or LAN Token (FG1:...)") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 2
                    )
                    OutlinedButton(
                        onClick = { onManualPayload(manualText) },
                        enabled = manualText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Import Cloud / LAN Token")
                    }
                }
            }
        }
    }
}

@Composable
fun ChildStatusDashboardScreen(
    stateStore: ChildOfflineStateStore,
    usageHelper: UsageMonitorHelper,
    showScanner: Boolean,
    statusBanner: String?,
    onOpenPolicyQrScanner: () -> Unit,
    onDismissScanner: () -> Unit,
    onQrScanned: (String) -> Unit,
    onManualCloudLink: (String) -> Unit,
    onRequestNotifications: () -> Unit,
    onStartMonitor: () -> Unit,
    onRequestStopMonitor: () -> Unit,
    onToggleVpn: (Boolean) -> Unit,
    onRequestUnpair: () -> Unit
) {
    val context = LocalContext.current
    val runtime by stateStore.state.collectAsState()
    val policy = runtime.policy
    var cloudTokenInput by remember { mutableStateOf("") }

    val allCorePermissionsReady = runtime.usageStatsGranted && runtime.overlayGranted && runtime.vpnPrepared
    val remainingBonus = stateStore.getRemainingBonusMinutes("")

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
                                text = "Child: ${runtime.pairedIdentity?.childName} • Policy v${policy.version}",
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

                    val transportLabel = if (runtime.cloudSession != null) {
                        "Hybrid Cloud + LAN Auto-Sync (25s)"
                    } else {
                        "Offline LAN Peer: ${runtime.localIpAddress ?: "Wi-Fi/Hotspot"}:${OfflineCryptoHelper.PEER_SYNC_PORT}"
                    }
                    Text(
                        text = transportLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FamilyGuardColors.AccentBlue
                    )

                    Text(
                        text = "${runtime.lastSyncMessage} • ${runtime.installedApps.size} apps indexed",
                        fontSize = 11.sp,
                        color = FamilyGuardColors.MutedText
                    )

                    if (stateStore.hasGuardianPin()) {
                        Text(
                            text = "Anti-Tamper Guardian PIN Gate: ACTIVE",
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
                            text = "Bedtime Curfew: Weekdays ${policy.bedtimeWeekdayStart}–${policy.bedtimeWeekdayEnd} • Weekends ${policy.bedtimeWeekendStart}–${policy.bedtimeWeekendEnd}",
                            fontSize = 12.sp,
                            color = FamilyGuardColors.SecondaryText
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
                        description = "Prevents MIUI/vivo from killing background auto-sync.",
                        granted = runtime.batteryUnoptimized,
                        actionLabel = if (runtime.batteryUnoptimized) "Exempted" else "Exempt",
                        onAction = { context.startActivity(usageHelper.buildBatteryOptimizationIntent()) }
                    )
                }
            }
        }

        // Optional Cloud Link Upgrade if currently LAN-only
        if (runtime.cloudSession == null) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Link to Web Cloud Sync (Optional)",
                            style = MaterialTheme.typography.titleSmall,
                            color = FamilyGuardColors.PrimaryNavy,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedTextField(
                            value = cloudTokenInput,
                            onValueChange = { cloudTokenInput = it },
                            label = { Text("Paste FGCLOUD2:... token from Web Console") },
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 2
                        )
                        Button(
                            onClick = {
                                onManualCloudLink(cloudTokenInput)
                                cloudTokenInput = ""
                            },
                            enabled = cloudTokenInput.trim().startsWith("FGCLOUD2:"),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Enable Hybrid Cloud Auto-Sync")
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
            OutlinedButton(
                onClick = onRequestUnpair,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = FamilyGuardColors.ErrorText, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Unpair / Reset Child Device (Guardian PIN)", color = FamilyGuardColors.ErrorText)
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
                            Text("${app.category} • ${app.packageName}", fontSize = 11.sp, color = FamilyGuardColors.MutedText)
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
fun ChildHelpScreen(localIp: String?, cloudLinked: Boolean, onEnsureMonitor: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("v2.0 Hybrid Cloud + LAN Guide", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                Text("• Cloud Auto-Sync: ${if (cloudLinked) "ACTIVE (syncing every 25s over HTTPS)" else "Not linked (scan FGCLOUD2 QR from Web Console for cellular sync)"}", fontSize = 13.sp)
                Text("• Offline LAN Endpoint: ${localIp ?: "Unavailable"}:${OfflineCryptoHelper.PEER_SYNC_PORT}", fontSize = 13.sp)
                Text("• Anti-Tamper PIN: Unpair, Stop Monitor, and Pause VPN require the Parent's Guardian PIN.", fontSize = 13.sp)
                Button(onClick = onEnsureMonitor) {
                    Text("Restart Protection Service")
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
                Text("• It NEVER installs root certificates or decrypts HTTPS messages, banking pages, or personal chats.", fontSize = 13.sp)
                Text("• Only launchable app labels, screen time, battery level, and security audit alerts are synced to your parent.", fontSize = 13.sp)
            }
        }
    }
}
