package com.ohgahbriel.wifishare

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat

/**
 * The CLIENT side: turns THIS phone into a VPN whose traffic is tunnelled to a Surge
 * Tunnel host (another phone running the proxy) and out over that host's mobile data.
 *
 * Packets are captured on a TUN interface and handed to the bundled tun2socks engine
 * ([TProxyService]) which relays them to the host's SOCKS5 proxy. The host's address
 * sits on the local Wi-Fi (192.168.x.x), so we deliberately keep LAN/RFC-1918 ranges
 * OUT of the tunnel — otherwise the engine's own connection to the proxy would loop
 * back into the VPN.
 */
class TunnelClientVpnService : VpnService() {

    companion object {
        const val ACTION_CONNECT = "com.ohgahbriel.wifishare.VPN_CONNECT"
        const val ACTION_DISCONNECT = "com.ohgahbriel.wifishare.VPN_DISCONNECT"
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_USER = "user"
        const val EXTRA_PASS = "pass"

        private const val NOTIF_CHANNEL = "surge_tunnel_vpn"
        private const val NOTIF_ID = 2
        private const val MTU = 8500

        @Volatile
        var running = false
            private set
    }

    private var vpnInterface: ParcelFileDescriptor? = null
    private var worker: Thread? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                stopTunnel()
                return START_NOT_STICKY
            }
            else -> {
                val host = intent?.getStringExtra(EXTRA_HOST)
                val port = intent?.getIntExtra(EXTRA_PORT, ProxyService.SOCKS5_PORT)
                    ?: ProxyService.SOCKS5_PORT
                if (host.isNullOrEmpty()) {
                    stopSelf(); return START_NOT_STICKY
                }
                connect(host, port, intent.getStringExtra(EXTRA_USER), intent.getStringExtra(EXTRA_PASS))
            }
        }
        return START_STICKY
    }

    private fun connect(host: String, port: Int, user: String?, pass: String?) {
        if (running) return
        if (!TProxyService.available) {
            // No native engine in this build — nothing to run.
            stopSelf()
            return
        }

        val builder = Builder()
            .setSession("Surge Tunnel")
            .setMtu(MTU)
            .addAddress("198.18.0.1", 32)
            .addDnsServer("1.1.1.1")
            .addDnsServer("8.8.8.8")
        addTunnelRoutesBypassingLan(builder, host)
        // Don't route our own app back through the tunnel.
        runCatching { builder.addDisallowedApplication(packageName) }

        val iface = runCatching { builder.establish() }.getOrNull() ?: run {
            stopSelf(); return
        }
        vpnInterface = iface

        createChannel()
        startForeground(NOTIF_ID, buildNotification(host))

        val config = buildEngineConfig(host, port, user, pass)
        running = true
        worker = Thread {
            // Blocks until nativeStop() is called.
            runCatching { TProxyService.nativeRun(config, iface.fd) }
            running = false
        }.apply { isDaemon = true; start() }
    }

    private fun stopTunnel() {
        running = false
        runCatching { if (TProxyService.available) TProxyService.nativeStop() }
        runCatching { worker?.join(2000) }
        worker = null
        runCatching { vpnInterface?.close() }
        vpnInterface = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION") stopForeground(true)
        }
        stopSelf()
    }

    /**
     * Route the whole IPv4 internet into the tunnel EXCEPT private/RFC-1918 ranges,
     * so the local Wi-Fi network (and the proxy host on it) stay on the real network.
     * This is the standard "bypass private networks" route set.
     */
    private fun addTunnelRoutesBypassingLan(builder: Builder, @Suppress("UNUSED_PARAMETER") host: String) {
        val routes = arrayOf(
            "0.0.0.0/5", "8.0.0.0/7", "11.0.0.0/8", "12.0.0.0/6", "16.0.0.0/4",
            "32.0.0.0/3", "64.0.0.0/2", "128.0.0.0/3", "160.0.0.0/5", "168.0.0.0/6",
            "172.0.0.0/12", "172.32.0.0/11", "172.64.0.0/10", "172.128.0.0/9",
            "173.0.0.0/8", "174.0.0.0/7", "176.0.0.0/4", "192.0.0.0/9",
            "192.128.0.0/11", "192.160.0.0/13", "192.169.0.0/16", "192.170.0.0/15",
            "192.172.0.0/14", "192.176.0.0/12", "192.192.0.0/10", "193.0.0.0/8",
            "194.0.0.0/7", "196.0.0.0/6", "200.0.0.0/5", "208.0.0.0/4", "240.0.0.0/4"
        )
        for (route in routes) {
            val (addr, prefix) = route.split("/")
            runCatching { builder.addRoute(addr, prefix.toInt()) }
        }
    }

    private fun buildEngineConfig(host: String, port: Int, user: String?, pass: String?): String {
        val auth = if (!user.isNullOrEmpty() && !pass.isNullOrEmpty())
            "  username: '$user'\n  password: '$pass'\n" else ""
        return buildString {
            append("tunnel:\n")
            append("  mtu: $MTU\n")
            append("socks5:\n")
            append("  address: $host\n")
            append("  port: $port\n")
            append("  udp: 'udp'\n")
            append(auth)
            append("misc:\n")
            append("  log-level: none\n")
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIF_CHANNEL, "Surge Tunnel VPN", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Connected to a Surge Tunnel host" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(host: String): Notification {
        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, TunnelClientVpnService::class.java).apply { action = ACTION_DISCONNECT },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, NOTIF_CHANNEL)
            .setContentTitle("Surge Tunnel Connected")
            .setContentText("Tunnelling through $host")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Disconnect", stopIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        stopTunnel()
        super.onDestroy()
    }
}
