package cz.mvsoftware.mvgarage.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "fuel_entries",
    foreignKeys = [ForeignKey(entity = VehicleEntity::class,
        parentColumns = ["id"], childColumns = ["vehicleId"],
        onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")])
data class FuelEntry(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val vehicleId: String,
    val filledAt: Long,
    val odometerKm: Long,
    val litersMilli: Long,
    val totalPriceCents: Long,
    val fullTank: Boolean,
    val note: String = "",
    val energyType: String = "PETROL",
    val fuelGrade: String = "",
    val premiumFuel: Boolean = false,
    val fuelBrand: String = "",
    val isFree: Boolean = false,
    val levelBefore: Int? = null,
    val levelAfter: Int? = null,
    val durationMinutes: Int? = null,
    val place: String = "",
    val paymentMethod: String = "",
    val driverId: String = "",
    val receiptUri: String = ""
)