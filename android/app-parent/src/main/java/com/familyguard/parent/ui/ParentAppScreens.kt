package com.familyguard.parent.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.familyguard.core.components.EmptyStateView
import com.familyguard.core.components.EnforcementStatus
import com.familyguard.core.components.MetricCard
import com.familyguard.core.components.StatusChip
import com.familyguard.core.components.UsageProgressBar
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflineExtraTimeRequest
import com.familyguard.core.offline.QrCodeGenerator
import com.familyguard.core.theme.FamilyGuardColors
import com.familyguard.core.theme.FamilyGuardTheme
import com.familyguard.parent.offline.DiscoveredChildPeer
import com.familyguard.parent.offline.OfflinePeerSyncClient
import com.familyguard.parent.offline.ParentAppUiState
import com.familyguard.parent.offline.ParentOfflineStateStore
import com.familyguard.parent.ui.navigation.FamilyGuardParentBottomNav
import com.familyguard.parent.ui.navigation.ParentDestination
import com.familyguard.parent.ui.navigation.ParentTopBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ParentAppRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stateStore = remember { ParentOfflineStateStore.getInstance(context) }
    val syncClient = remember { OfflinePeerSyncClient(context) }

    val uiState by stateStore.state.collectAsState()
    val discoveredPeers by syncClient.discoveredPeers.collectAsState()
    val isDiscovering by syncClient.isDiscovering.collectAsState()

    var currentDestination by remember { mutableStateOf<ParentDestination>(ParentDestination.Home) }
    var isSyncing by remember { mutableStateOf(false) }
    var showPolicyQrDialog by remember { mutableStateOf(false) }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        stateStore.refreshLocalIpAsync()
        try {
            syncClient.startDiscovery()
        } catch (_: Throwable) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                delay(350L)
                try {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } catch (_: Throwable) {
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            syncClient.stopDiscovery()
        }
    }

    fun syncNow(pushPolicy: Boolean = true, pullTelemetry: Boolean = true) {
        val host = uiState.childHostIp
        val port = uiState.childPort
        if (host.isBlank()) {
            stateStore.setSyncStatus("Connect Child phone on the Devices tab first (or use Policy QR).", isError = true)
            return
        }
        scope.launch {
            isSyncing = true
            try {
                if (pushPolicy) {
                    val pushRes = syncClient.pushPolicyToChild(
                        hostIp = host,
                        port = port,
                        policy = uiState.policy,
                        hmacSecretHex = uiState.invite.hmacSecretHex
                    )
                    if (pushRes.success) {
                        stateStore.markPolicySynced(pushRes.appliedVersion, pushRes.message)
                    } else {
                        stateStore.setSyncStatus(pushRes.message, isError = true)
                    }
                }
                if (pullTelemetry) {
                    val telRes = syncClient.fetchTelemetryFromChild(
                        hostIp = host,
                        port = port,
                        hmacSecretHex = uiState.invite.hmacSecretHex
                    )
                    if (telRes.success && telRes.telemetry != null) {
                        stateStore.updateTelemetry(telRes.telemetry, telRes.message)
                    } else if (!pushPolicy) {
                        stateStore.setSyncStatus(telRes.message, isError = true)
                    }
                }
            } finally {
                isSyncing = false
            }
        }
    }

    fun connectPeerAndSync(host: String, port: Int) {
        stateStore.setChildEndpoint(host, port)
        scope.launch {
            isSyncing = true
            try {
                val ping = syncClient.pingChild(host, port)
                if (!ping.success) {
                    stateStore.setSyncStatus("Cannot reach $host:$port (${ping.error})", isError = true)
                    return@launch
                }
                if (!ping.paired) {
                    stateStore.setSyncStatus("Reached ${ping.childName} at $host:$port — pair the Child phone using QR or 6-digit PIN first.", isError = true)
                    return@launch
                }
                val pushRes = syncClient.pushPolicyToChild(
                    hostIp = host,
                    port = port,
                    policy = stateStore.state.value.policy,
                    hmacSecretHex = stateStore.state.value.invite.hmacSecretHex
                )
                if (pushRes.success) {
                    stateStore.markPolicySynced(pushRes.appliedVersion, pushRes.message)
                } else {
                    stateStore.setSyncStatus(pushRes.message, isError = true)
                }
                val telRes = syncClient.fetchTelemetryFromChild(
                    hostIp = host,
                    port = port,
                    hmacSecretHex = stateStore.state.value.invite.hmacSecretHex
                )
                if (telRes.success && telRes.telemetry != null) {
                    stateStore.updateTelemetry(telRes.telemetry, telRes.message)
                }
            } finally {
                isSyncing = false
            }
        }
    }

    fun handleExtraTimeDecision(req: OfflineExtraTimeRequest, approved: Boolean, minutes: Int) {
        stateStore.recordLocalExtraTimeGrant(req, approved, minutes)
        val host = uiState.childHostIp
        if (host.isNotBlank()) {
            scope.launch {
                isSyncing = true
                try {
                    val res = syncClient.sendExtraTimeDecision(
                        hostIp = host,
                        port = uiState.childPort,
                        requestId = req.requestId,
                        approved = approved,
                        packageName = req.packageName,
                        minutesGranted = minutes,
                        hmacSecretHex = uiState.invite.hmacSecretHex
                    )
                    stateStore.setSyncStatus(res.message, isError = !res.success)
                } finally {
                    isSyncing = false
                }
            }
        }
    }

    val pendingCount = uiState.telemetry?.pendingRequests?.count { it.status == "PENDING" } ?: 0

    FamilyGuardTheme {
        Scaffold(
            containerColor = FamilyGuardColors.NeutralBackground,
            topBar = {
                ParentTopBar(
                    title = "FamilyGuard • ${currentDestination.title}",
                    selectedChildName = uiState.childName,
                    onNotificationClick = { currentDestination = ParentDestination.Requests }
                )
            },
            bottomBar = {
                FamilyGuardParentBottomNav(
                    currentRoute = currentDestination.route,
                    pendingRequestsCount = pendingCount,
                    onNavigate = { currentDestination = it }
                )
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                when (currentDestination) {
                    ParentDestination.Home -> ParentHomeScreen(
                        uiState = uiState,
                        isSyncing = isSyncing,
                        onSyncNow = { syncNow(pushPolicy = true, pullTelemetry = true) },
                        onToggleInstantLock = { locked ->
                            stateStore.toggleInstantLock(locked)
                            if (uiState.childHostIp.isNotBlank()) {
                                syncNow(pushPolicy = true, pullTelemetry = true)
                            }
                        },
                        onGoToDevices = { currentDestination = ParentDestination.Devices },
                        onGoToRules = { currentDestination = ParentDestination.Rules }
                    )

                    ParentDestination.Devices -> ParentDevicesScreen(
                        uiState = uiState,
                        discoveredPeers = discoveredPeers,
                        isDiscovering = isDiscovering,
                        isSyncing = isSyncing,
                        onRegenerateInvite = { stateStore.regeneratePairingInvite() },
                        onRefreshDiscovery = {
                            syncClient.stopDiscovery()
                            syncClient.startDiscovery()
                        },
                        onConnectPeer = { host, port -> connectPeerAndSync(host, port) }
                    )

                    ParentDestination.Rules -> ParentRulesScreen(
                        uiState = uiState,
                        isSyncing = isSyncing,
                        onUpdateDailyLimit = { stateStore.updateDailyLimit(it) },
                        onUpsertAppRule = { pkg, name, mins, blocked ->
                            stateStore.upsertAppRule(pkg, name, "APP", mins, blocked)
                        },
                        onToggleVpnFilter = { stateStore.toggleVpnFilter(it) },
                        onToggleWebCategory = { cat, blk -> stateStore.toggleWebCategory(cat, blk) },
                        onAddBlockedDomain = { stateStore.addCustomBlockedDomain(it) },
                        onRemoveBlockedDomain = { stateStore.removeCustomBlockedDomain(it) },
                        onAddAllowedDomain = { stateStore.addCustomAllowedDomain(it) },
                        onRemoveAllowedDomain = { stateStore.removeCustomAllowedDomain(it) },
                        onPushPolicy = { syncNow(pushPolicy = true, pullTelemetry = true) },
                        onShowPolicyQr = { showPolicyQrDialog = true }
                    )

                    ParentDestination.Requests -> ParentRequestsScreen(
                        uiState = uiState,
                        isSyncing = isSyncing,
                        onRefresh = { syncNow(pushPolicy = false, pullTelemetry = true) },
                        onApprove = { req, mins -> handleExtraTimeDecision(req, true, mins) },
                        onReject = { req -> handleExtraTimeDecision(req, false, 0) }
                    )

                    ParentDestination.Settings -> ParentSettingsScreen(
                        uiState = uiState,
                        onUpdateNames = { fam, child -> stateStore.updateProfileNames(fam, child) },
                        onResetFamily = { stateStore.resetFamily() }
                    )
                }
            }
        }

        if (showPolicyQrDialog) {
            SignedPolicyQrDialog(
                uiState = uiState,
                onDismiss = { showPolicyQrDialog = false }
            )
        }
    }
}

