package cz.mvsoftware.mvgarage.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GarageMigrationRegistryTest {
    @Test
    fun migrationChainCoversEverySupportedUpgradeToCurrentVersion() {
        val migrations = GarageDatabase.ALL_MIGRATIONS.toList()
        assertEquals(GarageDatabase.SCHEMA_VERSION - 1, migrations.size)
        val sorted = migrations.sortedBy { it.startVersion }
        sorted.forEachIndexed { index, migration ->
            assertEquals("Migration start", index + 1, migration.startVersion)
            assertEquals("Migration end", index + 2, migration.endVersion)
        }
        assertEquals(GarageDatabase.SCHEMA_VERSION, sorted.last().endVersion)
    }
}
