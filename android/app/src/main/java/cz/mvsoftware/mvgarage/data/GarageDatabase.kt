package cz.mvsoftware.mvgarage.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [VehicleEntity::class, FuelEntry::class], version = 4, exportSchema = false)
abstract class GarageDatabase : RoomDatabase() {
    abstract fun vehicleDao(): VehicleDao
    abstract fun fuelDao(): FuelDao

    companion object {
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vehicles ADD COLUMN serverId TEXT")
                db.execSQL("ALTER TABLE vehicles ADD COLUMN syncAccount TEXT")
                db.execSQL("ALTER TABLE vehicles ADD COLUMN canInteract INTEGER NOT NULL DEFAULT 1")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS fuel_entries (
                    id TEXT NOT NULL PRIMARY KEY,
                    vehicleId TEXT NOT NULL,
                    filledAt INTEGER NOT NULL,
                    odometerKm INTEGER NOT NULL,
                    litersMilli INTEGER NOT NULL,
                    totalPriceCents INTEGER NOT NULL,
                    fullTank INTEGER NOT NULL,
                    note TEXT NOT NULL,
                    FOREIGN KEY(vehicleId) REFERENCES vehicles(id)
                      ON UPDATE NO ACTION ON DELETE CASCADE
                )""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_fuel_entries_vehicleId ON fuel_entries(vehicleId)")
            }
        }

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
