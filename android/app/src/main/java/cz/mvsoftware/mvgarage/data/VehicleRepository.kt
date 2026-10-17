package cz.mvsoftware.mvgarage.data

class VehicleRepository(private val dao: VehicleDao) {
    val vehicles = dao.observeVehicles()
    fun observeVehicle(id: String) = dao.observeVehicle(id)

    // Offline school prototype: first vehicle is free; future server manages entitlements.
    suspend fun addFirstVehicle(name: String, make: String, model: String): Boolean {
        if (name.isBlank() || dao.count() != 0) return false
        dao.insert(VehicleEntity(name = name.trim(), make = make.trim(),
            model = model.trim(), isPrimary = true))
        return true
    }

    suspend fun updateDetails(
        id: String, name: String, make: String, model: String,
        plate: String, vin: String, year: Int?, engine: String, fuel: String,
        kilometers: Long, notes: String
    ): Boolean {
        if (name.isBlank() || kilometers < 0 || year != null && year !in 1886..2100) return false
        if (vin.isNotBlank() && (vin.length != 17 || !vin.matches(Regex("[A-HJ-NPR-Z0-9]{17}")))) return false
        val current = dao.getById(id) ?: return false
        dao.update(current.copy(name = name.trim(), make = make.trim(), model = model.trim(),
            licensePlate = plate.trim().uppercase(), vin = vin.trim().uppercase(),
            productionYear = year, engine = engine.trim(), fuelType = fuel.trim(),
            odometerKm = kilometers, notes = notes.trim()))
        return true
    }
}
