package cz.mvsoftware.mvgarage

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private val accent = Color(0xFFE83A32)
private val muted = Color(0xFFA4A4A4)
private val surface = Color(0xFF1B1B1B)

@Composable
fun MorePage(auth: AuthClient, onProfile: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Další", style = MaterialTheme.typography.headlineLarge)
        Card(
            onClick = onProfile,
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = surface),
            shape = RoundedCornerShape(18.dp)
        ) {
            Row(Modifier.fillMaxWidth().padding(20.dp),
                horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("Můj profil", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(5.dp))
                    Text(if (auth.user == null) "Host • Free" else "Přihlášený účet • Free", color = muted)
                }
                Text("›", color = accent, fontSize = 25.sp)
            }
        }
        Text("Nastavení a další funkce budeme postupně doplňovat.",
            color = muted)
    }
}

@Composable
fun AccountProfilePage(vm: GarageViewModel, auth: AuthClient, onBack: () -> Unit, onAuth: () -> Unit) {
    BackHandler(onBack = onBack)
    val vehicles by vm.vehicles.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var confirmImport by remember { mutableStateOf(false) }
    var importStatus by remember { mutableStateOf("") }
    val vehicle = vehicles.firstOrNull { it.isPrimary } ?: vehicles.firstOrNull()
    val fuelEntries by (remember(vehicle?.id) {
        vehicle?.id?.let(vm::observeFuel)
    } ?: flowOf(emptyList())).collectAsStateWithLifecycle(initialValue = emptyList())
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        TextButton(onClick = onBack) { Text("← Zpět") }
        Text("Můj profil", style = MaterialTheme.typography.headlineLarge)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = surface),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(auth.user?.displayName?.takeIf { it.isNotBlank() } ?: auth.user?.email ?: "Nepřihlášený uživatel",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
                Text(if (auth.user == null) "Free • lokální režim" else "Přihlášený účet • lokální data", color = accent)
                Text("Vozidla se po přihlášení synchronizují s účtem. Tankování se synchronizuje po přihlášení a při přidání nového záznamu.",
                    color = muted)
            }
        }
        Text("Moje data v telefonu", style = MaterialTheme.typography.titleMedium)
        Card(
            colors = CardDefaults.cardColors(containerColor = surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Vozidla: ${vehicles.size}")
                Text("Tankování: ${fuelEntries.size}")
                Text("Lokální databáze Room • aktivní", color = muted, fontSize = 12.sp)
            }
        }
        Text("Zabezpečení a zálohování", style = MaterialTheme.typography.titleMedium)
        Card(colors = CardDefaults.cardColors(containerColor = surface),
            modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Centrální synchronizace")
                Text("Automatická synchronizace vozidel po přihlášení. Tankování se ukládá lokálně a automaticky přenáší.",
                    color = muted, fontSize = 12.sp)
                HorizontalDivider(color = Color(0xFF303030))
                Text("Google Drive záloha")
                Text("Zatím není implementována. Data se nyní automaticky nezálohují na Drive.",
                    color = muted, fontSize = 12.sp)
            }
        }
        Text("Účet a předplatné", style = MaterialTheme.typography.titleMedium)
        Card(colors = CardDefaults.cardColors(containerColor = surface),
            modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Free", color = accent, fontWeight = FontWeight.Bold)
                Text("1 vozidlo • 1 řidič", color = muted)
                HorizontalDivider(color = Color(0xFF303030))
                Text("Premium", fontWeight = FontWeight.SemiBold)
                Text("Až 10 vozidel • 5 řidičů celkem včetně vlastníka",
                    color = muted, fontSize = 12.sp)
                HorizontalDivider(color = Color(0xFF303030))
                Text("Fleet", fontWeight = FontWeight.SemiBold)
                Text("Počet vozidel podle tarifu • neomezeně řidičů",
                    color = muted, fontSize = 12.sp)
            }
        }
        OutlinedButton(
            onClick = onAuth,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (auth.user == null) "Registrace / přihlášení" else "Správa přihlášení")
        }
        if (auth.user != null && vehicles.isNotEmpty()) {
            Button(enabled = !auth.busy, onClick = { confirmImport = true },
                modifier = Modifier.fillMaxWidth()) { Text("Přenést vozidla do účtu") }
        }
        if (importStatus.isNotBlank()) Text(importStatus, color = muted)
        if (confirmImport) AlertDialog(
            onDismissRequest = { confirmImport = false },
            title = { Text("Přenést vozidla?") },
            text = { Text("Odešleme vozidla na server. Lokální data zůstanou zachovaná. " +
                "Tankování se nepřenáší. Free umožňuje jedno vozidlo.") },
            confirmButton = { TextButton(onClick = {
                confirmImport = false
                scope.launch {
                    try {
                        val created = auth.importVehicles(vehicles)
                        importStatus = "Přenos dokončen. Nových vozidel: $created."
                    } catch (e: Exception) {
                        importStatus = (e as? AuthFailure)?.message
                            ?: "Přenos selhal. Lokální data jsou zachovaná."
                    }
                }
            }) { Text("Potvrdit") } },
            dismissButton = { TextButton(onClick = { confirmImport = false }) {
                Text("Zrušit")
            } }
        )
        Text("Přihlášení synchronizuje vozidla. " +
            "Aktuální lokální záznamy zůstávají zachované.",
            color = muted, fontSize = 12.sp)
    }
}
