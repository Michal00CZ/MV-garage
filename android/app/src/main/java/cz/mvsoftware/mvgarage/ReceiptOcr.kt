package cz.mvsoftware.mvgarage

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Only explicit, unambiguous receipt data is populated; review always remains manual. */
data class ReceiptValues(
    val date: String? = null,
    val time: String? = null,
    val quantity: String? = null,
    val unitPrice: String? = null,
    val total: String? = null,
    val grade: String? = null,
    val energyType: String? = null,
    val station: String? = null,
    val payment: String? = null,
    val durationMinutes: String? = null
)

object ReceiptParser {
    private val amount = """(\d{1,6}(?:[.,]\d{1,3})?)"""
    private val decimalPattern = Regex(amount)
    private fun normalized(value: String): BigDecimal? =
        value.replace(" ", "").replace(',', '.').toBigDecimalOrNull()

    fun parse(raw: String): ReceiptValues {
        val lines = raw.lines().map { it.trim().replace(Regex("\\s+"), " ") }.filter { it.isNotBlank() }
        val joined = lines.joinToString(" ")
        val dateMatch = Regex("""\b(\d{1,2})[./-](\d{1,2})[./-](20\d{2})\b""")
            .find(joined)
        val date = dateMatch?.let {
            runCatching {
                LocalDate.of(it.groupValues[3].toInt(), it.groupValues[2].toInt(),
                    it.groupValues[1].toInt()).toString()
            }.getOrNull()
        }
        val time = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""").find(joined)?.let {
            runCatching { LocalTime.of(it.groupValues[1].toInt(), it.groupValues[2].toInt())
                .format(DateTimeFormatter.ofPattern("HH:mm")) }.getOrNull()
        }
        val upper = joined.uppercase()
        val grade = when {
            Regex("""\b(?:NATURAL\s*)?100\b|\bN100\b""").containsMatchIn(upper) -> "N100"
            Regex("""\b(?:NATURAL\s*)?98\b|\bN98\b""").containsMatchIn(upper) -> "N98"
            Regex("""\b(?:NATURAL\s*)?95\b|\bN95\b""").containsMatchIn(upper) -> "N95"
            Regex("""\bHVO\b|\bXTL\b""").containsMatchIn(upper) -> "XTL"
            Regex("""\bB10\b""").containsMatchIn(upper) -> "B10"
            Regex("""\bB7\b""").containsMatchIn(upper) -> "B7"
            else -> null
        }
        val type = when {
            grade?.startsWith("N") == true -> "PETROL"
            grade != null || Regex("""\bNAFTA\b|\bDIESEL\b""").containsMatchIn(upper) -> "DIESEL"
            Regex("""\bKWH\b|\bNAB[IÍ]JEN[IÍ]\b""").containsMatchIn(upper) -> "ELECTRICITY"
            Regex("""\bLPG\b""").containsMatchIn(upper) -> "LPG"
            Regex("""\bCNG\b""").containsMatchIn(upper) -> "CNG"
            else -> null
        }
        // Look for explicit quantities with a unit, not arbitrary numbers on the receipt.
        val quantityMatches = lines.flatMap { line ->
            Regex("""(\d{1,5}(?:[.,]\d{1,3})?)\s*(kWh|kg|litru|litr[uů]?|l)\b""",
                RegexOption.IGNORE_CASE).findAll(line).map { it.groupValues[1] }.toList()
        }.distinct()
        val quantity = quantityMatches.singleOrNull()?.let(::normalized)
        val priceMatches = lines.flatMap { line ->
            Regex("""(?:K[CČ]/(?:L|KG|KWH)|CENA\s*(?:ZA\s*)?(?:L|KG|KWH)|JEDNOTKOV[AÁ])\s*[:=]?\s*(\d{1,5}(?:[.,]\d{1,4})?)""",
                RegexOption.IGNORE_CASE).findAll(line).map { it.groupValues[1] }.toList()
        }.distinct()
        val rowPrices = lines.flatMap { line ->
            Regex("""\d{1,5}(?:[.,]\d{1,3})?\s*(?:kWh|kg|l)\s*[x×*]\s*(\d{1,5}(?:[.,]\d{1,4})?)""",
                RegexOption.IGNORE_CASE).findAll(line).map { it.groupValues[1] }.toList()
        }
        val unitPrices = (priceMatches + rowPrices).distinct()
        val unitPrice = unitPrices.singleOrNull()?.let(::normalized)
        val totalMatches = lines.filter {
            Regex("""CELKEM|K\s*ÚHRADĚ|K\s*UHRAD[EĚ]|TOTAL|ZAPLACENO|ČÁSTKA""",
                RegexOption.IGNORE_CASE).containsMatchIn(it)
        }.mapNotNull { line -> decimalPattern.findAll(line).lastOrNull()?.value?.let(::normalized) }
            .distinct()
        val total = totalMatches.singleOrNull()
        val station = lines.take(4).firstOrNull {
            Regex("""(SHELL|OMV|ORLEN|BENZINA|MOL|EUROOIL|TANK\s*ONO|ČERPAC[IÍ]\s*STANICE|IONITY|TESLA|PREPOINT|ČEZ)""",
                RegexOption.IGNORE_CASE).containsMatchIn(it)
        }?.take(100)
        val payment = when {
            Regex("""PLATEBN[IÍ]\s*KART|MASTERCARD|VISA|KARTA\s*\*|CARD""",
                RegexOption.IGNORE_CASE).containsMatchIn(joined) -> "Platební karta"
            Regex("""HOTOVOST|CASH""", RegexOption.IGNORE_CASE).containsMatchIn(joined) -> "Hotovost"
            else -> null
        }
        val duration = Regex("""(?:DOBA\s*NAB[IÍ]JEN[IÍ]|DURATION)\s*:?\s*(\d{1,3})\s*MIN""",
            RegexOption.IGNORE_CASE).find(joined)?.groupValues?.get(1)
        // Prefer explicit total and never invent values when OCR is ambiguous.
        return ReceiptValues(date, time, quantity?.stripTrailingZeros()?.toPlainString(),
            unitPrice?.stripTrailingZeros()?.toPlainString(),
            total?.setScale(2, RoundingMode.HALF_UP)?.toPlainString(), grade, type,
            station, payment, duration)
    }
}
