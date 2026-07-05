package com.ohgahbriel.wifishare

import android.content.Context
import android.content.SharedPreferences
import java.security.SecureRandom

/** Credentials handed to the proxy handlers. */
data class ProxyAuth(val enabled: Boolean, val username: String, val password: String)

/**
 * Central place for the user-tweakable proxy settings, persisted in SharedPreferences.
 * Keeps Settings, MainActivity and ProxyService reading the exact same values.
 */
object ProxyConfig {

    private const val PREFS = "surge_tunnel_prefs"

    const val KEY_SHARE_MOBILE = "share_mobile_data"
    const val KEY_REQUIRE_AUTH = "require_auth"
    const val KEY_AUTO_START = "auto_start"
    private const val KEY_USER = "proxy_user"
    private const val KEY_PASS = "proxy_pass"
    private const val KEY_ONBOARDED = "onboarded"

    private const val DEFAULT_USER = "surge"

    fun prefs(c: Context): SharedPreferences =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Default ON — sharing the mobile data plan is the whole point of the app. */
    fun shareMobile(c: Context): Boolean = prefs(c).getBoolean(KEY_SHARE_MOBILE, true)

    fun requireAuth(c: Context): Boolean = prefs(c).getBoolean(KEY_REQUIRE_AUTH, false)

    fun autoStart(c: Context): Boolean = prefs(c).getBoolean(KEY_AUTO_START, false)

    /** True until the user has finished onboarding once. The app is free forever — this
     *  only decides whether to show the intro pages, never gates access. */
    fun isFirstLaunch(c: Context): Boolean = !prefs(c).getBoolean(KEY_ONBOARDED, false)

    fun markOnboarded(c: Context) =
        prefs(c).edit().putBoolean(KEY_ONBOARDED, true).apply()

    fun setShareMobile(c: Context, value: Boolean) =
        prefs(c).edit().putBoolean(KEY_SHARE_MOBILE, value).apply()

    fun setRequireAuth(c: Context, value: Boolean) =
        prefs(c).edit().putBoolean(KEY_REQUIRE_AUTH, value).apply()

    fun setAutoStart(c: Context, value: Boolean) =
        prefs(c).edit().putBoolean(KEY_AUTO_START, value).apply()

    fun username(c: Context): String {
        ensureToken(c)
        return prefs(c).getString(KEY_USER, DEFAULT_USER) ?: DEFAULT_USER
    }

    /** Short, easy-to-type 6-digit access code, generated once and reused. */
    fun password(c: Context): String {
        ensureToken(c)
        return prefs(c).getString(KEY_PASS, "") ?: ""
    }

    fun auth(c: Context): ProxyAuth =
        ProxyAuth(requireAuth(c), username(c), password(c))

    private fun ensureToken(c: Context) {
        val p = prefs(c)
        if (p.getString(KEY_PASS, null).isNullOrEmpty()) {
            val code = (100000 + SecureRandom().nextInt(900000)).toString()
            p.edit().putString(KEY_USER, DEFAULT_USER).putString(KEY_PASS, code).apply()
        }
    }
}
