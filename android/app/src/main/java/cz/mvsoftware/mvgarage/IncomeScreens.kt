package cz.mvsoftware.mvgarage

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val incomeKinds = listOf(
    "Prodej dílů", "Pronájem vozidla", "Pojistné plnění",
    "Náhrada nákladů", "Odměna", "Prodej vozidla", "Jiný příjem"
)

@Composable
fun IncomeEntryPage(vm: GarageViewModel, vehicleId: String, onBack: () -> Unit) {
    val vehicle by vm.observeVehicle(vehicleId).collectAsStateWithLifecycle(initialValue = null)
    var date by remember { mutableStateOf(LocalDate.now().toString()) }
    var time by remember { mutableStateOf(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))) }
    var km by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(incomeKinds.first()) }
    var amount by remember { mutableStateOf("") }
    var picker by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Nový příjem", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(date, { date = it }, label = { Text("Datum (RRRR-MM-DD)") },
                singleLine = true, modifier = Modifier.weight(1.3f))
            OutlinedTextField(time, { time = it }, label = { Text("Čas (HH:mm)") },
                singleLine = true, modifier = Modifier.weight(1f))
        }
        OutlinedTextField(km, { km = it }, label = { Text("Tachometr (km) – nepovinné") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(source, { source = it }, label = { Text("Zdroj příjmu / od koho") },
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(note, { note = it }, label = { Text("Poznámka") },
            modifier = Modifier.fillMaxWidth())
        Text("Druh příjmu", style = MaterialTheme.typography.titleLarge)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picker = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(category)
                }
                OutlinedTextField(amount, { amount = it }, label = { Text("Částka (Kč)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
        if (picker) {
            AlertDialog(
                onDismissRequest = { picker = false },
                title = { Text("Vybrat druh příjmu") },
                text = {
                    Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                        incomeKinds.forEach { kind ->
                            TextButton(onClick = { category = kind; picker = false },
                                modifier = Modifier.fillMaxWidth()) {
                                Text(kind, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { picker = false }) { Text("Zavřít") } }
            )
        }
        HorizontalDivider()
        val cents = runCatching {
            amount.trim().replace(" ", "").replace(',', '.').toBigDecimal()
                .multiply(BigDecimal(100)).longValueExact()
        }.getOrNull()
        Text("Příjem celkem: " + (cents?.let {
            BigDecimal(it).divide(BigDecimal(100)).stripTrailingZeros().toPlainString() + " Kč"
        } ?: "—"), style = MaterialTheme.typography.titleLarge)
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        Button(
            enabled = vehicle?.canInteract == true && !saving,
            onClick = {
                val d = runCatching { LocalDate.parse(date) }.getOrNull()
                val t = runCatching { LocalTime.parse(time) }.getOrNull()
                val odo = km.toLongOrNull()
                if (d == null || t == null || cents == null || cents <= 0L ||
                    (km.isNotBlank() && (odo == null || odo < 0))) {
                    error = "Zkontroluj datum, čas, tachometr a částku příjmu."
                } else {
                    saving = true
                    error = ""
                    vm.addIncome(vehicleId, d, t, odo, category, cents, source, note) { ok ->
                        saving = false
                        if (ok) onBack() else error = "Příjem se nepodařilo uložit."
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (saving) "Ukládám…" else "Uložit příjem") }
        TextButton(onClick = onBack) { Text("Zpět") }
    }
}
