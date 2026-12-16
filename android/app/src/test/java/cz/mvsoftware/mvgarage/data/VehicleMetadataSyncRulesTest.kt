package cz.mvsoftware.mvgarage.data

import org.junit.Assert.*
import org.junit.Test

class VehicleMetadataSyncRulesTest {
    private fun car() = VehicleEntity(id="car1",name="Auto",
        make="VW",model="Golf",odometerKm=10000,remoteVersion=12L,
        serverId="remote1",syncAccount="owner@example.test")

    @Test fun metadataComparisonIgnoresLocalPhotoAndEnergy() {
        val original=car()
        val photo=original.copy(photoPath="/local/vehicle.jpg",
            energyDirty=true,secondaryFuelType="LPG")
        assertTrue(metadataEqual(original,photo))
    }
    @Test fun odometerAndNameChangesAreSignificant() {
        val original=car()
        assertFalse(metadataEqual(original,original.copy(name="Nové jméno")))
        assertFalse(metadataEqual(original,original.copy(odometerKm=10001)))
    }
    @Test fun syncAccountIsSeparateFromGuestVehicle() {
        val guest=car().copy(serverId=null,syncAccount=null)
        assertFalse(guest.syncAccount=="owner@example.test")
    }

    @Test fun legacyNullVinIsRepairedWithoutLosingPendingEdits() {
        val original=car().copy(vin="null",detailsDirty=true,notes="local change")
        val repaired=repairLegacyVehicleVin(original)
        assertEquals(original.copy(vin=""),repaired)
        val valid=original.copy(vin="WVWZZZ1KZ6W123456")
        assertEquals(valid,repairLegacyVehicleVin(valid))
    }
}
