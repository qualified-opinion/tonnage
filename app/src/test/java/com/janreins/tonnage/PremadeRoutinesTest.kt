package com.janreins.tonnage

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.janreins.tonnage.data.local.AppDatabase
import com.janreins.tonnage.data.local.ExerciseSeed
import com.janreins.tonnage.data.model.TrackingType
import com.janreins.tonnage.data.repository.RoutineRepository
import com.janreins.tonnage.data.settings.SettingsStore
import com.janreins.tonnage.domain.PremadeRoutine
import com.janreins.tonnage.domain.PremadeRoutines
import com.janreins.tonnage.ui.routines.PremadeRoutinesScreen
import com.janreins.tonnage.ui.routines.RoutinesViewModel
import com.janreins.tonnage.ui.theme.TonnageTheme
import kotlinx.coroutines.Dispatchers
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

private fun library() = ApplicationProvider.getApplicationContext<Application>().assets.open(ExerciseSeed.ASSET_NAME)
    .bufferedReader().use { ExerciseSeed.parse(it.readText()) }.associateBy { it.id }

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PremadeRoutinesTest {
    private val all = PremadeRoutines.plans.flatMap { it.routines }
    private val pushPullLegs = PremadeRoutines.plans.first().routines
    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var routines: RoutineRepository

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.allowMainThreadQueries().build()
        routines = RoutineRepository(db.routineDao(), db.exerciseDao())
    }

    @After fun tearDown() = db.close()

    private suspend fun names() = db.routineDao().observeRoutines().first().map { it.name }

    @Test fun everyPremadeExerciseIsInTheLibraryAndPlannedTheWayItIsLogged() {
        val library = library()
        all.forEach { routine ->
            assertEquals(routine.name, routine.exercises.size, routine.exercises.map { it.exerciseId }.toSet().size)
            routine.exercises.forEach {
                val exercise = library[it.exerciseId]
                assertTrue("${it.exerciseId} is not in the library", exercise != null)
                val timed = exercise!!.trackingType == TrackingType.DURATION
                assertEquals(it.exerciseId, timed, it.seconds != null)
                assertEquals(it.exerciseId, timed, it.reps == null)
                assertTrue(it.exerciseId, it.sets in 1..5 && it.restSeconds in SettingsStore.REST_OPTIONS)
            }
        }
        assertEquals(all.size, all.map { it.name }.toSet().size)
    }

    @Test fun addingKeepsExistingRoutinesAndNumbersATakenName() = runTest {
        val mine = routines.save(0, "push", pushPullLegs[1].toEntities())
        val before = routines.load(mine)

        routines.addPremade(pushPullLegs)

        assertEquals(listOf("push", "Push (2)", "Pull", "Legs"), names())
        assertEquals(before, routines.load(mine))
        val added = db.routineDao().observeRoutines().first()[1]
        val contents = routines.load(added.id)!!.exercises
        assertEquals(pushPullLegs[0].exercises.map { it.exerciseId }, contents.map { it.first.exerciseId })
        assertEquals(180, contents[0].first.restSeconds)
        assertEquals(listOf(6, 6, 6, 6), contents[0].second.map { it.reps })
        contents.flatMap { it.second }.forEach { assertNull(it.weightKg) }
    }

    @Test fun aSecondTapDoesNotAddTwiceUntilTheListIsOpenedAgain() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val store = ViewModelStore()
        try {
            val model = RoutinesViewModel(app, SavedStateHandle(), db).also { store.put("routines", it) }
            model.addPremade(pushPullLegs.take(1))
            model.addPremade(pushPullLegs)
            testScheduler.runCurrent()
            assertEquals(listOf("Push", "Pull", "Legs"), names())
            assertEquals(setOf("Push", "Pull", "Legs"), model.addedPremade.value)

            model.closePremade()
            model.addPremade(pushPullLegs.take(1))
            testScheduler.runCurrent()
            assertEquals(listOf("Push", "Pull", "Legs", "Push (2)"), names())
        } finally {
            store.clear()
            testScheduler.runCurrent()
            Dispatchers.resetMain()
        }
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PremadeRoutinesScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun openAPlanSeeItsExercisesAndAddOne() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val added = mutableStateOf(emptySet<String>())
        val opened = mutableListOf<String>()
        var closed = false
        val library = library()
        val onAdd = { new: List<PremadeRoutine> -> added.value += new.map { it.name } }
        compose.runOnUiThread {
            activity.get().setContent {
                TonnageTheme(darkTheme = false) {
                    PremadeRoutinesScreen(library, listOf("Push"), added.value, onAdd, { opened += it }, { closed = true })
                }
            }
        }

        compose.onNodeWithText("Push / Pull / Legs").performClick()
        compose.onNodeWithText("Add all 3 routines").assertIsEnabled()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Barbell Bench Press - Medium Grip"))
        compose.onNodeWithText("Barbell Bench Press - Medium Grip").performScrollTo().performClick()
        assertEquals(listOf("Barbell_Bench_Press_-_Medium_Grip"), opened)
        compose.onNodeWithText("this one is added as \"Push (2)\"", substring = true).assertExists()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Add Push"))
        compose.onNodeWithText("Add Push").performScrollTo().performClick()
        assertEquals(setOf("Push"), added.value)
        compose.onNodeWithText("Added to your routines").assertIsNotEnabled()

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Upper / Lower").assertExists()
        assertTrue(!closed)
        compose.onNodeWithContentDescription("Back").performClick()
        assertTrue(closed)
        activity.pause().stop().destroy()
    }
}
