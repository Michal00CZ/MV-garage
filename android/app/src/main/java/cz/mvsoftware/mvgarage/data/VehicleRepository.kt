package cz.mvsoftware.mvgarage.data

class VehicleRepository(private val dao: VehicleDao) {
    val vehicles = dao.observeVehicles()
    fun observeVehicle(id: String) = dao.observeVehicle(id)

    // Offline school prototype: only the first vehicle may be added.
    // Future server enforces entitlements and driver access.
    suspend fun addFirstVehicle(name: String, make: String, model: String): Boolean {
        if (name.isBlank() || dao.count() != 0) return false
        dao.insert(VehicleEntity(name = name.trim(), make = make.trim(),
            model = model.trim(), isPrimary = true))
        return true
    }
}
