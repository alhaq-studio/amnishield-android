package com.alhaq.amnishield.services

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityWatchdogWorkerTest {

    @Test
    fun shouldNotifyServiceDown_returnsFalse_whenOnboardingIncomplete() {
        assertFalse(
            AccessibilityWatchdogWorker.shouldNotifyServiceDown(
                isOnboardingComplete = false,
                isAccessibilityEnabled = false,
                lastNotifiedMs = 0L,
                nowMs = 1_000_000L
            )
        )
    }

    @Test
    fun shouldNotifyServiceDown_returnsFalse_whenAccessibilityEnabled() {
        assertFalse(
            AccessibilityWatchdogWorker.shouldNotifyServiceDown(
                isOnboardingComplete = true,
                isAccessibilityEnabled = true,
                lastNotifiedMs = 0L,
                nowMs = 1_000_000L
            )
        )
    }

    @Test
    fun shouldNotifyServiceDown_respectsCooldown_whenRecentlyNotified() {
        val cooldown = AccessibilityWatchdogWorker.DEFAULT_COOLDOWN_MS
        val lastNotified = 1_000_000L

        assertFalse(
            AccessibilityWatchdogWorker.shouldNotifyServiceDown(
                isOnboardingComplete = true,
                isAccessibilityEnabled = false,
                lastNotifiedMs = lastNotified,
                nowMs = lastNotified + cooldown - 1L
            )
        )

        assertTrue(
            AccessibilityWatchdogWorker.shouldNotifyServiceDown(
                isOnboardingComplete = true,
                isAccessibilityEnabled = false,
                lastNotifiedMs = lastNotified,
                nowMs = lastNotified + cooldown
            )
        )
    }

    @Test
    fun shouldNotifyServiceDown_returnsTrue_whenNeverNotifiedAndServiceDown() {
        assertTrue(
            AccessibilityWatchdogWorker.shouldNotifyServiceDown(
                isOnboardingComplete = true,
                isAccessibilityEnabled = false,
                lastNotifiedMs = 0L,
                nowMs = 1_000_000L
            )
        )
    }
}
