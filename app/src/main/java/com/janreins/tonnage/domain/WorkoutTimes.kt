package com.janreins.tonnage.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The rules for changing when a finished workout was and how long it took. */
object WorkoutTimes {
    private const val MINUTE_MS = 60_000L
    const val MAX_LENGTH_MS = 24 * 60 * MINUTE_MS

    /** A forgotten Finish shows as this much time after the last ticked set. */
    private const val FORGOTTEN_AFTER_MS = 10 * MINUTE_MS

    /** What a workout logged afterwards starts with, until it's changed. */
    const val DEFAULT_LENGTH_MS = 60 * MINUTE_MS

    /** [startedAt] on another [date] and/or at another [time] in [zone]. */
    fun startAt(startedAt: Long, zone: ZoneId, date: LocalDate? = null, time: LocalTime? = null): Long {
        val old = Instant.ofEpochMilli(startedAt).atZone(zone)
        return (date ?: old.toLocalDate()).atTime(time ?: old.toLocalTime()).atZone(zone).toInstant().toEpochMilli()
    }

    /** Why a workout can't start at [startedAt] with its present length, or null when it can. */
    fun startProblem(startedAt: Long, lengthMs: Long, now: Long): String? = when {
        startedAt > now -> "That's in the future. If it was another day, change the date first."
        startedAt + lengthMs > now -> "It would end in the future. Make the workout shorter first."
        else -> null
    }

    /** Why a workout started at [startedAt] can't take [lengthMs], or null when it can. */
    fun lengthProblem(startedAt: Long, lengthMs: Long, now: Long): String? = when {
        lengthMs < MINUTE_MS -> "Enter at least 1 minute."
        lengthMs > MAX_LENGTH_MS -> "The most is 24 hours."
        startedAt + lengthMs > now -> "It would end in the future."
        else -> null
    }

    /**
     * The length up to the last ticked set, in whole minutes, when the workout ran on well after
     * it (Finish was pressed late); null when there's nothing to suggest. [tickedAt] outside the
     * workout is left out: sets added while editing are ticked at the time of the edit.
     */
    fun suggestedLength(startedAt: Long, endedAt: Long, tickedAt: List<Long>): Long? {
        val last = tickedAt.filter { it in (startedAt + 1)..endedAt }.maxOrNull() ?: return null
        if (endedAt - last < FORGOTTEN_AFTER_MS) return null
        return (last - startedAt + MINUTE_MS - 1) / MINUTE_MS * MINUTE_MS
    }

    /** "1 h 5 min", "45 min", "2 h", for a length in whole minutes. */
    fun lengthText(lengthMs: Long): String {
        val minutes = (lengthMs + MINUTE_MS - 1) / MINUTE_MS
        return listOfNotNull(
            "${minutes / 60} h".takeIf { minutes >= 60 },
            "${minutes % 60} min".takeIf { minutes % 60 > 0 || minutes < 60 },
        ).joinToString(" ")
    }
}
