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
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflinePolicySnapshot
import com.familyguard.core.offline.PairingInvitePayload
import com.familyguard.core.theme.FamilyGuardColors
import com.familyguard.core.theme.FamilyGuardTheme

@Composable
fun ChildAppRoot() {
    val context = LocalContext.current
    val stateStore = remember { ChildOfflineStateStore.getInstance(context) }
    val usageHelper = remember { UsageMonitorHelper(context) }
    val runtimeState by stateStore.state.collectAsState()

    var currentRoute by remember { mutableStateOf(ChildDestination.Status.route) }
    var showScanner by remember { mutableStateOf(false) }
    var scanMode by remember { mutableStateOf("AUTO") } // AUTO handles FG1 (pair) or FGP1 (policy)
    var statusBanner by remember { mutableStateOf<String?>(null) }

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

    fun handleIncomingQrOrPayload(raw: String) {
        val trimmed = raw.trim()
        val invite = PairingInvitePayload.fromQrString(trimmed)
        if (invite != null) {
            stateStore.pairWithInvite(invite)
            ensureMonitorRunning()
            showScanner = false
            statusBanner = "Paired cleanly with ${invite.familyName}!"
            return
        }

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

    // Automatically launch background monitoring service once paired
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
                            // Deterministic fallback secret derived cleanly from PIN for manual pairing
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
                            onOpenPolicyQrScanner = {
                                scanMode = "POLICY"
                                showScanner = true
                            },
                            onDismissScanner = { showScanner = false },
                            onQrScanned = { handleIncomingQrOrPayload(it) },
                            onRequestNotifications = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            onStartMonitor = { ensureMonitorRunning() },
                            onToggleVpn = { startOrToggleVpn(it) },
                            onUnpair = {
                                startOrToggleVpn(false)
                                stateStore.unpair()
                            }
                        )
                        ChildDestination.Usage.route -> ChildUsageScreen(stateStore = stateStore)
                        ChildDestination.Help.route -> ChildHelpScreen(
                            localIp = runtimeState.localIpAddress,
                            onEnsureMonitor = { ensureMonitorRunning() }
                        )
                        ChildDestination.Privacy.route -> ChildPrivacyScreen()
                    }
                }
            }
        }
    }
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
    var childNameInput by remember { mutableStateOf("Arjun's Phone") }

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
                        text = "Pair Child Phone (Offline Mode)",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Scan the QR code displayed in the Parent app, or enter the pairing code to begin protected monitoring.",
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
                    Text("Scan Parent Pairing QR", fontWeight = FontWeight.Bold)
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
                        text = "Alternative: Manual 6-Digit Pairing Code",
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
                        Text("Pair with 6-Digit Code")
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    OutlinedTextField(
                        value = manualText,
                        onValueChange = { manualText = it },
                        label = { Text("Or Paste Full Pairing Token (FG1:...)") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 2
                    )
                    OutlinedButton(
                        onClick = { onManualPayload(manualText) },
                        enabled = manualText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Import Pairing Payload")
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
    onRequestNotifications: () -> Unit,
    onStartMonitor: () -> Unit,
    onToggleVpn: (Boolean) -> Unit,
    onUnpair: () -> Unit
) {
    val context = LocalContext.current
    val runtime by stateStore.state.collectAsState()
    val policy = runtime.policy

    val allCorePermissionsReady = runtime.usageStatsGranted && runtime.overlayGranted && runtime.vpnPrepared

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
                        Column {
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

                    Text(
                        text = "LAN Peer Endpoint: ${runtime.localIpAddress ?: "Connect to Wi-Fi/Hotspot"}:${OfflineCryptoHelper.PEER_SYNC_PORT}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = FamilyGuardColors.AccentBlue
                    )

                    Text(
                        text = runtime.lastSyncMessage,
                        fontSize = 11.sp,
                        color = FamilyGuardColors.MutedText
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onOpenPolicyQrScanner,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Scan Policy QR", fontSize = 12.sp)
                        }

                        OutlinedButton(
                            onClick = onStartMonitor,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(if (runtime.monitorRunning) "Monitor Active" else "Start Monitor", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Daily Screen Time Progress
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Daily Screen Time Budget",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    UsageProgressBar(
                        usedMinutes = runtime.todayTotalUsedMinutes,
                        limitMinutes = policy.dailyTotalLimitMinutes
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

        // OS Permission Checklist for Physical Android Testing
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Required Android Permissions (Physical Phone Setup)",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )

                    PermissionRow(
                        title = "1. Usage Access (PACKAGE_USAGE_STATS)",
                        description = "Reads foreground app usage for daily quotas & block overlays.",
                        granted = runtime.usageStatsGranted,
                        actionLabel = "Open Usage Settings",
                        onAction = { context.startActivity(usageHelper.buildUsageAccessSettingsIntent()) }
                    )

                    PermissionRow(
                        title = "2. Display Over Other Apps",
                        description = "Allows launching the Lock Shield over paused apps.",
                        granted = runtime.overlayGranted,
                        actionLabel = "Grant Overlay",
                        onAction = { context.startActivity(usageHelper.buildOverlaySettingsIntent()) }
                    )

                    PermissionRow(
                        title = "3. Local VPN Web Shield",
                        description = "Filters DNS UDP 53 locally (Zero TLS/HTTPS decryption).",
                        granted = runtime.vpnRunning,
                        actionLabel = if (runtime.vpnRunning) "Pause VPN" else "Enable VPN",
                        onAction = { onToggleVpn(!runtime.vpnRunning) }
                    )

                    PermissionRow(
                        title = "4. Protection Notifications",
                        description = "Keeps background monitor reliable across battery savers.",
                        granted = usageHelper.hasNotificationPermission(),
                        actionLabel = "Allow Notifications",
                        onAction = onRequestNotifications
                    )
                }
            }
        }

        // DNS Web Shield Live Telemetry Card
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
                onClick = onUnpair,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Unpair / Reset Child Device", color = FamilyGuardColors.ErrorText)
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
                text = "Today's Real App Usage (UsageStatsManager)",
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
                            Text(app.packageName, fontSize = 11.sp, color = FamilyGuardColors.MutedText)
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
fun ChildHelpScreen(localIp: String?, onEnsureMonitor: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Two-Phone Offline Testing Guide", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                Text("1. Connect both Parent & Child phones to the same Wi-Fi or mobile hotspot.", fontSize = 13.sp)
                Text("2. On Parent phone (Devices tab), select this phone or enter LAN IP: ${localIp ?: "Unavailable"}:${OfflineCryptoHelper.PEER_SYNC_PORT}.", fontSize = 13.sp)
                Text("3. If Wi-Fi discovery is blocked, tap 'Scan Policy QR' on Device Status and scan the Parent's Policy QR.", fontSize = 13.sp)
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
                    Text("Transparency & Zero TLS Decryption", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                }
                Text(
                    "• FamilyGuard inspects only domain lookups (UDP port 53 DNS) locally on your device.",
                    fontSize = 13.sp
                )
                Text(
                    "• It NEVER installs root certificates or decrypts HTTPS messages, banking pages, or personal chats.",
                    fontSize = 13.sp
                )
                Text(
                    "• All policies and pairing keys remain encrypted on-device in Android Keystore.",
                    fontSize = 13.sp
                )
            }
        }
    }
}
