package com.ohgahbriel.wifishare

/**
 * JNI bridge to the bundled tun2socks engine (hev-socks5-tunnel), which forwards
 * every IP packet from the VPN's TUN interface to a SOCKS5 proxy.
 *
 * The native library is built from source by the NDK (see app/src/main/jni). If it
 * isn't present in a given build, [available] is false and callers fall back to the
 * Wi-Fi-proxy method instead of crashing.
 */
object TProxyService {

    /** True when the native engine loaded successfully. */
    @Volatile
    var available = false
        private set

    init {
        available = runCatching { System.loadLibrary("tproxy") }.isSuccess
    }

    /**
     * Run the tunnel. BLOCKS until [nativeStop] is called or an error occurs, so it
     * must be invoked on a background thread. [config] is the engine's YAML config;
     * [fd] is the VpnService TUN file descriptor. Returns 0 on clean shutdown.
     */
    external fun nativeRun(config: String, fd: Int): Int

    /** Signal the running tunnel to stop; unblocks [nativeRun]. */
    external fun nativeStop()
}
