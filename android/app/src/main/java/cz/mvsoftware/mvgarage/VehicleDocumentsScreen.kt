package cz.mvsoftware.mvgarage

import android.content.Intent
import android.net.Uri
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
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

private val documentCategories = listOf("Technický průkaz", "Pojištění",
    "STK / emise", "Servisní faktura", "Ostatní")

@Composable
fun VehicleDocumentsScreen(vm: GarageViewModel, vehicleId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val files by remember(vehicleId) { vm.observeDocuments(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val vehicle by remember(vehicleId) { vm.observeVehicle(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = null)
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(documentCategories[0]) }
    var expanded by remember { mutableStateOf(false) }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedPhoto by remember { mutableStateOf<File?>(null) }
    var cameraOpen by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var deleteId by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedUri = uri
            selectedPhoto = null
            if (title.isBlank()) title = "Dokument vozidla"
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick=onBack) { Text("← Zpět k vozidlu") }
        Text("Dokumenty vozidla", style=MaterialTheme.typography.headlineSmall)
        Text("Soubory zůstávají uložené v telefonu. Nesynchronizují se na server.",
            style=MaterialTheme.typography.bodySmall)
        if (vehicle?.canInteract != true) {
            Text("Toto vozidlo není dostupné.")
        } else {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text("Přidat dokument", style=MaterialTheme.typography.titleMedium)
                    OutlinedTextField(title,{title=it},label={Text("Název dokumentu")},
                        keyboardOptions=CzechTextKeyboardOptions,
                        modifier=Modifier.fillMaxWidth(),singleLine=true)
                    Box {
                        OutlinedButton(onClick={expanded=true}) { Text("Druh: $category") }
                        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) {
                            documentCategories.forEach { option ->
                                DropdownMenuItem(text={Text(option)}, onClick={
                                    category=option; expanded=false
                                })
                            }
                        }
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick={picker.launch(arrayOf("application/pdf", "image/*"))}) {
                            Text("Vybrat soubor")
                        }
                        OutlinedButton(onClick={cameraOpen=true}) { Text("Vyfotit") }
                    }
                    if (selectedUri != null || selectedPhoto != null) {
                        Text(if (selectedPhoto != null) "Nová fotografie vybrána"
                             else "Soubor vybrán",style=MaterialTheme.typography.bodySmall)
                        Button(modifier=Modifier.fillMaxWidth(),
                            enabled=title.isNotBlank() && !saving,onClick={
                            saving=true; error=""
                            vm.addDocument(vehicleId,title,category,selectedUri,selectedPhoto) { ok ->
                                saving=false
                                if (ok) {
                                    selectedPhoto?.delete()
                                    selectedPhoto=null; selectedUri=null; title=""
                                } else error="Dokument nelze uložit. Podporovány jsou PDF a obrázky do 20 MB."
                            }
                        }) { Text(if(saving) "Ukládám…" else "Uložit dokument") }
                    }
                    if (error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
                }
            }
            Text("Uložené dokumenty", style=MaterialTheme.typography.titleMedium)
            if (files.isEmpty()) GarageEmptyState(
                "Zatím žádné dokumenty",
                "Přidej PDF nebo fotografii technického průkazu, pojištění či faktury.")
            files.forEach { doc ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(doc.title,style=MaterialTheme.typography.titleMedium)
                        Text(doc.category+" · "+doc.originalName,
                            style=MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick={
                                try {
                                    val file=File(doc.filePath)
                                    require(file.isFile)
                                    val uri=FileProvider.getUriForFile(context,
                                        context.packageName+".fileprovider",file)
                                    context.startActivity(Intent(Intent.ACTION_VIEW)
                                        .setDataAndType(uri,doc.mimeType)
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                                } catch (_: Exception) {
                                    error="Soubor se nepodařilo otevřít."
                                }
                            }) { Text("Otevřít") }
                            TextButton(onClick={deleteId=doc.id}) {
                                Text("Smazat",color=MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
    if (cameraOpen) {
        CameraXCaptureDialog(folderName="vehicle_documents",
            title="Vyfotit dokument",
            onCaptured={photo->
                selectedPhoto?.delete()
                selectedPhoto=photo; selectedUri=null
                if(title.isBlank()) title="Fotografie dokumentu"
                cameraOpen=false
            },onDismiss={cameraOpen=false})
    }
    if (deleteId != null) {
        AlertDialog(onDismissRequest={deleteId=null},
            title={Text("Smazat dokument?")},
            text={Text("Soubor bude trvale odstraněn z úložiště aplikace.")},
            confirmButton={
                TextButton(onClick={
                    val id=deleteId ?: return@TextButton
                    deleteId=null
                    vm.deleteDocument(vehicleId,id) {
                        if (!it) error="Dokument se nepodařilo smazat."
                    }
                }) { Text("Smazat",color=MaterialTheme.colorScheme.error) }
            },
            dismissButton={TextButton(onClick={deleteId=null}) { Text("Zrušit") }})
    }
}
