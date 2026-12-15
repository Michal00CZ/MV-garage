package cz.mvsoftware.mvgarage.data

import cz.mvsoftware.mvgarage.RemoteVehicle
import org.junit.Assert.*
import org.junit.Test

class RemoteMetadataComparisonTest {
    private val remote=RemoteVehicle("server","local","Golf","VW","7",
        2019,"","1AB1234",22222,"1.5 TSI","PETROL","Poznámka",true,true,10)
    private fun local()=VehicleEntity(id="local",serverId="server",
        syncAccount="user@example.test",name="Golf",make="VW",
        model="7",productionYear=2019,licensePlate="1AB1234",
        odometerKm=22222,engine="1.5 TSI",fuelType="PETROL",
        notes="Poznámka",detailsDirty=true,remoteVersion=9)

    @Test fun matchingServerPayloadMayClearPendingUpdate() {
        assertTrue(metadataMatchesRemote(local(),remote))
    }

    @Test fun differentServerPayloadMustNotOverwriteLocalPendingEdits() {
        assertFalse(metadataMatchesRemote(local().copy(name="Moje Golf"),remote))
        assertFalse(metadataMatchesRemote(local().copy(odometerKm=22300),remote))
    }
}
