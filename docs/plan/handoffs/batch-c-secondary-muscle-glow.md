# Batch C: secondary muscles glow on the body map

Approved by Jan in Coding, 31 Dec 2026 11:42 PM Manila ("yes go ahead on A & C"). Replaces the earlier optional Batch B.

## What Jan gets
On the live workout map, the finish screen and the Progress map, the muscles an exercise mainly works light up as now, and the helper muscles glow faintly (bench press: chest full, shoulders and triceps a soft tint). Set counts per muscle stay main-muscles only, so your numbers don't change.

Risk flags: none for saved data. No database change, no release. Custom and Hevy-imported exercises have no muscles saved, so they still won't light up.

## Repo and branch
qualified-opinion/tonnage, `feat/secondary-muscle-glow` from main after Batch A merges.

## Scope
- `ui/components/BodyMap.kt:117`: optional secondary-muscle set; a muscle that is only secondary is shaded at a fixed faint level; main shading always wins.
- Pass secondary muscles from `ui/workout/LiveMuscleMap.kt:93`, `ui/workout/FinishRewards.kt:135`, `ui/progress/ProgressScreen.kt:310`. Progress set rows get `secondaryMuscles` in their query (no schema change).
- Map content description mentions lightly worked muscles.

## Out of scope
Changing set counts or muscle lists, editing custom exercises, release.

## Acceptance criteria
- Workout with only bench press: chest fully shaded, shoulders and triceps faint, all else unshaded.
- A muscle both main and secondary in one workout shows main shading.
- Muscle set counts on finish and Progress unchanged (test).
- Faint tint visible in light and dark themes.
- All tests pass, lint 0 errors, `app/schemas` unchanged.

## Engine
Nightshift builds with Grok Build. Kiln reviews with Antigravity CLI (Gemini).
