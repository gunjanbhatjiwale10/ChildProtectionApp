package com.familyguard.child.offline

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.familyguard.child.policy.DeviceOwnerHelper
import com.familyguard.core.offline.LanCryptoEnvelope
import com.familyguard.core.offline.LanReplayGuard
import com.familyguard.core.offline.OfflineChildTelemetry
import com.familyguard.core.offline.OfflineCryptoHelper
import com.familyguard.core.offline.OfflinePolicySnapshot
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

/**
 * Hardened Local LAN HTTP/1.1 + AES-256-GCM AEAD + Nonce Replay Guard peer sync server (v2.1).
 * Encrypts & authenticates /policy, /telemetry, /extra-time/decision, and /revoke on port 8765.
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
    private val replayGuard = LanReplayGuard(maxEntries = 500, maxSkewMs = 60_000L)

    fun start() {
        if (running) return
        running = true
        acceptThread = Thread({
            try {
                serverSocket = ServerSocket(OfflineCryptoHelper.PEER_SYNC_PORT).apply {
                    reuseAddress = true
                }
                Log.i(TAG, "Encrypted LAN peer sync server listening on port ${OfflineCryptoHelper.PEER_SYNC_PORT}")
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

                val encHeader = request.headers[LanCryptoEnvelope.HEADER_PROTOCOL.lowercase()] ?: ""
                val isAead = encHeader == LanCryptoEnvelope.PROTOCOL_VERSION
                val signature = request.headers["x-fg-signature"] ?: ""
                val paired = stateStore.state.value.pairedIdentity

                when {
                    request.method == "GET" && request.path == "/ping" -> {
                        val runtime = stateStore.state.value
                        val body = JSONObject().apply {
                            put("status", "OK")
                            put("protocol", LanCryptoEnvelope.PROTOCOL_VERSION)
                            put("paired", paired != null)
                            put("familyId", paired?.familyId ?: "")
                            put("childName", paired?.childName ?: android.os.Build.MODEL)
                            put("deviceId", paired?.deviceId ?: "")
                            put("provisioningMode", runtime.provisioningMode)
                            put("port", OfflineCryptoHelper.PEER_SYNC_PORT)
                            put("policyVersion", runtime.policy.version)
                            put("receivedPolicyVersion", runtime.receivedPolicyVersion)
                            put("enforcedPolicyVersion", runtime.enforcedPolicyVersion)
                        }.toString()
                        writeResponse(out, 200, "OK", body)
                    }

                    request.method == "POST" && request.path == "/policy" -> {
                        if (paired == null) {
                            writeResponse(out, 409, "Conflict", """{"error":"DEVICE_NOT_PAIRED"}""")
                            return
                        }
                        val plainBody = unwrapRequestBody(paired, "/policy", request.body, isAead, signature)
                        if (plainBody == null) {
                            writeResponse(out, 401, "Unauthorized", """{"error":"INVALID_OR_REPLAYED_PACKET"}""")
                            return
                        }
                        val policy = OfflinePolicySnapshot.fromJsonObject(JSONObject(plainBody))
                        val applied = stateStore.applyPolicy(policy, "AES-GCM LAN Sync")
                        if (applied) {
                            onPolicyApplied(policy)
                        }
                        val runtime = stateStore.state.value
                        val resp = JSONObject().apply {
                            put("status", "ACKNOWLEDGED")
                            put("appliedVersion", runtime.policy.version)
                            put("receivedPolicyVersion", runtime.receivedPolicyVersion)
                            put("enforcedPolicyVersion", runtime.enforcedPolicyVersion)
                            put("checksumSha256", runtime.policy.checksumSha256())
                        }.toString()
                        writeMaybeEncryptedResponse(out, 200, "OK", resp, paired, "/policy", isAead)
                    }

                    (request.method == "GET" || request.method == "POST") && request.path == "/telemetry" -> {
                        if (paired == null) {
                            writeResponse(out, 409, "Conflict", """{"error":"DEVICE_NOT_PAIRED"}""")
                            return
                        }
                        val verified = if (isAead) {
                            unwrapRequestBody(paired, "/telemetry", request.body, true, "") != null
                        } else {
                            val tsHeader = request.headers["x-fg-timestamp"] ?: ""
                            OfflineCryptoHelper.verifySignature(paired.hmacSecretHex, tsHeader, signature)
                        }
                        if (!verified) {
                            writeResponse(out, 401, "Unauthorized", """{"error":"INVALID_OR_REPLAYED_PACKET"}""")
                            return
                        }
                        val runtime = stateStore.state.value
                        val privateDns = DeviceOwnerHelper.detectPrivateDnsState(context)
                        val telemetry = OfflineChildTelemetry(
                            deviceId = paired.deviceId,
                            deviceName = android.os.Build.MODEL,
                            childName = paired.childName,
                            provisioningMode = DeviceOwnerHelper.provisioningMode(context),
                            appliedPolicyVersion = runtime.enforcedPolicyVersion,
                            receivedPolicyVersion = runtime.receivedPolicyVersion,
                            enforcedPolicyVersion = runtime.enforcedPolicyVersion,
                            usageAccessGranted = runtime.usageStatsGranted,
                            overlayGranted = runtime.overlayGranted,
                            vpnPrepared = runtime.vpnPrepared,
                            vpnRunning = runtime.vpnRunning,
                            batteryUnoptimized = runtime.batteryUnoptimized,
                            batteryPercent = runtime.batteryPercent,
                            charging = DeviceOwnerHelper.isBatteryCharging(context),
                            privateDnsActive = privateDns.active,
                            privateDnsServer = privateDns.serverName,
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
                        writeMaybeEncryptedResponse(
                            out,
                            200,
                            "OK",
                            telemetry.toJsonObject().toString(),
                            paired,
                            "/telemetry",
                            isAead
                        )
                    }

                    request.method == "POST" && request.path == "/extra-time/decision" -> {
                        if (paired == null) {
                            writeResponse(out, 409, "Conflict", """{"error":"DEVICE_NOT_PAIRED"}""")
                            return
                        }
                        val plainBody = unwrapRequestBody(paired, "/extra-time/decision", request.body, isAead, signature)
                        if (plainBody == null) {
                            writeResponse(out, 401, "Unauthorized", """{"error":"INVALID_OR_REPLAYED_PACKET"}""")
                            return
                        }
                        val obj = JSONObject(plainBody)
                        val requestId = obj.optString("requestId").takeIf { it.isNotBlank() && it != "null" }
                        val approved = obj.optBoolean("approved", false)
                        val pkgName = obj.optString("packageName").takeIf { it.isNotBlank() && it != "null" }
                        val minutes = obj.optInt("minutesGranted", 15)
                        stateStore.applyExtraTimeDecision(requestId, approved, pkgName, minutes)
                        writeMaybeEncryptedResponse(out, 200, "OK", """{"status":"APPLIED"}""", paired, "/extra-time/decision", isAead)
                    }

                    request.method == "POST" && request.path == "/revoke" -> {
                        if (paired == null) {
                            writeResponse(out, 200, "OK", """{"status":"ALREADY_UNPAIRED"}""")
                            return
                        }
                        val plainBody = unwrapRequestBody(paired, "/revoke", request.body, isAead, signature)
                        if (plainBody == null) {
                            writeResponse(out, 401, "Unauthorized", """{"error":"INVALID_OR_REPLAYED_PACKET"}""")
                            return
                        }
                        stateStore.unpair("Remotely unpaired by Guardian over encrypted LAN")
                        writeMaybeEncryptedResponse(out, 200, "OK", """{"status":"REVOKED"}""", paired, "/revoke", isAead)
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

    private fun unwrapRequestBody(
        paired: PairedDeviceIdentity,
        route: String,
        body: String,
        isAead: Boolean,
        legacySignature: String
    ): String? {
        return if (isAead) {
            val dec = LanCryptoEnvelope.decrypt(
                hmacSecretHex = paired.hmacSecretHex,
                expectedFamilyId = paired.familyId,
                expectedRoute = route,
                envelopeJson = body,
                replayGuard = replayGuard
            )
            if (dec.success) {
                dec.payload
            } else {
                Log.w(TAG, "Rejected LAN AEAD packet on $route: ${dec.errorCode}")
                null
            }
        } else {
            if (OfflineCryptoHelper.verifySignature(paired.hmacSecretHex, body, legacySignature)) {
                body
            } else {
                null
            }
        }
    }

    private fun writeMaybeEncryptedResponse(
        out: OutputStream,
        code: Int,
        reason: String,
        plainJson: String,
        paired: PairedDeviceIdentity,
        route: String,
        encrypt: Boolean
    ) {
        if (encrypt) {
            val env = LanCryptoEnvelope.encrypt(
                hmacSecretHex = paired.hmacSecretHex,
                familyId = paired.familyId,
                route = route,
                plaintext = plainJson
            )
            writeResponse(out, code, reason, env, extraHeader = "${LanCryptoEnvelope.HEADER_PROTOCOL}: ${LanCryptoEnvelope.PROTOCOL_VERSION}\r\n")
        } else {
            writeResponse(out, code, reason, plainJson)
        }
    }

    private data class HttpReq(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String
    )

    private fun readHttpRequest(input: BufferedInputStream): HttpReq? {
        var curr: Int
        var line = StringBuilder()
        var requestLine: String? = null
        val headers = mutableMapOf<String, String>()

        while (true) {
            curr = input.read()
            if (curr == -1) return null
            if (curr == '\n'.code) {
                val cleanLine = line.toString().trimEnd('\r')
                if (cleanLine.isEmpty()) break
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
        }

        val parts = (requestLine ?: return null).split(" ")
        if (parts.size < 2) return null
        val method = parts[0].uppercase()
        val path = parts[1].substringBefore("?")
        val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 512_000) ?: 0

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

    private fun writeResponse(
        out: OutputStream,
        code: Int,
        reason: String,
        jsonBody: String,
        extraHeader: String = ""
    ) {
        val bodyBytes = jsonBody.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: application/json\r\n")
            if (extraHeader.isNotEmpty()) append(extraHeader)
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
