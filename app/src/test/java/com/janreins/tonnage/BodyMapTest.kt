package com.janreins.tonnage

import androidx.compose.ui.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.janreins.tonnage.data.model.ExerciseOptions
import com.janreins.tonnage.ui.components.BodyMapArt
import com.janreins.tonnage.ui.components.PathStep
import com.janreins.tonnage.ui.components.SecondaryWorked
import com.janreins.tonnage.ui.components.ShapeKind
import com.janreins.tonnage.ui.components.bodyMapColor
import com.janreins.tonnage.ui.components.bodyMapDescription
import com.janreins.tonnage.ui.components.bodyMapMuscleColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BodyMapTest {

    private val art by lazy {
        val file = listOf("src/main/assets", "app/src/main/assets").map { File(it, BodyMapArt.ASSET_NAME) }.first { it.exists() }
        BodyMapArt.parse(file.readText())
    }

    @Test
    fun everyLibraryMuscleIsOnTheMap() {
        assertEquals(ExerciseOptions.muscles.toSet(), art.muscles)
    }

    @Test
    fun tapsFindTheMuscleUnderneath() {
        assertEquals("chest", art.front.muscleAt(357f, 256f))
        assertEquals("abdominals", art.front.muscleAt(293f, 502f))
        assertEquals("quadriceps", art.front.muscleAt(386f, 665f))
        assertEquals("biceps", art.front.muscleAt(446f, 317f))
        assertEquals("forearms", art.front.muscleAt(498f, 408f))
        assertEquals("adductors", art.front.muscleAt(305f, 611f))
        assertEquals("calves", art.front.muscleAt(366f, 929f))
        assertEquals("lower back", art.back.muscleAt(269f, 442f))
        assertEquals("lats", art.back.muscleAt(356f, 365f))
        assertEquals("middle back", art.back.muscleAt(393f, 251f))
        assertEquals("traps", art.back.muscleAt(355f, 211f))
        assertEquals("triceps", art.back.muscleAt(436f, 342f))
        assertEquals("glutes", art.back.muscleAt(349f, 540f))
        assertEquals("abductors", art.back.muscleAt(389f, 508f))
        assertEquals("hamstrings", art.back.muscleAt(216f, 711f))
        assertEquals("calves", art.back.muscleAt(366f, 873f))
        assertEquals("neck", art.back.muscleAt(329f, 123f))
    }

    @Test
    fun skinHandsFaceAndEmptySpaceAreNotMuscles() {
        assertNull(art.front.muscleAt(5f, 5f)) // empty space
        assertNull(art.front.muscleAt(293f, 60f)) // forehead
        assertNull(art.front.muscleAt(60f, 610f)) // hand
        assertNull(art.back.muscleAt(298f, 60f)) // back of the head
    }

    @Test
    fun tapsNameTheExactMuscle() {
        assertEquals("Front delts", art.front.regionAt(176f, 236f)?.part)
        assertEquals("Side delts", art.front.regionAt(430f, 214f)?.part)
        assertEquals("Rear delts", art.back.regionAt(176f, 236f)?.part)
        assertEquals("Inner quad (teardrop)", art.front.regionAt(329f, 706f)?.part)
        assertEquals("Triceps long head", art.back.regionAt(436f, 342f)?.part)
        assertEquals("shoulders", art.back.regionAt(176f, 236f)?.muscle)
    }

    @Test
    fun everyMuscleShapeHasAGroupAndAName() {
        (art.front.shapes + art.back.shapes).filter { it.kind == ShapeKind.MUSCLE }.forEach {
            assertTrue(it.muscle in ExerciseOptions.muscles && !it.part.isNullOrBlank())
        }
    }

    @Test
    fun shapesStayInsideTheFigure() {
        listOf(art.front, art.back).forEach { view ->
            assertTrue(view.shapes.size > 50)
            view.shapes.forEach { shape ->
                assertTrue(shape.left >= 0f && shape.right <= view.width && shape.top >= 0f && shape.bottom <= view.height)
            }
        }
    }

    @Test
    fun readsEveryPathCommandTheArtUses() {
        val steps = BodyMapArt.parsePath("M1 2H5V6L7 8C1 2 3 4 5.5-6Z")
        assertEquals(
            listOf(
                PathStep.MoveTo(1f, 2f),
                PathStep.LineTo(5f, 2f),
                PathStep.LineTo(5f, 6f),
                PathStep.LineTo(7f, 8f),
                PathStep.CubicTo(1f, 2f, 3f, 4f, 5.5f, -6f),
                PathStep.Close,
            ),
            steps,
        )
    }

    @Test
    fun shadeGrowsWithSets() {
        assertEquals(0f, BodyMapArt.shade(0, 10), 0f)
        assertEquals(1f, BodyMapArt.shade(10, 10), 0.0001f)
        assertEquals(1f, BodyMapArt.shade(14, 10), 0.0001f)
        assertTrue(BodyMapArt.shade(3, 10) in 0.01f..BodyMapArt.shade(6, 10))
    }

    @Test
    fun benchPressOnlyWorkoutShadesChestFullAndHelpersFaint() {
        val setsByMuscle = mapOf("chest" to 3)
        val secondary = setOf("shoulders", "triceps")
        val most = 3

        assertEquals(bodyMapColor(1f), bodyMapMuscleColor(setsByMuscle.getValue("chest"), most, secondary = false))
        assertEquals(SecondaryWorked, bodyMapMuscleColor(0, most, secondary = true))
        assertEquals(bodyMapColor(0f), bodyMapMuscleColor(0, most, secondary = false))
        listOf("shoulders", "triceps").forEach { muscle ->
            assertEquals(SecondaryWorked, bodyMapMuscleColor(setsByMuscle[muscle] ?: 0, most, muscle in secondary))
        }
        listOf("quadriceps", "abdominals", "lats", "biceps").forEach { muscle ->
            assertEquals(bodyMapColor(0f), bodyMapMuscleColor(setsByMuscle[muscle] ?: 0, most, muscle in secondary))
        }
    }

    @Test
    fun aMuscleThatIsBothMainAndHelperKeepsMainShading() {
        val most = 4
        val primary = bodyMapMuscleColor(sets = 2, most = most, secondary = false)
        val both = bodyMapMuscleColor(sets = 2, most = most, secondary = true)
        assertEquals(primary, both)
        assertEquals(bodyMapColor(BodyMapArt.shade(2, most)), both)
        assertNotEquals(SecondaryWorked, both)
    }

    @Test
    fun faintHelperTintIsVisibleAgainstUnworkedGreyAndMainShading() {
        val idle = bodyMapColor(0f)
        val lightMain = bodyMapColor(0.01f)
        assertNotEquals(idle, SecondaryWorked)
        assertNotEquals(lightMain, SecondaryWorked)
        assertTrue(channelDelta(idle, SecondaryWorked) >= 24)
        assertTrue(channelDelta(lightMain, SecondaryWorked) >= 16)
        // Same anatomy palette is used in both themes, so this contrast holds on light and dark.
        assertTrue(luminance(SecondaryWorked) > luminance(idle))
        assertTrue(luminance(lightMain) > luminance(SecondaryWorked) - 0.08f)
    }

    @Test
    fun talkBackNamesLightlyWorkedHelperMuscles() {
        val spoken = bodyMapDescription(
            "Body map of sets per muscle this workout: Chest 3 sets",
            mapOf("chest" to 3),
            setOf("triceps", "shoulders"),
        )
        assertEquals(
            "Body map of sets per muscle this workout: Chest 3 sets. Lightly worked: Shoulders, Triceps",
            spoken,
        )
        assertEquals(
            "Body map of sets per muscle: Chest 2 sets",
            bodyMapDescription("Body map of sets per muscle: Chest 2 sets", mapOf("chest" to 2, "shoulders" to 1), setOf("shoulders")),
        )
    }

    private fun channelDelta(a: Color, b: Color): Int {
        fun ch(c: Color) = listOf(c.red, c.green, c.blue).map { (it * 255f).toInt() }
        return ch(a).zip(ch(b)).maxOf { (x, y) -> abs(x - y) }
    }

    private fun luminance(color: Color): Float {
        fun lin(c: Float) = if (c <= 0.04045f) c / 12.92f else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
        return 0.2126f * lin(color.red) + 0.7152f * lin(color.green) + 0.0722f * lin(color.blue)
    }
}
