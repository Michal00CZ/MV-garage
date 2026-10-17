package cz.mvsoftware.mvgarage.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "vehicles")
data class VehicleEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val make: String = "",
    val model: String = "",
    val odometerKm: Long = 0,
    val isPrimary: Boolean = false
)
