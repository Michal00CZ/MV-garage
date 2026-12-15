package cz.mvsoftware.mvgarage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import cz.mvsoftware.mvgarage.data.VehicleRepository
import cz.mvsoftware.mvgarage.data.FuelRepository
import cz.mvsoftware.mvgarage.data.RecordSaveResult
import cz.mvsoftware.mvgarage.data.GarageDatabase
import cz.mvsoftware.mvgarage.data.OdometerValidator
import androidx.room.withTransaction
import cz.mvsoftware.mvgarage.data.RecordCategoryDao
import cz.mvsoftware.mvgarage.data.RecordCustomCategory
import cz.mvsoftware.mvgarage.data.IncomeDao
import cz.mvsoftware.mvgarage.data.IncomeEntry
import cz.mvsoftware.mvgarage.data.ExpenseDao
import cz.mvsoftware.mvgarage.data.ExpenseEntry
import cz.mvsoftware.mvgarage.data.ExpenseLine
import cz.mvsoftware.mvgarage.data.FuelEntry
import cz.mvsoftware.mvgarage.data.FuelDetails
import cz.mvsoftware.mvgarage.data.ServiceEvent
import cz.mvsoftware.mvgarage.data.ServiceWithActions
import cz.mvsoftware.mvgarage.data.ExpenseWithLines
import cz.mvsoftware.mvgarage.data.RecordEditorRepository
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

