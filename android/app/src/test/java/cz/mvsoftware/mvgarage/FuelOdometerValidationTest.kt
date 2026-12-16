package cz.mvsoftware.mvgarage

import cz.mvsoftware.mvgarage.data.OdometerReference
import cz.mvsoftware.mvgarage.data.RecordSaveResult
import cz.mvsoftware.mvgarage.data.validateOdometerSequence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FuelOdometerValidationTest {
    private fun bound(km: Long, kind: String = "Tankování") =
        OdometerReference(km, 1_000L, kind)

    @Test
    fun rejectsKilometersLowerThanPreviousEntry() {
        assertEquals(RecordSaveResult.BelowPrevious(bound(126_500)),
            validateOdometerSequence(125_000, bound(126_500), null))
    }

    @Test
    fun rejectsKilometersHigherThanNextEntry() {
        assertEquals(RecordSaveResult.AboveNext(bound(126_500)),
            validateOdometerSequence(127_000, bound(120_000), bound(126_500)))
    }

    @Test
    fun rejectsFuelLowerThanPreviousService() {
        assertEquals(RecordSaveResult.BelowPrevious(bound(125_500, "Servis")),
            validateOdometerSequence(125_200, bound(125_500, "Servis"), null))
    }

    @Test
    fun rejectsServiceHigherThanLaterExpense() {
        assertEquals(RecordSaveResult.AboveNext(bound(126_000, "Výdaj")),
            validateOdometerSequence(127_000, null, bound(126_000, "Výdaj")))
    }

    @Test
    fun historicalEntryBetweenNeighborsIsValid() {
        assertNull(validateOdometerSequence(125_000, bound(120_000), bound(130_000)))
    }

    @Test
    fun matchingOdometerIsValid() {
        assertNull(validateOdometerSequence(125_000, bound(125_000), bound(125_000)))
    }

    @Test
    fun firstEntryWithoutNeighborsIsValid() {
        assertNull(validateOdometerSequence(42_000, null, null))
    }

    @Test
    fun optionalOdometerIsValid() {
        assertNull(validateOdometerSequence(null, bound(10_000), bound(20_000)))
    }

    @Test
    fun negativeOdometerIsRejected() {
        assertEquals(RecordSaveResult.InvalidValues,
            validateOdometerSequence(-1, null, null))
    }
}
