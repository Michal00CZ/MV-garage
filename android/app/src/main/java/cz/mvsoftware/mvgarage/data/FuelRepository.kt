package cz.mvsoftware.mvgarage.data

import java.time.LocalDate
import java.time.ZoneId

class FuelRepository(private val dao: FuelDao, private val vehicles: VehicleDao) {
    fun observe(vehicleId: String) = dao.observe(vehicleId)

    suspend fun add(vehicleId: String, date: LocalDate, km: Long, milliLiters: Long,
                    priceCents: Long, fullTank: Boolean, note: String): Boolean {
        if (km < 0 || milliLiters <= 0 || priceCents < 0) return false
        val vehicle = vehicles.getById(vehicleId) ?: return false
        val at = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        dao.insert(FuelEntry(vehicleId = vehicleId, filledAt = at, odometerKm = km,
            litersMilli = milliLiters, totalPriceCents = priceCents, fullTank = fullTank,
            note = note.trim()))
        if (km > vehicle.odometerKm) vehicles.update(vehicle.copy(odometerKm = km))
        return true
    }
}
