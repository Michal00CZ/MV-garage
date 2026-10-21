package cz.mvsoftware.mvgarage.data

import androidx.room.withTransaction
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class ServiceRepository(
    private val db: GarageDatabase,
    private val dao: ServiceDao,
    private val vehicles: VehicleDao
) {
    fun observe(id: String) = dao.observe(id)
    fun custom(owner: String) = dao.custom(owner)
    suspend fun saveCustom(owner: String, name: String): Boolean {
        if (owner.isBlank() || name.isBlank() || name.length > 120) return false
        if (name.trim() in STANDARD_SERVICE_ACTIONS) return true
        dao.insertCustom(ServiceCustomAction(ownerAccount = owner, name = name.trim()))
        return true
    }
    suspend fun add(vehicleId: String, date: LocalDate, time: LocalTime, km: Long,
        place: String, note: String, account: String, actions: List<ServiceDraftAction>): Boolean {
        val vehicle = vehicles.getById(vehicleId) ?: return false
        if (!vehicle.canInteract || km < 0 || actions.isEmpty() ||
            actions.any { it.name.isBlank() || it.name.length > 120 ||
                it.priceCents != null && it.priceCents < 0 ||
                it.parts.any { part -> part.label.isBlank() || part.priceCents != null && part.priceCents < 0 } }) return false
        val at = date.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        db.withTransaction {
            val event = ServiceEvent(vehicleId = vehicleId, performedAt = at,
                odometerKm = km, place = place.trim(), note = note.trim(), ownerAccount = account)
            dao.insertEvent(event)
            actions.forEachIndexed { index, draft ->
                val action = ServiceAction(eventId = event.id, catalogName = draft.name,
                    finalPriceCents = draft.priceCents, manualPrice = draft.manual, position = index)
                dao.insertActions(listOf(action))
                dao.insertParts(draft.parts.mapIndexed { pos, part ->
                    ServicePart(actionId = action.id, label = part.label.trim(),
                        amount = part.amount.trim(), priceCents = part.priceCents, position = pos)
                })
            }
            if (km > vehicle.odometerKm) vehicles.update(vehicle.copy(odometerKm = km))
        }
        return true
    }
}
