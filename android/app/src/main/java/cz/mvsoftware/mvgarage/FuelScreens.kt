package cz.mvsoftware.mvgarage

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

private fun czMoney(cents: Long): String =
    String.format(Locale.forLanguageTag("cs-CZ"), "%.2f Kč", cents / 100.0)

@Composable
fun FuelHistory(vehicleId: String, vm: GarageViewModel) {
    val flow = remember(vehicleId) { vm.observeFuel(vehicleId) }
    val entries by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    Text("Historie tankování", style = MaterialTheme.typography.headlineSmall)
    if (entries.isEmpty()) {
        Text("Zatím žádné tankování.")
    } else {
        Text("Celkem: " + czMoney(entries.sumOf { it.totalPriceCents }))
        entries.forEach { e ->
            val d = Instant.ofEpochMilli(e.filledAt).atZone(ZoneId.systemDefault()).toLocalDate()
            Card {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text(d.toString(), style = MaterialTheme.typography.titleMedium)
                    Text(e.odometerKm.toString() + " km  •  " +
                        String.format(Locale.forLanguageTag("cs-CZ"), "%.3f l", e.litersMilli / 1000.0))
                    Text(czMoney(e.totalPriceCents), color = Color(0xFFE83A32))
                    if (e.fullTank) Text("Plná nádrž")
                    if (e.note.isNotBlank()) Text(e.note)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
fun FuelEditor(vehicleId: String, vm: GarageViewModel, onSaved: () -> Unit) {
    var date by remember { mutableStateOf(LocalDate.now().toString()) }
    var km by remember { mutableStateOf("") }
    var liters by remember { mutableStateOf("") }
    var total by remember { mutableStateOf("") }
    var full by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val dateValue = runCatching { LocalDate.parse(date) }.getOrNull()
    val kmValue = km.toLongOrNull()
    val ml = runCatching {
        BigDecimal(liters.trim().replace(',', '.')).multiply(BigDecimal(1000))
            .setScale(0, RoundingMode.HALF_UP).longValueExact()
    }.getOrNull()
    val cents = runCatching {
        BigDecimal(total.trim().replace(',', '.')).multiply(BigDecimal(100))
            .setScale(0, RoundingMode.HALF_UP).longValueExact()
    }.getOrNull()
    val valid = dateValue != null && kmValue != null && kmValue >= 0 &&
        ml != null && ml > 0 && cents != null && cents >= 0

    Text("Nové tankování", style = MaterialTheme.typography.headlineSmall)
    OutlinedTextField(date, { date = it }, label = { Text("Datum (RRRR-MM-DD)") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(km, { km = it }, label = { Text("Tachometr (km)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(liters, { liters = it }, label = { Text("Litry") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(total, { total = it }, label = { Text("Celkem Kč") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true, modifier = Modifier.fillMaxWidth())
    Row {
        Checkbox(checked = full, onCheckedChange = { full = it })
        Text("Plná nádrž")
    }
    OutlinedTextField(note, { note = it }, label = { Text("Poznámka") },
        modifier = Modifier.fillMaxWidth())
    if (error) Text("Uložení se nezdařilo.", color = MaterialTheme.colorScheme.error)
    Button(enabled = valid && !saving, modifier = Modifier.fillMaxWidth(), onClick = {
        val d = dateValue ?: return@Button
        val k = kmValue ?: return@Button
        val l = ml ?: return@Button
        val p = cents ?: return@Button
        saving = true
        vm.addFuel(vehicleId, d, k, l, p, full, note) { ok ->
            saving = false
            error = !ok
            if (ok) onSaved()
        }
    }) { Text(if (saving) "Ukládám…" else "Uložit tankování") }
}
