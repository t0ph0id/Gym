package com.gym.app

import com.gym.app.ui.summary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.descriptors.elementNames

class WorkoutsTest {
    private val source = Workout(
        id = "old",
        planId = "plan1",
        name = "Push day",
        gymId = "home",
        exercises = listOf(
            WorkoutExercise("a", "Leg press", 4, 8, gymId = "oerlikon", brand = "gym80", oneSide = true),
            WorkoutExercise("b", "Bench press", 3, 10),
        ),
        startedAt = 1,
        finishedAt = 2,
        warmUp = Circuit(listOf("Exercise bike", "Arm circles"), rounds = 1),
        mobility = Circuit(listOf("Child's pose", "Foam roll: calves"), rounds = 3),
    )

    private fun repeat(gymId: String, gym: GymLocation?): Workout {
        var n = 0
        return repeatOf(source, "new", gymId, gym, now = 99) { "id${n++}" }
    }

    @Test
    fun copiesExercisesWithFreshIds() {
        val w = repeat("home", GymLocation("home", "Evo Wiedikon", listOf("Technogym", "gym80")))
        assertEquals("new", w.id)
        assertEquals("Push day", w.name)
        assertEquals("plan1", w.planId)
        assertEquals(listOf("Leg press", "Bench press"), w.exercises.map { it.name })
        assertTrue(w.exercises.none { it.id == "a" || it.id == "b" })
        assertEquals(4, w.exercises[0].targetSets)
        assertEquals(true, w.exercises[0].oneSide)
        assertEquals("gym80", w.exercises[0].brand)
        assertEquals(99, w.startedAt)
        assertNull(w.finishedAt)
    }

    @Test
    fun dropsPerExerciseGymAndBrandsTheGymDoesntHave() {
        val w = repeat("oerlikon", GymLocation("oerlikon", "Evo Oerlikon", listOf("Technogym", "Hammer Strength")))
        assertEquals("oerlikon", w.gymId)
        assertNull(w.exercises[0].gymId)
        assertNull(w.exercises[0].brand, "gym80 isn't at Oerlikon")
    }

    @Test
    fun repeatKeepsWarmUpAndMobility() {
        val w = repeat("home", GymLocation("home", "Evo Wiedikon"))
        assertTrue(w.warmUp.isEmpty && w.mobility.isEmpty, "warm-up and cool-down are whatever's free on the day")
    }
}

class FormattingTest {
    @Test
    fun setsAreSingularOrPlural() {
        assertEquals("1 set", com.gym.app.ui.setsLabel(1))
        assertEquals("3 sets", com.gym.app.ui.setsLabel(3))
        assertEquals("0 sets", com.gym.app.ui.setsLabel(0))
    }

    @Test
    fun volumeUsesSwissThousandsSeparator() {
        assertEquals("232 kg", com.gym.app.ui.formatVolume(232.0))
        assertEquals("1'480 kg", com.gym.app.ui.formatVolume(1480.0))
        assertEquals("12'345 kg", com.gym.app.ui.formatVolume(12345.6))
    }
}

class FirestoreShapeTest {
    @Test
    fun arrayUnionMapHasExactlyTheSerializedFields() {
        // Exercises added with arrayUnion are written as raw maps; if a field were missing or
        // misnamed, reading the workout back would silently lose it.
        val mapKeys = WorkoutExercise("a", "Leg press", 3, 10, "gym", "gym80", true).toFirestoreMap().keys
        val serialKeys = WorkoutExercise.serializer().descriptor.elementNames.toSet()
        assertEquals(serialKeys, mapKeys)
    }

}

class JustMeTest {
    private val pair = listOf("me", "partner")

    @Test
    fun oldWorkoutsWithNoPeopleAreForBoth() {
        val w = Workout(id = "w")
        assertEquals(pair, w.peopleIn(pair))
        assertEquals(true, w.includes("partner"))
        assertEquals(false, w.isSolo)
    }

