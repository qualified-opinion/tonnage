package com.janreins.tonnage

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.runtime.LaunchedEffect
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.janreins.tonnage.timer.RestTimer
import com.janreins.tonnage.ui.workout.WorkoutInProgressBar
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.janreins.tonnage.data.model.Workout
import com.janreins.tonnage.data.settings.SettingsStore
import com.janreins.tonnage.data.settings.ThemeMode
import com.janreins.tonnage.domain.BackupReminder
import com.janreins.tonnage.domain.Format
import com.janreins.tonnage.ui.data.DataViewModel
import com.janreins.tonnage.ui.data.ImportScreen
import com.janreins.tonnage.ui.exercises.AddExerciseDialog
import com.janreins.tonnage.ui.bodyweight.BodyWeightScreen
import com.janreins.tonnage.ui.bodyweight.BodyWeightViewModel
import com.janreins.tonnage.ui.exercises.ExerciseDetailScreen
import com.janreins.tonnage.ui.exercises.ExercisesScreen
import com.janreins.tonnage.ui.exercises.ExercisesViewModel
import com.janreins.tonnage.ui.exercises.PickerMode
import com.janreins.tonnage.ui.history.HistoryScreen
import com.janreins.tonnage.ui.history.HistoryViewModel
import com.janreins.tonnage.ui.history.WorkoutDetailScreen
import com.janreins.tonnage.ui.progress.ProgressScreen
import com.janreins.tonnage.ui.progress.ProgressViewModel
import com.janreins.tonnage.ui.routines.PremadeRoutinesScreen
import com.janreins.tonnage.ui.routines.RoutineEditorScreen
import com.janreins.tonnage.ui.routines.RoutinesViewModel
import com.janreins.tonnage.ui.settings.AutoBackupInfo
import com.janreins.tonnage.ui.settings.DataActions
import com.janreins.tonnage.ui.settings.SettingsScreen
import com.janreins.tonnage.ui.state.MainTab
import com.janreins.tonnage.ui.theme.TonnageTheme
import com.janreins.tonnage.ui.workout.RoutineListActions
import com.janreins.tonnage.ui.workout.WorkoutTab
import com.janreins.tonnage.ui.workout.WorkoutViewModel
import java.text.SimpleDateFormat
import java.util.Date

private enum class PickerTarget { WORKOUT, ROUTINE, EDITED_WORKOUT, IMPORT_MATCH }

// Names the screens that keep their place in TonnageApp; the tabs use their MainTab name.
private const val ROUTINE_EDITOR = "routine-editor"
private const val HEVY_IMPORT = "hevy-import"
private const val PAST_WORKOUT = "past-workout"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = SettingsStore.get(this)
        setContent {
            val themeMode by settings.themeMode.collectAsStateWithLifecycle()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // Status and navigation bar icons follow the app's theme, not only the phone's.
            DisposableEffect(darkTheme) {
                val style = if (darkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            TonnageTheme(darkTheme = darkTheme) {
                TonnageApp()
            }
        }
    }
}

