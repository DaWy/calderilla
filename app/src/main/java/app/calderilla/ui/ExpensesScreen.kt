package app.calderilla.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.calderilla.R
import app.calderilla.data.AmountEntry
import app.calderilla.data.Category
import app.calderilla.data.Expense
import app.calderilla.data.Money
import app.calderilla.data.isRecurring
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

val TextStyle.tabular get() = copy(fontFeatureSettings = "tnum")

@Composable
fun ExpensesScreen(
    month: YearMonth,
    expenses: List<Expense>,
    categories: List<Category>,
    /** Límite mensual por categoría. */
    budgets: Map<String, Long>,
    currency: String,
    today: LocalDate,
    /** Quién anotó el gasto, si hay que distinguirlo. */
    authorOf: (Expense) -> String?,
    /** Categoría que se está mirando, o null para todas. */
    filter: String?,
    onFilter: (String?) -> Unit,
    onMonth: (YearMonth) -> Unit,
    onOpen: (Expense) -> Unit,
    onArchive: (Expense) -> Unit,
    onDelete: (Expense) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val byId = remember(categories) { categories.associateBy { it.id } }
    // Una categoría con presupuesto se ve aunque aún no se haya gastado nada en ella.
    val totals = remember(expenses, budgets, byId) {
        val spent = expenses.groupBy { it.categoryId }.mapValues { (_, list) -> list.sumOf { it.amount } }
        val untouched = budgets.keys.filter { it !in spent && byId[it]?.deleted == false }.associateWith { 0L }
        (spent + untouched).entries.sortedByDescending { it.value }
    }
    var showArchived by rememberSaveable(month) { mutableStateOf(false) }
    var openRow by remember(month) { mutableStateOf<String?>(null) }
    val matching = remember(expenses, filter) { expenses.filter { filter == null || it.categoryId == filter } }
    val archived = matching.count { it.archived }
    // Los días sin nada visible no se muestran, pero el total de cada día incluye lo archivado.
    val days = remember(matching, showArchived) {
        matching.groupBy { it.day }.mapNotNull { (day, list) ->
            val visible = list.filter { showArchived || !it.archived }
            if (visible.isEmpty()) null else Triple(day, visible, list.sumOf { it.amount })
        }
    }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        item("mes") {
            MonthHeader(month, Money.format(expenses.sumOf { it.amount }, currency), today, onMonth) {
                IconButton(onClick = onSearch) {
                    Icon(painterResource(R.drawable.ic_search), contentDescription = "Buscar en todos los meses")
                }
            }
        }
        if (expenses.isEmpty()) {
            item("vacio") {
                Text(
                    "Nada anotado este mes. Ve a Anotar, escribe un importe y toca una categoría.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
        }
        items(totals, key = { "total-${it.key}" }) { (id, total) ->
            CategoryTotal(
                category = byId[id],
                total = Money.format(total, currency),
                budget = budgets[id]?.let { budgetLabel(total, it, currency) },
                exceeded = budgets[id]?.let { total > it } == true,
                share = total.toFloat() / totals.first().value.coerceAtLeast(1),
                selected = filter == id,
                dimmed = filter != null && filter != id,
                onClick = { onFilter(if (filter == id) null else id) },
            )
        }
        days.forEach { (day, list, total) ->
            item("dia-$day") {
                Row(
                    Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(dayLabel(LocalDate.ofEpochDay(day), today), style = MaterialTheme.typography.titleMedium)
                    Text(
                        Money.format(total, currency),
                        style = MaterialTheme.typography.titleMedium.tabular,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(list, key = { it.id }) { expense ->
                SwipeableExpense(
                    expense, byId[expense.categoryId], currency, authorOf(expense),
                    openRow = openRow, onOpenRow = { openRow = it },
                    onOpen = onOpen, onArchive = onArchive, onDelete = onDelete,
                )
            }
        }
        if (archived > 0) {
            item("archivados") {
                TextButton(onClick = { showArchived = !showArchived }, Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    Text(if (showArchived) "Ocultar archivados" else "Ver archivados ($archived)")
                }
            }
        }
    }
}

/** Un gasto con sus acciones al deslizar. [openRow] es la fila abierta de la lista: solo puede haber una. */
@Composable
fun SwipeableExpense(
    expense: Expense,
    category: Category?,
    currency: String,
    author: String?,
    openRow: String?,
    onOpenRow: (String?) -> Unit,
    onOpen: (Expense) -> Unit,
    onArchive: (Expense) -> Unit,
    onDelete: (Expense) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val actions = listOf(
        SwipeAction("Editar", R.drawable.ic_edit, colors.secondaryContainer, colors.onSecondaryContainer) { onOpen(expense) },
        SwipeAction(
            if (expense.archived) "Recuperar" else "Archivar", R.drawable.ic_archive,
            colors.tertiaryContainer, colors.onTertiaryContainer,
        ) { onArchive(expense) },
        SwipeAction("Eliminar", R.drawable.ic_delete, colors.errorContainer, colors.onErrorContainer) { onDelete(expense) },
    )
    SwipeRow(
        actions = actions,
        open = openRow == expense.id,
        onOpenChange = { open -> if (open) onOpenRow(expense.id) else if (openRow == expense.id) onOpenRow(null) },
    ) { accessible ->
        ExpenseRow(
            expense, category, currency, author,
            onClick = { if (openRow != null) onOpenRow(null) else onOpen(expense) },
            modifier = accessible,
        )
    }
}

fun budgetLabel(spent: Long, budget: Long, currency: String): String =
    if (spent > budget) "${Money.format(spent - budget, currency)} por encima de ${Money.format(budget, currency)}"
    else "Quedan ${Money.format(budget - spent, currency)} de ${Money.format(budget, currency)}"

@Composable
fun MonthHeader(
    month: YearMonth,
    total: String,
    today: LocalDate,
    onMonth: (YearMonth) -> Unit,
    action: @Composable () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onMonth(month.minusMonths(1)) }) {
                Icon(painterResource(R.drawable.ic_previous), contentDescription = "Mes anterior")
            }
            Text(
                month.format(DateTimeFormatter.ofPattern("LLLL yyyy", spanish)).capitalized(),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { onMonth(month.plusMonths(1)) }, enabled = month < YearMonth.from(today)) {
                Icon(painterResource(R.drawable.ic_next), contentDescription = "Mes siguiente")
            }
        }
        Box(Modifier.fillMaxWidth()) {
            Text(
                total,
                style = MaterialTheme.typography.displaySmall.tabular,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 48.dp),
            )
            Box(Modifier.align(Alignment.CenterEnd)) { action() }
        }
    }
}

