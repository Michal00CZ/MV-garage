package cz.mvsoftware.mvgarage

import cz.mvsoftware.mvgarage.data.VehicleEntity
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
}