    @Test
    fun justMeWorkoutHasOnlyThatPerson() {
        val mine = Workout(id = "w", people = listOf("me"))
        assertEquals(listOf("me"), mine.peopleIn(pair))
        assertEquals(false, mine.includes("partner"))
        // My partner's own workout, seen from my phone.
        val theirs = Workout(id = "v", people = listOf("partner"))
        assertEquals(listOf("partner"), theirs.peopleIn(pair))
        assertEquals(false, theirs.includes("me"))
    }

    @Test
    fun repeatKeepsWhoChoseToTrain() {
        var n = 0
        val source = Workout(id = "w", name = "Legs", exercises = listOf(WorkoutExercise("e", "Squat")))
        val solo = repeatOf(source, "new", "home", null, 1L, listOf("me")) { "id${n++}" }
        assertEquals(listOf("me"), solo.people)
        assertEquals(emptyList(), repeatOf(source, "new2", "home", null, 1L) { "id${n++}" }.people)
    }
}

class CircuitMinutesTest {
    private val c = Circuit(listOf("Elliptical", "Leg swings"), rounds = 2)

    @Test
    fun minutesAreKeyedByNameAndTotalled() {
        val timed = c.withMinutes("Elliptical", 10)
        assertEquals(10, timed.minutesFor("elliptical"))
        assertEquals(20, timed.totalMinutes)
        assertEquals(null, timed.withMinutes("Elliptical", null).minutesFor("Elliptical"))
    }

    @Test
    fun removingAMoveDropsItsMinutes() {
        val removed = c.withMinutes("Elliptical", 10).without(0)
        assertEquals(listOf("Leg swings"), removed.exercises)
        assertEquals(emptyMap(), removed.minutes)
    }

    @Test
    fun renameMovesMinutes() {
        val w = Workout(warmUp = Circuit(listOf("My bike")).withMinutes("My bike", 8))
        assertEquals(8, w.renamed("My bike", "Air bike")!!.warmUp.minutesFor("Air bike"))
    }
}

class HealthFiguresTest {
    private val stats = HealthStats(kcal = 48, avgBpm = 132, maxBpm = 150)

    @Test
    fun pickedSessionKeepsFiguresAndTypingDropsThem() {
        val c = Circuit(listOf("Elliptical")).withMinutes("Elliptical", 5, stats)
        assertEquals(stats, c.healthFor("Elliptical"))
        assertEquals("48 kcal · avg 132 bpm", c.healthFor("Elliptical")!!.label())
        assertEquals("48 kcal · avg 132 bpm · max 150", stats.label(withMax = true))
        val typed = c.withMinutes("Elliptical", 7)
        assertEquals(7, typed.minutesFor("Elliptical"))
        assertNull(typed.healthFor("Elliptical"))
        assertTrue(c.without(0).health.isEmpty())
    }

    @Test
    fun visitStretchesToNearbyWatchSessions() {
        val min = 60_000L
        val warmUp = HealthSession("Elliptical", start = 0, end = 5 * min, source = null)
        val morningRun = HealthSession("Run", start = -300 * min, end = -270 * min, source = null)
        val coolDown = HealthSession("Rowing", start = 70 * min, end = 75 * min, source = null)
        // Workout started in the app 10 min after the warm-up began, finished at 65 min.
        assertEquals(0L..75 * min, visitRange(10 * min, 65 * min, listOf(warmUp, morningRun, coolDown)))
        assertEquals(10 * min..65 * min, visitRange(10 * min, 65 * min, emptyList()))
    }
}

class WatchCaloriesTest {
    private val min = 60_000L
    private fun perMinute(origin: String, fromMin: Int, toMin: Int, kcal: Double) =
        (fromMin until toMin).map { EnergySample(origin, it * min, (it + 1) * min, kcal) }

    @Test
    fun addsUpRecordsInsideTheWindowCountingPartsOfEdgeRecords() {
        val samples = perMinute("health", 0, 10, 9.0)
        assertEquals(45.0, watchCalories(samples, 0, 5 * min))
        assertEquals(9.0, watchCalories(samples, 30_000, 90_000)) // half of two minutes
        assertEquals(null, watchCalories(samples, 20 * min, 25 * min))
    }

