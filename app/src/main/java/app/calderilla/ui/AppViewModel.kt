package app.calderilla.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.calderilla.CalderillaApp
import app.calderilla.data.Backup
import app.calderilla.data.Budget
import app.calderilla.data.Category
import app.calderilla.data.Expense
import app.calderilla.data.Peer
import app.calderilla.data.Recurring
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as CalderillaApp
    private val repo = app.repository
    val sync = app.sync
    val deviceId = app.prefs.deviceId
    val deviceName = app.prefs.deviceName
    val personName = app.prefs.personName
    val currency = app.prefs.currency
    val background = app.prefs.background

    private val _today = MutableStateFlow(LocalDate.now())
    val today = _today.asStateFlow()
    private val _month = MutableStateFlow(YearMonth.now())
    val month = _month.asStateFlow()

    val categories: StateFlow<List<Category>> = repo.categories.state(emptyList())
    val peers: StateFlow<List<Peer>> = app.database.peers().observeAll().state(emptyList())
    val todayTotal: StateFlow<Long> = _today.flatMapLatest(repo::totalOn).state(0)
    val monthExpenses: StateFlow<List<Expense>> =
        _month.flatMapLatest { repo.expensesBetween(it.atDay(1), it.atEndOfMonth()) }.state(emptyList())

    val previousMonthExpenses: StateFlow<List<Expense>> = _month.flatMapLatest {
        val previous = it.minusMonths(1)
        repo.expensesBetween(previous.atDay(1), previous.atEndOfMonth())
    }.state(emptyList())

    val budgets: StateFlow<List<Budget>> = repo.budgets.state(emptyList())
    val recurring: StateFlow<List<Recurring>> = repo.recurring.state(emptyList())
    val allExpenses: StateFlow<List<Expense>> = repo.allExpenses.state(emptyList())

    /** Gastado en cada categoría en el mes de hoy, sea cual sea el mes que se esté mirando. */
    val spentThisMonth: StateFlow<Map<String, Long>> = _today.map { YearMonth.from(it) }.distinctUntilChanged()
        .flatMapLatest { repo.expensesBetween(it.atDay(1), it.atEndOfMonth()) }
        .map { list -> list.groupBy { it.categoryId }.mapValues { (_, own) -> own.sumOf { it.amount } } }
        .state(emptyMap())

    fun expense(id: String?): Flow<Expense?> = if (id == null) flowOf(null) else repo.expense(id)

    /** Los doce meses que acaban en [until]. */
    fun yearUntil(until: YearMonth): Flow<List<Expense>> =
        repo.expensesBetween(until.minusMonths(11).atDay(1), until.atEndOfMonth())

    /** Autor de un gasto recuperado de una copia. */
    fun restoredAuthor(id: String): String? = app.prefs.author(id)

    private val _lastAdded = MutableStateFlow<Expense?>(null)
    val lastAdded = _lastAdded.asStateFlow()

    /** El día puede haber cambiado con la app en segundo plano. */
    fun refreshToday() {
        _today.value = LocalDate.now()
    }

    private val _filter = MutableStateFlow<String?>(null)

    /** Categoría que se mira en Gastos, o null para todas. */
    val filter = _filter.asStateFlow()

    fun setFilter(categoryId: String?) {
        _filter.value = categoryId
    }

    fun showMonth(month: YearMonth) {
        _month.value = month
        _filter.value = null
    }

    private val _openExpenses = MutableStateFlow(false)

    /** Verdadero si se ha pedido ver Gastos desde el widget y aún no se ha atendido. */
    val openExpenses = _openExpenses.asStateFlow()

    fun requestExpenses(categoryId: String?) {
        showMonth(YearMonth.now())
        _filter.value = categoryId
        _openExpenses.value = true
    }

    fun expensesOpened() {
        _openExpenses.value = false
    }

    fun add(amount: Long, categoryId: String, note: String, day: LocalDate) {
        val expense = repo.newExpense(amount, categoryId, note, day)
        _lastAdded.value = expense
        app.scope.launch { repo.save(expense) }
    }

    fun undoLast() {
        _lastAdded.value?.let(::delete)
    }

    fun save(expense: Expense) {
        if (_lastAdded.value?.id == expense.id) _lastAdded.value = expense
        app.scope.launch { repo.save(expense) }
    }

    fun delete(expense: Expense) {
        if (_lastAdded.value?.id == expense.id) _lastAdded.value = null
        app.scope.launch { repo.save(expense.copy(deleted = true)) }
    }

    fun saveCategory(category: Category) {
        app.scope.launch { repo.save(category) }
    }

    /** Con [amount] nulo, la categoría deja de tener presupuesto. */
    fun setBudget(categoryId: String, amount: Long?) {
        val current = budgets.value.find { it.id == categoryId }
        if (current?.amount == amount) return
        val next = if (amount != null) Budget(categoryId, amount) else current?.copy(deleted = true)
        if (next != null) app.scope.launch { repo.save(next) }
    }

    fun newRecurring(): Recurring = repo.newRecurring(_today.value)

    fun saveRecurring(recurring: Recurring) {
        app.scope.launch { repo.save(recurring) }
    }

    fun newCategory(): Category {
        val position = (categories.value.maxOfOrNull { it.position } ?: -1) + 1
        return Category(UUID.randomUUID().toString(), "", "", color = position, position = position)
    }

    /** Intercambia [category] con la visible anterior. */
    fun moveUp(category: Category) {
        val visible = categories.value.filterNot { it.deleted }
        val index = visible.indexOfFirst { it.id == category.id }
        if (index < 1) return
        val order = visible.toMutableList().apply { add(index - 1, removeAt(index)) }
        val moved = order.mapIndexed { position, c -> c.copy(position = position) }.filterIndexed { i, c -> c != visible.find { it.id == order[i].id } }
        app.scope.launch { repo.saveAll(moved) }
    }

    fun setBackground(on: Boolean) = app.prefs.setBackground(on)

    /** Verdadero una sola vez: la primera que hace falta la notificación fija. */
    fun shouldAskNotifications(): Boolean = !app.prefs.askedNotifications.also { app.prefs.askedNotifications = true }

    fun setPersonName(name: String) {
        if (name == personName.value) return
        app.prefs.setPersonName(name)
        sync.resendAll()
    }

    val hideAmounts = app.prefs.hideAmounts

    fun setHideAmounts(on: Boolean) = app.prefs.setHideAmounts(on)

    fun setCurrency(code: String) = app.prefs.setCurrency(code)

    suspend fun export(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val csv = repo.exportCsv(currency.value)
            checkNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { it.write(csv.toByteArray()) }
        }.isSuccess
    }

    suspend fun backUp(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val prefs = app.prefs
            val names = prefs.knownAuthors() + app.database.peers().all().associate { it.id to it.name } +
                (prefs.deviceId to prefs.publicName)
            val backup = Backup(prefs.currency.value, prefs.personName.value, names, repo.snapshot())
            checkNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { it.write(backup.encode().toByteArray()) }
        }.isSuccess
    }

    /** Une la copia con lo que haya: nunca pisa algo más reciente. Devuelve el mensaje para el usuario. */
    suspend fun restore(uri: Uri): String = withContext(Dispatchers.IO) {
        try {
            val text = app.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) }
                ?: return@withContext "No se pudo leer el archivo."
            val backup = Backup.decode(text)
            val prefs = app.prefs
            if (backup.currency != prefs.currency.value) {
                if (repo.hasExpenses()) {
                    return@withContext "La copia está en ${backup.currency} y este móvil usa ${prefs.currency.value}. " +
                        "Elige la misma moneda en Ajustes y vuelve a intentarlo."
                }
                prefs.setCurrency(backup.currency)
            }
            prefs.rememberAuthors(backup.authors)
            if (prefs.personName.value.isEmpty()) prefs.setPersonName(backup.personName)
            val changed = repo.merge(backup.rows)
            sync.resendAll()
            if (changed > 0) "Copia restaurada." else "Todo lo de esa copia ya estaba en este móvil."
        } catch (e: IOException) {
            e.message ?: "No se pudo leer el archivo."
        } catch (_: SecurityException) {
            "No se pudo leer el archivo."
        }
    }

    private fun <T> Flow<T>.state(initial: T) = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)
}
