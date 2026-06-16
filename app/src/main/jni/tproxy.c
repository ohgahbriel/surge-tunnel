/*
 * JNI bridge between TProxyService.kt and the bundled tun2socks engine
 * (hev-socks5-tunnel). Builds into libtproxy.so via ndk-build.
 */
#include <jni.h>
#include <string.h>

#include "hev-socks5-tunnel.h"

/* TProxyService is a Kotlin `object`, so these are instance methods (jobject thiz). */

JNIEXPORT jint JNICALL
Java_com_ohgahbriel_wifishare_TProxyService_nativeRun(JNIEnv *env, jobject thiz,
                                                      jstring config, jint fd)
{
    const char *cfg = (*env)->GetStringUTFChars(env, config, NULL);
    int ret = -1;
    if (cfg) {
        /* Blocks until hev_socks5_tunnel_quit() is called. */
        ret = hev_socks5_tunnel_main_from_str((const unsigned char *)cfg,
                                              (unsigned int)strlen(cfg), fd);
        (*env)->ReleaseStringUTFChars(env, config, cfg);
    }
    return ret;
}

JNIEXPORT void JNICALL
Java_com_ohgahbriel_wifishare_TProxyService_nativeStop(JNIEnv *env, jobject thiz)
{
    hev_socks5_tunnel_quit();
}