    @Test
    fun appsWritingTheSameMinutesArentCountedTwice() {
        val samples = perMinute("fit", 0, 5, 1.0) + perMinute("health", 0, 5, 9.0)
        assertEquals(45.0, watchCalories(samples, 0, 5 * min))
        assertEquals(5.0, watchCalories(samples, 0, 5 * min, prefer = "fit"))
        assertEquals(45.0, watchCalories(samples, 0, 5 * min, prefer = "strava")) // has none
    }
}

class CardioMatchTest {
    private val min = 60_000L
    private fun session(kind: String?, from: Int, to: Int, kcal: Int = 40) =
        HealthSession(kind ?: "Strength training", from * min, to * min, "Fitbit", HealthStats(kcal = kcal, avgBpm = 130), cardio = kind)
    private fun tick(at: Int) = WorkoutSet(id = "s$at", done = true, updatedAt = at * min)
    private val workout = Workout(
        startedAt = 0,
        finishedAt = 70 * min,
        warmUp = Circuit(listOf("Elliptical", "Rowing machine")),
        mobility = Circuit(listOf("Stair master")),
    )
    private val sets = listOf(tick(15), tick(40), tick(60))

    @Test
    fun fillsMovesByKindWithWarmUpBeforeTheWeightsAndCoolDownAfter() {
        val m = matchCardio(
            workout, sets,
            listOf(session("Elliptical", -6, -1, 47), session("Rowing machine", 0, 5, 44), session(null, 10, 62), session("Stair climber", 63, 73)),
            now = 80 * min,
        )
        assertEquals(
            listOf(Triple(true, "Elliptical", 5), Triple(true, "Rowing machine", 5), Triple(false, "Stair master", 10)),
            m.fills.map { Triple(it.warmUp, it.move, it.session.minutes) },
        )
        assertTrue(m.extras.isEmpty())
    }

    @Test
    fun movesWithMinutesAreLeftAloneAndUnknownCardioIsOffered() {
        val done = workout.copy(warmUp = workout.warmUp.withMinutes("Elliptical", 10))
        val m = matchCardio(done, sets, listOf(session("Elliptical", -6, -1), session("Exercise bike", 62, 70)), now = 80 * min)
        assertTrue(m.fills.isEmpty())
        assertEquals(listOf(false to "Exercise bike"), m.extras.map { it.warmUp to it.session.cardio })
        // Waved away: not offered again.
        assertTrue(matchCardio(done, sets, listOf(session("Exercise bike", 62, 70)), 80 * min, dismissed = setOf(62 * min)).extras.isEmpty())
    }

    @Test
    fun aSessionFillsTheOtherSectionWhenOnlyThatHasTheMove() {
        // Rowing at the end, but rowing is only in the warm-up.
        val m = matchCardio(workout, sets, listOf(session("Rowing machine", 62, 67)), now = 80 * min)
        assertEquals(listOf(true to "Rowing machine"), m.fills.map { it.warmUp to it.move })
    }

    @Test
    fun aWalkDuringTheWorkoutIsATreadmillWalk() {
        fun walk(from: Int, to: Int) = session(null, from, to).copy(title = "Walk", walk = true)
        // To the gym, cooling down (offered), and home again.
        val m = matchCardio(workout, sets, listOf(walk(-20, -5), walk(62, 69), walk(75, 90)), now = 95 * min)
        assertTrue(m.fills.isEmpty())
        assertEquals(listOf(Triple(false, "Treadmill walk", 7)), m.extras.map { Triple(it.warmUp, it.session.cardio, it.session.minutes) })
        // 25 Dec 2026: warm-up on the stairs, 11 min on the treadmill, then left before tapping Finish.
        val christmas = Workout(startedAt = 0, finishedAt = 94 * min, warmUp = Circuit(listOf("Stair climber")).withMinutes("Stair climber", 10))
        val left = matchCardio(christmas, listOf(tick(1), tick(56)), listOf(walk(57, 68), walk(82, 99), walk(361, 411)), now = 840 * min)
        assertEquals(listOf(Triple(false, "Treadmill walk", 11)), left.extras.map { Triple(it.warmUp, it.session.cardio, it.session.minutes) })
        // A treadmill move waiting for its minutes is filled instead.
        val planned = workout.copy(mobility = Circuit(listOf("Treadmill")))
        assertEquals(listOf(false to "Treadmill"), matchCardio(planned, sets, listOf(walk(62, 69)), 80 * min).fills.map { it.warmUp to it.move })
        // Other sessions without a machine stay out.
        assertTrue(matchCardio(workout, sets, listOf(session(null, 62, 69)), 80 * min).extras.isEmpty())
    }

