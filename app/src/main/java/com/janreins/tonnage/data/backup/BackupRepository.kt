package com.janreins.tonnage.data.backup

import androidx.room.withTransaction
import com.janreins.tonnage.data.settings.SettingsStore
import com.janreins.tonnage.data.settings.ThemeMode
import com.janreins.tonnage.data.local.AppDatabase
import com.janreins.tonnage.data.model.RoutineContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Restoring would delete the workout being logged, so it has to be finished or discarded first. */
class WorkoutInProgressException : Exception("Finish or discard the workout in progress before restoring a backup.")

class BackupRepository(
    private val db: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.importDao()

    /**
     * A backup file's contents and bytes, encoded off the main thread. The manual and the
     * automatic backup both write exactly this, so the two files can never differ.
     */
    suspend fun exportFile(
        settings: SettingsStore,
        encode: (BackupContents) -> ByteArray = { BackupJson.encode(it) },
    ): Pair<BackupContents, ByteArray> {
        val contents = export(settings.defaultRestSeconds.value, settings.themeMode.value, settings.hevyImportZone)
        return contents to withContext(Dispatchers.IO) { encode(contents) }
    }

    /** Reads everything worth keeping. The workout in progress, if any, isn't included. */
    suspend fun export(
        defaultRestSeconds: Int,
        themeMode: ThemeMode? = null,
        hevyImportZone: String? = null,
    ): BackupContents = db.withTransaction {
        val exercisesByWorkout = dao.allWorkoutExercises().groupBy { it.workoutId }
        val setsByExercise = dao.allWorkoutSets().groupBy { it.workoutExerciseId }
        val routineExercises = dao.allRoutineExercises().groupBy { it.routineId }
        val routineSets = dao.allRoutineSets().groupBy { it.routineExerciseId }
        BackupContents(
            exportedAt = now(),
            defaultRestSeconds = defaultRestSeconds,
            themeMode = themeMode,
            hevyImportZone = hevyImportZone,
            customExercises = dao.customExercises(),
            workouts = dao.finishedWorkouts().map { workout ->
                BackupWorkout(
                    workout,
                    exercisesByWorkout[workout.id].orEmpty().map { it to setsByExercise[it.id].orEmpty() },
                )
            },
            routines = dao.allRoutines().map { routine ->
                RoutineContents(routine, routineExercises[routine.id].orEmpty().map { it to routineSets[it.id].orEmpty() })
            },
            hevyMappings = run {
                val exerciseIds = dao.allExercises().map { it.id }.toSet()
                dao.mappings().filter { it.exerciseId in exerciseIds }
            },
            bodyWeights = db.bodyWeightDao().all(),
        )
    }

    /**
     * Replaces workouts, routines, custom exercises, remembered Hevy matches and (from a
     * version 2 file) body weights with the backup's, in one transaction: if anything fails,
     * nothing changes. [beforeReplace] runs once the backup has passed every check and before
     * anything is deleted; if it fails, the restore does too.
     */
    suspend fun restore(contents: BackupContents, beforeReplace: suspend () -> Unit = {}) = db.withTransaction {
        if (db.workoutDao().getActive() != null) throw WorkoutInProgressException()
        // Routines and custom exercises keep their ids on restore (workouts and sets are
        // renumbered), so a repeated or clashing id would fail halfway on a database constraint.
        val customIds = contents.customExercises.map { it.id }.toSet()
        if (customIds.size != contents.customExercises.size) {
            throw BackupFormatException("The file has two custom exercises with the same id. Nothing was changed.")
        }
        val routineIds = contents.routines.map { it.routine.id }
        if (routineIds.toSet().size != routineIds.size) {
            throw BackupFormatException("The file has two routines with the same id. Nothing was changed.")
        }
        val builtInIds = dao.allExercises().filterNot { it.isCustom }.map { it.id }.toSet()
        if (customIds.any { it in builtInIds }) {
            throw BackupFormatException("A custom exercise in the file has the same id as a built-in one. Nothing was changed.")
        }
        val availableIds = builtInIds + customIds
        val referencedIds = contents.workouts.flatMap { w -> w.exercises.map { it.first.exerciseId } } +
            contents.routines.flatMap { r -> r.exercises.map { it.first.exerciseId } }
        if (referencedIds.any { it !in availableIds }) throw BackupFormatException()
        // A leftover Hevy match whose exercise is gone is dropped; a workout or routine that
        // points at a missing exercise still rejects the file.
        val hevyMappings = contents.hevyMappings.filter { it.exerciseId in availableIds }
        val bodyWeights = contents.bodyWeights
        if (bodyWeights != null && bodyWeights.map { it.epochDay }.toSet().size != bodyWeights.size) {
            throw BackupFormatException(BackupJson.DUPLICATE_BODY_WEIGHT)
        }

        beforeReplace()
        dao.deleteAllWorkouts()
        dao.deleteAllRoutines()
        dao.deleteAllMappings()
        dao.deleteCustomExercises()

        if (contents.customExercises.isNotEmpty()) dao.insertExercises(contents.customExercises)
        val routineDao = db.routineDao()
        contents.routines.forEach { routine ->
            // Keep routine ids so workouts stay linked to the routine they came from.
            val id = dao.insertRoutine(routine.routine)
            routineDao.replaceContents(id, routine.exercises)
        }
        // Deleted routines still have historical workout references. Reserve those ids too,
        // keeping the links intact without letting a future routine inherit unrelated history.
        val highestRoutineId = (contents.routines.map { it.routine.id } + contents.workouts.mapNotNull { it.workout.routineId })
            .maxOrNull() ?: 0L
        val sql = db.openHelper.writableDatabase
        sql.execSQL("UPDATE sqlite_sequence SET seq = MAX(seq, ?) WHERE name = 'routines'", arrayOf(highestRoutineId))
        sql.execSQL(
            "INSERT INTO sqlite_sequence(name, seq) SELECT 'routines', ? WHERE NOT EXISTS (SELECT 1 FROM sqlite_sequence WHERE name = 'routines')",
            arrayOf(highestRoutineId),
        )
        val workoutDao = db.workoutDao()
        contents.workouts.forEach { workoutDao.insertWorkoutWithContents(it.workout.copy(id = 0), it.exercises) }
        if (hevyMappings.isNotEmpty()) dao.saveMappings(hevyMappings)
        // An old (version 1) file has no body weights, so the ones on the phone stay.
        if (bodyWeights != null) {
            db.bodyWeightDao().deleteAll()
            db.bodyWeightDao().insertAll(bodyWeights.map { it.copy(id = 0) })
        }
    }
}