@Composable
private fun TonnageApp() {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(MainTab.WORKOUT) }
    var openExerciseId by rememberSaveable { mutableStateOf<String?>(null) }
    var showBodyWeight by rememberSaveable { mutableStateOf(false) }
    var showPremade by rememberSaveable { mutableStateOf(false) }
    // Keeps the open plan and scroll position while one of its exercises is open on top.
    val premadeState = rememberSaveableStateHolder()
    // Which screen the exercise picker adds to, or null when it's closed.
    var pickerTarget by rememberSaveable { mutableStateOf<PickerTarget?>(null) }
    var pickerSelection by rememberSaveable { mutableStateOf(listOf<String>()) }
    var showAddExercise by remember { mutableStateOf(false) }
    // Where each screen was scrolled to and what was open on it, kept while another screen covers it.
    val places = rememberSaveableStateHolder()

    val exercisesViewModel: ExercisesViewModel = viewModel()
    val workoutViewModel: WorkoutViewModel = viewModel()
    val historyViewModel: HistoryViewModel = viewModel()
    val routinesViewModel: RoutinesViewModel = viewModel()
    val dataViewModel: DataViewModel = viewModel()
    val progressViewModel: ProgressViewModel = viewModel()
    val bodyWeightViewModel: BodyWeightViewModel = viewModel()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        progressViewModel.refresh()
        bodyWeightViewModel.refresh()
        workoutViewModel.ensureService()
    }
    val settings = remember { SettingsStore.get(context) }

    val activeWorkout by workoutViewModel.active.collectAsStateWithLifecycle()
    val pendingResume by workoutViewModel.pendingResume.collectAsStateWithLifecycle()
    val workoutLoaded by workoutViewModel.loaded.collectAsStateWithLifecycle()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { workoutViewModel.ensureService() }
    LaunchedEffect(activeWorkout?.workout?.id, pendingResume, workoutLoaded) {
        val id = activeWorkout?.workout?.id
        if (id != null && pendingResume == null && workoutLoaded && workoutViewModel.claimNotificationPermission(id)) {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    val finishPreview by workoutViewModel.finishPreview.collectAsStateWithLifecycle()
    val rest by workoutViewModel.restTimer.collectAsStateWithLifecycle()
    val exercisesState by exercisesViewModel.uiState.collectAsStateWithLifecycle()
    val previous by workoutViewModel.previous.collectAsStateWithLifecycle()
    val routines by routinesViewModel.routines.collectAsStateWithLifecycle()
    val routineEditor by routinesViewModel.editor.collectAsStateWithLifecycle()
    val routineBlocks by routinesViewModel.editorBlocks.collectAsStateWithLifecycle()
    val openWorkoutId by historyViewModel.openId.collectAsStateWithLifecycle()
    val openWorkout by historyViewModel.opened.collectAsStateWithLifecycle()
    val editingWorkout by historyViewModel.editing.collectAsStateWithLifecycle()
    val importState by dataViewModel.importState.collectAsStateWithLifecycle()
    val backupState by dataViewModel.backupState.collectAsStateWithLifecycle()
    val library by dataViewModel.library.collectAsStateWithLifecycle()

    // Closing one of these for good starts it at the top next time; only being covered keeps its place.
    LaunchedEffect(routineEditor == null) { if (routineEditor == null) places.removeState(ROUTINE_EDITOR) }
    LaunchedEffect(importState == null) { if (importState == null) places.removeState(HEVY_IMPORT) }
    LaunchedEffect(openWorkoutId == null) { if (openWorkoutId == null) places.removeState(PAST_WORKOUT) }
    // A workout just saved or imported should be in view, not wherever History was left.
    val showNewestHistory = {
        places.removeState(MainTab.HISTORY.name)
        tab = MainTab.HISTORY
    }

    val exerciseId = openExerciseId
    val target = pickerTarget
    val editor = routineEditor
    val importing = importState
    when {
        exerciseId != null -> {
            BackHandler { openExerciseId = null }
            val exercise by remember(exerciseId) { exercisesViewModel.observeExercise(exerciseId) }.collectAsState(initial = null)
            val sessions by remember(exerciseId) { progressViewModel.sessions(exerciseId) }.collectAsState(initial = emptyList())
            ExerciseDetailScreen(
                exercise = exercise,
                progress = sessions,
                onBack = { openExerciseId = null },
                onDelete = {
                    exercisesViewModel.deleteCustom(it.id) { deleted ->
                        if (deleted) {
                            openExerciseId = null
                        } else {
                            Toast.makeText(context, "This exercise is used in a workout or routine, so it can't be deleted.", Toast.LENGTH_LONG).show()
                        }
                    }
                },
            )
        }
        showBodyWeight -> {
            BackHandler { showBodyWeight = false }
            val entries by bodyWeightViewModel.entries.collectAsStateWithLifecycle()
            val today by bodyWeightViewModel.currentDay.collectAsStateWithLifecycle()
            BodyWeightScreen(
                entries = entries,
                today = today,
                onSave = bodyWeightViewModel::save,
                onDelete = bodyWeightViewModel::delete,
                onBack = { showBodyWeight = false },
            )
        }
        showPremade -> {
            val added by routinesViewModel.addedPremade.collectAsStateWithLifecycle()
            premadeState.SaveableStateProvider("premade") {
                PremadeRoutinesScreen(
                    library = library,
                    existingNames = routines.map { it.routine.name },
                    added = added,
                    onAdd = routinesViewModel::addPremade,
                    onOpenExercise = { openExerciseId = it },
                    onClose = {
                        showPremade = false
                        premadeState.removeState("premade")
                        routinesViewModel.closePremade()
                    },
                )
            }
        }
        target != null -> {
            val close = { pickerTarget = null; pickerSelection = emptyList() }
            BackHandler { close() }
            ExercisesScreen(
                state = exercisesState,
                onQueryChange = exercisesViewModel::setQuery,
                onMuscleChange = exercisesViewModel::setMuscle,
                onEquipmentChange = exercisesViewModel::setEquipment,
                onCustomOnlyChange = exercisesViewModel::setCustomOnly,
                onExerciseClick = {},
                onAddClick = { showAddExercise = true },
                modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                picker = PickerMode(
                    selected = pickerSelection.toSet(),
                    onToggle = { exercise ->
                        if (target == PickerTarget.IMPORT_MATCH) {
                            // Matching a Hevy name takes one exercise, so the first tap decides.
                            dataViewModel.picked(exercise)
                            close()
                        } else {
                            pickerSelection = if (exercise.id in pickerSelection) pickerSelection - exercise.id else pickerSelection + exercise.id
                        }
                    },
                    onDone = {
                        when (target) {
                            PickerTarget.WORKOUT -> workoutViewModel.addExercises(pickerSelection)
                            PickerTarget.ROUTINE -> routinesViewModel.addExercises(pickerSelection)
                            PickerTarget.EDITED_WORKOUT -> historyViewModel.addExercises(pickerSelection)
                            PickerTarget.IMPORT_MATCH -> Unit
                        }
                        close()
                    },
                    onClose = close,
                ),
            )
        }
        editor != null -> places.SaveableStateProvider(ROUTINE_EDITOR) {
            RoutineEditorScreen(
                editor = editor,
                blocks = routineBlocks,
                viewModel = routinesViewModel,
                onAddExercise = { pickerTarget = PickerTarget.ROUTINE },
                modifier = Modifier.fillMaxSize(),
            )
        }
        importing != null -> places.SaveableStateProvider(HEVY_IMPORT) {
            ImportScreen(
                state = importing,
                library = library,
                viewModel = dataViewModel,
                onSearch = { hevyName ->
                    dataViewModel.pickFor(hevyName)
                    pickerTarget = PickerTarget.IMPORT_MATCH
                },
                onViewHistory = {
                    dataViewModel.closeImport()
                    showNewestHistory()
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        openWorkoutId != null -> {
            val records by historyViewModel.records.collectAsStateWithLifecycle()
            places.SaveableStateProvider(PAST_WORKOUT) {
                WorkoutDetailScreen(
                    workout = openWorkout?.takeIf { it.workout.id == openWorkoutId },
                    records = if (editingWorkout) emptyList() else openWorkoutId?.let { records[it] }.orEmpty(),
                    editing = editingWorkout,
                    viewModel = historyViewModel,
                    onAddExercise = { pickerTarget = PickerTarget.EDITED_WORKOUT },
                    onSaveAsRoutine = { routinesViewModel.newFromWorkout(it.workout.title, it.blocks) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        else -> MainTabs(
            tab = tab,
            onTabChange = { tab = it },
            activeWorkout = activeWorkout?.workout?.takeIf { pendingResume == null },
            rest = rest,
            places = places,
            content = { shown, modifier ->
                when (shown) {
                    MainTab.WORKOUT -> WorkoutTab(
                        active = activeWorkout,
                        previous = previous,
                        rest = rest,
                        finishPreview = finishPreview,
                        routines = routines,
                        routineActions = RoutineListActions(
                            onStart = workoutViewModel::startRoutine,
                            onNew = routinesViewModel::newRoutine,
                            onEdit = routinesViewModel::edit,
                            onDuplicate = routinesViewModel::duplicate,
                            onDelete = routinesViewModel::delete,
                            onBrowsePremade = { showPremade = true },
                        ),
                        viewModel = workoutViewModel,
                        onAddExercise = { pickerTarget = PickerTarget.WORKOUT },
                        onSaved = showNewestHistory,
                        modifier = modifier,
                        onOpenExercise = { openExerciseId = it },
                    )
                    MainTab.HISTORY -> {
                        val records by historyViewModel.records.collectAsStateWithLifecycle()
                        val workouts by historyViewModel.workouts.collectAsStateWithLifecycle()
                        val exerciseNames by historyViewModel.exerciseNames.collectAsStateWithLifecycle()
                        val autoFolder by dataViewModel.autoBackupFolder.collectAsStateWithLifecycle()
                        val autoError by dataViewModel.autoBackupError.collectAsStateWithLifecycle()
                        val lastBackupAt by settings.lastBackupAt.collectAsStateWithLifecycle()
                        val snoozedAt by settings.backupReminderSnoozedAt.collectAsStateWithLifecycle()
                        val remindBackup = remember(workouts, autoFolder, lastBackupAt, snoozedAt) {
                            BackupReminder.isDue(
                                autoBackupOn = autoFolder != null,
                                lastWorkoutAt = workouts?.mapNotNull { it.endedAt }?.maxOrNull(),
                                lastBackupAt = lastBackupAt,
                                snoozedAt = snoozedAt,
                                now = System.currentTimeMillis(),
                            )
                        }
                        HistoryScreen(
                            workouts,
                            records,
                            onOpen = { historyViewModel.open(it.id) },
                            onLogPast = historyViewModel::logPast,
                            modifier = modifier,
                            backupError = autoError.takeIf { autoFolder != null },
                            onOpenSettings = {
                                places.removeState(MainTab.MORE.name)
                                tab = MainTab.MORE
                            },
                            exerciseNames = exerciseNames,
                            remindBackup = remindBackup,
                            onSnoozeBackup = { settings.snoozeBackupReminder(System.currentTimeMillis()) },
                        )
                    }
                    MainTab.EXERCISES -> ExercisesScreen(
                        state = exercisesState,
                        onQueryChange = exercisesViewModel::setQuery,
                        onMuscleChange = exercisesViewModel::setMuscle,
                        onEquipmentChange = exercisesViewModel::setEquipment,
                        onCustomOnlyChange = exercisesViewModel::setCustomOnly,
                        onExerciseClick = { openExerciseId = it.id },
                        onAddClick = { showAddExercise = true },
                        modifier = modifier,
                    )
                    MainTab.PROGRESS -> {
                        val overview by progressViewModel.overview.collectAsStateWithLifecycle()
                        ProgressScreen(overview, progressViewModel, onOpenExercise = { openExerciseId = it }, modifier = modifier)
                    }
                    MainTab.MORE -> {
                        val restSeconds by settings.defaultRestSeconds.collectAsStateWithLifecycle()
                        val themeMode by settings.themeMode.collectAsStateWithLifecycle()
                        val lastBackupAt by settings.lastBackupAt.collectAsStateWithLifecycle()
                        val autoFolder by dataViewModel.autoBackupFolder.collectAsStateWithLifecycle()
                        val autoFolderName by dataViewModel.autoBackupFolderName.collectAsStateWithLifecycle()
                        val autoError by dataViewModel.autoBackupError.collectAsStateWithLifecycle()
                        val restoreCopyAt by dataViewModel.restoreCopyAt.collectAsStateWithLifecycle()
                        SettingsScreen(
                            defaultRestSeconds = restSeconds,
                            onDefaultRestChange = settings::setDefaultRestSeconds,
                            themeMode = themeMode,
                            onThemeModeChange = settings::setThemeMode,
                            lastBackupAt = lastBackupAt,
                            restoreCopyAt = restoreCopyAt,
                            backupState = backupState,
                            onOpenBodyWeight = { showBodyWeight = true },
                            autoBackup = AutoBackupInfo(on = autoFolder != null, folderName = autoFolderName, error = autoError),
                            data = DataActions(
                                onImportHevy = dataViewModel::startImport,
                                onSaveBackup = dataViewModel::saveBackup,
                                onOpenBackup = dataViewModel::openBackup,
                                onConfirmRestore = dataViewModel::confirmRestore,
                                onDismissBackup = dataViewModel::dismissBackup,
                                onExportCsv = dataViewModel::exportCsv,
                                onChooseAutoBackup = dataViewModel::chooseAutoBackupFolder,
                                onTurnOffAutoBackup = dataViewModel::turnOffAutoBackup,
                                onUndoRestore = dataViewModel::openRestoreCopy,
                            ),
                            modifier = modifier,
                        )
                    }
                }
            },
        )
    }

    if (showAddExercise) {
        AddExerciseDialog(
            onDismiss = { showAddExercise = false },
            onSave = { name, muscle, equipment, trackingType ->
                exercisesViewModel.addCustom(name, muscle, equipment, trackingType)
                showAddExercise = false
            },
        )
    }

    pendingResume?.let { workout ->
        ResumeDialog(
            workout = workout,
            onResume = {
                workoutViewModel.resumePending()
                tab = MainTab.WORKOUT
            },
            onDiscard = workoutViewModel::discardPending,
        )
    }
}

/** The tab bar and the open tab. [places] keeps each tab's place while it isn't showing. */
@Composable
internal fun MainTabs(
    tab: MainTab,
    onTabChange: (MainTab) -> Unit,
    activeWorkout: Workout?,
    rest: RestTimer.State?,
    places: SaveableStateHolder,
    content: @Composable (tab: MainTab, modifier: Modifier) -> Unit,
) {
    Scaffold(
        bottomBar = {
            Column {
                if (activeWorkout != null && tab != MainTab.WORKOUT) {
                    WorkoutInProgressBar(activeWorkout, rest, onResume = { onTabChange(MainTab.WORKOUT) })
                }
                NavigationBar {
                    MainTab.entries.forEach { item ->
                        val running = item == MainTab.WORKOUT && activeWorkout != null
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = { onTabChange(item) },
                            icon = {
                                if (running) {
                                    BadgedBox(badge = { Badge() }) { Icon(item.icon, contentDescription = null) }
                                } else {
                                    Icon(item.icon, contentDescription = null)
                                }
                            },
                            label = { Text(item.label) },
                            modifier = if (running) Modifier.semantics { stateDescription = "Workout in progress" } else Modifier,
                        )
                    }
                }
            }
        },
    ) { padding ->
        // Screens draw their own top bars, so only keep the space above the bottom bar.
        // The tab is handed to the content, so a tab's place is never saved with another tab's screen in it.
        places.SaveableStateProvider(tab.name) {
            content(tab, Modifier.padding(bottom = padding.calculateBottomPadding()).fillMaxSize())
        }
    }
}

@Composable
private fun ResumeDialog(workout: Workout, onResume: () -> Unit, onDiscard: () -> Unit) {
    val started = SimpleDateFormat("EEE d MMM, HH:mm", LocalLocale.current.platformLocale).format(Date(workout.startedAt))
    val elapsed = Format.duration(System.currentTimeMillis() - workout.startedAt)
    var confirmDiscard by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Unfinished workout") },
        text = { Text("\"${workout.title}\" was started $started ($elapsed ago) and wasn't finished. Pick up where you left off?") },
        confirmButton = { TextButton(onClick = onResume) { Text("Resume") } },
        dismissButton = { TextButton(onClick = { confirmDiscard = true }) { Text("Discard") } },
    )
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard \"${workout.title}\"?") },
            text = { Text("Everything logged in this workout will be deleted. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; onDiscard() }) {
                    Text("Discard", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep it") } },
        )
    }
}
