package com.janreins.tonnage.domain

import com.janreins.tonnage.data.model.RoutineExercise
import com.janreins.tonnage.data.model.RoutineSet

/** One exercise of a premade routine: [sets] sets of [reps] reps, or of [seconds] for a timed hold. */
data class PremadeExercise(
    val exerciseId: String,
    val sets: Int,
    val restSeconds: Int,
    val reps: Int? = null,
    val seconds: Int? = null,
) {
    /** "4 × 6" or "3 × 45 sec". */
    val target: String get() = if (seconds != null) "$sets × $seconds sec" else "$sets × $reps"
}

data class PremadeRoutine(val name: String, val exercises: List<PremadeExercise>) {
    /** What the routine is saved as. Weights stay blank: they're the lifter's own to fill in. */
    fun toEntities(): List<Pair<RoutineExercise, List<RoutineSet>>> = exercises.mapIndexed { index, exercise ->
        RoutineExercise(
            routineId = 0,
            exerciseId = exercise.exerciseId,
            position = index,
            restSeconds = exercise.restSeconds,
        ) to List(exercise.sets) { set ->
            RoutineSet(routineExerciseId = 0, position = set, reps = exercise.reps, durationSec = exercise.seconds)
        }
    }
}

data class PremadePlan(
    val id: String,
    val name: String,
    /** How often, in a few words, e.g. "3 or 6 days a week". */
    val schedule: String,
    val about: String,
    val routines: List<PremadeRoutine>,
)

/**
 * Ready-made plans to add from the Workout tab. They live in the app, not the database: adding one
 * copies it into an ordinary routine. Exercise ids are free-exercise-db ids (PremadeRoutinesTest
 * checks each one is in the library), and routine names are unique across plans.
 */
object PremadeRoutines {
    private fun lift(id: String, sets: Int, reps: Int, rest: Int) = PremadeExercise(id, sets, rest, reps = reps)
    private fun hold(id: String, sets: Int, seconds: Int, rest: Int) = PremadeExercise(id, sets, rest, seconds = seconds)

