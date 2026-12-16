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
    val isPrimary: Boolean = false,
    val licensePlate: String = "",
    val vin: String = "",
    val productionYear: Int? = null,
    val engine: String = "",
    val fuelType: String = "",
    val notes: String = "",
    val serverId: String? = null,
    val syncAccount: String? = null,
    val canInteract: Boolean = true,
    val secondaryFuelType: String = "",
    val primaryCapacityMilli: Long = 0,
    val secondaryCapacityMilli: Long = 0,
    val primaryRangeKm: Long = 0,
    val secondaryRangeKm: Long = 0,
    val energyDirty: Boolean = false,
    val photoPath: String = "",
    // Pending offline edits remain authoritative locally until acknowledged by server.
    val detailsDirty: Boolean = false,
    val remoteVersion: Long = 0L
)
