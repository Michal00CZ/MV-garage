package cz.mvsoftware.mvgarage.data

import androidx.room.withTransaction
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class FuelRepository(
    private val db: GarageDatabase,
    private val dao: FuelDao,
    private val vehicles: VehicleDao,
    private val odometer: OdometerValidator
) {
    fun observe(vehicleId: String) = dao.observe(vehicleId)
    suspend fun snapshot(): List<FuelEntry> = dao.all()
    suspend fun restoreReceipt(id: String, path: String) {
        val existing = dao.byId(id) ?: return
        val oldPath = existing.receiptUri
        if (oldPath.isBlank() || !java.io.File(oldPath).isFile) {
            dao.replaceReceiptIfUnchanged(id, oldPath, path)
        }
    }
    suspend fun acceptRemote(entries: List<FuelEntry>) {
        val vehiclesById = vehicles.all().map { it.id }.toSet()
        for (entry in entries) {
            if (entry.vehicleId in vehiclesById) dao.insert(entry)
        }
    }

    suspend fun add(vehicleId: String, date: LocalDate, time: LocalTime, km: Long, milliLiters: Long,
        priceCents: Long, fullTank: Boolean, note: String, details: FuelDetails = FuelDetails()
    ): RecordSaveResult {
        if (km < 0 || milliLiters <= 0 || priceCents < 0) return RecordSaveResult.InvalidValues
        val at = date.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return try {
            db.withTransaction {
                val vehicle = vehicles.getById(vehicleId)
                    ?: return@withTransaction RecordSaveResult.VehicleUnavailable
                if (!vehicle.canInteract) return@withTransaction RecordSaveResult.VehicleUnavailable
                odometer.check(vehicleId, at, km)?.let { return@withTransaction it }
                dao.insert(FuelEntry(vehicleId = vehicleId, filledAt = at, odometerKm = km,
                    litersMilli = milliLiters, totalPriceCents = priceCents, fullTank = fullTank,
                    note = note.trim(), energyType = details.energyType,
                    fuelGrade = details.fuelGrade, premiumFuel = details.premiumFuel,
                    fuelBrand = details.fuelBrand, isFree = details.isFree,
                    levelBefore = details.levelBefore, levelAfter = details.levelAfter,
                    durationMinutes = details.durationMinutes, place = details.place,
                    paymentMethod = details.paymentMethod, receiptUri = details.receiptUri))
                if (km > vehicle.odometerKm) vehicles.update(vehicle.copy(
                    odometerKm = km,
                    detailsDirty = vehicle.detailsDirty || vehicle.serverId != null))
                RecordSaveResult.Saved
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            RecordSaveResult.StorageFailure
        }
    }
}

data class FuelDetails(val energyType: String = "PETROL", val fuelGrade: String = "", val premiumFuel: Boolean = false, val fuelBrand: String = "", val isFree: Boolean = false, val levelBefore: Int? = null, val levelAfter: Int? = null, val durationMinutes: Int? = null, val place: String = "", val paymentMethod: String = "", val receiptUri: String = "")
