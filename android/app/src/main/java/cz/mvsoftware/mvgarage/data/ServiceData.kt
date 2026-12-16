package cz.mvsoftware.mvgarage.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Entity(tableName = "service_events", foreignKeys = [ForeignKey(entity = VehicleEntity::class,
    parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")])
data class ServiceEvent(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val vehicleId: String,
    val performedAt: Long,
    val odometerKm: Long,
    val place: String,
    val note: String,
    val ownerAccount: String = ""
)

@Entity(tableName = "service_actions", indices = [Index("eventId")],
    foreignKeys = [ForeignKey(entity = ServiceEvent::class, parentColumns = ["id"],
        childColumns = ["eventId"], onDelete = ForeignKey.CASCADE)])
data class ServiceAction(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val eventId: String,
    val catalogName: String,
    val finalPriceCents: Long?,
    val manualPrice: Boolean,
    val position: Int
)

@Entity(tableName = "service_parts", indices = [Index("actionId")],
    foreignKeys = [ForeignKey(entity = ServiceAction::class, parentColumns = ["id"],
        childColumns = ["actionId"], onDelete = ForeignKey.CASCADE)])
data class ServicePart(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val actionId: String,
    val label: String,
    val amount: String = "",
    val priceCents: Long?,
    val position: Int
)

@Entity(tableName = "service_catalog_custom", indices = [Index(value = ["ownerAccount","name"], unique = true)])
data class ServiceCustomAction(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val ownerAccount: String,
    val name: String
)

data class ServiceWithActions(
    @Embedded val event: ServiceEvent,
    @Relation(parentColumn = "id", entityColumn = "eventId", entity = ServiceAction::class)
    val actions: List<ActionWithParts>
)
data class ActionWithParts(
    @Embedded val action: ServiceAction,
    @Relation(parentColumn = "id", entityColumn = "actionId")
    val parts: List<ServicePart>
)

@Dao
interface ServiceDao {
    @Transaction
    @Query("SELECT * FROM service_events WHERE vehicleId=:id ORDER BY performedAt DESC")
    fun observe(id: String): Flow<List<ServiceWithActions>>

    @Query("SELECT * FROM service_events ORDER BY performedAt ASC")
    suspend fun allEvents(): List<ServiceEvent>
    @Query("SELECT * FROM service_actions ORDER BY position")
    suspend fun allActions(): List<ServiceAction>
    @Query("SELECT * FROM service_parts ORDER BY position")
    suspend fun allParts(): List<ServicePart>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEvent(event: ServiceEvent)
    @Update
    suspend fun updateEvent(event: ServiceEvent): Int
    @Query("SELECT * FROM service_events WHERE id=:id LIMIT 1")
    suspend fun eventById(id: String): ServiceEvent?
    @Query("DELETE FROM service_events WHERE id=:id")
    suspend fun deleteEvent(id: String): Int
    @Query("DELETE FROM service_actions WHERE eventId=:id")
    suspend fun deleteActions(id: String)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertActions(actions: List<ServiceAction>)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertParts(parts: List<ServicePart>)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCustom(action: ServiceCustomAction)
    @Query("DELETE FROM service_catalog_custom WHERE ownerAccount = '' AND name IN (SELECT name FROM service_catalog_custom WHERE ownerAccount = :owner)")
    suspend fun removeGuestDuplicates(owner: String)
    @Query("UPDATE service_catalog_custom SET ownerAccount = :owner WHERE ownerAccount = ''")
    suspend fun claimGuestActions(owner: String)
    @Query("SELECT * FROM service_catalog_custom WHERE ownerAccount=:owner ORDER BY name")
    fun custom(owner: String): Flow<List<ServiceCustomAction>>
    @Query("SELECT * FROM service_catalog_custom WHERE ownerAccount=:owner ORDER BY name")
    suspend fun allCustom(owner: String): List<ServiceCustomAction>
}

data class ServiceDraftPart(val label: String, val amount: String, val priceCents: Long?)
data class ServiceDraftAction(val name: String, val priceCents: Long?,
    val manual: Boolean, val parts: List<ServiceDraftPart>)

val STANDARD_SERVICE_ACTIONS = listOf(
    "Výměna oleje v motoru",
    "Doplnění oleje do motoru",
    "Výměna oleje v převodovce",
    "Výměna oleje v rozvodovce",
    "Výměna oleje v diferenciálu",
    "Výměna chladicí kapaliny",
    "Doplnění chladicí kapaliny",
    "Rozvody",
    "Výměna zapalovacích svíček",
    "Výměna žhavících svíček",
    "Spojka",
    "Servis brzd",
    "Servis klimatizace",
    "Pneuservis",
    "Výměna olejového filtru",
    "Výměna vzduchového filtru",
    "Výměna kabinového filtru",
    "Výměna palivového filtru",
    "Výměna tlumičů",
    "Geometrie náprav",
    "Výměna autobaterie",
    "Diagnostika závad",
    "Oprava elektroinstalace",
    "Kontrola vozidla",
    "Ostatní servisní úkon"
)
