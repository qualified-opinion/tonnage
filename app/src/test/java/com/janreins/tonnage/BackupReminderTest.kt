package com.janreins.tonnage

import com.janreins.tonnage.domain.BackupReminder
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupReminderTest {
    private val now = 1_800_000_000_000L
    private fun daysAgo(days: Int) = now - days * 24 * 60 * 60 * 1000L

    private fun due(auto: Boolean = false, workout: Long? = daysAgo(1), backup: Long? = null, snoozed: Long? = null) =
        BackupReminder.isDue(auto, workout, backup, snoozed, now)

    @Test
    fun remindsWhenNothingWasEverBackedUp() = assertTrue(due())

    @Test
    fun staysQuietWithAutomaticBackupOnOrNoWorkouts() {
        assertFalse(due(auto = true))
        assertFalse(due(workout = null))
    }

    @Test
    fun remindsOnlyWhenTheBackupIsOldAndMissesAWorkout() {
        assertFalse(due(backup = daysAgo(13), workout = daysAgo(1)))
        assertTrue(due(backup = daysAgo(14), workout = daysAgo(1)))
        assertFalse(due(backup = daysAgo(20), workout = daysAgo(21)))
    }

    @Test
    fun notNowKeepsItAwayForAWeek() {
        assertFalse(due(snoozed = now))
        assertFalse(due(snoozed = daysAgo(6)))
        assertTrue(due(snoozed = daysAgo(7)))
        assertTrue("A snooze from the future must not silence it", due(snoozed = daysAgo(-30)))
    }
}
