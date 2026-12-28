package app.calderilla.data

import java.time.LocalDate
import java.time.YearMonth

/** Una línea con barra: lo gastado en una categoría y su presupuesto, si lo tiene. */
data class WidgetRow(val category: Category, val spent: Long, val budget: Long?)

class WidgetContent(val today: Long, val month: Long, val favourites: List<Category>, val rows: List<WidgetRow>) {
    companion object {
        /** Días que cuentan para saber qué categorías se usan más. */
        const val USAGE_DAYS = 90L

        /** @param expenses los de los últimos [USAGE_DAYS] días, que incluyen el mes entero, y los futuros de este mes. */
        fun of(day: LocalDate, expenses: List<Expense>, categories: List<Category>, budgets: Map<String, Long>): WidgetContent {
            val visible = categories.filterNot { it.deleted }.sortedWith(compareBy(Category::position, Category::name))
            val month = expenses.filter { YearMonth.from(LocalDate.ofEpochDay(it.day)) == YearMonth.from(day) }
            val spent = month.groupBy { it.categoryId }.mapValues { (_, list) -> list.sumOf { it.amount } }
            // Los fijos se anotan solos: no necesitan botón.
            val uses = expenses.filterNot { it.isRecurring }.groupingBy { it.categoryId }.eachCount()
            val budgeted = visible.mapNotNull { category ->
                budgets[category.id]?.takeIf { it > 0 }?.let { WidgetRow(category, spent[category.id] ?: 0, it) }
            }
            return WidgetContent(
                today = expenses.filter { it.day == day.toEpochDay() }.sumOf { it.amount },
                month = month.sumOf { it.amount },
                favourites = visible.sortedByDescending { uses[it.id] ?: 0 }.take(4),
                // Primero el más ajustado. Sin presupuestos, las categorías en las que más se gasta.
                rows = budgeted.sortedByDescending { it.spent.toDouble() / it.budget!! }.ifEmpty {
                    visible.mapNotNull { c -> spent[c.id]?.let { WidgetRow(c, it, null) } }.sortedByDescending { it.spent }
                },
            )
        }
    }
}
