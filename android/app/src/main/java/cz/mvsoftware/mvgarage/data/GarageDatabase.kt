package cz.mvsoftware.mvgarage.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [VehicleEntity::class], version = 2, exportSchema = false)
abstract class GarageDatabase : RoomDatabase() {
    abstract fun vehicleDao(): VehicleDao

    companion object {
        /** Non-destructive upgrade of all previously saved version-1 vehicles. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vehicles ADD COLUMN licensePlate TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE vehicles ADD COLUMN vin TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE vehicles ADD COLUMN productionYear INTEGER")
                db.execSQL("ALTER TABLE vehicles ADD COLUMN engine TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE vehicles ADD COLUMN fuelType TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE vehicles ADD COLUMN notes TEXT NOT NULL DEFAULT ''")
            }
        }
    }
}
