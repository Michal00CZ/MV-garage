package cz.mvsoftware.mvgarage.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Private, offline documents. Never stores arbitrary external content URIs. */
class VehicleDocumentRepository(
    private val context: Context,
    private val db: GarageDatabase
) {
    fun observe(vehicleId: String) = db.documentDao().observe(vehicleId)

    suspend fun add(vehicleId: String, title: String, category: String,
                    source: Uri?, photo: File?): Boolean {
        if (title.trim().isEmpty() || title.length > 120 || category.length > 60) return false
        if ((source == null) == (photo == null)) return false
        val vehicle = db.vehicleDao().getById(vehicleId) ?: return false
        if (!vehicle.canInteract) return false
        return withContext(Dispatchers.IO) {
            var output: File? = null
            try {
                val mime = if (photo != null) "image/jpeg"
                    else context.contentResolver.getType(requireNotNull(source)).orEmpty()
                if (mime !in setOf("image/jpeg", "image/png", "image/webp", "application/pdf")) {
                    return@withContext false
                }
                val ext = when(mime) {
                    "image/png" -> ".png"; "image/webp" -> ".webp"
                    "application/pdf" -> ".pdf"; else -> ".jpg"
                }
                val folder = File(context.filesDir, "vehicle_documents")
                check(folder.isDirectory || folder.mkdirs())
                val target = File(folder, UUID.randomUUID().toString() + ext)
                output = target
                val stream = if (photo != null) photo.inputStream()
                    else context.contentResolver.openInputStream(requireNotNull(source))
                val bytes = stream?.use { input ->
                    target.outputStream().use { out ->
                        val buffer = ByteArray(8192)
                        var total = 0L
                        while(true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            if (total > MAX_BYTES) throw IllegalArgumentException("Dokument je příliš velký.")
                            out.write(buffer,0,n)
                        }
                        total
                    }
                } ?: throw IllegalArgumentException("Zdrojový soubor nelze otevřít.")
                check(bytes > 0L)
                val displayName = if (photo != null) photo.name
                    else source?.let { uri ->
                        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
                            null, null, null)?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getString(0) else null
                        }
                    } ?: "Dokument"
                val added = db.withTransaction {
                    val current = db.vehicleDao().getById(vehicleId)
                    if (current?.canInteract != true) false
                    else {
                        db.documentDao().insert(VehicleDocument(
                            vehicleId=vehicleId, title=title.trim(), category=category,
                            filePath=target.absolutePath, originalName=displayName.take(150),
                            mimeType=mime, byteSize=bytes
                        ))
                        true
                    }
                }
                if (!added) target.delete()
                added
            } catch (e: CancellationException) {
                output?.delete()
                throw e
            } catch (_: Exception) {
                output?.delete()
                false
            }
        }
    }

    suspend fun delete(vehicleId: String, documentId: String): Boolean {
        val existing = db.documentDao().byId(vehicleId, documentId) ?: return false
        val removed = db.withTransaction {
            val vehicle = db.vehicleDao().getById(vehicleId)
            if (vehicle?.canInteract != true) false
            else db.documentDao().delete(vehicleId, documentId) == 1
        }
        if (removed) withContext(Dispatchers.IO) {
            // Path is controlled by our private storage; do not follow arbitrary stored paths.
            val folder = File(context.filesDir, "vehicle_documents").canonicalFile
            val file = File(existing.filePath).canonicalFile
            if (file.parentFile == folder) file.delete()
        }
        return removed
    }

    companion object { const val MAX_BYTES = 20L * 1024L * 1024L }
}
