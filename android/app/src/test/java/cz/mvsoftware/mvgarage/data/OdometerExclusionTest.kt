package cz.mvsoftware.mvgarage.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OdometerExclusionTest {
    @Test
    fun editingForwardsIdentityOfTheRecordBeingEdited() = runBlocking {
        val exclusions = mutableListOf<Pair<String, String>>()
        val dao = object : OdometerDao {
            override suspend fun previous(
                vehicleId: String, timestamp: Long, excludedKind: String, excludedId: String
            ): OdometerReference? {
                exclusions += excludedKind to excludedId
                return OdometerReference(100, 1_000L, "Tankování")
            }
            override suspend fun next(
                vehicleId: String, timestamp: Long, excludedKind: String, excludedId: String
            ): OdometerReference? {
                exclusions += excludedKind to excludedId
                return OdometerReference(200, 3_000L, "Servis")
            }
        }
        assertNull(OdometerValidator(dao).check("car-id", 2_000L, 150L, "FUEL", "fuel-id"))
        assertEquals(listOf("FUEL" to "fuel-id", "FUEL" to "fuel-id"), exclusions)
    }

    @Test
    fun editingStillRejectsInconsistentOdometer() = runBlocking {
        val dao = object : OdometerDao {
            override suspend fun previous(
                vehicleId: String, timestamp: Long, excludedKind: String, excludedId: String
            ): OdometerReference? = OdometerReference(220, 1_000L, "Výdaj")
            override suspend fun next(
                vehicleId: String, timestamp: Long, excludedKind: String, excludedId: String
            ): OdometerReference? = null
        }
        assertEquals(
            RecordSaveResult.BelowPrevious(OdometerReference(220, 1_000L, "Výdaj")),
            OdometerValidator(dao).check("car-id", 2_000L, 150L, "SERVICE", "service-id")
        )
    }
}
