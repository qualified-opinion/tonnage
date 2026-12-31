package com.janreins.tonnage

import android.app.Application
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.janreins.tonnage.data.local.AppDatabase
import com.janreins.tonnage.data.model.Exercise
import com.janreins.tonnage.data.repository.WorkoutRepository
import com.janreins.tonnage.ui.history.HistoryViewModel
import com.janreins.tonnage.domain.PersonalRecord
import com.janreins.tonnage.domain.PrKind
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var workouts: WorkoutRepository
    private lateinit var model: HistoryViewModel
    private val store = ViewModelStore()

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences(HistoryViewModel.PREFS, android.content.Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        workouts = WorkoutRepository(db.workoutDao(), db.exerciseDao())
        model = HistoryViewModel(app, db)
        store.put("history", model)
    }

    @After fun tearDown() {
        store.clear()
        dispatcher.scheduler.runCurrent()
        db.close()
        Dispatchers.resetMain()
    }

    private suspend fun startWorkout(): Long {
        db.exerciseDao().insertAll(listOf("bench", "squat").map {
            Exercise(id = it, name = it, category = "strength", equipment = "barbell", primaryMuscles = "chest")
        })
        return workouts.startEmpty().also { workouts.addExercises(it, listOf("bench"), 90) }
    }

    private suspend fun openAndWait(id: Long) {
        val jobs = model.viewModelScope.coroutineContext[Job]!!.children.toSet()
        model.open(id)
        assertNull(model.openId.value) // Cleanup finishes before the details become editable.
        model.viewModelScope.coroutineContext[Job]!!.children.single { it !in jobs }.join()
        assertEquals(id, model.openId.value)
    }

    @Test fun openingFinishedWorkoutRecoversBlankRowsFromAnInterruptedEdit() = runTest {
        val id = startWorkout()
        val original = workouts.observeActive().first()!!.blocks.single().sets.single()
        workouts.setWeight(original.id, 60.0)
        workouts.setReps(original.id, 8)
        workouts.setCompleted(original.id, true)
        workouts.finish(id)
        val saved = db.workoutDao().getSet(original.id)
        workouts.addSet(original.workoutExerciseId, completed = true)
        val blank = db.workoutDao().getSets(original.workoutExerciseId).last()
        workouts.setWeight(blank.id, null)
        workouts.setReps(blank.id, null)
        workouts.addExercises(id, listOf("squat"), 90, completed = true)
        // These rows were committed before the previous process was killed without tapping Done.
        assertEquals(3, db.workoutDao().observeSetsForWorkout(id).first().size)
        openAndWait(id)
        assertEquals(listOf(saved), db.workoutDao().observeSetsForWorkout(id).first())
        assertEquals(listOf("bench"), db.workoutDao().getWorkoutExercises(id).map { it.exerciseId })
        assertEquals(1, workouts.observeHistory().first().single().setCount)
    }

    @Test fun openingAnActiveWorkoutDoesNotTidyItsBlankSets() = runTest {
        val id = startWorkout()
        val before = db.workoutDao().observeSetsForWorkout(id).first()
        openAndWait(id)
        assertEquals(before, db.workoutDao().observeSetsForWorkout(id).first())
        assertNull(db.workoutDao().getWorkout(id)!!.endedAt)
    }
    @Test fun closingWhileOpenIsPendingDoesNotReopenTheWorkout() = runTest {
        val id = startWorkout()
        model.open(id)
        model.close()
        dispatcher.scheduler.runCurrent()
        assertNull(model.openId.value)
    }

    @Test fun recordsPauseDuringEditingAndResumeWithTheLatestValuesAfterDone() = runTest {
        suspend fun finishBench(weight: Double): Long {
            val id = startWorkout()
            val set = workouts.observeActive().first()!!.blocks.single().sets.single()
            workouts.setWeight(set.id, weight)
            workouts.setReps(set.id, 5)
            workouts.setCompleted(set.id, true)
            workouts.finish(id)
            return id
        }
        finishBench(50.0)
        val id = finishBench(60.0)
        openAndWait(id)
        val emissions = mutableListOf<Map<Long, List<PersonalRecord>>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.records.collect { emissions += it } }
        model.records.first { it[id]?.any { r -> r.kind == PrKind.HEAVIEST_WEIGHT && r.value == 60.0 } == true }
        model.startEditing()
        model.records.first { it.isEmpty() }
        val count = emissions.size
        val set = db.workoutDao().observeSetsForWorkout(id).first().single()
        listOf(61.0, 62.0, 65.0).forEach { workouts.setWeight(set.id, it) }
        dispatcher.scheduler.runCurrent()
        assertEquals(count, emissions.size)
        model.finishEditing()
        val updated = model.records.first { it[id]?.any { r -> r.kind == PrKind.HEAVIEST_WEIGHT && r.value == 65.0 } == true }
        assertEquals(50.0, updated.getValue(id).single { it.kind == PrKind.HEAVIEST_WEIGHT }.previous, 0.0)
    }

    private suspend fun joinNewJobs(action: () -> Unit) {
        val jobs = model.viewModelScope.coroutineContext[Job]!!.children.toSet()
        action()
        model.viewModelScope.coroutineContext[Job]!!.children.filter { it !in jobs }.toList().forEach { it.join() }
    }

    @Test fun aPastWorkoutOpensForEditingAndIsKeptOnceItHasASet() = runTest {
        startWorkout() // A workout in progress stays as it is.
        joinNewJobs { model.logPast() }
        val id = model.openId.value!!
        assertTrue(model.editing.value)
        joinNewJobs { model.addExercises(listOf("bench")) }
        val set = db.workoutDao().observeSetsForWorkout(id).first().single()
        joinNewJobs { model.setReps(set, 8) }
        joinNewJobs { model.finishEditing() }
        assertEquals(id, model.openId.value)
        assertEquals(listOf(id), workouts.observeHistory().first().map { it.id })
        assertTrue(workouts.getActive() != null)
    }

    @Test fun aPastWorkoutLeftEmptyIsNotKept() = runTest {
        joinNewJobs { model.logPast() }
        joinNewJobs { model.finishEditing() }
        assertNull(model.openId.value)
        assertEquals(0, workouts.observeHistory().first().size)
        joinNewJobs { model.logPast() }
        joinNewJobs { model.close() }
        assertEquals(0, workouts.observeHistory().first().size)
    }

    @Test fun anEmptyPastWorkoutIsRemovedAfterProcessDeath() = runTest {
        joinNewJobs { model.logPast() }
        val id = model.openId.value!!
        assertEquals(id, db.workoutDao().getWorkout(id)!!.id)
        val prefs = app.getSharedPreferences(HistoryViewModel.PREFS, android.content.Context.MODE_PRIVATE)
        assertEquals(id, prefs.getLong(HistoryViewModel.KEY_NEW_PAST, -1L))
        store.clear()
        dispatcher.scheduler.runCurrent()
        model = HistoryViewModel(app, db)
        store.put("history", model)
        model.awaitStartup()
        assertNull(db.workoutDao().getWorkout(id))
        assertEquals(0, workouts.observeHistory().first().size)
    }

    @Test fun aPastWorkoutWithExercisesIsKeptAfterProcessDeath() = runTest {
        startWorkout()
        joinNewJobs { model.logPast() }
        val id = model.openId.value!!
        joinNewJobs { model.addExercises(listOf("bench")) }
        val set = db.workoutDao().observeSetsForWorkout(id).first().single()
        joinNewJobs { model.setReps(set, 8) }
        store.clear()
        dispatcher.scheduler.runCurrent()
        model = HistoryViewModel(app, db)
        store.put("history", model)
        model.awaitStartup()
        assertEquals(id, db.workoutDao().getWorkout(id)!!.id)
        assertEquals(listOf("bench"), db.workoutDao().getWorkoutExercises(id).map { it.exerciseId })
        assertTrue(workouts.observeHistory().first().any { it.id == id })
    }

    @Test fun aPastWorkoutWithOnlyABlankExerciseIsRemovedAfterProcessDeath() = runTest {
        startWorkout()
        joinNewJobs { model.logPast() }
        val id = model.openId.value!!
        joinNewJobs { model.addExercises(listOf("bench")) }
        store.clear()
        dispatcher.scheduler.runCurrent()
        model = HistoryViewModel(app, db)
        store.put("history", model)
        model.awaitStartup()
        assertNull(db.workoutDao().getWorkout(id))
        assertTrue(workouts.observeHistory().first().none { it.id == id })
    }

    @Test fun deletingAPastWorkoutClearsTheSavedNewPastId() = runTest {
        joinNewJobs { model.logPast() }
        val prefs = app.getSharedPreferences(HistoryViewModel.PREFS, android.content.Context.MODE_PRIVATE)
        joinNewJobs { model.delete() }
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(-1L, prefs.getLong(HistoryViewModel.KEY_NEW_PAST, -1L))
    }

    @Test fun anOlderWorkoutEmptiedInEditModeIsStillThere() = runTest {
        val id = startWorkout()
        val set = workouts.observeActive().first()!!.blocks.single().sets.single()
        workouts.setReps(set.id, 8)
        workouts.setCompleted(set.id, true)
        workouts.finish(id)
        openAndWait(id)
        model.startEditing()
        workouts.setReps(set.id, null)
        joinNewJobs { model.finishEditing() }
        assertEquals(id, model.openId.value)
        assertEquals(listOf(id), workouts.observeHistory().first().map { it.id })
    }

}
