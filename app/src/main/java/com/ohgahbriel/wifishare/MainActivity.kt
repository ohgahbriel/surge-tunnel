package com.ohgahbriel.wifishare

import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import com.ohgahbriel.wifishare.databinding.ActivityMainBinding
import java.net.NetworkInterface

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val handler = Handler(Looper.getMainLooper())
    private val statsRunnable = object : Runnable {
        override fun run() {
            updateStats()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.tvHttpPort.text = "HTTP Port: ${ProxyService.HTTP_PORT}"
        binding.tvSocks5Port.text = "SOCKS5 Port: ${ProxyService.SOCKS5_PORT}"
        binding.tvIpAddress.text = "IP: ${getLocalIpAddress()}"

        binding.btnToggle.setOnClickListener {
            if (ProxyService.isRunning) stopProxy() else startProxy()
        }

        binding.btnQr.setOnClickListener {
            val ip = getLocalIpAddress()
            val intent = Intent(this, QrActivity::class.java).apply {
                putExtra(QrActivity.EXTRA_IP, ip)
                putExtra(QrActivity.EXTRA_HTTP_PORT, ProxyService.HTTP_PORT)
                putExtra(QrActivity.EXTRA_SOCKS5_PORT, ProxyService.SOCKS5_PORT)
            }
            startActivity(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(statsRunnable)
        updateToggleButton()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(statsRunnable)
    }

    private fun startProxy() {
        val intent = Intent(this, ProxyService::class.java).apply {
            action = ProxyService.ACTION_START
        }
        startForegroundService(intent)
        updateToggleButton()
    }

    private fun stopProxy() {
        val intent = Intent(this, ProxyService::class.java).apply {
            action = ProxyService.ACTION_STOP
        }
        startService(intent)
        updateToggleButton()
    }

    private fun updateToggleButton() {
        if (ProxyService.isRunning) {
            binding.btnToggle.text = "Stop Proxy"
            binding.btnToggle.setBackgroundColor(getColor(R.color.red))
        } else {
            binding.btnToggle.text = "Start Proxy"
            binding.btnToggle.setBackgroundColor(getColor(R.color.green))
        }
        binding.btnQr.isEnabled = ProxyService.isRunning
    }

    private fun updateStats() {
        val inKb = ProxyService.bytesIn.get() / 1024
        val outKb = ProxyService.bytesOut.get() / 1024
        val conns = ProxyService.activeConnections.get()
        binding.tvStats.text = "▲ ${outKb}KB  ▼ ${inKb}KB  Connections: $conns"
        binding.tvIpAddress.text = "IP: ${getLocalIpAddress()}"
        updateToggleButton()
    }

    private fun getLocalIpAddress(): String {
        try {
            val wifiManager = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            val ip = wifiManager.connectionInfo.ipAddress
            if (ip != 0) {
                return "${ip and 0xFF}.${(ip shr 8) and 0xFF}.${(ip shr 16) and 0xFF}.${(ip shr 24) and 0xFF}"
            }
        } catch (_: Exception) {}

        try {
            NetworkInterface.getNetworkInterfaces()?.toList()?.forEach { iface ->
                if (iface.isLoopback || !iface.isUp) return@forEach
                iface.inetAddresses.toList().forEach { addr ->
                    if (!addr.isLoopbackAddress && addr is java.net.Inet4Address) {
                        return addr.hostAddress ?: "?"
                    }
                }
            }
        } catch (_: Exception) {}

        return "Unavailable"
    }
}
