package com.janreins.tonnage.ui.workout

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.saveable.rememberSaveable
import com.janreins.tonnage.data.model.ExerciseOptions
import com.janreins.tonnage.ui.components.ExerciseThumbnail
import com.janreins.tonnage.ui.components.NoteField
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.janreins.tonnage.data.model.SetType
import com.janreins.tonnage.data.model.TrackingType
import com.janreins.tonnage.data.model.WorkoutSet
import com.janreins.tonnage.data.settings.SettingsStore
import com.janreins.tonnage.domain.ExerciseBlock
import com.janreins.tonnage.domain.Format
import com.janreins.tonnage.domain.Progression
import com.janreins.tonnage.domain.ProgressionHint
import com.janreins.tonnage.domain.WorkoutStats

/** What the set row edits for each way of logging an exercise. */
private enum class Field(val header: String, val placeholder: String, val kind: CellKind, val spokenName: String) {
    WEIGHT("KG", "0", CellKind.WEIGHT, "weight, kg"),
    ADDED_WEIGHT("+KG", "0", CellKind.WEIGHT, "added weight, kg"),
    REPS("REPS", "0", CellKind.REPS, "reps"),
    DISTANCE("KM", "0", CellKind.DISTANCE, "distance, km"),
    TIME("TIME", "0:00", CellKind.DURATION, "time"),
}

/** How a set's stored value for [field] reads in its cell. */
private fun cellText(field: Field, set: WorkoutSet): String = when (field) {
    Field.WEIGHT -> Format.number(set.weightKg)
    Field.ADDED_WEIGHT -> Format.number(set.weightKg?.takeIf { it > 0.0 })
    Field.REPS -> set.reps?.toString() ?: ""
    Field.DISTANCE -> Format.number(set.distanceKm)
    Field.TIME -> set.durationSec?.let { Format.duration(it * 1000L) } ?: ""
}

private fun fieldsFor(type: TrackingType): List<Field> = when (type) {
    TrackingType.WEIGHT_REPS -> listOf(Field.WEIGHT, Field.REPS)
    TrackingType.BODYWEIGHT_REPS -> listOf(Field.ADDED_WEIGHT, Field.REPS)
    TrackingType.DURATION -> listOf(Field.TIME)
    TrackingType.DISTANCE_DURATION -> listOf(Field.DISTANCE, Field.TIME)
}

class SetActions(
    val onWeight: (WorkoutSet, Double?) -> Unit,
    val onReps: (WorkoutSet, Int?) -> Unit,
    val onDistance: (WorkoutSet, Double?) -> Unit,
    val onDuration: (WorkoutSet, Int?) -> Unit,
    val onType: (WorkoutSet, SetType) -> Unit,
    val onDelete: (WorkoutSet) -> Unit,
    val onToggle: (WorkoutSet) -> Unit,
)

/**
 * One exercise with its sets. [previous] adds the "previous" column (what was done last time,
 * tap to copy) and, when last time allows, a progression hint (tap to fill [onUseHint]); the
 * routine editor leaves both out and hides the tick boxes with [showCheck]. [onNotesChange] offers
 * a note about the exercise in this workout, always in view once there is one.
 */
