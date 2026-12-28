package app.calderilla.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.calderilla.data.Category
import app.calderilla.data.Expense
import app.calderilla.data.History
import app.calderilla.data.Money
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** Últimos meses de una categoría. Tocar una columna muestra su importe. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistorySheet(
    categoryId: String,
    category: Category?,
    until: YearMonth,
    expenses: List<Expense>,
    currency: String,
    today: LocalDate,
    onDismiss: () -> Unit,
) {
    var count by rememberSaveable { mutableIntStateOf(6) }
    var selected by remember(count) { mutableStateOf(until) }
    val months = remember(categoryId, until, count, expenses) { History.of(categoryId, until, count, expenses) }
    val highest = months.maxOf { it.amount }.coerceAtLeast(1)
    val color = categoryColor(category?.color ?: 7)
    val average = History.average(months, today)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "${category?.emoji ?: "❔"} ${category?.name ?: "Sin categoría"}",
                style = MaterialTheme.typography.titleLarge,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(6, 12).forEach { value ->
                    FilterChip(selected = value == count, onClick = { count = value }, label = { Text("$value meses") })
                }
            }
            Column {
                Text(monthTitle(selected), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    Money.format(months.find { it.month == selected }?.amount ?: 0, currency),
                    style = MaterialTheme.typography.headlineMedium.tabular,
                )
            }
            Column {
                Row(Modifier.fillMaxWidth().height(200.dp)) {
                    months.forEach { (month, amount) ->
                        Column(
                            Modifier.weight(1f).fillMaxHeight()
                                .selectable(selected = month == selected) { selected = month }
                                .semantics { contentDescription = "${monthTitle(month)}: ${Money.format(amount, currency)}" },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                                if (amount > 0) {
                                    Box(
                                        Modifier.fillMaxWidth(0.6f)
                                            .fillMaxHeight((amount.toFloat() / highest).coerceIn(0.01f, 1f))
                                            .background(
                                                color.copy(alpha = if (month == selected) 1f else 0.45f),
                                                RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp),
                                            ),
                                    )
                                }
                            }
                            HorizontalDivider()
                            Text(
                                month.format(DateTimeFormatter.ofPattern(if (count > 6) "LLLLL" else "LLL", spanish)).capitalized(),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                modifier = Modifier.padding(top = 4.dp).clearAndSetSemantics {},
                            )
                        }
                    }
                }
            }
            if (average != null) {
                Text(
                    "Media de los meses terminados: ${Money.format(average, currency)}",
                    style = MaterialTheme.typography.bodyMedium.tabular,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun monthTitle(month: YearMonth) = month.format(DateTimeFormatter.ofPattern("LLLL yyyy", spanish)).capitalized()
