package com.familyguard.app.child.filtering

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import com.familyguard.app.child.offline.ChildOfflineStateStore
import com.familyguard.core.offline.OfflineDnsEvent
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/**
 * VpnFilterService
 *
 * Local Android VpnService establishing a virtual loopback TUN interface (10.0.0.2).
 * Intercepts outbound UDP port 53 DNS queries, checks hostnames against WebFilterEngine:
 * - Blocked domains: writes synthetic local NXDOMAIN (RCODE=3) back into the TUN socket.
 * - Allowed domains: forwards the DNS query over a protected DatagramSocket (VpnService.protect)
 *   to upstream resolver 1.1.1.1:53 and relays the authentic DNS answer back to the device.
 *
 * ZERO TLS/HTTPS DECRYPTION: Strictly operates on UDP port 53 DNS lookups.
 */
class VpnFilterService : VpnService(), Runnable {

    companion object {
        private const val TAG = "VpnFilterService"
        const val ACTION_START_FILTER = "com.familyguard.app.child.START_VPN_FILTER"
        const val ACTION_STOP_FILTER = "com.familyguard.app.child.STOP_VPN_FILTER"
        const val ACTION_REFRESH_POLICY = "com.familyguard.app.child.REFRESH_VPN_POLICY"

        private const val VPN_ADDRESS = "10.0.0.2"
        private const val DNS_VIRTUAL_SERVER = "10.0.0.1"
        private const val UPSTREAM_DNS_IP = "1.1.1.1"
        private const val CHANNEL_ID = "familyguard_vpn_channel"
        private const val NOTIFICATION_ID = 2002
    }

    private var vpnInterface: ParcelFileDescriptor? = null
    private var vpnThread: Thread? = null
    @Volatile
    private var isRunning = false

    private lateinit var filterEngine: WebFilterEngine
    private lateinit var stateStore: ChildOfflineStateStore
    private val forwardExecutor = Executors.newFixedThreadPool(4)
    private val outputLock = Any()

