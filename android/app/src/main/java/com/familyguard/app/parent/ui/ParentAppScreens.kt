package com.familyguard.app.parent.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.familyguard.app.role.AboutLegalDialog
import com.familyguard.core.components.EmptyStateView
import com.familyguard.core.components.MetricCard
import com.familyguard.core.components.StatusChip
import com.familyguard.core.components.UsageProgressBar
import com.familyguard.core.offline.AndroidPermissionState
import com.familyguard.core.offline.AsymmetricPolicySigner
import com.familyguard.core.offline.AuthTokenResult
import com.familyguard.core.offline.ChildCloudSyncState
import com.familyguard.core.offline.ChildPairingPayload
import com.familyguard.core.offline.ChildRosterReconciler
import com.familyguard.core.offline.ChildUnlockTokenCodec
import com.familyguard.core.offline.CloudDiagnosticCheckItem
import com.familyguard.core.offline.CloudSyncClient
import com.familyguard.core.offline.DiagnosticScrubber
import com.familyguard.core.offline.DomainRuleImportResult
import com.familyguard.core.offline.FamilyGovernanceConstants
import com.familyguard.core.offline.FeedbackCategory
import com.familyguard.core.offline.FeedbackRecord
import com.familyguard.core.offline.FeedbackStatus
import com.familyguard.core.offline.GuardianNotificationPrefs
import com.familyguard.core.offline.ParentSignedUnlockToken
import com.familyguard.core.offline.IpLegalNotice
import com.familyguard.core.offline.NetworkRecoveryEventType
import com.familyguard.core.offline.NetworkRecoveryMonitor
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflineExtraTimeRequest
import com.familyguard.core.offline.OfflineScheduleWindow
import com.familyguard.core.offline.PilotInvitationClaimHelper
import com.familyguard.core.offline.PolicyHistoryEntry
import com.familyguard.core.offline.QrCodeGenerator
import com.familyguard.core.offline.ReconciliationEngine
import com.familyguard.core.offline.ReconciliationHandshake
import com.familyguard.core.offline.SanitizedDiagnosticPayload
import com.familyguard.core.offline.ScheduleConflictEvaluator
import com.familyguard.core.offline.SyncConnectionState
import com.familyguard.core.offline.UsageSummaryAggregator
import com.familyguard.core.theme.FamilyGuardColors
import com.familyguard.core.theme.FamilyGuardTheme
import com.familyguard.app.parent.offline.DiscoveredChildPeer
import com.familyguard.app.parent.offline.OfflinePeerSyncClient
import com.familyguard.app.parent.offline.ParentAppUiState
import com.familyguard.app.parent.offline.ParentOfflineStateStore
import com.familyguard.app.parent.ui.navigation.FamilyGuardParentBottomNav
import com.familyguard.app.parent.ui.navigation.ParentDestination
import com.familyguard.app.parent.ui.navigation.ParentTopBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class MergedPickerApp(
    val packageName: String,
    val appName: String,
    val category: String,
    val dailyLimitMinutes: Int?,
    val blocked: Boolean,
    val installedOnChild: Boolean,
    val usedMinutesToday: Int
)

private val AGE_BAND_OPTIONS = listOf(
    "UNDER_9" to "Under 9 (60m/d • Bedtime 20:00)",
    "9_TO_12" to "Ages 9–12 (120m/d • Bedtime 21:00)",
    "13_TO_15" to "Ages 13–15 (180m/d • Bedtime 22:00)",
    "16_PLUS" to "Ages 16+ (240m/d • Bedtime 23:00)"
)

