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
    val primaryVehicle = vehicles.firstOrNull { it.isPrimary } ?: vehicles.firstOrNull()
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
                        vehicleName = primaryVehicle?.name,
                        onGarage = { openTab("garage") },
                        onRecords = { openTab("records") }
                    )
                }
                composable("garage") {
                    GarageScreen(vm, onOpen = { nav.navigate("vehicle/$it") })
                }
                composable("records") {
                    RecordsPage(vm, primaryVehicle?.id, primaryVehicle?.name)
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
                        enabled = primaryVehicle != null,
                        onClick = {
                            actionsOpen = false
                            primaryVehicle?.let { nav.navigate("fuel/${it.id}") }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("⛽  Tankování") }
                    if (primaryVehicle == null) {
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
