package cz.mvsoftware.mvgarage

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val expenseKinds = listOf("STK","Emise","Pojištění","Dálniční známka",
    "Parkování","Mýtné","Pokuta","Mytí vozidla","Příslušenství","Ostatní výdaj")

private class DraftExpense(kind: String = expenseKinds.first()) {
    var category by mutableStateOf(kind)
    var amount by mutableStateOf("")
}

@Composable
private fun CompactExpensePrice(value: String, onValueChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.width(94.dp).height(38.dp)
            .background(colors.surfaceVariant.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp),
        decorationBox = { inner ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text("Cena Kč", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                inner()
            }
        }
    )
}

@Composable
fun ExpenseEntryPage(vm: GarageViewModel, vehicleId: String, onBack: () -> Unit) {
    val vehicle by vm.observeVehicle(vehicleId).collectAsStateWithLifecycle(initialValue = null)
    var date by remember { mutableStateOf(LocalDate.now().toString()) }
    var time by remember { mutableStateOf(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))) }
    var km by remember { mutableStateOf("") }
    var place by remember { mutableStateOf("") }
    var driver by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val lines = remember { mutableStateListOf<DraftExpense>() }
    var picker by remember { mutableStateOf(false) }
    val parsed = lines.map { item ->
        runCatching {
            item.amount.trim().replace(" ", "").replace(',', '.')
                .toBigDecimal().multiply(BigDecimal(100)).longValueExact()
        }.getOrNull()
    }
    val total = runCatching {
        parsed.filterNotNull().fold(0L) { sum, amount -> Math.addExact(sum, amount) }
    }.getOrNull()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Nový výdaj", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(date, { date = it }, label = { Text("Datum (RRRR-MM-DD)") },
                singleLine = true, modifier = Modifier.weight(1.3f))
            OutlinedTextField(time, { time = it }, label = { Text("Čas (HH:mm)") },
                singleLine = true, modifier = Modifier.weight(1f))
        }
        OutlinedTextField(km, { km = it }, label = { Text("Tachometr (km) – nepovinné") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(place, { place = it }, label = { Text("Místo / poskytovatel") },
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(driver, { driver = it }, label = { Text("Řidič (nepovinné)") },
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(note, { note = it }, label = { Text("Poznámka") },
            modifier = Modifier.fillMaxWidth())
        Text("Druhy výdajů", style = MaterialTheme.typography.titleLarge)
        lines.forEachIndexed { index, item ->
            key(item) {
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("${index + 1}. ${item.category}",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f))
                        CompactExpensePrice(item.amount, { item.amount = it })
                        IconButton(onClick = { lines.remove(item) },
                            modifier = Modifier.size(32.dp)) {
                            Text("−", color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
        }
        Button(onClick = { picker = true }, modifier = Modifier.fillMaxWidth()) {
            Text("+ Přidat druh výdaje")
        }
        if (picker) {
            AlertDialog(
                onDismissRequest = { picker = false },
                title = { Text("Vybrat druh výdaje") },
                text = {
                    Column(
                        Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        expenseKinds.forEach { kind ->
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    lines.add(DraftExpense(kind))
                                    picker = false
                                }
                            ) { Text(kind, modifier = Modifier.fillMaxWidth()) }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { picker = false }) { Text("Zavřít") }
                }
            )
        }
        HorizontalDivider()
        Text("Cena výdajů celkem: " +
            (total?.let { BigDecimal(it).divide(BigDecimal(100)).stripTrailingZeros()
                .toPlainString() + " Kč" } ?: "Neplatná částka"),
            style = MaterialTheme.typography.titleLarge)
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        Button(enabled = vehicle?.canInteract == true && !saving, onClick = {
            val d = runCatching { LocalDate.parse(date) }.getOrNull()
            val t = runCatching { LocalTime.parse(time) }.getOrNull()
            val odo = km.toLongOrNull()
            if (d == null || t == null || lines.isEmpty() || parsed.any { it == null || it < 0 } ||
                total == null || km.isNotBlank() && (odo == null || odo < 0)) {
                error = "Zkontroluj datum, čas, tachometr a částky všech výdajů."
            } else {
                saving = true
                error = ""
                vm.addExpense(vehicleId, d, t, odo,
                    lines.mapIndexed { index, item -> item.category to requireNotNull(parsed[index]) },
                    place, driver, note) { ok ->
                    saving = false
                    if (ok) onBack() else error = "Výdaj se nepodařilo uložit."
                }
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(if (saving) "Ukládám…" else "Uložit výdaj") }
        TextButton(onClick = onBack) { Text("Zpět") }
    }
}
