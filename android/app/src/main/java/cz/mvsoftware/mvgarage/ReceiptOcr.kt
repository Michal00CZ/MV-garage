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
        value.replace(Regex("""\s+"""), "").replace(',', '.').toBigDecimalOrNull()

    fun parse(raw: String): ReceiptValues {
        val lines = raw.lines().map { it.trim().replace(Regex("""\s+"""), " ") }.filter { it.isNotBlank() }
        val joined = lines.joinToString(" ")
        val dateMatch = Regex("""\b(\d{1,2})\s*[./-]\s*(\d{1,2})\s*[./-]\s*(20\d{2})\b""")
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
        // Printed receipt columns often arrive in right-to-left order from ML Kit:
        // total, unit price, quantity. Keep the detected row within the item section.
        val decimalNumber = """\d{1,6}\s*[.,]\s*\d{2,3}"""
        val numberRegex = Regex("""(?<!\d)($decimalNumber)(?!\d)""")
        val quantityRegex = Regex("""($decimalNumber)\s*(?:kWh|kg|L)\b""",
            RegexOption.IGNORE_CASE)
        val quantityHits = lines.mapIndexedNotNull { index, line ->
            quantityRegex.find(line)?.let { match ->
                normalized(match.groupValues[1])?.let { index to it }
            }
        }
        val headerIndex = lines.indexOfFirst {
            Regex("""(?:CENA\s*/\s*MJ|MNO[ŽZŻ]STV|N[AÁ]ZEV)""",
                RegexOption.IGNORE_CASE).containsMatchIn(it)
        }
        val itemEndIndex = lines.indexOfFirst {
            Regex("""PLATEBN[IÍ]\s*KART|CELK[EA]M\s*K\s*[ÚU]HRAD|REKAPITULACE\s*DPH""",
                RegexOption.IGNORE_CASE).containsMatchIn(it)
        }.let { if (it < 0) lines.size else it }
        val itemQuantityHits = quantityHits.filter { (index, _) ->
            index < itemEndIndex &&
                (headerIndex < 0 || (index >= headerIndex && index - headerIndex <= 18))
        }
        val quantityHit = itemQuantityHits.singleOrNull()
        val quantity = quantityHit?.second
        // The last number on the quantity line can be part of a multiplier.
        // Unrelated fiscal values later on the receipt are excluded.
        val quantityIndex = quantityHit?.first ?: -1
        val candidateNumbers = if (quantityIndex >= 0) {
            (lines.subList((quantityIndex - 8).coerceAtLeast(0), quantityIndex) +
                listOf(lines[quantityIndex].replaceFirst(quantityRegex, " ")) +
                lines.drop(quantityIndex + 1).take(5).takeWhile {
                    !Regex("""^(?:SAZBA|SPOT[ŘR]EBN[IÍ]|DA[ŇN]\b|REKAPITULACE)""",
                        RegexOption.IGNORE_CASE).containsMatchIn(it)
                })
                .flatMap { line ->
                    numberRegex.findAll(line).mapNotNull {
                        normalized(it.groupValues[1])
                    }.toList()
                }
        } else emptyList()
        // Matching an amount with a unit price mathematically is more reliable
        // than assuming ML Kit preserves the receipt's column order.
        val amountCandidates = candidateNumbers.filter { it >= BigDecimal("1") }.distinct()
        val pairs = amountCandidates.flatMap { possibleTotal ->
            amountCandidates.filter { it != possibleTotal && it < possibleTotal }
                .map { possiblePrice -> possiblePrice to possibleTotal }
        }.filter { (possiblePrice, possibleTotal) ->
            quantity != null &&
                (quantity.multiply(possiblePrice) - possibleTotal).abs() <= BigDecimal("0.25")
        }.distinct()
        val selectedPair = pairs.singleOrNull()
        // Payment terminal output offers a second independent confirmation.
        val paymentTotal = lines.indexOfFirst {
            Regex("""\bCZK\b""").containsMatchIn(it)
        }.takeIf { it >= 0 }?.let { index ->
            Regex("""\bCZK\s*($decimalNumber)""").find(lines[index])
                ?.groupValues?.get(1)?.let(::normalized)
        }
        val printedPayable = lines.indexOfFirst {
            Regex("""CELK[EA]M\s*K\s*[ÚU]RAD|CELKEM\s*K\s*ÚHRAD""",
                RegexOption.IGNORE_CASE).containsMatchIn(it)
        }.takeIf { it >= 0 }?.let { index ->
            val line = lines[index]
            val next = lines.getOrNull(index + 1).orEmpty()
            numberRegex.find(line)?.groupValues?.get(1)?.let(::normalized)
                ?: numberRegex.find(next)?.groupValues?.get(1)?.let(::normalized)
        }
        val unitPrice = selectedPair?.first
        // Preserve the payment or payable figure; don't invent a calculated total.
        val total = when {
            selectedPair != null && paymentTotal == selectedPair.second -> paymentTotal
            selectedPair != null && printedPayable == selectedPair.second -> printedPayable
            paymentTotal != null && printedPayable != null && paymentTotal != printedPayable -> paymentTotal
            else -> printedPayable ?: paymentTotal ?: selectedPair?.second
        }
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
        return ReceiptValues(date, time, quantity?.stripTrailingZeros()?.toPlainString(),
            unitPrice?.stripTrailingZeros()?.toPlainString(),
            total?.setScale(2, RoundingMode.HALF_UP)?.toPlainString(), grade, type,
            station, payment, duration)
    }
}
