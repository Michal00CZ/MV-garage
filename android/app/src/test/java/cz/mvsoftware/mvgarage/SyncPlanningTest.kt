package cz.mvsoftware.mvgarage

import cz.mvsoftware.mvgarage.data.VehicleEntity
import cz.mvsoftware.mvgarage.data.ServiceEvent
import cz.mvsoftware.mvgarage.data.ServiceWithActions
import org.junit.Assert.*
import org.junit.Test

class SyncPlanningTest {
    private fun car(id: String, account: String? = null, serverId: String? = null) =
        VehicleEntity(id=id,name=id,syncAccount=account,serverId=serverId)
    private fun remote(localId: String?) = RemoteVehicle(
        serverId="remote1",localId=localId,name="Auto",make="VW",model="Golf",
        year=null,vin="",plate="",kilometers=10000,engine="",fuel="PETROL",
        notes="",isPrimary=true,canInteract=true,version=3L
    )

    @Test fun onlyGuestOrMatchingAccountCanBeImported() {
        val cars=listOf(car("guest"),car("mine","a@example.test"),
            car("other","b@example.test"),car("linked","a@example.test","remote2"))
        val pending=pendingVehicleImports(cars,emptyList(),"a@example.test")
        assertEquals(listOf("guest","mine"),pending.map { it.id })
    }

    @Test fun alreadyImportedLocalUuidIsNotImportedTwice() {
        val local=listOf(car("guest"))
        assertTrue(pendingVehicleImports(local,listOf(remote("guest")),"user@example.test").isEmpty())
    }

    @Test fun unrelatedServerVehiclesDoNotHidePendingLocalRecords() {
        val local=listOf(car("guest"))
        assertEquals(1,pendingVehicleImports(local,listOf(remote("other")),"user@example.test").size)
    }

    private fun service(id: String, vehicle: String, owner: String = "") =
        ServiceWithActions(ServiceEvent(id=id, vehicleId=vehicle, performedAt=0L,
            odometerKm=100L, place="", note="", ownerAccount=owner), emptyList())

    @Test fun servicePlanDoesNotSilentlyDropUnlinkedActiveRecords() {
        val cars=listOf(car("linked","a","server"),car("guest"),car("locked","a","locked-server").copy(canInteract=false),
            car("other","b","other-server"))
        val records=listOf(service("mine","linked","a"),service("offline","guest"),
            service("locked","locked","a"),service("other","other","b"),
            service("wrong-owner","linked","b"),service("guest-linked","linked"))
        val plan=planServiceUploads(cars,records,"a")
        assertEquals(listOf("mine","guest-linked"),plan.entries.map { it.event.id })
        assertEquals(1,plan.unlinkedCount)
        assertEquals(1,plan.ownerMismatchCount)
        assertEquals(1,plan.lockedCount)
        assertEquals(5,plan.localCount)
    }

    @Test fun reconnectOnlyTriggersOnActualValidatedTransition() {
        val tracker=ReconnectTracker<String>()
        assertFalse(tracker.changed("wifi",false))
        assertTrue(tracker.changed("wifi",true))
        assertFalse(tracker.changed("wifi",true))
        tracker.lost("old-network")
        assertFalse(tracker.changed("wifi",true))
        tracker.lost("wifi")
        assertTrue(tracker.changed("wifi",true))
        assertTrue(tracker.changed("mobile",true))
        tracker.lost("wifi")
        assertFalse(tracker.changed("mobile",true))
    }
}
