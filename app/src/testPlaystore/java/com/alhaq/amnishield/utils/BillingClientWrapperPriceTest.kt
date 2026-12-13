package com.alhaq.amnishield.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class BillingClientWrapperPriceTest {

    @Test
    fun `selectBestRecurringPrice skips free-only offer and picks paid base plan price`() {
        val offers = listOf(
            "free-trial-offer" to listOf(0L to "Free"),
            null to listOf(4_490_000L to "£4.49")
        )
        assertEquals("£4.49", BillingClientWrapper.selectBestRecurringPrice(offers))
    }

    @Test
    fun `selectBestRecurringPrice returns recurring phase after introductory free trial phase`() {
        val offers = listOf(
            "intro-trial" to listOf(0L to "Free", 4_990_000L to "$4.99")
        )
        assertEquals("$4.99", BillingClientWrapper.selectBestRecurringPrice(offers))
    }

    @Test
    fun `selectBestRecurringPrice returns empty string when only zero-micros free phases exist`() {
        val offers = listOf(
            "promo" to listOf(0L to "Free")
        )
        assertEquals("", BillingClientWrapper.selectBestRecurringPrice(offers))
    }
}
