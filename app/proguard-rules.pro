# ZXing / QR
-keep class com.journeyapps.** { *; }
-keep class com.google.zxing.** { *; }

# Keep proxy service
-keep class com.ohgahbriel.wifishare.ProxyService { *; }
-keep class com.ohgahbriel.wifishare.HttpProxyHandler { *; }
-keep class com.ohgahbriel.wifishare.Socks5ProxyHandler { *; }

# JNI bridge to the native tun2socks engine — names must survive minification so the
# Java_com_ohgahbriel_wifishare_TProxyService_* symbols resolve at runtime.
-keep class com.ohgahbriel.wifishare.TProxyService { *; }

# Kotlin coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
