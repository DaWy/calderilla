package app.calderilla.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.calderilla.data.AmountEntry
import app.calderilla.data.Category
import app.calderilla.data.Recurring
import java.time.LocalDate

private val intervals = listOf(1, 2, 3, 6, 12)

fun intervalLabel(months: Int): String = when (months) {
    1 -> "Cada mes"
    12 -> "Cada año"
    else -> "Cada $months meses"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecurringSheet(
    recurring: Recurring,
    isNew: Boolean,
    categories: List<Category>,
    currency: String,
    today: LocalDate,
    onSave: (Recurring) -> Unit,
    onDismiss: () -> Unit,
) {
    var amount by rememberSaveable { mutableStateOf(if (isNew) "" else AmountEntry.of(recurring.amount).localized(currency)) }
    var note by rememberSaveable { mutableStateOf(recurring.note) }
    var categoryId by rememberSaveable { mutableStateOf(recurring.categoryId) }
    var start by rememberSaveable { mutableLongStateOf(recurring.start) }
    var months by rememberSaveable { mutableIntStateOf(recurring.everyMonths) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val parsed = AmountEntry.parse(amount)?.hundredths?.takeIf { it > 0 }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (isNew) "Nuevo gasto fijo" else "Editar gasto fijo", style = MaterialTheme.typography.titleLarge)
            ExpenseFields(
                amount, { amount = it }, invalid = parsed == null && amount.isNotEmpty(),
                categories.filter { !it.deleted || it.id == recurring.categoryId }, categoryId, { categoryId = it },
                note, { note = it }, currency,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                intervals.forEach { value ->
                    FilterChip(selected = value == months, onClick = { months = value }, label = { Text(intervalLabel(value)) })
                }
            }
            OutlinedButton(onClick = { picking = true }) {
                Text("Desde: ${dayLabel(LocalDate.ofEpochDay(start), today)}")
            }
            if (!isNew) {
                Text(
                    "Los cambios valen para los próximos. Los ya anotados se editan en Gastos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isNew) Arrangement.End else Arrangement.SpaceBetween) {
                if (!isNew) {
                    TextButton(onClick = { onSave(recurring.copy(deleted = true)) }) {
                        Text("Dejar de anotar", color = MaterialTheme.colorScheme.error)
                    }
                }
                Button(
                    enabled = parsed != null && categoryId.isNotEmpty(),
                    onClick = {
                        parsed?.let {
                            onSave(
                                recurring.copy(
                                    amount = it, note = note.trim(), categoryId = categoryId, start = start, everyMonths = months,
                                ),
                            )
                        }
                    },
                ) { Text("Guardar") }
            }
        }
    }
    if (picking) {
        // Empezar antes llenaría de golpe los meses pasados.
        DayPicker(
            LocalDate.ofEpochDay(start), from = today.withDayOfMonth(1),
            onPick = { start = it.toEpochDay() }, onDismiss = { picking = false },
        )
    }
}
