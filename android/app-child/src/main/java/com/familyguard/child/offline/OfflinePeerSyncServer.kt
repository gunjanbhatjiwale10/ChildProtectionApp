package com.familyguard.child.offline

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.familyguard.child.pairing.CapabilityNegotiator
import com.familyguard.core.offline.OfflineChildTelemetry
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflinePolicySnapshot
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

/**
 * Lightweight local LAN HTTP/1.1 + HMAC-SHA256 peer sync server running on the Child device.
 * Enables direct two-phone sync over shared Wi-Fi or mobile hotspot without any cloud backend.
 */
class OfflinePeerSyncServer(
    private val context: Context,
    private val stateStore: ChildOfflineStateStore,
    private val onPolicyApplied: (OfflinePolicySnapshot) -> Unit
) {
    companion object {
        private const val TAG = "OfflinePeerSyncServer"
    }

    private var serverSocket: ServerSocket? = null
    @Volatile
    private var running = false
    private var acceptThread: Thread? = null
    private val executor = Executors.newFixedThreadPool(4)
    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null

    fun start() {
        if (running) return
        running = true
        acceptThread = Thread({
            try {
                serverSocket = ServerSocket(OfflineCryptoHelper.PEER_SYNC_PORT).apply {
                    reuseAddress = true
                }
                Log.i(TAG, "Peer sync server listening on port ${OfflineCryptoHelper.PEER_SYNC_PORT}")
                registerNsdService()
                while (running) {
                    val client = serverSocket?.accept() ?: break
                    executor.execute { handleClient(client) }
                }
            } catch (e: Exception) {
                if (running) {
                    Log.e(TAG, "Server socket error: ${e.message}", e)
                }
            }
        }, "FamilyGuardPeerSyncServer").apply { start() }
    }

    fun stop() {
        running = false
        unregisterNsdService()
        try {
            serverSocket?.close()
            serverSocket = null
        } catch (_: Exception) {
        }
        acceptThread?.interrupt()
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            try {
                client.soTimeout = 5000
                val input = BufferedInputStream(client.getInputStream())
                val request = readHttpRequest(input) ?: return
                val out = client.getOutputStream()

                val signature = request.headers["x-fg-signature"] ?: ""
                val paired = stateStore.state.value.pairedIdentity

                when {
                    request.method == "GET" && request.path == "/ping" -> {
                        val runtime = stateStore.state.value
                        val body = JSONObject().apply {
                            put("status", "OK")
                            put("paired", paired != null)
                            put("familyId", paired?.familyId ?: "")
                            put("childName", paired?.childName ?: android.os.Build.MODEL)
                            put("deviceId", paired?.deviceId ?: "")
                            put("port", OfflineCryptoHelper.PEER_SYNC_PORT)
                            put("policyVersion", runtime.policy.version)
                        }.toString()
                        writeResponse(out, 200, "OK", body)
                    }

                    request.method == "POST" && request.path == "/policy" -> {
                        if (paired == null) {
                            writeResponse(out, 409, "Conflict", """{"error":"DEVICE_NOT_PAIRED"}""")
                            return
                        }
                        if (!OfflineCryptoHelper.verifySignature(paired.hmacSecretHex, request.body, signature)) {
                            writeResponse(out, 401, "Unauthorized", """{"error":"INVALID_HMAC_SIGNATURE"}""")
                            return
                        }
                        val policy = OfflinePolicySnapshot.fromJsonObject(JSONObject(request.body))
                        val applied = stateStore.applyPolicy(policy, "LAN Wi-Fi Sync")
                        if (applied) {
                            onPolicyApplied(policy)
                        }
                        val resp = JSONObject().apply {
                            put("status", "ACKNOWLEDGED")
                            put("appliedVersion", stateStore.state.value.policy.version)
                            put("checksumSha256", stateStore.state.value.policy.checksumSha256())
                        }.toString()
                        writeResponse(out, 200, "OK", resp)
                    }

                    request.method == "GET" && request.path == "/telemetry" -> {
                        if (paired == null) {
                            writeResponse(out, 409, "Conflict", """{"error":"DEVICE_NOT_PAIRED"}""")
                            return
                        }
                        val tsHeader = request.headers["x-fg-timestamp"] ?: ""
                        if (!OfflineCryptoHelper.verifySignature(paired.hmacSecretHex, tsHeader, signature)) {
                            writeResponse(out, 401, "Unauthorized", """{"error":"INVALID_HMAC_SIGNATURE"}""")
                            return
                        }
                        val runtime = stateStore.state.value
                        val cap = CapabilityNegotiator(context).probeDeviceCapabilities()
                        val telemetry = OfflineChildTelemetry(
                            deviceId = paired.deviceId,
                            deviceName = android.os.Build.MODEL,
                            childName = paired.childName,
                            provisioningMode = cap.provisioningMode,
                            appliedPolicyVersion = runtime.policy.version,
                            usageAccessGranted = runtime.usageStatsGranted,
                            overlayGranted = runtime.overlayGranted,
                            vpnPrepared = runtime.vpnPrepared,
                            vpnRunning = runtime.vpnRunning,
                            batteryUnoptimized = runtime.batteryUnoptimized,
                            batteryPercent = runtime.batteryPercent,
                            todayTotalUsedMinutes = runtime.todayTotalUsedMinutes,
                            topAppsUsage = runtime.topAppsUsage,
                            installedApps = runtime.installedApps,
                            dnsQueriesIntercepted = runtime.dnsQueriesIntercepted,
                            dnsQueriesBlocked = runtime.dnsQueriesBlocked,
                            dnsBlockedEvents = runtime.dnsEvents.filter { it.action == "BLOCKED" }.take(20),
                            pendingRequests = runtime.extraTimeRequests.filter { it.status == "PENDING" },
                            tamperAlerts = runtime.tamperAlerts.take(20),
                            timestampMillis = System.currentTimeMillis()
                        )
                        writeResponse(out, 200, "OK", telemetry.toJsonObject().toString())
                    }

                    request.method == "POST" && request.path == "/extra-time/decision" -> {
                        if (paired == null) {
                            writeResponse(out, 409, "Conflict", """{"error":"DEVICE_NOT_PAIRED"}""")
                            return
                        }
                        if (!OfflineCryptoHelper.verifySignature(paired.hmacSecretHex, request.body, signature)) {
                            writeResponse(out, 401, "Unauthorized", """{"error":"INVALID_HMAC_SIGNATURE"}""")
                            return
                        }
                        val obj = JSONObject(request.body)
                        val requestId = obj.optString("requestId").takeIf { it.isNotBlank() && it != "null" }
                        val approved = obj.optBoolean("approved", false)
                        val pkgName = obj.optString("packageName").takeIf { it.isNotBlank() && it != "null" }
                        val minutes = obj.optInt("minutesGranted", 15)
                        stateStore.applyExtraTimeDecision(requestId, approved, pkgName, minutes)
                        writeResponse(out, 200, "OK", """{"status":"APPLIED"}""")
                    }

                    request.method == "POST" && request.path == "/revoke" -> {
                        if (paired == null) {
                            writeResponse(out, 200, "OK", """{"status":"ALREADY_UNPAIRED"}""")
                            return
                        }
                        if (!OfflineCryptoHelper.verifySignature(paired.hmacSecretHex, request.body, signature)) {
                            writeResponse(out, 401, "Unauthorized", """{"error":"INVALID_HMAC_SIGNATURE"}""")
                            return
                        }
                        stateStore.unpair("Remotely unpaired by Guardian over LAN")
                        writeResponse(out, 200, "OK", """{"status":"REVOKED"}""")
                    }

                    else -> {
                        writeResponse(out, 404, "Not Found", """{"error":"UNKNOWN_ROUTE"}""")
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Client request error: ${e.message}")
            }
        }
    }

    private data class HttpReq(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String
    )

    private fun readHttpRequest(input: BufferedInputStream): HttpReq? {
        val headerBytes = ByteArrayOutputStream()
        var prev = -1
        var curr: Int
        var line = StringBuilder()
        var requestLine: String? = null
        val headers = mutableMapOf<String, String>()

        while (true) {
            curr = input.read()
            if (curr == -1) return null
            if (curr == '\n'.code) {
                val cleanLine = line.toString().trimEnd('\r')
                if (cleanLine.isEmpty()) {
                    break
                }
                if (requestLine == null) {
                    requestLine = cleanLine
                } else {
                    val idx = cleanLine.indexOf(':')
                    if (idx > 0) {
                        headers[cleanLine.substring(0, idx).trim().lowercase()] =
                            cleanLine.substring(idx + 1).trim()
                    }
                }
                line = StringBuilder()
            } else {
                line.append(curr.toChar())
            }
            prev = curr
        }

        val parts = (requestLine ?: return null).split(" ")
        if (parts.size < 2) return null
        val method = parts[0].uppercase()
        val path = parts[1].substringBefore("?")
        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0

        val bodyBytes = ByteArray(contentLength)
        var readTotal = 0
        while (readTotal < contentLength) {
            val n = input.read(bodyBytes, readTotal, contentLength - readTotal)
            if (n <= 0) break
            readTotal += n
        }
        val body = String(bodyBytes, 0, readTotal, Charsets.UTF_8)
        return HttpReq(method, path, headers, body)
    }

    private fun writeResponse(out: OutputStream, code: Int, reason: String, jsonBody: String) {
        val bodyBytes = jsonBody.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: application/json\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bodyBytes)
        out.flush()
    }

    private fun registerNsdService() {
        try {
            val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            nsdManager = manager
            val paired = stateStore.state.value.pairedIdentity
            val suffix = paired?.childName?.replace(" ", "_") ?: android.os.Build.MODEL.replace(" ", "_")
            val serviceInfo = NsdServiceInfo().apply {
                serviceName = "FamilyGuard_$suffix"
                serviceType = OfflineCryptoHelper.NSD_SERVICE_TYPE
                port = OfflineCryptoHelper.PEER_SYNC_PORT
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) {
                    Log.i(TAG, "NSD service registered: ${info.serviceName}")
                }
                override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                    Log.w(TAG, "NSD registration failed: $errorCode")
                }
                override fun onServiceUnregistered(info: NsdServiceInfo) {}
                override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
            }
            registrationListener = listener
            manager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "NSD unavailable: ${e.message}")
        }
    }

    private fun unregisterNsdService() {
        try {
            val listener = registrationListener ?: return
            nsdManager?.unregisterService(listener)
            registrationListener = null
        } catch (_: Exception) {
        }
    }
}