class GarageViewModel(private val repository: VehicleRepository, private val fuel: FuelRepository, private val service: ServiceRepository, private val expense: ExpenseDao, private val income: IncomeDao, private val categories: RecordCategoryDao, private val db: GarageDatabase, private val odometer: OdometerValidator) : ViewModel() {
    private val activeAccount = MutableStateFlow<String?>(null)
    private val editor = RecordEditorRepository(db, odometer)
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
        cents: Long, full: Boolean, note: String, onResult: (RecordSaveResult) -> Unit, details: FuelDetails = FuelDetails()) {
        viewModelScope.launch {
            onResult(fuel.add(id, date, time, km, milliLiters, cents, full, note, details))
        }
    }
    fun updateFuelRecord(entry: FuelEntry, onResult: (RecordSaveResult) -> Unit) {
        viewModelScope.launch { onResult(editor.updateFuel(entry)) }
    }
    fun updateServiceRecord(event: ServiceEvent, actions: List<ServiceDraftAction>,
        onResult: (RecordSaveResult) -> Unit) {
        viewModelScope.launch { onResult(editor.updateService(event, actions)) }
    }
    fun updateExpenseRecord(entry: ExpenseEntry, lines: List<Pair<String, Long>>,
        onResult: (RecordSaveResult) -> Unit) {
        viewModelScope.launch { onResult(editor.updateExpense(entry, lines)) }
    }
    fun updateIncomeRecord(entry: IncomeEntry, onResult: (RecordSaveResult) -> Unit) {
        viewModelScope.launch { onResult(editor.updateIncome(entry)) }
    }
    fun deleteRecord(vehicleId: String, kind: String, id: String,
        onResult: (RecordSaveResult) -> Unit) {
        viewModelScope.launch { onResult(editor.delete(vehicleId, kind, id)) }
    }
    fun deleteVehicle(id: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            onResult(runCatching { repository.deleteLocal(id, activeAccount.value) }.getOrDefault(false))
        }
    }
    fun customRecordCategories(kind: String) = categories.observe(kind)
    fun addCustomRecordCategory(kind: String, name: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val clean = name.trim()
            if (kind !in setOf("EXPENSE", "INCOME") || clean.isBlank() || clean.length > 100) {
                onResult(false)
                return@launch
            }
            try {
                val id = categories.insert(RecordCustomCategory(kind = kind, name = clean))
                onResult(id != -1L)
            } catch (_: Exception) {
                onResult(false)
            }
        }
    }
    fun observeIncomes(vehicleId: String) = income.observe(vehicleId)
    fun addIncome(
        vehicleId: String, date: LocalDate, time: LocalTime, km: Long?,
        category: String, amountCents: Long, source: String, note: String,
        onResult: (RecordSaveResult) -> Unit
    ) {
        viewModelScope.launch {
            if (category.isBlank() || amountCents <= 0L || km != null && km < 0) {
                onResult(RecordSaveResult.InvalidValues)
                return@launch
            }
            val at = date.atTime(time).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val result = try {
                db.withTransaction {
                    val vehicle = db.vehicleDao().getById(vehicleId)
                        ?: return@withTransaction RecordSaveResult.VehicleUnavailable
                    if (!vehicle.canInteract) return@withTransaction RecordSaveResult.VehicleUnavailable
                    odometer.check(vehicleId, at, km)?.let { return@withTransaction it }
                    income.insert(IncomeEntry(vehicleId = vehicleId, occurredAt = at, odometerKm = km,
                        category = category, amountCents = amountCents, source = source.trim(),
                        note = note.trim()))
                    if (km != null && km > vehicle.odometerKm) {
                        db.vehicleDao().update(vehicle.copy(odometerKm = km))
                    }
                    RecordSaveResult.Saved
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                RecordSaveResult.StorageFailure
            }
            onResult(result)
        }
    }

    fun observeExpenses(vehicleId: String) = expense.observeWithLines(vehicleId)
    fun addExpense(vehicleId: String, date: LocalDate, time: LocalTime, km: Long?,
        lines: List<Pair<String, Long>>, place: String, driver: String, note: String,
        onResult: (RecordSaveResult) -> Unit) {
        viewModelScope.launch {
            val valid = lines.isNotEmpty() && lines.all {
                it.first.isNotBlank() && it.second >= 0
            }
            val total = runCatching {
                lines.fold(0L) { sum, line -> Math.addExact(sum, line.second) }
            }.getOrNull()
            if (!valid || total == null || km != null && km < 0) {
                onResult(RecordSaveResult.InvalidValues)
                return@launch
            }
            val at = date.atTime(time).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val result = try {
                db.withTransaction {
                    val vehicle = db.vehicleDao().getById(vehicleId)
                        ?: return@withTransaction RecordSaveResult.VehicleUnavailable
                    if (!vehicle.canInteract) return@withTransaction RecordSaveResult.VehicleUnavailable
                    odometer.check(vehicleId, at, km)?.let { return@withTransaction it }
                    val entry = ExpenseEntry(vehicleId = vehicleId, occurredAt = at, odometerKm = km,
                        category = lines.joinToString(", ") { it.first }, amountCents = total,
                        place = place.trim(), driver = driver.trim(), note = note.trim())
                    expense.insertGrouped(entry, lines.mapIndexed { index, line ->
                        ExpenseLine(expenseId = entry.id, category = line.first,
                            amountCents = line.second, position = index)
                    })
                    if (km != null && km > vehicle.odometerKm) {
                        db.vehicleDao().update(vehicle.copy(odometerKm = km))
                    }
                    RecordSaveResult.Saved
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                RecordSaveResult.StorageFailure
            }
            onResult(result)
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
    suspend fun claimGuestServiceActions(account: String) = service.claimGuestCustom(account)
    fun addCustomServiceAction(name: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch { onResult(service.saveCustom(activeAccount.value.orEmpty(), name)) }
    }
    fun addService(id: String, date: LocalDate, time: LocalTime, km: Long,
        place: String, note: String, actions: List<ServiceDraftAction>,
        onResult: (RecordSaveResult) -> Unit) {
        viewModelScope.launch {
            onResult(service.add(id,date,time,km,place,note,activeAccount.value.orEmpty(),actions))
        }
    }
    fun addVehicle(name: String, make: String, model: String, energy: EnergySetup,
        photoPath: String = "", onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            onResult(repository.addVehicle(name, make, model, activeAccount.value, energy, photoPath))
        }
    }

    fun saveEnergy(id: String, primary: String, secondary: String, capacity: Long, secondaryCapacity: Long, range: Long, secondaryRange: Long, onResult: (Boolean) -> Unit) {
        viewModelScope.launch { onResult(repository.updateEnergy(id, primary, secondary, capacity, secondaryCapacity, range, secondaryRange)) }
    }
    fun saveVehicle(
        id: String, name: String, make: String, model: String,
        plate: String, vin: String, year: Int?, engine: String, fuel: String,
        kilometers: Long, notes: String, photoPath: String, onResult: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val ok = repository.updateDetails(
                id, name, make, model, plate, vin, year, engine, fuel, kilometers, notes, photoPath
            )
            onResult(ok)
        }
    }
}

class GarageViewModelFactory(private val repository: VehicleRepository, private val fuel: FuelRepository, private val service: ServiceRepository, private val expense: ExpenseDao, private val income: IncomeDao, private val categories: RecordCategoryDao, private val db: GarageDatabase, private val odometer: OdometerValidator) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        GarageViewModel(repository, fuel, service, expense, income, categories, db, odometer) as T
}
