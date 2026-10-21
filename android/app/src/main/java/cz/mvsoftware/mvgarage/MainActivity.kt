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
import cz.mvsoftware.mvgarage.data.VehicleRepository
import cz.mvsoftware.mvgarage.data.FuelRepository

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val db = Room.databaseBuilder(applicationContext, GarageDatabase::class.java, "mvgarage.db")
            .addMigrations(GarageDatabase.MIGRATION_1_2, GarageDatabase.MIGRATION_2_3, GarageDatabase.MIGRATION_3_4, GarageDatabase.MIGRATION_4_5).build()
        val factory = GarageViewModelFactory(VehicleRepository(db.vehicleDao()), FuelRepository(db.fuelDao(), db.vehicleDao()))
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
    var addError by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }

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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Všechna vozidla budou zachována. Ve Free je aktivní jen primární vozidlo.",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(name, { name = it },
                        label = { Text("Název *") }, singleLine = true)
                    OutlinedTextField(make, { make = it },
                        label = { Text("Značka") }, singleLine = true)
                    OutlinedTextField(model, { model = it },
                        label = { Text("Model") }, singleLine = true)
                    if (addError) Text("Vozidlo se nepodařilo uložit.",
                        color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && !adding, onClick = {
                    adding = true
                    addError = false
                    vm.addVehicle(name, make, model) { success ->
                        adding = false
                        if (success) {
                            showAdd = false
                            name = ""
                            make = ""
                            model = ""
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
internal fun VehicleDetailScreen(vm: GarageViewModel, id: String, onBack: () -> Unit) {
    val vehicleFlow = remember(id) { vm.observeVehicle(id) }
    val vehicle by vehicleFlow.collectAsStateWithLifecycle(initialValue = null)
    var editing by remember(id) { mutableStateOf(false) }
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
            Button(onClick = { editing = true }, enabled = item.canInteract, modifier = Modifier.fillMaxWidth()) {
                Text("Upravit údaje vozidla")
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Color(0xFFA4A4A4))
        Text(value.ifBlank { "Neuvedeno" }, color = Color.White)
    }
}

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
    OutlinedTextField(name, { name = it }, label = { Text("Název vozidla *") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(make, { make = it }, label = { Text("Značka") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(model, { model = it }, label = { Text("Model") },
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
        modifier = Modifier.fillMaxWidth())
    OutlinedTextField(fuel, { fuel = it }, label = { Text("Druh paliva") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(km, { km = it }, label = { Text("Aktuální nájezd (km)") },
        isError = parsedKm == null || parsedKm < 0,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(notes, { notes = it }, label = { Text("Poznámky") },
        minLines = 2, modifier = Modifier.fillMaxWidth())
    if (error) Text("Údaje se nepodařilo uložit.", color = MaterialTheme.colorScheme.error)
    Button(
        enabled = valid && !saving,
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            saving = true
            vm.saveVehicle(vehicle.id, name, make, model, plate, normalizedVin,
                parsedYear, engine, fuel, parsedKm ?: 0L, notes) { ok ->
                saving = false
                error = !ok
                if (ok) onSaved()
            }
        }
    ) { Text(if (saving) "Ukládám…" else "Uložit změny") }
}
