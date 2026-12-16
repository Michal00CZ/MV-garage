package cz.mvsoftware.mvgarage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.mvsoftware.mvgarage.data.calculateVehicleStats
import java.util.Locale

private fun statMoney(cents: Long): String =
    String.format(Locale.forLanguageTag("cs-CZ"), "%,.2f Kč", cents/100.0)
private fun statDecimal(n: Double): String =
    String.format(Locale.forLanguageTag("cs-CZ"), "%.2f", n)

@Composable
private fun StatCard(label: String, value: String) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(label,style=MaterialTheme.typography.bodySmall)
            Text(value,style=MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
fun VehicleStatisticsScreen(vm: GarageViewModel, vehicleId: String, onBack: () -> Unit) {
    val fuels by remember(vehicleId) { vm.observeFuel(vehicleId) }
        .collectAsStateWithLifecycle(initialValue=emptyList())
    val services by remember(vehicleId) { vm.observeServices(vehicleId) }
        .collectAsStateWithLifecycle(initialValue=emptyList())
    val expenses by remember(vehicleId) { vm.observeExpenses(vehicleId) }
        .collectAsStateWithLifecycle(initialValue=emptyList())
    val income by remember(vehicleId) { vm.observeIncomes(vehicleId) }
        .collectAsStateWithLifecycle(initialValue=emptyList())
    val vehicle by remember(vehicleId) { vm.observeVehicle(vehicleId) }
        .collectAsStateWithLifecycle(initialValue=null)
    var months by remember { mutableIntStateOf(12) }
    val stats=remember(fuels,services,expenses,income,months) {
        calculateVehicleStats(fuels,services,expenses.map { it.entry },income,months)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        TextButton(onClick=onBack) { Text("← Zpět") }
        Text("Statistiky vozidla",style=MaterialTheme.typography.headlineSmall)
        Text(vehicle?.name.orEmpty(),style=MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf(3 to "3 měsíce",12 to "12 měsíců",0 to "Vše").forEach { (value,title) ->
                FilterChip(selected=months==value,onClick={months=value},
                    label={Text(title)})
            }
        }
        if(vehicle?.canInteract!=true) {
            Text("Statistiky nejsou dostupné u uzamčeného vozidla.")
        } else {
            StatCard("Náklady celkem",statMoney(stats.totalCost))
            StatCard("Příjmy",statMoney(stats.incomeCents))
            StatCard("Náklady po odečtení příjmů",statMoney(stats.netCost))
            Text("Rozložení nákladů",style=MaterialTheme.typography.titleMedium)
            StatCard("Tankování a nabíjení",statMoney(stats.fuelCents))
            StatCard("Servis",statMoney(stats.serviceCents))
            StatCard("Ostatní výdaje",statMoney(stats.expenseCents))
            Text("Měsíční vývoj",style=MaterialTheme.typography.titleMedium)
            Text("Červeně náklady, světle příjmy. Hodnoty jsou ze skutečně " +
                "uložených záznamů.",style=MaterialTheme.typography.bodySmall)
            val max=stats.months.maxOfOrNull {
                maxOf(it.totalCost,it.incomeCents)
            }?.coerceAtLeast(1L) ?: 1L
            stats.months.forEach { item ->
                Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text("${item.month.monthValue.toString().padStart(2,'0')}/${item.month.year} – "+
                        statMoney(item.totalCost),style=MaterialTheme.typography.bodySmall)
                    Box(Modifier.fillMaxWidth().height(13.dp).background(
                        MaterialTheme.colorScheme.surfaceVariant)) {
                        if(item.totalCost>0L) Box(
                            Modifier.fillMaxWidth(item.totalCost.toFloat()/max)
                                .fillMaxHeight().background(Color(0xFFE83A32)))
                    }
                    if(item.incomeCents>0) {
                        Text("Příjmy: "+statMoney(item.incomeCents),
                            style=MaterialTheme.typography.bodySmall)
                        Box(Modifier.fillMaxWidth().height(9.dp).background(
                            MaterialTheme.colorScheme.surfaceVariant)) {
                            Box(Modifier.fillMaxWidth(item.incomeCents.toFloat()/max)
                                .fillMaxHeight().background(Color.LightGray))
                        }
                    }
                }
            }
            Text("Spotřeba (metoda plná–plná)",style=MaterialTheme.typography.titleMedium)
            if(stats.consumption.isEmpty()) Text("Nedostatek souvislých tankování do plné nádrže.")
            stats.consumption.forEach {
                Text("${it.energy}: ${statDecimal(it.unitsPer100Km)} jednotek / 100 km "+
                    "(${it.cycles} cyklů)")
            }
            val perKm=stats.approximateCostPerKmCents
            if (perKm!=null) {
                Text("Orientační náklady na kilometr: "+
                    statDecimal(perKm/100.0)+" Kč/km")
                Text("Orientační výpočet používá rozdíl nejnižšího a nejvyššího " +
                    "tachometru ve vybraném období. Nemusí zachycovat všechny jízdy.",
                    style=MaterialTheme.typography.bodySmall)
            }
        }
    }
}
