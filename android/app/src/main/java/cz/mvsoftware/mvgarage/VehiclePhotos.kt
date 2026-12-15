package cz.mvsoftware.mvgarage

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.UUID

private fun sampleVehiclePhoto(path: String): Bitmap? {
    if (path.isBlank()) return null
    val file = File(path)
    if (!file.isFile) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var factor = 1
    while (bounds.outWidth / factor > 1200 || bounds.outHeight / factor > 1200) factor *= 2
    return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = factor })
}

@Composable
fun VehiclePhotoPreview(path: String, modifier: Modifier = Modifier) {
    val bitmap = remember(path) { sampleVehiclePhoto(path) }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Fotografie vozidla",
            modifier = modifier,
            contentScale = ContentScale.Crop
        )
    }
}

@Composable
fun VehiclePhotoControls(photoPath: String, onChange: (String) -> Unit) {
    val context = LocalContext.current
    var cameraOpen by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            var target: File? = null
            try {
                val directory = File(context.filesDir, "vehicle_photos")
                check(directory.exists() || directory.mkdirs())
                val destination = File(directory, UUID.randomUUID().toString() + ".jpg")
                target = destination
                context.contentResolver.openInputStream(uri)?.use { input ->
                    destination.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("Nelze načíst vybraný obrázek")
                check(destination.length() > 0L)
                check(sampleVehiclePhoto(destination.absolutePath) != null)
                onChange(destination.absolutePath)
                error = ""
            } catch (_: Exception) {
                target?.delete()
                error = "Fotografii se nepodařilo načíst."
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Fotografie vozidla", style = MaterialTheme.typography.titleMedium)
        if (photoPath.isNotBlank()) {
            VehiclePhotoPreview(photoPath, Modifier.fillMaxWidth().height(190.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { cameraOpen = true }) { Text("Fotoaparát") }
            OutlinedButton(onClick = { gallery.launch("image/*") }) { Text("Galerie") }
        }
        if (photoPath.isNotBlank()) {
            TextButton(onClick = { onChange("") }) { Text("Odebrat fotografii") }
        }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
    }
    if (cameraOpen) {
        CameraXCaptureDialog(
            folderName = "vehicle_photos",
            title = "Vyfotit vozidlo",
            onCaptured = { file ->
                onChange(file.absolutePath)
                error = ""
                cameraOpen = false
            },
            onDismiss = { cameraOpen = false }
        )
    }
}
