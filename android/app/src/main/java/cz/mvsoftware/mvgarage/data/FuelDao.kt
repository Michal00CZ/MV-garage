package cz.mvsoftware.mvgarage.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FuelDao {
    @Query("SELECT * FROM fuel_entries WHERE vehicleId = :vehicleId ORDER BY filledAt DESC, odometerKm DESC")
    fun observe(vehicleId: String): Flow<List<FuelEntry>>

    @Insert
    suspend fun insert(entry: FuelEntry)
}
