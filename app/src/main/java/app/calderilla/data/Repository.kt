package app.calderilla.data

import app.calderilla.sync.SyncStore
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Única puerta de escritura. Las operaciones bloqueantes de [SyncStore] se llaman desde hilos de E/S. */
class Repository(
    private val db: AppDatabase,
    private val deviceId: String,
    private val onLocalChange: () -> Unit,
    private val onAnyChange: () -> Unit,
) : SyncStore {
    val categories = db.categories().observeAll()
    val budgets = db.budgets().observeLive()
    val recurring = db.recurring().observeLive()
    val allExpenses = db.expenses().observeLive()

    fun expense(id: String) = db.expenses().observe(id)

    fun expensesBetween(from: LocalDate, to: LocalDate) =
        db.expenses().between(from.toEpochDay(), to.toEpochDay())

    fun totalOn(day: LocalDate) = db.expenses().totalOn(day.toEpochDay())

    suspend fun seed() = withContext(Dispatchers.IO) {
        db.runInTransaction {
            if (db.categories().count() == 0) defaultCategories.forEach(db.categories()::put)
        }
    }

    fun newExpense(amount: Long, categoryId: String, note: String, day: LocalDate) = Expense(
        id = UUID.randomUUID().toString(),
        amount = amount,
        categoryId = categoryId,
        note = note.trim(),
        day = day.toEpochDay(),
        createdAt = System.currentTimeMillis(),
        createdBy = deviceId,
    )

    fun newRecurring(day: LocalDate) =
        Recurring(UUID.randomUUID().toString(), 0, "", "", day.toEpochDay(), everyMonths = 1, createdBy = deviceId)

    /** Anota los gastos fijos que ya tocan. Uno borrado a mano sigue en la tabla, así que no vuelve. */
    fun addDue(today: LocalDate = LocalDate.now()) {
        val added = db.runInTransaction<Int> {
            db.recurring().live().flatMap { it.dueUpTo(today) }
                .filter { db.expenses().find(it.id) == null }
                .onEach(db.expenses()::put).size
        }
        if (added > 0) onAnyChange()
    }

    suspend fun save(item: Syncable) = saveAll(listOf(item))

    suspend fun saveAll(items: List<Syncable>) {
        withContext(Dispatchers.IO) {
            db.runInTransaction {
                // Nunca por debajo de lo ya visto: una edición posterior gana aunque el reloj vaya atrasado.
                var stamp = maxOf(System.currentTimeMillis(), db.stamps().latest() + 1)
                items.forEach { item ->
                    put(
                        when (item) {
                            is Expense -> item.copy(stamp = stamp, editor = deviceId)
                            is Category -> item.copy(stamp = stamp, editor = deviceId)
                            is Budget -> item.copy(stamp = stamp, editor = deviceId)
                            is Recurring -> item.copy(stamp = stamp, editor = deviceId)
                        },
                    )
                    stamp++
                }
            }
            if (items.any { it is Recurring }) addDue()
        }
        onAnyChange()
        onLocalChange()
    }

    suspend fun exportCsv(currency: String): String = withContext(Dispatchers.IO) {
        val names = db.categories().all().associate { it.id to it.name }
        Csv.build(db.expenses().allLive(), names, currency)
    }

    override fun snapshot(): List<Syncable> = db.runInTransaction<List<Syncable>> {
        db.categories().all() + db.expenses().all() + db.budgets().all() + db.recurring().all()
    }

    override fun merge(incoming: List<Syncable>): Int {
        val applied = db.runInTransaction<Int> {
            incoming.count { item ->
                val current = when (item) {
                    is Expense -> db.expenses().find(item.id)
                    is Category -> db.categories().find(item.id)
                    is Budget -> db.budgets().find(item.id)
                    is Recurring -> db.recurring().find(item.id)
                }
                val wins = current == null || item.version > current.version
                if (wins) put(item)
                wins
            }
        }
        if (applied > 0) onAnyChange()
        if (incoming.any { it is Recurring }) addDue()
        return applied
    }

    private fun put(item: Syncable) = when (item) {
        is Expense -> db.expenses().put(item)
        is Category -> db.categories().put(item)
        is Budget -> db.budgets().put(item)
        is Recurring -> db.recurring().put(item)
    }

    fun hasExpenses(): Boolean = db.expenses().allLive().isNotEmpty()
}

object Csv {
    fun build(
        expenses: List<Expense>,
        categoryNames: Map<String, String>,
        currency: String,
        device: Locale = Locale.getDefault(),
    ): String {
        val point = Money.decimalSeparator(currency, device)
        // Excel separa columnas con coma, salvo donde la coma ya es el signo decimal.
        val separator = if (point == ',') ";" else ","
        return buildString {
            append('\uFEFF') // Para que Excel reconozca UTF-8.
            append(listOf("Fecha", "Importe", "Moneda", "Categoría", "Nota").joinToString(separator)).append("\r\n")
            expenses.forEach { e ->
                val amount = "${e.amount / 100}$point${(e.amount % 100).toString().padStart(2, '0')}"
                val cells = listOf(
                    LocalDate.ofEpochDay(e.day).toString(),
                    amount,
                    currency,
                    cell(categoryNames[e.categoryId].orEmpty()),
                    cell(e.note),
                )
                append(cells.joinToString(separator)).append("\r\n")
            }
        }
    }

    private fun cell(text: String): String {
        // Una hoja de cálculo ejecutaría como fórmula un texto que empiece así.
        val safe = if (text.firstOrNull() in setOf('=', '+', '-', '@')) "'$text" else text
        return if (safe.any { it in "\",;\r\n" }) "\"${safe.replace("\"", "\"\"")}\"" else safe
    }
}
