package com.ohgahbriel.wifishare

import android.util.Base64
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Minimal forwarding HTTP/HTTPS proxy. Handles plain HTTP requests (forwarding the
 * request body, which the previous version dropped) and HTTPS via CONNECT tunnels.
 * All upstream connections go through [binder] so they ride the mobile data plan.
 */
class HttpProxyHandler(
    private val port: Int,
    private val binder: NetworkBinder,
    private val auth: ProxyAuth
) {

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
            // Read the head over the raw stream so the request body is left untouched in
            // the buffer (BufferedReader would swallow it).
            val clientIn = BufferedInputStream(client.getInputStream())
            val clientOut = client.getOutputStream()

            val requestLine = readLine(clientIn) ?: return
            val headerLines = ArrayList<String>()
            while (true) {
                val line = readLine(clientIn) ?: break
                if (line.isEmpty()) break
                headerLines.add(line)
            }
            val headers = headerLines.associate {
                val idx = it.indexOf(':')
                if (idx > 0) it.substring(0, idx).trim().lowercase() to it.substring(idx + 1).trim()
                else it.lowercase() to ""
            }

            if (!isAuthorized(headers)) {
                clientOut.write(
                    ("HTTP/1.1 407 Proxy Authentication Required\r\n" +
                        "Proxy-Authenticate: Basic realm=\"Surge Tunnel\"\r\n" +
                        "Content-Length: 0\r\nConnection: close\r\n\r\n").toByteArray()
                )
                clientOut.flush()
                return
            }

            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val target = parts[1]
            val version = if (parts.size >= 3) parts[2] else "HTTP/1.1"

            if (method == "CONNECT") {
                handleConnect(clientIn, clientOut, target)
            } else {
                handleHttp(clientIn, clientOut, method, target, version, headerLines, headers)
            }
        } catch (_: Exception) {
        } finally {
            ProxyService.activeConnections.decrementAndGet()
            runCatching { client.close() }
        }
    }

    private fun isAuthorized(headers: Map<String, String>): Boolean {
        if (!auth.enabled) return true
        val header = headers["proxy-authorization"] ?: return false
        val token = header.substringAfter("Basic ", "").trim()
        if (token.isEmpty()) return false
        val decoded = runCatching { String(Base64.decode(token, Base64.DEFAULT)) }.getOrNull() ?: return false
        return decoded == "${auth.username}:${auth.password}"
    }

    private fun handleConnect(clientIn: InputStream, clientOut: OutputStream, hostPort: String) {
        val colonIdx = hostPort.lastIndexOf(':')
        val host = if (colonIdx > 0) hostPort.substring(0, colonIdx) else hostPort
        val port = if (colonIdx > 0) hostPort.substring(colonIdx + 1).toIntOrNull() ?: 443 else 443

        try {
            val target = binder.openUpstream(host, port)
            clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
            clientOut.flush()
            // Pipe from clientIn (the buffered stream) so any bytes already read ahead are kept.
            pipe(clientIn, clientOut, target.getInputStream(), target.getOutputStream())
            runCatching { target.close() }
        } catch (_: Exception) {
            runCatching { clientOut.write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray()) }
        }
    }

    private fun handleHttp(
        clientIn: InputStream,
        clientOut: OutputStream,
        method: String,
        urlStr: String,
        version: String,
        headerLines: List<String>,
        headers: Map<String, String>
    ) {
        try {
            val url = URL(urlStr)
            val host = url.host
            val port = if (url.port == -1) 80 else url.port
            val path = if (url.file.isNullOrEmpty()) "/" else url.file

            val target = binder.openUpstream(host, port)
            val targetOut = target.getOutputStream()
            val targetIn = target.getInputStream()

            val sb = StringBuilder()
            sb.append("$method $path $version\r\n")
            var hasHost = false
            for (line in headerLines) {
                val key = line.substringBefore(':', "").trim().lowercase()
                // Strip hop-by-hop proxy headers; the upstream sees a normal request.
                if (key == "proxy-connection" || key == "proxy-authorization") continue
                if (key == "connection") continue
                if (key == "host") hasHost = true
                sb.append(line).append("\r\n")
            }
            if (!hasHost) sb.append("Host: $host\r\n")
            sb.append("Connection: close\r\n\r\n")

            val reqBytes = sb.toString().toByteArray()
            targetOut.write(reqBytes)
            // Forward the request body (POST/PUT) — bounded by Content-Length when present.
            val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
            if (contentLength > 0) copyExactly(clientIn, targetOut, contentLength)
            targetOut.flush()
            ProxyService.bytesOut.addAndGet(reqBytes.size.toLong() + contentLength)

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

    /** Copy exactly [count] bytes from [input] to [output]. */
    private fun copyExactly(input: InputStream, output: OutputStream, count: Long) {
        val buf = ByteArray(8192)
        var remaining = count
        while (remaining > 0) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = input.read(buf, 0, toRead)
            if (n == -1) break
            output.write(buf, 0, n)
            remaining -= n
        }
    }

    /** Read a single CRLF-terminated header line as ASCII, leaving the body in the stream. */
    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (sb.isNotEmpty() && sb.last() == '\r') sb.deleteCharAt(sb.length - 1)
                return sb.toString()
            }
            sb.append(b.toChar())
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

    fun stop() {
        runCatching { serverSocket?.close() }
        executor.shutdownNow()
    }
}
