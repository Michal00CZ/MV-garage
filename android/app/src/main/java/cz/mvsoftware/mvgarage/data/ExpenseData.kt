package cz.mvsoftware.mvgarage.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Entity(tableName="expense_entries",
    foreignKeys=[ForeignKey(entity=VehicleEntity::class,parentColumns=["id"],childColumns=["vehicleId"],onDelete=ForeignKey.CASCADE)],
    indices=[Index("vehicleId")])
data class ExpenseEntry(
    @PrimaryKey val id:String=UUID.randomUUID().toString(),
    val vehicleId:String,
    val occurredAt:Long,
    val odometerKm:Long?,
    val category:String,
    val amountCents:Long,
    val place:String,
    val driver:String,
    val note:String
)

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expense_entries WHERE vehicleId=:id ORDER BY occurredAt DESC")
    fun observe(id:String):Flow<List<ExpenseEntry>>
    @Insert(onConflict=OnConflictStrategy.IGNORE)
    suspend fun insert(entry:ExpenseEntry)
}
