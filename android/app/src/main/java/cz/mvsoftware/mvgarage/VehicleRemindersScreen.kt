package cz.mvsoftware.mvgarage

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.mvsoftware.mvgarage.data.ServiceReminder
import cz.mvsoftware.mvgarage.data.reminderIsDueSoon
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val reminderKinds = listOf("OIL" to "Výměna oleje",
    "INSPECTION" to "STK / emise", "INSURANCE" to "Pojištění",
    "TIRES" to "Pneumatiky", "BRAKES" to "Brzdy",
    "FILTER" to "Filtry", "OTHER" to "Jiná údržba")

@Composable
fun VehicleRemindersScreen(vm: GarageViewModel, vehicleId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val reminders by remember(vehicleId) { vm.observeReminders(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val vehicle by remember(vehicleId) { vm.observeVehicle(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = null)
    var selected by remember { mutableStateOf<ServiceReminder?>(null) }
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("OIL") }
    var dueDate by remember { mutableStateOf("") }
    var dueKm by remember { mutableStateOf("") }
    var repeatMonths by remember { mutableStateOf("") }
    var repeatKm by remember { mutableStateOf("") }
    var thresholdDays by remember { mutableStateOf("7") }
    var thresholdKm by remember { mutableStateOf("500") }
    var expanded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    var hasPermission by remember { mutableStateOf(
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            context,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) }
    val requestNotifications=rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission=granted
        if(granted) ReminderScheduler.checkNow(context)
    }

    fun edit(item: ServiceReminder) {
        selected=item; name=item.title; category=item.category
        dueDate=item.dueAt?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        }.orEmpty()
        dueKm=item.dueOdometerKm?.toString().orEmpty()
        repeatMonths=item.repeatMonths?.toString().orEmpty()
        repeatKm=item.repeatKm?.toString().orEmpty()
        thresholdDays=item.remindDaysBefore.toString()
        thresholdKm=item.remindKmBefore.toString()
        error=""
    }
    fun clear() {
        selected=null; name=""; category="OIL"; dueDate=""; dueKm=""
        repeatMonths=""; repeatKm=""; thresholdDays="7"; thresholdKm="500"; error=""
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        TextButton(onClick=onBack) { Text("← Zpět k vozidlu") }
        Text("Servisní připomínky",style=MaterialTheme.typography.headlineSmall)
        Text("Upozornění jsou lokální a fungují bez internetu. Kilometry se kontrolují při " +
            "změně nájezdu a při pravidelné kontrole systému.",
            style=MaterialTheme.typography.bodySmall)
        if (!hasPermission && Build.VERSION.SDK_INT >= 33) {
            Card {
                Column(Modifier.padding(12.dp)) {
                    Text("Pro upozornění je třeba povolit notifikace.")
                    Button(onClick={
                        requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }) { Text("Povolit upozornění") }
                }
            }
        }
        if (vehicle?.canInteract == true) {
            Card {
                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(if (selected==null) "Nová připomínka" else "Upravit připomínku",
                        style=MaterialTheme.typography.titleMedium)
                    OutlinedTextField(name,{name=it},label={Text("Název *")},
                        modifier=Modifier.fillMaxWidth(),singleLine=true)
                    Box {
                        OutlinedButton(onClick={expanded=true}) {
                            Text("Typ: "+(reminderKinds.firstOrNull { it.first==category }?.second ?: category))
                        }
                        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) {
                            reminderKinds.forEach { (key,title) ->
                                DropdownMenuItem(text={Text(title)},onClick={
                                    category=key
                                    if (name.isBlank()) name=title
                                    expanded=false
                                })
                            }
                        }
                    }
                    OutlinedTextField(dueDate,{dueDate=it},
                        label={Text("Termín (RRRR-MM-DD), nepovinný")},
                        modifier=Modifier.fillMaxWidth(),singleLine=true)
                    OutlinedTextField(dueKm,{dueKm=it},
                        label={Text("Při stavu tachometru (km), nepovinné")},
                        modifier=Modifier.fillMaxWidth(),singleLine=true)
                    Text("Vyplň termín, tachometr nebo obojí.",
                        style=MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(thresholdDays,{thresholdDays=it},
                            label={Text("Dní předem")},singleLine=true,modifier=Modifier.weight(1f))
                        OutlinedTextField(thresholdKm,{thresholdKm=it},
                            label={Text("Km předem")},singleLine=true,modifier=Modifier.weight(1f))
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(repeatMonths,{repeatMonths=it},
                            label={Text("Opakovat za měsíců")},
                            singleLine=true,modifier=Modifier.weight(1f))
                        OutlinedTextField(repeatKm,{repeatKm=it},
                            label={Text("Opakovat za km")},
                            singleLine=true,modifier=Modifier.weight(1f))
                    }
                    if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Button(enabled=!saving && name.isNotBlank(),onClick={
                            val date=if(dueDate.isBlank()) null else
                                runCatching { LocalDate.parse(dueDate).atStartOfDay(
                                    ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
                            val km=dueKm.takeIf { it.isNotBlank() }?.toLongOrNull()
                            val months=repeatMonths.takeIf { it.isNotBlank() }?.toIntOrNull()
                            val interval=repeatKm.takeIf { it.isNotBlank() }?.toLongOrNull()
                            val days=thresholdDays.toIntOrNull()
                            val kmBefore=thresholdKm.toLongOrNull()
                            if (dueDate.isNotBlank() && date==null ||
                                dueKm.isNotBlank() && km==null ||
                                date==null && km==null ||
                                repeatMonths.isNotBlank() && months==null ||
                                repeatKm.isNotBlank() && interval==null ||
                                days==null || kmBefore==null) {
                                error="Zkontroluj termín, kilometry a intervaly."
                            } else {
                                saving=true; error=""
                                val source=selected
                                vm.saveReminder(ServiceReminder(
                                    id=source?.id ?: java.util.UUID.randomUUID().toString(),
                                    vehicleId=vehicleId,title=name,category=category,
                                    dueAt=date,dueOdometerKm=km,repeatMonths=months,
                                    repeatKm=interval,remindDaysBefore=days,
                                    remindKmBefore=kmBefore,
                                    createdAt=source?.createdAt ?: System.currentTimeMillis()
                                )) { ok ->
                                    saving=false
                                    if (ok) clear()
                                    else error="Připomínku nelze uložit. Zkontroluj všechna pole."
                                }
                            }
                        }) { Text(if(saving) "Ukládám…" else "Uložit připomínku") }
                        if (selected!=null) TextButton(onClick={clear()}) { Text("Zrušit") }
                    }
                }
            }
        }
        Text("Naplánované připomínky",style=MaterialTheme.typography.titleMedium)
        if (reminders.isEmpty()) GarageEmptyState(
            "Zatím žádné připomínky",
            "Nastav datum nebo nájezd pro STK, pojištění či příští servis.")
        reminders.forEach { reminder ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(reminder.title,style=MaterialTheme.typography.titleMedium)
                    val dueDateText=reminder.dueAt?.let {
                        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                    }
                    Text(listOfNotNull(dueDateText?.let { "Termín: $it" },
                        reminder.dueOdometerKm?.let { "$it km" })
                        .joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                    if (reminder.status=="COMPLETED") Text("Dokončeno",
                        color=MaterialTheme.colorScheme.primary)
                    else if (reminderIsDueSoon(reminder,vehicle?.odometerKm ?: 0L))
                        Text("Blíží se termín / limit",color=MaterialTheme.colorScheme.error)
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick={edit(reminder)}) { Text("Upravit") }
                        if (reminder.status=="ACTIVE") TextButton(onClick={
                            vm.completeReminder(vehicleId,reminder.id) {
                                if (!it) error="Dokončení připomínky se nepodařilo."
                            }
                        }) { Text("Hotovo") }
                        TextButton(onClick={confirmDelete=reminder.id}) {
                            Text("Smazat",color=MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(reminders.size) {
        hasPermission=Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED
    }
    if (confirmDelete!=null) AlertDialog(
        onDismissRequest={confirmDelete=null},title={Text("Smazat připomínku?")},
        text={Text("Připomínka bude trvale odstraněna.")},
        confirmButton={TextButton(onClick={
            val id=confirmDelete ?: return@TextButton
            confirmDelete=null
            vm.deleteReminder(vehicleId,id) {
                if (!it) error="Připomínku se nepodařilo odstranit."
            }
        }) { Text("Smazat") }},
        dismissButton={TextButton(onClick={confirmDelete=null}) { Text("Zrušit") }}
    )
}
