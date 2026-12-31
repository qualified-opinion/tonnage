package com.janreins.tonnage.ui.workout

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.janreins.tonnage.data.backup.AutoBackup
import com.janreins.tonnage.data.local.AppDatabase
import com.janreins.tonnage.data.model.SetType
import com.janreins.tonnage.data.model.Workout
import com.janreins.tonnage.data.model.WorkoutSet
import com.janreins.tonnage.data.repository.ActiveWorkout
import com.janreins.tonnage.data.repository.RoutineRepository
import com.janreins.tonnage.data.repository.HintFillStore
import com.janreins.tonnage.data.repository.WorkoutRepository
import com.janreins.tonnage.data.settings.SettingsStore
import com.janreins.tonnage.domain.Achievement
import com.janreins.tonnage.domain.Achievements
import com.janreins.tonnage.domain.ExerciseBlock
import com.janreins.tonnage.domain.MonthStats
import com.janreins.tonnage.domain.Progress
import com.janreins.tonnage.domain.WorkoutStart
import com.janreins.tonnage.domain.PersonalRecord
import com.janreins.tonnage.domain.ProgressionHint
import com.janreins.tonnage.domain.MuscleSets
import com.janreins.tonnage.domain.SessionSummary
import com.janreins.tonnage.domain.WorkoutStats
import com.janreins.tonnage.service.WorkoutService
import com.janreins.tonnage.service.WorkoutNotifications
import com.janreins.tonnage.timer.RestTimer
import com.janreins.tonnage.timer.WorkoutSession
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shown before saving: totals for the session, any records it set and the muscles it worked. */
data class FinishPreview(
    val summary: SessionSummary,
    val records: List<PersonalRecord>,
    val title: String = "",
    val startedAt: Long = 0L,
    val muscles: List<MuscleSets> = emptyList(),
    /** Helper muscles of this workout, for the faint body-map tint. Not counted in [muscles]. */
    val secondaryMuscles: Set<String> = emptySet(),
    /** Volume of the last workout from the same routine, to compare with; null without one. */
    val lastRoutineVolumeKg: Double? = null,
    /** Records, milestones, workout bests and new exercises, in the order they pop up. */
    val achievements: List<Achievement> = emptyList(),
    /** The month this workout is in, counting this workout. */
    val month: MonthStats? = null,
    /** The day this workout started, marked on the month calendar. */
    val day: LocalDate? = null,
    val workoutId: Long = 0L,
    val notes: String = "",
)

