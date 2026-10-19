package cz.mvsoftware.mvgarage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import cz.mvsoftware.mvgarage.data.VehicleRepository
import cz.mvsoftware.mvgarage.data.FuelRepository
import cz.mvsoftware.mvgarage.data.FuelEntry
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class GarageViewModel(private val repository: VehicleRepository, private val fuel: FuelRepository) : ViewModel() {
    val vehicles = repository.vehicles.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
    )
    fun observeVehicle(id: String) = repository.observeVehicle(id)
    suspend fun syncSnapshot() = repository.snapshot()
    suspend fun acceptRemote(account: String, remote: List<RemoteVehicle>) = repository.mergeRemote(account, remote)
    suspend fun primarySelected(account: String, serverId: String) = repository.selectPrimary(account, serverId)
    fun observeFuel(id: String): Flow<List<FuelEntry>> = fuel.observe(id)
    fun addFuel(id: String, date: LocalDate, km: Long, milliLiters: Long,
        cents: Long, full: Boolean, note: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            onResult(fuel.add(id, date, km, milliLiters, cents, full, note))
        }
    }
    fun addVehicle(name: String, make: String, model: String) {
        viewModelScope.launch { repository.addFirstVehicle(name, make, model) }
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

class GarageViewModelFactory(private val repository: VehicleRepository, private val fuel: FuelRepository) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        GarageViewModel(repository, fuel) as T
}
