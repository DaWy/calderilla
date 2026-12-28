package app.calderilla

import app.calderilla.data.Expense
import app.calderilla.data.WidgetContent
import app.calderilla.data.defaultCategories
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetContentTest {
    private val today = LocalDate.parse("2026-12-28")
    private var next = 0
    private fun expense(amount: Long, category: String, day: String, id: String = "e${next++}") =
        Expense(id, amount, category, "", LocalDate.parse(day).toEpochDay(), 0, "a")

    private val expenses = listOf(
        expense(100, "ocio", "2026-12-28"),
        expense(200, "cafe", "2026-12-01"),
        expense(400, "ocio", "2026-11-30"),
        expense(9_000, "casa", "2026-12-01", id = "fijo-r-2026-12"),
    )

    @Test fun `totales de hoy y del mes`() {
        val content = WidgetContent.of(today, expenses, defaultCategories, emptyMap())
        assertEquals(100, content.today)
        assertEquals(9_300, content.month)
    }

    @Test fun `las mas usadas primero, sin contar los fijos`() {
        val content = WidgetContent.of(today, expenses, defaultCategories, emptyMap())
        assertEquals(listOf("ocio", "cafe", "super", "comer-fuera"), content.favourites.map { it.id })
    }

    @Test fun `primero el presupuesto mas ajustado, sin categorias quitadas`() {
        val categories = defaultCategories.map { if (it.id == "salud") it.copy(deleted = true) else it }
        val budgets = mapOf("casa" to 10_000L, "cafe" to 150L, "super" to 500L, "salud" to 10L)
        val rows = WidgetContent.of(today, expenses, categories, budgets).rows
        assertEquals(listOf("cafe", "casa", "super"), rows.map { it.category.id })
        assertEquals(listOf(200L, 9_000L, 0L), rows.map { it.spent })
    }

    @Test fun `sin presupuestos salen las categorias con mas gasto`() {
        val rows = WidgetContent.of(today, expenses, defaultCategories, emptyMap()).rows
        assertEquals(listOf("casa", "cafe", "ocio"), rows.map { it.category.id })
        assertNull(rows.first().budget)
    }
}
