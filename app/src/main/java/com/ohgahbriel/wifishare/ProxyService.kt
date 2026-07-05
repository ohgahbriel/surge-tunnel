package com.ohgahbriel.wifishare

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class ProxyService : Service() {

    companion object {
        const val HTTP_PORT = 8080
        const val SOCKS5_PORT = 1080
        const val ACTION_START = "com.ohgahbriel.wifishare.START"
        const val ACTION_STOP = "com.ohgahbriel.wifishare.STOP"
        private const val NOTIF_CHANNEL = "surge_tunnel_proxy"
        private const val NOTIF_ID = 1

        val bytesIn = AtomicLong(0)
        val bytesOut = AtomicLong(0)
        val activeConnections = AtomicInteger(0)
        var isRunning = false

        /** True when upstream traffic is currently flowing over the mobile data plan. */
        @Volatile
        var mobileDataActive = false

        /** Whether the user asked to share mobile data (vs. default/Wi-Fi route). */
        @Volatile
        var sharingMobilePreferred = true
    }

    private var httpHandler: HttpProxyHandler? = null
    private var socks5Handler: Socks5ProxyHandler? = null
    private var networkBinder: NetworkBinder? = null
    private var signalMonitor: SignalMonitor? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startProxy()
            ACTION_STOP -> {
                stopProxy()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startProxy() {
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())

        bytesIn.set(0)
        bytesOut.set(0)
        activeConnections.set(0)

        sharingMobilePreferred = ProxyConfig.shareMobile(this)
        mobileDataActive = false

        // Keep the CPU/radio awake so long, idle shares don't stall while the screen is off.
        acquireWakeLock()

        val binder = NetworkBinder(this) { active ->
            mobileDataActive = active
            refreshNotification()
        }.apply {
            preferMobileData = sharingMobilePreferred
            start()
        }
        networkBinder = binder

        // Live cellular signal → keeps the notification's bars/weak warning current.
        signalMonitor = SignalMonitor(this) { refreshNotification() }.also { it.start() }

        val auth = ProxyConfig.auth(this)
        httpHandler = HttpProxyHandler(HTTP_PORT, binder, auth).also { it.start() }
        socks5Handler = Socks5ProxyHandler(SOCKS5_PORT, binder, auth).also { it.start() }
        isRunning = true
    }

    private fun stopProxy() {
        isRunning = false
        httpHandler?.stop()
        socks5Handler?.stop()
        networkBinder?.stop()
        signalMonitor?.stop()
        httpHandler = null
        socks5Handler = null
        networkBinder = null
        signalMonitor = null
        mobileDataActive = false
        releaseWakeLock()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SurgeTunnel:proxy")
            ?.apply {
                setReferenceCounted(false)
                runCatching { acquire() }
            }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) runCatching { it.release() } }
        wakeLock = null
    }

    private fun refreshNotification() {
        runCatching {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIF_ID, buildNotification())
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIF_CHANNEL,
                "Surge Tunnel Proxy",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Proxy service running — tap to open Surge Tunnel" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, ProxyService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val route = when {
            !sharingMobilePreferred -> "via default network"
            mobileDataActive -> "via Mobile data"
            else -> "Mobile data unavailable"
        }
        val signal = signalMonitor
        val signalText = if (signal?.hasReading == true) " ${signal.barsGlyph()}" else ""
        val line = "$route$signalText • HTTP :$HTTP_PORT • SOCKS5 :$SOCKS5_PORT"

        val builder = NotificationCompat.Builder(this, NOTIF_CHANNEL)
            .setContentTitle("Surge Tunnel Active")
            .setContentText(line)
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_delete, "Stop", stopIntent)
            .setOngoing(true)

        // Weak reception while sharing mobile data: surface it so the user can reposition.
        if (sharingMobilePreferred && mobileDataActive && signal?.isWeak == true) {
            builder.setContentText("⚠ Weak mobile signal • $line")
                .setStyle(
                    NotificationCompat.BigTextStyle().bigText(
                        "⚠ Weak mobile signal — move to a window or higher spot for better reception.\n$line"
                    )
                )
        }
        return builder.build()
    }

    override fun onDestroy() {
        stopProxy()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
