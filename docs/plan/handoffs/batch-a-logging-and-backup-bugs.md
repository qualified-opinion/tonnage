# Batch A: logging and backup bug fixes

Approved by Jan in Coding, 31 Dec 2026 11:42 PM Manila ("yes go ahead on A & C").

## What Jan gets
Backups always restore, even after you delete an unused exercise. Backspace clears a time properly. Using a suggested weight then "Tick them and save" keeps every set. A half-entered past workout doesn't linger if the app closes. Saved workouts aren't touched.

Risk flags: restore rules change, so old backups must still restore. No database change. No release.

## Repo and branch
qualified-opinion/tonnage, `fix/logging-and-backup-bugs` from `97b1ad2eb41884f9449eb81c655fc59f2f401eba`.

## Scope
1. Hevy mapping orphan: deleting a custom exercise (`ExerciseDao.kt:31-38`) also deletes `hevy_mappings` rows pointing at it (`HevyMapping.kt:7-11`); export (`BackupRepository.kt:57`) drops mappings whose exercise is gone; restore (`BackupRepository.kt:85-88`) tolerates a dangling mapping but still rejects a missing exercise used by a workout or routine.
2. Backspace from `1:30` can reach empty (`SetInput.kt:46-51`, `Format.kt:54`); a trailing colon is a partial edit.
3. Progression hint + "Tick them and save" keeps all hint-filled sets (`Progression.kt:53-58`, `WorkoutRepository.kt:207-211,238-247`, `WorkoutStats.kt:22-28`, `WorkoutDao.kt:227-231`), without logging an untouched routine plan.
4. Empty "log a past workout" left by process death is cleaned up (`WorkoutRepository.kt:269-271`, `HistoryViewModel.kt:61-70,98-108`).
5. Number formatting thread-safe (`Format.kt:13-15`).
6. Optional, file-write only: automatic backup replaces the day's file without deleting the good copy first (`AutoBackup.kt:144-147`).
7. Refresh `docs/plan/ROADMAP.md` status (feature roadmap 2 is built; add Batch A and C rows).

## Out of scope
Room version bump, release, Play Store, new features.

## Acceptance criteria
- Test: Hevy import, delete its workouts, delete the exercise, export, restore succeeds. A backup that already has the dangling mapping also restores.
- Backspace from `1:30` reaches an empty cell; typing `130` still means 1:30.
- Hint + "Tick them and save" keeps all 3 sets; an untouched routine plan is still not logged.
- Empty past workout removed after process death; a past workout with exercises is kept.
- Formatting safe from main and background threads.
- All tests pass (344+), lint 0 errors, `app/schemas` unchanged.

## Risks
Loosening restore must not accept a backup pointing at a truly missing exercise used by a workout. No destructive migration.

## Engine
Nightshift builds with Grok Build. Kiln reviews with Antigravity CLI (Gemini).
