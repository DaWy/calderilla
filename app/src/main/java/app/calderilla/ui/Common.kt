package app.calderilla.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.calderilla.data.Category
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Una moneda bimetálica: anillo del color de la categoría y núcleo más claro. */
@Composable
fun Coin(category: Category?, size: Dp, modifier: Modifier = Modifier) {
    val color = categoryColor(category?.color ?: 7)
    val core = lerp(MaterialTheme.colorScheme.surface, color, 0.18f)
    val emojiSize = with(LocalDensity.current) { (size * 0.42f).toSp() }
    Box(
        modifier
            .size(size)
            .background(core, CircleShape)
            .border(size * 0.1f, color, CircleShape)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Text(category?.emoji ?: "❔", fontSize = emojiSize)
    }
}

fun dayLabel(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "Hoy"
    today.minusDays(1) -> "Ayer"
    else -> {
        val pattern = if (day.year == today.year) "EEE d MMM" else "EEE d MMM yyyy"
        day.format(DateTimeFormatter.ofPattern(pattern, spanish)).capitalized()
    }
}

val spanish: Locale = Locale.forLanguageTag("es")

fun String.capitalized() = replaceFirstChar { it.titlecase(spanish) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayPicker(day: LocalDate, from: LocalDate? = null, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    fun millis(date: LocalDate) = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val selectable = remember(from) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = from == null || utcTimeMillis >= millis(from)
            override fun isSelectableYear(year: Int) = from == null || year >= from.year
        }
    }
    val state = rememberDatePickerState(millis(day), selectableDates = selectable)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }) { Text("Elegir") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    ) { DatePicker(state) }
}

@Composable
fun TextDialog(
    title: String,
    initial: String,
    maxLength: Int,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    supporting: String? = null,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    fun done() {
        onDone(text.trim())
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(maxLength) },
                singleLine = true,
                supportingText = supporting?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(capitalization, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { done() }),
                modifier = Modifier.focusRequester(focus),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(onClick = ::done) { Text("Listo") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
