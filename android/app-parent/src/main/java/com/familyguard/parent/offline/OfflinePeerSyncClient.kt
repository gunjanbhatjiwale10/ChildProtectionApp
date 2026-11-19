package com.familyguard.parent.offline

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.familyguard.core.offline.OfflineChildTelemetry
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflinePolicySnapshot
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
    val error: String? = null
)

data class PolicyPushResult(
    val success: Boolean,
    val appliedVersion: Int = 0,
    val message: String
)

data class TelemetryFetchResult(
    val success: Boolean,
    val telemetry: OfflineChildTelemetry? = null,
    val message: String
)

/**
 * Direct LAN / Hotspot HTTP + HMAC-SHA256 peer client for the Parent APK.
 * Discovers Child phones on the same Wi-Fi/hotspot via NsdManager (_familyguard._tcp.)
 * and communicates directly over port 8765 without any backend server.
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
                PeerPingResult(
                    success = true,
                    paired = obj.optBoolean("paired", false),
                    childName = obj.optString("childName", "Child Phone"),
                    policyVersion = obj.optInt("policyVersion", 0)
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
        hmacSecretHex: String
    ): PolicyPushResult = withContext(Dispatchers.IO) {
        if (hostIp.isBlank()) {
            return@withContext PolicyPushResult(false, message = "No Child IP configured. Connect on Devices tab or use Policy QR.")
        }
        try {
            val payloadStr = policy.toJsonObject().toString()
            val signature = OfflineCryptoHelper.signPayload(hmacSecretHex, payloadStr)
            val url = URL("http://${hostIp.trim()}:$port/policy")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-FG-Signature", signature)
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payloadStr)
                writer.flush()
            }
            val code = conn.responseCode
            val body = readResponseBody(conn, code)
            conn.disconnect()

            when (code) {
                200 -> {
                    val obj = JSONObject(body)
                    val appliedVer = obj.optInt("appliedVersion", policy.version)
                    PolicyPushResult(
                        success = true,
                        appliedVersion = appliedVer,
                        message = "Policy v$appliedVer acknowledged & enforced on Child phone"
                    )
                }
                401 -> PolicyPushResult(false, message = "HMAC mismatch — ensure Child paired with the latest Parent code/QR")
                409 -> PolicyPushResult(false, message = "Child phone is not paired yet")
                else -> PolicyPushResult(false, message = "Sync rejected (HTTP $code): $body")
            }
        } catch (e: Exception) {
            PolicyPushResult(false, message = "LAN unreachable (${e.message}). You can also use 'Show Policy QR'.")
        }
    }

    suspend fun fetchTelemetryFromChild(
        hostIp: String,
        port: Int,
        hmacSecretHex: String
    ): TelemetryFetchResult = withContext(Dispatchers.IO) {
        if (hostIp.isBlank()) {
            return@withContext TelemetryFetchResult(false, message = "No Child IP set yet.")
        }
        try {
            val ts = System.currentTimeMillis().toString()
            val signature = OfflineCryptoHelper.signPayload(hmacSecretHex, ts)
            val url = URL("http://${hostIp.trim()}:$port/telemetry")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("X-FG-Timestamp", ts)
                setRequestProperty("X-FG-Signature", signature)
            }
            val code = conn.responseCode
            val body = readResponseBody(conn, code)
            conn.disconnect()

            when (code) {
                200 -> {
                    val telemetry = OfflineChildTelemetry.fromJsonObject(JSONObject(body))
                    TelemetryFetchResult(
                        success = true,
                        telemetry = telemetry,
                        message = "Synced live usage & DNS events from ${telemetry.childName}"
                    )
                }
                401 -> TelemetryFetchResult(false, message = "HMAC mismatch on Child telemetry endpoint")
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
        hmacSecretHex: String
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
            val signature = OfflineCryptoHelper.signPayload(hmacSecretHex, payloadStr)
            val url = URL("http://${hostIp.trim()}:$port/extra-time/decision")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-FG-Signature", signature)
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payloadStr)
                writer.flush()
            }
            val code = conn.responseCode
            val body = readResponseBody(conn, code)
            conn.disconnect()

            if (code == 200) {
                PolicyPushResult(
                    success = true,
                    message = if (approved) "Extra time (+$minutesGranted min) sent to Child phone" else "Request rejection sent to Child"
                )
            } else {
                PolicyPushResult(false, message = "Decision failed (HTTP $code): $body")
            }
        } catch (e: Exception) {
            PolicyPushResult(false, message = "LAN unreachable (${e.message})")
        }
    }

    suspend fun revokeChildDevice(
        hostIp: String,
        port: Int,
        hmacSecretHex: String
    ): PolicyPushResult = withContext(Dispatchers.IO) {
        if (hostIp.isBlank()) {
            return@withContext PolicyPushResult(false, message = "No Child IP configured.")
        }
        try {
            val payloadStr = JSONObject().apply {
                put("action", "REVOKE")
                put("ts", System.currentTimeMillis())
            }.toString()
            val signature = OfflineCryptoHelper.signPayload(hmacSecretHex, payloadStr)
            val url = URL("http://${hostIp.trim()}:$port/revoke")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-FG-Signature", signature)
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payloadStr)
                writer.flush()
            }
            val code = conn.responseCode
            val body = readResponseBody(conn, code)
            conn.disconnect()
            if (code == 200) {
                PolicyPushResult(true, message = "Child device remotely unpaired over LAN")
            } else {
                PolicyPushResult(false, message = "Remote unpair failed (HTTP $code): $body")
            }
        } catch (e: Exception) {
            PolicyPushResult(false, message = "LAN unreachable (${e.message})")
        }
    }

    private fun readResponseBody(conn: HttpURLConnection, code: Int): String {
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }
}
