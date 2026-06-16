package com.ohgahbriel.wifishare

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.ohgahbriel.wifishare.databinding.ActivitySettingsBinding

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.tvVersion.text = "1.2.0"

        setupToggles()

        binding.btnRate.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=com.surgetunnel.app")))
            } catch (_: Exception) {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/apps/details?id=com.surgetunnel.app")))
            }
        }

        binding.btnShare.setOnClickListener {
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "Check out Surge Tunnel — share your phone's internet with your own computer over your mobile data plan: https://play.google.com/store/apps/details?id=com.surgetunnel.app")
            }
            startActivity(Intent.createChooser(share, "Share Surge Tunnel"))
        }

        binding.btnManageSubscription.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/account/subscriptions")))
            } catch (_: Exception) {
                Toast.makeText(this, "Open Play Store to manage subscriptions", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setupToggles() {
        binding.switchShareMobile.isChecked = ProxyConfig.shareMobile(this)
        binding.switchRequireAuth.isChecked = ProxyConfig.requireAuth(this)
        binding.switchAutoStart.isChecked = ProxyConfig.autoStart(this)
        refreshAuthSummary(ProxyConfig.requireAuth(this))

        binding.switchShareMobile.setOnCheckedChangeListener { _, checked ->
            ProxyConfig.setShareMobile(this, checked)
            if (ProxyService.isRunning) {
                Toast.makeText(this, "Restart the proxy to apply", Toast.LENGTH_SHORT).show()
            }
        }
        binding.switchRequireAuth.setOnCheckedChangeListener { _, checked ->
            ProxyConfig.setRequireAuth(this, checked)
            refreshAuthSummary(checked)
            if (ProxyService.isRunning) {
                Toast.makeText(this, "Restart the proxy to apply", Toast.LENGTH_SHORT).show()
            }
        }
        binding.switchAutoStart.setOnCheckedChangeListener { _, checked ->
            ProxyConfig.setAutoStart(this, checked)
        }
    }

    private fun refreshAuthSummary(enabled: Boolean) {
        binding.tvAuthSummary.text = if (enabled)
            "Access code: ${ProxyConfig.username(this)} / ${ProxyConfig.password(this)}"
        else
            "Password-protect your proxy"
    }
}