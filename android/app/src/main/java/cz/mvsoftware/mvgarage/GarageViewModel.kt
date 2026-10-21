package cz.mvsoftware.mvgarage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import cz.mvsoftware.mvgarage.data.VehicleRepository
import cz.mvsoftware.mvgarage.data.FuelRepository
import cz.mvsoftware.mvgarage.data.FuelEntry
import cz.mvsoftware.mvgarage.data.FuelDetails
import cz.mvsoftware.mvgarage.data.ServiceRepository
import cz.mvsoftware.mvgarage.data.ServiceDraftAction
import cz.mvsoftware.mvgarage.data.EnergySetup
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class GarageViewModel(private val repository: VehicleRepository, private val fuel: FuelRepository, private val service: ServiceRepository) : ViewModel() {
    private val activeAccount = MutableStateFlow<String?>(null)
    val vehicles = combine(repository.vehicles, activeAccount) { all, account ->
        all.filter { it.syncAccount == null || (account != null && it.syncAccount == account) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun setVisibleAccount(email: String?) {
        activeAccount.value = email
    }
    fun observeVehicle(id: String) = repository.observeVehicle(id)
    suspend fun syncSnapshot() = repository.snapshot()
    suspend fun acceptRemote(account: String, remote: List<RemoteVehicle>) = repository.mergeRemote(account, remote)
    suspend fun acceptRemoteEnergy(account: String, sources: List<RemoteEnergySource>) =
        repository.mergeEnergy(account, sources)
    suspend fun energySynced(id: String) = repository.markEnergySynced(id)
    suspend fun primarySelected(account: String, serverId: String) = repository.selectPrimary(account, serverId)
    fun observeFuel(id: String): Flow<List<FuelEntry>> = fuel.observe(id)
    suspend fun fuelSnapshot(): List<FuelEntry> = fuel.snapshot()
    suspend fun attachFuelReceipt(id: String, path: String) = fuel.restoreReceipt(id, path)
    suspend fun acceptFuelRemote(entries: List<FuelEntry>) = fuel.acceptRemote(entries)
    fun addFuel(id: String, date: LocalDate, time: LocalTime, km: Long, milliLiters: Long,
        cents: Long, full: Boolean, note: String, onResult: (Boolean) -> Unit, details: FuelDetails = FuelDetails()) {
        viewModelScope.launch {
            onResult(fuel.add(id, date, time, km, milliLiters, cents, full, note, details))
        }
    }
    fun observeServices(vehicleId: String) = service.observe(vehicleId)
    suspend fun serviceSnapshot() = service.snapshot()
    suspend fun serviceCustomSnapshot(account: String) = service.customSnapshot(account)
    suspend fun acceptServiceRemote(
        events: List<cz.mvsoftware.mvgarage.data.ServiceWithActions>,
        allowedVehicles: Set<String>
    ) = service.acceptRemote(events, allowedVehicles)
    suspend fun acceptServiceCustom(account: String,
        custom: List<cz.mvsoftware.mvgarage.data.ServiceCustomAction>
    ) = service.acceptCustom(account, custom)
    fun customServiceActions() = service.custom(activeAccount.value.orEmpty())
    fun addCustomServiceAction(name: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch { onResult(service.saveCustom(activeAccount.value.orEmpty(), name)) }
    }
    fun addService(id: String, date: LocalDate, time: LocalTime, km: Long,
        place: String, note: String, actions: List<ServiceDraftAction>,
        onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            onResult(service.add(id,date,time,km,place,note,activeAccount.value.orEmpty(),actions))
        }
    }
    fun addVehicle(name: String, make: String, model: String, energy: EnergySetup,
        onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            onResult(repository.addVehicle(name, make, model, activeAccount.value, energy))
        }
    }

    fun saveEnergy(id: String, primary: String, secondary: String, capacity: Long, secondaryCapacity: Long, range: Long, secondaryRange: Long, onResult: (Boolean) -> Unit) {
        viewModelScope.launch { onResult(repository.updateEnergy(id, primary, secondary, capacity, secondaryCapacity, range, secondaryRange)) }
    }
    fun saveVehicle(
        id: String, name: String, make: String, model: String,
        plate: String, vin: String, year: Int?, engine: String, fuel: String,
        kilometers: Long, notes: String, onResult: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val ok = repository.updateDetails(
                id, name, make, model, plate, vin, year, engine, fuel, kilometers, notes
            )
            onResult(ok)
        }
    }
}

class GarageViewModelFactory(private val repository: VehicleRepository, private val fuel: FuelRepository, private val service: ServiceRepository) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        GarageViewModel(repository, fuel, service) as T
}
