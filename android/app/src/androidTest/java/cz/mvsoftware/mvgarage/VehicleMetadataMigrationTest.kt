package cz.mvsoftware.mvgarage

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.mvsoftware.mvgarage.data.GarageDatabase
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Runs the real 12→13 migration against a SQLite database containing vehicle data. */
@RunWith(AndroidJUnit4::class)
class VehicleMetadataMigrationTest {
    @Test
    fun migrationAddsDirtyFlagsWithoutDeletingVehicles() {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val databaseName="migration-12-13-test.db"
        context.deleteDatabase(databaseName)
        val helper=FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(databaseName)
                .callback(object : SupportSQLiteOpenHelper.Callback(12) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE vehicles ("+
                            "id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL)")
                        db.execSQL("INSERT INTO vehicles(id,name) VALUES ('v1','Původní auto')")
                    }
                    override fun onUpgrade(
                        db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                }).build()
        )
        try {
            val db=helper.writableDatabase
            GarageDatabase.MIGRATION_12_13.migrate(db)
            db.query("SELECT name,detailsDirty,remoteVersion FROM vehicles WHERE id='v1'")
                .use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals("Původní auto",cursor.getString(0))
                    assertEquals(0,cursor.getInt(1))
                    assertEquals(0L,cursor.getLong(2))
                }
        } finally {
            helper.close()
            context.deleteDatabase(databaseName)
        }
    }
}