@Composable
fun ParentAppRoot(
    onSwitchRole: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stateStore = remember { ParentOfflineStateStore.getInstance(context) }
    val syncClient = remember { OfflinePeerSyncClient(context) }
    val networkMonitor = remember { NetworkRecoveryMonitor(context) }

    val uiState by stateStore.state.collectAsState()
    val discoveredPeers by syncClient.discoveredPeers.collectAsState()
    val isDiscovering by syncClient.isDiscovering.collectAsState()

    var currentDestination by remember { mutableStateOf<ParentDestination>(ParentDestination.Home) }
    var isSyncing by remember { mutableStateOf(false) }
    var showPolicyQrDialog by remember { mutableStateOf(false) }
    var showPolicyHistoryDialog by remember { mutableStateOf(false) }
    var showAddChildDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var pendingAuthResult by remember { mutableStateOf<AuthTokenResult?>(null) }
    var pendingPilotInviteCode by remember { mutableStateOf("") }
    var inAppAuthMessage by remember { mutableStateOf<String?>(null) }
    var isAuthBusy by remember { mutableStateOf(false) }
    var isDeletingFamily by remember { mutableStateOf(false) }
    var isDeletingAccount by remember { mutableStateOf(false) }
    var accountDeletionFeedback by remember { mutableStateOf<String?>(null) }
    var isFeedbackBusy by remember { mutableStateOf(false) }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }
    var isGeneratingPairingQr by remember { mutableStateOf(false) }
    var pairingStatusMessage by remember { mutableStateOf<String?>(null) }
    var pairingStatusIsError by remember { mutableStateOf(false) }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        stateStore.refreshLocalIpAsync()
        networkMonitor.start()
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
            networkMonitor.stop()
            syncClient.stopDiscovery()
        }
    }

    suspend fun publishPendingPolicyIfNeeded(forceOverwrite: Boolean = false) {
        val snapshot = stateStore.state.value
        val cloud = snapshot.parentCloudSession ?: return
        val active = snapshot.activeChild
        if (!active.pendingCloudPublish && !forceOverwrite) return
        val pubRes = CloudSyncClient.publishChildPolicy(
            parentSession = cloud,
            childId = active.childId,
            displayName = active.displayName,
            ageBand = active.ageBand,
            policy = active.policy,
            summary = active.lastChangeSummary,
            rollbackFromVersion = active.pendingRollbackFromVersion,
            expectedRemoteVersion = snapshot.lastSyncedCloudPolicyVersion.takeIf { it > 0 },
            forceOverwrite = forceOverwrite
        )
        val updatedSession = pubRes.refreshedSession
        if (updatedSession != null) {
            stateStore.updateParentCloudSession(updatedSession)
        }
        if (pubRes.conflictDetected && pubRes.remotePolicy != null) {
            stateStore.markConflictDetected(pubRes.remotePolicy!!, pubRes.message)
        } else if (pubRes.success) {
            stateStore.markCloudPublishDone(pubRes.message)
            val freshCloud = stateStore.state.value.parentCloudSession ?: cloud
            CloudSyncClient.upsertParentSyncCursor(
                parentSession = freshCloud,
                lastReconciledPolicyVersion = active.policy.version,
                lastPolicyChecksum = active.policy.checksumSha256(),
                lastAckedEventId = "policy_${active.childId}_v${active.policy.version}",
                pendingOutboxCount = stateStore.state.value.syncDiagnostics.pendingOutboxCount,
                transportMode = if (snapshot.childHostIp.isNotBlank()) "HYBRID" else "CLOUD"
            )
        } else {
            stateStore.setSyncStatus(pubRes.message, isError = true)
            stateStore.updateSyncDiagnostics {
                it.copy(
                    state = SyncConnectionState.SYNC_FAILED,
                    lastErrorMessage = pubRes.message
                )
            }
        }
    }

    suspend fun drainPendingChildOperations() {
        val entries = stateStore.dueChildOutboxEntries()
        if (entries.isEmpty()) return
        for (entry in entries) {
            val cloud = stateStore.state.value.parentCloudSession ?: return
            val payload = runCatching { JSONObject(entry.payloadJson) }.getOrNull() ?: continue
            val cid = payload.optString("childId", "").trim()
            if (cid.isBlank()) continue
            when (entry.type) {
                ChildRosterReconciler.OUTBOX_TYPE_CHILD_CREATE -> {
                    val child = stateStore.state.value.children.find { it.childId == cid } ?: continue
                    val createRes = CloudSyncClient.createChildProfileInCloud(
                        parentSession = cloud,
                        childId = child.childId,
                        displayName = child.displayName,
                        ageBand = child.ageBand,
                        policy = child.policy,
                        avatarId = child.avatarId
                    )
                    createRes.refreshedSession?.let { stateStore.updateParentCloudSession(it) }
                    if (createRes.success) {
                        stateStore.markChildCreateSynced(child.childId, createRes.message)
                    } else {
                        stateStore.markChildCreateFailed(child.childId, createRes.message)
                    }
                }
                ChildRosterReconciler.OUTBOX_TYPE_CHILD_METADATA -> {
                    val name = payload.optString("displayName", "").ifBlank {
                        stateStore.state.value.children.find { it.childId == cid }?.displayName ?: "Child"
                    }
                    val band = payload.optString("ageBand", "9_TO_12")
                    val avatar = payload.optString("avatarId", "avatar_default")
                    val status = payload.optString("status", FamilyGovernanceConstants.CHILD_ACTIVE)
                    val metaRes = CloudSyncClient.updateChildProfileMetadata(
                        parentSession = cloud,
                        childId = cid,
                        displayName = name,
                        ageBand = band,
                        avatarId = avatar,
                        status = status
                    )
                    if (!metaRes.refreshedToken.isNullOrBlank()) {
                        stateStore.updateParentCloudSession(
                            cloud.copy(
                                idToken = metaRes.refreshedToken!!,
                                refreshToken = metaRes.refreshedRefreshToken?.ifBlank { cloud.refreshToken } ?: cloud.refreshToken,
                                idTokenExpiresAtMs = if (metaRes.refreshedExpiresAtMs > 0L) metaRes.refreshedExpiresAtMs else cloud.idTokenExpiresAtMs
                            )
                        )
                    }
                    if (metaRes.success) {
                        stateStore.markChildMetadataSynced(cid, status, metaRes.message)
                    } else {
                        stateStore.markChildMetadataFailed(cid, metaRes.message)
                    }
                }
            }
        }
    }

    suspend fun syncCloudChildrenRoster() {
        val cloud = stateStore.state.value.parentCloudSession ?: return
        val rosterRes = CloudSyncClient.fetchFamilyChildren(cloud, pageSize = 25, maxPages = 20)
        rosterRes.refreshedSession?.let { stateStore.updateParentCloudSession(it) }
        if (rosterRes.success) {
            stateStore.reconcileCloudChildrenRoster(
                remoteChildren = rosterRes.children,
                truncated = rosterRes.truncated,
                message = rosterRes.message
            )
        }
    }

    // Automatic 25-second background hybrid sync loop (Renewable Cloud Firestore + AES-GCM LAN Wi-Fi)
    LaunchedEffect(uiState.onboardingCompleted, uiState.selectedChildId, uiState.childHostIp, uiState.parentCloudSession) {
        if (!uiState.onboardingCompleted) return@LaunchedEffect
        while (isActive) {
            delay(25_000L)
            try {
                drainPendingChildOperations()
                publishPendingPolicyIfNeeded()
                syncCloudChildrenRoster()
                val snapshot = stateStore.state.value
                val cloud = snapshot.parentCloudSession
                if (cloud != null) {
                    val cloudFetch = CloudSyncClient.fetchChildPolicy(cloud.copy(childId = snapshot.childId))
                    if (!cloudFetch.refreshedToken.isNullOrBlank()) {
                        stateStore.updateParentCloudSession(
                            cloud.copy(
                                idToken = cloudFetch.refreshedToken!!,
                                refreshToken = cloudFetch.refreshedRefreshToken?.ifBlank { cloud.refreshToken } ?: cloud.refreshToken,
                                idTokenExpiresAtMs = if (cloudFetch.refreshedExpiresAtMs > 0L) cloudFetch.refreshedExpiresAtMs else cloud.idTokenExpiresAtMs
                            )
                        )
                    }
                    val fetchedPolicy = cloudFetch.policy
                    if (cloudFetch.success && fetchedPolicy != null) {
                        stateStore.applyCloudPolicyIfNewer(fetchedPolicy, cloudFetch.message)
                    }
                    val latestCloud = stateStore.state.value.parentCloudSession
                    if (latestCloud != null) {
                        val devRes = CloudSyncClient.fetchFamilyDevices(latestCloud)
                        devRes.refreshedSession?.let { stateStore.updateParentCloudSession(it) }
                        if (devRes.success) stateStore.setCloudDevices(devRes.devices)
                    }
                }
                val latest = stateStore.state.value
                if (latest.childHostIp.isNotBlank()) {
                    if (latest.policy.version > latest.enforcedPolicyVersion) {
                        val pushRes = syncClient.pushPolicyToChild(
                            hostIp = latest.childHostIp,
                            port = latest.childPort,
                            policy = latest.policy,
                            hmacSecretHex = latest.invite.hmacSecretHex,
                            familyId = latest.familyId
                        )
                        if (pushRes.success) {
                            stateStore.markPolicySynced(
                                pushRes.appliedVersion,
                                pushRes.receivedVersion,
                                pushRes.enforcedVersion,
                                pushRes.message
                            )
                        }
                    }
                    val telRes = syncClient.fetchTelemetryFromChild(
                        hostIp = latest.childHostIp,
                        port = latest.childPort,
                        hmacSecretHex = latest.invite.hmacSecretHex,
                        familyId = latest.familyId
                    )
                    val fetchedTel = telRes.telemetry
                    if (telRes.success && fetchedTel != null) {
                        stateStore.updateTelemetry(fetchedTel, "Encrypted LAN synced (${fetchedTel.childName})")
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    fun syncNow(pushPolicy: Boolean = true, pullTelemetry: Boolean = true) {
        scope.launch {
            isSyncing = true
            stateStore.resetOutboxBackoff()
            stateStore.updateSyncDiagnostics {
                it.copy(
                    state = SyncConnectionState.CONNECTED_SYNCING,
                    lastErrorMessage = ""
                )
            }
            var hadError = false
            var lastErr = ""
            try {
                drainPendingChildOperations()
                if (pushPolicy) {
                    publishPendingPolicyIfNeeded()
                }
                syncCloudChildrenRoster()
                val snapshot = stateStore.state.value
                val cloud = snapshot.parentCloudSession
                if (cloud != null) {
                    val cloudRes = CloudSyncClient.fetchChildPolicy(cloud.copy(childId = snapshot.childId))
                    if (!cloudRes.refreshedToken.isNullOrBlank()) {
                        stateStore.updateParentCloudSession(
                            cloud.copy(
                                idToken = cloudRes.refreshedToken!!,
                                refreshToken = cloudRes.refreshedRefreshToken?.ifBlank { cloud.refreshToken } ?: cloud.refreshToken,
                                idTokenExpiresAtMs = if (cloudRes.refreshedExpiresAtMs > 0L) cloudRes.refreshedExpiresAtMs else cloud.idTokenExpiresAtMs
                            )
                        )
                    }
                    val fetchedPolicy = cloudRes.policy
                    if (cloudRes.success && fetchedPolicy != null) {
                        stateStore.applyCloudPolicyIfNewer(fetchedPolicy, cloudRes.message)
                    } else if (!cloudRes.success) {
                        hadError = true
                        lastErr = cloudRes.message
                    }
                    val freshCloud = stateStore.state.value.parentCloudSession
                    if (freshCloud != null) {
                        val devRes = CloudSyncClient.fetchFamilyDevices(freshCloud)
                        devRes.refreshedSession?.let { stateStore.updateParentCloudSession(it) }
                        if (devRes.success) stateStore.setCloudDevices(devRes.devices)

                        val reqRes = CloudSyncClient.fetchFamilyRequests(freshCloud, stateStore.state.value.childId)
                        reqRes.refreshedSession?.let { stateStore.updateParentCloudSession(it) }
                        if (reqRes.success) stateStore.setCloudRequests(reqRes.requests)

                        val histRes = CloudSyncClient.fetchPolicyHistory(freshCloud, stateStore.state.value.childId)
                        histRes.refreshedSession?.let { stateStore.updateParentCloudSession(it) }
                        if (histRes.success && histRes.history.isNotEmpty()) {
                            stateStore.setPolicyHistory(histRes.history)
                        }
                        val latestAfterCloud = stateStore.state.value
                        CloudSyncClient.upsertParentSyncCursor(
                            parentSession = freshCloud,
                            lastReconciledPolicyVersion = latestAfterCloud.policy.version,
                            lastPolicyChecksum = latestAfterCloud.policy.checksumSha256(),
                            lastAckedEventId = latestAfterCloud.auditLogs.firstOrNull()?.id ?: "",
                            pendingOutboxCount = latestAfterCloud.syncDiagnostics.pendingOutboxCount,
                            transportMode = if (latestAfterCloud.childHostIp.isNotBlank()) "HYBRID" else "CLOUD"
                        )
                    }
                }

                val latest = stateStore.state.value
                val host = latest.childHostIp
                val port = latest.childPort
                if (host.isBlank()) {
                    if (cloud == null) {
                        val msg = "Connect Child phone on Devices tab first (or sign in to Cloud / use Policy QR)."
                        stateStore.setSyncStatus(msg, isError = true)
                        stateStore.updateSyncDiagnostics {
                            it.copy(state = SyncConnectionState.OFFLINE, activeTransport = "OFFLINE", lastErrorMessage = msg)
                        }
                    } else if (stateStore.state.value.pendingConflictRemotePolicy == null) {
                        stateStore.updateSyncDiagnostics {
                            it.copy(
                                state = if (hadError) SyncConnectionState.SYNC_FAILED else SyncConnectionState.IN_SYNC,
                                activeTransport = "CLOUD",
                                lastSuccessfulSyncMs = if (!hadError) System.currentTimeMillis() else it.lastSuccessfulSyncMs,
                                lastErrorMessage = lastErr,
                                lastReconciledPolicyVersion = latest.policy.version
                            )
                        }
                    }
                    return@launch
                }

                // P0-2 Two-way LAN /reconcile handshake before push/pull
                val knownAckIds = latest.auditLogs.map { it.id }.toSet()
                val parentHandshake = ReconciliationHandshake(
                    familyId = latest.familyId,
                    childId = latest.childId,
                    deviceId = "parent_${latest.familyId}",
                    policyVersion = latest.policy.version,
                    policyChecksum = latest.policy.checksumSha256(),
                    receivedPolicyVersion = latest.receivedPolicyVersion,
                    enforcedPolicyVersion = latest.enforcedPolicyVersion,
                    ackedEventIds = knownAckIds.take(40)
                )
                val reconcileRes = syncClient.reconcileWithChild(
                    hostIp = host,
                    port = port,
                    parentHandshake = parentHandshake,
                    hmacSecretHex = latest.invite.hmacSecretHex,
                    familyId = latest.familyId
                )
                val plan = reconcileRes.childHandshake?.let { childHs ->
                    ReconciliationEngine.computePlan(
                        parentFamilyId = latest.familyId,
                        parentChildId = latest.childId,
                        parentPolicyVersion = latest.policy.version,
                        parentPolicyChecksum = latest.policy.checksumSha256(),
                        knownAckedEventIds = knownAckIds,
                        childHandshake = childHs
                    )
                }

                val shouldPush = pushPolicy || (plan?.shouldPushPolicyToChild == true)
                val shouldPull = pullTelemetry || (plan?.shouldPullTelemetryFromChild == true)

                if (shouldPush) {
                    val pushRes = syncClient.pushPolicyToChild(
                        hostIp = host,
                        port = port,
                        policy = latest.policy,
                        hmacSecretHex = latest.invite.hmacSecretHex,
                        familyId = latest.familyId
                    )
                    if (pushRes.success) {
                        stateStore.markPolicySynced(
                            pushRes.appliedVersion,
                            pushRes.receivedVersion,
                            pushRes.enforcedVersion,
                            pushRes.message
                        )
                    } else {
                        hadError = true
                        lastErr = pushRes.message
                        stateStore.setSyncStatus(pushRes.message, isError = true)
                    }
                }
                if (shouldPull) {
                    val telRes = syncClient.fetchTelemetryFromChild(
                        hostIp = host,
                        port = port,
                        hmacSecretHex = latest.invite.hmacSecretHex,
                        familyId = latest.familyId
                    )
                    val fetchedTel = telRes.telemetry
                    if (telRes.success && fetchedTel != null) {
                        stateStore.updateTelemetry(fetchedTel, telRes.message)
                    } else if (!shouldPush) {
                        hadError = true
                        lastErr = telRes.message
                        stateStore.setSyncStatus(telRes.message, isError = true)
                    }
                }
                if (stateStore.state.value.pendingConflictRemotePolicy == null) {
                    val finalSnap = stateStore.state.value
                    stateStore.updateSyncDiagnostics {
                        it.copy(
                            state = if (hadError) SyncConnectionState.SYNC_FAILED else SyncConnectionState.IN_SYNC,
                            activeTransport = if (cloud != null) "HYBRID" else "LAN",
                            lastSuccessfulSyncMs = if (!hadError) System.currentTimeMillis() else it.lastSuccessfulSyncMs,
                            lastErrorMessage = lastErr,
                            lastReconciledPolicyVersion = finalSnap.policy.version
                        )
                    }
                }
            } finally {
                isSyncing = false
            }
        }
    }

    // P0-2 Automatic Network Recovery listener (triggers immediate NSD rescan + outbox flush + two-way sync)
    LaunchedEffect(networkMonitor, uiState.onboardingCompleted) {
        if (!uiState.onboardingCompleted) return@LaunchedEffect
        networkMonitor.events.collect { evt ->
            when (evt.type) {
                NetworkRecoveryEventType.NETWORK_LOST -> {
                    stateStore.updateSyncDiagnostics {
                        it.copy(
                            state = SyncConnectionState.OFFLINE,
                            networkAvailable = false,
                            wifiLanAvailable = false,
                            activeTransport = "OFFLINE"
                        )
                    }
                }
                NetworkRecoveryEventType.NETWORK_RESTORED,
                NetworkRecoveryEventType.WIFI_AVAILABLE,
                NetworkRecoveryEventType.WIFI_IP_CHANGED -> {
                    stateStore.resetOutboxBackoff()
                    stateStore.refreshLocalIpAsync()
                    stateStore.updateSyncDiagnostics {
                        it.copy(
                            state = SyncConnectionState.RECONNECTING,
                            networkAvailable = evt.hasInternet,
                            wifiLanAvailable = evt.hasWifi,
                            localIpAddress = evt.localIp,
                            lastErrorMessage = ""
                        )
                    }
                    try {
                        syncClient.stopDiscovery()
                        syncClient.startDiscovery()
                    } catch (_: Throwable) {
                    }
                    syncNow(pushPolicy = true, pullTelemetry = true)
                }
            }
        }
    }

    fun handleInAppGuardianAuth(email: String, password: String, isSignUp: Boolean, pilotInviteCode: String) {
        scope.launch {
            isAuthBusy = true
            pendingPilotInviteCode = pilotInviteCode.trim()
            inAppAuthMessage = if (isSignUp) "Creating Guardian account..." else "Signing in..."
            try {
                val auth = if (isSignUp) {
                    CloudSyncClient.signUpGuardianWithEmail(email, password)
                } else {
                    CloudSyncClient.signInGuardianWithEmail(email, password)
                }
                if (!auth.success) {
                    inAppAuthMessage = auth.message
                    return@launch
                }
                val snap = stateStore.state.value
                val pubKey = snap.guardianPublicKeySpkiB64.ifBlank {
                    AsymmetricPolicySigner.getOrCreateGuardianPublicKeySpkiB64()
                }
                val boot = CloudSyncClient.bootstrapOrFetchGuardianFamily(
                    auth = auth,
                    familyName = snap.familyName,
                    childName = snap.childName,
                    ageBand = snap.activeChild.ageBand,
                    guardianPinHash = snap.guardianPinHash,
                    policyPublicKeySpkiB64 = pubKey,
                    initialPolicySnapshot = snap.policy,
                    pilotInvitationCode = pilotInviteCode.trim(),
                    privacyNoticeVersion = PilotInvitationClaimHelper.PRIVACY_NOTICE_VERSION_V31
                )
                if (boot.success && boot.session != null) {
                    pendingAuthResult = null
                    pendingPilotInviteCode = ""
                    stateStore.applyInAppGuardianSession(boot.session!!)
                    inAppAuthMessage = boot.message
                    syncNow(pushPolicy = true, pullTelemetry = false)
                } else if (boot.emailVerificationRequired) {
                    pendingAuthResult = auth
                    inAppAuthMessage = boot.message
                } else {
                    inAppAuthMessage = boot.message
                }
            } finally {
                isAuthBusy = false
            }
        }
    }

    fun handlePasswordReset(email: String) {
        scope.launch {
            isAuthBusy = true
            try {
                val res = CloudSyncClient.sendGuardianPasswordResetEmail(email)
                inAppAuthMessage = res.message
            } finally {
                isAuthBusy = false
            }
        }
    }

    fun handleResendVerification() {
        val pending = pendingAuthResult ?: return
        scope.launch {
            isAuthBusy = true
            try {
                val res = CloudSyncClient.sendGuardianEmailVerification(pending.idToken)
                inAppAuthMessage = res.message
            } finally {
                isAuthBusy = false
            }
        }
    }

    fun handleRefreshVerification(pilotInviteCode: String) {
        val pending = pendingAuthResult ?: return
        scope.launch {
            isAuthBusy = true
            try {
                val effectiveInvite = pilotInviteCode.trim().ifBlank { pendingPilotInviteCode }
                val lookup = CloudSyncClient.lookupGuardianAccount(pending.idToken)
                if (!lookup.success) {
                    inAppAuthMessage = lookup.message
                    return@launch
                }
                if (!lookup.emailVerified) {
                    inAppAuthMessage = "Email not verified yet — please click the verification link in your inbox, then tap Refresh."
                    return@launch
                }
                val verifiedAuth = pending.copy(emailVerified = true)
                val snap = stateStore.state.value
                val pubKey = snap.guardianPublicKeySpkiB64.ifBlank {
                    AsymmetricPolicySigner.getOrCreateGuardianPublicKeySpkiB64()
                }
                val boot = CloudSyncClient.bootstrapOrFetchGuardianFamily(
                    auth = verifiedAuth,
                    familyName = snap.familyName,
                    childName = snap.childName,
                    ageBand = snap.activeChild.ageBand,
                    guardianPinHash = snap.guardianPinHash,
                    policyPublicKeySpkiB64 = pubKey,
                    initialPolicySnapshot = snap.policy,
                    pilotInvitationCode = effectiveInvite,
                    privacyNoticeVersion = PilotInvitationClaimHelper.PRIVACY_NOTICE_VERSION_V31
                )
                if (boot.success && boot.session != null) {
                    pendingAuthResult = null
                    pendingPilotInviteCode = ""
                    stateStore.applyInAppGuardianSession(boot.session!!)
                    inAppAuthMessage = "Email verified & Guardian Cloud active!"
                    syncNow(pushPolicy = true, pullTelemetry = false)
                } else {
                    inAppAuthMessage = boot.message
                }
            } finally {
                isAuthBusy = false
            }
        }
    }

    fun deleteEntireFamilyNow() {
        val cloud = stateStore.state.value.parentCloudSession
        scope.launch {
            isDeletingFamily = true
            try {
                if (cloud != null) {
                    val res = CloudSyncClient.deleteFamilyInCloudVerified(cloud)
                    if (res.success && res.rootAndIndexDeleted) {
                        stateStore.resetFamily()
                        stateStore.setSyncStatus(res.message)
                    } else {
                        // Fail-closed: preserve local session so guardian can resume CLOSING deletion cleanly
                        stateStore.setSyncStatus(res.message, isError = true)
                    }
                } else {
                    stateStore.resetFamily()
                    stateStore.setSyncStatus("Local family data deleted.")
                }
            } finally {
                isDeletingFamily = false
            }
        }
    }

    fun deleteGuardianAuthAccountNow(password: String, deleteOwnedFamilyFirst: Boolean) {
        val cloud = stateStore.state.value.parentCloudSession
        if (cloud == null) {
            accountDeletionFeedback = "No active Guardian Cloud account linked on this device."
            return
        }
        scope.launch {
            isDeletingAccount = true
            accountDeletionFeedback = null
            try {
                val res = CloudSyncClient.reauthenticateAndDeleteParentAccount(
                    parentSession = cloud,
                    password = password,
                    deleteOwnedFamilyFirst = deleteOwnedFamilyFirst
                )
                if (res.success && res.authAccountDeleted) {
                    stateStore.resetFamily()
                    stateStore.setSyncStatus(res.message)
                    accountDeletionFeedback = res.message
                } else {
                    accountDeletionFeedback = res.message
                    stateStore.setSyncStatus(res.message, isError = true)
                }
            } finally {
                isDeletingAccount = false
            }
        }
    }

    fun issueCloudChildPairingSession() {
        val snap = stateStore.state.value
        val cloud = snap.parentCloudSession
        if (cloud == null) {
            val msg = "Sign in with Guardian Email/Password above to issue a 15-min single-use Child pairing QR."
            pairingStatusMessage = msg
            pairingStatusIsError = true
            stateStore.setSyncStatus(msg, isError = true)
            return
        }
        val activeChild = snap.activeChild
        scope.launch {
            isGeneratingPairingQr = true
            pairingStatusMessage = "Generating 15-min single-use Child pairing QR..."
            pairingStatusIsError = false
            try {
                val res = CloudSyncClient.createPairingSession(
                    parentSession = cloud,
                    childId = activeChild.childId,
                    childName = activeChild.displayName,
                    ageBand = activeChild.ageBand,
                    policySnapshot = activeChild.policy,
                    avatarId = activeChild.avatarId
                )
                res.refreshedSession?.let { stateStore.updateParentCloudSession(it) }
                val payload = res.payload
                if (res.success && payload != null) {
                    stateStore.setActiveChildPairingPayload(payload)
                    pairingStatusMessage = res.message
                    pairingStatusIsError = false
                    stateStore.setSyncStatus(res.message)
                } else {
                    pairingStatusMessage = res.message.ifBlank { "Unable to generate pairing QR. Please try again." }
                    pairingStatusIsError = true
                    stateStore.setSyncStatus(res.message, isError = true)
                }
            } catch (t: Throwable) {
                val msg = "Unable to generate pairing QR (${t.message ?: "unexpected error"})"
                pairingStatusMessage = msg
                pairingStatusIsError = true
                stateStore.setSyncStatus(msg, isError = true)
            } finally {
                isGeneratingPairingQr = false
            }
        }
    }

    fun cancelActivePairingSession() {
        val cloud = stateStore.state.value.parentCloudSession
        val activePair = stateStore.state.value.activeChildPairingPayload ?: return
        scope.launch {
            isGeneratingPairingQr = true
            try {
                if (cloud != null) {
                    val res = CloudSyncClient.cancelPairingSession(cloud, activePair.sessionId)
                    pairingStatusMessage = res.message
                    pairingStatusIsError = !res.success
                    stateStore.setSyncStatus(res.message, isError = !res.success)
                }
                stateStore.setActiveChildPairingPayload(null)
            } finally {
                isGeneratingPairingQr = false
            }
        }
    }

    fun renameCloudDeviceNow(deviceId: String, newName: String) {
        val cloud = stateStore.state.value.parentCloudSession ?: return
        scope.launch {
            isSyncing = true
            try {
                val res = CloudSyncClient.renameDeviceInCloud(cloud, deviceId, newName)
                if (res.success) {
                    stateStore.renameCloudDeviceLocally(deviceId, newName)
                } else {
                    stateStore.setSyncStatus(res.message, isError = true)
                }
            } finally {
                isSyncing = false
            }
        }
    }

    fun submitFeedbackNow(
        category: String,
        description: String,
        attachDiagnostics: Boolean,
        previewedDiagnostics: SanitizedDiagnosticPayload? = null
    ) {
        val cleanDesc = description.trim()
        if (cleanDesc.length < 5) {
            feedbackBanner = "Please enter at least 5 characters describing your feedback."
            return
        }
        scope.launch {
            isFeedbackBusy = true
            try {
                val snap = stateStore.state.value
                val now = System.currentTimeMillis()
                val fbId = FeedbackRecord.deterministicFeedbackId(snap.familyId, now, cleanDesc)
                // Phase 9: Exact preview-to-payload parity — commit the exact scrubbed payload reviewed by the user;
                // when attachDiagnostics is false, commit NULL (zero diagnosticReports document written).
                val diagPayload = if (attachDiagnostics) {
                    DiagnosticScrubber.sanitizePayload(
                        previewedDiagnostics ?: stateStore.buildSanitizedDiagnosticsPreview()
                    )
                } else {
                    null
                }
                val diagId = if (attachDiagnostics && diagPayload != null) {
                    FeedbackRecord.deterministicDiagnosticReportId(fbId)
                } else {
                    ""
                }
                val record = FeedbackRecord(
                    feedbackId = fbId,
                    familyId = snap.familyId,
                    category = category,
                    description = cleanDesc,
                    appVersion = IpLegalNotice.VERSION_NAME,
                    buildNumber = IpLegalNotice.VERSION_CODE.toString(),
                    platform = "ANDROID_PARENT",
                    osVersion = "Android ${Build.VERSION.RELEASE}",
                    deviceModelCoarse = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                    diagnosticsOptIn = attachDiagnostics,
                    diagnosticReportId = diagId,
                    status = FeedbackStatus.SUBMITTED,
                    createdAtMillis = now,
                    updatedAtMillis = now,
                    pendingDiagnosticPayload = diagPayload,
                    syncedToCloud = false
                )
                stateStore.recordFeedbackItem(record)

                val cloud = snap.parentCloudSession
                if (cloud == null) {
                    feedbackBanner = "Saved locally in offline feedback queue. Sign in to Guardian Cloud to upload."
                    return@launch
                }
                val res = CloudSyncClient.submitFeedbackWithOptionalDiagnostics(cloud, record, diagPayload)
                if (!res.refreshedToken.isNullOrBlank()) {
                    stateStore.updateParentCloudSession(
                        cloud.copy(
                            idToken = res.refreshedToken!!,
                            refreshToken = res.refreshedRefreshToken ?: cloud.refreshToken,
                            idTokenExpiresAtMs = if (res.refreshedExpiresAtMs > 0L) res.refreshedExpiresAtMs else cloud.idTokenExpiresAtMs
                        )
                    )
                }
                if (res.success) {
                    stateStore.recordFeedbackItem(record.copy(syncedToCloud = true, pendingDiagnosticPayload = null))
                }
                feedbackBanner = res.message
            } finally {
                isFeedbackBusy = false
            }
        }
    }

    fun refreshFeedbackHistoryNow() {
        val cloud = stateStore.state.value.parentCloudSession ?: run {
            feedbackBanner = "Sign in to Guardian Cloud to sync feedback history."
            return
        }
        scope.launch {
            isFeedbackBusy = true
            try {
                // Retry any offline queued feedback items first (idempotent via deterministic ID)
                val queued = stateStore.state.value.feedbackHistory.filter { !it.syncedToCloud }
                for (item in queued) {
                    val retryRes = CloudSyncClient.submitFeedbackWithOptionalDiagnostics(
                        parentSession = cloud,
                        record = item,
                        diagnosticPayload = item.pendingDiagnosticPayload
                    )
                    if (retryRes.success) {
                        stateStore.recordFeedbackItem(item.copy(syncedToCloud = true, pendingDiagnosticPayload = null))
                    }
                }
                val activeCloud = stateStore.state.value.parentCloudSession ?: cloud
                val histRes = CloudSyncClient.fetchFamilyFeedbackHistory(activeCloud)
                histRes.refreshedSession?.let { stateStore.updateParentCloudSession(it) }
                if (histRes.success) {
                    stateStore.mergeCloudFeedbackHistory(histRes.items)
                }
                feedbackBanner = histRes.message
            } finally {
                isFeedbackBusy = false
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
                    stateStore.setSyncStatus("Reached ${ping.childName} at $host:$port — pair the Child phone using QR or 6-digit code first.", isError = true)
                    return@launch
                }
                val latest = stateStore.state.value
                val pushRes = syncClient.pushPolicyToChild(
                    hostIp = host,
                    port = port,
                    policy = latest.policy,
                    hmacSecretHex = latest.invite.hmacSecretHex,
                    familyId = latest.familyId
                )
                if (pushRes.success) {
                    stateStore.markPolicySynced(
                        pushRes.appliedVersion,
                        pushRes.receivedVersion,
                        pushRes.enforcedVersion,
                        pushRes.message
                    )
                } else {
                    stateStore.setSyncStatus(pushRes.message, isError = true)
                }
                val telRes = syncClient.fetchTelemetryFromChild(
                    hostIp = host,
                    port = port,
                    hmacSecretHex = latest.invite.hmacSecretHex,
                    familyId = latest.familyId
                )
                val fetchedTel = telRes.telemetry
                if (telRes.success && fetchedTel != null) {
                    stateStore.updateTelemetry(fetchedTel, telRes.message)
                }
            } finally {
                isSyncing = false
            }
        }
    }

    fun revokeChildNow() {
        val snapshot = stateStore.state.value
        val host = snapshot.childHostIp
        val cloud = snapshot.parentCloudSession
        val cloudDev = snapshot.activeCloudDevice
        scope.launch {
            isSyncing = true
            try {
                var cloudMsg = ""
                if (cloud != null && cloudDev != null) {
                    val revRes = CloudSyncClient.revokeDeviceInCloud(
                        parentSession = cloud,
                        deviceId = cloudDev.deviceId,
                        deviceAuthUid = cloudDev.deviceAuthUid
                    )
                    cloudMsg = revRes.message
                }
                if (host.isNotBlank()) {
                    val res = syncClient.revokeChildDevice(
                        hostIp = host,
                        port = snapshot.childPort,
                        hmacSecretHex = snapshot.invite.hmacSecretHex,
                        familyId = snapshot.familyId
                    )
                    val combined = listOf(cloudMsg, res.message).filter { it.isNotBlank() }.joinToString(" · ")
                    stateStore.clearActiveChildDeviceAfterRevoke(combined.ifBlank { "Device revoked" })
                } else {
                    stateStore.clearActiveChildDeviceAfterRevoke(
                        cloudMsg.ifBlank { "Child device unlinked locally" }
                    )
                }
            } finally {
                isSyncing = false
            }
        }
    }

    fun handleExtraTimeDecision(req: OfflineExtraTimeRequest, approved: Boolean, minutes: Int) {
        stateStore.recordLocalExtraTimeGrant(req, approved, minutes)
        val latest = stateStore.state.value
        val host = latest.childHostIp
        scope.launch {
            isSyncing = true
            try {
                val cloud = stateStore.state.value.parentCloudSession
                var cloudMsg: String? = null
                if (cloud != null) {
                    val resolveRes = CloudSyncClient.resolveExtraTimeRequest(
                        parentSession = cloud,
                        requestId = req.requestId,
                        approved = approved
                    )
                    if (!resolveRes.refreshedToken.isNullOrBlank()) {
                        stateStore.updateParentCloudSession(
                            cloud.copy(
                                idToken = resolveRes.refreshedToken!!,
                                refreshToken = resolveRes.refreshedRefreshToken?.ifBlank { cloud.refreshToken } ?: cloud.refreshToken,
                                idTokenExpiresAtMs = if (resolveRes.refreshedExpiresAtMs > 0L) resolveRes.refreshedExpiresAtMs else cloud.idTokenExpiresAtMs
                            )
                        )
                    }
                    cloudMsg = resolveRes.message
                    val reqRes = CloudSyncClient.fetchFamilyRequests(
                        stateStore.state.value.parentCloudSession ?: cloud,
                        stateStore.state.value.childId
                    )
                    if (reqRes.success) stateStore.setCloudRequests(reqRes.requests)
                }
                publishPendingPolicyIfNeeded()
                if (host.isNotBlank()) {
                    val res = syncClient.sendExtraTimeDecision(
                        hostIp = host,
                        port = latest.childPort,
                        requestId = req.requestId,
                        approved = approved,
                        packageName = req.packageName,
                        minutesGranted = minutes,
                        hmacSecretHex = latest.invite.hmacSecretHex,
                        familyId = latest.familyId
                    )
                    stateStore.setSyncStatus(res.message, isError = !res.success)
                } else if (!cloudMsg.isNullOrBlank()) {
                    stateStore.setSyncStatus(cloudMsg, isError = cloudMsg.contains("denied", ignoreCase = true) || cloudMsg.contains("403"))
                }
            } finally {
                isSyncing = false
            }
        }
    }

    fun handleDirectBonusGrant(minutes: Int, packageName: String = "device.all", appName: String = "All Apps Bonus", reason: String = "Direct bonus time granted by parent") {
        val safeMins = minutes.coerceIn(5, 120)
        stateStore.grantDirectBonus(safeMins)
        scope.launch {
            isSyncing = true
            try {
                val snap = stateStore.state.value
                val cloud = snap.parentCloudSession
                if (cloud != null) {
                    val directRes = CloudSyncClient.createDirectBonusGrantInCloud(
                        parentSession = cloud,
                        childId = snap.childId,
                        childName = snap.childName,
                        packageName = packageName,
                        appName = appName,
                        minutes = safeMins,
                        reason = reason
                    )
                    if (!directRes.refreshedToken.isNullOrBlank()) {
                        stateStore.updateParentCloudSession(
                            cloud.copy(
                                idToken = directRes.refreshedToken!!,
                                refreshToken = directRes.refreshedRefreshToken?.ifBlank { cloud.refreshToken } ?: cloud.refreshToken,
                                idTokenExpiresAtMs = if (directRes.refreshedExpiresAtMs > 0L) directRes.refreshedExpiresAtMs else cloud.idTokenExpiresAtMs
                            )
                        )
                    }
                    stateStore.setSyncStatus(directRes.message, isError = !directRes.success)
                    val reqRes = CloudSyncClient.fetchFamilyRequests(
                        stateStore.state.value.parentCloudSession ?: cloud,
                        snap.childId
                    )
                    if (reqRes.success) stateStore.setCloudRequests(reqRes.requests)
                }
                publishPendingPolicyIfNeeded()
            } finally {
                isSyncing = false
            }
        }
    }

    val pendingCount = uiState.mergedRequests.count { it.status == "PENDING" }

    FamilyGuardTheme {
        if (!uiState.onboardingCompleted) {
            GuardianOnboardingScreen(
                defaultFamilyName = uiState.familyName,
                defaultChildName = uiState.childName,
                onSwitchRole = onSwitchRole,
                onComplete = { familyName, pin, childName, ageBand, cloudToken ->
                    stateStore.completeOnboarding(
                        familyName = familyName,
                        guardianPin = pin,
                        firstChildName = childName,
                        ageBand = ageBand,
                        cloudTokenRaw = cloudToken
                    )
                }
            )
            return@FamilyGuardTheme
        }

        Scaffold(
            containerColor = FamilyGuardColors.NeutralBackground,
            topBar = {
                ParentTopBar(
                    title = "${IpLegalNotice.PRODUCT_NAME} v3.1 · ${currentDestination.title}",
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                MultiChildSwitcherBar(
                    uiState = uiState,
                    onSelectChild = { stateStore.selectChild(it) },
                    onAddChildClick = { showAddChildDialog = true }
                )

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (currentDestination) {
                        ParentDestination.Home -> ParentHomeScreen(
                            uiState = uiState,
                            isSyncing = isSyncing,
                            onSyncNow = { syncNow(pushPolicy = true, pullTelemetry = true) },
                            onToggleInstantLock = { locked ->
                                stateStore.toggleInstantLock(locked)
                                syncNow(pushPolicy = true, pullTelemetry = true)
                            },
                            onGrantDirectBonus = { mins ->
                                handleDirectBonusGrant(mins)
                            },
                            onOpenPolicyHistory = { showPolicyHistoryDialog = true },
                            onGoToDevices = { currentDestination = ParentDestination.Devices },
                            onGoToRules = { currentDestination = ParentDestination.Rules },
                            onGoToAudit = { currentDestination = ParentDestination.Settings }
                        )

                        ParentDestination.Devices -> ParentDevicesScreen(
                            uiState = uiState,
                            discoveredPeers = discoveredPeers,
                            isDiscovering = isDiscovering,
                            isSyncing = isSyncing,
                            isGeneratingPairingQr = isGeneratingPairingQr,
                            pairingStatusMessage = pairingStatusMessage,
                            pairingStatusIsError = pairingStatusIsError,
                            isAuthBusy = isAuthBusy,
                            inAppAuthMessage = inAppAuthMessage,
                            awaitingEmailVerification = pendingAuthResult != null,
                            onInAppAuth = { email, pwd, isSignUp, inviteCode ->
                                handleInAppGuardianAuth(email, pwd, isSignUp, inviteCode)
                            },
                            onPasswordReset = { email -> handlePasswordReset(email) },
                            onResendVerification = { handleResendVerification() },
                            onRefreshVerification = { inviteCode -> handleRefreshVerification(inviteCode) },
                            onRegenerateInvite = { stateStore.regeneratePairingInvite() },
                            onIssueCloudChildPairing = { issueCloudChildPairingSession() },
                            onCancelCloudChildPairing = { cancelActivePairingSession() },
                            onRenameCloudDevice = { devId, newName -> renameCloudDeviceNow(devId, newName) },
                            onRefreshDiscovery = {
                                syncClient.stopDiscovery()
                                syncClient.startDiscovery()
                            },
                            onConnectPeer = { host, port -> connectPeerAndSync(host, port) },
                            onRevokeChild = { revokeChildNow() },
                            onLinkCloudToken = { raw ->
                                val ok = stateStore.applyCloudToken(raw)
                                if (ok) {
                                    syncNow(pushPolicy = false, pullTelemetry = false)
                                }
                                ok
                            }
                        )

                        ParentDestination.Rules -> ParentRulesScreen(
                            uiState = uiState,
                            isSyncing = isSyncing,
                            onUpdateDailyLimit = { stateStore.updateDailyLimit(it) },
                            onUpdateBedtime = { en, wkS, wkE, wkndS, wkndE ->
                                stateStore.updateBedtime(en, wkS, wkE, wkndS, wkndE)
                            },
                            onUpsertScheduleWindow = { win -> stateStore.upsertScheduleWindow(win) },
                            onToggleScheduleWindow = { id, en -> stateStore.toggleScheduleWindow(id, en) },
                            onRemoveScheduleWindow = { id -> stateStore.removeScheduleWindow(id) },
                            onUpdateCategoryLimit = { cat, mins ->
                                stateStore.updateCategoryLimit(cat, mins)
                            },
                            onUpsertAppRule = { pkg, name, cat, mins, blocked ->
                                stateStore.upsertAppRule(pkg, name, cat, mins, blocked)
                            },
                            onToggleVpnFilter = { stateStore.toggleVpnFilter(it) },
                            onToggleWebCategory = { cat, blk -> stateStore.toggleWebCategory(cat, blk) },
                            onAddBlockedDomain = { stateStore.addCustomBlockedDomain(it) },
                            onRemoveBlockedDomain = { stateStore.removeCustomBlockedDomain(it) },
                            onAddAllowedDomain = { stateStore.addCustomAllowedDomain(it) },
                            onRemoveAllowedDomain = { stateStore.removeCustomAllowedDomain(it) },
                            onImportDomainRules = { raw -> stateStore.importDomainRules(raw) },
                            onExportDomainRulesCsv = { stateStore.exportDomainRulesCsv() },
                            onExportDomainRulesJson = { stateStore.exportDomainRulesJson() },
                            onPushPolicy = { syncNow(pushPolicy = true, pullTelemetry = true) },
                            onShowPolicyQr = { showPolicyQrDialog = true }
                        )

                        ParentDestination.Requests -> ParentRequestsScreen(
                            uiState = uiState,
                            isSyncing = isSyncing,
                            onRefresh = { syncNow(pushPolicy = false, pullTelemetry = true) },
                            onApprove = { req, mins -> handleExtraTimeDecision(req, true, mins) },
                            onReject = { req -> handleExtraTimeDecision(req, false, 0) },
                            onGrantDirectBonus = { mins, pkg, appName ->
                                handleDirectBonusGrant(mins, pkg, appName)
                            }
                        )

                        ParentDestination.Settings -> ParentSettingsScreen(
                            uiState = uiState,
                            isDeletingFamily = isDeletingFamily,
                            isDeletingAccount = isDeletingAccount,
                            accountDeletionFeedback = accountDeletionFeedback,
                            isFeedbackBusy = isFeedbackBusy,
                            feedbackBanner = feedbackBanner,
                            diagnosticPreview = stateStore.buildSanitizedDiagnosticsPreview(),
                            onSubmitFeedback = { cat, desc, attachDiag, previewedDiag ->
                                submitFeedbackNow(cat, desc, attachDiag, previewedDiag)
                            },
                            onRefreshFeedbackHistory = { refreshFeedbackHistoryNow() },
                            onUpdateNames = { fam, child ->
                                val activeBefore = stateStore.state.value.activeChild
                                stateStore.updateProfileNames(fam, child)
                                val session = stateStore.state.value.parentCloudSession
                                if (session != null && activeBefore.cloudSyncState != ChildCloudSyncState.PENDING_CREATE) {
                                    scope.launch {
                                        val res = CloudSyncClient.updateChildProfileMetadata(
                                            parentSession = session,
                                            childId = activeBefore.childId,
                                            displayName = child,
                                            ageBand = activeBefore.ageBand,
                                            avatarId = activeBefore.avatarId,
                                            status = activeBefore.status
                                        )
                                        if (res.success) {
                                            stateStore.markChildMetadataSynced(activeBefore.childId, activeBefore.status, res.message)
                                        } else {
                                            stateStore.markChildMetadataFailed(activeBefore.childId, res.message)
                                        }
                                    }
                                }
                            },
                            onUpdateGuardianPin = { pin ->
                                val newHash = stateStore.updateGuardianPin(pin)
                                val session = uiState.parentCloudSession
                                if (newHash != null && session != null) {
                                    scope.launch {
                                        val secRes = CloudSyncClient.updateGuardianSecurityPinHash(session, newHash)
                                        if (secRes.success) {
                                            CloudSyncClient.migrateLegacyGuardianPinVerifier(
                                                parentSession = session.copy(
                                                    idToken = secRes.refreshedToken ?: session.idToken,
                                                    refreshToken = secRes.refreshedRefreshToken ?: session.refreshToken,
                                                    idTokenExpiresAtMs = if (secRes.refreshedExpiresAtMs > 0L) secRes.refreshedExpiresAtMs else session.idTokenExpiresAtMs,
                                                    guardianPinHash = newHash
                                                ),
                                                fallbackPinHash = newHash,
                                                childIds = uiState.children.map { it.childId }
                                            )
                                        }
                                        stateStore.setSyncStatus(secRes.message, isError = !secRes.success)
                                    }
                                }
                            },
                            onIssueChildUnlockToken = { actionScope ->
                                stateStore.issueOneTimeChildUnlockToken(actionScope = actionScope)
                            },
                            onUpdateNotificationPrefs = { prefs ->
                                stateStore.updateNotificationPrefs(prefs)
                                val session = uiState.parentCloudSession
                                if (session != null) {
                                    scope.launch {
                                        val res = CloudSyncClient.updateFamilyNotificationPrefs(session, prefs)
                                        res.refreshedSession?.let { stateStore.updateParentCloudSession(it) }
                                    }
                                }
                            },
                            onRemoveActiveChild = {
                                val targetBefore = stateStore.state.value.activeChild
                                val shouldArchive = !targetBefore.isArchived
                                val updated = stateStore.setChildArchived(targetBefore.childId, archive = shouldArchive)
                                val session = stateStore.state.value.parentCloudSession
                                if (updated != null && session != null && updated.cloudSyncState != ChildCloudSyncState.PENDING_CREATE) {
                                    scope.launch {
                                        val res = CloudSyncClient.archiveOrRestoreChildInCloud(
                                            parentSession = session,
                                            childId = updated.childId,
                                            displayName = updated.displayName,
                                            ageBand = updated.ageBand,
                                            avatarId = updated.avatarId,
                                            archive = shouldArchive
                                        )
                                        if (res.success) {
                                            stateStore.markChildMetadataSynced(updated.childId, updated.status, res.message)
                                        } else {
                                            stateStore.markChildMetadataFailed(updated.childId, res.message)
                                        }
                                    }
                                }
                            },
                            onExportPrivacyJson = { stateStore.exportPrivacyJson() },
                            onDeleteEntireFamily = { deleteEntireFamilyNow() },
                            onDeleteGuardianAccount = { password, deleteFamilyFirst ->
                                deleteGuardianAuthAccountNow(password, deleteFamilyFirst)
                            },
                            onResetFamily = { stateStore.resetFamily() },
                            onShowAbout = { showAboutDialog = true },
                            onSwitchRole = onSwitchRole
                        )
                    }
                }
            }
        }

        if (showPolicyQrDialog) {
            SignedPolicyQrDialog(
                uiState = uiState,
                onDismiss = { showPolicyQrDialog = false }
            )
        }

        if (showPolicyHistoryDialog) {
            PolicyHistoryDialog(
                childName = uiState.childName,
                currentVersion = uiState.policy.version,
                history = uiState.policyHistory.filter { it.childId == uiState.childId || it.childId.isBlank() },
                onDismiss = { showPolicyHistoryDialog = false },
                onRestore = { entry ->
                    stateStore.rollbackToRevision(entry)
                    showPolicyHistoryDialog = false
                    syncNow(pushPolicy = true, pullTelemetry = false)
                }
            )
        }

        if (showAddChildDialog) {
            AddChildProfileDialog(
                onDismiss = { showAddChildDialog = false },
                onAdd = { name, band ->
                    val created = stateStore.addChildProfile(name, band)
                    showAddChildDialog = false
                    val session = stateStore.state.value.parentCloudSession
                    if (created != null && session != null) {
                        scope.launch {
                            val res = CloudSyncClient.createChildProfileInCloud(
                                parentSession = session,
                                childId = created.childId,
                                displayName = created.displayName,
                                ageBand = created.ageBand,
                                policy = created.policy,
                                avatarId = created.avatarId
                            )
                            res.refreshedSession?.let { stateStore.updateParentCloudSession(it) }
                            if (res.success) {
                                stateStore.markChildCreateSynced(created.childId, res.message)
                            } else {
                                stateStore.markChildCreateFailed(created.childId, res.message)
                            }
                        }
                    }
                }
            )
        }

        // FG30-FR-013 Multi-Guardian Policy Conflict Resolution Dialog
        val conflictRemote = uiState.pendingConflictRemotePolicy
        if (conflictRemote != null) {
            AlertDialog(
                onDismissRequest = { },
                title = {
                    Text(
                        text = "Policy Version Conflict Detected",
                        fontWeight = FontWeight.Bold,
                        color = FamilyGuardColors.ErrorText
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Another Guardian device or the Web Console published Cloud policy v${conflictRemote.version} while this phone had local draft v${uiState.policy.version}.",
                            fontSize = 13.sp,
                            color = FamilyGuardColors.BodyText
                        )
                        Text(
                            text = "Cloud v${conflictRemote.version}: Daily ${conflictRemote.dailyTotalLimitMinutes}m · Lock ${if (conflictRemote.instantLockActive) "ON" else "OFF"}\nLocal v${uiState.policy.version}: Daily ${uiState.policy.dailyTotalLimitMinutes}m · Lock ${if (uiState.policy.instantLockActive) "ON" else "OFF"}",
                            fontSize = 12.sp,
                            color = FamilyGuardColors.SecondaryText
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            stateStore.prepareConflictForceOverwrite()
                            scope.launch { publishPendingPolicyIfNeeded(forceOverwrite = true) }
                        }
                    ) {
                        Text("Overwrite Cloud")
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { stateStore.resolveConflictUseCloud() }) {
                        Text("Rebase to Cloud")
                    }
                }
            )
        }

        if (showAboutDialog) {
            AboutLegalDialog(onDismiss = { showAboutDialog = false })
        }
    }
}

@Composable
private fun GuardianOnboardingScreen(
    defaultFamilyName: String,
    defaultChildName: String,
    onSwitchRole: () -> Unit,
    onComplete: (familyName: String, guardianPin: String, childName: String, ageBand: String, cloudToken: String?) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var familyName by remember { mutableStateOf(defaultFamilyName) }
    var guardianPin by remember { mutableStateOf("") }
    var childName by remember { mutableStateOf(defaultChildName) }
    var selectedAgeBand by remember { mutableStateOf("9_TO_12") }
    var cloudTokenInput by remember { mutableStateOf("") }
    var dpdpAccepted by remember { mutableStateOf(false) }

    val pinValid = guardianPin.length in 4..6
    val canProceed = familyName.isNotBlank() && childName.isNotBlank() && pinValid && dpdpAccepted

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = FamilyGuardColors.NeutralBackground
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.PrimaryNavy)
                ) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "${IpLegalNotice.PRODUCT_NAME} v3.0 Parent Setup",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "Zero-Cost Starter Tier Hybrid Controls • Direct In-App Auth • DPDP Act 2023 Compliant",
                            fontSize = 12.sp,
                            color = Color(0xFFCBD5E1)
                        )
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("1. Guardian & Anti-Tamper PIN", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                        OutlinedTextField(
                            value = familyName,
                            onValueChange = { familyName = it },
                            label = { Text("Family Name") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = guardianPin,
                            onValueChange = { guardianPin = it.filter { ch -> ch.isDigit() }.take(6) },
                            label = { Text("Guardian Anti-Tamper PIN (4–6 digits)") },
                            placeholder = { Text("e.g. 2468") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Text(
                            text = "Stored as salted SHA-256 hash. Required on the Child phone before pausing VPN Shield, stopping monitoring, or unpairing.",
                            fontSize = 11.sp,
                            color = FamilyGuardColors.SecondaryText
                        )
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("2. First Child Profile & Age Band", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                        OutlinedTextField(
                            value = childName,
                            onValueChange = { childName = it },
                            label = { Text("Child Display Name") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Text("Select DPDP Age Band (auto-sets safe bedtime & category defaults):", fontSize = 12.sp, color = FamilyGuardColors.SecondaryText)
                        AGE_BAND_OPTIONS.forEach { (code, label) ->
                            val selected = selectedAgeBand == code
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) FamilyGuardColors.AccentBlueSubtle else FamilyGuardColors.NeutralBackground)
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) FamilyGuardColors.AccentBlue else FamilyGuardColors.DividerBorder,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable { selectedAgeBand = code }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(label, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, color = FamilyGuardColors.PrimaryNavy)
                                if (selected) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = FamilyGuardColors.AccentBlue, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("3. Optional Web Cloud Console Link", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                        Text(
                            text = "Paste a FGCLOUD2 token from the FamilyGuard Web Console for cross-network Firebase sync, or leave blank to start in Offline LAN mode.",
                            fontSize = 11.sp,
                            color = FamilyGuardColors.SecondaryText
                        )
                        OutlinedTextField(
                            value = cloudTokenInput,
                            onValueChange = { cloudTokenInput = it },
                            label = { Text("Guardian FGPARENT2: Token (Optional)") },
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 2
                        )
                        TextButton(
                            onClick = {
                                val pasted = clipboard.getText()?.text.orEmpty()
                                if (pasted.isNotBlank()) cloudTokenInput = pasted
                            }
                        ) {
                            Text("Paste from Clipboard")
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("4. DPDP Act 2023 Verifiable Parental Consent", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                        Text(
                            text = "FamilyGuard uses transparent, zero-TLS-decryption DNS filtering and local app-usage metering strictly for child digital safety. No keylogging, no SMS/call reading, and no hidden surveillance.",
                            fontSize = 12.sp,
                            color = FamilyGuardColors.SecondaryText
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { dpdpAccepted = !dpdpAccepted },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = dpdpAccepted, onCheckedChange = { dpdpAccepted = it })
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "I confirm I am the parent or lawful guardian and grant verifiable consent under DPDP Act 2023.",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = FamilyGuardColors.PrimaryNavy
                            )
                        }

                        Button(
                            onClick = {
                                onComplete(
                                    familyName,
                                    guardianPin,
                                    childName,
                                    selectedAgeBand,
                                    cloudTokenInput.trim().takeIf {
                                        it.startsWith("FGPARENT2:") || it.startsWith("FGCLOUD2:")
                                    }
                                )
                            },
                            enabled = canProceed,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.AccentBlue)
                        ) {
                            Text("Complete Guardian Onboarding", fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = onSwitchRole,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Switch Device Mode (Parent / Child)")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiChildSwitcherBar(
    uiState: ParentAppUiState,
    onSelectChild: (String) -> Unit,
    onAddChildClick: () -> Unit
) {
    Surface(
        color = FamilyGuardColors.SurfaceWhite,
        shadowElevation = 1.dp
    ) {
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(uiState.children) { child ->
                val selected = child.childId == uiState.selectedChildId
                val statusSuffix = buildString {
                    if (child.isArchived) append(" · Archived")
                    if (child.cloudSyncState != ChildCloudSyncState.SYNCED) append(" · Pending Sync")
                    if (child.hasMetadataConflict) append(" · Conflict")
                }
                FilterChip(
                    selected = selected,
                    onClick = { onSelectChild(child.childId) },
                    label = {
                        Text(
                            text = "${child.displayName} (${child.ageBand.replace("_", " ")})$statusSuffix",
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
            item {
                AssistChip(
                    onClick = onAddChildClick,
                    label = { Text("Add Child", fontSize = 12.sp) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add Child",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun AddChildProfileDialog(
    onDismiss: () -> Unit,
    onAdd: (name: String, ageBand: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var ageBand by remember { mutableStateOf("9_TO_12") }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Add Child Profile", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = FamilyGuardColors.PrimaryNavy)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Child Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("DPDP Age Band", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FamilyGuardColors.PrimaryNavy)
                AGE_BAND_OPTIONS.forEach { (code, label) ->
                    val selected = ageBand == code
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) FamilyGuardColors.AccentBlueSubtle else FamilyGuardColors.NeutralBackground)
                            .clickable { ageBand = code }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, fontSize = 11.sp, color = FamilyGuardColors.PrimaryNavy)
                        if (selected) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = FamilyGuardColors.AccentBlue, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = { onAdd(name, ageBand) },
                        enabled = name.isNotBlank(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Create")
                    }
                }
            }
        }
    }
}

@Composable
private fun ParentHomeScreen(
    uiState: ParentAppUiState,
    isSyncing: Boolean,
    onSyncNow: () -> Unit,
    onToggleInstantLock: (Boolean) -> Unit,
    onGrantDirectBonus: (Int) -> Unit,
    onOpenPolicyHistory: () -> Unit,
    onGoToDevices: () -> Unit,
    onGoToRules: () -> Unit,
    onGoToAudit: () -> Unit
) {
    val tel = uiState.telemetry
    val policy = uiState.policy
    val latestCriticalAlert = uiState.auditLogs.firstOrNull { it.severity == "CRITICAL" }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (uiState.isPrivateDnsRiskActive) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF3C7))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFB45309))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Private DNS Bypass Risk Detected",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFB45309)
                            )
                            Text(
                                text = "Android Private DNS is enabled on ${uiState.childName}'s phone and may bypass local UDP 53 web filtering.",
                                fontSize = 11.sp,
                                color = Color(0xFF92400E)
                            )
                        }
                    }
                }
            }
        }

        if (uiState.isHeartbeatMissing) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.ErrorSurface)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = FamilyGuardColors.ErrorText)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Child Heartbeat Missing (>10 min)",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = FamilyGuardColors.ErrorText
                            )
                            Text(
                                text = "Child device may be offline, powered off, or restricted by OEM battery optimization.",
                                fontSize = 11.sp,
                                color = FamilyGuardColors.ErrorText
                            )
                        }
                    }
                }
            }
        }

        if (latestCriticalAlert != null) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.ErrorSurface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onGoToAudit() }
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = FamilyGuardColors.ErrorText)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Security / Tamper Alert: ${latestCriticalAlert.action}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = FamilyGuardColors.ErrorText
                            )
                            Text(
                                text = "${latestCriticalAlert.details} · Tap to view Audit Log",
                                fontSize = 11.sp,
                                color = FamilyGuardColors.ErrorText
                            )
                        }
                    }
                }
            }
        }

        // Connectivity vs Policy Lifecycle Header Card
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
                                text = uiState.childName,
                                style = MaterialTheme.typography.titleLarge,
                                color = FamilyGuardColors.PrimaryNavy,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Connectivity: ${uiState.connectivityLabel}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = FamilyGuardColors.AccentBlue
                            )
                            Text(
                                text = "Policy Lifecycle: Published v${policy.version} · Received v${uiState.receivedPolicyVersion} · Enforced v${uiState.enforcedPolicyVersion}",
                                fontSize = 11.sp,
                                color = FamilyGuardColors.SecondaryText
                            )
                            Text(
                                text = "Mode: ${uiState.activeProvisioningMode.replace("_", " ")}",
                                fontSize = 11.sp,
                                color = FamilyGuardColors.MutedText
                            )
                        }
                        StatusChip(status = uiState.enforcementStatus)
                    }

                    val diag = uiState.syncDiagnostics
                    val diagColor = when (diag.state) {
                        SyncConnectionState.IN_SYNC -> FamilyGuardColors.StatusEnforcedText
                        SyncConnectionState.CONNECTED_SYNCING, SyncConnectionState.RECONNECTING -> FamilyGuardColors.AccentBlue
                        SyncConnectionState.OFFLINE, SyncConnectionState.SYNC_FAILED, SyncConnectionState.CONFLICT -> FamilyGuardColors.ErrorText
                    }
                    Text(
                        text = "Sync State: ${diag.state.label} (${diag.activeTransport}) · Outbox: ${diag.pendingOutboxCount} pending",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = diagColor
                    )
                    Text(
                        text = uiState.syncStatusMessage,
                        fontSize = 12.sp,
                        color = FamilyGuardColors.SecondaryText,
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
                            Text(if (isSyncing) "Syncing..." else "Sync Now", fontSize = 12.sp)
                        }

                        OutlinedButton(
                            onClick = onOpenPolicyHistory,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("History", fontSize = 12.sp)
                        }

                        OutlinedButton(
                            onClick = onGoToDevices,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Devices", fontSize = 12.sp)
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
                            "Immediately lock ${uiState.childName}'s phone screen for dinner, homework, or bedtime."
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

        // Direct Spontaneous Bonus Grants Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Direct Bonus Screen Time (Monotonic Timer)",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    Text(
                        text = "Reward ${uiState.childName} instantly without waiting for a request. Tamper-proof countdown uses hardware uptime.",
                        fontSize = 12.sp,
                        color = FamilyGuardColors.SecondaryText
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(15, 30, 60).forEach { mins ->
                            OutlinedButton(
                                onClick = { onGrantDirectBonus(mins) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("+${mins}m", fontWeight = FontWeight.Bold, color = FamilyGuardColors.AccentBlue)
                            }
                        }
                    }
                }
            }
        }

        // Daily Screen Time & Bedtime Summary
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
                            text = "Daily Budget & Bedtime",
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
                    Text(
                        text = if (policy.bedtimeEnabled) {
                            "Bedtime ON • Weekdays ${policy.bedtimeWeekdayStart}–${policy.bedtimeWeekdayEnd} • Weekends ${policy.bedtimeWeekendStart}–${policy.bedtimeWeekendEnd}"
                        } else {
                            "Bedtime schedule disabled"
                        },
                        fontSize = 12.sp,
                        color = FamilyGuardColors.SecondaryText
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
                freshnessTimestamp = if (uiState.lastSyncedAtMillis != null) "Auto-Sync Active" else "Not synced yet"
            )
        }

        // FR-036 Daily Usage & Category Breakdown Summary Card
        item {
            val usageReport = remember(tel, policy) {
                UsageSummaryAggregator.summarize(tel, policy)
            }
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
                        Text(
                            text = "Usage & Category Summary",
                            style = MaterialTheme.typography.titleMedium,
                            color = FamilyGuardColors.PrimaryNavy
                        )
                        Text(
                            text = "${usageReport.utilizationPercent}% of daily cap",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (usageReport.utilizationPercent >= 90) FamilyGuardColors.ErrorText else FamilyGuardColors.AccentBlue
                        )
                    }
                    usageReport.categoryBreakdown.forEach { cat ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(FamilyGuardColors.NeutralBackground, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(cat.category, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FamilyGuardColors.PrimaryNavy)
                            Text(
                                text = "${cat.usedMinutes}m / ${cat.limitMinutes}m (${cat.percentOfLimit}%)",
                                fontSize = 11.sp,
                                color = if (cat.percentOfLimit >= 100) FamilyGuardColors.ErrorText else FamilyGuardColors.SecondaryText
                            )
                        }
                    }
                    // FR-023 / FR-028 Truthful Hardware Capability Disclosure
                    val provMode = tel?.provisioningMode ?: uiState.activeCloudDevice?.provisioningMode ?: "STANDARD_COMPANION"
                    Text(
                        text = if (provMode == "MANAGED_DEVICE_OWNER") {
                            "Hardware Capability: Managed Device Owner — OS package suspension & uninstall block active."
                        } else {
                            "Hardware Capability: Standard Companion — overlay lock & local DNS filter active. Uninstall protection is not supported without Managed Device Owner provisioning."
                        },
                        fontSize = 11.sp,
                        color = FamilyGuardColors.MutedText
                    )
                }
            }
        }

        // Permission Health Readout (including Battery Optimization)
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
                        PermissionStatusLine("Usage Access (App & Category Quotas)", tel.usageAccessGranted)
                        PermissionStatusLine("Display Over Apps (Lock Overlay)", tel.overlayGranted)
                        PermissionStatusLine("Local VPN Web Shield", tel.vpnRunning)
                        PermissionStatusLine("Battery Optimization Exempt", tel.batteryUnoptimized)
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
                                Text("${app.category} • ${app.packageName}", fontSize = 11.sp, color = FamilyGuardColors.MutedText)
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
    isGeneratingPairingQr: Boolean,
    pairingStatusMessage: String?,
    pairingStatusIsError: Boolean,
    isAuthBusy: Boolean,
    inAppAuthMessage: String?,
    awaitingEmailVerification: Boolean,
    onInAppAuth: (email: String, password: String, isSignUp: Boolean, pilotInviteCode: String) -> Unit,
    onPasswordReset: (email: String) -> Unit,
    onResendVerification: () -> Unit,
    onRefreshVerification: (pilotInviteCode: String) -> Unit,
    onRegenerateInvite: () -> Unit,
    onIssueCloudChildPairing: () -> Unit,
    onCancelCloudChildPairing: () -> Unit,
    onRenameCloudDevice: (deviceId: String, newName: String) -> Unit,
    onRefreshDiscovery: () -> Unit,
    onConnectPeer: (hostIp: String, port: Int) -> Unit,
    onRevokeChild: () -> Unit,
    onLinkCloudToken: (String) -> Boolean
) {
    val clipboard = LocalClipboardManager.current
    var manualIp by remember(uiState.childHostIp) { mutableStateOf(uiState.childHostIp) }
    var manualPort by remember(uiState.childPort) { mutableStateOf(uiState.childPort.toString()) }
    var cloudTokenInput by remember { mutableStateOf("") }
    var cloudTokenError by remember { mutableStateOf<String?>(null) }
    var showRevokeConfirm by remember { mutableStateOf(false) }
    var authEmail by remember { mutableStateOf(uiState.parentCloudSession?.email ?: "") }
    var authPassword by remember { mutableStateOf("") }
    var pilotInviteCode by remember { mutableStateOf("") }
    var renameDialogDeviceId by remember { mutableStateOf<String?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var diagItems by remember { mutableStateOf<List<CloudDiagnosticCheckItem>>(emptyList()) }
    var isRunningDiag by remember { mutableStateOf(false) }
    val diagScope = rememberCoroutineScope()

    val qrString = remember(uiState.invite) { uiState.invite.toQrString() }
    val qrBitmap = remember(qrString) { QrCodeGenerator.generateQrBitmap(qrString, 560) }

    val cloudChildPair = uiState.activeChildPairingPayload
    val cloudChildQrStr = remember(cloudChildPair) { cloudChildPair?.toQrString() }
    val cloudChildQrBmp = remember(cloudChildQrStr) {
        cloudChildQrStr?.let { QrCodeGenerator.generateQrBitmap(it, 560) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // FR-01 / FR-02 / FR-06: Independent Guardian Auth, 100-Family Pilot Gate & Single-Use Pairing
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Guardian Cloud Account (Independent Parent Access)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    val cloud = uiState.parentCloudSession
                    if (cloud != null) {
                        Text(
                            text = "CONNECTED · ${cloud.email.ifBlank { cloud.projectId }} · ${cloud.familyName}${if (cloud.refreshToken.isNotBlank()) " · Auto-Refresh Active" else ""}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = FamilyGuardColors.StatusEnforcedText
                        )
                        Text(
                            text = "ECDSA P-256 Policy Key: ${uiState.guardianPublicKeySpkiB64.take(20)}... · Starter Tier Firestore + AES-GCM LAN.",
                            fontSize = 11.sp,
                            color = FamilyGuardColors.SecondaryText
                        )
                        Button(
                            onClick = onIssueCloudChildPairing,
                            enabled = !isGeneratingPairingQr,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.AccentBlue)
                        ) {
                            if (isGeneratingPairingQr) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Generating 15-Min Child Pairing QR...")
                            } else {
                                Text("Generate 15-Min Single-Use Child Pairing QR (FGCHILD31)")
                            }
                        }

                        if (!pairingStatusMessage.isNullOrBlank()) {
                            Text(
                                text = pairingStatusMessage,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (pairingStatusIsError) FamilyGuardColors.ErrorText else FamilyGuardColors.StatusEnforcedText
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                isRunningDiag = true
                                diagScope.launch {
                                    diagItems = CloudSyncClient.runLiveAuthAndSyncDiagnostic(
                                        parentSession = uiState.parentCloudSession,
                                        activeChildId = uiState.childId,
                                        localPolicyVersion = uiState.policy.version
                                    )
                                    isRunningDiag = false
                                }
                            },
                            enabled = !isRunningDiag,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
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
                                        Text(
                                            text = "[${item.status}] ${item.label}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = badgeColor
                                        )
                                        Text(
                                            text = item.detail,
                                            fontSize = 11.sp,
                                            color = FamilyGuardColors.BodyText
                                        )
                                        if (item.fixHint.isNotBlank()) {
                                            Text(
                                                text = "Fix: ${item.fixHint}",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = FamilyGuardColors.AccentBlue
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (cloudChildPair != null) {
                            val remainingMin = ((cloudChildPair.expiresAtMillis - System.currentTimeMillis()).coerceAtLeast(0L) / 60_000L)
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Single-Use Child Pairing QR for ${cloudChildPair.childName} (${remainingMin}m remaining)",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = FamilyGuardColors.PrimaryNavy
                                )
                                Text(
                                    text = "256-bit high-entropy QR · Zero Guardian credentials · 6-digit cloud fallback disabled",
                                    fontSize = 11.sp,
                                    color = FamilyGuardColors.SecondaryText
                                )
                                if (cloudChildQrBmp != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(210.dp)
                                            .border(2.dp, FamilyGuardColors.AccentBlue, RoundedCornerShape(12.dp))
                                            .padding(8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Image(
                                            bitmap = cloudChildQrBmp.asImageBitmap(),
                                            contentDescription = "Isolated Child Cloud Pairing QR",
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "QR bitmap could not be rendered — use Copy FGCHILD31 Token below to paste on the Child phone.",
                                        fontSize = 11.sp,
                                        color = FamilyGuardColors.ErrorText
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { cloudChildQrStr?.let { clipboard.setText(AnnotatedString(it)) } },
                                        enabled = !cloudChildQrStr.isNullOrBlank()
                                    ) {
                                        Text("Copy FGCHILD31 Token", fontSize = 12.sp)
                                    }
                                    OutlinedButton(
                                        onClick = onCancelCloudChildPairing,
                                        enabled = !isGeneratingPairingQr
                                    ) {
                                        Text("Cancel Session", fontSize = 12.sp, color = FamilyGuardColors.ErrorText)
                                    }
                                }
                            }
                        }

                        // FR-08: Paired Cloud Devices with Rename & 6-State Android OS Permission Matrix
                        val activeCloudDevices = uiState.cloudDevices.filter { it.status != "REVOKED" }
                        if (activeCloudDevices.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                            Text(
                                text = "Paired Cloud Devices (${activeCloudDevices.size})",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = FamilyGuardColors.PrimaryNavy
                            )
                            activeCloudDevices.forEach { dev ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(FamilyGuardColors.NeutralBackground, RoundedCornerShape(10.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = dev.deviceLabel.ifBlank { dev.deviceName },
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = FamilyGuardColors.PrimaryNavy
                                            )
                                            Text(
                                                text = "Connectivity: ${dev.connectivity} · Enforced v${dev.enforcedPolicyVersion} (Recv v${dev.receivedPolicyVersion}) · Battery ${dev.batteryPercent}%",
                                                fontSize = 11.sp,
                                                color = FamilyGuardColors.SecondaryText
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                renameDialogDeviceId = dev.deviceId
                                                renameInput = dev.deviceLabel.ifBlank { dev.deviceName }
                                            }
                                        ) {
                                            Text("Rename", fontSize = 11.sp)
                                        }
                                    }
                                    Text(
                                        text = "OS Permissions · Usage: ${dev.permissions.usageAccess} · Overlay: ${dev.permissions.overlay} · VPN: ${dev.permissions.vpn} · Battery: ${dev.permissions.batteryOptimization} · Admin: ${dev.permissions.deviceAdmin}",
                                        fontSize = 10.sp,
                                        color = if (dev.permissions.isCoreEnforcementHealthy()) {
                                            FamilyGuardColors.StatusEnforcedText
                                        } else {
                                            FamilyGuardColors.ErrorText
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "Sign in or create your Guardian account directly in this app (zero Web Console prerequisite). Existing v3.0 families sign in automatically; new v3.1 families enter a single-use Pilot Invitation Code.",
                            fontSize = 12.sp,
                            color = FamilyGuardColors.SecondaryText
                        )
                        OutlinedTextField(
                            value = authEmail,
                            onValueChange = { authEmail = it },
                            label = { Text("Guardian Email") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = authPassword,
                            onValueChange = { authPassword = it },
                            label = { Text("Password (6+ chars)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = pilotInviteCode,
                            onValueChange = { pilotInviteCode = it.uppercase() },
                            label = { Text("Pilot Invitation Code (new families only)") },
                            placeholder = { Text("FG31-XXXX-XXXX-XXXX") },
                            supportingText = {
                                Text(
                                    text = "Issued by the pilot coordinator (generated via scripts/generate-pilot-invitations.mjs & seeded in Firestore pilotInvitations). Existing v3.0 families & allowlisted Platform Admins leave blank.",
                                    fontSize = 11.sp
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onInAppAuth(authEmail, authPassword, false, pilotInviteCode) },
                                enabled = authEmail.contains("@") && authPassword.length >= 6 && !isAuthBusy,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.AccentBlue)
                            ) {
                                Text(if (isAuthBusy) "Working..." else "Sign In", fontSize = 12.sp)
                            }
                            Button(
                                onClick = { onInAppAuth(authEmail, authPassword, true, pilotInviteCode) },
                                enabled = authEmail.contains("@") && authPassword.length >= 6 && !isAuthBusy,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.AccentBlue)
                            ) {
                                Text("Create Account", fontSize = 12.sp)
                            }
                        }
                        TextButton(
                            onClick = { onPasswordReset(authEmail) },
                            enabled = authEmail.contains("@") && !isAuthBusy,
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("Forgot Password? Send Reset Email", fontSize = 11.sp)
                        }
                        if (awaitingEmailVerification) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = onResendVerification,
                                    enabled = !isAuthBusy,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Resend Verification", fontSize = 11.sp)
                                }
                                Button(
                                    onClick = { onRefreshVerification(pilotInviteCode) },
                                    enabled = !isAuthBusy,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("I Verified · Refresh", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                    if (!inAppAuthMessage.isNullOrBlank()) {
                        Text(
                            text = inAppAuthMessage,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = FamilyGuardColors.AccentBlue
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        text = "Optional: Link Existing Guardian Session (FGPARENT2: Token)",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FamilyGuardColors.SecondaryText
                    )
                    OutlinedTextField(
                        value = cloudTokenInput,
                        onValueChange = {
                            cloudTokenInput = it
                            cloudTokenError = null
                        },
                        label = { Text("Paste Guardian FGPARENT2: Token") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 2
                    )
                    if (cloudTokenError != null) {
                        Text(cloudTokenError!!, fontSize = 11.sp, color = FamilyGuardColors.ErrorText)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val pasted = clipboard.getText()?.text.orEmpty()
                                if (pasted.isNotBlank()) cloudTokenInput = pasted
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Paste", fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                val ok = onLinkCloudToken(cloudTokenInput)
                                if (ok) {
                                    cloudTokenInput = ""
                                    cloudTokenError = null
                                } else {
                                    cloudTokenError = "Invalid token. Copy FGPARENT2: from Web Console → Link Parent Android."
                                }
                            },
                            enabled = cloudTokenInput.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Link Guardian Cloud", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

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
                        text = "Pair ${uiState.childName}'s Phone (LAN / QR)",
                        style = MaterialTheme.typography.titleLarge,
                        color = FamilyGuardColors.PrimaryNavy,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Scan this offline LAN QR code in FamilyGuard Child Mode (AES-256-GCM local Wi-Fi only; zero Guardian PIN hash included), or enter the local LAN code.",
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
                                    Text("Connect", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Manual IP Fallback & Remote Revoke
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

                    if (uiState.childHostIp.isNotBlank() || uiState.telemetry != null) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        OutlinedButton(
                            onClick = { showRevokeConfirm = true },
                            enabled = !isSyncing,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = FamilyGuardColors.ErrorText, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Remote Revoke & Unpair Child Device", color = FamilyGuardColors.ErrorText)
                        }
                    }
                }
            }
        }
    }

    if (showRevokeConfirm) {
        AlertDialog(
            onDismissRequest = { showRevokeConfirm = false },
            title = { Text("Revoke Child Device?") },
            text = {
                Text("This sends an authenticated HMAC-SHA256 revoke command to ${uiState.childName}'s phone, stops local enforcement, and unlinks the device.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRevokeConfirm = false
                        onRevokeChild()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.ErrorText)
                ) {
                    Text("Revoke Now", color = Color.White)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showRevokeConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (renameDialogDeviceId != null) {
        AlertDialog(
            onDismissRequest = { renameDialogDeviceId = null },
            title = { Text("Rename Child Device") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it.take(80) },
                    label = { Text("Device Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targetId = renameDialogDeviceId!!
                        renameDialogDeviceId = null
                        onRenameCloudDevice(targetId, renameInput)
                    },
                    enabled = renameInput.trim().isNotBlank()
                ) {
                    Text("Save Label")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { renameDialogDeviceId = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ParentRulesScreen(
    uiState: ParentAppUiState,
    isSyncing: Boolean,
    onUpdateDailyLimit: (Int) -> Unit,
    onUpdateBedtime: (enabled: Boolean, wkStart: String, wkEnd: String, wkndStart: String, wkndEnd: String) -> Unit,
    onUpsertScheduleWindow: (OfflineScheduleWindow) -> Unit,
    onToggleScheduleWindow: (String, Boolean) -> Unit,
    onRemoveScheduleWindow: (String) -> Unit,
    onUpdateCategoryLimit: (category: String, minutes: Int) -> Unit,
    onUpsertAppRule: (packageName: String, appName: String, category: String, limitMinutes: Int?, blocked: Boolean) -> Unit,
    onToggleVpnFilter: (Boolean) -> Unit,
    onToggleWebCategory: (String, Boolean) -> Unit,
    onAddBlockedDomain: (String) -> Unit,
    onRemoveBlockedDomain: (String) -> Unit,
    onAddAllowedDomain: (String) -> Unit,
    onRemoveAllowedDomain: (String) -> Unit,
    onImportDomainRules: (String) -> DomainRuleImportResult,
    onExportDomainRulesCsv: () -> String,
    onExportDomainRulesJson: () -> String,
    onPushPolicy: () -> Unit,
    onShowPolicyQr: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val policy = uiState.policy
    var dailySlider by remember(policy.dailyTotalLimitMinutes) {
        mutableFloatStateOf(policy.dailyTotalLimitMinutes.toFloat())
    }
    var bedtimeEnabled by remember(policy.bedtimeEnabled) { mutableStateOf(policy.bedtimeEnabled) }
    var wkStart by remember(policy.bedtimeWeekdayStart) { mutableStateOf(policy.bedtimeWeekdayStart) }
    var wkEnd by remember(policy.bedtimeWeekdayEnd) { mutableStateOf(policy.bedtimeWeekdayEnd) }
    var wkndStart by remember(policy.bedtimeWeekendStart) { mutableStateOf(policy.bedtimeWeekendStart) }
    var wkndEnd by remember(policy.bedtimeWeekendEnd) { mutableStateOf(policy.bedtimeWeekendEnd) }

    var schedLabel by remember { mutableStateOf("") }
    var schedStart by remember { mutableStateOf("16:00") }
    var schedEnd by remember { mutableStateOf("18:00") }
    var schedMode by remember { mutableStateOf(OfflineScheduleWindow.MODE_BLOCK_GAMES_SOCIAL) }
    val scheduleOverlapWarnings = remember(policy.scheduleWindows) {
        ScheduleConflictEvaluator.findOverlaps(policy.scheduleWindows)
    }

    var appSearch by remember { mutableStateOf("") }
    var customPkg by remember { mutableStateOf("") }
    var customAppLabel by remember { mutableStateOf("") }
    var customLimitInput by remember { mutableStateOf("15") }
    var domainBlockInput by remember { mutableStateOf("") }
    var domainAllowInput by remember { mutableStateOf("") }
    var bulkDomainInput by remember { mutableStateOf("") }
    var bulkImportNotice by remember { mutableStateOf<String?>(null) }

    // Merge real installed apps reported by Child telemetry with existing policy rules
    val mergedApps = remember(policy.appRules, uiState.telemetry?.installedApps, appSearch) {
        val byPkg = LinkedHashMap<String, MergedPickerApp>()
        policy.appRules.forEach { rule ->
            byPkg[rule.packageName] = MergedPickerApp(
                packageName = rule.packageName,
                appName = rule.appName,
                category = rule.category,
                dailyLimitMinutes = rule.dailyLimitMinutes,
                blocked = rule.blocked,
                installedOnChild = false,
                usedMinutesToday = 0
            )
        }
        uiState.telemetry?.installedApps?.forEach { inst ->
            val existing = byPkg[inst.packageName]
            if (existing != null) {
                byPkg[inst.packageName] = existing.copy(
                    appName = inst.appName.ifBlank { existing.appName },
                    category = if (existing.category == "APP" || existing.category == "GENERAL") inst.category else existing.category,
                    installedOnChild = true,
                    usedMinutesToday = inst.usedMinutesToday
                )
            } else {
                byPkg[inst.packageName] = MergedPickerApp(
                    packageName = inst.packageName,
                    appName = inst.appName,
                    category = inst.category,
                    dailyLimitMinutes = null,
                    blocked = false,
                    installedOnChild = true,
                    usedMinutesToday = inst.usedMinutesToday
                )
            }
        }
        val query = appSearch.trim().lowercase()
        byPkg.values
            .filter {
                query.isBlank() ||
                    it.appName.lowercase().contains(query) ||
                    it.packageName.lowercase().contains(query) ||
                    it.category.lowercase().contains(query)
            }
            .sortedWith(
                compareByDescending<MergedPickerApp> { it.blocked || it.dailyLimitMinutes != null }
                    .thenByDescending { it.usedMinutesToday }
                    .thenByDescending { it.installedOnChild }
                    .thenBy { it.appName.lowercase() }
            )
    }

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
                                text = "${uiState.childName} • Policy Draft v${policy.version}",
                                fontWeight = FontWeight.Bold,
                                color = FamilyGuardColors.PrimaryNavy
                            )
                            Text(
                                text = "Child applied: v${uiState.lastAppliedChildVersion} • Auto-syncs every 25s",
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
                            Text("Push Now", fontSize = 12.sp)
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

        // Bedtime Schedule Editor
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
                            Text("Bedtime Curfew Schedule", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                            Text("Locks device automatically during night curfew hours", fontSize = 11.sp, color = FamilyGuardColors.SecondaryText)
                        }
                        Switch(
                            checked = bedtimeEnabled,
                            onCheckedChange = { enabled ->
                                bedtimeEnabled = enabled
                                onUpdateBedtime(enabled, wkStart, wkEnd, wkndStart, wkndEnd)
                            }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = wkStart,
                            onValueChange = { wkStart = it.take(5) },
                            label = { Text("Weekday Start") },
                            placeholder = { Text("21:00") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = wkEnd,
                            onValueChange = { wkEnd = it.take(5) },
                            label = { Text("Weekday End") },
                            placeholder = { Text("07:00") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = wkndStart,
                            onValueChange = { wkndStart = it.take(5) },
                            label = { Text("Weekend Start") },
                            placeholder = { Text("22:30") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = wkndEnd,
                            onValueChange = { wkndEnd = it.take(5) },
                            label = { Text("Weekend End") },
                            placeholder = { Text("08:00") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }

                    Button(
                        onClick = { onUpdateBedtime(bedtimeEnabled, wkStart, wkEnd, wkndStart, wkndEnd) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Save Bedtime Schedule")
                    }
                }
            }
        }

        // Category Daily Limits
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("App Category Daily Quotas", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                    Text("Enforced automatically across all matching apps installed on the Child phone.", fontSize = 11.sp, color = FamilyGuardColors.SecondaryText)

                    listOf("GAMES", "SOCIAL", "ENTERTAINMENT", "EDUCATION").forEach { cat ->
                        val currentMins = policy.categoryLimits[cat] ?: 45
                        var catSlider by remember(cat, currentMins) { mutableFloatStateOf(currentMins.toFloat()) }
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(cat, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FamilyGuardColors.PrimaryNavy)
                                Text(
                                    text = if (catSlider.toInt() == 0) "BLOCKED" else "${catSlider.toInt()} min / day",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (catSlider.toInt() == 0) FamilyGuardColors.ErrorText else FamilyGuardColors.AccentBlue
                                )
                            }
                            Slider(
                                value = catSlider,
                                onValueChange = { catSlider = it },
                                valueRange = 0f..240f,
                                steps = 15,
                                onValueChangeFinished = { onUpdateCategoryLimit(cat, catSlider.toInt()) }
                            )
                        }
                    }
                }
            }
        }

        // Real Installed App Picker Header + Search
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Real Installed App Picker & Quotas (${mergedApps.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = FamilyGuardColors.PrimaryNavy
                )
                OutlinedTextField(
                    value = appSearch,
                    onValueChange = { appSearch = it },
                    label = { Text("Search installed apps or package...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
        }

        items(mergedApps.take(40)) { app ->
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
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(app.appName, fontWeight = FontWeight.SemiBold, color = FamilyGuardColors.PrimaryNavy)
                                if (app.installedOnChild) {
                                    Text(
                                        text = "ON PHONE",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = FamilyGuardColors.StatusEnforcedText,
                                        modifier = Modifier
                                            .background(FamilyGuardColors.SuccessSurface, RoundedCornerShape(4.dp))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = "${app.category} • ${app.packageName}" + if (app.usedMinutesToday > 0) " • ${app.usedMinutesToday}m today" else "",
                                fontSize = 11.sp,
                                color = FamilyGuardColors.MutedText
                            )
                        }
                        val badgeText = when {
                            app.blocked -> "BLOCKED"
                            app.dailyLimitMinutes != null -> "${app.dailyLimitMinutes}m/d"
                            else -> "Allowed"
                        }
                        Text(
                            text = badgeText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (app.blocked) FamilyGuardColors.ErrorText else FamilyGuardColors.AccentBlue
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { onUpsertAppRule(app.packageName, app.appName, app.category, 1, false) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("1m Test", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { onUpsertAppRule(app.packageName, app.appName, app.category, 30, false) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("30m", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { onUpsertAppRule(app.packageName, app.appName, app.category, null, false) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Allow", fontSize = 11.sp)
                        }
                        Button(
                            onClick = { onUpsertAppRule(app.packageName, app.appName, app.category, app.dailyLimitMinutes, !app.blocked) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (app.blocked) FamilyGuardColors.SuccessText else FamilyGuardColors.ErrorText
                            )
                        ) {
                            Text(if (app.blocked) "Unblock" else "Block", fontSize = 11.sp, color = Color.White)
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
                                onUpsertAppRule(customPkg, customAppLabel, "GENERAL", customLimitInput.toIntOrNull() ?: 15, false)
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
                                onUpsertAppRule(customPkg, customAppLabel, "GENERAL", null, true)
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

                    Text("Always Allowed Domains", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FamilyGuardColors.PrimaryNavy)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = domainAllowInput,
                            onValueChange = { domainAllowInput = it },
                            label = { Text("Allow domain (e.g. bbc.co.uk)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        Button(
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

        // FR-022 Recurring App & Focus Schedules Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "App & Focus Schedules (FR-022)",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    Text(
                        text = "Recurring school, homework, and family focus windows enforced live on the Child device.",
                        fontSize = 12.sp,
                        color = FamilyGuardColors.SecondaryText
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { onUpsertScheduleWindow(OfflineScheduleWindow.presetSchoolHours()) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Text("+ School", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { onUpsertScheduleWindow(OfflineScheduleWindow.presetHomeworkFocus()) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Text("+ Homework", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { onUpsertScheduleWindow(OfflineScheduleWindow.presetFamilyDinner()) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Text("+ Dinner", fontSize = 11.sp)
                        }
                    }

                    if (scheduleOverlapWarnings.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(FamilyGuardColors.ErrorSurface, RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            scheduleOverlapWarnings.forEach { warn ->
                                Text(warn, fontSize = 11.sp, color = FamilyGuardColors.ErrorText, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    if (policy.scheduleWindows.isEmpty()) {
                        Text(
                            text = "No focus schedules yet. Tap a preset above or add a custom window below.",
                            fontSize = 12.sp,
                            color = FamilyGuardColors.MutedText
                        )
                    } else {
                        policy.scheduleWindows.forEach { win ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(FamilyGuardColors.NeutralBackground, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(win.label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = FamilyGuardColors.PrimaryNavy)
                                    Text(
                                        text = "${win.startTime}–${win.endTime} · ${win.mode.replace('_', ' ')}",
                                        fontSize = 11.sp,
                                        color = FamilyGuardColors.SecondaryText
                                    )
                                }
                                Switch(
                                    checked = win.enabled,
                                    onCheckedChange = { onToggleScheduleWindow(win.id, it) }
                                )
                                IconButton(onClick = { onRemoveScheduleWindow(win.id) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove schedule", tint = FamilyGuardColors.ErrorText, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    HorizontalDivider()
                    OutlinedTextField(
                        value = schedLabel,
                        onValueChange = { schedLabel = it },
                        label = { Text("Custom window name (e.g. Reading Time)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = schedStart,
                            onValueChange = { schedStart = it },
                            label = { Text("Start HH:mm") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = schedEnd,
                            onValueChange = { schedEnd = it },
                            label = { Text("End HH:mm") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(
                            OfflineScheduleWindow.MODE_BLOCK_GAMES_SOCIAL to "Block Games",
                            OfflineScheduleWindow.MODE_ALLOW_EDUCATION_ONLY to "Edu Only",
                            OfflineScheduleWindow.MODE_BLOCK_ALL to "Block All"
                        ).forEach { (modeKey, modeLabel) ->
                            val selected = schedMode == modeKey
                            OutlinedButton(
                                onClick = { schedMode = modeKey },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (selected) "✓ $modeLabel" else modeLabel,
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                    Button(
                        onClick = {
                            val cleanLabel = schedLabel.trim().ifBlank { "Focus Window" }
                            onUpsertScheduleWindow(
                                OfflineScheduleWindow(
                                    id = "sched-${System.currentTimeMillis().toString(36)}",
                                    label = cleanLabel,
                                    days = listOf(1, 2, 3, 4, 5),
                                    startTime = schedStart.trim().take(5).ifBlank { "16:00" },
                                    endTime = schedEnd.trim().take(5).ifBlank { "18:00" },
                                    mode = schedMode,
                                    enabled = true
                                )
                            )
                            schedLabel = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Add Focus Schedule Window")
                    }
                }
            }
        }

        // FR-033 Domain Rules Bulk Import / Export Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Domain Rules Bulk Import / Export (FR-033)",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    Text(
                        text = "Paste CSV (domain,BLOCK or domain,ALLOW) or JSON. Hostnames are normalized, deduplicated, and mandatory safety categories cannot be allowlisted.",
                        fontSize = 12.sp,
                        color = FamilyGuardColors.SecondaryText
                    )
                    OutlinedTextField(
                        value = bulkDomainInput,
                        onValueChange = { bulkDomainInput = it },
                        label = { Text("Paste CSV or JSON domain rules") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 5
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val res = onImportDomainRules(bulkDomainInput)
                                val safetyMsg = if (res.safetyBlockedOverrides.isNotEmpty()) {
                                    " · ${res.safetyBlockedOverrides.size} mandatory safety override(s) blocked"
                                } else ""
                                val invalidMsg = if (res.invalidEntries.isNotEmpty()) {
                                    " · ${res.invalidEntries.size} invalid skipped"
                                } else ""
                                bulkImportNotice = "Imported: ${res.blockedDomains.size} blocked, ${res.allowedDomains.size} allowed (${res.duplicatesSkipped} dupes)$safetyMsg$invalidMsg"
                                bulkDomainInput = ""
                            },
                            enabled = bulkDomainInput.isNotBlank(),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Import Rules", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(onExportDomainRulesCsv()))
                                bulkImportNotice = "Copied CSV domain rules to clipboard."
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("CSV", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(onExportDomainRulesJson()))
                                bulkImportNotice = "Copied JSON domain rules to clipboard."
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("JSON", fontSize = 12.sp)
                        }
                    }
                    if (bulkImportNotice != null) {
                        Text(bulkImportNotice!!, fontSize = 11.sp, color = FamilyGuardColors.StatusEnforcedText)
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
    onReject: (OfflineExtraTimeRequest) -> Unit,
    onGrantDirectBonus: (minutes: Int, packageName: String, appName: String) -> Unit
) {
    val allRequests = uiState.mergedRequests
    val pending = allRequests.filter { it.status == "PENDING" }
    val recentResolved = allRequests.filter { it.status != "PENDING" }.take(8)
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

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
                    text = "Extra-Time & Bonus",
                    style = MaterialTheme.typography.titleLarge,
                    color = FamilyGuardColors.PrimaryNavy,
                    fontWeight = FontWeight.Bold
                )
                OutlinedButton(onClick = onRefresh, enabled = !isSyncing) {
                    Text(if (isSyncing) "Syncing..." else "Sync Cloud")
                }
            }
        }

        // Direct Parent-to-Child Bonus Time over Internet (Cloud Firestore)
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Send Direct Bonus Time to ${uiState.childName}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    Text(
                        text = "Works over cellular or separate Wi-Fi via Cloud Firestore — no Child request needed.",
                        fontSize = 11.sp,
                        color = FamilyGuardColors.SecondaryText
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(15, 30, 60).forEach { mins ->
                            Button(
                                onClick = { onGrantDirectBonus(mins, "device.all", "All Apps Bonus") },
                                enabled = !isSyncing,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.AccentBlue)
                            ) {
                                Text("+${mins}m")
                            }
                        }
                    }
                }
            }
        }

        if (pending.isEmpty()) {
            item {
                EmptyStateView(
                    title = "No Pending Requests",
                    description = "When ${uiState.childName} taps 'Ask Parent for +15 Min' on a blocked app, tap Sync Cloud (or wait for 25s auto-sync) to approve or deny it over the internet.",
                    actionButtonText = "Sync Cloud Requests",
                    onActionClick = onRefresh
                )
            }
        } else {
            items(pending) { req ->
                val ttlDeadlineMs = if (req.expiresAtMillis > req.requestedAtMillis) {
                    req.expiresAtMillis
                } else {
                    req.requestedAtMillis + 15 * 60_000L
                }
                val remainingSec = ((ttlDeadlineMs - nowMs) / 1000L).coerceAtLeast(0L)
                val isExpired = remainingSec <= 0L
                val mm = remainingSec / 60L
                val ss = remainingSec % 60L

                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${req.appName} (+${req.requestedMinutes} min)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = FamilyGuardColors.PrimaryNavy
                            )
                            Text(
                                text = if (isExpired) "EXPIRED (>15m TTL)" else "Expires in %02d:%02d".format(mm, ss),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isExpired) FamilyGuardColors.ErrorText else FamilyGuardColors.AccentBlue
                            )
                        }
                        Text(req.packageName, fontSize = 11.sp, color = FamilyGuardColors.MutedText)
                        if (!req.reason.isNullOrBlank()) {
                            Text("Child note: ${req.reason}", fontSize = 13.sp, color = FamilyGuardColors.BodyText)
                        }
                        if (isExpired) {
                            Text(
                                text = "Approval locked: 15-minute request window expired (FR-025). Ask child to submit a fresh request or grant direct bonus time from Home.",
                                fontSize = 11.sp,
                                color = FamilyGuardColors.ErrorText
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onApprove(req, req.requestedMinutes.coerceAtLeast(15)) },
                                enabled = !isExpired && !isSyncing,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.AccentBlue)
                            ) {
                                Text(if (isExpired) "Expired" else "Approve +${req.requestedMinutes}m")
                            }
                            OutlinedButton(
                                onClick = { onReject(req) },
                                enabled = !isSyncing,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (isExpired) "Dismiss" else "Reject", color = FamilyGuardColors.ErrorText)
                            }
                        }
                    }
                }
            }
        }

        if (recentResolved.isNotEmpty()) {
            item {
                Text(
                    text = "Recent Cloud Decisions & Direct Grants",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = FamilyGuardColors.PrimaryNavy
                )
            }
            items(recentResolved) { req ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${req.appName} (+${req.requestedMinutes}m)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FamilyGuardColors.PrimaryNavy)
                            if (!req.reason.isNullOrBlank()) {
                                Text(req.reason, fontSize = 11.sp, color = FamilyGuardColors.SecondaryText)
                            }
                        }
                        Text(
                            text = req.status,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (req.status == "APPROVED" || req.status == "GRANTED_DIRECT") FamilyGuardColors.StatusEnforcedText else FamilyGuardColors.ErrorText
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ParentSettingsScreen(
    uiState: ParentAppUiState,
    isDeletingFamily: Boolean,
    isDeletingAccount: Boolean,
    accountDeletionFeedback: String?,
    isFeedbackBusy: Boolean,
    feedbackBanner: String?,
    diagnosticPreview: SanitizedDiagnosticPayload,
    onSubmitFeedback: (category: String, description: String, attachDiagnostics: Boolean, previewedDiagnostics: SanitizedDiagnosticPayload?) -> Unit,
    onRefreshFeedbackHistory: () -> Unit,
    onUpdateNames: (familyName: String, childName: String) -> Unit,
    onUpdateGuardianPin: (String) -> Unit,
    onIssueChildUnlockToken: (actionScope: String) -> Pair<ParentSignedUnlockToken, String>?,
    onUpdateNotificationPrefs: (GuardianNotificationPrefs) -> Unit,
    onRemoveActiveChild: () -> Unit,
    onExportPrivacyJson: () -> String,
    onDeleteEntireFamily: () -> Unit,
    onDeleteGuardianAccount: (password: String, deleteOwnedFamilyFirst: Boolean) -> Unit,
    onResetFamily: () -> Unit,
    onShowAbout: () -> Unit,
    onSwitchRole: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var famName by remember(uiState.familyName) { mutableStateOf(uiState.familyName) }
    var childLabel by remember(uiState.childName) { mutableStateOf(uiState.childName) }
    var newPin by remember { mutableStateOf("") }
    var pinSavedNotice by remember { mutableStateOf(false) }
    var unlockActionScope by remember { mutableStateOf(ChildUnlockTokenCodec.ACTION_ANY) }
    var issuedUnlockToken by remember { mutableStateOf<Pair<ParentSignedUnlockToken, String>?>(null) }
    var unlockTokenCopied by remember { mutableStateOf(false) }
    var unlockTokenError by remember { mutableStateOf<String?>(null) }
    var severityFilter by remember { mutableStateOf("ALL") }
    var privacyExportNotice by remember { mutableStateOf<String?>(null) }
    var showDeleteFamilyConfirm by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var deleteAccountPassword by remember { mutableStateOf("") }
    var deleteFamilyWithAccount by remember { mutableStateOf(true) }
    var feedbackCategory by remember { mutableStateOf(FeedbackCategory.BUG_REPORT) }
    var feedbackDesc by remember { mutableStateOf("") }
    var attachDiagnostics by remember { mutableStateOf(false) }
    var diagnosticConsentConfirmed by remember { mutableStateOf(false) }

    val blockedDns = uiState.telemetry?.dnsBlockedEvents ?: emptyList()
    val filteredAudits = remember(uiState.auditLogs, severityFilter) {
        if (severityFilter == "ALL") uiState.auditLogs else uiState.auditLogs.filter { it.severity == severityFilter }
    }
    val timeFmt = remember { SimpleDateFormat("dd MMM HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // FR-11 & FR-12: In-App Parent Feedback Centre with Explicit Opt-In Sanitized Diagnostics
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
                                text = "Feedback & Support Centre",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = FamilyGuardColors.PrimaryNavy
                            )
                            Text(
                                text = "Report issues or share ideas directly from Parent Mode (v${IpLegalNotice.VERSION_NAME})",
                                fontSize = 11.sp,
                                color = FamilyGuardColors.SecondaryText
                            )
                        }
                        TextButton(
                            onClick = onRefreshFeedbackHistory,
                            enabled = !isFeedbackBusy
                        ) {
                            Text("Sync History", fontSize = 11.sp)
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(FeedbackCategory.ALL) { cat ->
                            FilterChip(
                                selected = feedbackCategory == cat,
                                onClick = { feedbackCategory = cat },
                                label = { Text(FeedbackCategory.labelFor(cat), fontSize = 11.sp) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = feedbackDesc,
                        onValueChange = { feedbackDesc = it.take(2000) },
                        label = { Text("Describe the issue or suggestion (min 5 chars)") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 5
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Attach Technical Diagnostics (Optional)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = FamilyGuardColors.PrimaryNavy
                            )
                            Text(
                                text = "Off by default · Scrubbed text metadata only (90-day retention)",
                                fontSize = 10.sp,
                                color = FamilyGuardColors.SecondaryText
                            )
                        }
                        Switch(
                            checked = attachDiagnostics,
                            onCheckedChange = {
                                attachDiagnostics = it
                                if (!it) diagnosticConsentConfirmed = false
                            }
                        )
                    }

                    val frozenPreview = remember(attachDiagnostics, diagnosticPreview.policyVersionNumber, diagnosticPreview.errorCode, diagnosticPreview.syncState) {
                        DiagnosticScrubber.sanitizePayload(diagnosticPreview)
                    }
                    var visibleFeedbackCount by remember { mutableStateOf(10) }

                    if (attachDiagnostics) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(FamilyGuardColors.NeutralBackground, RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Exact Sanitized Diagnostic Payload Preview (Committed Byte-for-Byte)",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = FamilyGuardColors.PrimaryNavy
                            )
                            frozenPreview.toPreviewMap().forEach { (k, v) ->
                                Text("$k: $v", fontSize = 10.sp, color = FamilyGuardColors.BodyText)
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text(
                                text = "Strictly Excluded:",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = FamilyGuardColors.StatusEnforcedText
                            )
                            SanitizedDiagnosticPayload.EXCLUDED_DATA_STATEMENT.forEach { excl ->
                                Text("• $excl", fontSize = 10.sp, color = FamilyGuardColors.SecondaryText)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Checkbox(
                                    checked = diagnosticConsentConfirmed,
                                    onCheckedChange = { diagnosticConsentConfirmed = it }
                                )
                                Text(
                                    text = "I have reviewed this exact preview and consent to attach these sanitized technical diagnostics (90-day retention; owner-deletable anytime).",
                                    fontSize = 10.sp,
                                    color = FamilyGuardColors.PrimaryNavy
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            val includeDiag = attachDiagnostics && diagnosticConsentConfirmed
                            onSubmitFeedback(
                                feedbackCategory,
                                feedbackDesc,
                                includeDiag,
                                if (includeDiag) frozenPreview else null
                            )
                            feedbackDesc = ""
                            attachDiagnostics = false
                            diagnosticConsentConfirmed = false
                        },
                        enabled = feedbackDesc.trim().length >= 5 &&
                            !isFeedbackBusy &&
                            (!attachDiagnostics || diagnosticConsentConfirmed),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isFeedbackBusy) "Submitting..." else "Submit Feedback")
                    }

                    if (!feedbackBanner.isNullOrBlank()) {
                        Text(
                            text = feedbackBanner,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = FamilyGuardColors.AccentBlue
                        )
                    }

                    if (uiState.feedbackHistory.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        val shownCount = minOf(visibleFeedbackCount, uiState.feedbackHistory.size)
                        Text(
                            text = "My Feedback History (showing $shownCount of ${uiState.feedbackHistory.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = FamilyGuardColors.PrimaryNavy
                        )
                        uiState.feedbackHistory.take(visibleFeedbackCount).forEach { fb ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(FamilyGuardColors.NeutralBackground, RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${FeedbackCategory.labelFor(fb.category)} · ${fb.status}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = FamilyGuardColors.PrimaryNavy
                                    )
                                    Text(
                                        text = if (fb.syncedToCloud) "Synced" else "Queued Offline",
                                        fontSize = 10.sp,
                                        color = if (fb.syncedToCloud) FamilyGuardColors.StatusEnforcedText else Color(0xFFB45309)
                                    )
                                }
                                Text(fb.description.take(180), fontSize = 11.sp, color = FamilyGuardColors.BodyText)
                                if (fb.triageNote.isNotBlank()) {
                                    Text("Support note: ${fb.triageNote}", fontSize = 10.sp, color = FamilyGuardColors.AccentBlue)
                                }
                            }
                        }
                        if (uiState.feedbackHistory.size > visibleFeedbackCount) {
                            OutlinedButton(
                                onClick = { visibleFeedbackCount += 10 },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Show More Feedback (${uiState.feedbackHistory.size - visibleFeedbackCount} remaining)")
                            }
                        }
                    }
                }
            }
        }

        // Guardian Anti-Tamper PIN Update Card (Phase 4: Strictly Guardian-Only Vault)
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Guardian Security PIN (Parent-Only Vault)", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                    Text(
                        text = if (uiState.guardianPinHash.isNotBlank()) {
                            "Configured (salted PBKDF2 verifier isolated in guardian-only vault; never synced to Child devices)."
                        } else {
                            "No PIN configured yet — set a 4–6 digit Guardian PIN in your parent-only security vault."
                        },
                        fontSize = 12.sp,
                        color = FamilyGuardColors.SecondaryText
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = {
                            newPin = it.filter { ch -> ch.isDigit() }.take(6)
                            pinSavedNotice = false
                        },
                        label = { Text("New 4–6 Digit Guardian PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            onUpdateGuardianPin(newPin)
                            newPin = ""
                            pinSavedNotice = true
                        },
                        enabled = newPin.length in 4..6,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save to Guardian-Only Vault")
                    }
                    if (pinSavedNotice) {
                        Text(
                            "Guardian PIN saved to guardian-only security vault (never copied to Child profiles).",
                            fontSize = 11.sp,
                            color = FamilyGuardColors.StatusEnforcedText
                        )
                    }
                }
            }
        }

        // Phase 4: Parent-Signed One-Time ECDSA P-256 Child Unlock Authorization Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "One-Time Child Unlock Authorization",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    Text(
                        "Child devices never store your Guardian PIN. Generate a short-lived (5 min), single-use ECDSA P-256 Parent-signed code to authorize pausing VPN, stopping monitor, unpairing, or switching mode on ${uiState.childName}'s device — works completely offline.",
                        fontSize = 12.sp,
                        color = FamilyGuardColors.SecondaryText
                    )
                    val scopeOptions = listOf(
                        ChildUnlockTokenCodec.ACTION_ANY to "Any Protected Action",
                        ChildUnlockTokenCodec.ACTION_PAUSE_VPN to "Pause VPN",
                        ChildUnlockTokenCodec.ACTION_STOP_MONITOR to "Stop Monitor",
                        ChildUnlockTokenCodec.ACTION_UNPAIR_DEVICE to "Unpair Child",
                        ChildUnlockTokenCodec.ACTION_SWITCH_ROLE to "Switch Mode"
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(scopeOptions) { (code, label) ->
                            FilterChip(
                                selected = unlockActionScope == code,
                                onClick = {
                                    unlockActionScope = code
                                    issuedUnlockToken = null
                                    unlockTokenCopied = false
                                    unlockTokenError = null
                                },
                                label = { Text(label, fontSize = 11.sp) }
                            )
                        }
                    }
                    Button(
                        onClick = {
                            val generated = onIssueChildUnlockToken(unlockActionScope)
                            if (generated != null) {
                                issuedUnlockToken = generated
                                unlockTokenCopied = false
                                unlockTokenError = null
                            } else {
                                unlockTokenError = "Hardware/Keystore ECDSA signing key unavailable on this device."
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Generate 5-Min Single-Use Unlock Code")
                    }
                    if (unlockTokenError != null) {
                        Text(unlockTokenError!!, fontSize = 11.sp, color = FamilyGuardColors.ErrorText)
                    }
                    val activeIssued = issuedUnlockToken
                    if (activeIssued != null) {
                        val (tokObj, encodedTok) = activeIssued
                        val qrBitmap = remember(encodedTok) { QrCodeGenerator.generateQrBitmap(encodedTok, sizePx = 420) }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(FamilyGuardColors.NeutralBackground, RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Single-Use Unlock QR · Valid until ${timeFmt.format(Date(tokObj.expiresAtMs))}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = FamilyGuardColors.PrimaryNavy
                            )
                            if (qrBitmap != null) {
                                Image(
                                    bitmap = qrBitmap.asImageBitmap(),
                                    contentDescription = "Parent-Signed One-Time Child Unlock QR",
                                    modifier = Modifier
                                        .size(180.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White)
                                        .padding(6.dp)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(encodedTok))
                                        unlockTokenCopied = true
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (unlockTokenCopied) "Copied!" else "Copy Code", fontSize = 12.sp)
                                }
                                TextButton(
                                    onClick = {
                                        issuedUnlockToken = null
                                        unlockTokenCopied = false
                                    }
                                ) {
                                    Text("Clear", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Guardian & Tamper Audit Log Viewer
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Guardian & Anti-Tamper Audit Log", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf("ALL", "CRITICAL", "WARNING", "INFO")) { sev ->
                            FilterChip(
                                selected = severityFilter == sev,
                                onClick = { severityFilter = sev },
                                label = { Text(sev, fontSize = 11.sp) }
                            )
                        }
                    }

                    if (filteredAudits.isEmpty()) {
                        Text("No audit entries matching $severityFilter.", fontSize = 12.sp, color = FamilyGuardColors.SecondaryText)
                    } else {
                        filteredAudits.take(15).forEach { entry ->
                            val bg = when (entry.severity) {
                                "CRITICAL" -> FamilyGuardColors.ErrorSurface
                                "WARNING" -> Color(0xFFFEF3C7)
                                else -> FamilyGuardColors.NeutralBackground
                            }
                            val fg = when (entry.severity) {
                                "CRITICAL" -> FamilyGuardColors.ErrorText
                                "WARNING" -> Color(0xFFB45309)
                                else -> FamilyGuardColors.PrimaryNavy
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(bg, RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("${entry.severity} • ${entry.action}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = fg)
                                    Text(timeFmt.format(Date(entry.timestampMillis)), fontSize = 10.sp, color = FamilyGuardColors.MutedText)
                                }
                                Text(entry.details, fontSize = 12.sp, color = FamilyGuardColors.BodyText)
                                Text("Actor: ${entry.actorType} • Target: ${entry.target}", fontSize = 10.sp, color = FamilyGuardColors.SecondaryText)
                            }
                        }
                    }
                }
            }
        }

        // Family Profile Labels & Multi-Child Removal
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Family & Active Child Labels", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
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
                        label = { Text("Active Child Display Name") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        onClick = { onUpdateNames(famName, childLabel) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save Profile Labels")
                    }
                    val activeChildrenCount = uiState.children.count { !it.isArchived }
                    val canToggleArchive = uiState.activeChild.isArchived || activeChildrenCount > 1
                    if (canToggleArchive) {
                        OutlinedButton(
                            onClick = onRemoveActiveChild,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (uiState.activeChild.isArchived) {
                                    "Restore Profile (${uiState.childName})"
                                } else {
                                    "Archive Profile (${uiState.childName})"
                                },
                                color = if (uiState.activeChild.isArchived) FamilyGuardColors.PrimaryNavy else FamilyGuardColors.ErrorText
                            )
                        }
                        Text(
                            text = "Archiving preserves paired device bindings and historical policy revisions without deleting them.",
                            fontSize = 11.sp,
                            color = FamilyGuardColors.SecondaryText
                        )
                    }
                }
            }
        }

        // DPDP Consent & Hybrid Diagnostics
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("DPDP Compliance & Sync Diagnostics", style = MaterialTheme.typography.titleMedium, color = FamilyGuardColors.PrimaryNavy)
                    Text(
                        text = if (uiState.dpdpConsentAccepted) {
                            "DPDP Act 2023 Consent: VERIFIED (${timeFmt.format(Date(uiState.dpdpConsentTimestampMillis))})"
                        } else {
                            "DPDP Consent: Pending"
                        },
                        fontSize = 12.sp,
                        color = FamilyGuardColors.StatusEnforcedText,
                        fontWeight = FontWeight.Medium
                    )
                    Text("Family ID: ${uiState.familyId} · Children: ${uiState.children.size}", fontSize = 12.sp, color = FamilyGuardColors.SecondaryText)
                    Text("Policy Lifecycle: Published v${uiState.policy.version} · Received v${uiState.receivedPolicyVersion} · Enforced v${uiState.enforcedPolicyVersion}", fontSize = 12.sp, color = FamilyGuardColors.SecondaryText)
                    Text(
                        text = "SHA-256: ${uiState.policy.checksumSha256().take(24)}...",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = FamilyGuardColors.MutedText
                    )
                    Text("Keystore Storage: ${if (uiState.keystoreBacked) "AndroidKeyStore AES-256-GCM" else "Local Private"} · LAN: AES-256-GCM + Replay Guard", fontSize = 11.sp, color = FamilyGuardColors.SecondaryText)
                    Text("Child LAN Endpoint: ${uiState.childHostIp.ifBlank { "Not configured" }}:${uiState.childPort}", fontSize = 12.sp, color = FamilyGuardColors.SecondaryText)
                    Text("Cloud Session: ${uiState.parentCloudSession?.projectId ?: "Offline LAN Only"}", fontSize = 12.sp, color = FamilyGuardColors.SecondaryText)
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

        // FG30-FR-030 Privacy Export & Verifiable Family Deletion
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Privacy Export & Data Rights (DPDP Act 2023)",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    Text(
                        text = "Export your family metadata, policy summary, and audit logs as a secret-scrubbed JSON snapshot (zero tokens, zero PIN hashes, zero private keys).",
                        fontSize = 12.sp,
                        color = FamilyGuardColors.SecondaryText
                    )
                    Button(
                        onClick = {
                            val json = onExportPrivacyJson()
                            clipboard.setText(AnnotatedString(json))
                            privacyExportNotice = "Copied secret-scrubbed Privacy JSON (${json.length} bytes) to clipboard."
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Export Secret-Scrubbed Privacy JSON")
                    }
                    if (privacyExportNotice != null) {
                        Text(privacyExportNotice!!, fontSize = 11.sp, color = FamilyGuardColors.StatusEnforcedText)
                    }
                    OutlinedButton(
                        onClick = { showDeleteFamilyConfirm = true },
                        enabled = !isDeletingFamily && !isDeletingAccount,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = if (isDeletingFamily) "Locking & Deleting Family..." else "Delete Entire Family Workspace (Cloud + Local)",
                            color = FamilyGuardColors.ErrorText
                        )
                    }
                    if (uiState.parentCloudSession != null) {
                        OutlinedButton(
                            onClick = {
                                deleteAccountPassword = ""
                                showDeleteAccountDialog = true
                            },
                            enabled = !isDeletingAccount && !isDeletingFamily,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = if (isDeletingAccount) "Re-Authenticating & Deleting Account..." else "Delete Firebase Auth Account (Re-Authenticate)",
                                color = FamilyGuardColors.ErrorText
                            )
                        }
                    }
                    if (accountDeletionFeedback != null) {
                        Text(
                            text = accountDeletionFeedback,
                            fontSize = 11.sp,
                            color = FamilyGuardColors.ErrorText
                        )
                    }
                    OutlinedButton(
                        onClick = onResetFamily,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Reset Local Family Data Only", color = FamilyGuardColors.SecondaryText)
                    }
                }
            }
        }

        // FR-034 Guardian Notification Preferences & Quiet Hours Card
        item {
            var tamperAlerts by remember(uiState.notificationPrefs) { mutableStateOf(uiState.notificationPrefs.tamperAlerts) }
            var requestAlerts by remember(uiState.notificationPrefs) { mutableStateOf(uiState.notificationPrefs.extraTimeRequests) }
            var heartbeatAlerts by remember(uiState.notificationPrefs) { mutableStateOf(uiState.notificationPrefs.heartbeatAlerts) }
            var quietEnabled by remember(uiState.notificationPrefs) { mutableStateOf(uiState.notificationPrefs.quietHoursEnabled) }
            var quietStart by remember(uiState.notificationPrefs) { mutableStateOf(uiState.notificationPrefs.quietStart) }
            var quietEnd by remember(uiState.notificationPrefs) { mutableStateOf(uiState.notificationPrefs.quietEnd) }
            var criticalOverride by remember(uiState.notificationPrefs) { mutableStateOf(uiState.notificationPrefs.criticalOverride) }
            var notifSavedNotice by remember { mutableStateOf(false) }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Guardian Notification Preferences (FR-034)",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Tamper & Protection Alerts", fontSize = 13.sp, color = FamilyGuardColors.BodyText)
                        Switch(checked = tamperAlerts, onCheckedChange = { tamperAlerts = it })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Extra-Time Requests", fontSize = 13.sp, color = FamilyGuardColors.BodyText)
                        Switch(checked = requestAlerts, onCheckedChange = { requestAlerts = it })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Heartbeat & Offline Alerts", fontSize = 13.sp, color = FamilyGuardColors.BodyText)
                        Switch(checked = heartbeatAlerts, onCheckedChange = { heartbeatAlerts = it })
                    }
                    HorizontalDivider()
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Quiet Hours", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FamilyGuardColors.PrimaryNavy)
                        Switch(checked = quietEnabled, onCheckedChange = { quietEnabled = it })
                    }
                    if (quietEnabled) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = quietStart,
                                onValueChange = { quietStart = it },
                                label = { Text("Start HH:mm") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = quietEnd,
                                onValueChange = { quietEnd = it },
                                label = { Text("End HH:mm") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Critical Tamper Override in Quiet Hours", fontSize = 12.sp, color = FamilyGuardColors.SecondaryText)
                            Switch(checked = criticalOverride, onCheckedChange = { criticalOverride = it })
                        }
                    }
                    Button(
                        onClick = {
                            onUpdateNotificationPrefs(
                                GuardianNotificationPrefs(
                                    tamperAlerts = tamperAlerts,
                                    extraTimeRequests = requestAlerts,
                                    heartbeatAlerts = heartbeatAlerts,
                                    quietHoursEnabled = quietEnabled,
                                    quietStart = quietStart.trim().take(5).ifBlank { "22:00" },
                                    quietEnd = quietEnd.trim().take(5).ifBlank { "07:00" },
                                    criticalOverride = criticalOverride
                                )
                            )
                            notifSavedNotice = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Save Notification Preferences")
                    }
                    if (notifSavedNotice) {
                        Text("Preferences saved locally & synced to Cloud.", fontSize = 11.sp, color = FamilyGuardColors.StatusEnforcedText)
                    }
                }
            }
        }

        // FR-035 Zero-Cost Starter Tier Entitlement Governance Card
        item {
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
                            text = "Plan & Entitlement Governance (FR-035)",
                            style = MaterialTheme.typography.titleMedium,
                            color = FamilyGuardColors.PrimaryNavy
                        )
                        Text(
                            text = uiState.planTier,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = FamilyGuardColors.StatusEnforcedText
                        )
                    }
                    Text(
                        text = "Active Plan: Zero-Cost Firebase Starter Tier (ADR-001). Includes unlimited local LAN enforcement, ECDSA P-256 signed policies, Focus Schedules, CSV/JSON Domain Rules, and 7-day usage telemetry with zero billing upgrades or Cloud Functions.",
                        fontSize = 12.sp,
                        color = FamilyGuardColors.SecondaryText
                    )
                }
            }
        }

        // Rev 1.3 IP/Copyright & Unified Role Switcher Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Device Role & Legal Notices",
                        style = MaterialTheme.typography.titleMedium,
                        color = FamilyGuardColors.PrimaryNavy
                    )
                    Text(
                        text = "${IpLegalNotice.PRODUCT_NAME} v${IpLegalNotice.APP_VERSION} · ${IpLegalNotice.COPYRIGHT_LINE}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FamilyGuardColors.BodyText
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onShowAbout,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("About & IP", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onSwitchRole,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Switch Role", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    if (showDeleteFamilyConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteFamilyConfirm = false },
            title = { Text("Delete Entire Family Workspace?", color = FamilyGuardColors.ErrorText, fontWeight = FontWeight.Bold) },
            text = {
                Text("This locks your workspace (CLOSING), revokes all bound child devices, paginates and deletes all 14 cloud subcollections (including guardian PIN vault, feedback, and diagnostics), verifies empty, deletes the family root and ownership index, and wipes this phone's local store. Your Firebase Auth login account stays intact unless you separately choose Delete Firebase Auth Account.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteFamilyConfirm = false
                        onDeleteEntireFamily()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.ErrorText)
                ) {
                    Text("Delete Family Permanently", color = Color.White)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showDeleteFamilyConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDeleteAccountDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAccountDialog = false },
            title = { Text("Delete Firebase Auth Account?", color = FamilyGuardColors.ErrorText, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Deleting your Firebase Auth account permanently removes your guardian sign-in credentials (${uiState.parentCloudSession?.email ?: ""}). Recent re-authentication with your current password is required.",
                        fontSize = 12.sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Checkbox(
                            checked = deleteFamilyWithAccount,
                            onCheckedChange = { deleteFamilyWithAccount = it }
                        )
                        Text(
                            text = "Also delete my owned family workspace & all 14 cloud subcollections first (recommended)",
                            fontSize = 11.sp
                        )
                    }
                    OutlinedTextField(
                        value = deleteAccountPassword,
                        onValueChange = { deleteAccountPassword = it },
                        label = { Text("Current Account Password") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val pwd = deleteAccountPassword
                        deleteAccountPassword = ""
                        showDeleteAccountDialog = false
                        onDeleteGuardianAccount(pwd, deleteFamilyWithAccount)
                    },
                    enabled = deleteAccountPassword.isNotBlank() && !isDeletingAccount,
                    colors = ButtonDefaults.buttonColors(containerColor = FamilyGuardColors.ErrorText)
                ) {
                    Text("Re-Auth & Delete Account", color = Color.White)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    deleteAccountPassword = ""
                    showDeleteAccountDialog = false
                }) {
                    Text("Cancel")
                }
            }
        )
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

@Composable
private fun PolicyHistoryDialog(
    childName: String,
    currentVersion: Int,
    history: List<PolicyHistoryEntry>,
    onDismiss: () -> Unit,
    onRestore: (PolicyHistoryEntry) -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()) }
    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = FamilyGuardColors.SurfaceWhite),
            modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Policy History & Rollback ($childName)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = FamilyGuardColors.PrimaryNavy
                )
                Text(
                    text = "Active version: v$currentVersion. Restoring a prior snapshot publishes a new immutable version (v${currentVersion + 1}).",
                    fontSize = 11.sp,
                    color = FamilyGuardColors.SecondaryText
                )
                if (history.isEmpty()) {
                    Text(
                        text = "No revisions recorded yet. Edit any rule or tap Sync Now to load cloud revision history.",
                        fontSize = 12.sp,
                        color = FamilyGuardColors.MutedText,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(history.take(15)) { entry ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(FamilyGuardColors.NeutralBackground, RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "v${entry.version} · ${entry.publishedByActor}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = FamilyGuardColors.PrimaryNavy
                                    )
                                    Text(
                                        text = timeFmt.format(Date(entry.createdAtMillis)),
                                        fontSize = 10.sp,
                                        color = FamilyGuardColors.MutedText
                                    )
                                }
                                Text(entry.summary, fontSize = 12.sp, color = FamilyGuardColors.BodyText)
                                Text(
                                    text = "Daily: ${entry.dailyTotalLimitMinutes}m · Bedtime: ${if (entry.bedtimeEnabled) "${entry.bedtimeWeekdayStart}–${entry.bedtimeWeekdayEnd}" else "Off"} · VPN: ${if (entry.vpnFilterEnabled) "On" else "Off"}",
                                    fontSize = 11.sp,
                                    color = FamilyGuardColors.SecondaryText
                                )
                                if (entry.version != currentVersion) {
                                    OutlinedButton(
                                        onClick = { onRestore(entry) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Restore v${entry.version} as v${currentVersion + 1}", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("Close")
                }
            }
        }
    }
}

