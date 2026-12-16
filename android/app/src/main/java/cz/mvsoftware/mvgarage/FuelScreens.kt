package cz.mvsoftware.mvgarage

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import cz.mvsoftware.mvgarage.data.FuelDetails
import cz.mvsoftware.mvgarage.data.RecordSaveResult
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.IconButton
import androidx.core.content.FileProvider
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.util.UUID
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

private fun czMoney(cents: Long): String =
    String.format(Locale.forLanguageTag("cs-CZ"), "%.2f Kč", cents / 100.0)

@Composable
fun FuelHistory(vehicleId: String, vm: GarageViewModel) {
    val context = LocalContext.current
    val flow = remember(vehicleId) { vm.observeFuel(vehicleId) }
    val entries by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    Text("Historie tankování", style = MaterialTheme.typography.headlineSmall)
    if (entries.isEmpty()) {
        Text("Zatím žádné tankování.")
    } else {
        Text("Celkem: " + czMoney(entries.sumOf { it.totalPriceCents }))
        entries.forEach { e ->
            val d = Instant.ofEpochMilli(e.filledAt).atZone(ZoneId.systemDefault()).toLocalDate()
            Card {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    val electric = e.energyType == "ELECTRICITY"
                    val unit = if (electric) "kWh" else if (e.energyType in listOf("CNG","HYDROGEN")) "kg" else "l"
                    Text((if (electric) "Nabíjení • " else "Tankování • ") +
                        Instant.ofEpochMilli(e.filledAt).atZone(ZoneId.systemDefault())
                            .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")),
                        style = MaterialTheme.typography.titleMedium)
                    Text(e.odometerKm.toString() + " km  •  " +
                        String.format(Locale.forLanguageTag("cs-CZ"), "%.3f %s", e.litersMilli / 1000.0, unit))
                    if (e.fuelGrade.isNotBlank() && !electric)
                        Text(e.fuelGrade + if (e.premiumFuel) " · Prémiové" else "")
                    Text(if (e.isFree) "Zdarma" else czMoney(e.totalPriceCents),
                        color = Color(0xFFE83A32))
                    if (e.levelBefore != null && e.levelAfter != null)
                        Text("Úroveň: ${e.levelBefore} % → ${e.levelAfter} %")
                    if (electric && e.durationMinutes != null) Text("Nabíjení: ${e.durationMinutes} min")
                    if (e.place.isNotBlank()) Text("Místo: " + e.place)
                    if (e.paymentMethod.isNotBlank()) Text("Platba: " + e.paymentMethod)
                    if (e.fullTank && !electric) Text("Plná nádrž")
                    if (e.note.isNotBlank()) Text(e.note)
                    if (e.receiptUri.isNotBlank() && File(e.receiptUri).exists()) {
                        TextButton(onClick = {
                            try {
                                val image = File(e.receiptUri)
                                val uri = FileProvider.getUriForFile(
                                    context, context.packageName + ".fileprovider", image)
                                val mime = when(image.extension.lowercase()) {
                                    "png" -> "image/png"
                                    "pdf" -> "application/pdf"
                                    else -> "image/jpeg"
                                }
                                context.startActivity(Intent(Intent.ACTION_VIEW)
                                    .setDataAndType(uri, mime)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                            } catch (_: Exception) { /* No compatible viewer on device */ }
                        }) { Text("Zobrazit účtenku") }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
fun FuelEditor(vehicleId: String, vm: GarageViewModel, initialEnergy: String = "",
    onSaved: () -> Unit, editing: cz.mvsoftware.mvgarage.data.FuelEntry? = null) {
    val editedTime = editing?.filledAt?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDateTime()
    }
    fun displayAmount(value: Long, divisor: Long): String =
        BigDecimal(value).divide(BigDecimal(divisor)).stripTrailingZeros().toPlainString()
    var date by remember(editing?.id) { mutableStateOf(editedTime?.toLocalDate()?.toString() ?: LocalDate.now().toString()) }
    var clock by remember(editing?.id) { mutableStateOf(editedTime?.toLocalTime()?.withSecond(0)?.withNano(0)?.toString() ?: LocalTime.now().withSecond(0).withNano(0).toString()) }
    var dateEdited by remember(editing?.id) { mutableStateOf(editing != null) }
    var timeEdited by remember(editing?.id) { mutableStateOf(editing != null) }
    var km by remember(editing?.id) { mutableStateOf(editing?.odometerKm?.toString().orEmpty()) }
    var liters by remember(editing?.id) { mutableStateOf(editing?.let { displayAmount(it.litersMilli, 1000) }.orEmpty()) }
    var total by remember(editing?.id) { mutableStateOf(editing?.let { displayAmount(it.totalPriceCents, 100) }.orEmpty()) }
    var full by remember(editing?.id) { mutableStateOf(editing?.fullTank ?: false) }
    var note by remember(editing?.id) { mutableStateOf(editing?.note.orEmpty()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val vehicle by remember(vehicleId) { vm.observeVehicle(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = null)
    var chosen by remember(vehicleId, vehicle?.fuelType, initialEnergy) {
        val options = setOf("PETROL","DIESEL","LPG","CNG","ELECTRICITY","HYDROGEN","OTHER")
        mutableStateOf(editing?.energyType?.takeIf { it in options } ?: initialEnergy.takeIf { it in options }
            ?: vehicle?.fuelType?.takeIf { it in options } ?: "PETROL")
    }
    var grade by remember(editing?.id) { mutableStateOf(editing?.fuelGrade ?: "N95") }
    LaunchedEffect(chosen) {
        val validGrades = if (chosen == "PETROL") setOf("N95","N98","N100","OTHER")
            else if (chosen == "DIESEL") setOf("B7","B10","XTL","OTHER")
            else emptySet()
        if (grade !in validGrades) grade = when(chosen) {
            "PETROL" -> "N95"; "DIESEL" -> "B7"; else -> ""
        }
    }
    var premium by remember(editing?.id) { mutableStateOf(editing?.premiumFuel ?: false) }
    var brand by remember(editing?.id) { mutableStateOf(editing?.fuelBrand.orEmpty()) }
    var free by remember(editing?.id) { mutableStateOf(editing?.isFree ?: false) }
    var skipLevels by remember(editing?.id) { mutableStateOf(editing != null && editing.levelBefore == null && editing.levelAfter == null && !editing.fullTank) }
    var levels by remember(editing?.id) { mutableStateOf((editing?.levelBefore ?: 20).toFloat()..(editing?.levelAfter ?: if (editing?.fullTank == true) 100 else 80).toFloat()) }
    var duration by remember(editing?.id) { mutableStateOf(editing?.durationMinutes?.toString().orEmpty()) }
    var place by remember(editing?.id) { mutableStateOf(editing?.place.orEmpty()) }
    var payment by remember(editing?.id) { mutableStateOf(editing?.paymentMethod.orEmpty()) }
    var unitPrice by remember(editing?.id) { mutableStateOf(editing?.takeIf { it.litersMilli > 0 }?.let { BigDecimal(it.totalPriceCents).multiply(BigDecimal(10)).divide(BigDecimal(it.litersMilli), 2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() }.orEmpty()) }
    val context = LocalContext.current
    var receiptPath by remember(editing?.id) { mutableStateOf(editing?.receiptUri.orEmpty()) }
    var receiptError by remember { mutableStateOf(false) }
    var receiptMenu by remember { mutableStateOf(false) }
    var previewPath by remember { mutableStateOf("") }
    var processingReceipt by remember { mutableStateOf(false) }
    var ocrFeedback by remember { mutableStateOf("") }
    var rawReceiptText by remember { mutableStateOf("") }
    var showReceiptText by remember { mutableStateOf(false) }


    fun saveReceipt(write: (File) -> Unit) {
        try {
            val folder = File(context.filesDir, "fuel_receipts")
            check(folder.exists() || folder.mkdirs())
            val destination = File(folder, UUID.randomUUID().toString() + ".jpg")
            try {
                write(destination)
                previewPath = destination.absolutePath
                receiptError = false
            } catch (e: Exception) {
                destination.delete()
                throw e
            }
        } catch (_: Exception) {
            receiptError = true
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) saveReceipt { file ->
            context.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Nelze otevřít obrázek")
        }
    }
    var cameraOpen by remember { mutableStateOf(false) }
    if (cameraOpen) {
        CameraXCaptureDialog(
            folderName = "fuel_receipts",
            title = "Vyfotit účtenku",
            onCaptured = { file ->
                previewPath = file.absolutePath
                receiptError = false
                cameraOpen = false
            },
            onDismiss = { cameraOpen = false }
        )
    }
    fun confirmReceipt(scan: Boolean) {
        receiptPath = previewPath
        previewPath = ""
        if (!scan) return
        processingReceipt = true
        rawReceiptText = ""
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            recognizer.process(InputImage.fromFilePath(context, android.net.Uri.fromFile(File(receiptPath))))
                .addOnSuccessListener { result ->
                    rawReceiptText = result.text
                    val v = ReceiptParser.parse(result.text)
                    if (v.date != null && !dateEdited) date = v.date
                    if (v.time != null && !timeEdited) clock = v.time
                    if (liters.isBlank()) v.quantity?.let { liters = it }
                    if (unitPrice.isBlank()) v.unitPrice?.let { unitPrice = it }
                    if (total.isBlank()) v.total?.let { total = it }
                    if (place.isBlank()) v.station?.let { place = it }
                    if (payment.isBlank()) v.payment?.let { payment = it }
                    if (duration.isBlank()) v.durationMinutes?.let { duration = it }
                    if (v.energyType != null && v.energyType in listOf(vehicle?.fuelType, vehicle?.secondaryFuelType)) chosen = v.energyType
                    if (v.grade != null && chosen == v.energyType) grade = v.grade
                    ocrFeedback = "Účtenka načtena. Zkontroluj všechna předvyplněná pole."
                    processingReceipt = false
                }
                .addOnFailureListener {
                    ocrFeedback = "Účtenku nelze rozpoznat. Příloha zůstala připojena."
                    processingReceipt = false
                }.addOnCompleteListener { recognizer.close() }
        } catch (_: Exception) {
            recognizer.close()
            processingReceipt = false
            ocrFeedback = "Rozpoznávání selhalo, příloha zůstala zachována."
        }
    }
    if (previewPath.isNotBlank()) {
        Dialog(onDismissRequest = { previewPath = "" }) {
            Surface(shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Náhled účtenky", style = MaterialTheme.typography.titleMedium)
                    val bitmap = remember(previewPath) {
                        runCatching { BitmapFactory.decodeFile(previewPath) }.getOrNull()
                    }
                    if (bitmap != null) Image(bitmap.asImageBitmap(), "Fotografie účtenky",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 390.dp))
                    else Text("Náhled není dostupný")
                    Row {
                        TextButton(onClick = { File(previewPath).delete(); previewPath = "" }) {
                            Text("Zrušit")
                        }
                        TextButton(onClick = {
                            File(previewPath).delete()
                            previewPath = ""
                            cameraOpen = true
                        }) { Text("Vyfotit znovu") }
                    }
                    OutlinedButton(onClick = { confirmReceipt(false) },
                        modifier = Modifier.fillMaxWidth()) { Text("Uložit přílohu") }
                    Button(onClick = { confirmReceipt(true) },
                        enabled = !processingReceipt, modifier = Modifier.fillMaxWidth()) {
                        Text("Uložit přílohu a načíst údaje")
                    }
                }
            }
        }
    }
    if (processingReceipt) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (ocrFeedback.isNotBlank()) Text(ocrFeedback, style = MaterialTheme.typography.bodySmall)
    if (rawReceiptText.isNotBlank()) {
        TextButton(onClick = { showReceiptText = true }) {
            Text("Zobrazit rozpoznaný text účtenky")
        }
    }
    if (showReceiptText) {
        AlertDialog(
            onDismissRequest = { showReceiptText = false },
            title = { Text("Text rozpoznaný z účtenky") },
            text = {
                Column(Modifier.heightIn(max = 450.dp).verticalScroll(
                    androidx.compose.foundation.rememberScrollState())) {
                    Text(rawReceiptText, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                        as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                        "OCR účtenky", rawReceiptText))
                    showReceiptText = false
                }) { Text("Kopírovat text") }
            },
            dismissButton = {
                TextButton(onClick = { showReceiptText = false }) { Text("Zavřít") }
            }
        )
    }

    val electric = chosen == "ELECTRICITY"
    val unit = when(chosen) {
        "ELECTRICITY" -> "kWh"
        "CNG", "HYDROGEN" -> "kg"
        else -> "l"
    }

    val dateValue = runCatching { LocalDate.parse(date) }.getOrNull()
    val timeValue = runCatching { LocalTime.parse(clock) }.getOrNull()
    val kmValue = km.toLongOrNull()
    val ml = runCatching {
        BigDecimal(liters.trim().replace(',', '.')).multiply(BigDecimal(1000))
            .setScale(0, RoundingMode.HALF_UP).longValueExact()
    }.getOrNull()
    val cents = runCatching {
        BigDecimal(total.trim().replace(',', '.')).multiply(BigDecimal(100))
            .setScale(0, RoundingMode.HALF_UP).longValueExact()
    }.getOrNull()
    val valid = dateValue != null && timeValue != null && kmValue != null && kmValue >= 0 &&
        ml != null && ml > 0 && cents != null && cents >= 0

    Row(modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(if (editing != null) "Upravit záznam" else if (electric) "Nové nabíjení" else "Nové tankování",
            style = MaterialTheme.typography.titleLarge)
        Box {
            IconButton(onClick = { receiptMenu = true }) {
                Text("📷")
            }
            DropdownMenu(expanded = receiptMenu, onDismissRequest = { receiptMenu = false }) {
                DropdownMenuItem(text = { Text("Vyfotit účtenku") }, onClick = {
                    receiptMenu = false
                    cameraOpen = true
                })
                DropdownMenuItem(text = { Text("Vybrat fotografii") }, onClick = {
                    receiptMenu = false
                    gallery.launch("image/*")
                })
            }
        }
    }
    if (receiptPath.isNotBlank()) {
        Row {
            Text("Příloha účtenky přidána")
            TextButton(onClick = {
                receiptPath = ""
            }) { Text("Odebrat") }
        }
    }
    if (receiptError) Text("Přílohu se nepodařilo uložit.",
        color = MaterialTheme.colorScheme.error)
    val available = listOfNotNull(vehicle?.fuelType?.takeIf { it.isNotBlank() },
        vehicle?.secondaryFuelType?.takeIf { it.isNotBlank() }).distinct()
    if (available.size > 1) {
        available.forEach { type ->
            Row {
                RadioButton(selected = chosen == type, onClick = { chosen = type })
                Text(type)
            }
        }
    }
    if (chosen == "PETROL" || chosen == "DIESEL") {
        var expanded by remember { mutableStateOf(false) }
        Box {
            OutlinedButton(onClick = { expanded = true }) { Text("Palivo: $grade") }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                (if (chosen == "PETROL") listOf("N95","N98","N100","OTHER")
                    else listOf("B7","B10","XTL","OTHER")).forEach { option ->
                    DropdownMenuItem(text = { Text(option) }, onClick = {
                        grade = option; expanded = false
                    })
                }
            }
        }
        Row {
            Checkbox(checked = premium, onCheckedChange = { premium = it })
            Text("Prémiové palivo")
        }
        OutlinedTextField(brand, { brand = it }, keyboardOptions=CzechTextKeyboardOptions,
        label = { Text("Obchodní název paliva") },
            modifier = Modifier.fillMaxWidth())
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(date, { date = it; dateEdited = true }, label = { Text("Datum") },
            singleLine = true, modifier = Modifier.weight(1.45f))
        OutlinedTextField(clock, { clock = it; timeEdited = true }, label = { Text("Čas") },
            singleLine = true, modifier = Modifier.weight(1f))
    }
    OutlinedTextField(km, { km = it }, label = { Text("Tachometr (km)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true, modifier = Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(liters, { liters = it }, label = { Text("Množství ($unit)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true, modifier = Modifier.weight(1f))
        OutlinedTextField(unitPrice, { unitPrice = it },
            label = { Text("Kč/$unit") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true, modifier = Modifier.weight(1f))
    }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(checked = free, onCheckedChange = {
            free = it
            if (it) { total = "0"; unitPrice = "0" }
        })
        Text(if (electric) "Nabíjení zdarma" else "Tankování zdarma",
            style = MaterialTheme.typography.bodySmall)
    }
    val computedTotal = runCatching {
        BigDecimal(liters.replace(',', '.')).multiply(
            BigDecimal(unitPrice.replace(',', '.'))).setScale(2, RoundingMode.HALF_UP)
            .toPlainString()
    }.getOrNull()
    if (!free && computedTotal != null) {
        TextButton(onClick = { total = computedTotal }) {
            Text("Přepočítat celkem: $computedTotal Kč")
        }
    }
    OutlinedTextField(total, { total = it }, enabled = !free,
        label = { Text("Celkem Kč") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true, modifier = Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Row(modifier = Modifier.weight(if (electric) 1f else 1.2f),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Checkbox(checked = skipLevels, onCheckedChange = {
                skipLevels = it
                if (it) full = false
            })
            Text(if (electric) "Nezadávat úroveň baterie" else "Nezadávat úroveň nádrže",
                style = MaterialTheme.typography.bodySmall, maxLines = 2,
                modifier = Modifier.weight(1f))
        }
        if (!electric) {
            Row(modifier = Modifier.weight(0.8f),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Checkbox(checked = full && !skipLevels && levels.endInclusive >= 100f,
                    onCheckedChange = { checked ->
                        full = checked
                        if (checked) {
                            skipLevels = false
                            levels = levels.start..100f
                        } else if (levels.endInclusive >= 100f) {
                            levels = levels.start..99f
                        }
                    })
                Text("Plná nádrž", style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, modifier = Modifier.weight(1f))
            }
        }
    }
    if (!skipLevels) {
        Text("Před: ${levels.start.toInt()} % – Po: ${levels.endInclusive.toInt()} %")
        RangeSlider(value = levels, onValueChange = { updated ->
            levels = updated
            if (!electric) full = updated.endInclusive >= 100f
        }, valueRange = 0f..100f)
        if (electric) {
            val rangeKm = if (chosen == vehicle?.fuelType) vehicle?.primaryRangeKm ?: 0
                else vehicle?.secondaryRangeKm ?: 0
            if (rangeKm > 0) Text("Dojezd: ${(rangeKm * levels.start / 100).toInt()} → ${(rangeKm * levels.endInclusive / 100).toInt()} km")
        }
    }
    if (electric) OutlinedTextField(duration, { duration = it },
        label = { Text("Doba nabíjení (minuty)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth())
    OutlinedTextField(place, { place = it }, keyboardOptions=CzechTextKeyboardOptions,
        label = { Text("Místo") },
        modifier = Modifier.fillMaxWidth())
    var payOpen by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { payOpen = true }) {
            Text("Způsob platby: " + payment.ifBlank { "Nevybráno" })
        }
        DropdownMenu(expanded = payOpen, onDismissRequest = { payOpen = false }) {
            listOf("", "Hotovost", "Platební karta", "Tankovací / nabíjecí karta",
                "Bankovní převod", "Firemní platba", "Jiné").forEach { option ->
                DropdownMenuItem(text = { Text(option.ifBlank { "Nevybráno" }) },
                    onClick = { payment = option; payOpen = false })
            }
        }
    }
    OutlinedTextField(note, { note = it }, keyboardOptions=CzechTextKeyboardOptions,
        label = { Text("Poznámka") },
        modifier = Modifier.fillMaxWidth())
    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
    Button(enabled = valid && !saving, modifier = Modifier.fillMaxWidth(), onClick = {
        val d = dateValue ?: return@Button
        val t = timeValue ?: return@Button
        val k = kmValue ?: return@Button
        val l = ml ?: return@Button
        val p = cents ?: return@Button
        saving = true
        error = ""
        val fullTank = full && !electric && !skipLevels && levels.endInclusive >= 100f
        val details = FuelDetails(energyType = chosen, fuelGrade = grade, premiumFuel = premium,
            fuelBrand = brand, isFree = free,
            levelBefore = if (!skipLevels) levels.start.toInt() else null,
            levelAfter = if (!skipLevels) levels.endInclusive.toInt() else null,
            durationMinutes = if (electric) duration.toIntOrNull() else null,
            place = place, paymentMethod = payment, receiptUri = receiptPath)
        val onResult: (RecordSaveResult) -> Unit = { result ->
            saving = false
            error = recordSaveMessage(result, k, "Záznam se nepodařilo uložit.")
            if (result == RecordSaveResult.Saved) {
                if (editing != null && editing.receiptUri.isNotBlank() &&
                    editing.receiptUri != receiptPath) File(editing.receiptUri).delete()
                onSaved()
            }
        }
        if (editing == null) {
            vm.addFuel(vehicleId, d, t, k, l, if (free) 0L else p,
                fullTank, note, onResult, details)
        } else {
            val at = d.atTime(t).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            vm.updateFuelRecord(editing.copy(
                filledAt = at, odometerKm = k, litersMilli = l,
                totalPriceCents = if (free) 0L else p, fullTank = fullTank,
                note = note.trim(), energyType = details.energyType,
                fuelGrade = details.fuelGrade, premiumFuel = details.premiumFuel,
                fuelBrand = details.fuelBrand, isFree = details.isFree,
                levelBefore = details.levelBefore, levelAfter = details.levelAfter,
                durationMinutes = details.durationMinutes, place = details.place,
                paymentMethod = details.paymentMethod, receiptUri = details.receiptUri
            ), onResult)
        }
    }) { Text(if (saving) "Ukládám…" else if (editing != null) "Uložit změny" else "Uložit tankování") }
}
