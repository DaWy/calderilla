package app.calderilla.data

import java.time.LocalDate
import java.time.YearMonth

private const val PREFIX = "fijo-"

val Expense.isRecurring: Boolean get() = id.startsWith(PREFIX)

/** Se cuenta siempre desde el primer día: del 31 se pasa al 28 de febrero y se vuelve al 31 de marzo. */
private fun Recurring.days(): Sequence<LocalDate> {
    val first = LocalDate.ofEpochDay(start)
    return generateSequence(0L) { it + 1 }.map { first.plusMonths(it * everyMonths.coerceAtLeast(1)) }
}

fun Recurring.nextAfter(today: LocalDate): LocalDate = days().first { it > today }

/**
 * Gastos que corresponden hasta [today]. Cada móvil los crea por su cuenta y deben salir idénticos: por eso
 * el identificador depende del mes y la versión es la de la regla. Así no se duplican al sincronizar, y
 * cualquier cambio o borrado hecho a mano, siempre posterior, gana.
 */
fun Recurring.dueUpTo(today: LocalDate): List<Expense> = days().takeWhile { it <= today }.map { day ->
    Expense(
        id = "$PREFIX$id-${YearMonth.from(day)}",
        amount = amount,
        categoryId = categoryId,
        note = note,
        day = day.toEpochDay(),
        createdAt = day.toEpochDay() * 86_400_000,
        createdBy = createdBy,
        stamp = stamp,
        editor = editor,
    )
}.toList()
