package app.calderilla

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.calderilla.data.Expense
import app.calderilla.data.Money
import app.calderilla.quick.categoryId
import app.calderilla.quick.categoryUri
import app.calderilla.ui.AppViewModel
import app.calderilla.ui.CalderillaTheme
import app.calderilla.ui.CaptureScreen
import app.calderilla.ui.CompareScreen
import app.calderilla.ui.EditExpenseSheet
import app.calderilla.ui.ExpensesScreen
import app.calderilla.ui.SearchScreen
import app.calderilla.ui.SettingsScreen
import app.calderilla.ui.budgetLabel
import app.calderilla.ui.tabular
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Al recrearse por un giro, el acceso ya se atendió.
        if (savedInstanceState == null) handle(intent)
        enableEdgeToEdge()
        setContent { CalderillaTheme { Main(viewModel) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        val reopened = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (intent.action == SHOW_EXPENSES && !reopened) viewModel.requestExpenses(intent.categoryId())
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshToday()
    }

    companion object {
        private const val SHOW_EXPENSES = "app.calderilla.SHOW_EXPENSES"

        /** Abre los gastos de este mes, todos o los de una categoría. */
        fun showExpenses(context: Context, categoryId: String?): Intent =
            Intent(context, MainActivity::class.java).setAction(SHOW_EXPENSES).setData(categoryId?.let(::categoryUri))
    }
}

private enum class Tab(val label: String, val icon: Int) {
    Capture("Anotar", R.drawable.ic_add),
    Expenses("Gastos", R.drawable.ic_list),
    Compare("Comparar", R.drawable.ic_compare),
    Settings("Ajustes", R.drawable.ic_settings),
}

@Composable
private fun Main(viewModel: AppViewModel) {
    var tab by rememberSaveable { mutableStateOf(Tab.Capture) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    val today by viewModel.today.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val currency by viewModel.currency.collectAsStateWithLifecycle()
    val month by viewModel.month.collectAsStateWithLifecycle()
    val expenses by viewModel.monthExpenses.collectAsStateWithLifecycle()
    val peers by viewModel.peers.collectAsStateWithLifecycle()
    val last by viewModel.lastAdded.collectAsStateWithLifecycle()
    val todayTotal by viewModel.todayTotal.collectAsStateWithLifecycle()

    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val openExpenses by viewModel.openExpenses.collectAsStateWithLifecycle()
    LaunchedEffect(openExpenses) {
        if (openExpenses) {
            tab = Tab.Expenses
            searching = false
            editingId = null
            viewModel.expensesOpened()
        }
    }
    val budgetList by viewModel.budgets.collectAsStateWithLifecycle()
    val budgets = remember(budgetList) { budgetList.associate { it.id to it.amount } }
    val spent by viewModel.spentThisMonth.collectAsStateWithLifecycle()
    val personName by viewModel.personName.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    /** Avisa de lo hecho con [original] y permite dejarlo como estaba. */
    fun offerUndo(text: String, original: Expense) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(text, actionLabel = "Deshacer", duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) viewModel.save(original)
        }
    }

    fun delete(expense: Expense) {
        viewModel.delete(expense)
        offerUndo("Gasto eliminado", expense)
    }

    fun toggleArchived(expense: Expense) {
        viewModel.save(expense.copy(archived = !expense.archived))
        offerUndo(if (expense.archived) "Gasto recuperado" else "Archivado. Sigue contando en el mes.", expense)
    }

    fun authorOf(e: Expense): String? =
        if (e.createdBy == viewModel.deviceId) personName.takeIf { it.isNotEmpty() && peers.isNotEmpty() }
        else peers.find { it.id == e.createdBy }?.name ?: viewModel.restoredAuthor(e.createdBy)

    val background by viewModel.sync.backgroundWanted.collectAsStateWithLifecycle(initialValue = false)
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    if (background && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val context = LocalContext.current
        LaunchedEffect(Unit) {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            val granted = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
            if (!granted && viewModel.shouldAskNotifications()) notifications.launch(permission)
        }
    }

    BackHandler(enabled = tab != Tab.Capture) { tab = Tab.Capture }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = { Icon(painterResource(item.icon), contentDescription = null) },
                        label = { Text(item.label) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (tab) {
            Tab.Capture -> CaptureScreen(
                categories = categories.filterNot { it.deleted },
                currency = currency,
                today = today,
                onSave = { amount, category, note, day -> viewModel.add(amount, category.id, note, day) },
                modifier = modifier,
            ) {
                TodayHeader(
                    total = Money.format(todayTotal, currency),
                    last = last,
                    lastLabel = last?.let { e ->
                        val name = categories.find { it.id == e.categoryId }?.name.orEmpty()
                        "${Money.format(e.amount, currency)} en $name"
                    },
                    budget = last?.takeIf { YearMonth.from(LocalDate.ofEpochDay(it.day)) == YearMonth.from(today) }?.let { e ->
                        budgets[e.categoryId]?.let { budgetLabel(spent[e.categoryId] ?: 0, it, currency) }
                    },
                    onEdit = { editingId = it.id },
                    onUndo = viewModel::undoLast,
                )
            }
            Tab.Expenses if searching -> {
                val all by viewModel.allExpenses.collectAsStateWithLifecycle()
                BackHandler { searching = false }
                SearchScreen(
                    expenses = all,
                    categories = categories,
                    currency = currency,
                    today = today,
                    authorOf = ::authorOf,
                    onOpen = { editingId = it.id },
                    onArchive = ::toggleArchived,
                    onDelete = ::delete,
                    onClose = { searching = false },
                    modifier = modifier,
                )
            }
            Tab.Expenses -> ExpensesScreen(
                month = month,
                expenses = expenses,
                categories = categories,
                currency = currency,
                today = today,
                budgets = budgets,
                filter = filter,
                onFilter = viewModel::setFilter,
                authorOf = ::authorOf,
                onMonth = viewModel::showMonth,
                onOpen = { editingId = it.id },
                onArchive = ::toggleArchived,
                onDelete = ::delete,
                onSearch = { searching = true },
                modifier = modifier,
            )
            Tab.Compare -> {
                val previous by viewModel.previousMonthExpenses.collectAsStateWithLifecycle()
                CompareScreen(month, expenses, previous, categories, currency, today, viewModel::showMonth, viewModel::yearUntil, modifier)
            }
            Tab.Settings -> SettingsScreen(viewModel, modifier)
        }
    }

    val found by remember(editingId) { viewModel.expense(editingId) }.collectAsStateWithLifecycle(null)
    val editing = found
    if (editing != null && editing.id == editingId) {
        EditExpenseSheet(
            expense = editing,
            categories = categories,
            currency = currency,
            today = today,
            onSave = { viewModel.save(it); editingId = null },
            onDelete = { delete(editing); editingId = null },
            onDismiss = { editingId = null },
        )
    }
}

/** Total de hoy y, tras anotar, la confirmación con opción de deshacer o corregir. */
@Composable
private fun TodayHeader(
    total: String,
    last: Expense?,
    lastLabel: String?,
    /** Lo que queda del presupuesto de esa categoría, si lo tiene. */
    budget: String?,
    onEdit: (Expense) -> Unit,
    onUndo: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Hoy $total", style = MaterialTheme.typography.titleMedium.tabular)
        if (last != null && lastLabel != null) {
            TextButton(onClick = { onEdit(last) }, Modifier.weight(1f)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(lastLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (budget != null) Text(budget, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                }
            }
            TextButton(onClick = onUndo) { Text("Deshacer") }
        }
    }
}
