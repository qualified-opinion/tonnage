package com.janreins.tonnage

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.janreins.tonnage.data.local.AppDatabase
import com.janreins.tonnage.data.model.BodyWeight
import com.janreins.tonnage.data.model.Exercise
import com.janreins.tonnage.data.model.Workout
import com.janreins.tonnage.data.model.WorkoutExercise
import com.janreins.tonnage.data.model.WorkoutSet
import com.janreins.tonnage.data.repository.ActiveWorkout
import com.janreins.tonnage.domain.ExerciseBlock
import com.janreins.tonnage.ui.progress.BodyWeightCard
import com.janreins.tonnage.ui.state.MainTab
import com.janreins.tonnage.ui.theme.TonnageTheme
import com.janreins.tonnage.ui.workout.ActiveWorkoutScreen
import com.janreins.tonnage.ui.workout.WorkoutViewModel
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** Coming back to a screen shows it where it was left, not from the top. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class KeepPlaceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private lateinit var db: AppDatabase
    private lateinit var model: WorkoutViewModel
    private lateinit var activity: ActivityController<ComponentActivity>
    private lateinit var places: SaveableStateHolder

    /** True while another screen (an exercise's page, the exercise picker) covers the one under test. */
    private var covered by mutableStateOf(false)

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        val app = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.allowMainThreadQueries().build()
        model = WorkoutViewModel(app, db, { true }, {}, {})
        store.put("workout", model)
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    }

    @After fun tearDown() {
        activity.pause().stop().destroy()
        store.clear()
        dispatcher.scheduler.runCurrent()
        db.close()
        Dispatchers.resetMain()
    }

    private fun show(content: @Composable () -> Unit) {
        compose.runOnUiThread {
            activity.get().setContent {
                TonnageTheme(darkTheme = false) {
                    places = rememberSaveableStateHolder()
                    if (covered) Text("Another screen") else content()
                }
            }
        }
    }

    private fun coverAndComeBack(whileCovered: () -> Unit = {}) {
        compose.runOnUiThread { covered = true }
        compose.onNodeWithText("Another screen").assertIsDisplayed()
        compose.runOnUiThread { whileCovered(); covered = false }
        compose.waitForIdle()
    }

    /** Twelve exercises with one set each; the tenth is ticked, so it's folded to one line. */
    private fun workout(id: Long) = ActiveWorkout(
        Workout(id = id, title = "Workout $id", startedAt = 1),
        (1L..12L).map { n ->
            val rowId = id * 100 + n
            ExerciseBlock(
                WorkoutExercise(id = rowId, workoutId = id, exerciseId = "lift-$n", position = n.toInt(), restSeconds = 90),
                Exercise(id = "lift-$n", name = "Lift $n", category = "strength", equipment = "barbell", primaryMuscles = "chest"),
                listOf(WorkoutSet(id = rowId, workoutExerciseId = rowId, position = 0, weightKg = 100.0 + n, reps = 8, completed = n == 10L)),
            )
        },
    )

    @Test fun workoutKeepsItsPlaceAndOpenedExerciseButTheNextWorkoutStartsAtTheTop() {
        var active by mutableStateOf(workout(1))
        show {
            places.SaveableStateProvider("workout") {
                ActiveWorkoutScreen(active, emptyMap(), null, model, onAddExercise = {}, onOpenExercise = { covered = true }, modifier = Modifier)
            }
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Lift 10"))
        val weight = hasSetTextAction() and hasText("110")
        compose.onNode(weight).assertDoesNotExist()
        compose.onNodeWithText("Lift 10").performClick() // Opens the folded exercise again.
        compose.onNode(weight).assertExists()

        compose.onNodeWithText("Lift 10").performClick() // Opens the exercise's page.
        coverAndComeBack()
        compose.onNodeWithText("Lift 10").assertIsDisplayed()
        compose.onNode(weight).assertExists()

        coverAndComeBack { active = workout(2) }
        compose.onNodeWithText("Muscles this workout").assertIsDisplayed() // The card above the exercises.
        compose.onNodeWithText("Lift 10").assertDoesNotExist()
    }

    @Test fun tabsKeepTheirPlaceAcrossOtherTabsAndScreens() {
        var tab by mutableStateOf(MainTab.HISTORY)
        show {
            MainTabs(tab, onTabChange = { tab = it }, activeWorkout = null, rest = null, places = places) { shown, modifier ->
                LazyColumn(modifier) { items(60) { Text("${shown.label} row $it") } }
            }
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("History row 40"))
        compose.onNodeWithText("Progress").performClick()
        compose.onNodeWithText("Progress row 0").assertIsDisplayed()
        compose.onNodeWithText("History").performClick()
        compose.onNodeWithText("History row 40").assertIsDisplayed()

        coverAndComeBack()
        compose.onNodeWithText("History row 40").assertIsDisplayed()

        // Saving a workout forgets History's place, so the new workout is in view.
        coverAndComeBack { places.removeState(MainTab.HISTORY.name) }
        compose.onNodeWithText("History row 0").assertIsDisplayed()
    }

    @Test fun aBodyWeightLoggedWhileAwayShowsAsTheLatest() {
        val today = LocalDate.of(2026, 12, 24)
        val older = listOf(1L to 80.0, 2L to 79.0).map { (id, kg) -> BodyWeight(id = id, epochDay = today.minusDays(5 - id).toEpochDay(), weightKg = kg, createdAt = 1) }
        var entries by mutableStateOf(older)
        show { places.SaveableStateProvider("progress") { BodyWeightCard(entries, today) } }
        val olderPoint = hasText(": 79", substring = true)
        compose.onNode(olderPoint).assertDoesNotExist()
        coverAndComeBack { entries = older + BodyWeight(id = 3, epochDay = today.toEpochDay(), weightKg = 78.0, createdAt = 1) }
        compose.onNodeWithText("78 kg", substring = true).assertExists()
        compose.onNode(olderPoint).assertDoesNotExist()
    }
}
