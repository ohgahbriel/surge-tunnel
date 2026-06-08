# Billing
-keep class com.android.billingclient.** { *; }
-dontwarn com.android.billingclient.**

# ZXing / QR
-keep class com.journeyapps.** { *; }
-keep class com.google.zxing.** { *; }

# Keep proxy service
-keep class com.ohgahbriel.wifishare.ProxyService { *; }
-keep class com.ohgahbriel.wifishare.HttpProxyHandler { *; }
-keep class com.ohgahbriel.wifishare.Socks5ProxyHandler { *; }

# Kotlin coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
