package cz.mvsoftware.mvgarage

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.util.UUID

/**
 * Embedded CameraX preview + ImageCapture. The OS camera intent is not used.
 * Captured JPEG is retained in app-private storage (no gallery permission).
 */
@Composable
fun CameraXCaptureDialog(
    folderName: String,
    title: String,
    onCaptured: (File) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val controller = remember(context) {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
        }
    }
    var permitted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(
            context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val requestPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permitted = granted
        error = if (granted) "" else "Přístup k fotoaparátu nebyl povolen."
    }

    LaunchedEffect(permitted, controller, owner) {
        if (permitted) {
            runCatching { controller.bindToLifecycle(owner) }
                .onFailure { error = "Fotoaparát se nepodařilo spustit: " +
                    (it.localizedMessage ?: "neznámá chyba") }
        }
    }
    DisposableEffect(controller) { onDispose { controller.unbind() } }

    Dialog(onDismissRequest = { if (!saving) onDismiss() }) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                if (permitted) {
                    AndroidView(
                        factory = { viewContext ->
                            PreviewView(viewContext).apply {
                                scaleType = PreviewView.ScaleType.FIT_CENTER
                                this.controller = controller
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(360.dp)
                    )
                } else {
                    Text("Pro fotografování je potřeba povolení kamery.")
                    Button(onClick = {
                        requestPermission.launch(Manifest.permission.CAMERA)
                    }) { Text("Povolit fotoaparát") }
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                if (permitted) {
                    Button(
                        enabled = !saving && error.isBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val file = try {
                                val directory = File(context.filesDir, folderName)
                                check(directory.exists() || directory.mkdirs())
                                File(directory, UUID.randomUUID().toString() + ".jpg")
                            } catch (e: Exception) {
                                error = "Nelze připravit místo pro fotografii."
                                null
                            }
                            if (file != null) {
                                saving = true
                                controller.takePicture(
                                    ImageCapture.OutputFileOptions.Builder(file).build(),
                                    ContextCompat.getMainExecutor(context),
                                    object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                            saving = false
                                            if (file.isFile && file.length() > 0) onCaptured(file)
                                            else {
                                                file.delete()
                                                error = "Fotografie je prázdná."
                                            }
                                        }
                                        override fun onError(exception: ImageCaptureException) {
                                            saving = false
                                            file.delete()
                                            error = "Fotografování selhalo: " +
                                                (exception.localizedMessage ?: "neznámá chyba")
                                        }
                                    }
                                )
                            }
                        }
                    ) { Text(if (saving) "Fotografuji…" else "Vyfotit") }
                }
                TextButton(enabled = !saving, onClick = onDismiss) { Text("Zrušit") }
            }
        }
    }
}
