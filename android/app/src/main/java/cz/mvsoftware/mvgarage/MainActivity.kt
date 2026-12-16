package cz.mvsoftware.mvgarage

import android.os.Bundle
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.ui.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import cz.mvsoftware.mvgarage.data.VehicleEntity
import cz.mvsoftware.mvgarage.data.EnergySetup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.room.Room
import cz.mvsoftware.mvgarage.data.GarageDatabase
import cz.mvsoftware.mvgarage.data.GarageDatabaseProvider
import cz.mvsoftware.mvgarage.data.VehicleRepository
import cz.mvsoftware.mvgarage.data.FuelRepository
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val db = GarageDatabaseProvider.open(applicationContext)
        ReminderScheduler.register(applicationContext)
        val odometer = cz.mvsoftware.mvgarage.data.OdometerValidator(db.odometerDao())
        val factory = GarageViewModelFactory(
            VehicleRepository(db, db.vehicleDao()),
            FuelRepository(db, db.fuelDao(), db.vehicleDao(), odometer),
            cz.mvsoftware.mvgarage.data.ServiceRepository(db, db.serviceDao(), db.vehicleDao(), odometer),
            db.expenseDao(), db.incomeDao(), db.recordCategoryDao(), db, odometer, applicationContext
        )
        val auth = AuthClient(applicationContext)
        setContent {
            LaunchedEffect(Unit) { auth.restore() }
            val vm: GarageViewModel = viewModel(factory = factory)
            var intro by remember { mutableStateOf(true) }
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFFE83A32),
                background = Color(0xFF080808),
                surface = Color(0xFF171717),
                onBackground = Color(0xFFF4F4F4),
                onSurface = Color(0xFFF4F4F4)
            )) {
                if (intro) {
                    BrandIntro(onDone = { intro = false })
                } else {
                GarageShell(vm, auth)
                }
            }
        }
    }
}

