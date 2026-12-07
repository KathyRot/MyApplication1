package com.ecosuma.app.mobile.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MobilePasswordRecoveryTimerTest {
    @Test
    fun cooldownIsPerEmailAndCountsFromCompletionWithCeilingRounding() {
        var now = 100L
        val timer = MobilePasswordRecoveryTimer { now }
        assertTrue(timer.tryStartSend(" Test@example.invalid "))
        now += 90_000
        assertFalse(timer.tryStartSend("test@example.invalid"))
        assertTrue(timer.tryStartSend("other@example.invalid"))
        timer.finishSend("other@example.invalid", needsCooldown = false)
        assertEquals(0, timer.resendSeconds("other@example.invalid"))
        timer.finishSend("test@example.invalid", needsCooldown = true)
        assertEquals(60, timer.resendSeconds("TEST@example.invalid"))
        now += 59_999
        assertEquals(1, timer.resendSeconds("test@example.invalid"))
        assertFalse(timer.tryStartSend("test@example.invalid"))
        now++
        assertEquals(0, timer.resendSeconds("test@example.invalid"))
        assertTrue(timer.tryStartSend("test@example.invalid"))
    }

    @Test
    fun validityUsesElapsedTimeAndClampsAfterLongSuspension() {
        var now = 5_000L
        val timer = MobilePasswordRecoveryTimer { now }
        val deadline = timer.validityDeadline()
        assertEquals(600, timer.secondsUntil(deadline))
        now += 599_999
        assertEquals(1, timer.secondsUntil(deadline))
        now++
        assertEquals(0, timer.secondsUntil(deadline))
        now += 3_600_000
        assertEquals(0, timer.secondsUntil(deadline))
        assertNull(timer.secondsUntil(null))
    }
}