@Composable
private fun CategoryTotal(
    category: Category?,
    total: String,
    budget: String?,
    exceeded: Boolean,
    share: Float,
    selected: Boolean,
    dimmed: Boolean,
    onClick: () -> Unit,
) {
    val color = categoryColor(category?.color ?: 7)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            .clickable(onClickLabel = if (selected) "Ver todas" else "Ver solo esta categoría", onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(category?.emoji ?: "❔")
            Text(category?.name ?: "Sin categoría", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(total, style = MaterialTheme.typography.bodyLarge.tabular)
        }
        Box(
            Modifier
                .fillMaxWidth(share.coerceIn(0.01f, 1f))
                .height(6.dp)
                .background(color.copy(alpha = if (dimmed) 0.35f else 1f), CircleShape),
        )
        if (budget != null) {
            Text(
                budget,
                style = MaterialTheme.typography.bodySmall.tabular,
                color = if (exceeded) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ExpenseRow(
    expense: Expense,
    category: Category?,
    currency: String,
    author: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Editar", onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Coin(category, 40.dp)
        Column(Modifier.weight(1f)) {
            Text(
                expense.note.ifEmpty { category?.name ?: "Sin categoría" },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val details = listOfNotNull(
                category?.name.takeIf { expense.note.isNotEmpty() },
                author?.let { "por $it" },
                "fijo".takeIf { expense.isRecurring },
                "archivado".takeIf { expense.archived },
            )
            if (details.isNotEmpty()) {
                Text(
                    details.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(Money.format(expense.amount, currency), style = MaterialTheme.typography.bodyLarge.tabular)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditExpenseSheet(
    expense: Expense,
    categories: List<Category>,
    currency: String,
    today: LocalDate,
    onSave: (Expense) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var amount by rememberSaveable(expense.id) { mutableStateOf(AmountEntry.of(expense.amount).localized(currency)) }
    var note by rememberSaveable(expense.id) { mutableStateOf(expense.note) }
    var categoryId by rememberSaveable(expense.id) { mutableStateOf(expense.categoryId) }
    var day by rememberSaveable(expense.id) { mutableLongStateOf(expense.day) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val parsed = AmountEntry.parse(amount)?.hundredths?.takeIf { it > 0 }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpenseFields(
                amount, { amount = it }, invalid = parsed == null,
                categories.filter { !it.deleted || it.id == expense.categoryId }, categoryId, { categoryId = it },
                note, { note = it }, currency,
            )
            OutlinedButton(onClick = { picking = true }) { Text(dayLabel(LocalDate.ofEpochDay(day), today)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onDelete) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
                Button(
                    enabled = parsed != null,
                    onClick = {
                        parsed?.let { onSave(expense.copy(amount = it, note = note.trim(), categoryId = categoryId, day = day)) }
                    },
                ) { Text("Guardar") }
            }
        }
    }
    if (picking) DayPicker(LocalDate.ofEpochDay(day), onPick = { day = it.toEpochDay() }, onDismiss = { picking = false })
}

/** Importe, categoría y nota: lo común a un gasto y a un gasto fijo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpenseFields(
    amount: String,
    onAmount: (String) -> Unit,
    invalid: Boolean,
    categories: List<Category>,
    categoryId: String,
    onCategory: (String) -> Unit,
    note: String,
    onNote: (String) -> Unit,
    currency: String,
) {
    OutlinedTextField(
        value = amount,
        onValueChange = onAmount,
        label = { Text("Importe") },
        isError = invalid,
        supportingText = if (invalid) ({ Text(amountHint(currency)) }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        categories.forEach { category ->
            FilterChip(
                selected = category.id == categoryId,
                onClick = { onCategory(category.id) },
                label = { Text("${category.emoji} ${category.name}") },
            )
        }
    }
    OutlinedTextField(
        value = note,
        onValueChange = { onNote(it.take(MAX_NOTE)) },
        label = { Text("Nota") },
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

fun amountHint(currency: String) = "Escribe un importe, por ejemplo ${AmountEntry("12,50").localized(currency)}"
