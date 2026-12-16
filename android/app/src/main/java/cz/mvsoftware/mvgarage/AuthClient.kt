package cz.mvsoftware.mvgarage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import cz.mvsoftware.mvgarage.data.VehicleEntity
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

data class RemoteUser(val email: String, val displayName: String)
data class RemoteVehicle(
    val serverId: String, val localId: String?, val name: String, val make: String,
    val model: String, val year: Int?, val vin: String, val plate: String,
    val kilometers: Long, val engine: String, val fuel: String, val notes: String,
    val isPrimary: Boolean, val canInteract: Boolean,
    val version: Long = 0L
)
data class RemoteEnergySource(
    val vehicleId: String, val slot: Int, val energyType: String,
    val capacityMilli: Long, val rangeKm: Long
)
class AuthFailure(message: String): Exception(message)

class AuthClient(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("mvgarage_auth", Context.MODE_PRIVATE)
    private val alias = "mvgarage-auth-aes-v1"
    var user by mutableStateOf<RemoteUser?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    private fun key(): java.security.Key {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.getKey(alias, null)?.let { return it }
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun token(): String? { return try {
        val bytes = Base64.decode(prefs.getString("session", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    } catch (_: Exception) { prefs.edit().remove("session").apply(); null } }
    private fun saveOfflineProfile(account: RemoteUser) {
        val json=JSONObject().put("email",account.email).put("name",account.displayName)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        val bytes=cipher.iv+cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        prefs.edit().putString("offline_profile",
            Base64.encodeToString(bytes,Base64.NO_WRAP)).apply()
    }
    private fun offlineProfile(): RemoteUser? {
        val encoded=prefs.getString("offline_profile",null) ?: return null
        return try {
            val bytes=Base64.decode(encoded,Base64.NO_WRAP)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
            val json=JSONObject(String(cipher.doFinal(bytes.copyOfRange(12,bytes.size)),Charsets.UTF_8))
            RemoteUser(json.getString("email"),json.optString("name"))
        } catch (_: Exception) { null }
    }
    /** Kept encrypted, only readable while a local session token still exists. */
    fun offlineAccountEmail(): String? =
        if (token()!=null) offlineProfile()?.email else null

    private fun save(token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.iv + cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        check(prefs.edit().putString("session", Base64.encodeToString(bytes, Base64.NO_WRAP)).commit())
    }
    private suspend fun call(path: String, data: JSONObject? = null, bearer: String? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val base = BuildConfig.AUTH_BASE_URL.trimEnd('/')
            if (base.isBlank()) throw AuthFailure("Není nastavená adresa API pro toto sestavení.")
            val url = URL(base + path)
            if (url.protocol != "https" && !(BuildConfig.DEBUG && url.protocol == "http"))
                throw AuthFailure("Přihlášení vyžaduje HTTPS.")
            val conn = url.openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 10000
                conn.readTimeout = 15000
                conn.requestMethod = if (data != null || path == "/auth/logout") "POST" else "GET"
                conn.setRequestProperty("Accept", "application/json")
                if (bearer != null) conn.setRequestProperty("Authorization", "Bearer $bearer")
                if (data != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.outputStream.use { it.write(data.toString().toByteArray()) }
                }
                val status = conn.responseCode
                val body = (if (status in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                val result = runCatching { JSONObject(body) }.getOrDefault(JSONObject())
                if (status !in 200..299) {
                    if (status == 422 && path.endsWith("/metadata")) {
                        val details = result.optJSONArray("detail")
                        val allowed = setOf("expected_version", "name", "make", "model", "model_year", "vin", "registration_plate", "odometer_km", "engine", "notes")
                        val fields = (0 until (details?.length() ?: 0)).mapNotNull { i ->
                            val loc = details?.optJSONObject(i)?.optJSONArray("loc")
                            loc?.optString(loc.length() - 1)?.takeIf { it in allowed }
                        }.distinct()
                        if (fields.isNotEmpty()) throw AuthFailure("Neplatné údaje vozidla (HTTP 422): " + fields.joinToString(", "))
                    }
                    throw AuthFailure(authHttpError(status, body, conn.contentType))
                }
                result
            } catch (e: java.io.IOException) {
                throw AuthFailure("Server MV Garage není dostupný. Zkontroluj internet a " +
                    "spojení Cloudflare Tunnel; místní data zůstávají v telefonu.")
            } finally { conn.disconnect() }
        }
    private suspend fun <T> execute(action: suspend () -> T): T {
        busy = true
        try { return action() } finally { busy = false }
    }
    suspend fun restore() {
        val value = token() ?: return
        user = offlineProfile()
        try {
            val verified=profile(value)
            user=verified
            saveOfflineProfile(verified)
        }
        catch (e: AuthFailure) {
            // Distinguish invalid credentials from temporary offline/server outages.
            if (e.message == "Nesprávné přihlašovací údaje nebo neplatná relace.") {
                prefs.edit().remove("session").remove("offline_profile").apply()
                user = null
            }
        } catch (_: Exception) {
            // Connectivity or transient parsing failure must not discard the encrypted token.
        }
    }
    private suspend fun profile(value: String): RemoteUser {
        val data = call("/auth/me", bearer = value)
        return RemoteUser(data.getString("email"), data.optString("display_name"))
    }
    suspend fun checkApiHealth() = execute {
        call("/health")
        Unit
    }
    suspend fun register(email: String, password: String, name: String) = execute {
        call("/auth/register", JSONObject().put("email", email.trim()).put("password", password)
            .put("display_name", name.takeIf { it.isNotBlank() } ?: JSONObject.NULL))
        Unit
    }
    suspend fun resend(email: String) = execute {
        call("/auth/resend-verification", JSONObject().put("email", email.trim()))
        Unit
    }
    private suspend fun establish(result: JSONObject) {
        val value = result.getString("access_token")
        val profile = profile(value)
        save(value)
        saveOfflineProfile(profile)
        user = profile
    }
    suspend fun verify(email: String, code: String) = execute {
        establish(call("/auth/verify-code", JSONObject().put("email", email.trim()).put("code", code)))
    }
    suspend fun login(email: String, password: String) = execute {
        establish(call("/auth/login", JSONObject().put("email", email.trim()).put("password", password)))
    }
    suspend fun updateRemoteMetadata(vehicle: VehicleEntity): Long {
        val serverId = vehicle.serverId ?: throw AuthFailure("Vozidlo není synchronizované.")
        if (vehicle.remoteVersion < 1L) throw AuthFailure(
            "Nelze bezpečně odeslat změnu vozidla bez známé verze serveru. " +
                "Místní úprava je zachována.")
        val bearer = token() ?: throw AuthFailure("Přihlas se znovu.")
        val payload = JSONObject()
            .put("expected_version", vehicle.remoteVersion)
            .put("name", vehicle.name).put("make", vehicle.make)
            .put("model", vehicle.model)
            .put("model_year", vehicle.productionYear ?: JSONObject.NULL)
            .put("vin", vehicle.vin).put("registration_plate", vehicle.licensePlate)
            .put("odometer_km", vehicle.odometerKm).put("engine", vehicle.engine)
            .put("notes", vehicle.notes)
        // Android HttpURLConnection handles POST reliably on all supported API levels.
        return call("/vehicles/$serverId/metadata", payload, bearer).getLong("version")
    }

    suspend fun listRemoteVehicles(): List<RemoteVehicle> {
        val bearer = token() ?: throw AuthFailure("Přihlas se znovu.")
        val items = call("/vehicles", bearer = bearer).getJSONArray("vehicles")
        return (0 until items.length()).map { index ->
            val v = items.getJSONObject(index)
            fun optionalText(key: String): String = if (v.isNull(key)) "" else v.optString(key)
            RemoteVehicle(
                serverId = v.getString("id"),
                localId = v.optString("local_id").takeUnless { it.isBlank() || it == "null" },
                name = v.getString("name"), make = optionalText("make"),
                model = optionalText("model"),
                year = if (v.isNull("model_year")) null else v.optInt("model_year"),
                vin = optionalText("vin"), plate = optionalText("registration_plate"),
                kilometers = v.optLong("odometer_km"), engine = optionalText("engine"),
                fuel = optionalText("fuel_type"), notes = optionalText("notes"),
                isPrimary = v.optBoolean("is_primary"),
                canInteract = v.optBoolean("owner_can_interact"),
                version = v.optLong("version")
            )
        }
    }
    suspend fun listRemoteEnergy(): List<RemoteEnergySource> {
        val bearer = token() ?: throw AuthFailure("Přihlas se znovu.")
        val items = call("/vehicles/energy", bearer = bearer).getJSONArray("sources")
        return (0 until items.length()).map { i ->
            val v = items.getJSONObject(i)
            RemoteEnergySource(v.getString("vehicle_id"), v.getInt("slot"),
                v.getString("energy_type"), v.getLong("capacity_milli"),
                v.getLong("range_km"))
        }
    }
    suspend fun updateRemoteEnergy(vehicle: VehicleEntity) {
        val serverId = vehicle.serverId ?: throw AuthFailure("Vozidlo ještě není na serveru.")
        val bearer = token() ?: throw AuthFailure("Přihlas se znovu.")
        val sources = JSONArray().put(JSONObject()
            .put("slot", 1).put("energy_type", vehicle.fuelType)
            .put("capacity_milli", vehicle.primaryCapacityMilli)
            .put("range_km", vehicle.primaryRangeKm))
        if (vehicle.secondaryFuelType.isNotBlank()) {
            sources.put(JSONObject().put("slot", 2)
                .put("energy_type", vehicle.secondaryFuelType)
                .put("capacity_milli", vehicle.secondaryCapacityMilli)
                .put("range_km", vehicle.secondaryRangeKm))
        }
        call("/vehicles/energy", JSONObject().put("vehicle_id", serverId)
            .put("sources", sources), bearer)
    }
    suspend fun choosePrimary(serverId: String) {
        val bearer = token() ?: throw AuthFailure("Přihlas se znovu.")
        call("/vehicles/primary", JSONObject().put("vehicle_id", serverId), bearer)
    }
    suspend fun importVehicles(vehicles: List<VehicleEntity>): Int = execute {
        if (user == null) throw AuthFailure("Nejdříve se přihlas.")
        val bearer = token() ?: throw AuthFailure("Přihlas se znovu.")
        val items = JSONArray()
        vehicles.filter { it.serverId == null }.forEach { v ->
            items.put(JSONObject().put("local_id", v.id).put("name", v.name)
                .put("make", v.make).put("model", v.model)
                .put("model_year", v.productionYear ?: JSONObject.NULL)
                .put("vin", v.vin).put("registration_plate", v.licensePlate)
                .put("odometer_km", v.odometerKm).put("engine", v.engine)
                .put("fuel_type", v.fuelType).put("notes", v.notes))
        }
        if (items.length() == 0) 0 else call("/vehicles/import", JSONObject().put("vehicles", items), bearer)
            .getInt("created")
    }
    suspend fun uploadFuel(entries: List<cz.mvsoftware.mvgarage.data.FuelEntry>,
        vehicleIds: Map<String, String>): Int {
        val bearer = token() ?: throw AuthFailure("Přihlas se znovu.")
        var created = 0
        for (part in entries.filter { vehicleIds.containsKey(it.vehicleId) }.chunked(100)) {
            val array = JSONArray()
            part.forEach { e ->
                array.put(JSONObject().put("id", e.id)
                    .put("vehicle_id", vehicleIds.getValue(e.vehicleId))
                    .put("filled_at", java.time.Instant.ofEpochMilli(e.filledAt).toString())
                    .put("odometer_km", e.odometerKm)
                    .put("liters_milli", e.litersMilli)
                    .put("total_price_cents", e.totalPriceCents)
                    .put("full_tank", e.fullTank).put("note", e.note)
                    .put("energy_type", e.energyType).put("fuel_grade", e.fuelGrade)
                    .put("premium_fuel", e.premiumFuel).put("fuel_brand", e.fuelBrand)
                    .put("is_free", e.isFree)
                    .put("level_before", e.levelBefore ?: JSONObject.NULL)
                    .put("level_after", e.levelAfter ?: JSONObject.NULL)
                    .put("duration_minutes", e.durationMinutes ?: JSONObject.NULL)
                    .put("place", e.place).put("payment_method", e.paymentMethod)
                    .put("driver_account_id", if (e.driverId.isBlank()) JSONObject.NULL else e.driverId))
            }
            created += call("/fuel/sync", JSONObject().put("entries", array), bearer)
                .getInt("created")
        }
        return created
    }
    suspend fun downloadFuel(): List<Pair<String, cz.mvsoftware.mvgarage.data.FuelEntry>> {
        val bearer = token() ?: throw AuthFailure("Přihlas se znovu.")
        val array = call("/fuel/sync", bearer = bearer).getJSONArray("entries")
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val vehicleServerId = o.getString("vehicle_id")
            vehicleServerId to cz.mvsoftware.mvgarage.data.FuelEntry(
                id = o.getString("id"), vehicleId = vehicleServerId,
                filledAt = java.time.Instant.parse(o.getString("filled_at")).toEpochMilli(),
                odometerKm = o.getLong("odometer_km"),
                litersMilli = o.getLong("liters_milli"),
                totalPriceCents = o.getLong("total_price_cents"),
                fullTank = o.getBoolean("full_tank"), note = o.optString("note"),
                energyType = o.optString("energy_type", "OTHER"),
                fuelGrade = o.optString("fuel_grade"),
                premiumFuel = o.optBoolean("premium_fuel"),
                fuelBrand = o.optString("fuel_brand"),
                isFree = o.optBoolean("is_free"),
                levelBefore = if (o.isNull("level_before")) null else o.optInt("level_before"),
                levelAfter = if (o.isNull("level_after")) null else o.optInt("level_after"),
                durationMinutes = if (o.isNull("duration_minutes")) null else o.optInt("duration_minutes"),
                place = o.optString("place"), paymentMethod = o.optString("payment_method"),
                driverId = o.optString("driver_account_id").takeUnless { it == "null" }.orEmpty())
        }
    }
    suspend fun syncReceiptUploads(entries: List<cz.mvsoftware.mvgarage.data.FuelEntry>) {
        val bearer = token() ?: throw AuthFailure("Přihlas se znovu.")
        val ids = call("/fuel/receipts", bearer = bearer).getJSONArray("fuel_entry_ids")
        val already = (0 until ids.length()).map { ids.getString(it) }.toSet()
        for (entry in entries) {
            if (entry.id in already || entry.receiptUri.isBlank()) continue
            val file = java.io.File(entry.receiptUri)
            if (!file.isFile()) continue
            if (file.length() <= 0L || file.length() > 5L * 1024 * 1024) {
                throw AuthFailure("Účtenka je prázdná nebo má více než 5 MB.")
            }
            val bytes = withContext(Dispatchers.IO) { file.readBytes() }
            val mime = when {
                bytes.size >= 3 && bytes[0] == 0xff.toByte() &&
                    bytes[1] == 0xd8.toByte() -> "image/jpeg"
                bytes.size >= 8 && bytes[0] == 0x89.toByte() &&
                    bytes[1] == 0x50.toByte() -> "image/png"
                bytes.size >= 4 && bytes[0] == 0x25.toByte() &&
                    bytes[1] == 0x50.toByte() -> "application/pdf"
                else -> throw AuthFailure("Nepodporovaný formát účtenky.")
            }
            call("/fuel/receipt", JSONObject()
                .put("fuel_entry_id", entry.id)
                .put("file_name", file.name)
                .put("mime_type", mime)
                .put("data_base64", Base64.encodeToString(bytes, Base64.NO_WRAP)), bearer)
        }
    }
    suspend fun downloadMissingReceipts(
        entries: List<cz.mvsoftware.mvgarage.data.FuelEntry>
    ): Map<String, String> {
        val bearer = token() ?: throw AuthFailure("Přihlas se znovu.")
        val ids = call("/fuel/receipts", bearer = bearer).getJSONArray("fuel_entry_ids")
        val missing = entries.filter { it.receiptUri.isBlank() ||
            !java.io.File(it.receiptUri).isFile }.map { it.id }.toSet()
        val downloaded = mutableMapOf<String,String>()
        val folder = java.io.File(appContext.filesDir, "fuel_receipts")
        withContext(Dispatchers.IO) { check(folder.exists() || folder.mkdirs()) }
        for (i in 0 until ids.length()) {
            val id = ids.getString(i)
            if (id !in missing) continue
            val item = call("/fuel/receipt/$id", bearer = bearer)
            val bytes = Base64.decode(item.getString("data_base64"), Base64.DEFAULT)
            if (bytes.size > 5*1024*1024) throw AuthFailure("Účtenka překračuje limit.")
            val file = java.io.File(folder, "remote-$id." +
                if (item.optString("mime_type") == "image/png") "png" else
                if (item.optString("mime_type") == "application/pdf") "pdf" else "jpg")
            withContext(Dispatchers.IO) { file.writeBytes(bytes) }
            downloaded[id] = file.absolutePath
        }
        return downloaded
    }

    suspend fun uploadServices(
        entries: List<cz.mvsoftware.mvgarage.data.ServiceWithActions>,
        vehicleIds: Map<String, String>
    ): Int {
        val bearer = token() ?: throw AuthFailure("Přihlas se znovu.")
        var created = 0
        for (batch in entries.filter { vehicleIds.containsKey(it.event.vehicleId) }.chunked(50)) {
            val array = JSONArray()
            batch.forEach { entry ->
                val e = entry.event
                val actions = JSONArray()
                entry.actions.sortedBy { it.action.position }.forEach { group ->
                    val a = group.action
                    val parts = JSONArray()
                    group.parts.sortedBy { it.position }.forEach { p ->
                        parts.put(JSONObject().put("id",p.id).put("label",p.label)
                            .put("amount",p.amount).put("position",p.position)
                            .put("price_cents",p.priceCents ?: JSONObject.NULL))
                    }
                    actions.put(JSONObject().put("id",a.id).put("name",a.catalogName)
                        .put("position",a.position).put("manual_price",a.manualPrice)
                        .put("final_price_cents",a.finalPriceCents ?: JSONObject.NULL)
                        .put("parts",parts))
                }
                array.put(JSONObject().put("id",e.id)
                    .put("vehicle_id",vehicleIds.getValue(e.vehicleId))
                    .put("performed_at",java.time.Instant.ofEpochMilli(e.performedAt).toString())
                    .put("odometer_km",e.odometerKm).put("place",e.place)
                    .put("note",e.note).put("actions",actions))
            }
            created += call("/service/sync",JSONObject().put("events",array),bearer).getInt("created")
        }
        return created
    }

    suspend fun downloadServices(ownerEmail: String): List<cz.mvsoftware.mvgarage.data.ServiceWithActions> {
        val bearer = token() ?: throw AuthFailure("Přihlas se znovu.")
        val array = call("/service/sync",bearer=bearer).getJSONArray("events")
        return (0 until array.length()).map { i ->
            val e = array.getJSONObject(i)
            val groups = e.getJSONArray("actions")
            cz.mvsoftware.mvgarage.data.ServiceWithActions(
                event = cz.mvsoftware.mvgarage.data.ServiceEvent(
                    id=e.getString("id"),vehicleId=e.getString("vehicle_id"),
                    performedAt=java.time.Instant.parse(e.getString("performed_at")).toEpochMilli(),
                    odometerKm=e.getLong("odometer_km"),
                    place=e.optString("place"),note=e.optString("note"),
                    ownerAccount=ownerEmail
                ),
                actions=(0 until groups.length()).map { j ->
                    val a = groups.getJSONObject(j)
                    val parts = a.getJSONArray("parts")
                    cz.mvsoftware.mvgarage.data.ActionWithParts(
                        action=cz.mvsoftware.mvgarage.data.ServiceAction(
                            id=a.getString("id"),eventId=e.getString("id"),
                            catalogName=a.getString("name"),
                            finalPriceCents=if(a.isNull("final_price_cents")) null else a.getLong("final_price_cents"),
                            manualPrice=a.optBoolean("manual_price"),position=a.getInt("position")
                        ),
                        parts=(0 until parts.length()).map { k ->
                            val p = parts.getJSONObject(k)
                            cz.mvsoftware.mvgarage.data.ServicePart(
                                id=p.getString("id"),actionId=a.getString("id"),
                                label=p.getString("label"),amount=p.optString("amount"),
                                priceCents=if(p.isNull("price_cents")) null else p.getLong("price_cents"),
                                position=p.getInt("position")
                            )
                        }
                    )
                }
            )
        }
    }

    suspend fun syncServiceCatalog(
        ownerEmail: String,
        local: List<cz.mvsoftware.mvgarage.data.ServiceCustomAction>
    ): List<cz.mvsoftware.mvgarage.data.ServiceCustomAction> {
        val bearer = token() ?: throw AuthFailure("Přihlas se znovu.")
        local.filter { it.ownerAccount == ownerEmail }.forEach {
            call("/service/catalog",JSONObject().put("name",it.name),bearer)
        }
        val array = call("/service/catalog",bearer=bearer).getJSONArray("actions")
        return (0 until array.length()).map { i ->
            val e=array.getJSONObject(i)
            cz.mvsoftware.mvgarage.data.ServiceCustomAction(
                id=e.getString("id"),ownerAccount=ownerEmail,name=e.getString("name"))
        }
    }

    suspend fun logout() = execute {
        val previous=token()
        try {
            previous?.let { call("/auth/logout",bearer=it) }
        } finally {
            prefs.edit().remove("session").remove("offline_profile").apply()
            user=null
        }
    }
}
