package app.calderilla.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.calderilla.data.Category
import app.calderilla.data.CategoryChange
import app.calderilla.data.Comparison
import app.calderilla.data.Expense
import app.calderilla.data.Money
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow

/** Cuánto se lleva cada categoría y cómo cambia respecto al mes anterior. */
@Composable
fun CompareScreen(
    month: YearMonth,
    expenses: List<Expense>,
    previousExpenses: List<Expense>,
    categories: List<Category>,
    currency: String,
    today: LocalDate,
    onMonth: (YearMonth) -> Unit,
    yearUntil: (YearMonth) -> Flow<List<Expense>>,
    modifier: Modifier = Modifier,
) {
    val byId = remember(categories) { categories.associateBy { it.id } }
    val comparison = remember(month, today, expenses, previousExpenses) {
        Comparison.of(month, today, expenses, previousExpenses)
    }
    var showing by rememberSaveable { mutableStateOf<String?>(null) }
    val currentName = monthName(month)
    val previousName = monthName(month.minusMonths(1))
    val period = previousName + comparison.upToDay?.let { " hasta el día $it" }.orEmpty()
    // Misma escala en todas las barras, para poder comparar también entre categorías.
    val longest = comparison.categories.maxOfOrNull { maxOf(it.current, it.previous) }?.coerceAtLeast(1) ?: 1

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        item("mes") {
            MonthHeader(month, Money.format(comparison.current, currency), today, onMonth)
            val difference = comparison.current - comparison.previous
            Text(
                when {
                    comparison.categories.isEmpty() -> "Nada que comparar: no hay gastos en $currentName ni en $period."
                    comparison.previous == 0L -> "No hay gastos en $period."
                    difference == 0L -> "Lo mismo que en $period"
                    else -> "${Money.format(abs(difference), currency)} ${if (difference > 0) "más" else "menos"} que en $period"
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            )
        }
        items(comparison.categories, key = { it.categoryId }) { change ->
            CategoryComparison(
                change, byId[change.categoryId], currency,
                percent = if (comparison.current == 0L) 0 else (change.current * 100.0 / comparison.current).roundToInt(),
                longest = longest,
                currentName = currentName,
                previousName = previousName,
                onClick = { showing = change.categoryId },
            )
        }
    }

    showing?.let { id ->
        val year by remember(month) { yearUntil(month) }.collectAsStateWithLifecycle(emptyList())
        HistorySheet(id, byId[id], month, year, currency, today, onDismiss = { showing = null })
    }
}

@Composable
private fun CategoryComparison(
    change: CategoryChange,
    category: Category?,
    currency: String,
    percent: Int,
    longest: Long,
    currentName: String,
    previousName: String,
    onClick: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = "Ver los últimos meses", onClick = onClick).padding(horizontal = 8.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(category?.emoji ?: "❔")
            Text(
                category?.name ?: "Sin categoría",
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "$percent % del mes",
                style = MaterialTheme.typography.bodyMedium.tabular,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Bar(currentName, change.current, longest, categoryColor(category?.color ?: 7), currency)
        Bar(previousName, change.previous, longest, MaterialTheme.colorScheme.outlineVariant, currency)
        val difference = change.current - change.previous
        if (change.previous > 0 && difference != 0L) {
            Text(
                "${Money.format(abs(difference), currency)} ${if (difference > 0) "más" else "menos"}",
                style = MaterialTheme.typography.bodySmall.tabular,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Bar(label: String, amount: Long, longest: Long, color: Color, currency: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row {
            Text(label.capitalized(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            Text(Money.format(amount, currency), style = MaterialTheme.typography.bodyMedium.tabular)
        }
        Box(Modifier.fillMaxWidth().height(8.dp)) {
            if (amount > 0) {
                Box(
                    Modifier
                        .fillMaxWidth((amount.toFloat() / longest).coerceIn(0.01f, 1f))
                        .height(8.dp)
                        .background(color, RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)),
                )
            }
        }
    }
}

private fun monthName(month: YearMonth) = month.format(DateTimeFormatter.ofPattern("LLLL", spanish))
