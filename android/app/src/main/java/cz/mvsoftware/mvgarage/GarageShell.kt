package cz.mvsoftware.mvgarage

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import cz.mvsoftware.mvgarage.data.VehicleEntity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument

private val red = Color(0xFFE83A32)
private val panel = Color(0xFF202020)

@Composable
fun GarageShell(vm: GarageViewModel) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route ?: "home"
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    var selectedVehicleId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedVehicle = vehicles.firstOrNull { it.id == selectedVehicleId }
        ?: vehicles.firstOrNull { it.isPrimary } ?: vehicles.firstOrNull()
    LaunchedEffect(selectedVehicle?.id) {
        selectedVehicleId = selectedVehicle?.id
    }
    var actionsOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = actionsOpen) { actionsOpen = false }

    fun openTab(destination: String) {
        actionsOpen = false
        nav.navigate(destination) {
            popUpTo("home") { inclusive = false }
            launchSingleTop = true
        }
    }

    Scaffold(
        containerColor = Color(0xFF080808),
        topBar = {
            if (!route.startsWith("fuel/") && !route.startsWith("vehicle/")) {
                ActiveVehicleBar(
                    vehicles = vehicles,
                    selectedId = selectedVehicle?.id,
                    onSelect = { selectedVehicleId = it },
                    onGarage = { openTab("garage") }
                )
            }
        },
        bottomBar = {
            NavigationDock(
                selected = when {
                    route.startsWith("vehicle/") -> "garage"
                    route.startsWith("fuel/") -> "records"
                    else -> route
                },
                onTab = ::openTab,
                onPlus = { actionsOpen = !actionsOpen }
            )
        }
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets)) {
            NavHost(navController = nav, startDestination = "home") {
                composable("home") {
                    HomePage(
                        vehicleCount = vehicles.size,
                        vehicleName = selectedVehicle?.name,
                        onGarage = { openTab("garage") },
                        onRecords = { openTab("records") }
                    )
                }
                composable("garage") {
                    GarageScreen(vm, onOpen = { nav.navigate("vehicle/$it") })
                }
                composable("records") {
                    RecordsPage(vm, selectedVehicle?.id, selectedVehicle?.name)
                }
                composable("more") { MorePage() }
                composable(
                    "vehicle/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType })
                ) { entry ->
                    VehicleDetailScreen(vm, entry.arguments?.getString("id").orEmpty()) {
                        nav.popBackStack()
                    }
                }
                composable(
                    "fuel/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType })
                ) { entry ->
                    val id = entry.arguments?.getString("id").orEmpty()
                    FuelEntryPage(vm, id, onBack = { nav.popBackStack() })
                }
            }

            if (actionsOpen) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
                        .clickable { actionsOpen = false }
                )
                Column(
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .padding(start = 20.dp, end = 20.dp, bottom = 10.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF242424))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Nový záznam", color = Color.White,
                        style = MaterialTheme.typography.titleMedium)
                    Button(
                        enabled = selectedVehicle != null,
                        onClick = {
                            actionsOpen = false
                            selectedVehicle?.let { nav.navigate("fuel/${it.id}") }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("⛽  Tankování") }
                    if (selectedVehicle == null) {
                        Text("Nejdřív přidej vozidlo v Mojí garáži.",
                            color = Color(0xFFAAAAAA), fontSize = 12.sp)
                    }
                    Text("Další typy záznamů připravujeme.",
                        color = Color(0xFFAAAAAA), fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun ActiveVehicleBar(
    vehicles: List<VehicleEntity>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    onGarage: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val current = vehicles.firstOrNull { it.id == selectedId }
    Surface(color = Color(0xFF101010)) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text("AKTUÁLNÍ VOZIDLO", color = Color(0xFFA4A4A4),
                    fontSize = 10.sp, letterSpacing = 1.5.sp)
                Box {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(top = 5.dp)
                            .clickable(enabled = vehicles.isNotEmpty()) { expanded = true },
                        color = Color(0xFF242424),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(current?.name ?: "Nejprve přidej vozidlo",
                                    color = Color.White, fontWeight = FontWeight.SemiBold)
                                if (current != null) {
                                    val subtitle = listOf(current.make, current.model)
                                        .filter { it.isNotBlank() }.joinToString(" ")
                                    if (subtitle.isNotEmpty()) {
                                        Text(subtitle, color = Color(0xFFAAAAAA), fontSize = 11.sp)
                                    }
                                }
                            }
                            Text(if (vehicles.isEmpty()) "–" else "⌄",
                                color = red, fontSize = 23.sp)
                        }
                    }
                    DropdownMenu(
                        expanded = expanded && vehicles.isNotEmpty(),
                        onDismissRequest = { expanded = false }
                    ) {
                        vehicles.forEach { vehicle ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(vehicle.name)
                                        Text(listOf(vehicle.make, vehicle.model)
                                            .filter { it.isNotBlank() }.joinToString(" "),
                                            fontSize = 11.sp, color = Color(0xFFA4A4A4))
                                    }
                                },
                                leadingIcon = {
                                    if (vehicle.id == selectedId) Text("✓", color = red)
                                },
                                onClick = {
                                    onSelect(vehicle.id)
                                    expanded = false
                                }
                            )
                        }
                    }
                }
            }
            TextButton(onClick = onGarage) {
                Text("Garáž", color = red)
            }
        }
    }
}