@Composable
fun ExerciseCard(
    block: ExerciseBlock,
    actions: SetActions,
    onAddSet: () -> Unit,
    onRestChange: (Int) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    previous: List<WorkoutSet>? = null,
    onUsePrevious: (set: WorkoutSet, previous: WorkoutSet) -> Unit = { _, _ -> },
    onUseHint: (ProgressionHint) -> Unit = {},
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    showCheck: Boolean = true,
    onOpenExercise: (() -> Unit)? = null,
    foldWhenDone: Boolean = false,
    onNotesChange: ((String) -> Unit)? = null,
) {
    val fields = fieldsFor(block.trackingType)
    val labels = WorkoutStats.setLabels(block.sets)
    var confirmRemove by remember { mutableStateOf(false) }
    val hint = remember(previous, block.trackingType, block.plannedSets) {
        previous?.let { Progression.hint(it, block.trackingType, block.plannedSets) }
    }
    // Tapping the hint pushes its numbers into the sets it fills, even a cell being typed in.
    var hintFill by remember { mutableStateOf<Pair<Int, Map<Long, WorkoutSet>>?>(null) }
    val doneSets = block.sets.count { it.completed }
    val allDone = block.sets.isNotEmpty() && doneSets == block.sets.size
    // A finished exercise folds to one line in the workout being logged; tapping it opens it again.
    var unfolded by rememberSaveable(block.workoutExercise.id) { mutableStateOf(false) }
    // Stays open while its text is cleared, so the field doesn't vanish mid-edit.
    var noteOpen by rememberSaveable(block.workoutExercise.id) { mutableStateOf(block.workoutExercise.notes.isNotEmpty()) }
    val shape = RoundedCornerShape(16.dp)
    val cardModifier = modifier
        .fillMaxWidth()
        // Outer and row padding add up to the 16 dp the set rows had before cards, so cells keep 48 dp on narrow phones.
        .padding(horizontal = 8.dp, vertical = 6.dp)
        .clip(shape)
        .background(MaterialTheme.colorScheme.surface)
        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), shape)
    if (foldWhenDone && allDone && !unfolded) {
        FoldedExercise(block, onExpand = { unfolded = true }, modifier = cardModifier)
        return
    }
    Column(cardModifier.padding(top = 8.dp, bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .then(
                        if (onOpenExercise != null) {
                            Modifier.clickable(onClickLabel = "Open exercise details", onClick = onOpenExercise)
                        } else {
                            Modifier
                        },
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ExerciseThumbnail(block.exercise)
                Column(Modifier.weight(1f)) {
                    Text(
                        block.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    exerciseMeta(block)?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (showCheck && block.sets.isNotEmpty()) {
                SetCounter(doneSets, block.sets.size)
            }
            RestChip(block.workoutExercise.restSeconds, onRestChange)
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Exercise options")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (onNotesChange != null && !noteOpen) {
                        DropdownMenuItem(text = { Text("Add note") }, onClick = { menu = false; noteOpen = true })
                    }
                    onMoveUp?.let { move ->
                        DropdownMenuItem(text = { Text("Move up") }, onClick = { menu = false; move() })
                    }
                    onMoveDown?.let { move ->
                        DropdownMenuItem(text = { Text("Move down") }, onClick = { menu = false; move() })
                    }
                    DropdownMenuItem(
                        text = { Text("Remove exercise", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menu = false
                            // Only ask when removing would throw away something logged.
                            if (block.hasLoggedSets) {
                                confirmRemove = true
                            } else {
                                onRemove()
                            }
                        },
                    )
                }
            }
        }
        if (onNotesChange != null && noteOpen) {
            NoteField(
                block.workoutExercise.id,
                block.workoutExercise.notes,
                "Note",
                onNotesChange,
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        if (hint != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f))
                    .clickable(onClickLabel = "Fill sets with suggestion") {
                        val targets = Progression.fillTargets(block).associate { it.id to Progression.applied(it, hint) }
                        hintFill = ((hintFill?.first ?: 0) + 1) to targets
                        onUseHint(hint)
                    }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.Lightbulb, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                Text(hint.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeaderText("SET", Modifier.width(48.dp))
            if (previous != null) HeaderText("PREVIOUS", Modifier.weight(PREVIOUS_WEIGHT))
            fields.forEach { HeaderText(it.header, Modifier.weight(1f)) }
            if (showCheck) {
                Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                }
            }
        }
        block.sets.forEachIndexed { index, set ->
            key(set.id) {
                SetRow(
                    set = set,
                    label = labels[index],
                    number = index + 1,
                    fields = fields,
                    actions = actions,
                    showPrevious = previous != null,
                    previous = previous?.getOrNull(index),
                    trackingType = block.trackingType,
                    onUsePrevious = onUsePrevious,
                    showCheck = showCheck,
                    hintFill = hintFill?.let { (count, targets) -> targets[set.id]?.let { count to it } },
                )
            }
        }
        TextButton(onClick = onAddSet, modifier = Modifier.padding(horizontal = 8.dp)) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Add set")
        }
    }
    if (confirmRemove) {
        val sets = if (block.sets.size == 1) "its set" else "its ${block.sets.size} sets"
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${block.name}?") },
            text = { Text("This also deletes $sets, including the numbers you've entered.") },
            confirmButton = {
                TextButton(onClick = { confirmRemove = false; onRemove() }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Keep") } },
        )
    }
}

/** "Chest · Dumbbell", from the library entry. */
private fun exerciseMeta(block: ExerciseBlock): String? {
    val exercise = block.exercise ?: return null
    val muscle = exercise.primaryMuscleList.firstOrNull()?.let { ExerciseOptions.display(it) }
    val equipment = ExerciseOptions.display(exercise.equipment).takeIf { it.isNotBlank() }
    return listOfNotNull(muscle, equipment).joinToString(" · ").ifEmpty { null }
}

