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

@Entity(tableName = "service_reminders",
    foreignKeys = [ForeignKey(entity=VehicleEntity::class, parentColumns=["id"],
        childColumns=["vehicleId"], onDelete=ForeignKey.CASCADE)],
    indices=[Index("vehicleId")])
data class ServiceReminder(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val vehicleId: String,
    val title: String,
    val category: String = "OTHER",
    val dueAt: Long? = null,
    val dueOdometerKm: Long? = null,
    val repeatMonths: Int? = null,
    val repeatKm: Long? = null,
    val remindDaysBefore: Int = 7,
    val remindKmBefore: Long = 500,
    val status: String = "ACTIVE",
    val lastNotificationKey: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface ServiceReminderDao {
    @Query("SELECT * FROM service_reminders WHERE vehicleId=:vehicleId ORDER BY createdAt DESC")
    fun observe(vehicleId: String): Flow<List<ServiceReminder>>
    @Query("SELECT * FROM service_reminders WHERE status='ACTIVE'")
    suspend fun active(): List<ServiceReminder>
    @Query("SELECT * FROM service_reminders WHERE id=:id AND vehicleId=:vehicleId LIMIT 1")
    suspend fun byId(vehicleId: String, id: String): ServiceReminder?
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(reminder: ServiceReminder)
    @Update suspend fun update(reminder: ServiceReminder): Int
    @Query("DELETE FROM service_reminders WHERE id=:id AND vehicleId=:vehicleId")
    suspend fun delete(vehicleId: String, id: String): Int
    @Query("UPDATE service_reminders SET lastNotificationKey=:key WHERE id=:id AND status='ACTIVE' AND lastNotificationKey!=:key")
    suspend fun markNotified(id: String, key: String): Int
}