class WorkoutViewModel @JvmOverloads constructor(
    application: Application,
    private val db: AppDatabase = AppDatabase.getInstance(application),
    private val serviceRunning: () -> Boolean = { WorkoutService.isRunning },
    private val serviceStarter: () -> Unit = { WorkoutService.start(application) },
    private val vibrate: () -> Unit = { WorkoutNotifications.vibrate(application) },
) : AndroidViewModel(application) {
    private val _notificationsAvailable = MutableStateFlow(WorkoutNotifications.restAlertsEnabled(application))
    val notificationsAvailable = _notificationsAvailable.asStateFlow()
    private val repository = WorkoutRepository(db.workoutDao(), db.exerciseDao(), hintFills = HintFillStore.persistent(application))
    private val routines = RoutineRepository(db.routineDao(), db.exerciseDao())
    private val settings = SettingsStore.get(application)

    val showMuscleMap: StateFlow<Boolean> = settings.showLiveMuscleMap

    fun setShowMuscleMap(show: Boolean) = settings.setShowLiveMuscleMap(show)

    /** False until the database has answered whether a workout is active. */
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    val active: StateFlow<ActiveWorkout?> = repository.observeActive()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Last time's completed sets per exercise id, for the "previous" column. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val previous: StateFlow<Map<String, List<WorkoutSet>>> = active
        .map { workout -> workout?.let { it.workout.routineId to it.blocks.map { b -> b.workoutExercise.exerciseId }.toSet() } }
        .distinctUntilChanged()
        .mapLatest { key -> key?.let { (routineId, ids) -> repository.previousSets(ids, routineId) }.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** An unfinished workout found after the app was killed, waiting for resume or discard. */
    private val _pendingResume = MutableStateFlow<Workout?>(null)
    val pendingResume: StateFlow<Workout?> = _pendingResume.asStateFlow()

    private val _finishPreview = MutableStateFlow<FinishPreview?>(null)
    val finishPreview: StateFlow<FinishPreview?> = _finishPreview.asStateFlow()

    val restTimer: StateFlow<RestTimer.State?> = RestTimer.state

    init {
        RestTimer.attach(application)
        viewModelScope.launch {
            val existing = repository.getActive()
            if (existing == null) RestTimer.skip() else RestTimer.restore()
            if (existing != null && !WorkoutSession.confirmedInThisProcess) {
                _pendingResume.value = existing
            } else if (existing != null) {
                ensureService()
            }
            _loaded.value = true
        }
        // Keep the ongoing notification in step with the workout.
        viewModelScope.launch {
            combine(active, _pendingResume) { workout, pending -> workout to pending }.collect { (workout, pending) ->
                WorkoutSession.info.value = if (workout != null && pending == null) {
                    WorkoutSession.Info(
                        title = workout.workout.title,
                        startedAt = workout.workout.startedAt,
                        completedSets = workout.blocks.sumOf { block -> block.sets.count { it.completed } },
                    )
                } else {
                    null
                }
            }
        }
    }

    private fun startService() {
        WorkoutSession.confirmedInThisProcess = true
        serviceStarter()
    }

    private var permissionWorkout: Long? = null

    /** Once per workout in this process: rotation keeps it, process recovery asks again. */
    fun claimNotificationPermission(workoutId: Long): Boolean {
        if (permissionWorkout == workoutId) return false
        permissionWorkout = workoutId
        return true
    }

    /** Retry a refused start once when returning to the foreground, after a confirmed resume. */
    fun ensureService() {
        _notificationsAvailable.value = WorkoutNotifications.restAlertsEnabled(getApplication())
        viewModelScope.launch {
            if (WorkoutSession.confirmedInThisProcess && repository.getActive() != null && !serviceRunning()) serviceStarter()
        }
    }

    fun finishRest(rest: RestTimer.State) {
        if (RestTimer.remainingMs(rest) == 0L && RestTimer.finish(rest)) vibrate()
    }

    fun startEmptyWorkout() {
        viewModelScope.launch {
            RestTimer.skip()
            repository.startEmpty()
            _pendingResume.value = null
            startService()
        }
    }

    fun startRoutine(routineId: Long) {
        viewModelScope.launch {
            val contents = routines.load(routineId) ?: return@launch
            RestTimer.skip()
            repository.startFromRoutine(contents)
            _pendingResume.value = null
            startService()
        }
    }

    fun resumePending() {
        if (_pendingResume.value == null) return
        _pendingResume.value = null
        WorkoutSession.confirmedInThisProcess = true
        RestTimer.restore()
        ensureService()
    }

    fun discardPending() {
        val workout = _pendingResume.value ?: return
        viewModelScope.launch {
            repository.discard(workout.id)
            RestTimer.skip()
            _pendingResume.value = null
        }
    }

    fun rename(title: String) {
        val workout = active.value?.workout ?: return
        viewModelScope.launch { repository.rename(workout.id, title) }
    }

    fun setNotes(notes: String) {
        val workout = active.value?.workout ?: return
        viewModelScope.launch { repository.setNotes(workout.id, notes) }
    }

    fun setExerciseNotes(block: ExerciseBlock, notes: String) {
        viewModelScope.launch { repository.setExerciseNotes(block.workoutExercise.id, notes) }
    }

    fun addExercises(exerciseIds: List<String>) {
        val workout = active.value?.workout ?: return
        if (exerciseIds.isEmpty()) return
        viewModelScope.launch {
            repository.addExercises(workout.id, exerciseIds, settings.defaultRestSeconds.value)
        }
    }

    fun removeExercise(block: ExerciseBlock) {
        viewModelScope.launch { repository.removeExercise(block.workoutExercise.id) }
    }

    fun moveExercise(block: ExerciseBlock, direction: Int) {
        viewModelScope.launch {
            repository.moveExercise(block.workoutExercise.workoutId, block.workoutExercise.id, direction)
        }
    }

    fun usePrevious(set: WorkoutSet, previous: WorkoutSet) {
        viewModelScope.launch { repository.copyValues(set.id, previous) }
    }

    fun useHint(block: ExerciseBlock, hint: ProgressionHint) {
        viewModelScope.launch { repository.fillHint(block, hint) }
    }

    fun setRest(block: ExerciseBlock, seconds: Int) {
        viewModelScope.launch { repository.setRest(block.workoutExercise.id, seconds) }
    }

    fun addSet(block: ExerciseBlock) {
        viewModelScope.launch { repository.addSet(block.workoutExercise.id) }
    }

    fun deleteSet(set: WorkoutSet) {
        viewModelScope.launch { repository.deleteSet(set.id) }
    }

    fun setType(set: WorkoutSet, type: SetType) {
        viewModelScope.launch { repository.setType(set.id, type) }
    }

    fun setWeight(set: WorkoutSet, kg: Double?) {
        viewModelScope.launch { repository.setWeight(set.id, kg) }
    }

    fun setReps(set: WorkoutSet, reps: Int?) {
        viewModelScope.launch { repository.setReps(set.id, reps) }
    }

    fun setDistance(set: WorkoutSet, km: Double?) {
        viewModelScope.launch { repository.setDistance(set.id, km) }
    }

    fun setDuration(set: WorkoutSet, seconds: Int?) {
        viewModelScope.launch { repository.setDuration(set.id, seconds) }
    }

    /**
     * Ticks a set off (starting the rest timer) or un-ticks it. A blank set is filled from last
     * time's set at the same position; with nothing to fill it from, the tick is ignored.
     */
    fun toggleCompleted(block: ExerciseBlock, set: WorkoutSet) {
        if (set.completed) {
            viewModelScope.launch { repository.setCompleted(set.id, false) }
            return
        }
        val index = block.sets.indexOfFirst { it.id == set.id }
        val last = previous.value[block.workoutExercise.exerciseId]?.getOrNull(index)
        viewModelScope.launch {
            if (!repository.complete(set.id, block.trackingType, last)) return@launch
            val blocks = active.value?.blocks.orEmpty().map { b ->
                if (b.workoutExercise.id == block.workoutExercise.id) {
                    b.copy(sets = b.sets.map { if (it.id == set.id) it.copy(completed = true) else it })
                } else {
                    b
                }
            }
            RestTimer.start(block.workoutExercise.restSeconds, block.name, WorkoutStats.nextSetLabel(blocks, set.id))
        }
    }

    fun adjustRest(seconds: Int) = RestTimer.adjust(seconds)
    fun skipRest() = RestTimer.skip()

    fun prepareFinish() {
        val current = active.value ?: return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val records = repository.recordsFor(current)
            val rewards = rewards(current, records, now)
            _finishPreview.value = FinishPreview(
                summary = WorkoutStats.summarize(current.blocks, current.workout.startedAt, now),
                records = records,
                title = current.workout.title,
                startedAt = current.workout.startedAt,
                muscles = WorkoutStats.muscleSets(current.blocks),
                secondaryMuscles = WorkoutStats.secondaryMuscles(current.blocks),
                lastRoutineVolumeKg = repository.lastRoutineVolume(current),
                achievements = rewards.first,
                month = rewards.second,
                day = Instant.ofEpochMilli(current.workout.startedAt).atZone(ZoneId.systemDefault()).toLocalDate(),
                workoutId = current.workout.id,
                notes = current.workout.notes,
            )
        }
    }

    /** Achievements and this month so far, worked out from finished history as Progress does. */
    private suspend fun rewards(current: ActiveWorkout, records: List<PersonalRecord>, now: Long): Pair<List<Achievement>, MonthStats> {
        val workoutDao = db.workoutDao()
        val history = workoutDao.observeFinishedSummaries().first().map { WorkoutStart(it.id, it.startedAt, it.endedAt) }
        val historySets = workoutDao.observeProgressSets().first()
        val bodyWeights = db.bodyWeightDao().observeAll().first()
        return withContext(Dispatchers.Default) {
            val zone = ZoneId.systemDefault()
            val workout = WorkoutStart(current.workout.id, current.workout.startedAt, now)
            val sets = Achievements.progressSets(workout.workoutId, workout.startedAt, current.blocks)
            val achievements = Achievements.forWorkout(workout, sets, history, historySets, records, now, zone, bodyWeights)
            val month = Progress.month(
                (history + workout).map { it.startedAt },
                historySets + sets,
                Progress.monthOf(workout.startedAt, zone),
                zone,
            )
            achievements to month
        }
    }

    fun cancelFinish() {
        _finishPreview.value = null
    }

    fun finish(onSaved: () -> Unit) {
        val workout = active.value?.workout ?: return
        viewModelScope.launch {
            repository.finish(workout.id)
            AutoBackup.afterWorkoutSaved(getApplication())
            endSession()
            onSaved()
        }
    }

    /** Ticks entered unticked values (never untouched plans), then saves the workout. */
    fun completeFilledAndFinish(onSaved: () -> Unit) {
        val current = active.value ?: return
        viewModelScope.launch {
            repository.completeFilled(current.blocks, enteredOnly = true)
            repository.finish(current.workout.id)
            AutoBackup.afterWorkoutSaved(getApplication())
            endSession()
            onSaved()
        }
    }

    fun discard() {
        val workout = active.value?.workout ?: return
        viewModelScope.launch {
            repository.discard(workout.id)
            endSession()
        }
    }

    private fun endSession() {
        _finishPreview.value = null
        RestTimer.skip()
        WorkoutSession.info.value = null
        WorkoutSession.confirmedInThisProcess = false
        WorkoutService.stop(getApplication())
    }
}
