package cz.mvsoftware.mvgarage

import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import cz.mvsoftware.mvgarage.data.VehicleEntity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument

private val red = Color(0xFFE83A32)
private val panel = Color(0xFF202020)

@Composable
fun GarageShell(vm: GarageViewModel, auth: AuthClient) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route ?: "home"
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var onlineEpoch by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val manager=context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val reconnect = ReconnectTracker<Network>()
        val callback=object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network,
                capabilities: NetworkCapabilities) {
                val usable = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                scope.launch {
                    if (reconnect.changed(network, usable)) onlineEpoch++
                }
            }
            override fun onLost(network: Network) {
                scope.launch { reconnect.lost(network) }
            }
        }
        val registered=runCatching { manager.registerDefaultNetworkCallback(callback) }.isSuccess
        onDispose {
            if(registered) runCatching { manager.unregisterNetworkCallback(callback) }
        }
    }
    var mergeChoices by remember { mutableStateOf<List<RemoteVehicle>?>(null) }
    var syncError by remember { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }
    var syncedAt by rememberSaveable { mutableLongStateOf(0L) }
    val syncMutex = remember { Mutex() }
    val connectivity = remember(context) {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }
    fun hasInternet(): Boolean {
        val network = connectivity.activeNetwork ?: return false
        return connectivity.getNetworkCapabilities(network)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    suspend fun reconcileEnergy(account: String) {
        val pending = vm.syncSnapshot().filter {
            it.syncAccount == account && it.serverId != null && it.energyDirty &&
                it.primaryCapacityMilli > 0 && it.canInteract
        }
        for (vehicle in pending) {
            auth.updateRemoteEnergy(vehicle)
            vm.energySynced(vehicle.id)
        }
        vm.acceptRemoteEnergy(account, auth.listRemoteEnergy())
    }

    suspend fun reconcileFuel(account: String) {
        val snapshot = vm.syncSnapshot().filter { it.syncAccount == account && it.serverId != null }
        val byLocalId = snapshot.associate { it.id to requireNotNull(it.serverId) }
        val byServerId = snapshot.associate { requireNotNull(it.serverId) to it.id }
        val localEntries = vm.fuelSnapshot().filter { byLocalId.containsKey(it.vehicleId) }
        // Immutable record IDs make this safe to replay after network timeouts.
        // Upload only active vehicles; locked vehicles remain read-only.
        val active = snapshot.filter { it.canInteract }.map { it.id }.toSet()
        auth.uploadFuel(localEntries.filter { it.vehicleId in active }, byLocalId)
        val downloaded = auth.downloadFuel().mapNotNull { (serverId, entry) ->
            byServerId[serverId]?.let { entry.copy(vehicleId = it) }
        }
        vm.acceptFuelRemote(downloaded)
        auth.syncReceiptUploads(localEntries.filter { it.vehicleId in active })
        val current = vm.fuelSnapshot().filter { it.vehicleId in active }
        for ((id, path) in auth.downloadMissingReceipts(current)) vm.attachFuelReceipt(id, path)
    }

    suspend fun reconcileService(account: String) {
        vm.claimGuestServiceActions(account)
        val localVehicles = vm.syncSnapshot()
        val plan = planServiceUploads(localVehicles, vm.serviceSnapshot(), account)
        val catalog = vm.serviceCustomSnapshot(account)
        // Counts only: never log account identifiers, notes or service contents.
        android.util.Log.i("MVGarageSync", "Service local=${plan.localCount}, eligible=${plan.entries.size}, unlinked=${plan.unlinkedCount}, ownerMismatch=${plan.ownerMismatchCount}, locked=${plan.lockedCount}, catalog=${catalog.size}")
        val failures = mutableListOf<String>()
        suspend fun attempt(label: String, work: suspend () -> Unit) {
            try { work() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { failures += "$label: " + (e.message ?: "neznámá chyba") }
        }
        attempt("Katalog") {
            val remoteCustom = auth.syncServiceCatalog(account, catalog)
            vm.acceptServiceCustom(account, remoteCustom)
        }
        attempt("Odeslání servisu") {
            auth.uploadServices(plan.entries, plan.byLocalId)
        }
        attempt("Načtení servisu") {
            val remote = auth.downloadServices(account)
            val downloaded = remote.mapNotNull { record ->
                plan.byServerId[record.event.vehicleId]?.let { localId ->
                    record.copy(event=record.event.copy(vehicleId=localId))
                }
            }
            vm.acceptServiceRemote(downloaded, plan.active)
            val remoteIds = remote.map { it.event.id }.toSet()
            val missing = plan.entries.count { it.event.id !in remoteIds }
            if (missing > 0) failures += "$missing servisních záznamů server nepotvrdil."
        }
        if (plan.unlinkedCount > 0) failures += "${plan.unlinkedCount} servisních záznamů čeká na propojení vozidla."
        if (plan.ownerMismatchCount > 0) failures += "${plan.ownerMismatchCount} servisních záznamů patří jinému účtu; nebyly odeslány."
        if (failures.isNotEmpty()) throw AuthFailure(failures.joinToString(" | "))
    }

    /**
     * All triggers (login, reconnect, resume and entry save) share one mutex.
     * Each upload remains retryable and is isolated from other categories.
     */
    suspend fun syncAll(account: String) {
        if (auth.user?.email != account || !hasInternet()) return
        syncMutex.withLock {
            if (auth.user?.email != account || !hasInternet()) return@withLock
            syncing = true
            syncError = null
            try {
                val local = vm.syncSnapshot()
                val remote = auth.listRemoteVehicles()
                val pending = pendingVehicleImports(local, remote, account)
                if (remote.isNotEmpty() && pending.isNotEmpty()) {
                    mergeChoices = remote
                    return@withLock
                }
                if (pending.isNotEmpty()) {
                    auth.importVehicles(pending)
                    vm.acceptRemote(account, auth.listRemoteVehicles())
                } else {
                    vm.acceptRemote(account, remote)
                }

                val errors = mutableListOf<String>()
                suspend fun attempt(label: String, work: suspend () -> Unit) {
                    try {
                        work()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errors += "$label: " + (e.message ?: "neznámá chyba")
                    }
                }
                for (vehicle in vm.pendingMetadata(account)) {
                    attempt("Vozidlo: " + vehicle.name) {
                        val serverVersion = auth.updateRemoteMetadata(vehicle)
                        vm.metadataSynced(vehicle, serverVersion)
                    }
                }
                attempt("Zdroje energie") { reconcileEnergy(account) }
                attempt("Tankování a účtenky") { reconcileFuel(account) }
                attempt("Servis") { reconcileService(account) }
                // Version/plan changes caused by an energy update (or a second
                // device) must be reflected locally before the next edit.
                attempt("Aktualizace stavu účtu") {
                    vm.acceptRemote(account, auth.listRemoteVehicles())
                }
                if (errors.isNotEmpty()) {
                    syncError = "Některá data zatím nejsou synchronizovaná. " +
                        "Zůstávají bezpečně uložená v telefonu. " +
                        errors.joinToString(" | ").take(550)
                } else {
                    syncedAt = System.currentTimeMillis()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                syncError = e.message ?: "Synchronizace neproběhla. Lokální data zůstala zachována."
            } finally {
                syncing = false
            }
        }
    }

    LaunchedEffect(auth.user?.email) {
        val account = auth.user?.email
        vm.setVisibleAccount(account)
        if (account != null) {
            vm.claimGuestServiceActions(account)
            syncAll(account)
        } else {
            mergeChoices = null
            syncError = null
        }
    }
    // Do not cancel a running login sync on network capability updates.
    LaunchedEffect(onlineEpoch) {
        if (onlineEpoch > 0) auth.user?.email?.let { account ->
            scope.launch { syncAll(account) }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        auth.user?.email?.let { account ->
            scope.launch { syncAll(account) }
        }
    }
    val pendingEnergyIds = vehicles.filter {
        it.energyDirty && it.serverId != null && it.canInteract
    }.map { it.id to it.primaryCapacityMilli }
    LaunchedEffect(auth.user?.email, pendingEnergyIds) {
        val account = auth.user?.email
        if (account != null && pendingEnergyIds.isNotEmpty()) syncAll(account)
    }
    val choices = mergeChoices
    if (choices != null) {
        val account = auth.user?.email
        val local = vehicles.filter {
            it.serverId == null && (it.syncAccount == null || it.syncAccount == account)
        }
        var selection by remember(choices) {
            mutableStateOf(choices.firstOrNull { it.isPrimary }?.serverId ?: choices.first().serverId)
        }
        AlertDialog(
            onDismissRequest = { mergeChoices = null },
            title = { Text("Vyber primární vozidlo") },
            text = {
                Column {
                    Text("Všechna vozidla zůstanou zachována. Free zpřístupní pouze primární.")
                    choices.forEach { vehicle ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = selection == vehicle.serverId,
                                onClick = { selection = vehicle.serverId }
                            )
                            Text(vehicle.name + " · účet")
                        }
                    }
                    local.forEach { vehicle ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = selection == "local:" + vehicle.id,
                                onClick = { selection = "local:" + vehicle.id }
                            )
                            Text(vehicle.name + " · telefon")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    mergeChoices = null
                    scope.launch {
                        try {
                            auth.importVehicles(local)
                            val merged = auth.listRemoteVehicles()
                            val target = if (selection.startsWith("local:")) {
                                merged.firstOrNull {
                                    it.localId == selection.removePrefix("local:")
                                }?.serverId
                            } else selection
                            if (target == null) throw AuthFailure("Primární vozidlo nebylo nalezeno.")
                            auth.choosePrimary(target)
                            vm.acceptRemote(account ?: return@launch, auth.listRemoteVehicles())
                            syncAll(account)
                        } catch (e: Exception) {
                            syncError = e.message ?: "Synchronizace se nezdařila."
                        }
                    }
                }) { Text("Synchronizovat") }
            },
            dismissButton = {
                TextButton(onClick = { mergeChoices = null }) { Text("Později") }
            }
        )
    }
    var selectedVehicleId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedVehicle = vehicles.firstOrNull { it.id == selectedVehicleId && it.canInteract }
        ?: vehicles.firstOrNull { it.isPrimary && it.canInteract }
        ?: vehicles.firstOrNull { it.canInteract }
    LaunchedEffect(selectedVehicle?.id) {
        selectedVehicleId = selectedVehicle?.id
    }
    var actionsOpen by remember { mutableStateOf(false) }
    var recordFilter by remember { mutableStateOf(RecordFilter()) }
    var filtersOpen by remember { mutableStateOf(false) }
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
            if (!route.startsWith("vehicle/") && !route.startsWith("vehicle-")) {
                ActiveVehicleBar(
                    vehicles = vehicles,
                    selectedId = if (route.startsWith("record-detail/") || route.startsWith("record-edit/")) {
                         backStack?.arguments?.getString("vehicleId")
                     } else if (route.startsWith("fuel/") || route.startsWith("service/") ||
                         route.startsWith("expense/") || route.startsWith("income/")) {
                         backStack?.arguments?.getString("id")
                     } else selectedVehicle?.id,
                    selectorEnabled = !(route.startsWith("record-detail/") || route.startsWith("record-edit/") || route.startsWith("fuel/") ||
                         route.startsWith("service/") || route.startsWith("expense/") || route.startsWith("income/")),
                    onSelect = { selectedVehicleId = it },
                    onGarage = { openTab("garage") },
                    onFilter = if (route == "records") ({ filtersOpen = true }) else null
                )
            }
        },
        bottomBar = {
            NavigationDock(
                selected = when {
                    route.startsWith("vehicle/") || route.startsWith("vehicle-") -> "garage"
                    route == "profile" -> "more"
                    route.startsWith("fuel/") || route.startsWith("service/") ||
                         route.startsWith("expense/") || route.startsWith("income/") ||
                         route.startsWith("record-detail/") || route.startsWith("record-edit/") -> "records"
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
                        onRecords = { openTab("records") },
                        syncMessage = when {
                            auth.user == null -> null
                            syncing -> "Synchronizuji data s účtem…"
                            !hasInternet() -> "Offline režim – data zůstávají v telefonu"
                            mergeChoices != null -> "Vyber primární vozidlo pro synchronizaci"
                            syncError != null -> syncError
                            syncedAt > 0L -> "Data synchronizována"
                            else -> "Připojeno. Čekám na synchronizaci."
                        },
                        syncBusy = syncing,
                        syncProblem = syncError != null && hasInternet(),
                        onRetrySync = { auth.user?.email?.let { scope.launch { syncAll(it) } } }
                    )
                }
                composable("garage") {
                    GarageScreen(vm, onOpen = { nav.navigate("vehicle/$it") })
                }
                composable("records") {
                    RecordsTimeline(vm, selectedVehicle?.id, selectedVehicle?.name,
                        recordFilter, filtersOpen, { recordFilter = it }, { filtersOpen = false },
                         onOpenRecord = { kind, id ->
                             selectedVehicle?.let { vehicle ->
                                 nav.navigate("record-detail/" + vehicle.id + "/" + kind + "/" + id)
                             }
                         })
                }
                composable(
                     "record-detail/{vehicleId}/{kind}/{recordId}",
                     arguments = listOf(
                         navArgument("vehicleId") { type = NavType.StringType },
                         navArgument("kind") { type = NavType.StringType },
                         navArgument("recordId") { type = NavType.StringType }
                     )
                 ) { entry ->
                     RecordDetailScreen(
                         vm,
                         entry.arguments?.getString("vehicleId").orEmpty(),
                         entry.arguments?.getString("kind").orEmpty(),
                         entry.arguments?.getString("recordId").orEmpty(),
                         onBack = { nav.popBackStack() },
                         onEdit = { nav.navigate("record-edit/" +
                             entry.arguments?.getString("vehicleId").orEmpty() + "/" +
                             entry.arguments?.getString("kind").orEmpty() + "/" +
                             entry.arguments?.getString("recordId").orEmpty()) }
                     )
                 }
                 composable(
                     "record-edit/{vehicleId}/{kind}/{recordId}",
                     arguments = listOf(
                         navArgument("vehicleId") { type = NavType.StringType },
                         navArgument("kind") { type = NavType.StringType },
                         navArgument("recordId") { type = NavType.StringType }
                     )
                 ) { entry ->
                     RecordEditScreen(vm,
                         entry.arguments?.getString("vehicleId").orEmpty(),
                         entry.arguments?.getString("kind").orEmpty(),
                         entry.arguments?.getString("recordId").orEmpty(),
                         onBack = { nav.popBackStack() })
                 }
                 composable("more") { MorePage(auth, onProfile = { nav.navigate("profile") }) }
                composable("profile") { AccountProfilePage(vm, auth, onBack = { nav.popBackStack() }, onAuth = { nav.navigate("auth") }) }
                composable("auth") { AuthPage(auth, onBack = { nav.popBackStack() }) }
                composable(
                    "vehicle/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType })
                ) { entry ->
                    val id=entry.arguments?.getString("id").orEmpty()
                    VehicleDetailScreen(vm,id,
                        auth=auth,
                        onSyncRequested={
                            auth.user?.email?.let { account ->
                                scope.launch { syncAll(account) }
                            }
                        },
                        onBack={nav.popBackStack()},
                        onDocuments={nav.navigate("vehicle-documents/$id")},
                        onReminders={nav.navigate("vehicle-reminders/$id")},
                        onStats={nav.navigate("vehicle-statistics/$id")})
                }
                composable(
                    "vehicle-documents/{id}",
                    arguments=listOf(navArgument("id"){type=NavType.StringType})
                ) { entry ->
                    VehicleDocumentsScreen(vm,entry.arguments?.getString("id").orEmpty()) {
                        nav.popBackStack()
                    }
                }
                composable(
                    "vehicle-reminders/{id}",
                    arguments=listOf(navArgument("id"){type=NavType.StringType})
                ) { entry ->
                    VehicleRemindersScreen(vm,entry.arguments?.getString("id").orEmpty()) {
                        nav.popBackStack()
                    }
                }
                composable(
                    "vehicle-statistics/{id}",
                    arguments=listOf(navArgument("id"){type=NavType.StringType})
                ) { entry ->
                    VehicleStatisticsScreen(vm,entry.arguments?.getString("id").orEmpty()) {
                        nav.popBackStack()
                    }
                }
                composable(
                    "income/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType })
                ) { entry ->
                    IncomeEntryPage(vm, entry.arguments?.getString("id").orEmpty(),
                        onBack = { nav.popBackStack() })
                }
                composable(
                    "expense/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType })
                ) { entry ->
                    ExpenseEntryPage(vm, entry.arguments?.getString("id").orEmpty(),
                        onBack = { nav.popBackStack() })
                }
                composable(
                    "service/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType })
                ) { entry ->
                    ServiceEntryPage(vm, entry.arguments?.getString("id").orEmpty(),
                        onBack = { nav.popBackStack() },
                        onSaved = {
                            auth.user?.email?.let { account ->
                                scope.launch { syncAll(account) }
                            }
                        }
                    )
                }
                composable(
                    "fuel/{id}?energy={energy}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType },
                        navArgument("energy") {
                            type = NavType.StringType
                            defaultValue = ""
                        })
                ) { entry ->
                    val id = entry.arguments?.getString("id").orEmpty()
                    val energy = entry.arguments?.getString("energy").orEmpty()
                    FuelEntryPage(vm, id, energy, onBack = { nav.popBackStack() }, onSaved = {
                        val account = auth.user?.email
                        if (account != null) scope.launch { syncAll(account) }
                    })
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
                    val hasElectric = selectedVehicle?.fuelType == "ELECTRICITY" ||
                        selectedVehicle?.secondaryFuelType == "ELECTRICITY"
                    val hasCombustion = selectedVehicle != null && (
                        selectedVehicle.fuelType != "ELECTRICITY" ||
                        selectedVehicle.secondaryFuelType.isNotBlank() &&
                        selectedVehicle.secondaryFuelType != "ELECTRICITY")
                    if (hasCombustion) {
                        Button(
                            enabled = selectedVehicle?.canInteract == true,
                            onClick = {
                                actionsOpen = false
                                selectedVehicle?.let {
                                    val energy = if (it.fuelType == "ELECTRICITY")
                                        it.secondaryFuelType else it.fuelType
                                    nav.navigate("fuel/${it.id}?energy=$energy")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) { Text("⛽  Tankování") }
                    }
                    if (hasElectric) {
                        Button(
                            enabled = selectedVehicle?.canInteract == true,
                            onClick = {
                                actionsOpen = false
                                selectedVehicle?.let { nav.navigate("fuel/${it.id}?energy=ELECTRICITY") }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) { Text("⚡  Nabíjení") }
                    }
                    Button(enabled = selectedVehicle?.canInteract == true,
                        onClick = {
                            actionsOpen = false
                            selectedVehicle?.let { nav.navigate("service/${it.id}") }
                        }, modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)) {
                        Text("🔧  Servis")
                    }
                    Button(enabled = selectedVehicle?.canInteract == true,
                        onClick = {
                            actionsOpen = false
                            selectedVehicle?.let { nav.navigate("expense/${it.id}") }
                        }, modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)) {
                        Text("💳  Výdaj")
                    }
                    Button(enabled = selectedVehicle?.canInteract == true,
                        onClick = {
                            actionsOpen = false
                            selectedVehicle?.let { nav.navigate("income/${it.id}") }
                        }, modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)) {
                        Text("💰  Příjem")
                    }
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
    selectorEnabled: Boolean,
    onSelect: (String) -> Unit,
    onGarage: () -> Unit,
    onFilter: (() -> Unit)? = null
) {
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(selectorEnabled) { if (!selectorEnabled) expanded = false }
    val current = vehicles.firstOrNull { it.id == selectedId }
    Surface(color = Color(0xFF101010)) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BoxWithConstraints(Modifier.widthIn(max = 200.dp)) {
                val fieldWidth = maxWidth
                Surface(
                    modifier = Modifier.fillMaxWidth()
                        .clickable(enabled = selectorEnabled && vehicles.isNotEmpty()) {
                            expanded = true
                        },
                    color = Color(0xFF242424),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        Modifier.height(42.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            current?.name ?: "Vyber vozidlo",
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            color = Color.White,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp
                        )
                        Text(
                            if (selectorEnabled) "⌄" else "●",
                            color = if (selectorEnabled) red else Color(0xFF888888),
                            fontSize = if (selectorEnabled) 20.sp else 9.sp
                        )
                    }
                }
                DropdownMenu(
                    expanded = expanded && selectorEnabled && vehicles.isNotEmpty(),
                    onDismissRequest = { expanded = false },
                    modifier = Modifier.width(fieldWidth)
                        .background(Color(0xFF242424))
                ) {
                    vehicles.filter { it.canInteract }.forEach { vehicle ->
                        DropdownMenuItem(
                            text = {
                                Text(vehicle.name, maxLines = 1, color = Color.White)
                            },
                            trailingIcon = {
                                if (vehicle.id == selectedId) Text("✓", color = red)
                            },
                            onClick = {
                                expanded = false
                                onSelect(vehicle.id)
                            }
                        )
                    }
                }
            }
            TextButton(
                modifier = Modifier,
                onClick = onGarage,
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
            ) {
                Text("Garáž", color = red, fontSize = 13.sp)
            }
            if (onFilter != null) {
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onFilter) {
                    Text("☷", color = red, fontSize = 25.sp)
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
        if (label == "Garáž") {
            Icon(
                painter = painterResource(R.drawable.ic_car_nav),
                contentDescription = null,
                tint = if (active) red else Color(0xFFB8B8B8),
                modifier = Modifier.size(22.dp)
            )
        } else {
            Text(symbol, fontSize = 21.sp, color = if (active) red else Color(0xFFB8B8B8),
                fontWeight = FontWeight.Bold)
        }
        Text(label, fontSize = 10.sp, color = if (active) Color.White else Color(0xFFA5A5A5),
            maxLines = 1)
    }
}

@Composable
private fun HomePage(
    vehicleCount: Int,
    vehicleName: String?,
    onGarage: () -> Unit,
    onRecords: () -> Unit,
    syncMessage: String?,
    syncBusy: Boolean,
    syncProblem: Boolean,
    onRetrySync: () -> Unit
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
        if (syncMessage != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (syncBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(syncMessage, style = MaterialTheme.typography.bodySmall)
                    if (syncProblem && !syncBusy) {
                        TextButton(onClick = onRetrySync) { Text("Opakovat synchronizaci") }
                    }
                }
            }
        }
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
            ServiceHistory(vm, vehicleId)
        }
    }
}

@Composable
private fun FuelEntryPage(vm: GarageViewModel, id: String, initialEnergy: String = "", onBack: () -> Unit, onSaved: () -> Unit = {}) {
    BackHandler(onBack = onBack)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FuelEditor(id, vm, initialEnergy = initialEnergy, onSaved = { onSaved(); onBack() })
    }
}
