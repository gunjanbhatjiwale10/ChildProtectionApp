/*
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.0 — P0-2 ConnectivityManager Network Recovery Monitor.
 */
package com.familyguard.core.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address

enum class NetworkRecoveryEventType {
    NETWORK_RESTORED,
    NETWORK_LOST,
    WIFI_AVAILABLE,
    WIFI_IP_CHANGED
}

data class NetworkRecoveryEvent(
    val type: NetworkRecoveryEventType,
    val localIp: String = "",
    val hasInternet: Boolean = false,
    val hasWifi: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

data class NetworkStatusSnapshot(
    val hasInternet: Boolean = false,
    val hasWifi: Boolean = false,
    val localIpv4: String = "",
    val lastTransitionMs: Long = System.currentTimeMillis()
)

/**
 * Monitors real Android network state transitions via ConnectivityManager.NetworkCallback
 * so offline Parent and Child devices detect reconnection, Wi-Fi changes, and IP changes
 * within seconds and trigger automatic NSD rebind + Cloud/LAN two-way reconciliation (FG30-SYNC-001..004).
 */
class NetworkRecoveryMonitor(context: Context) {

    companion object {
        private const val TAG = "NetworkRecoveryMonitor"
    }

    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    @Volatile
    private var registered = false
    private var lastKnownIpv4: String = ""
    private var defaultCallback: ConnectivityManager.NetworkCallback? = null
    private var wifiCallback: ConnectivityManager.NetworkCallback? = null

    private val _status = MutableStateFlow(probeCurrentStatus())
    val status: StateFlow<NetworkStatusSnapshot> = _status.asStateFlow()

    private val _events = MutableSharedFlow<NetworkRecoveryEvent>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: SharedFlow<NetworkRecoveryEvent> = _events.asSharedFlow()

    fun start() {
        if (registered) return
        val cm = connectivityManager ?: return
        registered = true
        _status.value = probeCurrentStatus()
        lastKnownIpv4 = _status.value.localIpv4

        val defCb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val snap = probeCurrentStatus()
                val wasOffline = !_status.value.hasInternet
                _status.value = snap
                if (wasOffline || snap.hasInternet) {
                    emitEvent(NetworkRecoveryEventType.NETWORK_RESTORED, snap)
                }
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val snap = probeCurrentStatus()
                val prev = _status.value
                _status.value = snap
                if (!prev.hasInternet && snap.hasInternet) {
                    emitEvent(NetworkRecoveryEventType.NETWORK_RESTORED, snap)
                }
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                val ipv4 = extractIpv4(linkProperties)
                val snap = probeCurrentStatus(overrideIp = ipv4)
                _status.value = snap
                if (ipv4.isNotBlank() && ipv4 != lastKnownIpv4) {
                    lastKnownIpv4 = ipv4
                    emitEvent(NetworkRecoveryEventType.WIFI_IP_CHANGED, snap)
                }
            }

            override fun onLost(network: Network) {
                val snap = probeCurrentStatus()
                _status.value = snap
                if (!snap.hasInternet) {
                    emitEvent(NetworkRecoveryEventType.NETWORK_LOST, snap)
                }
            }
        }
        defaultCallback = defCb

        val wfCb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val snap = probeCurrentStatus()
                _status.value = snap
                emitEvent(NetworkRecoveryEventType.WIFI_AVAILABLE, snap)
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                val ipv4 = extractIpv4(linkProperties)
                val snap = probeCurrentStatus(overrideIp = ipv4)
                _status.value = snap
                if (ipv4.isNotBlank() && ipv4 != lastKnownIpv4) {
                    lastKnownIpv4 = ipv4
                    emitEvent(NetworkRecoveryEventType.WIFI_IP_CHANGED, snap)
                }
            }

            override fun onLost(network: Network) {
                val snap = probeCurrentStatus()
                _status.value = snap
                if (!snap.hasWifi) {
                    lastKnownIpv4 = ""
                }
            }
        }
        wifiCallback = wfCb

        try {
            cm.registerDefaultNetworkCallback(defCb)
            val wifiRequest = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(wifiRequest, wfCb)
            Log.i(TAG, "Registered ConnectivityManager default + Wi-Fi recovery callbacks")
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to register network callbacks: ${t.message}")
            registered = false
        }
    }

    fun stop() {
        if (!registered) return
        registered = false
        val cm = connectivityManager ?: return
        try {
            defaultCallback?.let { cm.unregisterNetworkCallback(it) }
        } catch (_: Throwable) {
        }
        try {
            wifiCallback?.let { cm.unregisterNetworkCallback(it) }
        } catch (_: Throwable) {
        }
        defaultCallback = null
        wifiCallback = null
    }

    fun refreshNow(): NetworkStatusSnapshot {
        val snap = probeCurrentStatus()
        _status.value = snap
        return snap
    }

    private fun emitEvent(type: NetworkRecoveryEventType, snap: NetworkStatusSnapshot) {
        _events.tryEmit(
            NetworkRecoveryEvent(
                type = type,
                localIp = snap.localIpv4,
                hasInternet = snap.hasInternet,
                hasWifi = snap.hasWifi
            )
        )
    }

    private fun probeCurrentStatus(overrideIp: String = ""): NetworkStatusSnapshot {
        val cm = connectivityManager ?: return NetworkStatusSnapshot()
        return try {
            val active = cm.activeNetwork
            val caps = if (active != null) cm.getNetworkCapabilities(active) else null
            val hasInternet = caps != null &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val hasWifi = caps != null &&
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            val ip = overrideIp.ifBlank {
                val lp = if (active != null) cm.getLinkProperties(active) else null
                extractIpv4(lp).ifBlank { OfflineCryptoHelper.getLocalLanIpAddress() ?: "" }
            }
            NetworkStatusSnapshot(
                hasInternet = hasInternet,
                hasWifi = hasWifi,
                localIpv4 = ip,
                lastTransitionMs = System.currentTimeMillis()
            )
        } catch (_: Throwable) {
            NetworkStatusSnapshot()
        }
    }

    private fun extractIpv4(linkProperties: LinkProperties?): String {
        if (linkProperties == null) return ""
        for (la in linkProperties.linkAddresses) {
            val addr = la.address
            if (addr is Inet4Address && !addr.isLoopbackAddress) {
                return addr.hostAddress ?: ""
            }
        }
        return ""
    }
}
