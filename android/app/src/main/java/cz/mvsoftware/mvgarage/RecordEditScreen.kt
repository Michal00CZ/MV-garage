package cz.mvsoftware.mvgarage

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Reuse creation forms in edit mode; save updates the existing UUID in Room. */
@Composable
fun RecordEditScreen(
    vm: GarageViewModel,
    vehicleId: String,
    kind: String,
    recordId: String,
    onBack: () -> Unit
) {
    val vehicle by remember(vehicleId) { vm.observeVehicle(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = null)
    val fuels by remember(vehicleId) { vm.observeFuel(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val services by remember(vehicleId) { vm.observeServices(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val expenses by remember(vehicleId) { vm.observeExpenses(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val incomes by remember(vehicleId) { vm.observeIncomes(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    var loaded by remember(vehicleId, kind, recordId) { mutableStateOf(false) }
    LaunchedEffect(vehicleId, kind, recordId) {
        when (kind) {
            "FUEL" -> vm.observeFuel(vehicleId).first()
            "SERVICE" -> vm.observeServices(vehicleId).first()
            "EXPENSE" -> vm.observeExpenses(vehicleId).first()
            "INCOME" -> vm.observeIncomes(vehicleId).first()
        }
        loaded = true
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(onClick = onBack) { Text("← Zpět na detail záznamu") }
        when {
            vehicle?.canInteract == false -> GarageEmptyState(
                "Vozidlo je uzamčené",
                "Úpravy záznamů tohoto vozidla nejsou v aktuálním tarifu dostupné.",
                "Vrátit se", onBack)
            !loaded -> CircularProgressIndicator()
            kind == "FUEL" -> {
                val item = fuels.firstOrNull { it.id == recordId }
                if (item != null) Column(Modifier.weight(1f)
                    .verticalScroll(rememberScrollState())) {
                    FuelEditor(vehicleId, vm,
                        initialEnergy = item.energyType, onSaved = onBack, editing = item)
                } else GarageEmptyState(
                    "Záznam nenalezen", "Tankování mohlo být mezitím odstraněno.",
                    "Vrátit se", onBack)
            }
            kind == "SERVICE" -> {
                val item = services.firstOrNull { it.event.id == recordId }
                if (item != null) Box(Modifier.weight(1f)) {
                    ServiceEntryPage(vm, vehicleId,onBack = onBack, editing = item)
                } else GarageEmptyState(
                    "Záznam nenalezen", "Servis mohl být mezitím odstraněn.",
                    "Vrátit se", onBack)
            }
            kind == "EXPENSE" -> {
                val item = expenses.firstOrNull { it.entry.id == recordId }
                if (item != null) Box(Modifier.weight(1f)) {
                    ExpenseEntryPage(vm, vehicleId,onBack = onBack, editing = item)
                } else GarageEmptyState(
                    "Záznam nenalezen", "Výdaj mohl být mezitím odstraněn.",
                    "Vrátit se", onBack)
            }
            kind == "INCOME" -> {
                val item = incomes.firstOrNull { it.id == recordId }
                if (item != null) Box(Modifier.weight(1f)) {
                    IncomeEntryPage(vm, vehicleId,onBack = onBack, editing = item)
                } else GarageEmptyState(
                    "Záznam nenalezen", "Příjem mohl být mezitím odstraněn.",
                    "Vrátit se", onBack)
            }
            else -> GarageEmptyState("Neznámý typ záznamu",
                "Tento záznam nelze upravit.","Vrátit se",onBack)
        }
    }

}
