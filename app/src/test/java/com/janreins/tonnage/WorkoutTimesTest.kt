package com.janreins.tonnage

import com.janreins.tonnage.domain.WorkoutTimes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class WorkoutTimesTest {
    private val zone = ZoneId.of("Asia/Manila")
    private val minute = 60_000L
    private val start = ZonedDateTime.of(2026, 12, 20, 18, 30, 12, 0, zone).toInstant().toEpochMilli()
    private fun at(text: String) = ZonedDateTime.parse("$text+08:00").toInstant().toEpochMilli()

    @Test
    fun changingTheDateKeepsTheTimeAndTheOtherWayRound() {
        assertEquals(at("2026-12-01T18:30:12"), WorkoutTimes.startAt(start, zone, date = LocalDate.of(2026, 12, 1)))
        assertEquals(at("2026-12-20T07:05:00"), WorkoutTimes.startAt(start, zone, time = LocalTime.of(7, 5)))
        assertEquals(start, WorkoutTimes.startAt(start, zone))
    }

    @Test
    fun nothingCanBeInTheFuture() {
        val now = start + 90 * minute
        assertNull(WorkoutTimes.startProblem(start, 90 * minute, now))
        assertNotNull(WorkoutTimes.startProblem(start + 1, 90 * minute, now))
        assertNotNull(WorkoutTimes.startProblem(now + 1, 0, now))
        assertNotNull(WorkoutTimes.lengthProblem(start, 91 * minute, now))
    }

    @Test
    fun lengthIsAtLeastAMinuteAndAtMostADay() {
        val now = start + 3 * WorkoutTimes.MAX_LENGTH_MS
        assertNotNull(WorkoutTimes.lengthProblem(start, 0, now))
        assertNull(WorkoutTimes.lengthProblem(start, minute, now))
        assertNull(WorkoutTimes.lengthProblem(start, WorkoutTimes.MAX_LENGTH_MS, now))
        assertNotNull(WorkoutTimes.lengthProblem(start, WorkoutTimes.MAX_LENGTH_MS + minute, now))
        // A workout that ran for two days can still be moved to its real date.
        assertNull(WorkoutTimes.startProblem(start, 2 * WorkoutTimes.MAX_LENGTH_MS, now))
    }

    @Test
    fun suggestsTheLastTickedSetWhenFinishWasForgotten() {
        val end = start + 300 * minute
        assertEquals(53 * minute, WorkoutTimes.suggestedLength(start, end, listOf(start + 10 * minute, start + 52 * minute + 1)))
        // A set added while editing is ticked at the time of the edit, so it says nothing.
        assertEquals(52 * minute, WorkoutTimes.suggestedLength(start, end, listOf(start + 52 * minute, end + minute)))
        assertNull(WorkoutTimes.suggestedLength(start, start + 55 * minute, listOf(start + 52 * minute)))
        assertNull(WorkoutTimes.suggestedLength(start, end, listOf(end)))
        assertNull(WorkoutTimes.suggestedLength(start, end, emptyList()))
    }

    @Test
    fun lengthsReadInHoursAndMinutes() {
        assertEquals("45 min", WorkoutTimes.lengthText(45 * minute))
        assertEquals("1 h 5 min", WorkoutTimes.lengthText(65 * minute))
        assertEquals("2 h", WorkoutTimes.lengthText(120 * minute))
        assertEquals("0 min", WorkoutTimes.lengthText(0))
    }
}
