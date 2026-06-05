package com.ohgahbriel.wifishare

import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class Socks5ProxyHandler(private val port: Int) {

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
            val input = client.getInputStream()
            val output = client.getOutputStream()

            // --- Auth negotiation ---
            val ver = input.read()
            if (ver != 0x05) return
            val nMethods = input.read()
            val methods = ByteArray(nMethods)
            input.read(methods)
            // Accept no-auth (0x00)
            output.write(byteArrayOf(0x05, 0x00))
            output.flush()

            // --- Request ---
            val reqVer = input.read()
            if (reqVer != 0x05) return
            val cmd = input.read()
            input.read() // reserved
            val atyp = input.read()

            val targetHost: String
            val targetPort: Int

            when (atyp) {
                0x01 -> { // IPv4
                    val addr = ByteArray(4)
                    input.read(addr)
                    targetHost = Inet4Address.getByAddress(addr).hostAddress ?: return
                }
                0x04 -> { // IPv6
                    val addr = ByteArray(16)
                    input.read(addr)
                    targetHost = Inet6Address.getByAddress(addr).hostAddress ?: return
                }
                0x03 -> { // Domain
                    val len = input.read()
                    val domain = ByteArray(len)
                    input.read(domain)
                    targetHost = String(domain)
                }
                else -> {
                    sendReply(output, 0x08, null, 0) // address type not supported
                    return
                }
            }

            val portHigh = input.read()
            val portLow = input.read()
            targetPort = (portHigh shl 8) or portLow

            if (cmd != 0x01) { // only CONNECT supported
                sendReply(output, 0x07, null, 0)
                return
            }

            try {
                val target = Socket(targetHost, targetPort)
                target.soTimeout = 30_000
                val boundAddr = target.localAddress
                sendReply(output, 0x00, boundAddr, target.localPort)

                pipe(client.getInputStream(), client.getOutputStream(),
                    target.getInputStream(), target.getOutputStream())

                runCatching { target.close() }
            } catch (_: Exception) {
                sendReply(output, 0x05, null, 0)
            }
        } catch (_: Exception) {
        } finally {
            ProxyService.activeConnections.decrementAndGet()
            runCatching { client.close() }
        }
    }

    private fun sendReply(out: OutputStream, rep: Int, addr: InetAddress?, port: Int) {
        val reply = mutableListOf<Byte>()
        reply.add(0x05) // VER
        reply.add(rep.toByte()) // REP
        reply.add(0x00) // RSV

        when (addr) {
            is Inet6Address -> {
                reply.add(0x04)
                reply.addAll(addr.address.toList())
            }
            is Inet4Address -> {
                reply.add(0x01)
                reply.addAll(addr.address.toList())
            }
            else -> {
                reply.add(0x01)
                repeat(4) { reply.add(0x00) }
            }
        }

        reply.add(((port shr 8) and 0xFF).toByte())
        reply.add((port and 0xFF).toByte())
        out.write(reply.toByteArray())
        out.flush()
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
