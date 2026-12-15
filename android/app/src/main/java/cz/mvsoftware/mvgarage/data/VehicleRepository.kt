package cz.mvsoftware.mvgarage.data

import cz.mvsoftware.mvgarage.RemoteEnergySource
import androidx.room.withTransaction

class VehicleRepository(private val db: GarageDatabase, private val dao: VehicleDao) {
    suspend fun snapshot(): List<VehicleEntity> = dao.all()

    suspend fun mergeRemote(account: String, remote: List<cz.mvsoftware.mvgarage.RemoteVehicle>) {
        for (v in remote) {
            val current = dao.byServerId(v.serverId, account)
                ?: v.localId?.let { dao.getById(it) }?.takeIf {
                    it.syncAccount == null || it.syncAccount == account
                }
            val next = (current ?: VehicleEntity(id = v.localId ?: v.serverId, name = v.name)).copy(
                name = v.name, make = v.make, model = v.model, productionYear = v.year,
                vin = v.vin, licensePlate = v.plate, odometerKm = v.kilometers,
                engine = v.engine, fuelType = v.fuel, notes = v.notes,
                isPrimary = v.isPrimary, canInteract = v.canInteract,
                serverId = v.serverId, syncAccount = account
            )
            if (current == null) dao.insert(next) else dao.update(next)
        }
    }
    suspend fun selectPrimary(account: String, serverId: String) {
        dao.byServerId(serverId, account)?.let { dao.markPrimary(account, it.id) }
    }

    val vehicles = dao.observeVehicles()
    fun observeVehicle(id: String) = dao.observeVehicle(id)

    // Keep additional vehicles as local copies for future sync, even on Free.
    // Only the primary vehicle is accessible without a paid entitlement.
    suspend fun addVehicle(name: String, make: String, model: String, account: String?,
                           energy: EnergySetup, photoPath: String = ""): Boolean {
        if (name.isBlank() || !energy.isValid()) return false
        val existing = dao.all()
        val scoped = existing.filter { it.syncAccount == null || it.syncAccount == account }
        val primary = scoped.none { it.isPrimary }
        dao.insert(VehicleEntity(name = name.trim(), make = make.trim(),
            model = model.trim(), isPrimary = primary,
            canInteract = primary, syncAccount = account,
            fuelType = energy.primary, secondaryFuelType = energy.secondary,
            primaryCapacityMilli = energy.capacityMilli,
            secondaryCapacityMilli = energy.secondaryCapacityMilli,
            primaryRangeKm = energy.rangeKm, secondaryRangeKm = energy.secondaryRangeKm,
            energyDirty = true, photoPath = photoPath))
        return true
    }

    suspend fun updateEnergy(id: String, primary: String, secondary: String, capacity: Long, secondaryCapacity: Long, range: Long, secondaryRange: Long): Boolean {
        if (primary.isBlank() || primary == secondary || capacity <= 0 || secondary.isNotBlank() && secondaryCapacity <= 0 || range < 0 || secondaryRange < 0 || primary == "ELECTRICITY" && range <= 0 || secondary == "ELECTRICITY" && secondaryRange <= 0) return false
        val current = dao.getById(id) ?: return false
        dao.update(current.copy(fuelType = primary, secondaryFuelType = secondary,
            primaryCapacityMilli = capacity, secondaryCapacityMilli = if (secondary.isBlank()) 0 else secondaryCapacity,
            primaryRangeKm = range, secondaryRangeKm = if (secondary.isBlank()) 0 else secondaryRange,
            energyDirty = true))
        return true
    }

    suspend fun mergeEnergy(account: String, sources: List<RemoteEnergySource>) {
        val groups = sources.groupBy { it.vehicleId }
        for (vehicle in dao.all().filter { it.syncAccount == account && it.serverId != null && !it.energyDirty }) {
            val entries = groups[vehicle.serverId].orEmpty()
            if (entries.isEmpty()) continue
            val p = entries.firstOrNull { it.slot == 1 } ?: continue
            val second = entries.firstOrNull { it.slot == 2 }
            dao.update(vehicle.copy(
                fuelType = p.energyType, secondaryFuelType = second?.energyType.orEmpty(),
                primaryCapacityMilli = p.capacityMilli,
                secondaryCapacityMilli = second?.capacityMilli ?: 0,
                primaryRangeKm = p.rangeKm,
                secondaryRangeKm = second?.rangeKm ?: 0
            ))
        }
    }
    suspend fun markEnergySynced(vehicleId: String) {
        val current = dao.getById(vehicleId) ?: return
        dao.update(current.copy(energyDirty = false))
    }

    suspend fun deleteLocal(id: String, account: String?): Boolean {
        var imagesToDelete = emptyList<String>()
        val removed = db.withTransaction {
            val current = dao.getById(id) ?: return@withTransaction false
            if (!current.canInteract || current.serverId != null ||
                (current.syncAccount != null && current.syncAccount != account)) {
                return@withTransaction false
            }
            val receiptPaths = db.fuelDao().all()
                .filter { it.vehicleId == id }
                .map { it.receiptUri }
                .filter { it.isNotBlank() }
            val documentPaths = db.documentDao().byVehicle(id).map { it.filePath }
            if (dao.deleteById(id) != 1) return@withTransaction false
            imagesToDelete = receiptPaths + documentPaths + current.photoPath
            if (current.isPrimary) {
                dao.all().filter {
                    it.serverId == null && (it.syncAccount == null || it.syncAccount == account)
                }.sortedBy { it.name }.firstOrNull()?.let { candidate ->
                    dao.update(candidate.copy(isPrimary = true, canInteract = true))
                }
            }
            true
        }
        if (removed) {
            imagesToDelete.filter { it.isNotBlank() }.distinct().forEach {
                runCatching { java.io.File(it).delete() }
            }
        }
        return removed
    }

    suspend fun updateDetails(
        id: String, name: String, make: String, model: String,
        plate: String, vin: String, year: Int?, engine: String, fuel: String,
        kilometers: Long, notes: String, photoPath: String
    ): Boolean {
        if (name.isBlank() || kilometers < 0 || year != null && year !in 1886..2100) return false
        if (vin.isNotBlank() && (vin.length != 17 || !vin.matches(Regex("[A-HJ-NPR-Z0-9]{17}")))) return false
        val current = dao.getById(id) ?: return false
        dao.update(current.copy(name = name.trim(), make = make.trim(), model = model.trim(),
            licensePlate = plate.trim().uppercase(), vin = vin.trim().uppercase(),
            productionYear = year, engine = engine.trim(), fuelType = fuel.trim(),
            odometerKm = kilometers, notes = notes.trim(), photoPath = photoPath))
        return true
    }
}

data class EnergySetup(
    val primary: String, val capacityMilli: Long, val rangeKm: Long = 0,
    val secondary: String = "", val secondaryCapacityMilli: Long = 0,
    val secondaryRangeKm: Long = 0
) {
    fun isValid(): Boolean {
        val allowed = setOf("PETROL","DIESEL","LPG","CNG","ELECTRICITY","HYDROGEN","OTHER")
        return primary in allowed && primary != secondary && capacityMilli > 0 &&
            (secondary.isBlank() || secondary in allowed && secondaryCapacityMilli > 0) &&
            rangeKm >= 0 && secondaryRangeKm >= 0 &&
            (primary != "ELECTRICITY" || rangeKm > 0) &&
            (secondary != "ELECTRICITY" || secondaryRangeKm > 0)
    }
}
