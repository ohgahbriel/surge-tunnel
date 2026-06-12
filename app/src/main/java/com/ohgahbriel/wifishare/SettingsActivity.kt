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

        binding.tvVersion.text = "1.1.1"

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
}