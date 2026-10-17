package cz.mvsoftware.mvgarage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import cz.mvsoftware.mvgarage.data.VehicleRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class GarageViewModel(private val repository: VehicleRepository) : ViewModel() {
    val vehicles = repository.vehicles.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()
    )
    fun observeVehicle(id: String) = repository.observeVehicle(id)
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

class GarageViewModelFactory(private val repository: VehicleRepository) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        GarageViewModel(repository) as T
}
