package cz.mvsoftware.mvgarage.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [VehicleEntity::class, FuelEntry::class, ServiceEvent::class, ServiceAction::class, ServicePart::class, ServiceCustomAction::class, ExpenseEntry::class, ExpenseLine::class, IncomeEntry::class, RecordCustomCategory::class, VehicleDocument::class, ServiceReminder::class], version = GarageDatabase.SCHEMA_VERSION, exportSchema = false)
abstract class GarageDatabase : RoomDatabase() {
    abstract fun vehicleDao(): VehicleDao
    abstract fun fuelDao(): FuelDao
    abstract fun serviceDao(): ServiceDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun incomeDao(): IncomeDao
    abstract fun recordCategoryDao(): RecordCategoryDao
    abstract fun odometerDao(): OdometerDao
    abstract fun documentDao(): VehicleDocumentDao
    abstract fun reminderDao(): ServiceReminderDao

    companion object {
        const val SCHEMA_VERSION = 13

        /** Complete ordered chain for opening pre-existing installations. */
        val ALL_MIGRATIONS by lazy {
            arrayOf(
                MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
                MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10,
                MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13
            )
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vehicles ADD COLUMN detailsDirty INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE vehicles ADD COLUMN remoteVersion INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS vehicle_documents (
                    id TEXT NOT NULL PRIMARY KEY, vehicleId TEXT NOT NULL,
                    title TEXT NOT NULL, category TEXT NOT NULL,
                    filePath TEXT NOT NULL, originalName TEXT NOT NULL,
                    mimeType TEXT NOT NULL, byteSize INTEGER NOT NULL,
                    createdAt INTEGER NOT NULL,
                    FOREIGN KEY(vehicleId) REFERENCES vehicles(id)
                    ON UPDATE NO ACTION ON DELETE CASCADE
                )""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vehicle_documents_vehicleId ON vehicle_documents(vehicleId)")
                db.execSQL("""CREATE TABLE IF NOT EXISTS service_reminders (
                    id TEXT NOT NULL PRIMARY KEY, vehicleId TEXT NOT NULL,
                    title TEXT NOT NULL, category TEXT NOT NULL,
                    dueAt INTEGER, dueOdometerKm INTEGER, repeatMonths INTEGER,
                    repeatKm INTEGER, remindDaysBefore INTEGER NOT NULL,
                    remindKmBefore INTEGER NOT NULL, status TEXT NOT NULL,
                    lastNotificationKey TEXT NOT NULL, createdAt INTEGER NOT NULL,
                    FOREIGN KEY(vehicleId) REFERENCES vehicles(id)
                    ON UPDATE NO ACTION ON DELETE CASCADE
                )""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_service_reminders_vehicleId ON service_reminders(vehicleId)")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vehicles ADD COLUMN photoPath TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS record_categories_custom (id TEXT NOT NULL PRIMARY KEY, kind TEXT NOT NULL, name TEXT NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_record_categories_custom_kind_name ON record_categories_custom(kind, name)")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS income_entries (id TEXT NOT NULL PRIMARY KEY, vehicleId TEXT NOT NULL, occurredAt INTEGER NOT NULL, odometerKm INTEGER, category TEXT NOT NULL, amountCents INTEGER NOT NULL, source TEXT NOT NULL, note TEXT NOT NULL, FOREIGN KEY(vehicleId) REFERENCES vehicles(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_income_entries_vehicleId ON income_entries(vehicleId)")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS expense_lines (id TEXT NOT NULL PRIMARY KEY, expenseId TEXT NOT NULL, category TEXT NOT NULL, amountCents INTEGER NOT NULL, position INTEGER NOT NULL, FOREIGN KEY(expenseId) REFERENCES expense_entries(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_expense_lines_expenseId ON expense_lines(expenseId)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS expense_entries (id TEXT NOT NULL PRIMARY KEY, vehicleId TEXT NOT NULL, occurredAt INTEGER NOT NULL, odometerKm INTEGER, category TEXT NOT NULL, amountCents INTEGER NOT NULL, place TEXT NOT NULL, driver TEXT NOT NULL, note TEXT NOT NULL, FOREIGN KEY(vehicleId) REFERENCES vehicles(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_expense_entries_vehicleId ON expense_entries(vehicleId)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS service_events (id TEXT NOT NULL PRIMARY KEY, vehicleId TEXT NOT NULL, performedAt INTEGER NOT NULL, odometerKm INTEGER NOT NULL, place TEXT NOT NULL, note TEXT NOT NULL, ownerAccount TEXT NOT NULL, FOREIGN KEY(vehicleId) REFERENCES vehicles(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_service_events_vehicleId ON service_events(vehicleId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS service_actions (id TEXT NOT NULL PRIMARY KEY, eventId TEXT NOT NULL, catalogName TEXT NOT NULL, finalPriceCents INTEGER, manualPrice INTEGER NOT NULL, position INTEGER NOT NULL, FOREIGN KEY(eventId) REFERENCES service_events(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_service_actions_eventId ON service_actions(eventId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS service_parts (id TEXT NOT NULL PRIMARY KEY, actionId TEXT NOT NULL, label TEXT NOT NULL, amount TEXT NOT NULL, priceCents INTEGER, position INTEGER NOT NULL, FOREIGN KEY(actionId) REFERENCES service_actions(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_service_parts_actionId ON service_parts(actionId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS service_catalog_custom (id TEXT NOT NULL PRIMARY KEY, ownerAccount TEXT NOT NULL, name TEXT NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_service_catalog_custom_ownerAccount_name ON service_catalog_custom(ownerAccount, name)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    "ALTER TABLE vehicles ADD COLUMN secondaryFuelType TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE vehicles ADD COLUMN primaryCapacityMilli INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE vehicles ADD COLUMN secondaryCapacityMilli INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE vehicles ADD COLUMN primaryRangeKm INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE vehicles ADD COLUMN secondaryRangeKm INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE vehicles ADD COLUMN energyDirty INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE fuel_entries ADD COLUMN energyType TEXT NOT NULL DEFAULT 'PETROL'",
                    "ALTER TABLE fuel_entries ADD COLUMN fuelGrade TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE fuel_entries ADD COLUMN premiumFuel INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE fuel_entries ADD COLUMN fuelBrand TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE fuel_entries ADD COLUMN isFree INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE fuel_entries ADD COLUMN levelBefore INTEGER",
                    "ALTER TABLE fuel_entries ADD COLUMN levelAfter INTEGER",
                    "ALTER TABLE fuel_entries ADD COLUMN durationMinutes INTEGER",
                    "ALTER TABLE fuel_entries ADD COLUMN place TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE fuel_entries ADD COLUMN paymentMethod TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE fuel_entries ADD COLUMN driverId TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE fuel_entries ADD COLUMN receiptUri TEXT NOT NULL DEFAULT ''"
                ).forEach(db::execSQL)
            }
        }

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
