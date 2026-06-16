package com.ohgahbriel.wifishare

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.ohgahbriel.wifishare.databinding.ActivityOnboardingBinding

class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding

    private val pages = listOf(
        PageData(
            "Your Data Plan, Everywhere",
            "Surge Tunnel turns your phone into a personal proxy so your laptop, tablet, or another phone can get online through your own mobile data plan."
        ),
        PageData(
            "One-Tap Connect",
            "Start the proxy, scan the QR code or copy a one-line command, and you're online. Works on Windows, Mac, Linux, and other phones."
        ),
        PageData(
            "Secure & Private",
            "Protect your proxy with an access code. No logs, no tracking — your data stays yours."
        )
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.viewPager.adapter = OnboardingPagerAdapter(pages)

        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updateDots(position)
                if (position == pages.size - 1) {
                    binding.btnAction.text = "Get Started"
                    binding.btnSkip.visibility = View.GONE
                } else {
                    binding.btnAction.text = "Next"
                    binding.btnSkip.visibility = View.VISIBLE
                }
            }
        })

        binding.btnAction.setOnClickListener {
            val current = binding.viewPager.currentItem
            if (current < pages.size - 1) {
                binding.viewPager.currentItem = current + 1
            } else {
                navigateToMain()
            }
        }

        binding.btnSkip.setOnClickListener { navigateToMain() }

        updateDots(0)
    }

    private fun navigateToMain() {
        // Record first launch so trial starts now
        getSharedPreferences("surge_tunnel_prefs", MODE_PRIVATE).edit()
            .putLong("first_launch_time", System.currentTimeMillis())
            .apply()
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun updateDots(index: Int) {
        val dots = listOf(binding.dot0, binding.dot1, binding.dot2)
        dots.forEachIndexed { i, view ->
            view.setBackgroundResource(
                if (i == index) R.drawable.bg_toggle_running else R.drawable.bg_card
            )
        }
    }

    data class PageData(val title: String, val description: String)

    class OnboardingPagerAdapter(private val pages: List<PageData>) :
        RecyclerView.Adapter<OnboardingPagerAdapter.PageViewHolder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.onboarding_page, parent, false)
            return PageViewHolder(view)
        }

        override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
            holder.bind(pages[position])
        }

        override fun getItemCount() = pages.size

        class PageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            fun bind(page: PageData) {
                itemView.findViewById<TextView>(R.id.tvPageTitle).text = page.title
                itemView.findViewById<TextView>(R.id.tvPageDesc).text = page.description
            }
        }
    }
}