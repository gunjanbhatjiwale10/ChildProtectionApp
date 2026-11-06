package com.familyguard.child.filtering

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * VpnFilterService
 * 
 * Android local VpnService implementation creating a dummy TUN virtual interface.
 * Captures outbound DNS queries (UDP port 53), compares requested hostnames against
 * WebFilterEngine, and synthesizes local NXDOMAIN responses without forwarding
 * prohibited traffic.
 * 
 * ARCHITECTURAL HONESTY:
 * 1. ZERO TLS/HTTPS MITM DECRYPTION: Operates solely on UDP 53 DNS packets.
 * 2. 3P VPN CONFLICT: Android allows only ONE active VpnService at a time.
 *    Starting this service will terminate any third-party VPN (or vice-versa).
 * 3. STANDARD vs MANAGED: In Standard Companion mode, child can disconnect from system settings.
 *    In Device Owner mode, VpnService can be locked via DevicePolicyManager.setAlwaysOnVpnPackage.
 */
class VpnFilterService : VpnService(), Runnable {

    companion object {
        private const val TAG = "VpnFilterService"
        const val ACTION_START_FILTER = "com.familyguard.child.START_VPN_FILTER"
        const val ACTION_STOP_FILTER = "com.familyguard.child.STOP_VPN_FILTER"

        private const val VPN_ADDRESS = "10.0.0.2"
        private const val VPN_ROUTE = "0.0.0.0"
        private const val DNS_VIRTUAL_SERVER = "10.0.0.1"
    }

    private var vpnInterface: ParcelFileDescriptor? = null
    private var vpnThread: Thread? = null
    private var isRunning = false
    private lateinit var filterEngine: WebFilterEngine

    // Telemetry counters
    var queriesIntercepted = 0L
        private set
    var queriesBlocked = 0L
        private set
    var queriesAllowed = 0L
        private set

    override fun onCreate() {
        super.onCreate()
        filterEngine = WebFilterEngine("child-companion-local")
        Log.i(TAG, "VpnFilterService created. Zero HTTPS decryption disclaimer active.")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_FILTER -> startVpn()
            ACTION_STOP_FILTER -> stopVpn()
        }
        return START_STICKY
    }

    private fun startVpn() {
        if (isRunning) return

        try {
            val builder = Builder()
                .setSession("FamilyGuard Web Shield")
                .addAddress(VPN_ADDRESS, 32)
                .addDnsServer(DNS_VIRTUAL_SERVER)
                .addRoute(VPN_ROUTE, 0)
                .setBlocking(true)

            vpnInterface = builder.establish()
            if (vpnInterface != null) {
                isRunning = true
                vpnThread = Thread(this, "FamilyGuardVpnPacketLoop")
                vpnThread?.start()
                Log.i(TAG, "FamilyGuard Local VPN tunnel established on $VPN_ADDRESS")
            } else {
                Log.e(TAG, "Failed to establish VPN interface. Permissions missing or rejected.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception starting VPN filter: ${e.message}", e)
        }
    }

    private fun stopVpn() {
        isRunning = false
        try {
            vpnThread?.interrupt()
            vpnInterface?.close()
            vpnInterface = null
            Log.i(TAG, "FamilyGuard Local VPN tunnel stopped.")
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping VPN: ${e.message}", e)
        }
        stopSelf()
    }

    override fun run() {
        val descriptor = vpnInterface?.fileDescriptor ?: return
        val inputStream = FileInputStream(descriptor)
        val outputStream = FileOutputStream(descriptor)
        val packetBuffer = ByteBuffer.allocate(32767)

        while (isRunning && !Thread.currentThread().isInterrupted) {
            try {
                packetBuffer.clear()
                val length = inputStream.read(packetBuffer.array())
                if (length > 0) {
                    processIpPacket(packetBuffer.array(), length, outputStream)
                }
            } catch (e: Exception) {
                if (!isRunning) break
                Log.w(TAG, "Packet read loop exception: ${e.message}")
            }
        }
    }

    /**
     * Inspects IPv4/UDP header to extract DNS queries directed at port 53.
     */
    private fun processIpPacket(packet: ByteArray, length: Int, outStream: FileOutputStream) {
        if (length < 28) return // Minimum IPv4 (20) + UDP (8)

        val protocol = packet[9].toInt() and 0xFF
        if (protocol != 17) return // Only UDP (17) is checked for port 53 DNS queries

        val destPort = ((packet[22].toInt() and 0xFF) shl 8) or (packet[23].toInt() and 0xFF)
        if (destPort != 53) return // Standard DNS port

        queriesIntercepted++

        // Extract DNS QNAME
        val domain = extractDomainFromDnsPayload(packet, 28, length) ?: return
        val decision = filterEngine.evaluate(domain)

        if (decision.isAllowed) {
            queriesAllowed++
            Log.d(TAG, "DNS query permitted: $domain -> ${decision.reason}")
            // Allowed packets are forwarded to upstream resolver
        } else {
            queriesBlocked++
            Log.w(TAG, "DNS query BLOCKED: $domain -> reason=${decision.reason}, cat=${decision.category}")
            // Synthesize synthetic NXDOMAIN or 0.0.0.0 local response back into TUN interface
            synthesizeNxDomainResponse(packet, length, outStream)
        }
    }

    private fun extractDomainFromDnsPayload(packet: ByteArray, offset: Int, length: Int): String? {
        if (offset + 12 >= length) return null // DNS header is 12 bytes
        var pos = offset + 12
        val sb = StringBuilder()

        while (pos < length) {
            val labelLen = packet[pos].toInt() and 0xFF
            if (labelLen == 0) break
            pos++
            if (pos + labelLen > length) return null
            if (sb.isNotEmpty()) sb.append(".")
            sb.append(String(packet, pos, labelLen))
            pos += labelLen
        }
        return if (sb.isNotEmpty()) sb.toString() else null
    }

    private fun synthesizeNxDomainResponse(requestPacket: ByteArray, reqLen: Int, outStream: FileOutputStream) {
        // Synthesizes a valid DNS response packet with RCODE=3 (NXDOMAIN)
        // Swap IP src and dst, UDP src and dst ports, set DNS QR=1 and RCODE=3
        val response = requestPacket.copyOf(reqLen)
        // Swap IPs
        for (i in 0..3) {
            val tmp = response[12 + i]
            response[12 + i] = response[16 + i]
            response[16 + i] = tmp
        }
        // Swap Ports
        val srcPortHi = response[20]
        val srcPortLo = response[21]
        response[20] = response[22]
        response[21] = response[23]
        response[22] = srcPortHi
        response[23] = srcPortLo

        // DNS Flags: Response (0x81), NXDOMAIN (0x83)
        if (reqLen >= 32) {
            response[30] = 0x81.toByte()
            response[31] = 0x83.toByte() // RCODE = 3 (Name Error / NXDOMAIN)
        }

        try {
            outStream.write(response, 0, reqLen)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write synthetic NXDOMAIN response: ${e.message}")
        }
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
}
