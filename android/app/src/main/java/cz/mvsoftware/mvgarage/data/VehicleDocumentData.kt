package cz.mvsoftware.mvgarage.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Entity(tableName = "vehicle_documents",
    foreignKeys = [ForeignKey(entity = VehicleEntity::class, parentColumns = ["id"],
        childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")])
data class VehicleDocument(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val vehicleId: String,
    val title: String,
    val category: String,
    val filePath: String,
    val originalName: String,
    val mimeType: String,
    val byteSize: Long,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface VehicleDocumentDao {
    @Query("SELECT * FROM vehicle_documents WHERE vehicleId=:vehicleId ORDER BY createdAt DESC")
    fun observe(vehicleId: String): Flow<List<VehicleDocument>>

    @Query("SELECT * FROM vehicle_documents WHERE vehicleId=:vehicleId")
    suspend fun byVehicle(vehicleId: String): List<VehicleDocument>

    @Query("SELECT * FROM vehicle_documents WHERE id=:id AND vehicleId=:vehicleId LIMIT 1")
    suspend fun byId(vehicleId: String, id: String): VehicleDocument?

    @Insert(onConflict=OnConflictStrategy.ABORT)
    suspend fun insert(document: VehicleDocument)

    @Query("DELETE FROM vehicle_documents WHERE id=:id AND vehicleId=:vehicleId")
    suspend fun delete(vehicleId: String, id: String): Int
}