@Composable
internal fun GarageScreen(vm: GarageViewModel, onOpen: (String) -> Unit) {
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var make by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var photoPath by remember { mutableStateOf("") }
    var addError by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var addEnergy by remember { mutableStateOf("PETROL") }
    var addSecondary by remember { mutableStateOf("") }
    var addCapacity by remember { mutableStateOf("") }
    var addSecondaryCapacity by remember { mutableStateOf("") }
    var addRange by remember { mutableStateOf("") }
    var addSecondaryRange by remember { mutableStateOf("") }
    val options = listOf("PETROL" to "Benzín", "DIESEL" to "Nafta",
        "LPG" to "LPG", "CNG" to "CNG", "ELECTRICITY" to "Elektřina",
        "HYDROGEN" to "Vodík", "OTHER" to "Jiné")
    fun parseCapacity(value: String): Long = runCatching {
        java.math.BigDecimal(value.trim().replace(',', '.'))
            .multiply(java.math.BigDecimal(1000)).longValueExact()
    }.getOrDefault(0L)
    val energySetup = EnergySetup(addEnergy, parseCapacity(addCapacity),
        addRange.toLongOrNull() ?: 0L, addSecondary,
        parseCapacity(addSecondaryCapacity), addSecondaryRange.toLongOrNull() ?: 0L)

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Moje garáž", style = MaterialTheme.typography.headlineLarge)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            if (vehicles.isEmpty()) {
                item {
                    GarageEmptyState(
                        "V garáži zatím nic není",
                        "Přidej své první vozidlo. Jeho záznamy pak budou dostupné i offline."
                    )
                }
            }
            items(vehicles, key = { it.id }) { vehicle ->
                Card(
                    modifier = Modifier.fillMaxWidth().height(110.dp)
                        .clickable(enabled = vehicle.canInteract) { onOpen(vehicle.id) },
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF202020))
                ) {
                    Row(
                        Modifier.fillMaxSize().padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        if (vehicle.photoPath.isNotBlank()) {
                            VehiclePhotoPreview(vehicle.photoPath, Modifier.size(74.dp))
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(vehicle.name, style = MaterialTheme.typography.titleLarge,
                                maxLines = 1)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                listOf(vehicle.make, vehicle.model)
                                    .filter { it.isNotBlank() }.joinToString(" ")
                                    .ifBlank { "Nezadáno" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFB0B0B0),
                                maxLines = 2
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                            Text(
                                vehicle.licensePlate.ifBlank { "Bez SPZ" },
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                maxLines = 1
                            )
                            if (!vehicle.canInteract) {
                                Text("Uzamčeno · tarif", color = Color.Gray)
                            } else if (vehicle.detailsDirty && vehicle.serverId != null) {
                                Text("Neodeslaná úprava", color = Color(0xFFFFC56D),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            if (vehicle.isPrimary) {
                                Spacer(Modifier.height(5.dp))
                                Text("primární vozidlo",
                                    color = Color(0xFFE83A32),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().height(110.dp)
                        .clickable { showAdd = true },
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF202020))
                ) {
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                    ) {
                        Text("+", color = Color(0xFFE83A32),
                            style = MaterialTheme.typography.headlineLarge)
                        Text("Přidat auto do garáže", color = Color.White,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { if (!adding) showAdd = false },
            title = { Text("Přidat auto do garáže") },
            text = {
                Column(modifier = Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Všechna vozidla budou zachována. Ve Free je aktivní jen primární vozidlo.",
                        style = MaterialTheme.typography.bodySmall)
                    VehiclePhotoControls(photoPath) { photoPath = it }
                    OutlinedTextField(name, { name = it },
                        keyboardOptions = CzechTextKeyboardOptions,
                        label = { Text("Název *") }, singleLine = true)
                    OutlinedTextField(make, { make = it },
                        keyboardOptions = CzechTextKeyboardOptions,
                        label = { Text("Značka") }, singleLine = true)
                    OutlinedTextField(model, { model = it },
                        keyboardOptions = CzechTextKeyboardOptions,
                        label = { Text("Model") }, singleLine = true)
                    var primaryMenu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { primaryMenu = true }) {
                            Text("Palivo: " + (options.firstOrNull { it.first == addEnergy }?.second ?: addEnergy))
                        }
                        DropdownMenu(expanded = primaryMenu, onDismissRequest = { primaryMenu = false }) {
                            options.forEach { (key,label) ->
                                DropdownMenuItem(text = { Text(label) }, onClick = {
                                    addEnergy = key
                                    if (addSecondary == key) addSecondary = ""
                                    primaryMenu = false
                                })
                            }
                        }
                    }
                    OutlinedTextField(addCapacity, { addCapacity = it },
                        label = { Text("Kapacita nádrže/baterie (" +
                            (if (addEnergy == "ELECTRICITY") "kWh" else if (addEnergy in listOf("CNG","HYDROGEN")) "kg" else "l") + ") *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true)
                    if (addEnergy == "ELECTRICITY") {
                        OutlinedTextField(addRange, { addRange = it },
                            label = { Text("Dojezd baterie (km) *") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true)
                    }
                    var secondaryMenu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { secondaryMenu = true }) {
                            Text("Druhý zdroj: " + if (addSecondary.isBlank()) "Žádný" else
                                (options.firstOrNull { it.first == addSecondary }?.second ?: addSecondary))
                        }
                        DropdownMenu(expanded = secondaryMenu, onDismissRequest = { secondaryMenu = false }) {
                            DropdownMenuItem(text = { Text("Žádný") }, onClick = {
                                addSecondary = ""; secondaryMenu = false
                            })
                            options.filter { it.first != addEnergy }.forEach { (key,label) ->
                                DropdownMenuItem(text = { Text(label) }, onClick = {
                                    addSecondary = key; secondaryMenu = false
                                })
                            }
                        }
                    }
                    if (addSecondary.isNotBlank()) {
                        OutlinedTextField(addSecondaryCapacity, { addSecondaryCapacity = it },
                            label = { Text("Kapacita druhého zdroje (" +
                                (if (addSecondary == "ELECTRICITY") "kWh" else if (addSecondary in listOf("CNG","HYDROGEN")) "kg" else "l") + ") *") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true)
                        if (addSecondary == "ELECTRICITY") OutlinedTextField(addSecondaryRange,
                            { addSecondaryRange = it }, label = { Text("Dojezd druhé baterie (km) *") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true)
                    }
                    if (addError) Text("Vozidlo se nepodařilo uložit.",
                        color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && energySetup.isValid() && !adding, onClick = {
                    adding = true
                    addError = false
                    vm.addVehicle(name, make, model, energySetup, photoPath) { success ->
                        adding = false
                        if (success) {
                            showAdd = false
                            name = ""
                            make = ""
                            model = ""
                            photoPath = ""
                        } else {
                            addError = true
                        }
                    }
                }) { Text(if (adding) "Ukládám…" else "Přidat") }
            },
            dismissButton = {
                TextButton(enabled = !adding, onClick = { showAdd = false }) {
                    Text("Zrušit")
                }
            }
        )
    }
}

@Composable
internal fun VehicleDetailScreen(vm: GarageViewModel, id: String, onBack: () -> Unit,
    auth: AuthClient, onSyncRequested: () -> Unit,
    onDocuments: () -> Unit, onReminders: () -> Unit, onStats: () -> Unit) {
    val vehicleFlow = remember(id) { vm.observeVehicle(id) }
    val vehicle by vehicleFlow.collectAsStateWithLifecycle(initialValue = null)
    var editing by remember(id) { mutableStateOf(false) }
    var confirmDelete by remember(id) { mutableStateOf(false) }
    var deleting by remember(id) { mutableStateOf(false) }
    var deleteError by remember(id) { mutableStateOf(false) }
    var resolveOpen by remember(id) { mutableStateOf(false) }
    var resolveBusy by remember(id) { mutableStateOf(false) }
    var resolveError by remember(id) { mutableStateOf("") }
    val resolveScope=rememberCoroutineScope()
    fun resolveConflict(keepLocal: Boolean) {
        resolveBusy=true; resolveError=""
        resolveScope.launch {
            try {
                val current=vehicle ?: throw IllegalStateException("Vozidlo není dostupné.")
                val server=auth.listRemoteVehicles().firstOrNull {
                    it.serverId==current.serverId
                } ?: throw IllegalStateException("Serverové vozidlo nebylo nalezeno.")
                if (!vm.resolveMetadataConflict(server,keepLocal)) {
                    throw IllegalStateException("Konflikt nelze vyřešit pro toto vozidlo.")
                }
                resolveOpen=false
                if (keepLocal) onSyncRequested()
            } catch (e: Exception) {
                resolveError=e.message ?: "Porovnání serverové verze se nezdařilo."
            } finally { resolveBusy=false }
        }
    }
    BackHandler(onBack = { if (editing) editing = false else onBack() })

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(onClick = { if (editing) editing = false else onBack() }) {
            Text(if (editing) "Zrušit" else "← Zpět do garáže")
        }
        val item = vehicle
        if (item == null) {
            Text("Načítání vozidla…")
        } else if (editing && item.canInteract) {
            VehicleEditor(item, vm, onSaved = { editing = false })
        } else {
            Text("Detail vozidla", style = MaterialTheme.typography.headlineLarge)
            Text(item.name, style = MaterialTheme.typography.headlineMedium, color = Color.White)
            if (item.photoPath.isNotBlank()) {
                VehiclePhotoPreview(item.photoPath, Modifier.fillMaxWidth().height(220.dp))
            }
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171717))) {
                Column(Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DetailRow("Značka", item.make)
                    DetailRow("Model", item.model)
                    DetailRow("SPZ", item.licensePlate)
                    DetailRow("VIN", item.vin)
                    DetailRow("Rok výroby", item.productionYear?.toString().orEmpty())
                    DetailRow("Motorizace", item.engine)
                    DetailRow("Palivo", item.fuelType)
                    DetailRow("Nájezd", "${item.odometerKm} km")
                    DetailRow("Poznámky", item.notes)
                    Text("Primární vozidlo", color = Color(0xFFE83A32))
                }
            }
            if (item.detailsDirty && item.serverId != null) {
                Text("Místní úpravy čekají na synchronizaci.",
                    color = Color(0xFFFFC56D),
                    style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { resolveOpen = true },
                    enabled = item.canInteract,
                    modifier = Modifier.fillMaxWidth()) {
                    Text("Porovnat a vyřešit změny")
                }
            }
            if (resolveError.isNotBlank()) GarageErrorMessage(resolveError)
            Button(onClick = { editing = true }, enabled = item.canInteract, modifier = Modifier.fillMaxWidth()) {
                Text("Upravit údaje vozidla")
            }
            Button(onClick=onDocuments,enabled=item.canInteract,modifier=Modifier.fillMaxWidth()) {
                Text("Dokumenty vozidla")
            }
            Button(onClick=onReminders,enabled=item.canInteract,modifier=Modifier.fillMaxWidth()) {
                Text("Servisní připomínky")
            }
            Button(onClick=onStats,enabled=item.canInteract,modifier=Modifier.fillMaxWidth()) {
                Text("Statistiky a náklady")
            }
            if (item.canInteract && item.serverId == null) {
                OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Odstranit vozidlo", color = MaterialTheme.colorScheme.error)
                }
            } else if (item.serverId != null) {
                Text("Serverově synchronizované vozidlo nelze odstranit bez podpory backendu.",
                    style = MaterialTheme.typography.bodySmall)
            }
            if (deleteError) Text("Vozidlo se nepodařilo odstranit.",
                color = MaterialTheme.colorScheme.error)
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { if (!deleting) confirmDelete = false },
            title = { Text("Opravdu odstranit vozidlo?") },
            text = { Text("Smazáním vozidla nevratně odstraníš také všechna jeho " +
                "tankování, servisní záznamy, příjmy a výdaje. Akci nelze vrátit.") },
            confirmButton = {
                TextButton(enabled = !deleting, onClick = {
                    deleting = true
                    vm.deleteVehicle(id) { ok ->
                        deleting = false
                        confirmDelete = false
                        if (ok) {
                            onBack()
                        } else deleteError = true
                    }
                }) { Text("Nevratně odstranit", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(enabled = !deleting, onClick = { confirmDelete = false }) {
                    Text("Zrušit")
                }
            }
        )
    }
    if (resolveOpen) {
        AlertDialog(
            onDismissRequest={ if(!resolveBusy) resolveOpen=false },
            title={Text("Které údaje zachovat?")},
            text={Text("Server může obsahovat změny z jiného zařízení. " +
                "„Ponechat místní“ nastaví místní údaje pro bezpečné odeslání. " +
                "„Přijmout server“ zahodí místní úpravy názvu, SPZ a dalších údajů. " +
                "Záznamy tankování, servisu a dokumenty se tím nemažou.")},
            confirmButton={
                TextButton(enabled=!resolveBusy,onClick={resolveConflict(true)}) {
                    Text("Ponechat místní")
                }
            },
            dismissButton={
                Row {
                    TextButton(enabled=!resolveBusy,onClick={resolveConflict(false)}) {
                        Text("Přijmout server")
                    }
                    TextButton(enabled=!resolveBusy,onClick={resolveOpen=false}) {
                        Text("Zrušit")
                    }
                }
            }
        )
    }

}

@Composable
private fun DetailRow(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Color(0xFFA4A4A4))
        Text(value.ifBlank { "Neuvedeno" }, color = Color.White)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VehicleEditor(vehicle: VehicleEntity, vm: GarageViewModel, onSaved: () -> Unit) {
    var name by remember(vehicle.id) { mutableStateOf(vehicle.name) }
    var make by remember(vehicle.id) { mutableStateOf(vehicle.make) }
    var model by remember(vehicle.id) { mutableStateOf(vehicle.model) }
    var plate by remember(vehicle.id) { mutableStateOf(vehicle.licensePlate) }
    var vin by remember(vehicle.id) { mutableStateOf(vehicle.vin) }
    var year by remember(vehicle.id) { mutableStateOf(vehicle.productionYear?.toString().orEmpty()) }
    var engine by remember(vehicle.id) { mutableStateOf(vehicle.engine) }
    var fuel by remember(vehicle.id) { mutableStateOf(vehicle.fuelType) }
    var km by remember(vehicle.id) { mutableStateOf(vehicle.odometerKm.toString()) }
    var notes by remember(vehicle.id) { mutableStateOf(vehicle.notes) }
    var photoPath by remember(vehicle.id) { mutableStateOf(vehicle.photoPath) }
    var primaryEnergy by remember(vehicle.id) { mutableStateOf(vehicle.fuelType.uppercase().takeIf { it in setOf("PETROL","DIESEL","LPG","CNG","ELECTRICITY","HYDROGEN","OTHER") } ?: "PETROL") }
    var secondaryEnergy by remember(vehicle.id) { mutableStateOf(vehicle.secondaryFuelType) }
    var capacity by remember(vehicle.id) { mutableStateOf(if (vehicle.primaryCapacityMilli > 0) (vehicle.primaryCapacityMilli / 1000.0).toString() else "") }
    var secondaryCapacity by remember(vehicle.id) { mutableStateOf(if (vehicle.secondaryCapacityMilli > 0) (vehicle.secondaryCapacityMilli / 1000.0).toString() else "") }
    var energyRange by remember(vehicle.id) { mutableStateOf(vehicle.primaryRangeKm.takeIf { it > 0 }?.toString().orEmpty()) }
    var secondaryRange by remember(vehicle.id) { mutableStateOf(vehicle.secondaryRangeKm.takeIf { it > 0 }?.toString().orEmpty()) }
    var energyError by remember { mutableStateOf(false) }

    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }

    val parsedYear = year.toIntOrNull()
    val parsedKm = km.toLongOrNull()
    val normalizedVin = vin.trim().uppercase()
    val validVin = normalizedVin.isBlank() ||
        normalizedVin.matches(Regex("[A-HJ-NPR-Z0-9]{17}"))
    val valid = name.isNotBlank() && (year.isBlank() || parsedYear != null &&
        parsedYear in 1886..2100) && parsedKm != null && parsedKm >= 0 && validVin

    Text("Upravit vozidlo", style = MaterialTheme.typography.headlineMedium)
    VehiclePhotoControls(photoPath) { photoPath = it }
    OutlinedTextField(name, { name = it },
        keyboardOptions = CzechTextKeyboardOptions, label = { Text("Název vozidla *") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(make, { make = it },
        keyboardOptions = CzechTextKeyboardOptions, label = { Text("Značka") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(model, { model = it },
        keyboardOptions = CzechTextKeyboardOptions, label = { Text("Model") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(plate, { plate = it }, label = { Text("SPZ") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(vin, { vin = it }, label = { Text("VIN – 17 znaků") },
        isError = !validVin, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(year, { year = it }, label = { Text("Rok výroby") },
        isError = year.isNotBlank() && (parsedYear == null || parsedYear !in 1886..2100),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(engine, { engine = it }, label = { Text("Motorizace") },
        keyboardOptions = CzechTextKeyboardOptions,
        modifier = Modifier.fillMaxWidth())
    Text("Zdroje energie (1–2)", style = MaterialTheme.typography.titleMedium)
    val energyOptions = listOf("PETROL" to "Benzín", "DIESEL" to "Nafta",
        "LPG" to "LPG", "CNG" to "CNG", "ELECTRICITY" to "Elektřina",
        "HYDROGEN" to "Vodík", "OTHER" to "Jiné")
    var primaryOpen by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = primaryOpen, onExpandedChange = { primaryOpen = it }) {
        OutlinedTextField(energyOptions.firstOrNull { it.first == primaryEnergy }?.second.orEmpty(),
            {}, readOnly = true, label = { Text("Primární zdroj") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = primaryOpen) },
            modifier = Modifier.menuAnchor().fillMaxWidth())
        ExposedDropdownMenu(expanded = primaryOpen, onDismissRequest = { primaryOpen = false }) {
            energyOptions.forEach { (id, title) ->
                DropdownMenuItem(text = { Text(title) }, onClick = {
                    primaryEnergy = id
                    if (secondaryEnergy == id) secondaryEnergy = ""
                    primaryOpen = false
                })
            }
        }
    }
    OutlinedTextField(capacity, { capacity = it },
        label = { Text("Kapacita primární nádrže / baterie (" + if (primaryEnergy == "ELECTRICITY") "kWh)" else if (primaryEnergy in listOf("CNG","HYDROGEN")) "kg)" else "l)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
    if (primaryEnergy == "ELECTRICITY") {
        OutlinedTextField(energyRange, { energyRange = it }, label = { Text("Dojezd baterie při 100 % (km)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
    }
    var secondaryOpen by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = secondaryOpen, onExpandedChange = { secondaryOpen = it }) {
        OutlinedTextField(if (secondaryEnergy.isBlank()) "Bez druhého zdroje" else energyOptions.firstOrNull { it.first == secondaryEnergy }?.second.orEmpty(),
            {}, readOnly = true, label = { Text("Sekundární zdroj") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = secondaryOpen) },
            modifier = Modifier.menuAnchor().fillMaxWidth())
        ExposedDropdownMenu(expanded = secondaryOpen, onDismissRequest = { secondaryOpen = false }) {
            DropdownMenuItem(text = { Text("Bez druhého zdroje") }, onClick = { secondaryEnergy = ""; secondaryOpen = false })
            energyOptions.filter { it.first != primaryEnergy }.forEach { (id, title) ->
                DropdownMenuItem(text = { Text(title) }, onClick = { secondaryEnergy = id; secondaryOpen = false })
            }
        }
    }
    if (secondaryEnergy.isNotBlank()) {
        OutlinedTextField(secondaryCapacity, { secondaryCapacity = it },
            label = { Text("Kapacita druhé nádrže / baterie (" + if (secondaryEnergy == "ELECTRICITY") "kWh)" else if (secondaryEnergy in listOf("CNG","HYDROGEN")) "kg)" else "l)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
        if (secondaryEnergy == "ELECTRICITY") {
            OutlinedTextField(secondaryRange, { secondaryRange = it },
                label = { Text("Dojezd druhé baterie při 100 % (km)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
        }
    }
    if (energyError) Text("Zkontroluj kapacity a dojezd zdrojů.", color = MaterialTheme.colorScheme.error)
    Button(onClick = {
        fun milli(value: String): Long? = runCatching {
            java.math.BigDecimal(value.replace(',', '.')).multiply(java.math.BigDecimal(1000)).longValueExact()
        }.getOrNull()
        val c = milli(capacity) ?: 0L
        val sc = if (secondaryEnergy.isBlank()) 0L else milli(secondaryCapacity) ?: 0L
        vm.saveEnergy(vehicle.id, primaryEnergy, secondaryEnergy, c, sc,
            energyRange.toLongOrNull() ?: 0L, secondaryRange.toLongOrNull() ?: 0L) {
            energyError = !it
        }
    }, modifier = Modifier.fillMaxWidth()) { Text("Uložit zdroje energie") }

    OutlinedTextField(km, { km = it }, label = { Text("Aktuální nájezd (km)") },
        isError = parsedKm == null || parsedKm < 0,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(notes, { notes = it }, label = { Text("Poznámky") },
        keyboardOptions = CzechTextKeyboardOptions,
        minLines = 2, modifier = Modifier.fillMaxWidth())
    if (error) Text("Údaje se nepodařilo uložit.", color = MaterialTheme.colorScheme.error)
    Button(
        enabled = valid && !saving,
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            saving = true
            vm.saveVehicle(vehicle.id, name, make, model, plate, normalizedVin,
                parsedYear, engine, primaryEnergy, parsedKm ?: 0L, notes, photoPath) { ok ->
                saving = false
                error = !ok
                if (ok) {
                    if (vehicle.photoPath.isNotBlank() && vehicle.photoPath != photoPath) {
                        java.io.File(vehicle.photoPath).delete()
                    }
                    onSaved()
                }
            }
        }
    ) { Text(if (saving) "Ukládám…" else "Uložit změny") }
}
