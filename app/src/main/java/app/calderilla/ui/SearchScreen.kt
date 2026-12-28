package app.calderilla.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.calderilla.R
import app.calderilla.data.Category
import app.calderilla.data.Expense
import app.calderilla.data.ExpenseIndex
import app.calderilla.data.Money
import java.time.LocalDate

/** Busca en todos los meses, también entre lo archivado. */
@Composable
fun SearchScreen(
    expenses: List<Expense>,
    categories: List<Category>,
    currency: String,
    today: LocalDate,
    authorOf: (Expense) -> String?,
    onOpen: (Expense) -> Unit,
    onArchive: (Expense) -> Unit,
    onDelete: (Expense) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var openRow by remember { mutableStateOf<String?>(null) }
    val byId = remember(categories) { categories.associateBy { it.id } }
    val index = remember(expenses, byId) { ExpenseIndex(expenses, byId.mapValues { it.value.name }) }
    val found = remember(index, query) { index.find(query) }
    val days = remember(found) { found.groupBy { it.day }.toList() }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(painterResource(R.drawable.ic_previous), contentDescription = "Volver")
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(MAX_NOTE) },
                placeholder = { Text("Nota, categoría o importe") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
        }
        if (query.isNotBlank()) {
            Text(
                when (found.size) {
                    0 -> "Ningún gasto coincide"
                    1 -> "1 gasto"
                    else -> "${found.size} gastos, ${Money.format(found.sumOf { it.amount }, currency)} en total"
                },
                style = MaterialTheme.typography.bodyLarge.tabular,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.Top,
        ) {
            days.forEach { (day, list) ->
                item("dia-$day") {
                    Text(
                        dayLabel(LocalDate.ofEpochDay(day), today),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                    )
                }
                items(list, key = { it.id }) { expense ->
                    SwipeableExpense(
                        expense, byId[expense.categoryId], currency, authorOf(expense),
                        openRow = openRow, onOpenRow = { openRow = it },
                        onOpen = onOpen, onArchive = onArchive, onDelete = onDelete,
                    )
                }
            }
        }
    }
}
