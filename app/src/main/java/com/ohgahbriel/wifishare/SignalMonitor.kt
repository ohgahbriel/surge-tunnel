package com.ohgahbriel.wifishare

import android.content.Context
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager

/**
 * Watches the phone's CELLULAR signal strength and exposes a coarse level (0–4 bars) and,
 * where the platform provides it, the power in dBm.
 *
 * Read-only and needs **no dangerous permission**: the signal-strengths callback and
 * [SignalStrength.getLevel]/[android.telephony.CellSignalStrength.getDbm] on the delivered
 * object don't require READ_PHONE_STATE or location. We deliberately avoid the
 * network-generation *name* (LTE/5G) because that would need READ_PHONE_STATE and a Play
 * sensitive-permission declaration — bars + dBm are enough to tell the user how good their
 * reception is and whether to reposition the phone.
 */
class SignalMonitor(
    context: Context,
    private val onChanged: () -> Unit = {}
) {

    private val appContext = context.applicationContext
    private val tm = appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

    /** 0 (none) … 4 (full). -1 until the radio reports in. */
    @Volatile var level: Int = -1
        private set

    /** Best-effort signal power in dBm, or null when the platform doesn't expose it. */
    @Volatile var dbm: Int? = null
        private set

    /** True once we have a reading and it is weak (≤ 1 bar). */
    val isWeak: Boolean get() = level in 0..1
    val hasReading: Boolean get() = level >= 0

    // API 31+ path — held as Any? so this class still loads cleanly on API 24–30 devices
    // where TelephonyCallback doesn't exist. Cast back inside the version guard.
    private var telephonyCallback: Any? = null
    // API 24–30 path
    @Suppress("DEPRECATION")
    private var phoneStateListener: PhoneStateListener? = null

    fun start() {
        val tm = tm ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
                override fun onSignalStrengthsChanged(signalStrength: SignalStrength) =
                    update(signalStrength)
            }
            telephonyCallback = cb
            runCatching { tm.registerTelephonyCallback(appContext.mainExecutor, cb) }
        } else {
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onSignalStrengthsChanged(signalStrength: SignalStrength?) {
                    signalStrength?.let { update(it) }
                }
            }
            phoneStateListener = listener
            @Suppress("DEPRECATION")
            runCatching { tm.listen(listener, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS) }
        }
    }

    fun stop() {
        val tm = tm ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (telephonyCallback as? TelephonyCallback)?.let {
                runCatching { tm.unregisterTelephonyCallback(it) }
            }
            telephonyCallback = null
        } else {
            @Suppress("DEPRECATION")
            phoneStateListener?.let { runCatching { tm.listen(it, PhoneStateListener.LISTEN_NONE) } }
            phoneStateListener = null
        }
    }

    private fun update(s: SignalStrength) {
        val newLevel = runCatching { s.level }.getOrDefault(-1)
        val newDbm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { s.cellSignalStrengths.firstOrNull()?.dbm }
                .getOrNull()
                ?.takeIf { it != Int.MAX_VALUE && it != Int.MIN_VALUE }
        } else null
        val changed = newLevel != level || newDbm != dbm
        level = newLevel
        dbm = newDbm
        if (changed) onChanged()
    }

    /** A 4-slot bars glyph filled to [level], e.g. "▂▄▆·". */
    fun barsGlyph(): String {
        val filled = level.coerceIn(0, 4)
        val heights = charArrayOf('▂', '▄', '▆', '█')
        return buildString { for (i in 0 until 4) append(if (i < filled) heights[i] else '·') }
    }

    /** Compact one-liner for the notification, e.g. "▂▄▆· (3/4, -95 dBm)". */
    fun shortLabel(): String = when {
        level < 0 -> "Signal —"
        dbm != null -> "${barsGlyph()} ($level/4, $dbm dBm)"
        else -> "${barsGlyph()} ($level/4)"
    }
}
