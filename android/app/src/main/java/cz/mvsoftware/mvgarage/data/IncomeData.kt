package cz.mvsoftware.mvgarage.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Entity(
    tableName = "income_entries",
    foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"],
        childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")]
)
data class IncomeEntry(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val vehicleId: String,
    val occurredAt: Long,
    val odometerKm: Long?,
    val category: String,
    val amountCents: Long,
    val source: String,
    val note: String
)

@Dao
interface IncomeDao {
    @Query("SELECT * FROM income_entries WHERE vehicleId = :vehicleId ORDER BY occurredAt DESC")
    fun observe(vehicleId: String): Flow<List<IncomeEntry>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: IncomeEntry)
    @Update
    suspend fun update(entry: IncomeEntry): Int
    @Query("SELECT * FROM income_entries WHERE id=:id LIMIT 1")
    suspend fun byId(id: String): IncomeEntry?
    @Query("DELETE FROM income_entries WHERE id=:id")
    suspend fun deleteById(id: String): Int
}
