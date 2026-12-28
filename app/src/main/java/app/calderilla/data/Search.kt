package app.calderilla.data

import java.text.Normalizer

/** Busca sin distinguir mayúsculas ni acentos. Deben aparecer todas las palabras, en la nota, la categoría o el importe. */
class ExpenseIndex(expenses: List<Expense>, categoryNames: Map<String, String>) {
    private val entries = expenses.map { it to plain("${it.note} ${categoryNames[it.categoryId].orEmpty()}") }

    fun find(query: String): List<Expense> {
        val words = plain(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val matchers = words.map { word -> word to AmountEntry.parse(word) }
        return entries.filter { (expense, text) ->
            matchers.all { (word, amount) -> word in text || (amount != null && matches(expense, amount)) }
        }.map { it.first }
    }

    /** "12" encuentra 12,00 y 12,50; "12,5" solo 12,50. */
    private fun matches(expense: Expense, amount: AmountEntry): Boolean =
        if (',' in amount.text) expense.amount == amount.hundredths else expense.amount / 100 == amount.hundredths / 100

    private companion object {
        val marks = Regex("\\p{M}+")
        fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").lowercase()
    }
}
