package com.ohgahbriel.wifishare

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class HttpProxyHandler(private val port: Int) {

    private var serverSocket: ServerSocket? = null
    private val executor: ExecutorService = Executors.newCachedThreadPool()

    fun start() {
        serverSocket = ServerSocket(port)
        executor.execute(::acceptLoop)
    }

    private fun acceptLoop() {
        while (serverSocket?.isClosed == false) {
            try {
                val client = serverSocket!!.accept()
                client.soTimeout = 30_000
                executor.execute { handleClient(client) }
            } catch (e: Exception) {
                if (serverSocket?.isClosed == false) e.printStackTrace()
            }
        }
    }

    private fun handleClient(client: Socket) {
        ProxyService.activeConnections.incrementAndGet()
        try {
            val clientIn = client.getInputStream()
            val clientOut = client.getOutputStream()
            val reader = BufferedReader(InputStreamReader(clientIn))

            val requestLine = reader.readLine() ?: return
            val headers = mutableMapOf<String, String>()
            var line = reader.readLine()
            while (line != null && line.isNotEmpty()) {
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val key = line.substring(0, idx).trim().lowercase()
                    val value = line.substring(idx + 1).trim()
                    headers[key] = value
                }
                line = reader.readLine()
            }

            // Spoof desktop User-Agents to look like mobile Android Chrome
            // so carriers doing DPI on HTTP traffic don't detect tethering
            val userAgent = headers["user-agent"]
            if (userAgent != null && isDesktopUserAgent(userAgent)) {
                headers["user-agent"] = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.6422.165 Mobile Safari/537.36"
            }

            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val target = parts[1]
            val version = if (parts.size >= 3) parts[2] else "HTTP/1.1"

            if (method == "CONNECT") {
                handleConnect(client, clientOut, target)
            } else {
                handleHttp(clientOut, method, target, version, headers)
            }
        } catch (_: Exception) {
        } finally {
            ProxyService.activeConnections.decrementAndGet()
            runCatching { client.close() }
        }
    }

    private fun handleConnect(client: Socket, clientOut: OutputStream, hostPort: String) {
        val colonIdx = hostPort.lastIndexOf(':')
        val host = if (colonIdx > 0) hostPort.substring(0, colonIdx) else hostPort
        val port = if (colonIdx > 0) hostPort.substring(colonIdx + 1).toIntOrNull() ?: 443 else 443

        try {
            val target = Socket(host, port)
            target.soTimeout = 30_000
            clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
            clientOut.flush()
            pipe(client.getInputStream(), client.getOutputStream(),
                target.getInputStream(), target.getOutputStream())
            runCatching { target.close() }
        } catch (_: Exception) {
            runCatching { clientOut.write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray()) }
        }
    }

    private fun handleHttp(
        clientOut: OutputStream,
        method: String,
        urlStr: String,
        version: String,
        headers: Map<String, String>
    ) {
        try {
            val url = URL(urlStr)
            val host = url.host
            val port = if (url.port == -1) 80 else url.port
            val path = if (url.file.isNullOrEmpty()) "/" else url.file

            val target = Socket(host, port)
            target.soTimeout = 30_000
            val targetOut = target.getOutputStream()
            val targetIn = target.getInputStream()

            val sb = StringBuilder()
            sb.append("$method $path $version\r\n")
            headers.forEach { (k, v) ->
                if (k != "proxy-connection" && k != "proxy-authorization") {
                    sb.append("$k: $v\r\n")
                }
            }
            if (!headers.containsKey("host")) sb.append("Host: $host\r\n")
            sb.append("Connection: close\r\n\r\n")

            val reqBytes = sb.toString().toByteArray()
            targetOut.write(reqBytes)
            targetOut.flush()
            ProxyService.bytesOut.addAndGet(reqBytes.size.toLong())

            val buf = ByteArray(8192)
            var n: Int
            while (targetIn.read(buf).also { n = it } != -1) {
                clientOut.write(buf, 0, n)
                ProxyService.bytesIn.addAndGet(n.toLong())
            }
            clientOut.flush()
            runCatching { target.close() }
        } catch (_: Exception) {
            runCatching {
                clientOut.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray())
            }
        }
    }

    private fun pipe(
        aIn: InputStream, aOut: OutputStream,
        bIn: InputStream, bOut: OutputStream
    ) {
        val t1 = Thread {
            try {
                val buf = ByteArray(8192)
                var n: Int
                while (aIn.read(buf).also { n = it } != -1) {
                    bOut.write(buf, 0, n)
                    bOut.flush()
                    ProxyService.bytesOut.addAndGet(n.toLong())
                }
            } catch (_: Exception) {}
        }
        val t2 = Thread {
            try {
                val buf = ByteArray(8192)
                var n: Int
                while (bIn.read(buf).also { n = it } != -1) {
                    aOut.write(buf, 0, n)
                    aOut.flush()
                    ProxyService.bytesIn.addAndGet(n.toLong())
                }
            } catch (_: Exception) {}
        }
        t1.isDaemon = true
        t2.isDaemon = true
        t1.start()
        t2.start()
        t1.join()
        t2.join()
    }

    private fun isDesktopUserAgent(ua: String): Boolean {
        val lower = ua.lowercase()
        val desktopPatterns = listOf("windows nt", "macintosh", "mac os x", "linux x86_64", "linux i686", "cros", "x11; linux")
        val mobilePatterns = listOf("android", "iphone", "ipad", "mobile", "ipod", "blackberry", "opera mini", "iemobile")
        if (mobilePatterns.any { lower.contains(it) }) return false
        return desktopPatterns.any { lower.contains(it) }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        executor.shutdownNow()
    }
}
