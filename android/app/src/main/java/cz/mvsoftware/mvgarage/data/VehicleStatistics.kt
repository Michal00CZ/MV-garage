package cz.mvsoftware.mvgarage.data

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

data class MonthCost(
    val month: YearMonth,
    val fuelCents: Long,
    val serviceCents: Long,
    val expenseCents: Long,
    val incomeCents: Long
) {
    val totalCost: Long get() = fuelCents+serviceCents+expenseCents
}

data class FuelConsumption(val energy: String, val unitsPer100Km: Double, val cycles: Int)

data class VehicleStats(
    val months: List<MonthCost>,
    val fuelCents: Long,
    val serviceCents: Long,
    val expenseCents: Long,
    val incomeCents: Long,
    val approximateDistanceKm: Long?,
    val consumption: List<FuelConsumption>
) {
    val totalCost: Long get() = fuelCents+serviceCents+expenseCents
    val netCost: Long get() = totalCost-incomeCents
    val approximateCostPerKmCents: Double? get() =
        approximateDistanceKm?.takeIf { it>0 }?.let { netCost.toDouble()/it }
}

fun calculateVehicleStats(
    fuel: List<FuelEntry>, services: List<ServiceWithActions>,
    expenses: List<ExpenseEntry>, income: List<IncomeEntry>,
    months: Int = 12, now: Long = System.currentTimeMillis()
): VehicleStats {
    val zone=ZoneId.systemDefault()
    val currentMonth=YearMonth.from(Instant.ofEpochMilli(now).atZone(zone))
    val earliest=if(months<=0) null else currentMonth.minusMonths((months-1).toLong())
    fun included(time: Long): Boolean {
        val ym=YearMonth.from(Instant.ofEpochMilli(time).atZone(zone))
        return ym<=currentMonth && (earliest==null || ym>=earliest)
    }
    val filteredFuel=fuel.filter { included(it.filledAt) }
    val filteredService=services.filter { included(it.event.performedAt) }
    val filteredExpenses=expenses.filter { included(it.occurredAt) }
    val filteredIncome=income.filter { included(it.occurredAt) }
    val fuelTotal=filteredFuel.sumOf { it.totalPriceCents }
    val serviceTotal=filteredService.sumOf { record ->
        record.actions.sumOf { it.action.finalPriceCents ?: 0L }
    }
    val expenseTotal=filteredExpenses.sumOf { it.amountCents }
    val incomeTotal=filteredIncome.sumOf { it.amountCents }
    val byMonth=mutableMapOf<YearMonth,MonthCost>()
    fun update(t:Long, fuel:Long=0,service:Long=0,expense:Long=0,income:Long=0) {
        val ym=YearMonth.from(Instant.ofEpochMilli(t).atZone(zone))
        val old=byMonth[ym] ?: MonthCost(ym,0,0,0,0)
        byMonth[ym]=old.copy(
            fuelCents=old.fuelCents+fuel,serviceCents=old.serviceCents+service,
            expenseCents=old.expenseCents+expense,incomeCents=old.incomeCents+income)
    }
    filteredFuel.forEach { update(it.filledAt,fuel=it.totalPriceCents) }
    filteredService.forEach { record ->
        update(record.event.performedAt,service=record.actions.sumOf {
            it.action.finalPriceCents ?: 0L
        })
    }
    filteredExpenses.forEach { update(it.occurredAt,expense=it.amountCents) }
    filteredIncome.forEach { update(it.occurredAt,income=it.amountCents) }
    val series=if(earliest==null) byMonth.keys.sorted()
        else (0 until months).map { earliest.plusMonths(it.toLong()) }

    val kms=buildList {
        filteredFuel.forEach { add(it.odometerKm) }
        filteredService.forEach { add(it.event.odometerKm) }
        filteredExpenses.forEach { entry -> entry.odometerKm?.let { add(it) } }
        filteredIncome.forEach { entry -> entry.odometerKm?.let { add(it) } }
    }
    val distance=if(kms.size>=2) (kms.maxOrNull()!! - kms.minOrNull()!!)
        .takeIf { it>0 } else null

    // Full-to-full: exclude first full tank, count every refill until next full.
    // Electric charging is not a full-tank cycle; do not report misleading kWh/100km.
    val consumption=filteredFuel.filter { it.energyType!="ELECTRICITY" }
        .groupBy { it.energyType }
        .mapNotNull { (energy, entries) ->
            val ordered=entries.sortedWith(compareBy<FuelEntry> { it.filledAt }.thenBy { it.odometerKm })
            var lastFullKm:Long?=null
            var accumulatedMilli=0L
            var totalMilli=0L
            var totalKm=0L
            var cycles=0
            for (record in ordered) {
                val last=lastFullKm
                if (last!=null && record.odometerKm>last) {
                    accumulatedMilli+=record.litersMilli
                }
                if (record.fullTank) {
                    if (last!=null && record.odometerKm>last && accumulatedMilli>0) {
                        totalMilli+=accumulatedMilli
                        totalKm+=record.odometerKm-last
                        cycles++
                    }
                    lastFullKm=record.odometerKm
                    accumulatedMilli=0
                }
            }
            if (cycles>0 && totalKm>0) FuelConsumption(
                energy, totalMilli.toDouble()/1000.0/totalKm*100.0,cycles)
            else null
        }
    return VehicleStats(series.map { byMonth[it] ?: MonthCost(it,0,0,0,0) },
        fuelTotal,serviceTotal,expenseTotal,incomeTotal,distance,consumption)
}
