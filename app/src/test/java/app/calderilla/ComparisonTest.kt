package app.calderilla

import app.calderilla.data.CategoryChange
import app.calderilla.data.Comparison
import app.calderilla.data.Expense
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComparisonTest {
    private fun expense(amount: Long, category: String, day: String, archived: Boolean = false) =
        Expense("$category-$day-$amount", amount, category, "", LocalDate.parse(day).toEpochDay(), 0, "a", archived = archived)

    private val november = listOf(expense(300, "cafe", "2026-11-05"), expense(900, "casa", "2026-11-25"))
    private val december = listOf(expense(500, "cafe", "2026-12-03"), expense(200, "cafe", "2026-12-04", archived = true))

    @Test fun `el mes en curso se compara con los mismos dias`() {
        val result = Comparison.of(YearMonth.of(2026, 12), LocalDate.of(2026, 12, 10), december, november)
        assertEquals(10, result.upToDay)
        assertEquals(listOf(CategoryChange("cafe", 700, 300)), result.categories)
    }

    @Test fun `un mes terminado se compara entero e incluye lo que solo hubo antes`() {
        val result = Comparison.of(YearMonth.of(2026, 12), LocalDate.of(2027, 1, 2), december, november)
        assertNull(result.upToDay)
        assertEquals(listOf(CategoryChange("cafe", 700, 300), CategoryChange("casa", 0, 900)), result.categories)
        assertEquals(700, result.current)
        assertEquals(1200, result.previous)
    }

    @Test fun `el ultimo dia ya cuenta el mes anterior entero`() {
        assertNull(Comparison.of(YearMonth.of(2026, 12), LocalDate.of(2026, 12, 31), december, november).upToDay)
    }
}
