package com.ohgahbriel.wifishare

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * SOCKS5 proxy (CONNECT command). Supports optional username/password auth (RFC 1929).
 * Upstream connections go through [binder] so they ride the mobile data plan.
 */
class Socks5ProxyHandler(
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
            val input = client.getInputStream()
            val output = client.getOutputStream()

            // --- Method negotiation ---
            if (input.read() != 0x05) return
            val nMethods = input.read()
            if (nMethods <= 0) return
            val methods = ByteArray(nMethods)
            readFully(input, methods)

            if (!negotiateAuth(input, output, methods)) return

            // --- Request ---
            if (input.read() != 0x05) return
            val cmd = input.read()
            input.read() // reserved
            val atyp = input.read()

            val targetHost: String
            when (atyp) {
                0x01 -> { // IPv4
                    val addr = ByteArray(4); readFully(input, addr)
                    targetHost = Inet4Address.getByAddress(addr).hostAddress ?: return
                }
                0x04 -> { // IPv6
                    val addr = ByteArray(16); readFully(input, addr)
                    targetHost = Inet6Address.getByAddress(addr).hostAddress ?: return
                }
                0x03 -> { // Domain
                    val len = input.read()
                    if (len <= 0) return
                    val domain = ByteArray(len); readFully(input, domain)
                    targetHost = String(domain)
                }
                else -> {
                    sendReply(output, 0x08, null, 0) // address type not supported
                    return
                }
            }

            val portBytes = ByteArray(2); readFully(input, portBytes)
            val targetPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)

            if (cmd != 0x01) { // only CONNECT supported
                sendReply(output, 0x07, null, 0)
                return
            }

            try {
                val target = binder.openUpstream(targetHost, targetPort)
                sendReply(output, 0x00, target.localAddress, target.localPort)
                pipe(input, output, target.getInputStream(), target.getOutputStream())
                runCatching { target.close() }
            } catch (_: Exception) {
                sendReply(output, 0x05, null, 0) // connection refused / host unreachable
            }
        } catch (_: Exception) {
        } finally {
            ProxyService.activeConnections.decrementAndGet()
            runCatching { client.close() }
        }
    }

    /**
     * Pick an auth method. With auth enabled we require username/password (0x02);
     * otherwise we accept no-auth (0x00). Returns false if negotiation failed.
     */
    private fun negotiateAuth(input: InputStream, output: OutputStream, methods: ByteArray): Boolean {
        val required = if (auth.enabled) 0x02 else 0x00
        if (methods.none { (it.toInt() and 0xFF) == required }) {
            output.write(byteArrayOf(0x05, 0xFF.toByte())) // no acceptable methods
            output.flush()
            return false
        }
        output.write(byteArrayOf(0x05, required.toByte()))
        output.flush()
        if (!auth.enabled) return true

        // RFC 1929 username/password sub-negotiation
        if (input.read() != 0x01) return false
        val ulen = input.read(); if (ulen < 0) return false
        val uname = ByteArray(ulen); readFully(input, uname)
        val plen = input.read(); if (plen < 0) return false
        val passwd = ByteArray(plen); readFully(input, passwd)

        val ok = String(uname) == auth.username && String(passwd) == auth.password
        output.write(byteArrayOf(0x01, if (ok) 0x00 else 0x01))
        output.flush()
        return ok
    }

    private fun sendReply(out: OutputStream, rep: Int, addr: InetAddress?, port: Int) {
        val reply = mutableListOf<Byte>()
        reply.add(0x05) // VER
        reply.add(rep.toByte()) // REP
        reply.add(0x00) // RSV

        when (addr) {
            is Inet6Address -> { reply.add(0x04); reply.addAll(addr.address.toList()) }
            is Inet4Address -> { reply.add(0x01); reply.addAll(addr.address.toList()) }
            else -> { reply.add(0x01); repeat(4) { reply.add(0x00) } }
        }

        reply.add(((port shr 8) and 0xFF).toByte())
        reply.add((port and 0xFF).toByte())
        out.write(reply.toByteArray())
        out.flush()
    }

    /** Read exactly [buf].size bytes or throw. */
    private fun readFully(input: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n == -1) throw EOFException()
            off += n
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
