package cz.mvsoftware.mvgarage.data

import androidx.room.Dao
import androidx.room.Query

/** Jeden zdroj pravdy pro průběh kilometrů bez ohledu na druh záznamu. */
data class OdometerReference(val odometerKm: Long, val recordedAt: Long, val recordType: String)

@Dao
interface OdometerDao {
    @Query("""
        SELECT odometerKm, recordedAt, recordType FROM (
            SELECT odometerKm, filledAt AS recordedAt,
                CASE WHEN energyType = 'ELECTRICITY' THEN 'Nabíjení' ELSE 'Tankování' END AS recordType
            FROM fuel_entries WHERE vehicleId = :vehicleId
            UNION ALL
            SELECT odometerKm, performedAt AS recordedAt, 'Servis' AS recordType
            FROM service_events WHERE vehicleId = :vehicleId
            UNION ALL
            SELECT odometerKm, occurredAt AS recordedAt, 'Výdaj' AS recordType
            FROM expense_entries WHERE vehicleId = :vehicleId
            UNION ALL
            SELECT odometerKm, occurredAt AS recordedAt, 'Příjem' AS recordType
            FROM income_entries WHERE vehicleId = :vehicleId
        ) WHERE odometerKm IS NOT NULL AND recordedAt <= :timestamp
        ORDER BY odometerKm DESC, recordedAt DESC LIMIT 1
    """)
    suspend fun previous(vehicleId: String, timestamp: Long): OdometerReference?

    @Query("""
        SELECT odometerKm, recordedAt, recordType FROM (
            SELECT odometerKm, filledAt AS recordedAt,
                CASE WHEN energyType = 'ELECTRICITY' THEN 'Nabíjení' ELSE 'Tankování' END AS recordType
            FROM fuel_entries WHERE vehicleId = :vehicleId
            UNION ALL
            SELECT odometerKm, performedAt AS recordedAt, 'Servis' AS recordType
            FROM service_events WHERE vehicleId = :vehicleId
            UNION ALL
            SELECT odometerKm, occurredAt AS recordedAt, 'Výdaj' AS recordType
            FROM expense_entries WHERE vehicleId = :vehicleId
            UNION ALL
            SELECT odometerKm, occurredAt AS recordedAt, 'Příjem' AS recordType
            FROM income_entries WHERE vehicleId = :vehicleId
        ) WHERE odometerKm IS NOT NULL AND recordedAt >= :timestamp
        ORDER BY odometerKm ASC, recordedAt ASC LIMIT 1
    """)
    suspend fun next(vehicleId: String, timestamp: Long): OdometerReference?
}

sealed interface RecordSaveResult {
    data object Saved : RecordSaveResult
    data object InvalidValues : RecordSaveResult
    data object VehicleUnavailable : RecordSaveResult
    data object StorageFailure : RecordSaveResult
    data class BelowPrevious(val reference: OdometerReference) : RecordSaveResult
    data class AboveNext(val reference: OdometerReference) : RecordSaveResult
}

/** Nepovinný tachometr je povolen; shodný nájezd několika záznamů je také povolen. */
internal fun validateOdometerSequence(
    km: Long?,
    previous: OdometerReference?,
    next: OdometerReference?
): RecordSaveResult? {
    if (km == null) return null
    if (km < 0) return RecordSaveResult.InvalidValues
    if (previous != null && km < previous.odometerKm) return RecordSaveResult.BelowPrevious(previous)
    if (next != null && km > next.odometerKm) return RecordSaveResult.AboveNext(next)
    return null
}

class OdometerValidator(private val dao: OdometerDao) {
    /** Používat uvnitř stejné Room transakce jako následné vložení záznamu. */
    suspend fun check(vehicleId: String, timestamp: Long, km: Long?): RecordSaveResult? {
        if (km == null) return null
        if (km < 0) return RecordSaveResult.InvalidValues
        return validateOdometerSequence(km, dao.previous(vehicleId, timestamp), dao.next(vehicleId, timestamp))
    }
}
