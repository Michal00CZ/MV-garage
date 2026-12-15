package cz.mvsoftware.mvgarage.data

import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException

/**
 * Editing is persisted atomically in Room. Fuel/service edits for synchronized
 * vehicles are deliberately disabled while the server API is append-only.
 */
internal fun supportsLocalRecordMutation(serverId: String?, kind: String): Boolean =
    serverId == null || kind == "EXPENSE" || kind == "INCOME"

class RecordEditorRepository(
    private val db: GarageDatabase,
    private val odometer: OdometerValidator
) {
    private suspend fun allowed(vehicleId: String, kind: String): RecordSaveResult? {
        val vehicle = db.vehicleDao().getById(vehicleId)
            ?: return RecordSaveResult.VehicleUnavailable
        if (!vehicle.canInteract) return RecordSaveResult.VehicleUnavailable
        if (!supportsLocalRecordMutation(vehicle.serverId, kind)) {
            return RecordSaveResult.ServerManaged
        }
        return null
    }

    private suspend fun updateVehicleOdometer(vehicleId: String, km: Long?) {
        val vehicle = db.vehicleDao().getById(vehicleId) ?: return
        if (km != null && km > vehicle.odometerKm) {
            db.vehicleDao().update(vehicle.copy(odometerKm = km,
                detailsDirty = vehicle.detailsDirty || vehicle.serverId != null))
        }
    }

    suspend fun updateFuel(entry: FuelEntry): RecordSaveResult {
        if (entry.odometerKm < 0 || entry.litersMilli <= 0 || entry.totalPriceCents < 0 ||
            entry.isFree && entry.totalPriceCents != 0L) return RecordSaveResult.InvalidValues
        return runTransaction {
            allowed(entry.vehicleId, "FUEL")?.let { return@runTransaction it }
            val old = db.fuelDao().byId(entry.id)
                ?.takeIf { it.vehicleId == entry.vehicleId }
                ?: return@runTransaction RecordSaveResult.InvalidValues
            odometer.check(entry.vehicleId, entry.filledAt, entry.odometerKm,
                "FUEL", old.id)?.let { return@runTransaction it }
            if (db.fuelDao().update(entry) != 1) return@runTransaction RecordSaveResult.StorageFailure
            updateVehicleOdometer(entry.vehicleId, entry.odometerKm)
            RecordSaveResult.Saved
        }
    }

    suspend fun updateService(
        event: ServiceEvent, actions: List<ServiceDraftAction>
    ): RecordSaveResult {
        if (event.odometerKm < 0 || actions.isEmpty() || actions.any { a ->
                a.name.isBlank() || a.name.length > 120 || a.priceCents?.let { it < 0 } == true ||
                a.parts.any { it.label.isBlank() || it.priceCents?.let { n -> n < 0 } == true }
            }) return RecordSaveResult.InvalidValues
        return runTransaction {
            allowed(event.vehicleId, "SERVICE")?.let { return@runTransaction it }
            val old = db.serviceDao().eventById(event.id)
                ?.takeIf { it.vehicleId == event.vehicleId }
                ?: return@runTransaction RecordSaveResult.InvalidValues
            odometer.check(event.vehicleId, event.performedAt, event.odometerKm,
                "SERVICE", old.id)?.let { return@runTransaction it }
            if (db.serviceDao().updateEvent(event) != 1) {
                return@runTransaction RecordSaveResult.StorageFailure
            }
            db.serviceDao().deleteActions(event.id) // FK cascades parts
            actions.forEachIndexed { index, draft ->
                val action = ServiceAction(eventId = event.id, catalogName = draft.name,
                    finalPriceCents = draft.priceCents, manualPrice = draft.manual, position = index)
                db.serviceDao().insertActions(listOf(action))
                db.serviceDao().insertParts(draft.parts.mapIndexed { pos, part ->
                    ServicePart(actionId = action.id, label = part.label, amount = part.amount,
                        priceCents = part.priceCents, position = pos)
                })
            }
            updateVehicleOdometer(event.vehicleId, event.odometerKm)
            RecordSaveResult.Saved
        }
    }

    suspend fun updateExpense(
        entry: ExpenseEntry, lines: List<Pair<String, Long>>
    ): RecordSaveResult {
        if (lines.isEmpty() || lines.any { it.first.isBlank() || it.second < 0 } ||
            entry.odometerKm?.let { it < 0 } == true) return RecordSaveResult.InvalidValues
        val total = runCatching { lines.fold(0L) { total, line ->
            Math.addExact(total, line.second)
        } }.getOrNull() ?: return RecordSaveResult.InvalidValues
        return runTransaction {
            allowed(entry.vehicleId, "EXPENSE")?.let { return@runTransaction it }
            val old = db.expenseDao().byId(entry.id)
                ?.takeIf { it.vehicleId == entry.vehicleId }
                ?: return@runTransaction RecordSaveResult.InvalidValues
            odometer.check(entry.vehicleId, entry.occurredAt, entry.odometerKm,
                "EXPENSE", old.id)?.let { return@runTransaction it }
            if (db.expenseDao().update(entry.copy(
                    category = lines.joinToString(", ") { it.first }, amountCents = total
                )) != 1) return@runTransaction RecordSaveResult.StorageFailure
            db.expenseDao().deleteLines(entry.id)
            db.expenseDao().insertLines(lines.mapIndexed { index, line ->
                ExpenseLine(expenseId = entry.id, category = line.first,
                    amountCents = line.second, position = index)
            })
            updateVehicleOdometer(entry.vehicleId, entry.odometerKm)
            RecordSaveResult.Saved
        }
    }

    suspend fun updateIncome(entry: IncomeEntry): RecordSaveResult {
        if (entry.category.isBlank() || entry.amountCents <= 0 ||
            entry.odometerKm?.let { it < 0 } == true) return RecordSaveResult.InvalidValues
        return runTransaction {
            allowed(entry.vehicleId, "INCOME")?.let { return@runTransaction it }
            val old = db.incomeDao().byId(entry.id)
                ?.takeIf { it.vehicleId == entry.vehicleId }
                ?: return@runTransaction RecordSaveResult.InvalidValues
            odometer.check(entry.vehicleId, entry.occurredAt, entry.odometerKm,
                "INCOME", old.id)?.let { return@runTransaction it }
            if (db.incomeDao().update(entry) != 1) return@runTransaction RecordSaveResult.StorageFailure
            updateVehicleOdometer(entry.vehicleId, entry.odometerKm)
            RecordSaveResult.Saved
        }
    }

    suspend fun delete(vehicleId: String, kind: String, id: String): RecordSaveResult =
        runTransaction {
            allowed(vehicleId, kind)?.let { return@runTransaction it }
            val deleted = when (kind) {
                "FUEL" -> db.fuelDao().byId(id)?.takeIf { it.vehicleId == vehicleId }
                    ?.let { db.fuelDao().deleteById(id) } ?: 0
                "SERVICE" -> db.serviceDao().eventById(id)?.takeIf { it.vehicleId == vehicleId }
                    ?.let { db.serviceDao().deleteEvent(id) } ?: 0
                "EXPENSE" -> db.expenseDao().byId(id)?.takeIf { it.vehicleId == vehicleId }
                    ?.let { db.expenseDao().deleteById(id) } ?: 0
                "INCOME" -> db.incomeDao().byId(id)?.takeIf { it.vehicleId == vehicleId }
                    ?.let { db.incomeDao().deleteById(id) } ?: 0
                else -> 0
            }
            if (deleted == 1) RecordSaveResult.Saved else RecordSaveResult.InvalidValues
        }

    private suspend fun runTransaction(
        block: suspend () -> RecordSaveResult
    ): RecordSaveResult = try {
        db.withTransaction { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        RecordSaveResult.StorageFailure
    }
}