    override fun onCreate() {
        super.onCreate()
        stateStore = ChildOfflineStateStore.getInstance(this)
        filterEngine = WebFilterEngine(stateStore.state.value.pairedIdentity?.childId ?: "child-local")
        refreshEnginePolicy()
        createNotificationChannel()
        Log.i(TAG, "VpnFilterService initialized. Zero TLS decryption disclaimer active.")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_FILTER -> startVpn()
            ACTION_STOP_FILTER -> stopVpn()
            ACTION_REFRESH_POLICY -> refreshEnginePolicy()
        }
        return START_STICKY
    }

    private fun refreshEnginePolicy() {
        val policy = stateStore.state.value.policy
        filterEngine.updatePolicy(
            WebFilterEngine.DomainPolicy(
                blockedCategories = policy.blockedCategories.toSet(),
                customBlockedDomains = policy.customBlockedDomains.toSet(),
                customAllowedDomains = policy.customAllowedDomains.toSet(),
                blockDirectIpAccess = policy.blockDirectIpAccess,
                safeSearchEnforced = true
            )
        )
    }

    private fun startVpn() {
        refreshEnginePolicy()
        if (isRunning) return

        try {
            startForeground(NOTIFICATION_ID, buildVpnNotification())

            val builder = Builder()
                .setSession("FamilyGuard Local DNS Shield")
                .addAddress(VPN_ADDRESS, 32)
                .addDnsServer(DNS_VIRTUAL_SERVER)
                // Route virtual DNS address traffic through TUN so all DNS lookups pass here
                .addRoute(DNS_VIRTUAL_SERVER, 32)
                .setMtu(1500)
                .setBlocking(true)

            try {
                builder.addDisallowedApplication(packageName)
            } catch (_: Exception) {
            }

            vpnInterface = builder.establish()
            if (vpnInterface != null) {
                isRunning = true
                stateStore.updateVpnRunning(true)
                vpnThread = Thread(this, "FamilyGuardVpnPacketLoop").apply { start() }
                Log.i(TAG, "FamilyGuard Local DNS Shield active on $VPN_ADDRESS -> $DNS_VIRTUAL_SERVER")
            } else {
                Log.e(TAG, "Failed to establish VPN interface; user consent missing.")
                stateStore.updateVpnRunning(false)
                stopSelf()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception starting VPN filter: ${e.message}", e)
            stateStore.updateVpnRunning(false)
        }
    }

    private fun stopVpn() {
        isRunning = false
        stateStore.updateVpnRunning(false)
        try {
            vpnThread?.interrupt()
            vpnInterface?.close()
            vpnInterface = null
            Log.i(TAG, "FamilyGuard Local DNS Shield stopped.")
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping VPN: ${e.message}", e)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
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
                    val packetCopy = packetBuffer.array().copyOf(length)
                    processIpPacket(packetCopy, length, outputStream)
                }
            } catch (e: Exception) {
                if (!isRunning) break
                Log.w(TAG, "Packet read loop exception: ${e.message}")
            }
        }
    }

    private fun processIpPacket(packet: ByteArray, length: Int, outStream: FileOutputStream) {
        if (length < 28) return
        val ipVersion = (packet[0].toInt() ushr 4) and 0x0F
        if (ipVersion != 4) return

        val ipHeaderLen = (packet[0].toInt() and 0x0F) * 4
        if (length < ipHeaderLen + 8) return

        val protocol = packet[9].toInt() and 0xFF
        if (protocol != 17) return // UDP only

        val destPort = ((packet[ipHeaderLen + 2].toInt() and 0xFF) shl 8) or
            (packet[ipHeaderLen + 3].toInt() and 0xFF)
        if (destPort != 53) return

        val dnsOffset = ipHeaderLen + 8
        val domain = extractDomainFromDnsPayload(packet, dnsOffset, length) ?: return

        refreshEnginePolicy()
        val decision = filterEngine.evaluate(domain)
        stateStore.recordDnsEvaluation(
            OfflineDnsEvent(
                domain = decision.domain,
                action = if (decision.isAllowed) "ALLOWED" else "BLOCKED",
                reason = decision.reason,
                category = decision.category,
                timestampMillis = System.currentTimeMillis()
            ),
            allowed = decision.isAllowed
        )

        if (!decision.isAllowed) {
            Log.w(TAG, "DNS BLOCKED: $domain (${decision.reason})")
            synthesizeNxDomainResponse(packet, length, ipHeaderLen, outStream)
        } else {
            val dnsPayload = packet.copyOfRange(dnsOffset, length)
            forwardExecutor.execute {
                forwardDnsToUpstream(packet, ipHeaderLen, dnsPayload, outStream)
            }
        }
    }

    private fun forwardDnsToUpstream(
        originalPacket: ByteArray,
        ipHeaderLen: Int,
        dnsQueryPayload: ByteArray,
        outStream: FileOutputStream
    ) {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket()
            if (!protect(socket)) {
                Log.w(TAG, "protect(socket) returned false")
            }
            socket.soTimeout = 3000

            val upstreamAddr = InetAddress.getByName(UPSTREAM_DNS_IP)
            val requestDatagram = DatagramPacket(dnsQueryPayload, dnsQueryPayload.size, upstreamAddr, 53)
            socket.send(requestDatagram)

            val responseBuf = ByteArray(4096)
            val responseDatagram = DatagramPacket(responseBuf, responseBuf.size)
            socket.receive(responseDatagram)

            val dnsRespLen = responseDatagram.length
            val totalLen = ipHeaderLen + 8 + dnsRespLen
            val responsePacket = ByteArray(totalLen)

            // Copy IP header and swap src/dst IP addresses
            System.arraycopy(originalPacket, 0, responsePacket, 0, ipHeaderLen)
            for (i in 0..3) {
                responsePacket[12 + i] = originalPacket[16 + i]
                responsePacket[16 + i] = originalPacket[12 + i]
            }
            // Update IPv4 Total Length
            responsePacket[2] = ((totalLen ushr 8) and 0xFF).toByte()
            responsePacket[3] = (totalLen and 0xFF).toByte()
            recomputeIpv4Checksum(responsePacket, ipHeaderLen)

            // Swap UDP src and dst ports
            responsePacket[ipHeaderLen] = originalPacket[ipHeaderLen + 2]
            responsePacket[ipHeaderLen + 1] = originalPacket[ipHeaderLen + 3]
            responsePacket[ipHeaderLen + 2] = originalPacket[ipHeaderLen]
            responsePacket[ipHeaderLen + 3] = originalPacket[ipHeaderLen + 1]

            // UDP Length & Checksum (0 = optional in IPv4 per RFC 768)
            val udpLen = 8 + dnsRespLen
            responsePacket[ipHeaderLen + 4] = ((udpLen ushr 8) and 0xFF).toByte()
            responsePacket[ipHeaderLen + 5] = (udpLen and 0xFF).toByte()
            responsePacket[ipHeaderLen + 6] = 0
            responsePacket[ipHeaderLen + 7] = 0

            System.arraycopy(responseBuf, 0, responsePacket, ipHeaderLen + 8, dnsRespLen)

            synchronized(outputLock) {
                if (isRunning) {
                    outStream.write(responsePacket, 0, totalLen)
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Upstream DNS forward error: ${e.message}")
        } finally {
            socket?.close()
        }
    }

    private fun extractDomainFromDnsPayload(packet: ByteArray, offset: Int, length: Int): String? {
        if (offset + 12 >= length) return null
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

    private fun synthesizeNxDomainResponse(
        requestPacket: ByteArray,
        reqLen: Int,
        ipHeaderLen: Int,
        outStream: FileOutputStream
    ) {
        val response = requestPacket.copyOf(reqLen)
        // Swap src and dst IP
        for (i in 0..3) {
            val tmp = response[12 + i]
            response[12 + i] = response[16 + i]
            response[16 + i] = tmp
        }
        recomputeIpv4Checksum(response, ipHeaderLen)

        // Swap UDP src and dst ports
        val srcPortHi = response[ipHeaderLen]
        val srcPortLo = response[ipHeaderLen + 1]
        response[ipHeaderLen] = response[ipHeaderLen + 2]
        response[ipHeaderLen + 1] = response[ipHeaderLen + 3]
        response[ipHeaderLen + 2] = srcPortHi
        response[ipHeaderLen + 3] = srcPortLo

        // Clear UDP checksum so Android kernel accepts modified DNS payload
        response[ipHeaderLen + 6] = 0
        response[ipHeaderLen + 7] = 0

        // Set DNS Flags: QR=1, RD=1 (0x81) and RA=1, RCODE=3 NXDOMAIN (0x83)
        val dnsOffset = ipHeaderLen + 8
        if (reqLen >= dnsOffset + 4) {
            response[dnsOffset + 2] = 0x81.toByte()
            response[dnsOffset + 3] = 0x83.toByte()
        }

        try {
            synchronized(outputLock) {
                if (isRunning) {
                    outStream.write(response, 0, reqLen)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write synthetic NXDOMAIN response: ${e.message}")
        }
    }

    private fun recomputeIpv4Checksum(packet: ByteArray, ipHeaderLen: Int) {
        packet[10] = 0
        packet[11] = 0
        var sum = 0
        var i = 0
        while (i < ipHeaderLen) {
            val word = ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        val checksum = sum.inv() and 0xFFFF
        packet[10] = ((checksum ushr 8) and 0xFF).toByte()
        packet[11] = (checksum and 0xFF).toByte()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "FamilyGuard DNS Filter",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Local DNS safety filter protecting child browsing"
            }
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildVpnNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("FamilyGuard Web Shield Active")
            .setContentText("Local DNS filtering active (Zero HTTPS decryption)")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        stopVpn()
        forwardExecutor.shutdownNow()
        super.onDestroy()
    }
}
