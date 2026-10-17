package cz.mvsoftware.mvgarage

import android.os.Bundle
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.ui.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val db = Room.databaseBuilder(applicationContext, GarageDatabase::class.java, "mvgarage.db").build()
        val factory = GarageViewModelFactory(VehicleRepository(db.vehicleDao()))
        setContent {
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
                val nav = rememberNavController()
                NavHost(navController = nav, startDestination = "garage") {
                    composable("garage") { GarageScreen(vm, onOpen = { nav.navigate("vehicle/$it") }) }
                    composable("vehicle/{id}", arguments = listOf(
                        navArgument("id") { type = NavType.StringType }
                    )) { entry ->
                        VehicleDetailScreen(vm, entry.arguments?.getString("id").orEmpty()) {
                            nav.popBackStack()
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun GarageScreen(vm: GarageViewModel, onOpen: (String) -> Unit) {
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var make by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("MV Garage", style = MaterialTheme.typography.headlineLarge)
        if (vehicles.isEmpty()) {
            Text("Přidej své první vozidlo – offline Free verze.")
            OutlinedTextField(name, { name = it }, label = { Text("Název") })
            OutlinedTextField(make, { make = it }, label = { Text("Značka") })
            OutlinedTextField(model, { model = it }, label = { Text("Model") })
            Button(enabled = name.isNotBlank(), onClick = { vm.addVehicle(name, make, model) }) {
                Text("Přidat vozidlo")
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(vehicles, key = { it.id }) { vehicle ->
                    Card(Modifier.fillMaxWidth().clickable { onOpen(vehicle.id) }) {
                        Column(Modifier.padding(16.dp)) {
                            Text(vehicle.name, style = MaterialTheme.typography.titleLarge)
                            Text(listOf(vehicle.make, vehicle.model)
                                .filter { it.isNotBlank() }.joinToString(" "))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VehicleDetailScreen(vm: GarageViewModel, id: String, onBack: () -> Unit) {
    val vehicleFlow = remember(id) { vm.observeVehicle(id) }
    val vehicle by vehicleFlow.collectAsStateWithLifecycle(initialValue = null)
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Zpět do garáže") }
        Text("Detail vozidla", style = MaterialTheme.typography.headlineLarge, color = Color.White)
        val item = vehicle
        if (item == null) Text("Načítání vozidla…") else {
            Text(item.name, style = MaterialTheme.typography.titleLarge, color = Color.White)
            Text("Značka: ${item.make}", color = Color.White)
            Text("Model: ${item.model}", color = Color.White)
            Text("Tachometr: ${item.odometerKm} km", color = Color.White)
            Text("Primární vozidlo", color = Color(0xFFE83A32))
        }
    }
}
