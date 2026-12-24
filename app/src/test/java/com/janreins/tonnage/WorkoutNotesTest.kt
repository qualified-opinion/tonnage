package com.janreins.tonnage

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.janreins.tonnage.data.backup.BackupJson
import com.janreins.tonnage.data.backup.BackupRepository
import com.janreins.tonnage.data.local.AppDatabase
import com.janreins.tonnage.data.model.Exercise
import com.janreins.tonnage.data.model.WorkoutExercise
import com.janreins.tonnage.data.model.WorkoutSet
import com.janreins.tonnage.data.repository.WorkoutRepository
import com.janreins.tonnage.domain.ExerciseBlock
import com.janreins.tonnage.ui.theme.TonnageTheme
import com.janreins.tonnage.ui.workout.ExerciseCard
import com.janreins.tonnage.ui.workout.SetActions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class WorkoutNotesTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var db: AppDatabase
    private lateinit var activity: ActivityController<ComponentActivity>
    private val bench = Exercise(id = "bench", name = "Bench", category = "strength", equipment = "barbell", primaryMuscles = "chest")
    private var block by mutableStateOf(
        ExerciseBlock(
            WorkoutExercise(id = 1, workoutId = 1, exerciseId = "bench", position = 0, restSeconds = 90),
            bench,
            listOf(WorkoutSet(id = 1, workoutExerciseId = 1, position = 0)),
        ),
    )

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    }

    @After fun tearDown() {
        activity.pause().stop().destroy()
        db.close()
    }

    @Test fun notesSurviveFinishingAndABackup() = runTest {
        db.exerciseDao().insertAll(listOf(bench))
        val workouts = WorkoutRepository(db.workoutDao(), db.exerciseDao())
        val id = workouts.startEmpty()
        workouts.addExercises(id, listOf("bench"), 90)
        val open = workouts.observeActive().first()!!.blocks.single()
        workouts.setReps(open.sets.single().id, 5)
        workouts.setCompleted(open.sets.single().id, true)
        workouts.setNotes(id, "Slept badly \n")
        workouts.setExerciseNotes(open.workoutExercise.id, "Seat on 4\nPause at the bottom")
        workouts.finish(id)
        workouts.tidyEdited(id)

        val backups = BackupRepository(db)
        backups.restore(BackupJson.read(BackupJson.write(backups.export(90))))

        val saved = workouts.observeWorkout(workouts.observeHistory().first().single().id).first()!!
        assertEquals("Slept badly", saved.workout.notes)
        assertEquals("Seat on 4\nPause at the bottom", saved.blocks.single().workoutExercise.notes)
    }

    private fun show(onNotes: ((String) -> Unit)?) {
        val actions = SetActions({ _, _ -> }, { _, _ -> }, { _, _ -> }, { _, _ -> }, { _, _ -> }, {}, {})
        compose.runOnUiThread {
            activity.get().setContent {
                TonnageTheme(darkTheme = false) {
                    ExerciseCard(block, actions, onAddSet = {}, onRestChange = {}, onRemove = {}, onNotesChange = onNotes)
                }
            }
        }
    }

    @Test fun aNoteIsAddedFromTheMenuAndItsFieldStaysWhileCleared() {
        show { block = block.copy(workoutExercise = block.workoutExercise.copy(notes = it)) }
        val field = hasSetTextAction() and hasText("Note")
        compose.onNode(field).assertDoesNotExist()
        compose.onNodeWithContentDescription("Exercise options").performClick()
        compose.onNodeWithText("Add note").performClick()
        compose.onNode(field).performTextInput("Seat on 4")
        assertEquals("Seat on 4", block.workoutExercise.notes)
        compose.onNode(field).performTextClearance()
        assertEquals("", block.workoutExercise.notes)
        compose.onNode(field).assertExists()
    }

    @Test fun theRoutineEditorOffersNoNote() {
        show(null)
        compose.onNodeWithContentDescription("Exercise options").performClick()
        compose.onNodeWithText("Remove exercise").assertExists()
        compose.onNodeWithText("Add note").assertDoesNotExist()
    }
}
