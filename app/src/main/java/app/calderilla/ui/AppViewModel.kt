package app.calderilla.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.calderilla.CalderillaApp
import app.calderilla.data.Category
import app.calderilla.data.Expense
import app.calderilla.data.Peer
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
import kotlinx.coroutines.flow.flatMapLatest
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

    private val _lastAdded = MutableStateFlow<Expense?>(null)
    val lastAdded = _lastAdded.asStateFlow()

    /** El día puede haber cambiado con la app en segundo plano. */
    fun refreshToday() {
        _today.value = LocalDate.now()
    }

    fun showMonth(month: YearMonth) {
        _month.value = month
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
        sync.onNameChange()
    }

    fun setCurrency(code: String) = app.prefs.setCurrency(code)

    suspend fun export(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val csv = repo.exportCsv(currency.value)
            checkNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { it.write(csv.toByteArray()) }
        }.isSuccess
    }

    private fun <T> Flow<T>.state(initial: T) = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)
}
