package com.nearbywalkie.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap

/** Tracks the local networks this phone is on: joined Wi-Fi or Ethernet, and its own hotspot. */
class LocalLinks(context: Context, private val onChange: () -> Unit) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val joined = ConcurrentHashMap<Network, LinkProperties>()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
            joined[network] = lp
            onChange()
        }

        override fun onLost(network: Network) {
            joined.remove(network)
            onChange()
        }
    }

    fun start() {
        // Internet is deliberately not required: a hotspot with no signal is fine.
        val request = NetworkRequest.Builder()
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()
        cm.registerNetworkCallback(request, callback)
    }

    fun stop() = cm.unregisterNetworkCallback(callback)

    fun current(): List<LinkSpec> {
        val result = ArrayList<LinkSpec>()
        for ((network, lp) in joined) for (la in lp.linkAddresses) {
            val a = la.address as? Inet4Address ?: continue
            result += LinkSpec(
                a, la.prefixLength, LinkSpec.broadcastOf(a, la.prefixLength),
                "$network/${a.hostAddress}"
            ) { network.bindSocket(it) }
        }
        // This phone's own hotspot is not reported as a Network, only as an interface.
        val interfaces = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        } catch (_: Exception) { emptyList() }
        for (ni in interfaces) {
            try {
                if (!ni.isUp || ni.isLoopback || ni.isPointToPoint || MOBILE.any { ni.name.startsWith(it) }) continue
                for (ia in ni.interfaceAddresses) {
                    val a = ia.address as? Inet4Address ?: continue
                    val b = ia.broadcast ?: continue
                    if (!a.isSiteLocalAddress || result.any { it.local == a }) continue
                    result += LinkSpec(a, ia.networkPrefixLength.toInt(), b)
                }
            } catch (_: Exception) { /* interface went away while reading it */ }
        }
        return result
    }

    private companion object { val MOBILE = listOf("rmnet", "ccmni", "pdp", "dummy", "tun") }
}
