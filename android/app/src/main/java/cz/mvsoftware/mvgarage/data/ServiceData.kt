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
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertActions(actions: List<ServiceAction>)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertParts(parts: List<ServicePart>)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCustom(action: ServiceCustomAction)
    @Query("SELECT * FROM service_catalog_custom WHERE ownerAccount=:owner ORDER BY name")
    fun custom(owner: String): Flow<List<ServiceCustomAction>>
    @Query("SELECT * FROM service_catalog_custom WHERE ownerAccount=:owner ORDER BY name")
    suspend fun allCustom(owner: String): List<ServiceCustomAction>
}

data class ServiceDraftPart(val label: String, val amount: String, val priceCents: Long?)
data class ServiceDraftAction(val name: String, val priceCents: Long?,
    val manual: Boolean, val parts: List<ServiceDraftPart>)

val STANDARD_SERVICE_ACTIONS = listOf(
    "Výměna motorového oleje", "Výměna olejového filtru", "Výměna vzduchového filtru",
    "Výměna kabinového filtru", "Výměna palivového filtru", "Výměna rozvodů motoru",
    "Výměna převodového oleje", "Výměna spojky", "Výměna zapalovacích svíček",
    "Výměna brzdových destiček", "Výměna brzdových kotoučů", "Výměna brzdové kapaliny",
    "Výměna tlumičů", "Geometrie náprav", "Přezutí pneumatik", "Vyvážení kol",
    "Oprava defektu", "Výměna autobaterie", "Diagnostika závad",
    "Doplnění klimatizace", "Servis klimatizace", "Dezinfekce klimatizace",
    "Výměna chladicí kapaliny", "Výměna vodní pumpy", "STK", "Měření emisí",
    "Kontrola vozidla", "Oprava elektroinstalace", "Ostatní servisní úkon"
)
