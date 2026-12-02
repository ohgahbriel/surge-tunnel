package com.ohgahbriel.wifishare

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.ohgahbriel.wifishare.databinding.ActivityMainBinding
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var billingManager: BillingManager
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

        billingManager = BillingManager(this)

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.btnToggle.setOnClickListener {
            if (ProxyService.isRunning) stopProxy() else startProxy()
        }

        binding.btnQr.setOnClickListener {
            val ip = getLocalIpAddress()
            if (ip == "Unavailable") {
                Toast.makeText(this, "No IP address available", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            startActivity(Intent(this, QrActivity::class.java).apply {
                putExtra(QrActivity.EXTRA_IP, ip)
                putExtra(QrActivity.EXTRA_HTTP_PORT, ProxyService.HTTP_PORT)
                putExtra(QrActivity.EXTRA_SOCKS5_PORT, ProxyService.SOCKS5_PORT)
                if (ProxyConfig.requireAuth(this@MainActivity)) {
                    putExtra(QrActivity.EXTRA_USER, ProxyConfig.username(this@MainActivity))
                    putExtra(QrActivity.EXTRA_PASS, ProxyConfig.password(this@MainActivity))
                }
            })
        }

        binding.btnCopyDesktop.setOnClickListener {
            copyToClipboard("Desktop", binding.tvCmdDesktop.text.toString())
        }
        binding.btnCopyTermux.setOnClickListener {
            copyToClipboard("Termux", binding.tvCmdTermux.text.toString())
        }
        binding.btnCopyWindows.setOnClickListener {
            copyToClipboard("Windows", binding.tvCmdWindows.text.toString())
        }

        binding.tvHttpPort.text = "${ProxyService.HTTP_PORT}"
        binding.tvSocks5Port.text = "${ProxyService.SOCKS5_PORT}"
    }

    override fun onStart() {
        super.onStart()
        if (billingManager.isFirstLaunch()) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }

        billingManager.initialize()

        lifecycleScope.launch {
            billingManager.subscriptionState.collectLatest { state ->
                when (state) {
                    is BillingManager.SubscriptionState.Expired -> {
                        startActivity(Intent(this@MainActivity, PaywallActivity::class.java).apply {
                            putExtra("trial_days", 0)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        })
                        finish()
                    }
                    else -> {} // trial or subscribed: continue
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(statsRunnable)
        syncUi()
        if (ProxyConfig.autoStart(this) && !ProxyService.isRunning && !billingManager.isFirstLaunch()) {
            startProxy()
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(statsRunnable)
    }

    override fun onDestroy() {
        billingManager.destroy()
        super.onDestroy()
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

        if (ProxyService.isRunning) {
            binding.btnToggle.text = getString(R.string.stop)
            binding.btnToggle.setBackgroundColor(getColor(R.color.red))
            binding.tvStatusLabel.text = getString(R.string.status_running) + " · " + sharingRouteLabel()
            binding.tvStatusLabel.setTextColor(getColor(R.color.green))
            binding.layoutCommands.visibility = android.view.View.VISIBLE
            updateCommands(ip)
        } else {
            binding.btnToggle.text = getString(R.string.start)
            binding.btnToggle.setBackgroundColor(getColor(R.color.accent))
            binding.tvStatusLabel.text = getString(R.string.status_stopped)
            binding.tvStatusLabel.setTextColor(getColor(R.color.text_secondary))
            binding.layoutCommands.visibility = android.view.View.GONE
        }

        binding.tvIpAddress.text = if (ip == "Unavailable") "---" else ip
    }

    private fun updateStats() {
        val inKb  = ProxyService.bytesIn.get() / 1024
        val outKb = ProxyService.bytesOut.get() / 1024
        binding.tvStatsDown.text = "${inKb} KB"
        binding.tvStatsUp.text = "${outKb} KB"
        binding.tvStatsConns.text = "${ProxyService.activeConnections.get()}"
        syncUi()
    }

    /** "user:pass@" when auth is on, "" otherwise — embedded into proxy URLs. */
    private fun credPrefix(): String =
        if (ProxyConfig.requireAuth(this))
            "${ProxyConfig.username(this)}:${ProxyConfig.password(this)}@"
        else ""

    private fun sharingRouteLabel(): String = when {
        !ProxyService.sharingMobilePreferred -> "Wi-Fi"
        ProxyService.mobileDataActive -> "Mobile data"
        else -> "Mobile data unavailable"
    }

    private fun updateCommands(ip: String) {
        val branch = "main"
        val raw = "https://raw.githubusercontent.com/ohgahbriel/surge-tunnel/$branch"
        val cred = credPrefix()
        val httpUrl = "http://$cred$ip:${ProxyService.HTTP_PORT}"
        val socksUrl = "socks5://$cred$ip:${ProxyService.SOCKS5_PORT}"

        // Desktop helper takes the IP, and (when auth is on) the access code as a 2nd arg.
        binding.tvCmdDesktop.text =
            if (cred.isEmpty()) ". <(curl -fsSL $raw/connect.sh) $ip"
            else ". <(curl -fsSL $raw/connect.sh) $ip ${ProxyConfig.username(this)}:${ProxyConfig.password(this)}"
        binding.tvCmdTermux.text =
            "export http_proxy=$httpUrl https_proxy=$httpUrl " +
            "HTTP_PROXY=$httpUrl HTTPS_PROXY=$httpUrl ALL_PROXY=$socksUrl"
        binding.tvCmdWindows.text =
            "\$env:HTTP_PROXY=\"$httpUrl\"; \$env:HTTPS_PROXY=\"$httpUrl\"; " +
            "\$env:ALL_PROXY=\"$socksUrl\"; " +
            "\$r='HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings'; " +
            "Set-ItemProperty \$r ProxyEnable 1; Set-ItemProperty \$r ProxyServer \"$ip:${ProxyService.HTTP_PORT}\""
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
    }

    private fun getLocalIpAddress(): String {
        val wifiIp = try {
            @Suppress("DEPRECATION")
            val ip = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
                .connectionInfo.ipAddress
            if (ip != 0) "${ip and 0xFF}.${(ip shr 8) and 0xFF}.${(ip shr 16) and 0xFF}.${(ip shr 24) and 0xFF}" else ""
        } catch (_: Exception) { "" }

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