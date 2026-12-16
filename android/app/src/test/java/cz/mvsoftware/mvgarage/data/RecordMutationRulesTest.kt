package cz.mvsoftware.mvgarage.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordMutationRulesTest {
    @Test
    fun guestAndLocalVehiclesAllowEveryRecordType() {
        for (kind in listOf("FUEL", "SERVICE", "EXPENSE", "INCOME")) {
            assertTrue(supportsLocalRecordMutation(null, kind))
        }
    }

    @Test
    fun serverBackedFuelAndServiceAreProtectedFromLocalDestructiveEdits() {
        assertFalse(supportsLocalRecordMutation("remote-id", "FUEL"))
        assertFalse(supportsLocalRecordMutation("remote-id", "SERVICE"))
    }

    @Test
    fun financialRecordsRemainLocallyEditableForRegisteredVehicle() {
        assertTrue(supportsLocalRecordMutation("remote-id", "EXPENSE"))
        assertTrue(supportsLocalRecordMutation("remote-id", "INCOME"))
    }
}
