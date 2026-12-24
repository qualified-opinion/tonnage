package com.janreins.tonnage.ui.routines

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.janreins.tonnage.data.model.Exercise
import com.janreins.tonnage.domain.Format
import com.janreins.tonnage.domain.PremadeExercise
import com.janreins.tonnage.domain.PremadePlan
import com.janreins.tonnage.domain.PremadeRoutine
import com.janreins.tonnage.domain.PremadeRoutines
import com.janreins.tonnage.ui.components.ExerciseThumbnail

/** The premade plans, then one plan's routines with their exercises and Add buttons. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PremadeRoutinesScreen(
    library: Map<String, Exercise>,
    existingNames: List<String>,
    /** Names of the premade routines already added on this visit. */
    added: Set<String>,
    onAdd: (List<PremadeRoutine>) -> Unit,
    onOpenExercise: (String) -> Unit,
    onClose: () -> Unit,
) {
    var planId by rememberSaveable { mutableStateOf<String?>(null) }
    val plan = PremadeRoutines.plans.find { it.id == planId }
    val back: () -> Unit = { if (plan != null) planId = null else onClose() }
    BackHandler { back() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(plan?.name ?: "Premade routines") },
                navigationIcon = {
                    IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        key(planId) {
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                state = rememberLazyListState(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (plan == null) {
                    item { Muted("Pick a plan to see what's in it. What you add becomes your own routine, to edit however you like.") }
                    items(PremadeRoutines.plans, key = { it.id }) { PlanCard(it, onOpen = { planId = it.id }) }
                } else {
                    item { PlanHeader(plan, added, library, onAdd) }
                    items(plan.routines, key = { it.name }) { routine ->
                        PremadeRoutineCard(routine, library, existingNames, routine.name in added, onAdd, onOpenExercise)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanCard(plan: PremadePlan, onOpen: () -> Unit) {
    OutlinedCard(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(plan.name, style = MaterialTheme.typography.titleMedium)
            Muted("${plan.schedule} · ${plan.routines.joinToString(", ") { it.name }}")
            Text(plan.about, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun PlanHeader(
    plan: PremadePlan,
    added: Set<String>,
    library: Map<String, Exercise>,
    onAdd: (List<PremadeRoutine>) -> Unit,
) {
    val left = plan.routines.filter { it.name !in added }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Muted(plan.schedule)
        Text(plan.about, style = MaterialTheme.typography.bodyMedium)
        Muted("Weights start blank. Type yours the first time, and the app remembers them after that.")
        Button(
            onClick = { onAdd(left) },
            enabled = left.isNotEmpty() && left.all { it.isIn(library) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                when (left.size) {
                    0 -> "All added to your routines"
                    plan.routines.size -> "Add all ${left.size} routines"
                    else -> "Add the other ${left.size}"
                },
            )
        }
    }
}

@Composable
private fun PremadeRoutineCard(
    routine: PremadeRoutine,
    library: Map<String, Exercise>,
    existingNames: List<String>,
    added: Boolean,
    onAdd: (List<PremadeRoutine>) -> Unit,
    onOpenExercise: (String) -> Unit,
) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 12.dp)) {
            Text(routine.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
            routine.exercises.forEach { ExerciseRow(it, library[it.exerciseId], onOpenExercise) }
            val newName = PremadeRoutines.freeName(routine.name, existingNames)
            if (!added && newName != routine.name) {
                Muted(
                    "You already have a routine called \"${routine.name}\". It stays as it is, and this one is added as \"$newName\".",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            FilledTonalButton(
                onClick = { onAdd(listOf(routine)) },
                enabled = !added && routine.isIn(library),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp).fillMaxWidth(),
            ) {
                Text(if (added) "Added to your routines" else "Add ${routine.name}")
            }
        }
    }
}

@Composable
private fun ExerciseRow(planned: PremadeExercise, exercise: Exercise?, onOpen: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(planned.exerciseId) }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExerciseThumbnail(exercise)
        Column(Modifier.weight(1f)) {
            Text(exercise?.name.orEmpty(), style = MaterialTheme.typography.bodyLarge)
            Muted("${planned.target} · ${Format.restSeconds(planned.restSeconds)} rest")
        }
    }
}

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** False until the exercise library has loaded, so a routine can't be added with exercises it doesn't have. */
private fun PremadeRoutine.isIn(library: Map<String, Exercise>) = exercises.all { it.exerciseId in library }
