package cz.mvsoftware.mvgarage.data

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

data class ReminderFormFields(
    val dueAt: Long?,
    val dueOdometerKm: Long?,
    val repeatMonths: Int?,
    val repeatKm: Long?,
    val remindDaysBefore: Int,
    val remindKmBefore: Long
)

sealed interface ReminderFormResult {
    data class Valid(val fields: ReminderFormFields) : ReminderFormResult
    data class Invalid(val message: String) : ReminderFormResult
}

/**
 * Date and mileage are alternatives. Neither repeating interval imposes
 * a date/mileage requirement on the initial trigger of the other type.
 * Empty optional warning thresholds use their defaults.
 */
fun parseReminderForm(
    title: String, dateInput: String, kmInput: String, monthsInput: String,
    repeatKmInput: String, daysInput: String, kmBeforeInput: String
): ReminderFormResult {
    fun invalid(msg: String) = ReminderFormResult.Invalid(msg)
    if (title.isBlank()) return invalid("Zadej název připomínky.")
    if (title.length > 120) return invalid("Název může mít nejvýše 120 znaků.")

    val dateText = dateInput.trim()
    val dueAt = if (dateText.isBlank()) null else {
        val date = runCatching { LocalDate.parse(dateText) }.getOrNull()
            ?: runCatching {
                LocalDate.parse(dateText,
                    DateTimeFormatter.ofPattern("d.M.uuuu")
                        .withResolverStyle(ResolverStyle.STRICT))
            }.getOrNull()
            ?: return invalid("Neplatné datum. Použij RRRR-MM-DD nebo DD.MM.RRRR; datum není povinné.")
        date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    fun readKm(value: String): Long? =
        value.filterNot { it.isWhitespace() || it == '\u00A0' || it == '\u202F' }
            .toLongOrNull()

    val km = if (kmInput.isBlank()) null else {
        readKm(kmInput) ?: return invalid("Tachometr musí být celé číslo v kilometrech (např. 10 500).")
    }
    if (km != null && km < 0L) return invalid("Tachometr nesmí být záporný.")
    if (dueAt == null && km == null) {
        return invalid("Zadej datum nebo stav tachometru. Stačí vyplnit jedno z těchto polí.")
    }

    val months = if (monthsInput.isBlank()) null else {
        monthsInput.trim().toIntOrNull() ?: return invalid("Opakování v měsících musí být celé číslo.")
    }
    if (months != null && months !in 1..240) {
        return invalid("Opakování v měsících musí být mezi 1 a 240.")
    }
    val repeatKm = if (repeatKmInput.isBlank()) null else {
        readKm(repeatKmInput) ?: return invalid("Opakování po kilometrech musí být celé číslo.")
    }
    if (repeatKm != null && repeatKm <= 0L) {
        return invalid("Opakování po kilometrech musí být kladné číslo.")
    }
    val days = if (daysInput.isBlank()) 7 else {
        daysInput.trim().toIntOrNull() ?: return invalid("Počet dní předem musí být celé číslo.")
    }
    if (days !in 0..365) return invalid("Počet dní předem musí být mezi 0 a 365.")
    val kmBefore = if (kmBeforeInput.isBlank()) 500L else {
        readKm(kmBeforeInput) ?: return invalid("Počet km předem musí být celé číslo.")
    }
    if (kmBefore < 0L) return invalid("Počet km předem nesmí být záporný.")

    return ReminderFormResult.Valid(
        ReminderFormFields(dueAt, km, months, repeatKm, days, kmBefore)
    )
}
