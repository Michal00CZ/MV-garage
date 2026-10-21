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
        // ML Kit may return each printed column as a separate line.
        // Limit scanning to the item section, before payment/tax details.
        val startItem = lines.indexOfFirst {
            Regex("""\bMNO[ŽZ]STV[IÍ]\b|\bCENA/MJ\b|\bCENA\s*/\s*MJ\b""",
                RegexOption.IGNORE_CASE).containsMatchIn(it)
        }.let { if (it < 0) 0 else it }
        val endItem = lines.indexOfFirst {
            Regex("""CELKEM\s*K\s*[ÚU]HRAD|PLATEBN[IÍ]\s*KARTA|REKAPITULACE\s*DPH""",
                RegexOption.IGNORE_CASE).containsMatchIn(it)
        }.let { if (it <= startItem) lines.size else it }
        val itemLines = lines.subList(startItem, endItem)
        val itemText = itemLines.joinToString(" ")
        val decimalNumber = """\d{1,6}\s*[.,]\s*\d{2,3}"""
        val qtyRegex = Regex("""($decimalNumber)\s*(?:kWh|kg|l|litru|litrů)\b""",
            RegexOption.IGNORE_CASE)
        val quantityCandidates = qtyRegex.findAll(itemText)
            .mapNotNull { normalized(it.groupValues[1]) }.filter { it > BigDecimal.ZERO }
            .distinct().toList()
        val qty = quantityCandidates.singleOrNull()
        // A short OCR item window may split "38,80 L x 22,90 = 888,60" across lines.
        val unitPriceMatch = Regex(
            """(?:kWh|kg|l)\s*[x×*]\s*($decimalNumber)""", RegexOption.IGNORE_CASE
        ).find(itemText)
        val priceAfterMultiply = unitPriceMatch?.groupValues?.get(1)?.let(::normalized)
        val explicitPrice = Regex(
            """(?:CENA\s*/\s*MJ|CENA\s*ZA\s*(?:L|KG|KWH)|K[CČ]\s*/\s*(?:L|KG|KWH))\s*[:=]?\s*($decimalNumber)""",
            RegexOption.IGNORE_CASE).find(itemText)?.groupValues?.get(1)?.let(::normalized)
        val price = priceAfterMultiply ?: explicitPrice
        // Separate invoice amount from payment confirmation and excise-tax rates.
        val totalLabels = lines.mapIndexedNotNull { index, line ->
            if (Regex("""(?:CELKEM\s*K\s*[ÚU]HRAD[ĚE]?|K\s*[ÚU]HRAD[ĚE]?|^CELKEM\s*:?)""",
                    RegexOption.IGNORE_CASE).containsMatchIn(line)) index else null
        }
        val totals = totalLabels.mapNotNull { index ->
            val fragment = lines.drop(index).take(3).joinToString(" ")
            Regex("""($decimalNumber)\s*(?:K[CČ]|CZK)?\b""",
                RegexOption.IGNORE_CASE).find(fragment)?.groupValues?.get(1)?.let(::normalized)
        }.distinct()
        val printedTotal = totals.singleOrNull()
        val rowTotal = Regex("""=\s*($decimalNumber)""").find(itemText)
            ?.groupValues?.get(1)?.let(::normalized)
        // Use arithmetic to reject OCR false positives, not to substitute receipt prices.
        val validated = qty != null && price != null && (printedTotal ?: rowTotal)?.let {
            (qty.multiply(price) - it).abs() <= BigDecimal("0.25")
        } == true
        val finalQuantity = if (validated || quantityCandidates.size == 1) qty else null
        val finalPrice = if (validated || priceAfterMultiply != null) price else null
        val finalTotal = printedTotal ?: rowTotal
        val station = lines.take(4).firstOrNull {
            Regex("""(SHELL|OMV|ORLEN|BENZINA|TOMEGAS|MOL|EUROOIL|TANK\s*ONO|ČERPAC[IÍ]\s*STANICE|IONITY|TESLA|PREPOINT|ČEZ)""",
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
        return ReceiptValues(date, time, finalQuantity?.stripTrailingZeros()?.toPlainString(),
            finalPrice?.stripTrailingZeros()?.toPlainString(),
            finalTotal?.setScale(2, RoundingMode.HALF_UP)?.toPlainString(), grade, type,
            station, payment, duration)
    }
}
