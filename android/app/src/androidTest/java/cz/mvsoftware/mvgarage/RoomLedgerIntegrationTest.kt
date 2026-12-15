package cz.mvsoftware.mvgarage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.mvsoftware.mvgarage.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomLedgerIntegrationTest {
    @Test
    fun deletingLocalVehicleCascadesFuelDocumentsAndReminders() = runBlocking {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val database=Room.inMemoryDatabaseBuilder(context,GarageDatabase::class.java).build()
        try {
            val vehicle=VehicleEntity(id="test-vehicle",name="Testovací auto")
            database.vehicleDao().insert(vehicle)
            database.fuelDao().insert(FuelEntry(id="test-fuel",vehicleId=vehicle.id,
                filledAt=1000,odometerKm=20000,litersMilli=10000,
                totalPriceCents=45000,fullTank=true))
            database.documentDao().insert(VehicleDocument(id="test-document",
                vehicleId=vehicle.id,title="STK",category="Dokument",
                filePath="/private/document.pdf",originalName="document.pdf",
                mimeType="application/pdf",byteSize=99))
            database.reminderDao().insert(ServiceReminder(id="test-reminder",
                vehicleId=vehicle.id,title="Olej",dueOdometerKm=22000))
            assertEquals(1,database.fuelDao().all().size)
            assertEquals(1,database.documentDao().byVehicle(vehicle.id).size)
            assertEquals(1,database.reminderDao().active().size)

            assertEquals(1,database.vehicleDao().deleteById(vehicle.id))
            assertNull(database.vehicleDao().getById(vehicle.id))
            assertTrue(database.fuelDao().all().isEmpty())
            assertTrue(database.documentDao().byVehicle(vehicle.id).isEmpty())
            assertTrue(database.reminderDao().active().isEmpty())
        } finally { database.close() }
    }

    @Test
    fun financialAndServiceRecordsPersistInRoom() = runBlocking {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val database=Room.inMemoryDatabaseBuilder(context,GarageDatabase::class.java).build()
        try {
            database.vehicleDao().insert(VehicleEntity(id="v",name="Auto"))
            database.incomeDao().insert(IncomeEntry(id="i",vehicleId="v",
                occurredAt=1000,odometerKm=10000,category="Příjem",
                amountCents=10000,source="Test",note=""))
            database.expenseDao().insert(ExpenseEntry(id="e",vehicleId="v",
                occurredAt=1100,odometerKm=10001,category="Parkování",
                amountCents=5000,place="",driver="",note=""))
            database.serviceDao().insertEvent(ServiceEvent(id="s",vehicleId="v",
                performedAt=1200,odometerKm=10002,place="",note=""))
            assertEquals(1,database.incomeDao().observe("v").first().size)
            assertEquals(1,database.expenseDao().observe("v").first().size)
            assertEquals(1,database.serviceDao().observe("v").first().size)
        } finally { database.close() }
    }
    @Test
    fun offlineVehicleEditsSurviveRefreshUntilUserResolvesConflict() = runBlocking {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val database=Room.inMemoryDatabaseBuilder(context,GarageDatabase::class.java).build()
        try {
            val account="owner@example.test"
            val local=VehicleEntity(id="car1",name="Lokální název",
                make="VW",model="Golf",serverId="server1",syncAccount=account,
                detailsDirty=true,remoteVersion=3L,odometerKm=10000)
            database.vehicleDao().insert(local)
            val remote=RemoteVehicle(serverId="server1",localId="car1",
                name="Serverový název",make="VW",model="Golf",
                year=null,vin="",plate="",kilometers=9000,
                engine="",fuel="",notes="",isPrimary=true,canInteract=true,
                version=4L)
            val repository=VehicleRepository(database,database.vehicleDao())

            // Never silently overwrite offline modifications from another device.
            repository.mergeRemote(account,listOf(remote))
            val preserved=database.vehicleDao().getById(local.id)!!
            assertEquals("Lokální název",preserved.name)
            assertTrue(preserved.detailsDirty)
            assertEquals(3L,preserved.remoteVersion)

            // Explicitly choosing local data rebases to the current server version.
            assertTrue(repository.resolveMetadataConflict(account,remote,true))
            val keep=database.vehicleDao().getById(local.id)!!
            assertEquals("Lokální název",keep.name)
            assertTrue(keep.detailsDirty)
            assertEquals(4L,keep.remoteVersion)

            // Explicit server choice clears the queue and restores remote metadata.
            assertTrue(repository.resolveMetadataConflict(account,remote,false))
            val server=database.vehicleDao().getById(local.id)!!
            assertEquals("Serverový název",server.name)
            assertFalse(server.detailsDirty)
            assertEquals(9000L,server.odometerKm)
        } finally { database.close() }
    }

}
