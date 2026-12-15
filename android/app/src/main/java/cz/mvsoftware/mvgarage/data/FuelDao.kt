package cz.mvsoftware.mvgarage.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Update
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FuelDao {
    @Query("SELECT * FROM fuel_entries WHERE vehicleId = :vehicleId ORDER BY filledAt DESC, odometerKm DESC")
    fun observe(vehicleId: String): Flow<List<FuelEntry>>

    @Query("SELECT MAX(odometerKm) FROM fuel_entries WHERE vehicleId = :vehicleId AND filledAt <= :timestamp")
    suspend fun previousOdometer(vehicleId: String, timestamp: Long): Long?

    @Query("SELECT MIN(odometerKm) FROM fuel_entries WHERE vehicleId = :vehicleId AND filledAt >= :timestamp")
    suspend fun nextOdometer(vehicleId: String, timestamp: Long): Long?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entry: FuelEntry)

    @Query("SELECT * FROM fuel_entries WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): FuelEntry?
    @Update
    suspend fun update(entry: FuelEntry): Int
    @Query("DELETE FROM fuel_entries WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("SELECT * FROM fuel_entries ORDER BY filledAt ASC")
    suspend fun all(): List<FuelEntry>

    @Query("UPDATE fuel_entries SET receiptUri = :path WHERE id = :id AND receiptUri = :expected")
    suspend fun replaceReceiptIfUnchanged(id: String, expected: String, path: String): Int

    @Query("SELECT id FROM fuel_entries")
    suspend fun allIds(): List<String>
}
