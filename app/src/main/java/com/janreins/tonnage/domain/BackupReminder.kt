package com.janreins.tonnage.domain

/** When History reminds you to back up: only while automatic backup is off. */
object BackupReminder {
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    /** A backup older than this, with workouts finished since, is worth a reminder. */
    const val AFTER_MS = 14 * DAY_MS

    /** How long "Not now" keeps the reminder away. */
    const val SNOOZE_MS = 7 * DAY_MS

    fun isDue(autoBackupOn: Boolean, lastWorkoutAt: Long?, lastBackupAt: Long?, snoozedAt: Long?, now: Long): Boolean {
        if (autoBackupOn || lastWorkoutAt == null) return false
        // A snooze from the future (the phone's clock was wrong) doesn't count.
        if (snoozedAt != null && now - snoozedAt in 0 until SNOOZE_MS) return false
        return lastBackupAt == null || (now - lastBackupAt >= AFTER_MS && lastWorkoutAt > lastBackupAt)
    }
}
