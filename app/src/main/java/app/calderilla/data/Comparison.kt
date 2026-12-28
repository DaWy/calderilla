package app.calderilla.data

import java.time.LocalDate
import java.time.YearMonth

data class CategoryChange(val categoryId: String, val current: Long, val previous: Long)

/** Gasto por categoría de un mes frente al anterior. */
class Comparison(val categories: List<CategoryChange>, /** Último día del mes anterior incluido, o null si es entero. */ val upToDay: Int?) {
    val current = categories.sumOf { it.current }
    val previous = categories.sumOf { it.previous }

    companion object {
        /** El mes en curso se compara solo con los mismos días del anterior: entero, parecería siempre que se gasta menos. */
        fun of(month: YearMonth, today: LocalDate, expenses: List<Expense>, previousExpenses: List<Expense>): Comparison {
            val upToDay = today.dayOfMonth.takeIf { month == YearMonth.from(today) && it < month.minusMonths(1).lengthOfMonth() }
            val current = totals(expenses)
            val previous = totals(
                previousExpenses.filter { upToDay == null || LocalDate.ofEpochDay(it.day).dayOfMonth <= upToDay },
            )
            val categories = (current.keys + previous.keys)
                .map { CategoryChange(it, current[it] ?: 0, previous[it] ?: 0) }
                .sortedWith(compareByDescending(CategoryChange::current).thenByDescending(CategoryChange::previous))
            return Comparison(categories, upToDay)
        }

        private fun totals(expenses: List<Expense>) =
            expenses.groupBy { it.categoryId }.mapValues { (_, list) -> list.sumOf { it.amount } }
    }
}
