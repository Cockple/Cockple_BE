# EXERCISE GUIDE

Apply parent guides first. This file only covers `domain/exercise/`.

## OVERVIEW
Exercise is the densest feature slice: scheduling, guests, participation, waiting lists, recommendations, map/calendar queries, and the largest integration/service tests.

## WHERE TO LOOK
| Task | Location | Notes |
|------|----------|-------|
| Read-heavy hotspot | `service/ExerciseQueryService.java` | calendar/detail/recommendation/building/map queries |
| Command internals | `service/command/internal/` | guest, lifecycle, participation subflows |
| DTO mapping | `presentation/mapper/{command,query}/` | use-case-specific request/response boundary mappers |
| HTTP surface | `presentation/controller/` | split by exercise use case; see ownership map below |
| Query result assembly | `service/support/assembler/` | domain entities to service result models |
| Roster event publishing | `service/support/publisher/` | game board roster change events shared by exercise command services |
| Error rules | `exception/ExerciseErrorCode.java` | started/past-time/permission constraints |
| Integration coverage | `src/test/java/umc/cockple/demo/domain/exercise/` | biggest test package in repo |

## CONTROLLER OWNERSHIP
| Controller | Owns |
|------------|------|
| `ExerciseLifecycleController` | exercise create/delete/update/detail/for-edit root resource endpoints |
| `ExerciseParticipationController` | participant join/cancel flows under `/api/exercises/{exerciseId}/participants` |
| `ExerciseGuestController` | guest invite/list/cancel flows under `/api/exercises/{exerciseId}/guests` |
| `ExerciseMyController` | member-centric exercise views: my exercises, my exercise calendar, my party exercises |
| `PartyExerciseController` | party-scoped exercise calendar under `/api/parties/{partyId}/exercises` |
| `ExerciseRecommendationController` | recommended exercises and recommended exercise calendar |
| `ExerciseMapController` | building exercise details and monthly building map endpoints |

## CONVENTIONS
- Time/date/location validation is centralized and reused through service methods and error codes.
- Join and guest invite are allowed until the end time (`isAlreadyEnded`); cancel and update are blocked from the start time (`isAlreadyStarted`).
- Exercise date and time are Korea local time. Compare them with `ExerciseClock.now()`, not `LocalDateTime.now()` (the server JVM runs in UTC).
- Participation logic distinguishes confirmed participants from waiting members/guests.
- Guest invitation rules depend on both party membership and exercise flags.
- Any command path that changes the participant count or the game board roster (join, guest invite, the three cancel flows, `updateExercise` capacity change) must take the exercise row lock first: call `ExerciseReader.findByIdForUpdateOrThrow` as the first read of the transaction. Reading anything earlier in the same transaction can pin a stale snapshot and defeat the lock.
- Keep the lock query on the exercise row alone (no join fetch), so party and level rows are not locked. If a flow also needs the game board lock (`GameBoardReader.readForUpdate`), take the exercise lock first.
- Mapping code should stay in the narrow use-case mapper that owns the flow.
- Keep all exercise HTTP controllers grouped in Swagger with `@Tag(name = "Exercise", description = "운동 관리 API")`.
- Controllers should return `ResponseEntity<BaseResponse<...>>` via `BaseResponse.of(...)`.
- Preserve existing public paths when lifting common `@RequestMapping` prefixes; class-level mapping changes should be route-compatible.
- Integration tests should mirror controller/use-case ownership, e.g. `ExerciseGuestIntegrationTest`, `ExerciseMyIntegrationTest`, `ExerciseMapIntegrationTest`.

## ANTI-PATTERNS
- Do not bypass `EXERCISE4xx` guardrails for past/start-state checks.
- Do not duplicate participant/waiting-list logic in controllers or tests.
- Do not add a participant-changing path that reads the exercise with `findByIdOrThrow`; the capacity check then races with concurrent joins and cancels.
- Do not spread unrelated conversions into an existing mapper without checking for a narrower use-case mapper first.
- Do not recreate a monolithic `ExerciseController`; add or adjust the focused controller that owns the endpoint family.
