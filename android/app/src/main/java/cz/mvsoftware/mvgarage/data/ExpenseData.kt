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

@Entity(tableName = "expense_lines",
    foreignKeys = [ForeignKey(entity = ExpenseEntry::class, parentColumns = ["id"],
        childColumns = ["expenseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("expenseId")])
data class ExpenseLine(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val expenseId: String,
    val category: String,
    val amountCents: Long,
    val position: Int
)

data class ExpenseWithLines(
    @Embedded val entry: ExpenseEntry,
    @Relation(parentColumn = "id", entityColumn = "expenseId")
    val lines: List<ExpenseLine>
)

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expense_entries WHERE vehicleId=:id ORDER BY occurredAt DESC")
    fun observe(id:String):Flow<List<ExpenseEntry>>
    @Transaction
    @Query("SELECT * FROM expense_entries WHERE vehicleId=:id ORDER BY occurredAt DESC")
    fun observeWithLines(id: String): Flow<List<ExpenseWithLines>>

    @Insert(onConflict=OnConflictStrategy.IGNORE)
    suspend fun insert(entry:ExpenseEntry)
    @Update
    suspend fun update(entry: ExpenseEntry): Int
    @Query("SELECT * FROM expense_entries WHERE id=:id LIMIT 1")
    suspend fun byId(id: String): ExpenseEntry?
    @Query("DELETE FROM expense_entries WHERE id=:id")
    suspend fun deleteById(id: String): Int
    @Query("DELETE FROM expense_lines WHERE expenseId=:id")
    suspend fun deleteLines(id: String)

    @Insert(onConflict=OnConflictStrategy.IGNORE)
    suspend fun insertLines(lines: List<ExpenseLine>)

    @Transaction
    suspend fun insertGrouped(entry: ExpenseEntry, lines: List<ExpenseLine>) {
        insert(entry)
        insertLines(lines)
    }
}
