package com.ohgahbriel.wifishare

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.ohgahbriel.wifishare.databinding.ActivityMainBinding
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var signalMonitor: SignalMonitor? = null
    private val handler = Handler(Looper.getMainLooper())
    private val statsRunnable = object : Runnable {
        override fun run() {
            updateStats()
            handler.postDelayed(this, 1000)
        }
    }

    // Android VPN consent dialog → on approval, scan the host's QR.
    private val vpnConsentLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) startTunnelScan()
        }

    // QR scan of the host phone's code → connect the VPN.
    private val scanLauncher: ActivityResultLauncher<ScanOptions> =
        registerForActivityResult(ScanContract()) { result ->
            result.contents?.let { connectTunnelFromQr(it) }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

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

        binding.btnConnectTunnel.setOnClickListener { onConnectTunnelClicked() }
        binding.btnUsbTether.setOnClickListener { openTetherSettings() }
    }

    /** Client mode: connect THIS phone's traffic through a host running the proxy. */
    private fun onConnectTunnelClicked() {
        if (TunnelClientVpnService.running) {
            ContextCompat.startForegroundService(
                this,
                Intent(this, TunnelClientVpnService::class.java)
                    .apply { action = TunnelClientVpnService.ACTION_DISCONNECT }
            )
            handler.postDelayed({ syncUi() }, 300)
            return
        }
        if (!TProxyService.available) {
            Toast.makeText(this, R.string.vpn_engine_missing, Toast.LENGTH_LONG).show()
            return
        }
        val prepare = VpnService.prepare(this)
        if (prepare != null) vpnConsentLauncher.launch(prepare) else startTunnelScan()
    }

    private fun startTunnelScan() {
        scanLauncher.launch(ScanOptions().apply {
            setPrompt(getString(R.string.scan_host_qr))
            setBeepEnabled(false)
            setOrientationLocked(false)
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        })
    }

    /** Parse "PROXY:HTTP:ip:8080;SOCKS5:ip:1080;USER:u;PASS:p" and start the tunnel. */
    private fun connectTunnelFromQr(content: String) {
        var host: String? = null
        var port = ProxyService.SOCKS5_PORT
        var user: String? = null
        var pass: String? = null
        for (segment in content.split(";")) {
            when {
                segment.startsWith("SOCKS5:") -> {
                    val hp = segment.removePrefix("SOCKS5:")
                    val idx = hp.lastIndexOf(':')
                    if (idx > 0) {
                        host = hp.substring(0, idx)
                        port = hp.substring(idx + 1).toIntOrNull() ?: port
                    }
                }
                segment.startsWith("USER:") -> user = segment.removePrefix("USER:")
                segment.startsWith("PASS:") -> pass = segment.removePrefix("PASS:")
            }
        }
        if (host.isNullOrEmpty()) {
            Toast.makeText(this, "Not a Surge Tunnel QR code", Toast.LENGTH_SHORT).show()
            return
        }
        ContextCompat.startForegroundService(
            this,
            Intent(this, TunnelClientVpnService::class.java).apply {
                action = TunnelClientVpnService.ACTION_CONNECT
                putExtra(TunnelClientVpnService.EXTRA_HOST, host)
                putExtra(TunnelClientVpnService.EXTRA_PORT, port)
                if (!user.isNullOrEmpty()) putExtra(TunnelClientVpnService.EXTRA_USER, user)
                if (!pass.isNullOrEmpty()) putExtra(TunnelClientVpnService.EXTRA_PASS, pass)
            }
        )
        handler.postDelayed({ syncUi() }, 300)
    }

    override fun onStart() {
        super.onStart()
        // Free forever: the only first-launch step is the intro. No subscription gate.
        if (ProxyConfig.isFirstLaunch(this)) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }
    }

    override fun onResume() {
        super.onResume()
        // Live cellular signal while the screen is up — lets the user find a good spot
        // before (and while) sharing. Independent of the proxy service's own monitor.
        signalMonitor = SignalMonitor(this).also { it.start() }
        handler.post(statsRunnable)
        syncUi()
        if (ProxyConfig.autoStart(this) && !ProxyService.isRunning && !ProxyConfig.isFirstLaunch(this)) {
            startProxy()
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(statsRunnable)
        signalMonitor?.stop()
        signalMonitor = null
    }

    override fun onDestroy() {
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

        binding.btnConnectTunnel.text = getString(
            if (TunnelClientVpnService.running) R.string.disconnect_tunnel else R.string.connect_to_tunnel
        )
    }

    private fun updateStats() {
        val inKb  = ProxyService.bytesIn.get() / 1024
        val outKb = ProxyService.bytesOut.get() / 1024
        binding.tvStatsDown.text = "${inKb} KB"
        binding.tvStatsUp.text = "${outKb} KB"
        binding.tvStatsConns.text = "${ProxyService.activeConnections.get()}"
        updateSignalUi()
        updateUsbUi()
        syncUi()
    }

    /** Paint the live cellular signal readout + the weak-signal warning. */
    private fun updateSignalUi() {
        val sm = signalMonitor
        if (sm != null && sm.hasReading) {
            binding.tvSignalBars.text = sm.barsGlyph()
            binding.tvSignalBars.setTextColor(getColor(if (sm.isWeak) R.color.warn else R.color.text_primary))
            binding.tvSignalWarning.visibility =
                if (sm.isWeak) android.view.View.VISIBLE else android.view.View.GONE
        } else {
            binding.tvSignalBars.text = "—"
            binding.tvSignalBars.setTextColor(getColor(R.color.text_primary))
            binding.tvSignalWarning.visibility = android.view.View.GONE
        }
    }

    /** When a USB-tethered computer is present, show its reachable proxy address. */
    private fun updateUsbUi() {
        val usbIp = getUsbTetherIp()
        if (usbIp != null) {
            val cred = credPrefix()
            binding.tvUsbHint.text = getString(
                R.string.usb_hint_connected,
                "http://$cred$usbIp:${ProxyService.HTTP_PORT}",
                "socks5://$cred$usbIp:${ProxyService.SOCKS5_PORT}"
            )
            binding.tvUsbHint.setTextColor(getColor(R.color.green))
        } else {
            binding.tvUsbHint.text = getString(R.string.usb_hint_disconnected)
            binding.tvUsbHint.setTextColor(getColor(R.color.text_secondary))
        }
    }

    /**
     * Apps can't toggle USB tethering (it needs privileged system permissions), so we
     * deep-link the user to the system tethering screen. Once they enable it, the proxy —
     * which already listens on all interfaces — is reachable at the phone's USB IP.
     */
    private fun openTetherSettings() {
        val tether = Intent().setClassName(
            "com.android.settings", "com.android.settings.TetherSettings"
        )
        if (runCatching { startActivity(tether) }.isFailure &&
            runCatching { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }.isFailure
        ) {
            Toast.makeText(
                this,
                "Open Settings → Network & internet → Hotspot & tethering → USB tethering",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    /** IPv4 of the USB/RNDIS tether interface (e.g. 192.168.42.129), or null if none. */
    private fun getUsbTetherIp(): String? {
        return try {
            NetworkInterface.getNetworkInterfaces()?.toList()?.forEach { iface ->
                val name = iface.name?.lowercase() ?: ""
                if (iface.isUp && !iface.isLoopback &&
                    (name.startsWith("rndis") || name.startsWith("usb") || name.startsWith("ncm"))
                ) {
                    iface.inetAddresses.toList().forEach { addr ->
                        if (!addr.isLoopbackAddress && addr is Inet4Address) {
                            return addr.hostAddress
                        }
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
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
        // Full-tunnel launcher: routes ALL Windows traffic through the phone so nothing
        // leaks out as detectable tethering. Downloads the script to TEMP and runs it;
        // it self-elevates and fetches sing-box once. Passes the access code when auth is on.
        val authArgs =
            if (cred.isEmpty()) ""
            else " -User ${ProxyConfig.username(this)} -Pass ${ProxyConfig.password(this)}"
        binding.tvCmdWindows.text =
            "powershell -NoProfile -ExecutionPolicy Bypass -Command " +
            "\"\$s=\\\"\$env:TEMP\\surge-fulltunnel.ps1\\\"; " +
            "irm $raw/fulltunnel.ps1 -OutFile \$s; " +
            "& \$s -ProxyHost $ip$authArgs\""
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