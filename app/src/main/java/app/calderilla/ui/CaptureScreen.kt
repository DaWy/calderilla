package app.calderilla.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.calderilla.R
import app.calderilla.data.AmountEntry
import app.calderilla.data.Category
import app.calderilla.data.Money
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Anotar un gasto: se teclea el importe y se toca la categoría. Ese toque ya guarda; no hay
 * botón de guardar. Fecha y nota son opcionales y nunca se interponen.
 */
@Composable
fun CaptureScreen(
    categories: List<Category>,
    currency: String,
    today: LocalDate,
    onSave: (amount: Long, category: Category, note: String, day: LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    // Se guarda como distancia a hoy para que "Hoy" siga siendo hoy tras la medianoche.
    var daysAgo by rememberSaveable { mutableLongStateOf(0L) }
    var hint by remember { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var writing by rememberSaveable { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val shake = remember { Animatable(0f) }
    val entry = AmountEntry(typed)
    val day = today.minusDays(daysAgo)

    fun edit(next: AmountEntry) {
        typed = next.text
        hint = false
    }

    fun save(category: Category) {
        if (entry.hundredths == 0L) {
            hint = true
            haptics.performHapticFeedback(HapticFeedbackType.Reject)
            scope.launch {
                listOf(-14f, 12f, -8f, 5f, 0f).forEach { shake.animateTo(it) }
            }
            return
        }
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        onSave(entry.hundredths, category, note, day)
        typed = ""
        note = ""
        daysAgo = 0
    }

    BoxWithConstraints(modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        val compact = maxHeight < 560.dp
        Column {
            header()
            Box(
                Modifier.weight(if (compact) 0.55f else 0.8f).fillMaxWidth().offset { IntOffset(shake.value.roundToInt(), 0) },
                contentAlignment = Alignment.Center,
            ) {
                // El aviso ocupa el sitio del importe: así se ve también en pantallas bajas.
                if (hint) {
                    Text(
                        "Primero escribe el importe",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.titleLarge,
                    )
                } else {
                    AmountText(entry, currency)
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                AssistChip(
                    onClick = { picking = true },
                    label = { Text(dayLabel(day, today)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_calendar), contentDescription = "Fecha") },
                )
                AssistChip(
                    onClick = { writing = true },
                    label = { Text(note.ifEmpty { "Nota" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_edit), contentDescription = null) },
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier.heightIn(max = 196.dp).padding(vertical = 4.dp),
            ) {
                items(categories, key = { it.id }) { category ->
                    CategoryButton(category, compact, onClick = { save(category) })
                }
            }
            Keypad(
                currency = currency,
                entry = entry,
                onEdit = ::edit,
                modifier = Modifier.weight(2f).padding(bottom = 8.dp),
            )
        }
    }

    if (picking) DayPicker(day, onPick = { daysAgo = today.toEpochDay() - it.toEpochDay() }, onDismiss = { picking = false })
    if (writing) NoteDialog(note, onDone = { note = it }, onDismiss = { writing = false })
}

@Composable
private fun AmountText(entry: AmountEntry, currency: String) {
    Text(
        Money.formatTyped(entry, currency),
        color = if (entry.text.isEmpty()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = 68.sp),
        style = MaterialTheme.typography.displayLarge.copy(
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum",
            textAlign = TextAlign.Center,
        ),
    )
}

@Composable
private fun CategoryButton(category: Category, compact: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClickLabel = "Guardar en ${category.name}", role = Role.Button, onClick = onClick)
            .padding(vertical = if (compact) 3.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
    ) {
        Coin(category, if (compact) 44.dp else 56.dp)
        Text(
            category.name,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Keypad(currency: String, entry: AmountEntry, onEdit: (AmountEntry) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("123", "456", "789").forEach { row ->
            KeyRow {
                row.forEach { digit -> Key(digit.toString(), Modifier.weight(1f)) { onEdit(entry.digit(digit)) } }
            }
        }
        KeyRow {
            if (Money.usesDecimals(currency)) {
                Key(Money.decimalSeparator(currency).toString(), Modifier.weight(1f), description = "Decimales") { onEdit(entry.comma()) }
            } else {
                Key("000", Modifier.weight(1f)) { onEdit(entry.thousand()) }
            }
            Key("0", Modifier.weight(1f)) { onEdit(entry.digit('0')) }
            Key("⌫", Modifier.weight(1f), description = "Borrar", onLongClick = { onEdit(AmountEntry()) }) {
                onEdit(entry.backspace())
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.KeyRow(
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) = Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)

@Composable
private fun Key(
    label: String,
    modifier: Modifier,
    description: String = label,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        Box(
            Modifier
                .combinedClickable(role = Role.Button, onLongClick = onLongClick) {
                    haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    onClick()
                }
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = MaterialTheme.typography.headlineSmall)
        }
    }
}

@Composable
private fun NoteDialog(note: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(note) }
    val focus = remember { FocusRequester() }
    fun done() {
        onDone(text.trim())
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nota") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(MAX_NOTE) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { done() }),
                modifier = Modifier.focusRequester(focus),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(onClick = ::done) { Text("Listo") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

const val MAX_NOTE = 200