@Composable
private fun NavigationDock(
    selected: String,
    onTab: (String) -> Unit,
    onPlus: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxWidth().height(96.dp)
            .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
    ) {
        Row(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .height(70.dp).clip(RoundedCornerShape(26.dp))
                .background(panel.copy(alpha = 0.92f)).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            DockTab("⌂", "Domů", selected == "home", Modifier.weight(1f)) { onTab("home") }
            DockTab("▣", "Garáž", selected == "garage", Modifier.weight(1f)) { onTab("garage") }
            Spacer(Modifier.width(68.dp))
            DockTab("▤", "Záznamy", selected == "records", Modifier.weight(1f)) { onTab("records") }
            DockTab("•••", "Další", selected == "more", Modifier.weight(1f)) { onTab("more") }
        }
        Box(
            modifier = Modifier.align(Alignment.TopCenter).size(64.dp)
                .clip(RoundedCornerShape(20.dp)).background(red)
                .clickable(onClick = onPlus),
            contentAlignment = Alignment.Center
        ) {
            Text("+", color = Color.White, fontSize = 42.sp,
                fontWeight = FontWeight.Light, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun DockTab(
    symbol: String, label: String, active: Boolean, modifier: Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier.fillMaxHeight().clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(symbol, fontSize = 21.sp, color = if (active) red else Color(0xFFB8B8B8),
            fontWeight = FontWeight.Bold)
        Text(label, fontSize = 10.sp, color = if (active) Color.White else Color(0xFFA5A5A5),
            maxLines = 1)
    }
}

@Composable
private fun HomePage(
    vehicleCount: Int,
    vehicleName: String?,
    onGarage: () -> Unit,
    onRecords: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text("MV GARAGE", color = red, fontWeight = FontWeight.Bold,
            letterSpacing = 3.sp)
        Text("Přehled", style = MaterialTheme.typography.headlineLarge)
        Text("Všechno důležité o tvém vozidle na jednom místě.",
            color = Color(0xFFA4A4A4))
        Card(onClick = onGarage, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("MOJE GARÁŽ", color = red, letterSpacing = 2.sp, fontSize = 12.sp)
                Text(vehicleName ?: "Zatím žádné vozidlo",
                    style = MaterialTheme.typography.headlineSmall)
                Text("Počet vozidel: $vehicleCount")
                Text("Otevřít garáž →", color = red)
            }
        }
        Card(onClick = onRecords, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ZÁZNAMY", color = red, letterSpacing = 2.sp, fontSize = 12.sp)
                Text("Tankování a provozní náklady",
                    style = MaterialTheme.typography.titleLarge)
                Text("Zobrazit záznamy →", color = red)
            }
        }
    }
}

@Composable
private fun RecordsPage(vm: GarageViewModel, vehicleId: String?, name: String?) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Záznamy", style = MaterialTheme.typography.headlineLarge)
        if (vehicleId == null) {
            Text("Nejprve si přidej vozidlo v sekci Moje garáž.")
        } else {
            Text(name.orEmpty(), color = Color(0xFFA4A4A4))
            FuelHistory(vehicleId, vm)
        }
    }
}

@Composable
private fun MorePage() {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Další", style = MaterialTheme.typography.headlineLarge)
        Text("Nastavení, profil a další funkce budou dostupné v dalších verzích.",
            color = Color(0xFFA4A4A4))
    }
}

@Composable
private fun FuelEntryPage(vm: GarageViewModel, id: String, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack) { Text("← Zpět") }
        FuelEditor(id, vm, onSaved = onBack)
    }
}
