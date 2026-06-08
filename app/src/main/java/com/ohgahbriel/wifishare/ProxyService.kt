package com.ohgahbriel.wifishare

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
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
    }

    private var httpHandler: HttpProxyHandler? = null
    private var socks5Handler: Socks5ProxyHandler? = null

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

        httpHandler = HttpProxyHandler(HTTP_PORT).also { it.start() }
        socks5Handler = Socks5ProxyHandler(SOCKS5_PORT).also { it.start() }
        isRunning = true
    }

    private fun stopProxy() {
        isRunning = false
        httpHandler?.stop()
        socks5Handler?.stop()
        httpHandler = null
        socks5Handler = null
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
        return NotificationCompat.Builder(this, NOTIF_CHANNEL)
            .setContentTitle("Surge Tunnel Active")
            .setContentText("HTTP :$HTTP_PORT \u2022 SOCKS5 :$SOCKS5_PORT")
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_delete, "Stop", stopIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        stopProxy()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
