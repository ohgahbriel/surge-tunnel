package com.ohgahbriel.wifishare

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.ohgahbriel.wifishare.databinding.ActivityMainBinding
import java.net.Inet4Address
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

        binding.btnToggle.setOnClickListener {
            if (ProxyService.isRunning) stopProxy() else startProxy()
        }

        binding.btnQr.setOnClickListener {
            startActivity(Intent(this, QrActivity::class.java).apply {
                putExtra(QrActivity.EXTRA_IP, getLocalIpAddress())
                putExtra(QrActivity.EXTRA_HTTP_PORT, ProxyService.HTTP_PORT)
                putExtra(QrActivity.EXTRA_SOCKS5_PORT, ProxyService.SOCKS5_PORT)
            })
        }

        binding.btnCopyDesktop.setOnClickListener {
            copyToClipboard("Desktop connect command", binding.tvCmdDesktop.text.toString())
        }

        binding.btnCopyTermux.setOnClickListener {
            copyToClipboard("Termux connect command", binding.tvCmdTermux.text.toString())
        }

        binding.btnCopyWindows.setOnClickListener {
            copyToClipboard("Windows connect command", binding.tvCmdWindows.text.toString())
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(statsRunnable)
        syncUi()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(statsRunnable)
    }

    private fun startProxy() {
        startForegroundService(Intent(this, ProxyService::class.java).apply {
            action = ProxyService.ACTION_START
        })
        syncUi()
    }

    private fun stopProxy() {
        startService(Intent(this, ProxyService::class.java).apply {
            action = ProxyService.ACTION_STOP
        })
        syncUi()
    }

    private fun syncUi() {
        val ip = getLocalIpAddress()
        binding.tvIpAddress.text = "IP: $ip"

        if (ProxyService.isRunning) {
            binding.btnToggle.text = "Stop Proxy"
            binding.btnToggle.setBackgroundColor(getColor(R.color.red))
            binding.btnQr.isEnabled = true
            binding.layoutCommands.visibility = View.VISIBLE
            updateCommands(ip)
        } else {
            binding.btnToggle.text = "Start Proxy"
            binding.btnToggle.setBackgroundColor(getColor(R.color.green))
            binding.btnQr.isEnabled = false
            binding.layoutCommands.visibility = View.GONE
        }
    }

    private fun updateStats() {
        val inKb  = ProxyService.bytesIn.get() / 1024
        val outKb = ProxyService.bytesOut.get() / 1024
        binding.tvStats.text = "▲ ${outKb}KB  ▼ ${inKb}KB  Conns: ${ProxyService.activeConnections.get()}"
        syncUi()
    }

    private fun updateCommands(ip: String) {
        val branch = "claude/git-push-config-o883o"
        val raw = "https://raw.githubusercontent.com/ohgahbriel/wifishare/$branch"
        binding.tvCmdDesktop.text = ". <(curl -fsSL $raw/connect.sh) $ip"
        binding.tvCmdTermux.text =
            "export http_proxy=http://$ip:${ProxyService.HTTP_PORT} " +
            "https_proxy=http://$ip:${ProxyService.HTTP_PORT} " +
            "HTTP_PROXY=http://$ip:${ProxyService.HTTP_PORT} " +
            "HTTPS_PROXY=http://$ip:${ProxyService.HTTP_PORT} " +
            "ALL_PROXY=socks5://$ip:${ProxyService.SOCKS5_PORT}"
        binding.tvCmdWindows.text =
            "\$p=\"$ip\"; \$r='HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings'; " +
            "Set-ItemProperty \$r ProxyEnable 1; Set-ItemProperty \$r ProxyServer \"\${p}:${ProxyService.HTTP_PORT}\"; " +
            "\$env:HTTP_PROXY=\"http://\${p}:${ProxyService.HTTP_PORT}\"; " +
            "\$env:HTTPS_PROXY=\"http://\${p}:${ProxyService.HTTP_PORT}\"; " +
            "\$env:ALL_PROXY=\"socks5://\${p}:${ProxyService.SOCKS5_PORT}\""
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, "Copied!", Toast.LENGTH_SHORT).show()
    }

    private fun getLocalIpAddress(): String {
        // Get the WiFi client IP so we can skip it in hotspot mode
        val wifiIp = try {
            @Suppress("DEPRECATION")
            val ip = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
                .connectionInfo.ipAddress
            if (ip != 0) "${ip and 0xFF}.${(ip shr 8) and 0xFF}.${(ip shr 16) and 0xFF}.${(ip shr 24) and 0xFF}" else ""
        } catch (_: Exception) { "" }

        // Find a non-loopback, up interface with an IPv4 that differs from the WiFi client IP.
        // When hotspot is on, this returns the hotspot gateway IP (e.g. 192.168.43.1)
        // instead of the WiFi client address that WifiManager returns.
        try {
            NetworkInterface.getNetworkInterfaces()?.toList()?.forEach { iface ->
                if (iface.isLoopback || !iface.isUp) return@forEach
                iface.inetAddresses.toList().forEach { addr ->
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: return@forEach
                        if (ip != wifiIp) return ip
                    }
                }
            }
        } catch (_: Exception) {}

        if (wifiIp.isNotEmpty()) return wifiIp
        return "Unavailable"
    }
}
