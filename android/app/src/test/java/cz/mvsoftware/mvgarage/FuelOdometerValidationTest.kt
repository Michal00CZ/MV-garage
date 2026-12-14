package cz.mvsoftware.mvgarage

import cz.mvsoftware.mvgarage.data.FuelSaveResult
import cz.mvsoftware.mvgarage.data.validateFuelOdometerSequence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FuelOdometerValidationTest {
    @Test
    fun rejectsKilometersLowerThanPreviousEntry() {
        assertEquals(
            FuelSaveResult.BelowPrevious(126_500),
            validateFuelOdometerSequence(125_000, 126_500, null)
        )
    }

    @Test
    fun rejectsKilometersHigherThanNextEntry() {
        assertEquals(
            FuelSaveResult.AboveNext(126_500),
            validateFuelOdometerSequence(127_000, 120_000, 126_500)
        )
    }

    @Test
    fun allowsHistoricalEntryBetweenItsNeighbors() {
        assertNull(validateFuelOdometerSequence(125_000, 120_000, 130_000))
    }

    @Test
    fun allowsMatchingOdometerValues() {
        assertNull(validateFuelOdometerSequence(125_000, 125_000, 125_000))
    }

    @Test
    fun allowsFirstEntryWithoutNeighbors() {
        assertNull(validateFuelOdometerSequence(42_000, null, null))
    }
}
