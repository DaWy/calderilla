package app.calderilla

import app.calderilla.data.AmountEntry
import app.calderilla.data.Csv
import app.calderilla.data.Expense
import app.calderilla.data.Money
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyTest {
    private fun type(keys: String) = keys.fold(AmountEntry()) { entry, key ->
        when (key) {
            ',' -> entry.comma()
            '<' -> entry.backspace()
            'k' -> entry.thousand()
            else -> entry.digit(key)
        }
    }

    @Test fun `teclear importes`() {
        assertEquals(1250, type("12,5").hundredths)
        assertEquals(1205, type("12,05").hundredths)
        assertEquals(1200, type("12").hundredths)
        assertEquals(50, type(",5").hundredths)
        assertEquals(0, type("").hundredths)
        assertEquals(500, type("05").hundredths)
    }

    @Test fun `no admite tercer decimal ni segunda coma`() {
        assertEquals("1,23", type("1,234").text)
        assertEquals("1,23", type("1,2,3").text)
    }

    @Test fun `borrar y miles`() {
        assertEquals(1200, type("12,<").hundredths)
        assertEquals("", type("<").text)
        assertEquals(1_500_000, type("15k").hundredths)
        assertEquals("", type("k").text)
    }

    @Test fun `limite de cifras`() {
        assertEquals(9, type("1234567890123").text.length)
    }

    @Test fun `editar texto libre`() {
        assertEquals(1250L, AmountEntry.parse("12.50")?.hundredths)
        assertEquals(1250L, AmountEntry.parse(" 12,5 ")?.hundredths)
        assertNull(AmountEntry.parse("12,505"))
        assertNull(AmountEntry.parse("-3"))
        assertNull(AmountEntry.parse(""))
        listOf(5L, 1205L, 1250L, 1200L).forEach { assertEquals(it, AmountEntry.of(it).hundredths) }
    }

    @Test fun `formato por moneda`() {
        val es = Locale.forLanguageTag("es-ES")
        assertEquals("12,50 €", Money.format(1250, "EUR", es).replace('\u00A0', ' '))
        assertTrue(Money.usesDecimals("EUR"))
        assertFalse(Money.usesDecimals("CLP"))
        assertFalse(Money.usesDecimals("COP"))
        assertFalse(Money.format(1_500_000, "CLP", es).contains(","))
    }

    @Test fun `importe a medio teclear segun la region`() {
        val es = Locale.forLanguageTag("es-ES")
        val mx = Locale.forLanguageTag("es-MX")
        assertEquals("12, €", Money.formatTyped(type("12,"), "EUR", es).replace('\u00A0', ' '))
        assertEquals("$12.5", Money.formatTyped(type("12,5"), "MXN", mx))
        assertEquals('.', Money.decimalSeparator("MXN", mx))
    }

    @Test fun `yuanes al estilo chino aunque el movil este en espanol`() {
        val es = Locale.forLanguageTag("es-ES")
        assertEquals("CNY", Money.DEFAULT_CURRENCY)
        assertEquals("¥1,234.50", Money.format(123_450, "CNY", es))
        assertEquals("¥12.5", Money.formatTyped(type("12,5"), "CNY", es))
        assertEquals("¥0", Money.formatTyped(type(""), "CNY", es))
        val rows = listOf(Expense("1", 1205, "cafe", "té, leche", 0, 0, "a"))
        val lines = Csv.build(rows, mapOf("cafe" to "Café"), "CNY", es).trim().split("\r\n")
        assertEquals("1970-01-01,12.05,CNY,Café,\"té, leche\"", lines[1])
    }

    @Test fun `csv escapa separadores y formulas`() {
        val rows = listOf(
            Expense("1", 1205, "cafe", "con \"leche\"; doble", 0, 0, "a"),
            Expense("2", 5, "cafe", "=1+1", 0, 0, "a"),
        )
        val lines = Csv.build(rows, mapOf("cafe" to "Café"), "EUR", Locale.forLanguageTag("es-ES")).trim().split("\r\n")
        assertEquals("1970-01-01;12,05;EUR;Café;\"con \"\"leche\"\"; doble\"", lines[1])
        assertEquals("1970-01-01;0,05;EUR;Café;'=1+1", lines[2])
    }
}
