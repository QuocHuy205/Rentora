package vn.rentora.app.feature.marketplace.domain

import java.math.BigInteger

internal data class ListingCosts(
    val rent: Long?,
    val deposit: Long?,
    val fixedServiceFee: Long?,
    val electricityPerKwh: Long?,
    val waterPerPerson: Long?,
) {
    fun estimate(electricityUnits: Int, occupants: Int): ListingCostEstimate {
        val electricity = electricityPerKwh?.toBigInteger()?.times(electricityUnits.toBigInteger())
        val water = waterPerPerson?.toBigInteger()?.times(occupants.toBigInteger())
        val monthly = if (rent != null && fixedServiceFee != null && electricity != null && water != null) {
            rent.toBigInteger() + fixedServiceFee.toBigInteger() + electricity + water
        } else {
            null
        }
        return ListingCostEstimate(electricity, water, monthly)
    }
}

internal data class ListingCostEstimate(
    val electricity: BigInteger?,
    val water: BigInteger?,
    val monthly: BigInteger?,
)
