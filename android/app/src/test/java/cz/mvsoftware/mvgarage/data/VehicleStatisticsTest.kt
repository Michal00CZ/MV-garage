package cz.mvsoftware.mvgarage.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class VehicleStatisticsTest {
    private fun at(day: Int): Long =
        LocalDate.of(2026,12,day).atStartOfDay(ZoneId.systemDefault())
            .toInstant().toEpochMilli()

    @Test
    fun fullTankCycleExcludesFirstFillingAndCountsPartialTopUp() {
        val id="vehicle"
        val fuel=listOf(
            FuelEntry(vehicleId=id,filledAt=at(1),odometerKm=10000,
                litersMilli=30000,totalPriceCents=150000,fullTank=true),
            FuelEntry(vehicleId=id,filledAt=at(5),odometerKm=10200,
                litersMilli=10000,totalPriceCents=50000,fullTank=false),
            FuelEntry(vehicleId=id,filledAt=at(10),odometerKm=10500,
                litersMilli=20000,totalPriceCents=100000,fullTank=true)
        )
        val stats=calculateVehicleStats(fuel,emptyList(),emptyList(),emptyList(),1,at(15))
        assertEquals(300000L,stats.fuelCents)
        assertEquals(1,stats.consumption.size)
        assertEquals(6.0,stats.consumption[0].unitsPer100Km,0.001)
        assertEquals(500L,stats.approximateDistanceKm)
    }

    @Test
    fun incomeIsNotDoubleCountedAsExpense() {
        val income=listOf(IncomeEntry(vehicleId="vehicle",occurredAt=at(10),
            odometerKm=null,category="Prodej",amountCents=8000,source="",
            note=""))
        val stats=calculateVehicleStats(emptyList(),emptyList(),emptyList(),income,1,at(15))
        assertEquals(8000L,stats.incomeCents)
        assertEquals(-8000L,stats.netCost)
        assertTrue(stats.consumption.isEmpty())
    }
}
