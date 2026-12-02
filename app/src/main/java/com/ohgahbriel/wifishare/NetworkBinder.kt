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

            override fun onLost(network: Network) {
                if (cellularNetwork == network) {
                    cellularNetwork = null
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
    }

    /**
     * Open an upstream connection to [host]:[port]. Routes over mobile data when it's
     * available and preferred (resolving DNS on the cellular network too); otherwise
     * falls back to the default network so the proxy still works on Wi-Fi-only devices.
     */
    fun openUpstream(host: String, port: Int, timeoutMs: Int = 30_000): Socket {
        val net = if (preferMobileData) cellularNetwork else null
        return if (net != null) {
            // DNS resolved via the cellular network, then a socket bound to that network.
            val address = net.getByName(host)
            net.socketFactory.createSocket(address, port).apply { soTimeout = timeoutMs }
        } else {
            Socket().apply {
                connect(InetSocketAddress(host, port), timeoutMs)
                soTimeout = timeoutMs
            }
        }
    }
}
