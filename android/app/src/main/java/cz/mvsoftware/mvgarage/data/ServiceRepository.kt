package cz.mvsoftware.mvgarage.data

import androidx.room.withTransaction
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class ServiceRepository(
    private val db: GarageDatabase,
    private val dao: ServiceDao,
    private val vehicles: VehicleDao,
    private val odometer: OdometerValidator
) {
    fun observe(id: String) = dao.observe(id)
    suspend fun snapshot(): List<ServiceWithActions> = db.withTransaction {
        val actions = dao.allActions()
        val partsByAction = dao.allParts().groupBy { it.actionId }
        val byEvent = actions.groupBy { it.eventId }
        dao.allEvents().map { event ->
            ServiceWithActions(event, byEvent[event.id].orEmpty().map { action ->
                ActionWithParts(action, partsByAction[action.id].orEmpty())
            })
        }
    }
    suspend fun customSnapshot(owner: String) = dao.allCustom(owner)
    suspend fun acceptRemote(items: List<ServiceWithActions>, allowedVehicles: Set<String>) {
        db.withTransaction {
            items.filter { it.event.vehicleId in allowedVehicles }.forEach { record ->
                dao.insertEvent(record.event)
                dao.insertActions(record.actions.map { it.action })
                dao.insertParts(record.actions.flatMap { it.parts })
            }
        }
    }
    suspend fun acceptCustom(owner: String, items: List<ServiceCustomAction>) {
        db.withTransaction {
            items.filter { it.ownerAccount == owner }.forEach { dao.insertCustom(it) }
        }
    }
    fun custom(owner: String) = dao.custom(owner)

    // Guest actions stay local until the first account signs in on this device.
    // Reassign them transactionally to avoid leaking guest data across accounts.
    suspend fun claimGuestCustom(owner: String) {
        if (owner.isBlank()) return
        db.withTransaction {
            dao.removeGuestDuplicates(owner)
            dao.claimGuestActions(owner)
        }
    }

    suspend fun saveCustom(owner: String, name: String): Boolean {
        val clean = name.trim()
        if (clean.isBlank() || clean.length > 120) return false
        if (clean in STANDARD_SERVICE_ACTIONS) return true
        dao.insertCustom(ServiceCustomAction(ownerAccount = owner, name = clean))
        return true
    }
    suspend fun add(vehicleId: String, date: LocalDate, time: LocalTime, km: Long,
        place: String, note: String, account: String, actions: List<ServiceDraftAction>
    ): RecordSaveResult {
        if (km < 0 || actions.isEmpty() ||
            actions.any { it.name.isBlank() || it.name.length > 120 ||
                it.priceCents != null && it.priceCents < 0 ||
                it.parts.any { part -> part.label.isBlank() ||
                    part.priceCents != null && part.priceCents < 0 } }) {
            return RecordSaveResult.InvalidValues
        }
        val at = date.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return try {
            db.withTransaction {
                val vehicle = vehicles.getById(vehicleId)
                    ?: return@withTransaction RecordSaveResult.VehicleUnavailable
                if (!vehicle.canInteract) return@withTransaction RecordSaveResult.VehicleUnavailable
                odometer.check(vehicleId, at, km)?.let { return@withTransaction it }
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
