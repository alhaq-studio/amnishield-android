package com.alhaq.amnishield.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class BillingClientWrapperTest {

    @Test
    fun selectBestRecurringPrice_skipsFreeTrialPhase_andReturnsPaidRecurringPrice() {
        val offers = listOf(
            "free-trial-offer" to listOf(
                0L to "Free",
                3_990_000L to "£3.99"
            )
        )
        assertEquals("£3.99", BillingClientWrapper.selectBestRecurringPrice(offers))
    }

    @Test
    fun selectBestRecurringPrice_prefersBasePlanOffer_whenPresent() {
        val offers = listOf(
            "promo-offer" to listOf(
                0L to "Free",
                1_990_000L to "£1.99",
                3_990_000L to "£3.99"
            ),
            null to listOf(
                3_990_000L to "£3.99"
            )
        )
        assertEquals("£3.99", BillingClientWrapper.selectBestRecurringPrice(offers))
    }

    @Test
    fun selectBestRecurringPrice_returnsEmpty_whenOnlyZeroPricePhasesExist() {
        val offers = listOf(
            "free-only" to listOf(0L to "Free")
        )
        assertEquals("", BillingClientWrapper.selectBestRecurringPrice(offers))
    }
}
