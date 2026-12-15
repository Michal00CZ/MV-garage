package cz.mvsoftware.mvgarage.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicles ORDER BY isPrimary DESC, name ASC")
    fun observeVehicles(): Flow<List<VehicleEntity>>

    @Query("SELECT * FROM vehicles WHERE id = :id LIMIT 1")
    fun observeVehicle(id: String): Flow<VehicleEntity?>

    @Query("SELECT * FROM vehicles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): VehicleEntity?

    @Insert
    suspend fun insert(vehicle: VehicleEntity)

    @Query("DELETE FROM vehicles WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("SELECT * FROM vehicles")
    suspend fun all(): List<VehicleEntity>

    @Query("SELECT * FROM vehicles WHERE serverId = :serverId AND syncAccount = :account LIMIT 1")
    suspend fun byServerId(serverId: String, account: String): VehicleEntity?

    @Query("UPDATE vehicles SET isPrimary = CASE WHEN id = :id THEN 1 ELSE 0 END WHERE syncAccount = :account")
    suspend fun markPrimary(account: String, id: String)

    @Update
    suspend fun update(vehicle: VehicleEntity)

    @Query("SELECT COUNT(*) FROM vehicles")
    suspend fun count(): Int
}
