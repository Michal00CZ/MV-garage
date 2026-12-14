package cz.mvsoftware.mvgarage.data

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class FuelRepository(private val dao: FuelDao, private val vehicles: VehicleDao) {
    fun observe(vehicleId: String) = dao.observe(vehicleId)
    suspend fun snapshot(): List<FuelEntry> = dao.all()
    suspend fun restoreReceipt(id: String, path: String) { dao.attachReceipt(id, path) }
    suspend fun acceptRemote(entries: List<FuelEntry>) {
        val vehiclesById = vehicles.all().map { it.id }.toSet()
        for (entry in entries) {
            if (entry.vehicleId in vehiclesById) dao.insert(entry)
        }
    }

    suspend fun add(vehicleId: String, date: LocalDate, time: LocalTime, km: Long, milliLiters: Long,
                    priceCents: Long, fullTank: Boolean, note: String, details: FuelDetails = FuelDetails()): FuelSaveResult {
        if (km < 0 || milliLiters <= 0 || priceCents < 0) return FuelSaveResult.InvalidValues
        val vehicle = vehicles.getById(vehicleId) ?: return FuelSaveResult.VehicleUnavailable
        if (!vehicle.canInteract) return FuelSaveResult.VehicleUnavailable
        val at = date.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val previous = dao.previousOdometer(vehicleId, at)
        val next = dao.nextOdometer(vehicleId, at)
        validateFuelOdometerSequence(km, previous, next)?.let { return it }

        dao.insert(FuelEntry(vehicleId = vehicleId, filledAt = at, odometerKm = km,
            litersMilli = milliLiters, totalPriceCents = priceCents, fullTank = fullTank,
            note = note.trim(), energyType = details.energyType, fuelGrade = details.fuelGrade, premiumFuel = details.premiumFuel, fuelBrand = details.fuelBrand, isFree = details.isFree, levelBefore = details.levelBefore, levelAfter = details.levelAfter, durationMinutes = details.durationMinutes, place = details.place, paymentMethod = details.paymentMethod, receiptUri = details.receiptUri))
        if (km > vehicle.odometerKm) vehicles.update(vehicle.copy(odometerKm = km))
        return FuelSaveResult.Saved
    }
}

sealed interface FuelSaveResult {
    data object Saved : FuelSaveResult
    data object InvalidValues : FuelSaveResult
    data object VehicleUnavailable : FuelSaveResult
    data class BelowPrevious(val previousKm: Long) : FuelSaveResult
    data class AboveNext(val nextKm: Long) : FuelSaveResult
}

internal fun validateFuelOdometerSequence(km: Long, previous: Long?, next: Long?): FuelSaveResult? {
    if (previous != null && km < previous) return FuelSaveResult.BelowPrevious(previous)
    if (next != null && km > next) return FuelSaveResult.AboveNext(next)
    return null
}

data class FuelDetails(val energyType: String = "PETROL", val fuelGrade: String = "", val premiumFuel: Boolean = false, val fuelBrand: String = "", val isFree: Boolean = false, val levelBefore: Int? = null, val levelAfter: Int? = null, val durationMinutes: Int? = null, val place: String = "", val paymentMethod: String = "", val receiptUri: String = "")
