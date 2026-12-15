package cz.mvsoftware.mvgarage.data

import org.junit.Assert.*
import org.junit.Test

class ReminderFormValidationTest {
    private fun parse(date: String = "", km: String = "",
        months: String = "", repeatKm: String = "",
        days: String = "7", before: String = "500", title: String = "Výměna oleje") =
        parseReminderForm(title,date,km,months,repeatKm,days,before)

    @Test fun mileageOnlyWithNoDateIsValid() {
        val result = parse(km="10 500")
        assertTrue(result is ReminderFormResult.Valid)
        val fields=(result as ReminderFormResult.Valid).fields
        assertNull(fields.dueAt)
        assertEquals(10500L,fields.dueOdometerKm)
    }
    @Test fun dateOnlyWithNoKilometersIsValid() {
        val result=parse(date="20.12.2026")
        assertTrue(result is ReminderFormResult.Valid)
        val fields=(result as ReminderFormResult.Valid).fields
        assertNotNull(fields.dueAt)
        assertNull(fields.dueOdometerKm)
    }
    @Test fun neitherDateNorKilometersIsInvalidWithClearMessage() {
        val result=parse()
        assertTrue(result is ReminderFormResult.Invalid)
        assertTrue((result as ReminderFormResult.Invalid).message.contains("datum nebo"))
    }
    @Test fun optionalWarningThresholdsCanBeEmpty() {
        val result=parse(km="20000",days="",before="")
        assertTrue(result is ReminderFormResult.Valid)
        val fields=(result as ReminderFormResult.Valid).fields
        assertEquals(7,fields.remindDaysBefore)
        assertEquals(500L,fields.remindKmBefore)
    }
    @Test fun repeatMonthsDoesNotRequireInitialDate() {
        val result=parse(km="11 000",months="6")
        assertTrue(result is ReminderFormResult.Valid)
    }
    @Test fun repeatKmDoesNotRequireInitialOdometer() {
        val result=parse(date="2026-12-20",repeatKm="10 000")
        assertTrue(result is ReminderFormResult.Valid)
    }
    @Test fun invalidDateHasSpecificError() {
        val result=parse(date="2026-22-99",km="10500")
        assertTrue(result is ReminderFormResult.Invalid)
        assertTrue((result as ReminderFormResult.Invalid).message.contains("datum"))
    }
    @Test fun unicodeTitleIsPreserved() {
        val result=parse(km="11000", title="Přezutí pneumatik – Žluťoučký kůň")
        assertTrue(result is ReminderFormResult.Valid)
    }
}
