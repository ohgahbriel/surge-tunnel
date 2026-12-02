package com.ohgahbriel.wifishare

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.ohgahbriel.wifishare.databinding.ActivityPaywallBinding

class PaywallActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPaywallBinding
    private lateinit var billingManager: BillingManager
    private var selectedProduct = BillingManager.SUB_YEARLY

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPaywallBinding.inflate(layoutInflater)
        setContentView(binding.root)

        billingManager = BillingManager(this)
        billingManager.initialize()

        val trialDays = intent.getIntExtra("trial_days", -1)

        if (trialDays > 0) {
            binding.tvTitle.text = "Your free trial is almost over"
            binding.tvSubtitle.text = "$trialDays days left — upgrade to keep using Surge Tunnel"
            binding.btnSubscribe.text = "Continue Free Trial"
        } else if (trialDays == 0) {
            binding.tvTitle.text = "Your free trial has ended"
            binding.tvSubtitle.text = "Upgrade to continue using Surge Tunnel"
            binding.btnSubscribe.text = "Subscribe Now"
        } else {
            binding.tvTitle.text = "Upgrade to Surge Tunnel Pro"
            binding.tvSubtitle.text = "Share your mobile data with all your devices"
            binding.btnSubscribe.text = "Start Free Trial"
        }

        binding.layoutMonthly.setOnClickListener { selectPlan(false) }
        binding.layoutYearly.setOnClickListener { selectPlan(true) }

        binding.btnSubscribe.setOnClickListener {
            billingManager.startPurchase(selectedProduct, this@PaywallActivity)
        }

        binding.btnRestore.setOnClickListener {
            billingManager.restorePurchases()
            Toast.makeText(this, "Checking purchases...", Toast.LENGTH_SHORT).show()
        }

        binding.tvTerms.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://ohgahbriel.github.io/surge-tunnel/terms.html")))
        }

        binding.tvPrivacy.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://ohgahbriel.github.io/surge-tunnel/privacy.html")))
        }

        selectPlan(true)
    }

    private fun selectPlan(yearly: Boolean) {
        selectedProduct = if (yearly) BillingManager.SUB_YEARLY else BillingManager.SUB_MONTHLY
        binding.layoutYearly.setBackgroundResource(
            if (yearly) R.drawable.bg_toggle_running else R.drawable.bg_card
        )
        binding.layoutMonthly.setBackgroundResource(
            if (!yearly) R.drawable.bg_toggle_running else R.drawable.bg_card
        )
    }

    override fun onDestroy() {
        billingManager.destroy()
        super.onDestroy()
    }
}