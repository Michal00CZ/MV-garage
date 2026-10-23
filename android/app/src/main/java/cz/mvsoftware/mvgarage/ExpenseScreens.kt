package cz.mvsoftware.mvgarage

import androidx.compose.foundation.layout.*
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

@Composable
fun ExpenseEntryPage(vm:GarageViewModel, vehicleId:String, onBack:()->Unit) {
    val vehicle by vm.observeVehicle(vehicleId).collectAsStateWithLifecycle(initialValue=null)
    var date by remember { mutableStateOf(LocalDate.now().toString()) }
    var time by remember { mutableStateOf(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))) }
    var km by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(expenseKinds.first()) }
    var expanded by remember { mutableStateOf(false) }
    var price by remember { mutableStateOf("") }
    var place by remember { mutableStateOf("") }
    var driver by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("Nový výdaj", style=MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(date,{date=it},label={Text("Datum")},singleLine=true,modifier=Modifier.weight(1.4f))
            OutlinedTextField(time,{time=it},label={Text("Čas")},singleLine=true,modifier=Modifier.weight(1f))
        }
        Box {
            OutlinedButton(onClick={expanded=true},modifier=Modifier.fillMaxWidth()) {
                Text("Druh výdaje: $kind ▾")
            }
            DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) {
                expenseKinds.forEach { option ->
                    DropdownMenuItem(text={Text(option)},onClick={kind=option;expanded=false})
                }
            }
        }
        OutlinedTextField(price,{price=it},label={Text("Částka (Kč)")},singleLine=true,
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth())
        OutlinedTextField(km,{km=it},label={Text("Tachometr (km) – nepovinné")},singleLine=true,
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),modifier=Modifier.fillMaxWidth())
        OutlinedTextField(place,{place=it},label={Text("Místo / poskytovatel")},modifier=Modifier.fillMaxWidth())
        OutlinedTextField(driver,{driver=it},label={Text("Řidič (nepovinné)")},modifier=Modifier.fillMaxWidth())
        OutlinedTextField(note,{note=it},label={Text("Poznámka")},modifier=Modifier.fillMaxWidth())
        if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
        Button(enabled=vehicle?.canInteract==true && !saving,onClick={
            val d=runCatching{LocalDate.parse(date)}.getOrNull()
            val t=runCatching{LocalTime.parse(time)}.getOrNull()
            val amount=price.replace(" ","").replace(',','.').toBigDecimalOrNull()
            val cents=runCatching { amount?.multiply(BigDecimal(100))?.longValueExact() }.getOrNull()
            val odo=km.toLongOrNull()
            if(d==null||t==null||cents==null||cents<0||km.isNotBlank()&&odo==null) {
                error="Zkontroluj datum, čas, tachometr a částku."
            } else {
                saving=true
                vm.addExpense(vehicleId,d,t,odo,kind,cents,place,driver,note) { ok ->
                    saving=false
                    if(ok) onBack() else error="Výdaj se nepodařilo uložit."
                }
            }
        },modifier=Modifier.fillMaxWidth()){Text("Uložit výdaj")}
        TextButton(onClick=onBack){Text("Zpět")}
    }
}