@Composable
private fun SetCounter(done: Int, total: Int) {
    val finished = done == total
    Text(
        "$done / $total",
        style = MaterialTheme.typography.labelMedium,
        color = if (finished) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(start = 4.dp)
            .background(
                if (finished) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                RoundedCornerShape(10.dp),
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .semantics { contentDescription = "$done of $total sets done" },
    )
}

/** A finished exercise as one line: tick, picture, name and what was done. Tap to open it again. */
@Composable
private fun FoldedExercise(block: ExerciseBlock, onExpand: () -> Unit, modifier: Modifier) {
    val sets = block.sets.size
    val volume = block.sets.filter { it.type != SetType.WARMUP }.sumOf { WorkoutStats.setVolume(it) }
    val summary = buildList {
        add(if (sets == 1) "1 set" else "$sets sets")
        if (volume > 0) add(Format.volume(volume))
    }.joinToString(" · ")
    Row(
        modifier
            .clickable(onClickLabel = "Show sets", onClick = onExpand)
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(24.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
        }
        ExerciseThumbnail(block.exercise, size = 32.dp)
        Column(Modifier.weight(1f)) {
            Text(block.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (block.workoutExercise.notes.isNotBlank()) {
                Text(
                    block.workoutExercise.notes,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun HeaderText(text: String, modifier: Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier,
    )
}

@Composable
private fun RestChip(restSeconds: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Icon(Icons.Filled.Timer, contentDescription = "Rest timer", modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(Format.restSeconds(restSeconds), style = MaterialTheme.typography.labelLarge)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SettingsStore.REST_OPTIONS.forEach { seconds ->
                DropdownMenuItem(
                    text = { Text(Format.restSeconds(seconds)) },
                    onClick = { open = false; onChange(seconds) },
                )
            }
        }
    }
}

private const val PREVIOUS_WEIGHT = 1.3f

@Composable
private fun SetRow(
    set: WorkoutSet,
    label: String,
    number: Int,
    fields: List<Field>,
    actions: SetActions,
    showPrevious: Boolean,
    previous: WorkoutSet?,
    trackingType: TrackingType,
    onUsePrevious: (WorkoutSet, WorkoutSet) -> Unit,
    showCheck: Boolean,
    hintFill: Pair<Int, WorkoutSet>?,
) {
    val colors = MaterialTheme.colorScheme
    // Tapping "previous" pushes its numbers into the cells, even one that is being typed in.
    var fill by remember(set.id) { mutableStateOf<Pair<Int, WorkoutSet>?>(null) }
    // A tick may fill an empty set from last time. Push the saved values even into focused cells.
    LaunchedEffect(set.completed) {
        if (set.completed) fill = ((fill?.first ?: 0) + 1) to set
    }
    LaunchedEffect(hintFill) {
        hintFill?.let { fill = ((fill?.first ?: 0) + 1) to it.second }
    }
    val rowColor = if (set.completed) colors.primaryContainer.copy(alpha = 0.45f) else colors.surface
    Row(
        Modifier
            .fillMaxWidth()
            .background(rowColor)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SetTypeButton(set, label, number, actions, Modifier.width(48.dp))
        if (showPrevious) {
            val text = previous?.let { Format.compactSet(it, trackingType) }.orEmpty()
            Text(
                text.ifEmpty { "—" },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(PREVIOUS_WEIGHT)
                    .then(
                        if (previous != null && text.isNotEmpty()) {
                            Modifier.clickable(onClickLabel = "Use previous values") {
                                fill = ((fill?.first ?: 0) + 1) to previous
                                onUsePrevious(set, previous)
                            }
                        } else {
                            Modifier
                        },
                    )
                    .padding(vertical = 10.dp),
            )
        }
        fields.forEach { field ->
            SetNumberCell(
                key = set.id,
                initial = cellText(field, set),
                placeholder = field.placeholder,
                kind = field.kind,
                contentDescription = "Set $number ${field.spokenName}",
                onChange = { text ->
                    when (field) {
                        Field.WEIGHT, Field.ADDED_WEIGHT -> actions.onWeight(set, Format.parseDecimal(text))
                        Field.REPS -> actions.onReps(set, Format.parseInt(text))
                        Field.DISTANCE -> actions.onDistance(set, Format.parseDecimal(text))
                        Field.TIME -> actions.onDuration(set, Format.parseDuration(text))
                    }
                },
                modifier = Modifier.weight(1f),
                fill = fill?.let { (id, from) -> CellFill(id, cellText(field, from)) },
            )
        }
        if (showCheck) {
            Box(
                Modifier
                    .size(48.dp)
                    .background(if (set.completed) colors.primary else colors.surfaceVariant, RoundedCornerShape(8.dp))
                    .toggleable(value = set.completed, role = Role.Checkbox, onValueChange = { actions.onToggle(set) })
                    .semantics { contentDescription = "Set $number done" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = if (set.completed) colors.onPrimary else colors.onSurfaceVariant,
                )
            }
        }
    }
}

/** Tap the set number to change its type or delete it, as in Hevy. */
@Composable
private fun SetTypeButton(set: WorkoutSet, label: String, number: Int, actions: SetActions, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val color = when (set.type) {
        SetType.WARMUP -> colors.secondary
        SetType.DROP -> colors.tertiary
        SetType.FAILURE -> colors.error
        SetType.NORMAL -> colors.onSurface
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(48.dp).clickable(role = Role.Button) { open = true }
                .semantics { contentDescription = "Set $number type, ${set.type.label}" },
            contentAlignment = Alignment.Center,
        ) {
            Text(label, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SetType.entries.forEach { type ->
                DropdownMenuItem(
                    text = { Text(type.label) },
                    onClick = { open = false; actions.onType(set, type) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Delete set", color = colors.error) },
                onClick = { open = false; actions.onDelete(set) },
            )
        }
    }
}
