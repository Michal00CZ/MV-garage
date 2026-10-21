package cz.mvsoftware.mvgarage

import org.junit.Assert.assertEquals
import org.junit.Test

class ReceiptParserTest {
    @Test fun tomegasLpgReceiptWithSeparatePaymentAndTax() {
        val receipt = """
            TOMEGAS s.r.o.
            Čerpací stanice:
            ČS LPG TOMEGAS
            Hraničká, Lipník nad Bečvou
            Datum a čas: 21.10.2026, 6:55:18
            DPH Název
            Množství Cena/MJ Celkem
            (A) 21,0% LPG
            38,80 L x 22,90 = 888,60
            Celkem k úhradě: 888,60 Kč
            PLATEBNÍ KARTA
            PRODEJ CZK 888,60
            Sazba: 2,15 Kč/1,00 L
            Spotřební daň: 83,42 Kč
        """.trimIndent()
        val v = ReceiptParser.parse(receipt)
        assertEquals("2026-10-21", v.date)
        assertEquals("06:55", v.time)
        assertEquals("LPG", v.energyType)
        assertEquals("38.8", v.quantity)
        assertEquals("22.9", v.unitPrice)
        assertEquals("888.60", v.total)
        assertEquals("Platební karta", v.payment)
    }

    @Test fun doesNotMistakeTaxAmountForFuelQuantity() {
        val v = ReceiptParser.parse("""
            LPG
            Množství 38,80 L
            Daň 83,42 Kč
            Celkem k úhradě: 888,60 Kč
        """.trimIndent())
        assertEquals("38.8", v.quantity)
        assertEquals(null, v.unitPrice)
        assertEquals("888.60", v.total)
    }

    @Test fun neverFillsPriceFromUnrelatedNumbers() {
        val v = ReceiptParser.parse("Doklad: 60683\\nDPH 21,0%\\nČerpací stanice LPG")
        assertEquals(null, v.quantity)
        assertEquals(null, v.unitPrice)
        assertEquals(null, v.total)
    }

    @Test fun mlKitReturnsSeparateColumnsAndPrice() {
        val receipt = """
            TOMEGAS s.r.o.
            ČS LPG TOMEGAS
            Datum a čas: 21.10.2026, 6:55:18
            Množství
            Cena/MJ
            Celkem
            (A) 21,0% LPG
            38,80 L
            x
            22,90
            =
            888,60
            Celkem k úhradě:
            888,60 Kč
            PLATEBNÍ KARTA
            Sazba: 2,15 Kč/1,00 L
        """.trimIndent()
        val v = ReceiptParser.parse(receipt)
        assertEquals("38.8", v.quantity)
        assertEquals("22.9", v.unitPrice)
        assertEquals("888.60", v.total)
    }
    @Test fun actualMlKitOutputWithReversedColumnsAndCommaSpaces() {
        val receipt = """
            Položky (A) prodavà provozOvatel:
            TOMEGAS s. r.o.
            IC0. 25174363, DIC: CZ25174363
            Táborská 260, Mi levsko
            Hranická, Lipník nad BečVou
            Cerpací stanice:
            ČS LPG TOMEGAS
            21. 10. 2026, 6:55:18
            DD26008633
            Zdenka
            Z.
            Datum a čas:
            Vystavil:
            Doklad:
            Daňový doklad
            Celkem
            Cena/MJ
            Název
            Mnożstyí
            DPH
            888, 60
            22, 90
            38, 80 L X
            (A)
            21,
            O%
            LPG
            88, 60 KE
            Celken k úradè:
            PLATEBNÍ KARTA
            VISA 0
            CZK 888, 60
            21. 10.2026, 6:55:18
            Schváleno
            PRODEJ
            Rekapitulace
            DPH a
            SPD
            83, 42 KC
            2, 15 KC/1, UU L
        """.trimIndent()
        val v = ReceiptParser.parse(receipt)
        assertEquals("2026-10-21", v.date)
        assertEquals("06:55", v.time)
        assertEquals("LPG", v.energyType)
        assertEquals("38.8", v.quantity)
        assertEquals("22.9", v.unitPrice)
        assertEquals("888.60", v.total)
        assertEquals("Platební karta", v.payment)
    }

}
