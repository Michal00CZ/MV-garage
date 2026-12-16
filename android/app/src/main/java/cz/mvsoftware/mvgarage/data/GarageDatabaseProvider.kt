package cz.mvsoftware.mvgarage.data

import android.content.Context
import androidx.room.Room

object GarageDatabaseProvider {
    @Volatile private var instance: GarageDatabase? = null
    fun open(context: Context): GarageDatabase =
        instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext,GarageDatabase::class.java,
                "mvgarage.db")
                .addMigrations(*GarageDatabase.ALL_MIGRATIONS).build().also { instance = it }
        }
}
