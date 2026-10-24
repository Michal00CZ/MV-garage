package cz.mvsoftware.mvgarage.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/** Local catalog; EXPENSE and INCOME names are independent. */
@Entity(
    tableName = "record_categories_custom",
    indices = [Index(value = ["kind", "name"], unique = true)]
)
data class RecordCustomCategory(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val kind: String,
    val name: String
)

@Dao
interface RecordCategoryDao {
    @Query("SELECT * FROM record_categories_custom WHERE kind = :kind ORDER BY name COLLATE NOCASE")
    fun observe(kind: String): Flow<List<RecordCustomCategory>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(category: RecordCustomCategory): Long
}
