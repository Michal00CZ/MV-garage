package cz.mvsoftware.mvgarage.data

import androidx.room.withTransaction
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.max

/** A date OR a mileage threshold can make a reminder due soon. */
fun reminderIsDueSoon(
    reminder: ServiceReminder, currentKm: Long, now: Long = System.currentTimeMillis()
): Boolean {
    if (reminder.status != "ACTIVE") return false
    val dateDue = reminder.dueAt?.let {
        val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
        val target = Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
        ChronoUnit.DAYS.between(today, target) <= reminder.remindDaysBefore
    } ?: false
    val kmDue = reminder.dueOdometerKm?.let {
        currentKm >= (it - reminder.remindKmBefore).coerceAtLeast(0)
    } ?: false
    return dateDue || kmDue
}

fun reminderOccurrenceKey(reminder: ServiceReminder): String =
    "${reminder.id}:${reminder.dueAt ?: ""}:${reminder.dueOdometerKm ?: ""}"

fun nextReminderAfterCompletion(
    reminder: ServiceReminder, currentKm: Long, now: Long = System.currentTimeMillis()
): ServiceReminder {
    val hasRepeat = reminder.repeatMonths != null || reminder.repeatKm != null
    if (!hasRepeat) return reminder.copy(status = "COMPLETED",lastNotificationKey="")
    // Each repeat interval is independent of the original trigger.
    // E.g. a km-only initial reminder may repeat after a given number of months.
    val date = reminder.repeatMonths?.let { months ->
        val base = Instant.ofEpochMilli(max(reminder.dueAt ?: now, now))
            .atZone(ZoneId.systemDefault())
        base.plusMonths(months.toLong()).toInstant().toEpochMilli()
    }
    val km = reminder.repeatKm?.let { interval ->
        val initial = max(reminder.dueOdometerKm ?: currentKm, currentKm)
        if (initial > Long.MAX_VALUE - interval) Long.MAX_VALUE else initial + interval
    }
    return reminder.copy(dueAt=date, dueOdometerKm=km,
        status="ACTIVE", lastNotificationKey="")
}

class ServiceReminderRepository(private val db: GarageDatabase) {
    fun observe(vehicleId: String) = db.reminderDao().observe(vehicleId)

    suspend fun save(reminder: ServiceReminder): Boolean {
        if (reminder.title.isBlank() || reminder.title.length > 120 ||
            reminder.dueAt == null && reminder.dueOdometerKm == null ||
            reminder.dueOdometerKm?.let { it < 0 } == true ||
            reminder.repeatMonths?.let { it <= 0 || it > 240 } == true ||
            reminder.repeatKm?.let { it <= 0 } == true ||
            reminder.remindDaysBefore !in 0..365 || reminder.remindKmBefore < 0
        ) return false
        return try {
            db.withTransaction {
                val vehicle = db.vehicleDao().getById(reminder.vehicleId)
                if (vehicle?.canInteract != true) return@withTransaction false
                val old = db.reminderDao().byId(reminder.vehicleId, reminder.id)
                val safe = reminder.copy(
                    title=reminder.title.trim(), lastNotificationKey=if (old != null &&
                        old.dueAt == reminder.dueAt &&
                        old.dueOdometerKm == reminder.dueOdometerKm)
                        old.lastNotificationKey else ""
                )
                if (old == null) db.reminderDao().insert(safe)
                else db.reminderDao().update(safe)
                true
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { false }
    }

    suspend fun complete(vehicleId: String, id: String): Boolean = try {
        db.withTransaction {
            val vehicle = db.vehicleDao().getById(vehicleId)
            if (vehicle?.canInteract != true) return@withTransaction false
            val old=db.reminderDao().byId(vehicleId,id) ?: return@withTransaction false
            db.reminderDao().update(nextReminderAfterCompletion(old,vehicle.odometerKm)) == 1
        }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
      catch (_: Exception) { false }

    suspend fun delete(vehicleId: String, id: String): Boolean = try {
        db.withTransaction {
            if (db.vehicleDao().getById(vehicleId)?.canInteract != true)
                return@withTransaction false
            db.reminderDao().delete(vehicleId,id) == 1
        }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
      catch (_: Exception) { false }
}
