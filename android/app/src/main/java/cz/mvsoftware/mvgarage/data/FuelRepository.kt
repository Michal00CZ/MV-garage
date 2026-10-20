package cz.mvsoftware.mvgarage.data

import java.time.LocalDate
import java.time.ZoneId

class FuelRepository(private val dao: FuelDao, private val vehicles: VehicleDao) {
    fun observe(vehicleId: String) = dao.observe(vehicleId)
    suspend fun snapshot(): List<FuelEntry> = dao.all()
    suspend fun acceptRemote(entries: List<FuelEntry>) {
        val vehiclesById = vehicles.all().map { it.id }.toSet()
        for (entry in entries) {
            if (entry.vehicleId in vehiclesById) dao.insert(entry)
        }
    }

    suspend fun add(vehicleId: String, date: LocalDate, km: Long, milliLiters: Long,
                    priceCents: Long, fullTank: Boolean, note: String): Boolean {
        if (km < 0 || milliLiters <= 0 || priceCents < 0) return false
        val vehicle = vehicles.getById(vehicleId) ?: return false
        if (!vehicle.canInteract) return false
        val at = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        dao.insert(FuelEntry(vehicleId = vehicleId, filledAt = at, odometerKm = km,
            litersMilli = milliLiters, totalPriceCents = priceCents, fullTank = fullTank,
            note = note.trim()))
        if (km > vehicle.odometerKm) vehicles.update(vehicle.copy(odometerKm = km))
        return true
    }
}
