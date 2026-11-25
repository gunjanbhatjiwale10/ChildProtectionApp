package com.familyguard.app.parent.offline

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.familyguard.core.offline.LanCryptoEnvelope
import com.familyguard.core.offline.OfflineChildTelemetry
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflinePolicySnapshot
import com.familyguard.core.offline.ReconciliationHandshake
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

data class DiscoveredChildPeer(
    val serviceName: String,
    val hostIp: String,
    val port: Int
)

data class PeerPingResult(
    val success: Boolean,
    val paired: Boolean = false,
    val childName: String = "",
    val policyVersion: Int = 0,
    val receivedPolicyVersion: Int = 0,
    val enforcedPolicyVersion: Int = 0,
    val provisioningMode: String = "STANDARD_COMPANION",
    val error: String? = null
)

data class PolicyPushResult(
    val success: Boolean,
    val appliedVersion: Int = 0,
    val receivedVersion: Int = 0,
    val enforcedVersion: Int = 0,
    val message: String
)

data class TelemetryFetchResult(
    val success: Boolean,
    val telemetry: OfflineChildTelemetry? = null,
    val message: String
)

data class PeerReconcileResult(
    val success: Boolean,
    val childHandshake: ReconciliationHandshake? = null,
    val message: String
)

/**
 * Hardened Local LAN / Hotspot AES-256-GCM AEAD + Nonce Replay Protected peer client (v2.1).
 * Discovers Child phones via NsdManager (_familyguard._tcp.) and encrypts all payloads on port 8765.
 */
class OfflinePeerSyncClient(context: Context) {

    companion object {
        private const val TAG = "OfflinePeerSyncClient"
        private const val TIMEOUT_MS = 4500
    }

    private val appContext = context.applicationContext
    private var nsdManager: NsdManager? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val resolveQueue = ConcurrentLinkedQueue<NsdServiceInfo>()
    private val resolving = AtomicBoolean(false)

