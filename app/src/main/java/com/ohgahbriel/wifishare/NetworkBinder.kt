package com.ohgahbriel.wifishare

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Keeps a live handle to the phone's MOBILE (cellular) network so the proxy can send
 * upstream traffic over the mobile data plan even while the phone itself is connected
 * to Wi-Fi.
 *
 * This is the heart of the product: a phone has to stay on Wi-Fi to be reachable by
 * the devices it's sharing to (they connect to its 192.168.x.x address). But a plain
 * `Socket(host, port)` follows the phone's *default* route — which is Wi-Fi — so the
 * "shared" traffic would just go back out over Wi-Fi and never touch mobile data.
 * By requesting the cellular network explicitly and opening upstream sockets through
 * it, the proxy genuinely shares the mobile data plan.
 *
 * Requires the (normal, auto-granted) CHANGE_NETWORK_STATE permission.
 */
class NetworkBinder(
    context: Context,
    private val onMobileDataChanged: (Boolean) -> Unit = {}
) {

    private val cm = context.applicationContext
        .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    /** When false, upstream uses the default network (Wi-Fi-only fallback / legacy). */
    @Volatile var preferMobileData: Boolean = true

    @Volatile private var cellularNetwork: Network? = null
    private var callback: ConnectivityManager.NetworkCallback? = null

    /** True while we hold a usable mobile-data network. */
    val mobileDataActive: Boolean get() = cellularNetwork != null

    /** True once the mobile network is confirmed to actually reach the internet. */
    @Volatile var validated: Boolean = false
        private set

    /** Carrier's estimated downstream bandwidth in kbps (0 = unknown). For display only. */
    @Volatile var downstreamKbps: Int = 0
        private set

    fun start() {
        if (callback != null) return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                cellularNetwork = network
                onMobileDataChanged(true)
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (network == cellularNetwork) {
                    validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    downstreamKbps = caps.linkDownstreamBandwidthKbps
                }
            }

            override fun onLost(network: Network) {
                if (cellularNetwork == network) {
                    cellularNetwork = null
                    validated = false
                    downstreamKbps = 0
                    onMobileDataChanged(false)
                }
            }
        }
        callback = cb
        // Holding this request keeps cellular alive alongside Wi-Fi for the proxy's lifetime.
        runCatching { cm.requestNetwork(request, cb) }
    }

    fun stop() {
        callback?.let { cb -> runCatching { cm.unregisterNetworkCallback(cb) } }
        callback = null
        cellularNetwork = null
        validated = false
        downstreamKbps = 0
    }

    /**
     * Open an upstream connection to [host]:[port]. Routes over mobile data when it's
     * available and preferred (resolving DNS on the cellular network too); otherwise
     * falls back to the default network so the proxy still works on Wi-Fi-only devices.
     *
     * If the cellular handle was just refreshed by a tower hand-off, the first attempt can
     * fail on a stale [Network]; we retry once with the freshest handle before giving up.
     */
    /**
     * The network upstream traffic should use (mobile when available and preferred),
     * or null to fall back to the phone's default route. Used by the UDP relay to bind
     * its datagram socket and resolve DNS on the same network as TCP upstream.
     */
    fun upstreamNetwork(): Network? = if (preferMobileData) cellularNetwork else null

    fun openUpstream(host: String, port: Int, timeoutMs: Int = 30_000): Socket {
        val net = if (preferMobileData) cellularNetwork else null
        if (net == null) {
            return Socket().apply {
                connect(InetSocketAddress(host, port), timeoutMs)
                soTimeout = timeoutMs
            }
        }
        return try {
            connectVia(net, host, port, timeoutMs)
        } catch (e: Exception) {
            val fresh = if (preferMobileData) cellularNetwork else null
            if (fresh != null && fresh != net) connectVia(fresh, host, port, timeoutMs) else throw e
        }
    }

    /** Resolve DNS on [net] and open a network-bound socket with a real connect timeout. */
    private fun connectVia(net: Network, host: String, port: Int, timeoutMs: Int): Socket {
        val address = net.getByName(host)
        val socket = net.socketFactory.createSocket()
        socket.connect(InetSocketAddress(address, port), timeoutMs)
        socket.soTimeout = timeoutMs
        return socket
    }
}
