package app.calderilla

import android.Manifest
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.calderilla.data.Expense
import app.calderilla.data.Money
import app.calderilla.ui.AppViewModel
import app.calderilla.ui.CalderillaTheme
import app.calderilla.ui.CaptureScreen
import app.calderilla.ui.CompareScreen
import app.calderilla.ui.EditExpenseSheet
import app.calderilla.ui.ExpensesScreen
import app.calderilla.ui.SettingsScreen
import app.calderilla.ui.tabular
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { CalderillaTheme { Main(viewModel) } }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshToday()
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
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    val today by viewModel.today.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val currency by viewModel.currency.collectAsStateWithLifecycle()
    val month by viewModel.month.collectAsStateWithLifecycle()
    val expenses by viewModel.monthExpenses.collectAsStateWithLifecycle()
    val peers by viewModel.peers.collectAsStateWithLifecycle()
    val last by viewModel.lastAdded.collectAsStateWithLifecycle()
    val todayTotal by viewModel.todayTotal.collectAsStateWithLifecycle()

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
                    onEdit = { editingId = it.id },
                    onUndo = viewModel::undoLast,
                )
            }
            Tab.Expenses -> ExpensesScreen(
                month = month,
                expenses = expenses,
                categories = categories,
                currency = currency,
                today = today,
                authorOf = { e ->
                    if (e.createdBy == viewModel.deviceId) personName.takeIf { it.isNotEmpty() && peers.isNotEmpty() }
                    else peers.find { it.id == e.createdBy }?.name
                },
                onMonth = viewModel::showMonth,
                onOpen = { editingId = it.id },
                onArchive = ::toggleArchived,
                onDelete = ::delete,
                modifier = modifier,
            )
            Tab.Compare -> {
                val previous by viewModel.previousMonthExpenses.collectAsStateWithLifecycle()
                CompareScreen(month, expenses, previous, categories, currency, today, viewModel::showMonth, modifier)
            }
            Tab.Settings -> SettingsScreen(viewModel, modifier)
        }
    }

    val editing = expenses.find { it.id == editingId } ?: last?.takeIf { it.id == editingId }
    if (editing != null) {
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
private fun TodayHeader(total: String, last: Expense?, lastLabel: String?, onEdit: (Expense) -> Unit, onUndo: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Hoy $total", style = MaterialTheme.typography.titleMedium.tabular)
        if (last != null && lastLabel != null) {
            TextButton(onClick = { onEdit(last) }, Modifier.weight(1f)) {
                Text(lastLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onUndo) { Text("Deshacer") }
        }
    }
}
