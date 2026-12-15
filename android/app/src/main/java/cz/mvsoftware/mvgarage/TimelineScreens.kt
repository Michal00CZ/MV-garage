package cz.mvsoftware.mvgarage

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class RecordFilter(
    val types: Set<String> = setOf("Tankování","Nabíjení","Servis","Výdaj","Příjem"),
    val dateFrom: String = "",
    val dateTo: String = "",
    val driver: String = "",
    val place: String = ""
)
private data class TimelineEntry(
    val id:String, val timestamp:Long, val kind:String, val title:String,
    val subtitle:String, val amount:Long?, val place:String, val driver:String
)
private fun formatPrice(value:Long?):String = if(value==null) "Cena neuvedena" else
    String.format(Locale.forLanguageTag("cs-CZ"),"%.2f Kč",value / 100.0)

@Composable
fun RecordsTimeline(vm:GarageViewModel, vehicleId:String?, name:String?,
    filter:RecordFilter, showFilter:Boolean, onFilter:(RecordFilter)->Unit,
    onDismiss:()->Unit, onOpenRecord:(String,String)->Unit) {
    if(vehicleId==null) {
        Column(Modifier.padding(20.dp)) {
            GarageEmptyState("Vyber vozidlo",
                "Záznamy se zobrazí po přidání nebo výběru vozidla v Garáži.")
        }
        return
    }
    val fuels by remember(vehicleId){vm.observeFuel(vehicleId)}.collectAsStateWithLifecycle(initialValue=emptyList())
    val services by remember(vehicleId){vm.observeServices(vehicleId)}.collectAsStateWithLifecycle(initialValue=emptyList())
    val expenses by remember(vehicleId){vm.observeExpenses(vehicleId)}.collectAsStateWithLifecycle(initialValue=emptyList())
    val fuelRecords = fuels.map { f ->
        val kind=if(f.energyType=="ELECTRICITY") "Nabíjení" else "Tankování"
        TimelineEntry(f.id,f.filledAt,kind,
            kind+" • "+(if(f.energyType=="ELECTRICITY") "Elektřina" else f.fuelGrade.ifBlank { f.energyType }),
            "${f.odometerKm} km · ${f.litersMilli / 1000.0} ${if(f.energyType=="ELECTRICITY") "kWh" else "l"}",
            f.totalPriceCents,f.place,f.driverId)
    }
    val serviceRecords = services.map { record ->
        TimelineEntry(record.event.id,record.event.performedAt,"Servis",
            record.actions.sortedBy { it.action.position }.joinToString(", ") { it.action.catalogName }
                .ifBlank { "Servis" },
            "${record.event.odometerKm} km · ${record.event.note}",
            record.actions.mapNotNull { it.action.finalPriceCents }.takeIf { it.isNotEmpty() }?.sum(),
            record.event.place,"")
    }
    val incomes by remember(vehicleId) { vm.observeIncomes(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val incomeRecords = incomes.map { income ->
        TimelineEntry(income.id, income.occurredAt, "Příjem", income.category,
            listOfNotNull(income.odometerKm?.let { "$it km" },
                income.note.takeIf { it.isNotBlank() }).joinToString(" · "),
            income.amountCents, income.source, "")
    }
    val expenseRecords = expenses.map { record ->
        val e = record.entry
        val kinds = record.lines.sortedBy { it.position }
        TimelineEntry(e.id, e.occurredAt, "Výdaj",
            if (kinds.isEmpty()) e.category else kinds.joinToString(" + ") { it.category },
            listOfNotNull(
                e.odometerKm?.let { "$it km" },
                kinds.takeIf { it.isNotEmpty() }?.joinToString(" · ") {
                    it.category + ": " + formatPrice(it.amountCents)
                },
                e.note.takeIf { it.isNotBlank() }
            ).joinToString(" · "),
            e.amountCents, e.place, e.driver)
    }
    val all=(fuelRecords+serviceRecords+expenseRecords+incomeRecords).sortedWith(
        compareByDescending<TimelineEntry>{it.timestamp}.thenByDescending{it.id})
    val from=runCatching { LocalDate.parse(filter.dateFrom) }.getOrNull()
    val to=runCatching { LocalDate.parse(filter.dateTo) }.getOrNull()
    val visible=all.filter { e ->
        val day=Instant.ofEpochMilli(e.timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
        e.kind in filter.types && (from==null || !day.isBefore(from)) &&
        (to==null || !day.isAfter(to)) &&
        (filter.driver.isBlank() || e.driver.contains(filter.driver.trim(),ignoreCase=true)) &&
        (filter.place.isBlank() || e.place.contains(filter.place.trim(),ignoreCase=true))
    }
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        Text("Záznamy",style=MaterialTheme.typography.headlineLarge,
            modifier=Modifier.padding(top=12.dp,bottom=4.dp))
        Text(name.orEmpty(),style=MaterialTheme.typography.bodySmall,
            color=MaterialTheme.colorScheme.onSurfaceVariant)
        Text("${visible.size} záznamů · nejnovější první",style=MaterialTheme.typography.labelMedium,
            color=MaterialTheme.colorScheme.onSurfaceVariant,
            modifier=Modifier.padding(vertical=12.dp))
        LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp),
            contentPadding=PaddingValues(bottom=24.dp)) {
            items(visible,key={it.kind+it.id}) { e ->
                Card(Modifier.fillMaxWidth().clickable {
                    val type = when (e.kind) {
                        "Tankování", "Nabíjení" -> "FUEL"
                        "Servis" -> "SERVICE"
                        "Výdaj" -> "EXPENSE"
                        "Příjem" -> "INCOME"
                        else -> return@clickable
                    }
                    onOpenRecord(type, e.id)
                }) {
                    Row(Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.width(78.dp)) {
                            Text(Instant.ofEpochMilli(e.timestamp).atZone(ZoneId.systemDefault())
                                .format(DateTimeFormatter.ofPattern("dd.MM.yyyy")),
                                style=MaterialTheme.typography.labelSmall)
                            Text(Instant.ofEpochMilli(e.timestamp).atZone(ZoneId.systemDefault())
                                .format(DateTimeFormatter.ofPattern("HH:mm")),
                                style=MaterialTheme.typography.bodySmall)
                        }
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                            Text(e.kind, color=MaterialTheme.colorScheme.primary,
                                style=MaterialTheme.typography.labelMedium)
                            Text(e.title,style=MaterialTheme.typography.titleSmall)
                            if(e.subtitle.isNotBlank()) Text(e.subtitle,
                                style=MaterialTheme.typography.bodySmall)
                            if(e.place.isNotBlank()) Text("📍 ${e.place}",
                                style=MaterialTheme.typography.bodySmall)
                            if(e.driver.isNotBlank()) Text("Řidič: ${e.driver}",
                                style=MaterialTheme.typography.bodySmall)
                            Text((if (e.kind == "Příjem") "+ " else "") + formatPrice(e.amount),
                                style=MaterialTheme.typography.titleSmall,
                                color=if (e.kind == "Příjem") MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.onSurface)
                        }
                        Text("›", style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if(visible.isEmpty()) item {
                if (all.isEmpty()) GarageEmptyState(
                    "Zatím žádné záznamy",
                    "Tankování, servis, výdaje a příjmy se po uložení zobrazí zde.")
                else GarageEmptyState(
                    "Filtr nenašel žádné výsledky",
                    "Zkus jiné období nebo typ záznamu.",
                    "Zrušit filtry", { onFilter(RecordFilter()) })
            }
        }
    }
    if(showFilter) {
        var draft by remember(showFilter){mutableStateOf(filter)}
        AlertDialog(
            onDismissRequest=onDismiss,
            title={Text("Filtrovat záznamy")},
            text={
                Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text("Typ záznamu")
                    listOf("Tankování","Nabíjení","Servis","Výdaj","Příjem").forEach { type ->
                        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(checked=type in draft.types,onCheckedChange={checked->
                                draft=draft.copy(types=if(checked) draft.types+type else draft.types-type)
                            },modifier=Modifier.size(38.dp))
                            Text(type)
                        }
                    }
                    OutlinedTextField(draft.dateFrom,{draft=draft.copy(dateFrom=it)},
                        label={Text("Od (RRRR-MM-DD)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                    OutlinedTextField(draft.dateTo,{draft=draft.copy(dateTo=it)},
                        label={Text("Do (RRRR-MM-DD)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                    OutlinedTextField(draft.driver,{draft=draft.copy(driver=it)},
                        label={Text("Řidič")},singleLine=true,modifier=Modifier.fillMaxWidth())
                    OutlinedTextField(draft.place,{draft=draft.copy(place=it)},
                        label={Text("Místo / poskytovatel / zdroj příjmu")},
                        singleLine=true,modifier=Modifier.fillMaxWidth())
                }
            },
            confirmButton={
                TextButton(onClick={ onFilter(draft); onDismiss() }) {
                    Text("Použít")
                }
            },
            dismissButton={
                TextButton(onClick={onDismiss}){Text("Zrušit")}
                TextButton(onClick={ onFilter(RecordFilter()); onDismiss() }){Text("Vymazat")}
            }
        )
    }
}
