package app.calderilla

import app.calderilla.data.Backup
import app.calderilla.data.Budget
import app.calderilla.data.Category
import app.calderilla.data.Expense
import app.calderilla.data.ExpenseIndex
import app.calderilla.data.History
import app.calderilla.data.Recurring
import app.calderilla.data.dueUpTo
import app.calderilla.data.nextAfter
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ImprovementsTest {
    private fun day(text: String) = LocalDate.parse(text).toEpochDay()
    private fun rule(start: String, months: Int = 1) =
        Recurring("r", 900, "casa", "Luz", day(start), months, "a", stamp = 50, editor = "a")
    private fun expense(id: String, amount: Long, category: String = "cafe", note: String = "", on: String = "2026-12-01") =
        Expense(id, amount, category, note, day(on), 0, "a")

    @Test fun `el dia 31 se adapta a cada mes`() {
        val days = rule("2026-12-31").dueUpTo(LocalDate.parse("2027-03-31")).map { LocalDate.ofEpochDay(it.day).toString() }
        assertEquals(listOf("2026-12-31", "2027-01-31", "2027-02-28", "2027-03-31"), days)
    }

    @Test fun `un gasto fijo futuro no se anota y el anual respeta el intervalo`() {
        assertTrue(rule("2027-01-05").dueUpTo(LocalDate.parse("2027-01-04")).isEmpty())
        assertEquals(2, rule("2026-01-05", 12).dueUpTo(LocalDate.parse("2027-01-05")).size)
        assertEquals(LocalDate.parse("2028-01-05"), rule("2026-01-05", 12).nextAfter(LocalDate.parse("2027-01-05")))
    }

    @Test fun `dos moviles generan el mismo gasto y una edicion a mano gana`() {
        val today = LocalDate.parse("2026-12-05")
        val generated = rule("2026-12-05").dueUpTo(today).single()
        assertEquals(generated, rule("2026-12-05").dueUpTo(today).single())
        assertTrue(generated.copy(deleted = true, stamp = 51, editor = "b").version > generated.version)
        // Cambiar el día de la regla no duplica el mes ya anotado.
        assertEquals(generated.id, rule("2026-12-02").dueUpTo(today).single().id)
    }

    @Test fun `copia de seguridad ida y vuelta`() {
        val rows = listOf(
            expense("1", 1250, note = "té ☕").copy(archived = true), expense("2", 5).copy(deleted = true, stamp = 9, editor = "b"),
            Category("x", "Perro", "🐶", 1, 9, stamp = 5, editor = "a"), Budget("cafe", 5_000, stamp = 3, editor = "a"), rule("2026-12-31", 3),
        )
        val copy = Backup.decode(Backup("CNY", "Ana", mapOf("a" to "Ana", "b" to "Luis"), rows).encode())
        assertEquals(rows, copy.rows)
        assertEquals("CNY", copy.currency)
        assertEquals("Ana", copy.personName)
        assertEquals(mapOf("a" to "Ana", "b" to "Luis"), copy.authors)
    }

    @Test fun `rechaza archivos que no son una copia`() {
        val good = Backup("CNY", "", emptyMap(), emptyList()).encode()
        listOf("", "hola", "{}", good.dropLast(5), good.replace("CNY", "???"), good.replace("\"version\":1", "\"version\":2")).forEach {
            assertThrows(it, IOException::class.java) { Backup.decode(it) }
        }
    }

    @Test fun `buscar por nota categoria e importe`() {
        val index = ExpenseIndex(
            listOf(expense("1", 1250, note = "Con leche"), expense("2", 1200), expense("3", 300, "casa", "Bombilla")),
            mapOf("cafe" to "Café", "casa" to "Casa"),
        )
        fun find(query: String) = index.find(query).map { it.id }
        assertEquals(listOf("1", "2"), find("CAFE"))
        assertEquals(listOf("1"), find("café leche"))
        assertEquals(listOf("1", "2"), find("12"))
        assertEquals(listOf("1"), find("12.5"))
        assertEquals(listOf("3"), find("bombi"))
        assertTrue(find("  ").isEmpty())
        assertTrue(find("casa leche").isEmpty())
    }

    @Test fun `evolucion y media sin contar el mes en curso`() {
        val expenses = listOf(expense("1", 100, on = "2026-10-03"), expense("2", 300, on = "2026-11-30"),
            expense("3", 999, on = "2026-12-01"), expense("4", 7, "casa", on = "2026-11-01"))
        val months = History.of("cafe", YearMonth.of(2026, 12), 6, expenses)
        assertEquals(listOf(0L, 0L, 0L, 100L, 300L, 999L), months.map { it.amount })
        assertEquals(YearMonth.of(2026, 7), months.first().month)
        assertEquals(200L, History.average(months, LocalDate.parse("2026-12-28")))
        assertNull(History.average(History.of("cafe", YearMonth.of(2026, 12), 6, emptyList()), LocalDate.parse("2026-12-28")))
    }
}