@Composable
private fun ParentHomeScreen(
    uiState: ParentAppUiState,
    isSyncing: Boolean,
    onSyncNow: () -> Unit,
    onToggleInstantLock: (Boolean) -> Unit,
    onGoToDevices: () -> Unit,
    onGoToRules: () -> Unit
) {
    val tel = uiState.telemetry
    val policy = uiState.policy

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Sync & Device Health Header Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = uiState.childName,
                                style = MaterialTheme.typography.titleLarge,
                                color = FamilyGuardColors.PrimaryNavy,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (uiState.childHostIp.isNotBlank()) {
                                    "LAN Peer: ${uiState.childHostIp}:${uiState.childPort} • Policy v${policy.version}"
                                } else {
                                    "No Child IP linked yet • Policy v${policy.version}"
                                },
                                fontSize = 12.sp,
                                color = FamilyGuardColors.SecondaryText
                            )
                        }
                        StatusChip(status = uiState.enforcementStatus)
                    }

                    Text(
                        text = uiState.syncStatusMessage,
                        fontSize = 12.sp,
                        color = FamilyGuardColors.AccentBlue,
                        fontWeight = FontWeight.Medium
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onSyncNow,
                            enabled = !isSyncing,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.AccentBlue)
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isSyncing) "Syncing..." else "Sync Now", fontSize = 13.sp)
                        }

                        OutlinedButton(
                            onClick = onGoToDevices,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Pair / IP", fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        // Emergency Instant Lock Card
        item {
            val locked = policy.instantLockActive
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (locked) FamilyGuardColors.ErrorSurface else FamilyGuardColors.PrimaryNavy
                )
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (locked) Icons.Default.Lock else Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = if (locked) FamilyGuardColors.ErrorText else Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (locked) "INSTANT LOCK IS ACTIVE" else "Guardian Instant Lock",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (locked) FamilyGuardColors.ErrorText else Color.White
                        )
                    }
                    Text(
                        text = if (locked) {
                            "Child phone is locked via Lock Shield overlay (emergency dialer always permitted)."
                        } else {
                            "Immediately lock the Child phone screen for dinner, homework, or bedtime."
                        },
                        fontSize = 12.sp,
                        color = if (locked) FamilyGuardColors.ErrorText else Color(0xFFCBD5E1)
                    )
                    Button(
                        onClick = { onToggleInstantLock(!locked) },
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (locked) FamilyGuardColors.SuccessText else FamilyGuardColors.ErrorText
                        )
                    ) {
                        Text(
                            text = if (locked) "Unlock Child Phone Now" else "Lock Child Phone Instantly",
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }

        // Daily Screen Time & VPN Shield Metrics
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Daily Screen Time Budget",
                            style = MaterialTheme.typography.titleMedium,
                            color = FamilyGuardColors.PrimaryNavy
                        )
                        TextButton(onClick = onGoToRules) {
                            Text("Edit Rules")
                        }
                    }
                    UsageProgressBar(
                        usedMinutes = tel?.todayTotalUsedMinutes ?: 0,
                        limitMinutes = policy.dailyTotalLimitMinutes
                    )
                    if (tel != null) {
                        Text(
                            text = "Battery: ${tel.batteryPercent}% • Child Applied Policy: v${tel.appliedPolicyVersion}",
                            fontSize = 12.sp,
                            color = FamilyGuardColors.SecondaryText
                        )
                    }
                }
            }
        }

        item {
            MetricCard(
                title = "Local DNS Web Shield (Zero TLS Decryption)",
                value = if (tel != null) "${tel.dnsQueriesBlocked} Blocked / ${tel.dnsQueriesIntercepted} DNS" else "Awaiting Sync",
                subtitle = when {
                    tel == null -> "Connect Child phone on Devices tab and tap Sync Now"
                    tel.vpnRunning -> "VPN Filter ACTIVE on Child phone (${policy.customBlockedDomains.size} custom domains blocked)"
                    else -> "VPN Filter PAUSED — tap Enable VPN on Child phone"
                },
                freshnessTimestamp = if (uiState.lastSyncedAtMillis != null) "Synced via LAN" else "Not synced yet"
            )
        }

        // Permission Health Readout
        if (tel != null) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Child OS Permission Health (${tel.deviceName})",
                            style = MaterialTheme.typography.titleMedium,
                            color = FamilyGuardColors.PrimaryNavy
                        )
                        PermissionStatusLine("Usage Access (App Quotas)", tel.usageAccessGranted)
                        PermissionStatusLine("Display Over Apps (Lock Overlay)", tel.overlayGranted)
                        PermissionStatusLine("Local VPN Web Shield", tel.vpnRunning)
                    }
                }
            }

            if (tel.topAppsUsage.isNotEmpty()) {
                item {
                    Text(
                        text = "Child Real App Usage Today",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                }
                items(tel.topAppsUsage.take(6)) { app ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.appName, fontWeight = FontWeight.SemiBold, color = FamilyGuardColors.PrimaryNavy)
                                Text(app.packageName, fontSize = 11.sp, color = FamilyGuardColors.MutedText)
                            }
                            Text(
                                text = "${app.usedMinutesToday} min",
                                fontWeight = FontWeight.Bold,
                                color = FamilyGuardColors.AccentBlue
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusLine(label: String, granted: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(FamilyGuardColors.NeutralBackground, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp, color = FamilyGuardColors.BodyText)
        Text(
            text = if (granted) "GRANTED" else "MISSING",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (granted) FamilyGuardColors.StatusEnforcedText else FamilyGuardColors.ErrorText
        )
    }
}

@Composable
private fun ParentDevicesScreen(
    uiState: ParentAppUiState,
    discoveredPeers: List<DiscoveredChildPeer>,
    isDiscovering: Boolean,
    isSyncing: Boolean,
    onRegenerateInvite: () -> Unit,
    onRefreshDiscovery: () -> Unit,
    onConnectPeer: (hostIp: String, port: Int) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var manualIp by remember(uiState.childHostIp) { mutableStateOf(uiState.childHostIp) }
    var manualPort by remember(uiState.childPort) { mutableStateOf(uiState.childPort.toString()) }
    val qrString = remember(uiState.invite) { uiState.invite.toQrString() }
    val qrBitmap = remember(qrString) { QrCodeGenerator.generateQrBitmap(qrString, 560) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Pairing QR & 6-Digit PIN Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Pair Child Phone (Offline)",
                        style = MaterialTheme.typography.titleLarge,
                        color = FamilyGuardColors.PrimaryNavy,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Scan this QR code in the FamilyGuard Child app, OR type the 6-digit PIN below.",
                        fontSize = 12.sp,
                        color = FamilyGuardColors.SecondaryText
                    )

                    if (qrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .size(220.dp)
                                .border(2.dp, FamilyGuardColors.DividerBorder, RoundedCornerShape(12.dp))
                                .padding(8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = "Parent Pairing QR Code",
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    Text(
                        text = "6-Digit Pairing Code",
                        fontSize = 11.sp,
                        color = FamilyGuardColors.SecondaryText
                    )
                    Text(
                        text = uiState.invite.pairingCode,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 6.sp,
                        color = FamilyGuardColors.PrimaryNavy
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { clipboard.setText(AnnotatedString(qrString)) },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy FG1 Token", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onRegenerateInvite,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("New Code", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Auto-Discovered Child Devices via NsdManager
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Nearby Child Phones (Wi-Fi / Hotspot)",
                                style = MaterialTheme.typography.titleMedium,
                                color = FamilyGuardColors.PrimaryNavy
                            )
                            Text(
                                text = if (isDiscovering) "Scanning local network (_familyguard._tcp.)..." else "Discovery paused",
                                fontSize = 11.sp,
                                color = FamilyGuardColors.SecondaryText
                            )
                        }
                        TextButton(onClick = onRefreshDiscovery) {
                            Text("Rescan")
                        }
                    }

                    if (discoveredPeers.isEmpty()) {
                        Text(
                            text = "No Child peers auto-discovered yet. Ensure Child app is paired & running on the same Wi-Fi or mobile hotspot, or enter its IP below.",
                            fontSize = 12.sp,
                            color = FamilyGuardColors.MutedText
                        )
                    } else {
                        discoveredPeers.forEach { peer ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(FamilyGuardColors.NeutralBackground, RoundedCornerShape(10.dp))
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(peer.serviceName, fontWeight = FontWeight.SemiBold, color = FamilyGuardColors.PrimaryNavy)
                                    Text("${peer.hostIp}:${peer.port}", fontSize = 12.sp, color = FamilyGuardColors.AccentBlue)
                                }
                                Button(
                                    onClick = { onConnectPeer(peer.hostIp, peer.port) },
                                    enabled = !isSyncing,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text("Connect & Sync", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Manual IP Fallback
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Manual LAN IP Connection",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    Text(
                        text = "Check the Child app's 'LAN Peer Endpoint' line (e.g., 192.168.43.101:8765) and enter it here.",
                        fontSize = 12.sp,
                        color = FamilyGuardColors.SecondaryText
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = manualIp,
                            onValueChange = { manualIp = it },
                            label = { Text("Child IP Address") },
                            placeholder = { Text("192.168.1.42") },
                            modifier = Modifier.weight(2f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = manualPort,
                            onValueChange = { manualPort = it.filter { ch -> ch.isDigit() }.take(5) },
                            label = { Text("Port") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Button(
                        onClick = {
                            val port = manualPort.toIntOrNull() ?: OfflineCryptoHelper.PEER_SYNC_PORT
                            onConnectPeer(manualIp, port)
                        },
                        enabled = manualIp.isNotBlank() && !isSyncing,
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Test Ping & Sync Now")
                    }
                }
            }
        }
    }
}

@Composable
private fun ParentRulesScreen(
    uiState: ParentAppUiState,
    isSyncing: Boolean,
    onUpdateDailyLimit: (Int) -> Unit,
    onUpsertAppRule: (packageName: String, appName: String, limitMinutes: Int?, blocked: Boolean) -> Unit,
    onToggleVpnFilter: (Boolean) -> Unit,
    onToggleWebCategory: (String, Boolean) -> Unit,
    onAddBlockedDomain: (String) -> Unit,
    onRemoveBlockedDomain: (String) -> Unit,
    onAddAllowedDomain: (String) -> Unit,
    onRemoveAllowedDomain: (String) -> Unit,
    onPushPolicy: () -> Unit,
    onShowPolicyQr: () -> Unit
) {
    val policy = uiState.policy
    var dailySlider by remember(policy.dailyTotalLimitMinutes) {
        mutableFloatStateOf(policy.dailyTotalLimitMinutes.toFloat())
    }
    var customPkg by remember { mutableStateOf("") }
    var customAppLabel by remember { mutableStateOf("") }
    var customLimitInput by remember { mutableStateOf("15") }
    var domainBlockInput by remember { mutableStateOf("") }
    var domainAllowInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Sticky Sync Action Bar
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.AccentBlueSubtle)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Policy Draft v${policy.version}",
                                fontWeight = FontWeight.Bold,
                                color = FamilyGuardColors.PrimaryNavy
                            )
                            Text(
                                text = "Child applied: v${uiState.lastAppliedChildVersion}",
                                fontSize = 11.sp,
                                color = FamilyGuardColors.SecondaryText
                            )
                        }
                        StatusChip(status = uiState.enforcementStatus)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onPushPolicy,
                            enabled = !isSyncing,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.AccentBlue)
                        ) {
                            Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Push via Wi-Fi", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onShowPolicyQr,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Policy QR", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Daily Screen Time Slider
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Daily Device Limit", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                        Text("${dailySlider.toInt()} min / day", fontWeight = FontWeight.Bold, color = FamilyGuardColors.AccentBlue)
                    }
                    Slider(
                        value = dailySlider,
                        onValueChange = { dailySlider = it },
                        valueRange = 15f..360f,
                        steps = 22,
                        onValueChangeFinished = { onUpdateDailyLimit(dailySlider.toInt()) }
                    )
                }
            }
        }

        // App Limits & Presets
        item {
            Text(
                text = "App Quotas & Instant App Blocks",
                style = MaterialTheme.typography.titleMedium,
                color = FamilyGuardColors.PrimaryNavy
            )
        }

        items(policy.appRules) { rule ->
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rule.appName, fontWeight = FontWeight.SemiBold, color = FamilyGuardColors.PrimaryNavy)
                            Text(rule.packageName, fontSize = 11.sp, color = FamilyGuardColors.MutedText)
                        }
                        val badgeText = when {
                            rule.blocked -> "BLOCKED"
                            rule.dailyLimitMinutes != null -> "${rule.dailyLimitMinutes}m / day"
                            else -> "Allowed"
                        }
                        Text(
                            text = badgeText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (rule.blocked) FamilyGuardColors.ErrorText else FamilyGuardColors.AccentBlue
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { onUpsertAppRule(rule.packageName, rule.appName, 1, false) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("1m Test", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { onUpsertAppRule(rule.packageName, rule.appName, 30, false) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("30m", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { onUpsertAppRule(rule.packageName, rule.appName, null, false) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Allow", fontSize = 11.sp)
                        }
                        Button(
                            onClick = { onUpsertAppRule(rule.packageName, rule.appName, rule.dailyLimitMinutes, !rule.blocked) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (rule.blocked) FamilyGuardColors.SuccessText else FamilyGuardColors.ErrorText
                            )
                        ) {
                            Text(if (rule.blocked) "Unblock" else "Block", fontSize = 11.sp, color = Color.White)
                        }
                    }
                }
            }
        }

        // Add Custom App Package Rule
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Add Custom Android Package Rule", fontWeight = FontWeight.SemiBold, color = FamilyGuardColors.PrimaryNavy)
                    OutlinedTextField(
                        value = customPkg,
                        onValueChange = { customPkg = it },
                        label = { Text("Package Name (e.g. com.whatsapp)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customAppLabel,
                            onValueChange = { customAppLabel = it },
                            label = { Text("App Name") },
                            modifier = Modifier.weight(2f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = customLimitInput,
                            onValueChange = { customLimitInput = it.filter { ch -> ch.isDigit() }.take(3) },
                            label = { Text("Min/day") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                onUpsertAppRule(customPkg, customAppLabel, customLimitInput.toIntOrNull() ?: 15, false)
                                customPkg = ""
                                customAppLabel = ""
                            },
                            enabled = customPkg.contains("."),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Save Quota")
                        }
                        OutlinedButton(
                            onClick = {
                                onUpsertAppRule(customPkg, customAppLabel, null, true)
                                customPkg = ""
                                customAppLabel = ""
                            },
                            enabled = customPkg.contains("."),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Block App", color = FamilyGuardColors.ErrorText)
                        }
                    }
                }
            }
        }

        // Local VPN Web Protection Section
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Local VPN Web Shield", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                            Text("Filters DNS UDP 53 locally (Zero TLS decryption)", fontSize = 11.sp, color = FamilyGuardColors.SecondaryText)
                        }
                        Switch(
                            checked = policy.vpnFilterEnabled,
                            onCheckedChange = onToggleVpnFilter
                        )
                    }

                    HorizontalDivider()

                    Text("Always Blocked Safety Categories (Mandatory)", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FamilyGuardColors.PrimaryNavy)
                    Text(
                        text = ParentOfflineStateStore.MANDATORY_WEB_CATEGORIES.joinToString(" • "),
                        fontSize = 12.sp,
                        color = FamilyGuardColors.StatusEnforcedText,
                        fontWeight = FontWeight.Medium
                    )

                    Text("Optional Content Categories", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FamilyGuardColors.PrimaryNavy)
                    ParentOfflineStateStore.OPTIONAL_WEB_CATEGORIES.forEach { category ->
                        val isBlocked = policy.blockedCategories.contains(category)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(category.replace("_", " "), fontSize = 13.sp)
                            Switch(
                                checked = isBlocked,
                                onCheckedChange = { onToggleWebCategory(category, it) }
                            )
                        }
                    }

                    HorizontalDivider()

                    // Custom Blocked Domains
                    Text("Custom Blocked Domains", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FamilyGuardColors.PrimaryNavy)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = domainBlockInput,
                            onValueChange = { domainBlockInput = it },
                            label = { Text("Block domain (e.g. reddit.com)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        Button(
                            onClick = {
                                onAddBlockedDomain(domainBlockInput)
                                domainBlockInput = ""
                            },
                            enabled = domainBlockInput.contains(".")
                        ) {
                            Text("Block")
                        }
                    }
                    policy.customBlockedDomains.forEach { domain ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(FamilyGuardColors.ErrorSurface, RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(domain, fontSize = 13.sp, color = FamilyGuardColors.ErrorText, fontWeight = FontWeight.Medium)
                            IconButton(onClick = { onRemoveBlockedDomain(domain) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Remove", tint = FamilyGuardColors.ErrorText, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    HorizontalDivider()

                    // Custom Allowed Domains
                    Text("Always Allowed Domains", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FamilyGuardColors.PrimaryNavy)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = domainAllowInput,
                            onValueChange = { domainAllowInput = it },
                            label = { Text("Allow domain (e.g. bbc.co.uk)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedButton(
                            onClick = {
                                onAddAllowedDomain(domainAllowInput)
                                domainAllowInput = ""
                            },
                            enabled = domainAllowInput.contains(".")
                        ) {
                            Text("Allow")
                        }
                    }
                    policy.customAllowedDomains.forEach { domain ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(FamilyGuardColors.SuccessSurface, RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(domain, fontSize = 13.sp, color = FamilyGuardColors.SuccessText, fontWeight = FontWeight.Medium)
                            IconButton(onClick = { onRemoveAllowedDomain(domain) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Remove", tint = FamilyGuardColors.SuccessText, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ParentRequestsScreen(
    uiState: ParentAppUiState,
    isSyncing: Boolean,
    onRefresh: () -> Unit,
    onApprove: (OfflineExtraTimeRequest, Int) -> Unit,
    onReject: (OfflineExtraTimeRequest) -> Unit
) {
    val pending = uiState.telemetry?.pendingRequests?.filter { it.status == "PENDING" } ?: emptyList()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Extra-Time Requests",
                    style = MaterialTheme.typography.titleLarge,
                    color = FamilyGuardColors.PrimaryNavy,
                    fontWeight = FontWeight.Bold
                )
                OutlinedButton(onClick = onRefresh, enabled = !isSyncing) {
                    Text(if (isSyncing) "Checking..." else "Pull from Child")
                }
            }
        }

        if (pending.isEmpty()) {
            item {
                EmptyStateView(
                    title = "No Pending Requests",
                    description = "When the child taps 'Ask Parent for +15 Min' on a blocked app overlay, tap Pull from Child (or Sync Now) to review and approve it here.",
                    actionButtonText = "Check Child Phone",
                    onActionClick = onRefresh
                )
            }
        } else {
            items(pending) { req ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${req.appName} (+${req.requestedMinutes} min)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = FamilyGuardColors.PrimaryNavy
                        )
                        Text(req.packageName, fontSize = 11.sp, color = FamilyGuardColors.MutedText)
                        if (!req.reason.isNullOrBlank()) {
                            Text("Child note: ${req.reason}", fontSize = 13.sp, color = FamilyGuardColors.BodyText)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onApprove(req, req.requestedMinutes.coerceAtLeast(15)) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.SuccessText)
                            ) {
                                Text("Approve +${req.requestedMinutes}m", color = Color.White)
                            }
                            OutlinedButton(
                                onClick = { onReject(req) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Reject", color = FamilyGuardColors.ErrorText)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ParentSettingsScreen(
    uiState: ParentAppUiState,
    onUpdateNames: (familyName: String, childName: String) -> Unit,
    onResetFamily: () -> Unit
) {
    var famName by remember(uiState.familyName) { mutableStateOf(uiState.familyName) }
    var childLabel by remember(uiState.childName) { mutableStateOf(uiState.childName) }
    val blockedDns = uiState.telemetry?.dnsBlockedEvents ?: emptyList()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Family Profile Labels", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                    OutlinedTextField(
                        value = famName,
                        onValueChange = { famName = it },
                        label = { Text("Family Name") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = childLabel,
                        onValueChange = { childLabel = it },
                        label = { Text("Child Device Label") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        onClick = { onUpdateNames(famName, childLabel) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save Profile Labels")
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Offline Sync Diagnostics", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                    Text("Family ID: ${uiState.familyId}", fontSize = 12.sp, color = FamilyGuardColors.SecondaryText)
                    Text("Policy Version: v${uiState.policy.version} (Child Applied: v${uiState.lastAppliedChildVersion})", fontSize = 12.sp, color = FamilyGuardColors.SecondaryText)
                    Text(
                        text = "SHA-256: ${uiState.policy.checksumSha256().take(24)}...",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = FamilyGuardColors.MutedText
                    )
                    Text("Child LAN Endpoint: ${uiState.childHostIp.ifBlank { "Not configured" }}:${uiState.childPort}", fontSize = 12.sp, color = FamilyGuardColors.SecondaryText)
                }
            }
        }

        item {
            Text(
                text = "Recent Blocked Domains on Child Phone",
                style = MaterialTheme.typography.titleMedium,
                color = FamilyGuardColors.PrimaryNavy
            )
        }

        if (blockedDns.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)) {
                    Text(
                        text = "No blocked DNS attempts recorded yet. Try visiting tiktok.com on the Child phone with VPN Web Shield active, then tap Sync Now.",
                        modifier = Modifier.padding(14.dp),
                        fontSize = 12.sp,
                        color = FamilyGuardColors.SecondaryText
                    )
                }
            }
        } else {
            items(blockedDns) { evt ->
                Card(
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(evt.domain, fontWeight = FontWeight.SemiBold, color = FamilyGuardColors.PrimaryNavy)
                            Text("${evt.reason} (${evt.category ?: "POLICY"})", fontSize = 11.sp, color = FamilyGuardColors.SecondaryText)
                        }
                        Text(evt.action, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = FamilyGuardColors.ErrorText)
                    }
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onResetFamily,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Reset Local Family Data", color = FamilyGuardColors.ErrorText)
            }
        }
    }
}

@Composable
private fun SignedPolicyQrDialog(
    uiState: ParentAppUiState,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val signedQrPayload = remember(uiState.policy, uiState.invite.hmacSecretHex) {
        uiState.policy.toSignedQrString(uiState.invite.hmacSecretHex)
    }
    val qrBitmap = remember(signedQrPayload) {
        QrCodeGenerator.generateQrBitmap(signedQrPayload, 560)
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Signed Offline Policy QR (v${uiState.policy.version})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = FamilyGuardColors.PrimaryNavy
                )
                Text(
                    text = "Open Child App → Device Status → 'Scan Policy QR' to apply these rules even without Wi-Fi.",
                    fontSize = 12.sp,
                    color = FamilyGuardColors.SecondaryText
                )
                if (qrBitmap != null) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "Signed Policy QR",
                        modifier = Modifier
                            .size(230.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, FamilyGuardColors.DividerBorder, RoundedCornerShape(10.dp))
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(signedQrPayload)) }) {
                        Text("Copy FGP1", fontSize = 12.sp)
                    }
                    Button(onClick = onDismiss) {
                        Text("Done", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
