package cz.mvsoftware.mvgarage.data

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ServiceReminderRulesTest {
    private fun at(day: Int) = LocalDate.of(2026,12,day)
        .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun upcomingDateMakesReminderDueSoon() {
        val r=ServiceReminder(vehicleId="v",title="STK",dueAt=at(20),
            remindDaysBefore=7)
        assertTrue(reminderIsDueSoon(r,0,at(15)))
        assertFalse(reminderIsDueSoon(r,0,at(1)))
    }

    @Test fun mileageTriggerDoesNotRequireDate() {
        val r=ServiceReminder(vehicleId="v",title="Olej",
            dueOdometerKm=10500,remindKmBefore=500)
        assertTrue(reminderIsDueSoon(r,10000,at(15)))
        assertFalse(reminderIsDueSoon(r,9999,at(15)))
    }

    @Test fun completionAdvancesConfiguredIntervalsAndResetNotificationKey() {
        val r=ServiceReminder(vehicleId="v",title="Olej",
            dueAt=at(10),dueOdometerKm=10000,repeatMonths=6,repeatKm=10000,
            lastNotificationKey="old")
        val next=nextReminderAfterCompletion(r,11000,at(15))
        assertEquals("ACTIVE",next.status)
        assertEquals(21000L,next.dueOdometerKm)
        assertEquals("",next.lastNotificationKey)
        assertTrue(next.dueAt!! > at(15))
    }

    @Test fun oneOffReminderBecomesCompletedAndIsNotNotified() {
        val r=ServiceReminder(vehicleId="v",title="STK",dueAt=at(10))
        val next=nextReminderAfterCompletion(r,10000,at(15))
        assertEquals("COMPLETED",next.status)
        assertFalse(reminderIsDueSoon(next,10000,at(15)))
    }
}
