package cz.mvsoftware.mvgarage

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.mvsoftware.mvgarage.data.*
import java.text.Normalizer
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private fun searchKey(text: String): String = Normalizer.normalize(
    text.lowercase(), Normalizer.Form.NFD
).replace(Regex("\\p{M}+"), "")

private fun cents(raw: String): Long? {
    if (raw.isBlank()) return null
    val value = raw.replace(" ", "").replace(',', '.').toBigDecimalOrNull() ?: return null
    if (value < BigDecimal.ZERO || value > BigDecimal("1000000000")) return null
    return value.multiply(BigDecimal(100)).setScale(0, RoundingMode.HALF_UP).longValueExact()
}
private fun money(value: Long?): String = value?.let {
    BigDecimal(it).divide(BigDecimal(100)).stripTrailingZeros().toPlainString()
} ?: ""

private class DraftPart {
    var name by mutableStateOf("")
    var quantity by mutableStateOf("")
    var price by mutableStateOf("")
}
private class DraftAction(name: String) {
    var name by mutableStateOf(name)
    var price by mutableStateOf("")
    var manual by mutableStateOf(false)
    val parts = mutableStateListOf<DraftPart>()
    fun calculated(): Long? {
        val values = parts.map { cents(it.price) }
        return values.filterNotNull().takeIf { it.isNotEmpty() }?.sum()
    }
    fun finalPrice(): Long? = if (manual || parts.isEmpty()) cents(price) else calculated()
    fun refresh() { if (!manual) price = money(calculated()) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServiceEntryPage(vm: GarageViewModel, vehicleId: String, onBack: () -> Unit, onSaved: () -> Unit = {}) {
    val vehicle by vm.observeVehicle(vehicleId).collectAsStateWithLifecycle(initialValue = null)
    val custom by vm.customServiceActions().collectAsStateWithLifecycle(initialValue = emptyList())
    var date by remember { mutableStateOf(LocalDate.now().toString()) }
    var time by remember { mutableStateOf(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))) }
    var km by remember { mutableStateOf("") }
    var place by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf("") }
    var addingCustom by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val actions = remember { mutableStateListOf<DraftAction>() }
    val catalog = (STANDARD_SERVICE_ACTIONS + custom.map { it.name }).distinct().sorted()
    val grandTotal = actions.mapNotNull { it.finalPrice() }.sum()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Nový servis", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(date, { date = it }, label = { Text("Datum (RRRR-MM-DD)") },
                singleLine = true, modifier = Modifier.weight(1.3f))
            OutlinedTextField(time, { time = it }, label = { Text("Čas (HH:mm)") },
                singleLine = true, modifier = Modifier.weight(1f))
        }
        OutlinedTextField(km, { km = it }, label = { Text("Tachometr (km)") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(place, { place = it }, label = { Text("Místo / servis") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(note, { note = it }, label = { Text("Poznámka") }, modifier = Modifier.fillMaxWidth())
        Text("Servisní úkony", style = MaterialTheme.typography.titleLarge)
        actions.forEachIndexed { index, action ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${index + 1}. ${action.name}",
                            style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        OutlinedTextField(
                            value = action.price,
                            onValueChange = { action.price = it; action.manual = true },
                            label = { Text("Celkem Kč") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.width(108.dp)
                        )
                        IconButton(onClick = { actions.remove(action) }, modifier = Modifier.size(32.dp)) {
                            Text("−", color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    action.parts.forEach { part ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(Modifier.fillMaxWidth(),
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    OutlinedTextField(part.name, { part.name = it },
                                        placeholder = { Text("Název dílu nebo práce") },
                                        singleLine = true, textStyle = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f))
                                    IconButton(onClick = {
                                        action.parts.remove(part)
                                        action.refresh()
                                    }, modifier = Modifier.size(30.dp)) {
                                        Text("−", color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.titleLarge)
                                    }
                                }
                                Row(Modifier.fillMaxWidth(),
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(part.quantity, { part.quantity = it },
                                        placeholder = { Text("Např. 5 l, 1 ks") },
                                        label = { Text("Množství") },
                                        singleLine = true, textStyle = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f))
                                    OutlinedTextField(part.price, { part.price = it; action.refresh() },
                                        label = { Text("Cena položky (Kč)") },
                                        singleLine = true, textStyle = MaterialTheme.typography.bodySmall,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            action.parts.add(DraftPart())
                            action.refresh()
                        }, contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp)) {
                            Text("+ Přidat položku")
                        }
                        if (action.manual && action.parts.isNotEmpty()) {
                            TextButton(onClick = { action.manual = false; action.refresh() },
                                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp)) {
                                Text("Obnovit součet")
                            }
                        }
                    }
                }
            }
        }
        Button(onClick = { search = ""; picker = true }, modifier = Modifier.fillMaxWidth()) {
            Text("+ Přidat servisní úkon")
        }
        if (picker) {
            AlertDialog(
                onDismissRequest = { picker = false },
                title = { Text("Vybrat servisní úkon") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Hledat servisní úkon") }
                        )
                        TextButton(onClick = {
                            newName = search.trim()
                            picker = false
                            addingCustom = true
                        }) { Text("+ Vytvořit vlastní úkon") }
                        HorizontalDivider()
                        val results = catalog.filter {
                            searchKey(it).contains(searchKey(search.trim()))
                        }
                        Column(
                            Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (results.isEmpty()) {
                                Text("Žádný odpovídající úkon. Použij + Vytvořit vlastní úkon.")
                            }
                            results.forEach { name ->
                                TextButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        actions.add(DraftAction(name))
                                        picker = false
                                    }
                                ) { Text(name, modifier = Modifier.fillMaxWidth()) }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { picker = false }) { Text("Zavřít") }
                }
            )
        }
        if (addingCustom) {
            OutlinedTextField(newName, { newName = it }, label = { Text("Název vlastního úkonu") },
                modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                val name = newName.trim()
                if (name.isNotEmpty()) {
                    vm.addCustomServiceAction(name) { ok ->
                        if (ok) { actions.add(DraftAction(name)); addingCustom = false; newName = "" }
                        else error = "Vlastní úkon se nepodařilo uložit (vyžaduje přihlášení)."
                    }
                }
            }) { Text("Uložit vlastní úkon") }
        }
        HorizontalDivider()
        Text("Cena servisu celkem: ${money(grandTotal)} Kč",
            style = MaterialTheme.typography.titleLarge)
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        Button(enabled = !saving && vehicle?.canInteract == true, onClick = {
            val d = runCatching { LocalDate.parse(date) }.getOrNull()
            val t = runCatching { LocalTime.parse(time) }.getOrNull()
            val odometer = km.toLongOrNull()
            val invalidPrice = actions.any { action ->
                action.price.isNotBlank() && cents(action.price) == null ||
                    action.parts.any { it.price.isNotBlank() && cents(it.price) == null }
            }
            when {
                d == null || t == null -> error = "Vyplň platné datum a čas."
                odometer == null || odometer < 0 -> error = "Vyplň platný tachometr."
                actions.isEmpty() -> error = "Přidej alespoň jeden servisní úkon."
                actions.any { a -> a.parts.any { it.name.isBlank() } } -> error = "Vyplň názvy všech položek."
                invalidPrice -> error = "Některá cena není platná."
                else -> {
                    saving = true; error = ""
                    vm.addService(vehicleId, d, t, odometer, place, note,
                        actions.map { a -> ServiceDraftAction(a.name, a.finalPrice(), a.manual,
                            a.parts.map { p -> ServiceDraftPart(p.name, p.quantity, cents(p.price)) }) }) { ok ->
                        saving = false
                        if (ok) { onSaved(); onBack() } else error = "Servis se nepodařilo uložit."
                    }
                }
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(if (saving) "Ukládám…" else "Uložit servis") }
        TextButton(onClick = onBack) { Text("Zpět") }
    }
}

@Composable
fun ServiceHistory(vm: GarageViewModel, vehicleId: String) {
    val events by vm.observeServices(vehicleId).collectAsStateWithLifecycle(initialValue = emptyList())
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Servisní historie", style = MaterialTheme.typography.titleMedium)
        if (events.isEmpty()) Text("Zatím žádný servisní záznam.")
        events.forEach { record ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(java.time.Instant.ofEpochMilli(record.event.performedAt)
                        .atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString() +
                        " · ${record.event.odometerKm} km", style = MaterialTheme.typography.titleMedium)
                    Text(record.event.place)
                    record.actions.sortedBy { it.action.position }.forEach { action ->
                        Text("• ${action.action.catalogName}: ${money(action.action.finalPriceCents)} Kč")
                        action.parts.sortedBy { it.position }.forEach { p ->
                            Text("   ${p.label} ${p.amount}: ${money(p.priceCents)} Kč",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text("Celkem: ${money(record.actions.mapNotNull { it.action.finalPriceCents }.sum())} Kč")
                    if (record.event.note.isNotBlank()) Text(record.event.note)
                }
            }
        }
    }
}
