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

@Composable
private fun CompactServiceField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    numeric: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text,
            hintLocales = if (numeric) null else androidx.compose.ui.text.intl.LocaleList("cs-CZ")
        ),
        modifier = modifier.height(38.dp)
            .background(colors.surfaceVariant.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp),
        decorationBox = { innerTextField ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(
                    hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                innerTextField()
            }
        }
    )
}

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
fun ServiceEntryPage(vm: GarageViewModel, vehicleId: String, onBack: () -> Unit,
    onSaved: () -> Unit = {},
    editing: cz.mvsoftware.mvgarage.data.ServiceWithActions? = null) {
    val editedTime = editing?.event?.performedAt?.let {
        java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
    }
    val vehicle by vm.observeVehicle(vehicleId).collectAsStateWithLifecycle(initialValue = null)
    val custom by vm.customServiceActions().collectAsStateWithLifecycle(initialValue = emptyList())
    var date by remember(editing?.event?.id) { mutableStateOf(editedTime?.toLocalDate()?.toString() ?: LocalDate.now().toString()) }
    var time by remember(editing?.event?.id) { mutableStateOf(editedTime?.toLocalTime()?.format(DateTimeFormatter.ofPattern("HH:mm")) ?: LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))) }
    var km by remember(editing?.event?.id) { mutableStateOf(editing?.event?.odometerKm?.toString().orEmpty()) }
    var place by remember(editing?.event?.id) { mutableStateOf(editing?.event?.place.orEmpty()) }
    var note by remember(editing?.event?.id) { mutableStateOf(editing?.event?.note.orEmpty()) }
    var newName by remember { mutableStateOf("") }
    var addingCustom by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val actions = remember(editing?.event?.id) {
        mutableStateListOf<DraftAction>().apply {
            editing?.actions?.sortedBy { it.action.position }?.forEach { item ->
                add(DraftAction(item.action.catalogName).apply {
                    price = money(item.action.finalPriceCents)
                    manual = item.action.manualPrice
                    item.parts.sortedBy { it.position }.forEach { part ->
                        parts.add(DraftPart().apply {
                            name = part.label
                            quantity = part.amount
                            this.price = money(part.priceCents)
                        })
                    }
                })
            }
        }
    }
    val catalog = (STANDARD_SERVICE_ACTIONS + custom.map { it.name }).distinct().sorted()
    val grandTotal = actions.mapNotNull { it.finalPrice() }.sum()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (editing != null) "Upravit servis" else "Nový servis", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(date, { date = it }, label = { Text("Datum (RRRR-MM-DD)") },
                singleLine = true, modifier = Modifier.weight(1.3f))
            OutlinedTextField(time, { time = it }, label = { Text("Čas (HH:mm)") },
                singleLine = true, modifier = Modifier.weight(1f))
        }
        OutlinedTextField(km, { km = it }, label = { Text("Tachometr (km)") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(place, { place = it }, label = { Text("Místo / servis") },
            keyboardOptions=CzechTextKeyboardOptions, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(note, { note = it }, label = { Text("Poznámka") },
            keyboardOptions=CzechTextKeyboardOptions, modifier = Modifier.fillMaxWidth())
        Text("Servisní úkony", style = MaterialTheme.typography.titleLarge)
        actions.forEachIndexed { index, action ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${index + 1}. ${action.name}",
                            style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        CompactServiceField(
                            value = action.price,
                            onValueChange = { action.price = it; action.manual = true },
                            hint = "Cena Kč",
                            numeric = true,
                            modifier = Modifier.width(94.dp)
                        )
                        IconButton(onClick = { actions.remove(action) }, modifier = Modifier.size(32.dp)) {
                            Text("−", color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    action.parts.forEach { part ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            CompactServiceField(part.name, { part.name = it },
                                hint = "Název", modifier = Modifier.weight(1.65f))
                            CompactServiceField(part.quantity, { part.quantity = it },
                                hint = "Množ.", modifier = Modifier.weight(0.78f))
                            CompactServiceField(part.price, {
                                part.price = it
                                action.refresh()
                            }, hint = "Kč", numeric = true, modifier = Modifier.weight(0.9f))
                            IconButton(
                                onClick = { action.parts.remove(part); action.refresh() },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Text("−", color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.titleMedium)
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
                            label = { Text("Hledat servisní úkon") },
                            keyboardOptions = CzechTextKeyboardOptions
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
                keyboardOptions=CzechTextKeyboardOptions,modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                val name = newName.trim()
                if (name.isNotEmpty()) {
                    vm.addCustomServiceAction(name) { ok ->
                        if (ok) { actions.add(DraftAction(name)); addingCustom = false; newName = "" }
                        else error = "Vlastní úkon se nepodařilo uložit. Zkontroluj název a zkus to znovu."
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
                    val draft = actions.map { a ->
                        ServiceDraftAction(a.name, a.finalPrice(), a.manual,
                            a.parts.map { p ->
                                ServiceDraftPart(p.name, p.quantity, cents(p.price))
                            })
                    }
                    val resultHandler: (cz.mvsoftware.mvgarage.data.RecordSaveResult) -> Unit = { result ->
                        saving = false
                        if (result == cz.mvsoftware.mvgarage.data.RecordSaveResult.Saved) {
                            onSaved()
                            onBack()
                        } else error = recordSaveMessage(result, odometer, "Servis se nepodařilo uložit.")
                    }
                    if (editing == null) {
                        vm.addService(vehicleId, d, t, odometer, place, note, draft, resultHandler)
                    } else {
                        val at = d.atTime(t).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                        vm.updateServiceRecord(
                            editing.event.copy(performedAt = at, odometerKm = odometer,
                                place = place.trim(), note = note.trim()),
                            draft, resultHandler
                        )
                    }
                }
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(if (saving) "Ukládám…" else if (editing != null) "Uložit změny" else "Uložit servis") }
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
