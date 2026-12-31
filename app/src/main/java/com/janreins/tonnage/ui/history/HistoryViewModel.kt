package com.janreins.tonnage.ui.history

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.janreins.tonnage.data.backup.AutoBackup
import com.janreins.tonnage.data.local.AppDatabase
import com.janreins.tonnage.data.model.SetType
import com.janreins.tonnage.data.model.WorkoutSet
import com.janreins.tonnage.data.model.WorkoutSummary
import com.janreins.tonnage.data.repository.ActiveWorkout
import com.janreins.tonnage.data.repository.WorkoutRepository
import com.janreins.tonnage.data.settings.SettingsStore
import com.janreins.tonnage.domain.ExerciseBlock
import com.janreins.tonnage.domain.PersonalRecord
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The history list, plus the finished workout that's open (to view or edit). */
class HistoryViewModel @JvmOverloads constructor(
    application: Application,
    private val db: AppDatabase = AppDatabase.getInstance(application),
) : AndroidViewModel(application) {
    private val repository = WorkoutRepository(db.workoutDao(), db.exerciseDao())
    private val settings = SettingsStore.get(application)
    private val prefs = application.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    /** Captured before any new log-past in this process, so cleanup cannot delete a workout just created. */
    private val abandonedPastId = prefs.getLong(KEY_NEW_PAST, -1L).takeIf { it > 0L }

    val workouts: StateFlow<List<WorkoutSummary>?> = repository.observeHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Exercise names per finished workout, shown on the history cards and used by its search. */
    val exerciseNames: StateFlow<Map<Long, List<String>>> = repository.observeHistoryExerciseNames()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _editing = MutableStateFlow(false)
    val editing: StateFlow<Boolean> = _editing.asStateFlow()

    /** Records are paused during editing and stop immediately when neither history screen is visible. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val records: StateFlow<Map<Long, List<PersonalRecord>>> = _editing
        .flatMapLatest { editing -> if (editing) flowOf(emptyMap()) else repository.observeRecords() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), emptyMap())

    private val _openId = MutableStateFlow<Long?>(null)
    val openId: StateFlow<Long?> = _openId.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val opened: StateFlow<ActiveWorkout?> = _openId
        .flatMapLatest { id -> id?.let { repository.observeWorkout(it) } ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var openJob: Job? = null

    /** The workout [logPast] made, until Done: left without exercises, it isn't kept. */
    private var newPastId: Long? = prefs.getLong(KEY_NEW_PAST, -1L).takeIf { it > 0L }

    private val cleanupJob = viewModelScope.launch { discardAbandonedPastWorkout() }

    /** Lets tests wait until a leftover empty past workout has been removed. */
    internal suspend fun awaitStartup() {
        cleanupJob.join()
    }

    /**
     * After process death the in-memory [newPastId] is gone, so an empty "log a past workout"
     * would otherwise stay in History. A past workout that already has exercises is kept.
     */
    private suspend fun discardAbandonedPastWorkout() {
        val id = abandonedPastId ?: return
        val workout = db.workoutDao().getWorkout(id)
        if (workout?.endedAt != null) {
            repository.tidyEdited(id)
            if (db.workoutDao().getWorkoutExercises(id).isEmpty()) repository.discard(id)
        }
        if (prefs.getLong(KEY_NEW_PAST, -1L) == id) prefs.edit { remove(KEY_NEW_PAST) }
        if (newPastId == id) newPastId = null
    }

    fun open(workoutId: Long) {
        openJob?.cancel()
        _editing.value = false
        _openId.value = null
        openJob = viewModelScope.launch {
            cleanupJob.join()
            // Recover blank edit-mode rows left behind if the app was killed before Done.
            if (db.workoutDao().getWorkout(workoutId)?.endedAt != null) repository.tidyEdited(workoutId)
            _openId.value = workoutId
        }
    }

    /** Adds a workout done without the phone and opens it to fill in. */
    fun logPast() {
        openJob?.cancel()
        _editing.value = false
        _openId.value = null
        openJob = viewModelScope.launch {
            cleanupJob.join()
            val id = repository.logPast()
            newPastId = id
            prefs.edit { putLong(KEY_NEW_PAST, id) }
            _editing.value = true
            _openId.value = id
        }
    }

    fun close() {
        openJob?.cancel()
        if (_editing.value) finishEditing()
        _openId.value = null
    }

    fun startEditing() {
        _editing.value = true
    }

    fun finishEditing() {
        val id = _openId.value ?: return
        val isNew = id == newPastId
        newPastId = null
        prefs.edit { remove(KEY_NEW_PAST) }
        _editing.value = false
        viewModelScope.launch {
            repository.tidyEdited(id)
            if (isNew && db.workoutDao().getWorkoutExercises(id).isEmpty()) {
                if (_openId.value == id) _openId.value = null
                repository.discard(id)
            }
            AutoBackup.afterChange(getApplication())
        }
    }

    fun delete() {
        openJob?.cancel()
        val id = _openId.value ?: return
        if (id == newPastId) {
            newPastId = null
            prefs.edit { remove(KEY_NEW_PAST) }
        }
        _editing.value = false
        _openId.value = null
        viewModelScope.launch {
            repository.discard(id)
            AutoBackup.afterChange(getApplication())
        }
    }

    // Editing a finished workout writes straight to the database, as logging does.

    fun rename(title: String) {
        val id = _openId.value ?: return
        viewModelScope.launch {
            repository.rename(id, title)
            AutoBackup.afterChange(getApplication())
        }
    }

    fun setStart(startedAt: Long) {
        val id = _openId.value ?: return
        viewModelScope.launch {
            repository.setStart(id, startedAt)
            AutoBackup.afterChange(getApplication())
        }
    }

    fun setLength(lengthMs: Long) {
        val id = _openId.value ?: return
        viewModelScope.launch {
            repository.setLength(id, lengthMs)
            AutoBackup.afterChange(getApplication())
        }
    }

    fun addExercises(exerciseIds: List<String>) {
        val id = _openId.value ?: return
        if (exerciseIds.isEmpty()) return
        viewModelScope.launch {
            repository.addExercises(id, exerciseIds, settings.defaultRestSeconds.value, completed = true)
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

    fun setRest(block: ExerciseBlock, seconds: Int) {
        viewModelScope.launch { repository.setRest(block.workoutExercise.id, seconds) }
    }

    fun addSet(block: ExerciseBlock) {
        viewModelScope.launch { repository.addSet(block.workoutExercise.id, completed = true) }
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

    fun setNotes(notes: String) {
        val id = _openId.value ?: return
        viewModelScope.launch { repository.setNotes(id, notes) }
    }

    fun setExerciseNotes(block: ExerciseBlock, notes: String) {
        viewModelScope.launch { repository.setExerciseNotes(block.workoutExercise.id, notes) }
    }

    companion object {
        internal const val PREFS = "history"
        internal const val KEY_NEW_PAST = "new_past_id"
    }
}
