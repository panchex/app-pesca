package cl.apppesca.app.ui.screens

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import cl.apppesca.app.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Lista desplegable de solo lectura (Material 3). La primera opción siempre es "Ninguno" si [allowNone]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Picker(
    label: String,
    options: List<Pair<String, String>>,
    selected: String?,
    modifier: Modifier = Modifier,
    allowNone: Boolean = true,
    onPick: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        OutlinedTextField(
            value = options.firstOrNull { it.first == selected }?.second ?: stringResource(R.string.ninguno),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (allowNone) DropdownMenuItem(text = { Text(stringResource(R.string.ninguno)) }, onClick = { onPick(null); open = false })
            options.forEach { (id, name) -> DropdownMenuItem(text = { Text(name) }, onClick = { onPick(id); open = false }) }
        }
    }
}

/** Texto libre con sugerencias desplegables (por ejemplo, tipo y subtipo de señuelo). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComboInput(value: String, onChange: (String) -> Unit, label: String, options: List<String>, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val shown = options.filter { value.isBlank() || it.contains(value.trim(), ignoreCase = true) }.ifEmpty { if (value.isBlank()) options else emptyList() }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = { onChange(it); open = true },
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { if (options.isNotEmpty()) ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryEditable),
        )
        ExposedDropdownMenu(expanded = open && shown.isNotEmpty(), onDismissRequest = { open = false }) {
            shown.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { onChange(o); open = false }) }
        }
    }
}

/** Campo de texto de una línea con teclado numérico opcional. */
@Composable
fun TextInput(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    keyboard: KeyboardType = KeyboardType.Text,
    supporting: String? = null,
    isError: Boolean = false,
    minLines: Int = 1,
) {
    OutlinedTextField(
        value, onChange,
        label = { Text(label) },
        modifier = modifier,
        singleLine = minLines == 1,
        minLines = minLines,
        isError = isError,
        supportingText = supporting?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = if (minLines == 1) ImeAction.Next else ImeAction.Default),
    )
}

/** Campo que abre un diálogo al tocarlo (fecha u hora), sin teclado. */
@Composable
private fun ClickField(value: String, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    LaunchedEffect(source) {
        source.interactions.collect { if (it is PressInteraction.Release) onClick() }
    }
    OutlinedTextField(
        value, {}, readOnly = true, singleLine = true, label = { Text(label) },
        trailingIcon = { Icon(icon, contentDescription = null) },
        interactionSource = source, modifier = modifier,
    )
}

/** Fecha con selector de calendario. [date] en formato AAAA-MM-DD. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(date: LocalDate?, label: String, modifier: Modifier = Modifier.fillMaxWidth(), onPick: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val fmt = remember { DateTimeFormatter.ofPattern("EEE d 'de' MMMM yyyy", Locale.forLanguageTag("es-CL")) }
    ClickField(date?.format(fmt) ?: "", label, Icons.Filled.CalendarMonth, modifier) { open = true }
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    open = false
                }) { Text(stringResource(R.string.aceptar)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancelar)) } },
        ) { DatePicker(state) }
    }
}

/** Hora con reloj de Material 3 (24 h). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeField(time: LocalTime, label: String, modifier: Modifier = Modifier.fillMaxWidth(), onPick: (LocalTime) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ClickField(String.format(Locale.ROOT, "%02d:%02d", time.hour, time.minute), label, Icons.Filled.Schedule, modifier) { open = true }
    if (open) {
        val state = rememberTimePickerState(initialHour = time.hour, initialMinute = time.minute, is24Hour = true)
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)); open = false }) { Text(stringResource(R.string.aceptar)) } },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancelar)) } },
            text = { TimePicker(state) },
        )
    }
}