    // ---- your days ----

    private val day = 86_400_000L
    private val utc = kotlinx.datetime.TimeZone.UTC
    private val now = 20 * day + 12 * 3_600_000L // day 20, noon UTC

    private fun done(name: String, onDay: Int, people: List<String> = emptyList(), vararg exercises: String) = Workout(
        id = "$name-$onDay", name = name, startedAt = onDay * day + 10 * 3_600_000L, finishedAt = onDay * day + 11 * 3_600_000L,
        exercises = (exercises.ifEmpty { arrayOf("Lat pulldown") }).mapIndexed { i, n -> WorkoutExercise(id = "e$i", name = n) }, people = people,
    )

    @Test
    fun yourDaysMatchesSpellingsAndStartsFromTheLastTime() {
        val days = yourDays(
            listOf(
                done("Back and biceps", 8, emptyList(), "Lat pulldown"),
                done("Back & Biceps", 19, emptyList(), "Seated cable row", "Cable curl"),
                done("Chest/triceps", 6),
                done("Chest & Triceps", 11),
                done("Shoulders", 10),
            ),
            "me", now, utc,
        )
        assertEquals(listOf("Shoulders", "Chest & Triceps", "Back & Biceps"), days.map { it.name }, "longest ago first")
        assertEquals(listOf(10, 9, 1), days.map { it.daysAgo })
        val back = days.last()
        assertEquals(2, back.times)
        assertEquals(listOf("Seated cable row", "Cable curl"), back.last.exercises.map { it.name })
    }

    @Test
    fun yourDaysLeavesOutOthersRunningAndUnnamedWorkouts() {
        val days = yourDays(
            listOf(
                done("Legs", 15, people = listOf("partner")), // their Just me workout
                done("Workout", 14),                          // never named
                done("Cardio", 13).copy(exercises = emptyList()),
                done("Shoulders", 12).copy(finishedAt = null), // still running
                done("Legs & Glutes", 18, people = listOf("me")),
            ),
            "me", now, utc,
        )
        assertEquals(listOf("Legs & Glutes"), days.map { it.name })
    }

    @Test
    fun daysAgoReadsNaturally() {
        assertEquals(listOf("today", "yesterday", "9 days ago"), listOf(0, 1, 9).map(::daysAgoLabel))
        assertEquals(dayKey("Legs / Shoulders"), dayKey("shoulders & legs"))
    }

    @Test
    fun aDayStartsFromTheLastTimeAtTheChosenGym() {
        val oerlikon = done("Legs", 5, emptyList(), "Leg press", "Hip adduction machine").copy(gymId = "oerlikon")
        val wiedikon = done("Legs", 12, emptyList(), "Belt squat", "Smith squat").copy(gymId = "wiedikon")
        val legs = yourDays(listOf(oerlikon, wiedikon), "me", now, utc).single()
        assertEquals(wiedikon, legs.last)
        assertEquals(oerlikon, legs.sourceFor("oerlikon"))
        assertEquals(wiedikon, legs.sourceFor("wiedikon"))
        assertEquals(wiedikon, legs.sourceFor("new-gym"), "never there: the last time anywhere")
    }
}
