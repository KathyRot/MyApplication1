package com.ecosuma.app.mobile.ui

import android.os.SystemClock
import java.util.Locale

/** Shared by the recovery flows created during the lifetime of the app container. */
internal class MobilePasswordRecoveryTimer(
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime
) {
    // A null deadline indicates a request in flight. All access is on the main thread.
    private val resendDeadlines = mutableMapOf<String, Long?>()

    fun tryStartSend(email: String): Boolean {
        val now = elapsedRealtime()
        resendDeadlines.values.removeAll { it != null && it <= now }
        val key = emailKey(email)
        if (resendDeadlines.containsKey(key)) return false
        resendDeadlines[key] = null
        return true
    }

    fun finishSend(email: String, needsCooldown: Boolean) {
        val key = emailKey(email)
        if (needsCooldown) {
            resendDeadlines[key] = elapsedRealtime() + RESEND_MILLIS
        } else {
            resendDeadlines.remove(key)
        }
    }

    fun resendSeconds(email: String): Int {
        val key = emailKey(email)
        if (!resendDeadlines.containsKey(key)) return 0
        return secondsUntil(resendDeadlines[key]) ?: (RESEND_MILLIS / 1000).toInt()
    }

    fun validityDeadline(): Long = elapsedRealtime() + VALIDITY_MILLIS

    fun secondsUntil(deadline: Long?): Int? = deadline?.let {
        ((it - elapsedRealtime()).coerceAtLeast(0) + 999).div(1000).toInt()
    }

    private fun emailKey(email: String) = email.trim().lowercase(Locale.ROOT)

    private companion object {
        const val RESEND_MILLIS = 60_000L
        const val VALIDITY_MILLIS = 600_000L
    }
}
