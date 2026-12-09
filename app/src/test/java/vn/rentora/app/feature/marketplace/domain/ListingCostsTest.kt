package vn.rentora.app.feature.marketplace.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListingCostsTest {
    @Test
    fun estimatesMonthlyCostsWithoutAddingDeposit() {
        val costs = ListingCosts(4_200_000, 4_200_000, 150_000, 3_800, 100_000)

        val estimate = costs.estimate(electricityUnits = 100, occupants = 2)

        assertEquals(380_000.toBigInteger(), estimate.electricity)
        assertEquals(200_000.toBigInteger(), estimate.water)
        assertEquals(4_930_000.toBigInteger(), estimate.monthly)
        assertEquals(estimate, costs.copy(deposit = null).estimate(electricityUnits = 100, occupants = 2))
    }

    @Test
    fun incompleteDraftKeepsUnknownAmountsDistinctFromExplicitZero() {
        val incomplete = ListingCosts(4_200_000, null, null, 0, null)

        val estimate = incomplete.estimate(electricityUnits = 100, occupants = 1)

        assertEquals(0.toBigInteger(), estimate.electricity)
        assertNull(estimate.water)
        assertNull(estimate.monthly)
        assertEquals(4_200_000.toBigInteger(), incomplete.copy(fixedServiceFee = 0, waterPerPerson = 0).estimate(100, 1).monthly)
    }

    @Test
    fun draftCalculationDoesNotWrapAtLongLimit() {
        val costs = ListingCosts(1, 0, 0, Long.MAX_VALUE, 0)
        val estimate = costs.estimate(electricityUnits = 2, occupants = 1)

        assertEquals("18446744073709551614", estimate.electricity.toString())
        assertEquals("18446744073709551615", estimate.monthly.toString())
    }
}
