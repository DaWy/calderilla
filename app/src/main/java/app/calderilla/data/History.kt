package app.calderilla.data

import java.time.LocalDate
import java.time.YearMonth

data class MonthTotal(val month: YearMonth, val amount: Long)

object History {
    /** Los [count] meses que acaban en [until], del más antiguo al más reciente. */
    fun of(categoryId: String, until: YearMonth, count: Int, expenses: List<Expense>): List<MonthTotal> {
        val totals = expenses.filter { it.categoryId == categoryId }
            .groupBy { YearMonth.from(LocalDate.ofEpochDay(it.day)) }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
        return (count - 1L downTo 0).map { until.minusMonths(it) }.map { MonthTotal(it, totals[it] ?: 0) }
    }

    /** Media de los meses terminados desde el primero con gasto, o null si aún no hay ninguno. */
    fun average(months: List<MonthTotal>, today: LocalDate): Long? {
        val finished = months.filter { it.month < YearMonth.from(today) }.dropWhile { it.amount == 0L }
        return if (finished.isEmpty()) null else finished.sumOf { it.amount } / finished.size
    }
}
