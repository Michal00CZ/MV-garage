package cz.mvsoftware.mvgarage

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.SolidColor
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
fun IncomeEntryPage(vm: GarageViewModel, vehicleId: String, onBack: () -> Unit,
    editing: cz.mvsoftware.mvgarage.data.IncomeEntry? = null) {
    val editedTime = editing?.occurredAt?.let {
        java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
    }
    val vehicle by vm.observeVehicle(vehicleId).collectAsStateWithLifecycle(initialValue = null)
    val custom by vm.customRecordCategories("INCOME").collectAsStateWithLifecycle(initialValue = emptyList())
    var date by remember(editing?.id) { mutableStateOf(editedTime?.toLocalDate()?.toString() ?: LocalDate.now().toString()) }
    var time by remember(editing?.id) { mutableStateOf(editedTime?.toLocalTime()?.format(DateTimeFormatter.ofPattern("HH:mm")) ?: LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))) }
    var km by remember(editing?.id) { mutableStateOf(editing?.odometerKm?.toString().orEmpty()) }
    var source by remember(editing?.id) { mutableStateOf(editing?.source.orEmpty()) }
    var note by remember(editing?.id) { mutableStateOf(editing?.note.orEmpty()) }
    var category by remember(editing?.id) { mutableStateOf(editing?.category ?: incomeKinds.first()) }
    var amount by remember(editing?.id) { mutableStateOf(editing?.let { BigDecimal(it.amountCents).divide(BigDecimal(100)).stripTrailingZeros().toPlainString() }.orEmpty()) }
    var picker by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(if (editing != null) "Upravit příjem" else "Nový příjem", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(date, { date = it }, label = { Text("Datum (RRRR-MM-DD)") },
                singleLine = true, modifier = Modifier.weight(1.3f))
            OutlinedTextField(time, { time = it }, label = { Text("Čas (HH:mm)") },
                singleLine = true, modifier = Modifier.weight(1f))
        }
        OutlinedTextField(km, { km = it }, label = { Text("Tachometr (km) – nepovinné") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(source, { source = it }, keyboardOptions=CzechTextKeyboardOptions,
            label = { Text("Zdroj příjmu / od koho") },
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(note, { note = it }, keyboardOptions=CzechTextKeyboardOptions,
            label = { Text("Poznámka") },
            modifier = Modifier.fillMaxWidth())
        Text("Druh příjmu", style = MaterialTheme.typography.titleLarge)
        Card(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("1. $category", style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f))
                val colors = MaterialTheme.colorScheme
                BasicTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.width(94.dp).height(38.dp)
                        .background(colors.surfaceVariant.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
                        .padding(horizontal = 8.dp),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                            if (amount.isEmpty()) Text("Cena Kč",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant)
                            inner()
                        }
                    }
                )
            }
        }
        Button(onClick = { picker = true }, modifier = Modifier.fillMaxWidth()) {
            Text("+ Vybrat druh příjmu")
        }
        if (picker) {
            RecordCategoryPicker(
                kindLabel = "příjmu",
                standard = incomeKinds,
                custom = custom.map { it.name },
                onChoose = { selected ->
                    category = selected
                    picker = false
                },
                onCreate = { name, callback ->
                    vm.addCustomRecordCategory("INCOME", name, callback)
                },
                onDismiss = { picker = false }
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
                    val handler: (cz.mvsoftware.mvgarage.data.RecordSaveResult) -> Unit = { result ->
                        saving = false
                        if (result == cz.mvsoftware.mvgarage.data.RecordSaveResult.Saved) onBack()
                        else error = recordSaveMessage(result, odo, "Příjem se nepodařilo uložit.")
                    }
                    if (editing == null) {
                        vm.addIncome(vehicleId, d, t, odo, category, cents, source, note, handler)
                    } else {
                        val at = d.atTime(t).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                        vm.updateIncomeRecord(editing.copy(
                            occurredAt = at, odometerKm = odo, category = category,
                            amountCents = cents, source = source.trim(), note = note.trim()), handler)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (saving) "Ukládám…" else if (editing != null) "Uložit změny" else "Uložit příjem") }
        TextButton(onClick = onBack) { Text("Zpět") }
    }
}
