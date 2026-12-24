package com.janreins.tonnage.ui.history

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.janreins.tonnage.data.model.Workout
import com.janreins.tonnage.data.repository.ActiveWorkout
import com.janreins.tonnage.domain.Format
import com.janreins.tonnage.domain.WorkoutTimes
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private enum class TimeDialog { DATE, START, LENGTH }

/** A finished workout's date, start time and length, each tappable to correct it. */
@Composable
fun WorkoutTimeRows(workout: ActiveWorkout, onStart: (Long) -> Unit, onLength: (Long) -> Unit) {
    val startedAt = workout.workout.startedAt
    val endedAt = workout.workout.endedAt ?: return
    val length = endedAt - startedAt
    val zone = ZoneId.systemDefault()
    val start = Instant.ofEpochMilli(startedAt).atZone(zone)
    val locale = LocalLocale.current.platformLocale
    var dialog by rememberSaveable { mutableStateOf<TimeDialog?>(null) }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }

    fun moveTo(newStart: Long) {
        problem = WorkoutTimes.startProblem(newStart, length, System.currentTimeMillis())
        if (problem == null && newStart != startedAt) onStart(newStart)
        dialog = null
    }

    Column {
        ListItem(
            modifier = Modifier.clickable { dialog = TimeDialog.DATE },
            headlineContent = { Text("Date") },
            trailingContent = { RowValue(start.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy", locale))) },
        )
        ListItem(
            modifier = Modifier.clickable { dialog = TimeDialog.START },
            headlineContent = { Text("Started at") },
            trailingContent = { RowValue(start.format(DateTimeFormatter.ofPattern("HH:mm", locale))) },
        )
        ListItem(
            modifier = Modifier.clickable { dialog = TimeDialog.LENGTH },
            headlineContent = { Text("Length") },
            trailingContent = { RowValue(Format.duration(length)) },
        )
        WorkoutTimes.suggestedLength(startedAt, endedAt, workout.blocks.flatMap { it.sets }.mapNotNull { it.completedAt })?.let { suggested ->
            Row(Modifier.padding(start = 16.dp, end = 8.dp)) {
                Text(
                    "Your last set was ticked ${WorkoutTimes.lengthText(suggested)} in.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f).padding(vertical = 14.dp),
                )
                TextButton(onClick = { problem = null; onLength(suggested) }) { Text("Use ${WorkoutTimes.lengthText(suggested)}") }
            }
        }
        problem?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        if (workout.workout.source == Workout.SOURCE_HEVY) {
            Text(
                "This workout came from Hevy. If you change its date or start, importing from Hevy again adds it a second time.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }

    when (dialog) {
        null -> Unit
        TimeDialog.DATE -> DateDialog(
            start.toLocalDate(),
            onPick = { moveTo(WorkoutTimes.startAt(startedAt, zone, date = it)) },
            onDismiss = { dialog = null },
        )
        TimeDialog.START -> StartDialog(
            start.toLocalTime(),
            onPick = { moveTo(WorkoutTimes.startAt(startedAt, zone, time = it)) },
            onDismiss = { dialog = null },
        )
        TimeDialog.LENGTH -> LengthDialog(
            startedAt,
            length,
            onPick = { problem = null; dialog = null; onLength(it) },
            onDismiss = { dialog = null },
        )
    }
}

@Composable
private fun RowValue(text: String) =
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(date: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val today = LocalDate.now()
    val todayMs = today.toEpochDay() * DAY_MS
    val state = rememberDatePickerState(
        initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = 1970..today.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayMs
            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(LocalDate.ofEpochDay(Math.floorDiv(it, DAY_MS))) } ?: onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DatePicker(state = state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartDialog(time: LocalTime, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(time.hour, time.minute, DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Started at") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { TimePicker(state = state) } },
        confirmButton = {
            TextButton(onClick = {
                // OK without a change keeps the seconds.
                if (state.hour == time.hour && state.minute == time.minute) onDismiss() else onPick(LocalTime.of(state.hour, state.minute))
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun LengthDialog(startedAt: Long, lengthMs: Long, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val before = (lengthMs + MINUTE_MS - 1) / MINUTE_MS
    var hours by rememberSaveable { mutableStateOf((before / 60).toString()) }
    var minutes by rememberSaveable { mutableStateOf((before % 60).toString()) }
    val typed = (hours.toLongOrNull() ?: 0L) * 60 + (minutes.toLongOrNull() ?: 0L)
    val problem = WorkoutTimes.lengthProblem(startedAt, typed * MINUTE_MS, System.currentTimeMillis())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Workout length") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberField("Hours", hours, Modifier.weight(1f)) { hours = it }
                    NumberField("Minutes", minutes, Modifier.weight(1f)) { minutes = it }
                }
                if (problem != null && typed != before) Text(problem, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            // OK without a change keeps the seconds.
            TextButton(onClick = { if (typed == before) onDismiss() else onPick(typed * MINUTE_MS) }, enabled = problem == null || typed == before) {
                Text("OK")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun NumberField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> if (text.length <= 3 && text.all { it in '0'..'9' }) onChange(text) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

private const val MINUTE_MS = 60_000L
private const val DAY_MS = 86_400_000L