    private val _discoveredPeers = MutableStateFlow<List<DiscoveredChildPeer>>(emptyList())
    val discoveredPeers: StateFlow<List<DiscoveredChildPeer>> = _discoveredPeers.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    fun startDiscovery() {
        if (_isDiscovering.value) return
        try {
            val manager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            nsdManager = manager
            _discoveredPeers.value = emptyList()

            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {
                    _isDiscovering.value = true
                }

                override fun onServiceFound(service: NsdServiceInfo) {
                    if (service.serviceType.contains("familyguard")) {
                        resolveQueue.add(service)
                        drainResolveQueue()
                    }
                }

                override fun onServiceLost(service: NsdServiceInfo) {
                    _discoveredPeers.value = _discoveredPeers.value.filterNot {
                        it.serviceName == service.serviceName
                    }
                }

                override fun onDiscoveryStopped(serviceType: String) {
                    _isDiscovering.value = false
                }

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    _isDiscovering.value = false
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                    _isDiscovering.value = false
                }
            }
            discoveryListener = listener
            manager.discoverServices(
                OfflineCryptoHelper.NSD_SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                listener
            )
        } catch (e: Throwable) {
            Log.w(TAG, "NSD discovery failed to start: ${e.message}")
            _isDiscovering.value = false
        }
    }

    fun stopDiscovery() {
        try {
            discoveryListener?.let { nsdManager?.stopServiceDiscovery(it) }
        } catch (_: Throwable) {
        } finally {
            discoveryListener = null
            _isDiscovering.value = false
        }
    }

    @Suppress("DEPRECATION")
    private fun drainResolveQueue() {
        if (!resolving.compareAndSet(false, true)) return
        val next = resolveQueue.poll()
        if (next == null) {
            resolving.set(false)
            return
        }
        try {
            nsdManager?.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    resolving.set(false)
                    drainResolveQueue()
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    val host = serviceInfo.host?.hostAddress
                    if (!host.isNullOrBlank()) {
                        val peer = DiscoveredChildPeer(
                            serviceName = serviceInfo.serviceName,
                            hostIp = host,
                            port = serviceInfo.port.takeIf { it > 0 } ?: OfflineCryptoHelper.PEER_SYNC_PORT
                        )
                        val updated = (_discoveredPeers.value.filterNot { it.hostIp == peer.hostIp } + peer)
                        _discoveredPeers.value = updated
                    }
                    resolving.set(false)
                    drainResolveQueue()
                }
            })
        } catch (_: Throwable) {
            resolving.set(false)
        }
    }

    suspend fun pingChild(hostIp: String, port: Int): PeerPingResult = withContext(Dispatchers.IO) {
        if (hostIp.isBlank()) {
            return@withContext PeerPingResult(false, error = "Enter Child LAN IP first")
        }
        try {
            val url = URL("http://${hostIp.trim()}:$port/ping")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
            }
            val code = conn.responseCode
            val body = readResponseBody(conn, code)
            conn.disconnect()
            if (code == 200) {
                val obj = JSONObject(body)
                val ver = obj.optInt("policyVersion", 0)
                PeerPingResult(
                    success = true,
                    paired = obj.optBoolean("paired", false),
                    childName = obj.optString("childName", "Child Phone"),
                    policyVersion = ver,
                    receivedPolicyVersion = obj.optInt("receivedPolicyVersion", ver),
                    enforcedPolicyVersion = obj.optInt("enforcedPolicyVersion", ver),
                    provisioningMode = obj.optString("provisioningMode", "STANDARD_COMPANION")
                )
            } else {
                PeerPingResult(false, error = "HTTP $code: $body")
            }
        } catch (e: Exception) {
            PeerPingResult(false, error = e.message ?: "Unable to reach $hostIp:$port")
        }
    }

    suspend fun pushPolicyToChild(
        hostIp: String,
        port: Int,
        policy: OfflinePolicySnapshot,
        hmacSecretHex: String,
        familyId: String = policy.familyId
    ): PolicyPushResult = withContext(Dispatchers.IO) {
        if (hostIp.isBlank()) {
            return@withContext PolicyPushResult(false, message = "No Child IP configured. Connect on Devices tab or use Policy QR.")
        }
        try {
            val signed = policy.signAsymmetric(hmacSecretHex, actor = "PARENT_ANDROID")
            val payloadStr = signed.toJsonObject().toString()
            val (code, plainResp) = postEncrypted(
                hostIp = hostIp,
                port = port,
                route = "/policy",
                familyId = familyId,
                hmacSecretHex = hmacSecretHex,
                plainBody = payloadStr
            )
            when (code) {
                200 -> {
                    val obj = JSONObject(plainResp)
                    val appliedVer = obj.optInt("appliedVersion", signed.version)
                    val recVer = obj.optInt("receivedPolicyVersion", appliedVer)
                    val enfVer = obj.optInt("enforcedPolicyVersion", appliedVer)
                    PolicyPushResult(
                        success = true,
                        appliedVersion = appliedVer,
                        receivedVersion = recVer,
                        enforcedVersion = enfVer,
                        message = "Encrypted LAN Sync OK (${signed.policyAlgorithm}) · Received v$recVer / Enforced v$enfVer"
                    )
                }
                401 -> PolicyPushResult(false, message = "LAN AEAD key mismatch or replay rejected — re-pair Child device")
                409 -> PolicyPushResult(false, message = "Child phone is not paired yet")
                else -> PolicyPushResult(false, message = "Sync rejected (HTTP $code): ${plainResp.take(100)}")
            }
        } catch (e: Exception) {
            PolicyPushResult(false, message = "LAN unreachable (${e.message}). Cloud publish & Policy QR remain available.")
        }
    }

    suspend fun reconcileWithChild(
        hostIp: String,
        port: Int,
        parentHandshake: ReconciliationHandshake,
        hmacSecretHex: String,
        familyId: String
    ): PeerReconcileResult = withContext(Dispatchers.IO) {
        if (hostIp.isBlank()) {
            return@withContext PeerReconcileResult(false, message = "No Child LAN IP configured")
        }
        try {
            val (code, plainResp) = postEncrypted(
                hostIp = hostIp,
                port = port,
                route = "/reconcile",
                familyId = familyId,
                hmacSecretHex = hmacSecretHex,
                plainBody = parentHandshake.toJson().toString()
            )
            when (code) {
                200 -> {
                    val remote = ReconciliationHandshake.fromJson(JSONObject(plainResp))
                    PeerReconcileResult(
                        success = true,
                        childHandshake = remote,
                        message = "LAN reconcile handshake OK (Child enforced v${remote.enforcedPolicyVersion}, pending=${remote.pendingEventIds.size})"
                    )
                }
                401 -> PeerReconcileResult(false, message = "LAN AEAD authentication failed on /reconcile")
                409 -> PeerReconcileResult(false, message = "Child device is unpaired")
                else -> PeerReconcileResult(false, message = "LAN reconcile HTTP $code")
            }
        } catch (e: Exception) {
            PeerReconcileResult(false, message = "LAN reconcile unreachable (${e.message})")
        }
    }

    suspend fun fetchTelemetryFromChild(
        hostIp: String,
        port: Int,
        hmacSecretHex: String,
        familyId: String
    ): TelemetryFetchResult = withContext(Dispatchers.IO) {
        if (hostIp.isBlank()) {
            return@withContext TelemetryFetchResult(false, message = "No Child IP set yet.")
        }
        try {
            val reqBody = JSONObject().put("action", "FETCH_TELEMETRY").put("ts", System.currentTimeMillis()).toString()
            val (code, plainResp) = postEncrypted(
                hostIp = hostIp,
                port = port,
                route = "/telemetry",
                familyId = familyId,
                hmacSecretHex = hmacSecretHex,
                plainBody = reqBody
            )
            when (code) {
                200 -> {
                    val telemetry = OfflineChildTelemetry.fromJsonObject(JSONObject(plainResp))
                    TelemetryFetchResult(
                        success = true,
                        telemetry = telemetry,
                        message = "Encrypted LAN telemetry synced from ${telemetry.childName}"
                    )
                }
                401 -> TelemetryFetchResult(false, message = "LAN encryption key mismatch on Child telemetry endpoint")
                409 -> TelemetryFetchResult(false, message = "Child device is unpaired")
                else -> TelemetryFetchResult(false, message = "Telemetry failed (HTTP $code)")
            }
        } catch (e: Exception) {
            TelemetryFetchResult(false, message = "Failed to fetch telemetry: ${e.message}")
        }
    }

    suspend fun sendExtraTimeDecision(
        hostIp: String,
        port: Int,
        requestId: String?,
        approved: Boolean,
        packageName: String?,
        minutesGranted: Int,
        hmacSecretHex: String,
        familyId: String
    ): PolicyPushResult = withContext(Dispatchers.IO) {
        if (hostIp.isBlank()) {
            return@withContext PolicyPushResult(false, message = "No Child IP configured.")
        }
        try {
            val payloadStr = JSONObject().apply {
                if (requestId != null) put("requestId", requestId)
                put("approved", approved)
                if (packageName != null) put("packageName", packageName)
                put("minutesGranted", minutesGranted)
            }.toString()
            val (code, plainResp) = postEncrypted(
                hostIp = hostIp,
                port = port,
                route = "/extra-time/decision",
                familyId = familyId,
                hmacSecretHex = hmacSecretHex,
                plainBody = payloadStr
            )
            if (code == 200) {
                PolicyPushResult(
                    success = true,
                    message = if (approved) "Extra time (+$minutesGranted min) sent over AES-GCM LAN" else "Request rejection sent to Child"
                )
            } else {
                PolicyPushResult(false, message = "Decision failed (HTTP $code): ${plainResp.take(100)}")
            }
        } catch (e: Exception) {
            PolicyPushResult(false, message = "LAN unreachable (${e.message})")
        }
    }

    suspend fun revokeChildDevice(
        hostIp: String,
        port: Int,
        hmacSecretHex: String,
        familyId: String
    ): PolicyPushResult = withContext(Dispatchers.IO) {
        if (hostIp.isBlank()) {
            return@withContext PolicyPushResult(false, message = "No Child IP configured.")
        }
        try {
            val payloadStr = JSONObject().apply {
                put("action", "REVOKE")
                put("ts", System.currentTimeMillis())
            }.toString()
            val (code, plainResp) = postEncrypted(
                hostIp = hostIp,
                port = port,
                route = "/revoke",
                familyId = familyId,
                hmacSecretHex = hmacSecretHex,
                plainBody = payloadStr
            )
            if (code == 200) {
                PolicyPushResult(true, message = "Child device remotely unpaired over encrypted LAN")
            } else {
                PolicyPushResult(false, message = "Remote unpair failed (HTTP $code): ${plainResp.take(100)}")
            }
        } catch (e: Exception) {
            PolicyPushResult(false, message = "LAN unreachable (${e.message})")
        }
    }

    private fun postEncrypted(
        hostIp: String,
        port: Int,
        route: String,
        familyId: String,
        hmacSecretHex: String,
        plainBody: String
    ): Pair<Int, String> {
        val envelope = LanCryptoEnvelope.encrypt(
            hmacSecretHex = hmacSecretHex,
            familyId = familyId,
            route = route,
            plaintext = plainBody
        )
        val url = URL("http://${hostIp.trim()}:$port$route")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty(LanCryptoEnvelope.HEADER_PROTOCOL, LanCryptoEnvelope.PROTOCOL_VERSION)
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
            writer.write(envelope)
            writer.flush()
        }
        val code = conn.responseCode
        val rawBody = readResponseBody(conn, code)
        val respEncHeader = conn.getHeaderField(LanCryptoEnvelope.HEADER_PROTOCOL) ?: ""
        conn.disconnect()

        if (code == 200 && respEncHeader == LanCryptoEnvelope.PROTOCOL_VERSION) {
            val dec = LanCryptoEnvelope.decrypt(
                hmacSecretHex = hmacSecretHex,
                expectedFamilyId = familyId,
                expectedRoute = route,
                envelopeJson = rawBody
            )
            return if (dec.success) 200 to dec.payload else 401 to """{"error":"RESPONSE_DECRYPT_FAILED"}"""
        }
        return code to rawBody
    }

    private fun readResponseBody(conn: HttpURLConnection, code: Int): String {
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }
}
