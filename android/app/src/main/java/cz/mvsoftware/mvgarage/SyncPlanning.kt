package cz.mvsoftware.mvgarage

import cz.mvsoftware.mvgarage.data.VehicleEntity
import cz.mvsoftware.mvgarage.data.ServiceWithActions

/** Only this account's unlinked records are eligible for initial import. */
internal fun pendingVehicleImports(
    local: List<VehicleEntity>, remote: List<RemoteVehicle>, account: String
): List<VehicleEntity> {
    val serverLinkedLocalIds = remote.mapNotNull { it.localId }.toSet()
    return local.filter {
        it.serverId == null && it.id !in serverLinkedLocalIds &&
            (it.syncAccount == null || it.syncAccount == account)
    }
}

/** Trigger only when a validated default network becomes available, not on
 * repeated capability notifications. Access is serialized on the UI scope. */
internal class ReconnectTracker<T> {
    private var ready: T? = null
    fun changed(network: T, usable: Boolean): Boolean {
        if (!usable) {
            if (ready == network) ready = null
            return false
        }
        if (ready == network) return false
        ready = network
        return true
    }
    fun lost(network: T) { if (ready == network) ready = null }
}

internal data class ServiceUploadPlan(
    val entries: List<ServiceWithActions>,
    val byLocalId: Map<String, String>,
    val byServerId: Map<String, String>,
    val active: Set<String>,
    val localCount: Int,
    val unlinkedCount: Int,
    val ownerMismatchCount: Int,
    val lockedCount: Int
)

/** Never widen access to another account or a locked vehicle to make sync pass. */
internal fun planServiceUploads(
    vehicles: List<VehicleEntity>, records: List<ServiceWithActions>, account: String
): ServiceUploadPlan {
    val scoped = vehicles.filter { it.syncAccount == null || it.syncAccount == account }
    val scopedById = scoped.associateBy { it.id }
    val linked = scoped.filter { it.syncAccount == account && !it.serverId.isNullOrBlank() }
    val byLocal = linked.associate { it.id to requireNotNull(it.serverId) }
    val active = linked.filter { it.canInteract }.map { it.id }.toSet()
    val local = records.filter { it.event.vehicleId in scopedById }
    val owned = local.filter { it.event.ownerAccount.isBlank() || it.event.ownerAccount == account }
    val eligible = owned.filter { it.event.vehicleId in active }
    return ServiceUploadPlan(
        eligible, byLocal, byLocal.entries.associate { (id, server) -> server to id }, active,
        local.size,
        owned.count { scopedById.getValue(it.event.vehicleId).canInteract && it.event.vehicleId !in active },
        local.count { scopedById.getValue(it.event.vehicleId).canInteract && it.event.ownerAccount.isNotBlank() && it.event.ownerAccount != account },
        owned.count { !scopedById.getValue(it.event.vehicleId).canInteract }
    )
}
