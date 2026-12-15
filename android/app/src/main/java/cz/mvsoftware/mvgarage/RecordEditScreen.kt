package cz.mvsoftware.mvgarage

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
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
    val fuels by remember(vehicleId) { vm.observeFuel(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val services by remember(vehicleId) { vm.observeServices(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val expenses by remember(vehicleId) { vm.observeExpenses(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val incomes by remember(vehicleId) { vm.observeIncomes(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    when (kind) {
        "FUEL" -> {
            val item = fuels.firstOrNull { it.id == recordId }
            if (item != null) Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                FuelEditor(vehicleId, vm,
                    initialEnergy = item.energyType, onSaved = onBack, editing = item)
            }
            else Text("Načítání záznamu…")
        }
        "SERVICE" -> {
            val item = services.firstOrNull { it.event.id == recordId }
            if (item != null) ServiceEntryPage(vm, vehicleId,
                onBack = onBack, editing = item)
            else Text("Načítání záznamu…")
        }
        "EXPENSE" -> {
            val item = expenses.firstOrNull { it.entry.id == recordId }
            if (item != null) ExpenseEntryPage(vm, vehicleId,
                onBack = onBack, editing = item)
            else Text("Načítání záznamu…")
        }
        "INCOME" -> {
            val item = incomes.firstOrNull { it.id == recordId }
            if (item != null) IncomeEntryPage(vm, vehicleId,
                onBack = onBack, editing = item)
            else Text("Načítání záznamu…")
        }
        else -> Text("Neznámý typ záznamu.")
    }
}
