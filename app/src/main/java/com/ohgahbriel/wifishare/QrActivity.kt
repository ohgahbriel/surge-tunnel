package com.ohgahbriel.wifishare

import android.graphics.Bitmap
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.ohgahbriel.wifishare.databinding.ActivityQrBinding

class QrActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_IP = "extra_ip"
        const val EXTRA_HTTP_PORT = "extra_http_port"
        const val EXTRA_SOCKS5_PORT = "extra_socks5_port"
        const val EXTRA_USER = "extra_user"
        const val EXTRA_PASS = "extra_pass"
    }

    private lateinit var binding: ActivityQrBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityQrBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val ip = intent.getStringExtra(EXTRA_IP) ?: "?"
        val httpPort = intent.getIntExtra(EXTRA_HTTP_PORT, ProxyService.HTTP_PORT)
        val socks5Port = intent.getIntExtra(EXTRA_SOCKS5_PORT, ProxyService.SOCKS5_PORT)
        val user = intent.getStringExtra(EXTRA_USER)
        val pass = intent.getStringExtra(EXTRA_PASS)
        val hasAuth = !user.isNullOrEmpty() && !pass.isNullOrEmpty()

        val authLine = if (hasAuth) "\nAccess code: $user / $pass" else ""
        val configText =
            "HTTP Proxy: $ip:$httpPort\nSOCKS5 Proxy: $ip:$socks5Port$authLine" +
            "\n\nOn another phone: Wi-Fi settings → this network →\nProxy: Manual → Host $ip, Port $httpPort"
        val qrContent =
            if (hasAuth) "PROXY:HTTP:$ip:$httpPort;SOCKS5:$ip:$socks5Port;USER:$user;PASS:$pass"
            else "PROXY:HTTP:$ip:$httpPort;SOCKS5:$ip:$socks5Port"

        binding.tvProxyInfo.text = configText
        binding.ivQrCode.setImageBitmap(generateQrBitmap(qrContent, 600))

        binding.btnClose.setOnClickListener { finish() }
    }

    private fun generateQrBitmap(content: String, size: Int): Bitmap {
        val hints = mapOf(EncodeHintType.MARGIN to 1)
        val bits = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
        for (x in 0 until size) {
            for (y in 0 until size) {
                bmp.setPixel(x, y, if (bits[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
            }
        }
        return bmp
    }
}