    val plans: List<PremadePlan> = listOf(
        PremadePlan(
            id = "push-pull-legs",
            name = "Push / Pull / Legs",
            schedule = "3 or 6 days a week",
            about = "Pressing muscles one day, pulling muscles the next, then legs. Go through it once a week, or twice if you train 6 days.",
            routines = listOf(
                PremadeRoutine(
                    "Push",
                    listOf(
                        lift("Barbell_Bench_Press_-_Medium_Grip", 4, 6, 180),
                        lift("Dumbbell_Shoulder_Press", 3, 10, 120),
                        lift("Incline_Dumbbell_Press", 3, 10, 120),
                        lift("Side_Lateral_Raise", 3, 15, 60),
                        lift("Triceps_Pushdown", 3, 12, 60),
                    ),
                ),
                PremadeRoutine(
                    "Pull",
                    listOf(
                        lift("Bent_Over_Barbell_Row", 4, 8, 150),
                        lift("Wide-Grip_Lat_Pulldown", 3, 10, 120),
                        lift("Seated_Cable_Rows", 3, 10, 120),
                        lift("Face_Pull", 3, 15, 60),
                        lift("Barbell_Curl", 3, 10, 90),
                    ),
                ),
                PremadeRoutine(
                    "Legs",
                    listOf(
                        lift("Barbell_Squat", 4, 6, 180),
                        lift("Romanian_Deadlift", 3, 8, 150),
                        lift("Leg_Press", 3, 10, 120),
                        lift("Lying_Leg_Curls", 3, 12, 90),
                        lift("Standing_Calf_Raises", 4, 12, 60),
                    ),
                ),
            ),
        ),
        PremadePlan(
            id = "upper-lower",
            name = "Upper / Lower",
            schedule = "4 days a week",
            about = "Two upper-body days and two leg days, so every muscle is trained twice a week.",
            routines = listOf(
                PremadeRoutine(
                    "Upper A",
                    listOf(
                        lift("Barbell_Bench_Press_-_Medium_Grip", 4, 6, 180),
                        lift("Bent_Over_Barbell_Row", 4, 6, 180),
                        lift("Dumbbell_Shoulder_Press", 3, 10, 120),
                        lift("Wide-Grip_Lat_Pulldown", 3, 10, 120),
                        lift("Dumbbell_Bicep_Curl", 3, 12, 60),
                        lift("Triceps_Pushdown", 3, 12, 60),
                    ),
                ),
                PremadeRoutine(
                    "Lower A",
                    listOf(
                        lift("Barbell_Squat", 4, 6, 180),
                        lift("Romanian_Deadlift", 3, 8, 150),
                        lift("Leg_Extensions", 3, 12, 90),
                        lift("Standing_Calf_Raises", 4, 12, 60),
                        hold("Plank", 3, 45, 60),
                    ),
                ),
                PremadeRoutine(
                    "Upper B",
                    listOf(
                        lift("Standing_Military_Press", 4, 6, 180),
                        lift("Pullups", 3, 8, 150),
                        lift("Incline_Dumbbell_Press", 3, 10, 120),
                        lift("Seated_Cable_Rows", 3, 10, 120),
                        lift("Hammer_Curls", 3, 12, 60),
                        lift("Cable_Rope_Overhead_Triceps_Extension", 3, 12, 60),
                    ),
                ),
                PremadeRoutine(
                    "Lower B",
                    listOf(
                        lift("Barbell_Deadlift", 3, 5, 180),
                        lift("Split_Squat_with_Dumbbells", 3, 10, 120),
                        lift("Seated_Leg_Curl", 3, 12, 90),
                        lift("Seated_Calf_Raise", 4, 15, 60),
                        lift("Hanging_Leg_Raise", 3, 10, 60),
                    ),
                ),
            ),
        ),
        PremadePlan(
            id = "5x5",
            name = "5×5 Strength",
            schedule = "3 days a week",
            about = "A few big barbell lifts, done heavy. Alternate the two workouts: A, B, A one week, then B, A, B.",
            routines = listOf(
                PremadeRoutine(
                    "5×5 A",
                    listOf(
                        lift("Barbell_Squat", 5, 5, 180),
                        lift("Barbell_Bench_Press_-_Medium_Grip", 5, 5, 180),
                        lift("Bent_Over_Barbell_Row", 5, 5, 180),
                    ),
                ),
                PremadeRoutine(
                    "5×5 B",
                    listOf(
                        lift("Barbell_Squat", 5, 5, 180),
                        lift("Standing_Military_Press", 5, 5, 180),
                        lift("Barbell_Deadlift", 1, 5, 180),
                    ),
                ),
            ),
        ),
        PremadePlan(
            id = "dumbbell-full-body",
            name = "Dumbbell Full Body",
            schedule = "2 or 3 days a week",
            about = "The whole body each time, with only dumbbells and an adjustable bench. Alternate the two workouts.",
            routines = listOf(
                PremadeRoutine(
                    "Dumbbell A",
                    listOf(
                        lift("Dumbbell_Squat", 3, 10, 120),
                        lift("Dumbbell_Bench_Press", 3, 10, 120),
                        lift("One-Arm_Dumbbell_Row", 3, 10, 90),
                        lift("Dumbbell_Shoulder_Press", 3, 10, 90),
                        lift("Dumbbell_Bicep_Curl", 3, 12, 60),
                        hold("Plank", 3, 45, 60),
                    ),
                ),
                PremadeRoutine(
                    "Dumbbell B",
                    listOf(
                        lift("Stiff-Legged_Dumbbell_Deadlift", 3, 10, 120),
                        lift("Incline_Dumbbell_Press", 3, 10, 120),
                        lift("Dumbbell_Lunges", 3, 10, 90),
                        lift("Bent_Over_Two-Dumbbell_Row", 3, 10, 90),
                        lift("Side_Lateral_Raise", 3, 15, 60),
                        lift("Lying_Dumbbell_Tricep_Extension", 3, 12, 60),
                    ),
                ),
            ),
        ),
    )

    /** [name], or "name (2)", "name (3)"… when [taken] already has it (ignoring capitals). */
    fun freeName(name: String, taken: Collection<String>): String {
        val used = taken.mapTo(HashSet()) { it.trim().lowercase() }
        return generateSequence(1) { it + 1 }
            .map { if (it == 1) name else "$name ($it)" }
            .first { it.lowercase() !in used }
    }
}
