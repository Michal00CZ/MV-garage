package cz.mvsoftware.mvgarage

import cz.mvsoftware.mvgarage.data.VehicleEntity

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
