package cz.mvsoftware.mvgarage

import cz.mvsoftware.mvgarage.data.RecordSaveResult
import cz.mvsoftware.mvgarage.data.OdometerReference
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun referenceText(reference: OdometerReference): String =
    reference.recordType + " ze dne " +
        Instant.ofEpochMilli(reference.recordedAt).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")) +
        " (" + reference.odometerKm + " km)"

internal fun recordSaveMessage(
    result: RecordSaveResult,
    enteredKm: Long?,
    genericFailure: String
): String = when (result) {
    RecordSaveResult.Saved -> ""
    RecordSaveResult.InvalidValues -> "Zkontroluj platnost zadaných údajů."
    RecordSaveResult.VehicleUnavailable -> "Pro toto vozidlo nyní nelze ukládat záznamy."
    RecordSaveResult.StorageFailure -> genericFailure
    RecordSaveResult.ServerManaged -> "Tento záznam je synchronizován se serverem. Úpravy a mazání budou dostupné po rozšíření serverového API."
    is RecordSaveResult.BelowPrevious ->
        "Zadaný stav " + enteredKm + " km je nižší než starší záznam " +
            referenceText(result.reference) + "."
    is RecordSaveResult.AboveNext ->
        "Zadaný stav " + enteredKm + " km je vyšší než pozdější záznam " +
            referenceText(result.reference) + "."
}
