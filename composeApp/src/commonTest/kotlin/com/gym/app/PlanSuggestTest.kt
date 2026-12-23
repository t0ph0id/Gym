package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanSuggestTest {
    private val day = 86_400_000L
    private val now = 1_795_003_200_000L
    private var ids = 0
    private fun id() = "id${ids++}"

    private fun point(uid: String, exercise: String, sets: Int, daysAgo: Int, workout: String = "w$daysAgo") = ProgressPoint(
        id = "$workout$uid$exercise", workoutId = workout, uid = uid, exercise = exercise,
        exerciseKey = exerciseKey(exercise), at = now - daysAgo * day, sets = sets,
    )

    // Chris trains legs, chest and shoulders; nothing for back, biceps, glutes, triceps or core.
    private val history = listOf(
        point("chris", "Smith squat", 4, 2),
        point("chris", "Leg press", 3, 2),
        point("chris", "Chest press machine", 3, 1),
        point("chris", "Shoulder press machine", 3, 1),
        point("chris", "Triceps pushdown", 2, 1),
        point("chris", "Lat pulldown", 3, 100), // long ago, outside the 8 weeks
        point("tester", "Lat pulldown", 4, 3),
        point("tester", "Dumbbell curl", 3, 3),
    )

    @Test
    fun noHistoryGivesNoSuggestion() {
        assertNull(suggestPlan(emptyList(), listOf("chris"), now))
        assertNull(suggestPlan(history, listOf("nobody"), now))
    }

    @Test
    fun focusesOnTheLeastTrainedMusclesNeverTrainedFirst() {
        val s = suggestPlan(history, listOf("chris"), now, makeId = ::id)!!
        // Biceps and Core were never trained; Back was, but long ago, so it comes after them. Glutes
        // aren't untouched: squats and leg presses count half a set for them (3.5).
        assertEquals(listOf(Muscle.Biceps, Muscle.Core, Muscle.Back), s.focus)
        assertEquals(3.5, s.loads.first { it.muscle == Muscle.Glutes }.sets)
        assertEquals("Back, Biceps & Core", s.plan.name)
        assertEquals(6, s.plan.exercises.size)
        assertEquals(2, s.workouts)
        // Ordered big muscles first: back, then biceps, then core.
        val muscles = s.plan.exercises.map { targetOf(it.name)!!.region }
        assertEquals(listOf(Muscle.Back, Muscle.Back, Muscle.Biceps, Muscle.Biceps, Muscle.Core, Muscle.Core), muscles)
    }

    @Test
    fun picksExercisesYouAlreadyDoAndYourUsualEquipment() {
        // Wide enough to reach glutes, which squats and leg presses already count half sets for.
        val s = suggestPlan(history, listOf("chris"), now, focusCount = 7, makeId = ::id)!!
        // Back's two exercises go to two different parts: its main ones (upper back, lats) before lower back.
        val back = s.plan.exercises.filter { targetOf(it.name)!!.region == Muscle.Back }.map { targetOf(it.name) }
        assertEquals(listOf(Target.UpperBack, Target.Lats), back)
        // Within a part, exercises done before come first.
        val rowed = suggestPlan(history + point("chris", "Seated cable row", 3, 105), listOf("chris"), now, focusCount = 4, makeId = ::id)!!
        assertEquals("Seated cable row", rowed.plan.exercises.first { targetOf(it.name) == Target.UpperBack }.name)
        // Chris mostly uses machines, so the other glute exercise is a machine one.
        val glutes = s.plan.exercises.filter { targetOf(it.name)!!.region == Muscle.Glutes }.map { Catalog.find(it.name)!!.equipment }
        assertTrue(Equipment.Machine in glutes)
    }

    @Test
    fun bothOfUsCountsWhoeverTrainedEachMuscleLeast() {
        val s = suggestPlan(history, listOf("chris", "tester"), now, makeId = ::id)!!
        // Tester's back sets don't cover Chris, who hasn't done back in 8 weeks. Glutes and core
        // were never trained by anyone, then back (trained longest ago of the 0-set muscles that
        // aren't resting).
        assertEquals(listOf(Muscle.Glutes, Muscle.Core, Muscle.Back), s.focus)
        val back = s.loads.first { it.muscle == Muscle.Back }
        assertEquals(0.0, back.sets)
        assertEquals("chris", back.lowest)
        // Legs: Chris did 7 sets, Tester none, so it counts as Tester's 0.
        val legs = s.loads.first { it.muscle == Muscle.Legs }
        assertEquals(0.0, legs.sets)
        assertEquals("tester", legs.lowest)
        // One person: no "lowest".
        assertNull(suggestPlan(history, listOf("chris"), now, makeId = ::id)!!.loads.first().lowest)
    }

    @Test
    fun oneHeavyPartnerDoesNotHideTheOthersGap() {
        // Chris trained chest a lot, Tester never; everything else both did equally.
        val even = listOf("Leg press", "Lat pulldown", "Hip thrust machine", "Shoulder press machine",
            "Triceps pushdown", "Dumbbell curl", "Crunch").flatMap { ex ->
            listOf(point("chris", ex, 6, 20, "e"), point("tester", ex, 6, 20, "e"))
        }
        val pts = even + point("chris", "Chest press machine", 20, 15, "c")
        val s = suggestPlan(pts, listOf("chris", "tester"), now, focusCount = 1, makeId = ::id)!!
        assertEquals(listOf(Muscle.Chest), s.focus)
        assertEquals("tester", s.loads.first { it.muscle == Muscle.Chest }.lowest)
    }

    @Test
    fun usesSetsRepsAndWarmUpGiven() {
        val warm = Circuit(listOf("Elliptical"), minutes = mapOf("elliptical" to 5), health = mapOf("elliptical" to HealthStats(kcal = 47)))
        val s = suggestPlan(history, listOf("chris"), now, sets = 4, reps = 12, warmUp = warm, makeId = ::id)!!
        assertTrue(s.plan.exercises.all { it.sets == 4 && it.reps == 12 })
        assertEquals(5, s.plan.warmUp.minutesFor("Elliptical"))
        assertTrue(s.plan.warmUp.health.isEmpty())
    }

    @Test
    fun otherExercisesRotatesTheChoice() {
        val a = suggestPlan(history, listOf("chris"), now, makeId = ::id)!!.plan.exercises.map { it.name }
        val b = suggestPlan(history, listOf("chris"), now, variant = 1, makeId = ::id)!!.plan.exercises.map { it.name }
        assertNotEquals(a, b)
        assertEquals(6, b.size)
    }

    @Test
    fun ownExercisesCount() {
        val own = listOf(CatalogExercise("Band pull-apart", Muscle.Back, Equipment.Other, custom = true))
        val pts = history + point("chris", "Band pull-apart", 3, 1)
        val loads = muscleLoads(pts, listOf("chris"), now - 56 * day, own.associate { exerciseKey(it.name) to it.muscle })
        assertEquals(3.0, loads.first { it.muscle == Muscle.Back }.sets)
    }

    @Test
    fun planNames() {
        assertEquals("Back", planName(listOf(Muscle.Back)))
        assertEquals("Back & Core", planName(listOf(Muscle.Back, Muscle.Core)))
    }

    @Test
    fun restsMusclesTrainedInTheLastFewDays() {
        // Yesterday glutes and core, the day before biceps: all three were the gaps.
        val pts = history + point("chris", "Hip thrust", 3, 0, "today") + point("chris", "Crunch", 3, 0, "today")
        val s = suggestPlan(pts, listOf("chris"), now, makeId = ::id)!!
        assertTrue(Muscle.Glutes !in s.focus && Muscle.Core !in s.focus, "${s.focus}")
        assertEquals(Muscle.Biceps, s.focus.first())
        // Yesterday's chest, shoulders and triceps rest too.
        assertTrue(Muscle.Chest !in s.focus)
        assertTrue(Muscle.Glutes in s.rested && Muscle.Core in s.rested)
        assertEquals(3, s.focus.size)
    }

    @Test
    fun oldWorkoutsDontRestAnything() {
        val old = listOf(point("chris", "Hip thrust", 3, 20, "a"), point("chris", "Lat pulldown", 3, 30, "b"))
        assertTrue(recentTargets(old, listOf("chris"), now).isEmpty())
        val s = suggestPlan(old, listOf("chris"), now, makeId = ::id)!!
        assertTrue(s.rested.isEmpty())
    }

    @Test
    fun legsPickQuadsAndHamstringsBeforeAdductorsAndCalves() {
        // Adductors and calves trained least, as on Chris's December: still the main parts come first.
        val pts = listOf(
            point("chris", "Hip adduction machine", 12, 20), point("chris", "Calf leg press", 19, 20),
            point("chris", "Leg press", 21, 20), point("chris", "Lying leg curl", 22, 20),
        )
        val s = suggestPlan(pts, listOf("chris"), now, chosen = FocusGroup.Legs.muscles, withPartner = false, makeId = ::id)!!
        val legs = s.plan.exercises.mapNotNull { targetOf(it.name) }.filter { it.region == Muscle.Legs }
        assertEquals(setOf(Target.Quads, Target.Hamstrings), legs.take(2).toSet(), "$legs")
    }

    @Test
    fun theBalanceCardNamesThePartFurthestBehind() {
        val pts = listOf(point("chris", "Pallof press", 10, 5), point("chris", "Lat pulldown", 4, 5), point("chris", "Shrug", 12, 5))
        val loads = suggestPlan(pts, listOf("chris"), now, makeId = ::id)!!.loads
        assertEquals(Target.Abs, laggingPart(loads)) // abs 0 beats lats 4
        assertEquals(null, laggingPart(loads.filter { it.muscle != Muscle.Core && it.muscle != Muscle.Back }))
    }

    @Test
    fun coreSplitsIntoAbsAndObliques() {
        for (e in listOf("Pallof press", "Russian twist", "Side plank", "Kettlebell windmill")) assertEquals(Target.Obliques, targetOf(e), e)
        for (e in listOf("Crunch", "Cable crunch", "Plank", "Hanging leg raise", "Dead bug", "Ab wheel rollout")) assertEquals(Target.Abs, targetOf(e), e)
        // Your own exercise filed under core goes by its name too.
        assertEquals(Target.Obliques, targetOf("Suitcase carry", mapOf(exerciseKey("Suitcase carry") to Muscle.Core)))
        // Only oblique work: abs are the core part that's behind.
        val pts = listOf(point("chris", "Pallof press", 6, 10), point("chris", "Russian twist", 6, 12))
        val core = suggestPlan(pts, listOf("chris"), now, makeId = ::id)!!.loads.first { it.muscle == Muscle.Core }
        assertEquals(Target.Abs, core.lagging?.target)
    }

    @Test
    fun aMuscleRestsForFourDays() {
        // Chest and shoulders today-ish, then days off: still resting after 3 days, free after 5.
        val chest = { days: Int -> listOf(point("chris", "Chest press machine", 3, days, "w")) }
        assertTrue(Target.Chest in recentTargets(chest(3), listOf("chris"), now))
        assertTrue(recentTargets(chest(5), listOf("chris"), now).isEmpty())
    }

    @Test
    fun restGoesByDaysNotByHowManyWorkoutsSince() {
        // Back two days ago, then two more workouts: it still rests.
        val pts = listOf(
            point("chris", "Lat pulldown", 3, 2, "a"), point("chris", "Seated cable row", 3, 2, "a"),
            point("chris", "Leg press", 3, 1, "b"), point("chris", "Deadlift", 3, 0, "c"),
        )
        val recent = recentTargets(pts, listOf("chris"), now)
        assertEquals(setOf(Target.Lats, Target.UpperBack, Target.Quads, Target.LowerBack), recent)
        assertTrue(resting(Muscle.Back, recent))
    }

    @Test
    fun partnersRecentWorkoutsRestToo() {
        val pts = history + point("tester", "Hip thrust", 3, 0, "today")
        assertTrue(Target.Glutes in recentTargets(pts, listOf("chris", "tester"), now))
        assertTrue(Target.Glutes !in recentTargets(pts, listOf("chris"), now))
    }

    @Test
    fun topsUpFromRestedMusclesWhenTooFewAreLeft() {
        // Chest, triceps, biceps, glutes and core were all trained today or yesterday.
        val pts = listOf(
            point("chris", "Hip thrust", 3, 1, "a"), point("chris", "Crunch", 3, 1, "a"),
            point("chris", "Chest press machine", 3, 0, "b"), point("chris", "Triceps pushdown", 3, 0, "b"),
            point("chris", "Dumbbell curl", 3, 0, "b"), point("chris", "Leg press", 3, 0, "b"),
            point("chris", "Lying leg curl", 3, 0, "b"), point("chris", "Standing calf raise", 3, 0, "b"),
            point("chris", "Lat pulldown", 3, 0, "b"), point("chris", "Seated cable row", 3, 0, "b"),
            point("chris", "Lateral raise", 3, 0, "b"), point("chris", "Reverse pec deck", 3, 0, "b"),
        )
        // Everything rests (legs 3 of 4 parts, back and shoulders 2 of 3), so the least trained come back.
        val s = suggestPlan(pts, listOf("chris"), now, makeId = ::id)!!
        assertEquals(3, s.focus.size)
        assertEquals(5, s.rested.size)
        assertTrue(s.plan.exercises.isNotEmpty())
    }

    @Test
    fun onlyTheJustTrainedPartsOfAMuscleRest() {
        // A back day with reverse pec deck: rear delts rest, but shoulders don't.
        val pts = listOf(
            point("chris", "Lat pulldown", 4, 0, "today"), point("chris", "Seated cable row", 4, 0, "today"),
            point("chris", "Reverse pec deck", 4, 0, "today"), point("chris", "Leg press", 3, 1, "yesterday"),
            point("chris", "Lateral raise", 3, 20, "old"),
        )
        val recent = recentTargets(pts, listOf("chris"), now)
        assertTrue(resting(Muscle.Back, recent))
        assertTrue(!resting(Muscle.Shoulders, recent))
        val s = suggestPlan(pts, listOf("chris"), now, focusCount = 8, makeId = ::id)!!
        val shoulders = s.plan.exercises.mapNotNull { targetOf(it.name) }.filter { it.region == Muscle.Shoulders }
        assertTrue(shoulders.isNotEmpty() && Target.RearDelts !in shoulders, "$shoulders")
        // The rested back gets its one fresh part: lower back.
        assertTrue(Muscle.Back in s.focus)
        assertEquals(setOf(Target.LowerBack), s.plan.exercises.mapNotNull { targetOf(it.name) }.filter { it.region == Muscle.Back }.toSet())
        // Each exercise says what it's for.
        assertEquals(s.plan.exercises.size, s.targets.size)
    }

    @Test
    fun legsAreSplitIntoParts() {
        val s = suggestPlan(history + point("chris", "Lying leg curl", 3, 10), listOf("chris"), now, makeId = ::id)!!
        val legs = s.loads.first { it.muscle == Muscle.Legs }
        assertEquals(10.0, legs.sets) // squat 4 + leg press 3 + leg curl 3
        assertEquals(mapOf(Target.Quads to 7.0, Target.Hamstrings to 3.0, Target.Calves to 0.0, Target.Adductors to 0.0), legs.targets.associate { it.target to it.sets })
        // Least trained first.
        assertEquals(listOf(Target.Calves, Target.Adductors), legs.targets.take(2).map { it.target })
    }

    @Test
    fun glutesListAbductorsAsAPart() {
        val s = suggestPlan(history + point("chris", "Hip abduction machine", 3, 15), listOf("chris"), now, makeId = ::id)!!
        val glutes = s.loads.first { it.muscle == Muscle.Glutes }
        assertEquals(listOf(Target.Glutes, Target.Abductors), glutes.targets.map { it.target }.sortedBy { it.ordinal })
        assertEquals(3.0, glutes.targets.first { it.target == Target.Abductors }.sets)
        assertEquals(Target.Abductors, targetOf("Banded clamshell", Muscle.Glutes))
    }

    @Test
    fun everyCatalogueExerciseHasTheRightTarget() {
        val expected = mapOf(
            "Romanian deadlift" to Target.Hamstrings, "Lying leg curl" to Target.Hamstrings, "Good morning" to Target.Hamstrings,
            "Smith stiff-legged deadlift" to Target.Hamstrings, "Kettlebell single-leg deadlift" to Target.Hamstrings,
            "Back squat" to Target.Quads, "Leg press" to Target.Quads, "Leg extension" to Target.Quads, "Walking lunge" to Target.Quads,
            "Standing calf raise" to Target.Calves, "Smith calf raise" to Target.Calves, "Hip adduction machine" to Target.Adductors,
            "Hip abduction machine" to Target.Abductors, "Hip thrust" to Target.Glutes, "Sumo deadlift" to Target.Glutes,
            "Deadlift" to Target.LowerBack, "Kettlebell deadlift" to Target.LowerBack, "Back extension" to Target.LowerBack, "Rack pull" to Target.LowerBack,
            "Lat pulldown" to Target.Lats, "Pull-up" to Target.Lats, "Straight-arm pulldown" to Target.Lats, "Chin-up" to Target.Lats,
            "Seated cable row" to Target.UpperBack, "Face pull" to Target.UpperBack, "Shrug" to Target.UpperBack, "T-bar row" to Target.UpperBack,
            "Lateral raise" to Target.SideDelts, "Upright row" to Target.SideDelts, "Cable lateral raise" to Target.SideDelts,
            "Reverse pec deck" to Target.RearDelts, "Rear delt fly" to Target.RearDelts,
            "Overhead press" to Target.FrontDelts, "Front raise" to Target.FrontDelts, "Shoulder press machine" to Target.FrontDelts,
            "Bench press" to Target.Chest, "Cable crunch" to Target.Abs, "Hammer curl" to Target.Biceps, "Skull crusher" to Target.Triceps,
        )
        expected.forEach { (name, target) -> assertEquals(target, targetOf(name), name) }
        // Every strength exercise in the catalogue has one; cardio doesn't.
        assertTrue(Catalog.exercises.filter { it.muscle in PLANNED_MUSCLES }.all { targetOf(it.name) != null })
        assertNull(targetOf("Elliptical"))
        // Your own exercises are guessed from their names.
        val own = mapOf("calf leg press" to Muscle.Legs, "smith romanian deadlift" to Muscle.Legs, "belt squat" to Muscle.Legs, "bum press" to Muscle.Glutes)
        assertEquals(Target.Calves, targetOf("Calf leg press", own))
        assertEquals(Target.Hamstrings, targetOf("Smith Romanian Deadlift", own))
        assertEquals(Target.Quads, targetOf("Belt squat", own))
        assertEquals(Target.Glutes, targetOf("Bum press", own))
    }

    @Test
    fun chosenMuscleGetsFourExercisesPlusItsPartner() {
        val s = suggestPlan(history, listOf("chris"), now, chosen = listOf(Muscle.Chest), makeId = ::id)!!
        assertEquals(listOf(Muscle.Chest, Muscle.Triceps), s.focus)
        assertEquals("Chest & Triceps", s.plan.name)
        val muscles = s.plan.exercises.map { targetOf(it.name)!!.region }
        assertEquals(List(4) { Muscle.Chest } + List(2) { Muscle.Triceps }, muscles)
        // The chest press you already do comes first.
        assertEquals("Chest press machine", s.plan.exercises.first().name)
        assertEquals(4, s.plan.exercises.take(4).map { it.name }.distinct().size)
        // Chest was trained yesterday, in the last workout.
        assertEquals(mapOf(Muscle.Chest to 1), s.justTrained)
        // Calendar days: 20:10 last night is "1 day ago" at 11:00 the next morning, not "today".
        val tz = kotlinx.datetime.TimeZone.UTC
        val morning = 1_795_000_000_000L - 1_795_000_000_000L % day + 11 * 3_600_000L
        val lastNight = morning - 15 * 3_600_000L + 10 * 60_000L
        val evening = suggestPlan(listOf(point("chris", "Pec deck", 3, 0).copy(at = lastNight)), listOf("chris"), morning, chosen = listOf(Muscle.Chest), tz = tz, makeId = ::id)!!
        assertEquals(mapOf(Muscle.Chest to 1), evening.justTrained)
        assertTrue(s.rested.isEmpty())
    }

    @Test
    fun partnerCanBeLeftOutAndArmsIsBothArmMuscles() {
        val solo = suggestPlan(history, listOf("chris"), now, chosen = listOf(Muscle.Back), withPartner = false, makeId = ::id)!!
        assertEquals(listOf(Muscle.Back), solo.focus)
        assertEquals(4, solo.plan.exercises.size)
        // Spread over lats, upper and lower back.
        assertEquals(3, solo.targets.values.distinct().size)
        assertTrue(solo.justTrained.isEmpty())

        val arms = suggestPlan(history, listOf("chris"), now, chosen = FocusGroup.Arms.muscles, makeId = ::id)!!
        assertEquals(listOf(Muscle.Triceps, Muscle.Biceps), arms.focus)
        assertEquals(6, arms.plan.exercises.size)

        // Two picks: 3 each, then both partners with 2 each.
        val two = suggestPlan(history, listOf("chris"), now, chosen = listOf(Muscle.Back, Muscle.Legs), makeId = ::id)!!
        assertEquals(listOf(Muscle.Legs, Muscle.Back, Muscle.Glutes, Muscle.Biceps), two.focus)
        assertEquals(10, two.plan.exercises.size)

        // Legs were just trained (squat, leg press): the pick still covers every part, untrained ones first.
        val legs = suggestPlan(history, listOf("chris"), now, chosen = listOf(Muscle.Legs), withPartner = false, makeId = ::id)!!
        assertEquals(mapOf(Muscle.Legs to 2), legs.justTrained)
        assertEquals(4, legs.targets.values.distinct().size)
        assertEquals(Target.Quads, legs.targets[legs.plan.exercises.last().id])
    }

    // Chris's first two weeks: plenty of leg sets, but hamstrings far behind quads.
    private val lopsided = listOf(
        point("chris", "Smith squat", 5, 12), point("chris", "Romanian deadlift", 4, 12),
        point("chris", "Chest press machine", 13, 11), point("chris", "Triceps pushdown", 8, 11),
        point("chris", "Lat pulldown", 4, 10), point("chris", "Seated cable row", 12, 10), point("chris", "Dumbbell curl", 12, 10),
        point("chris", "Leg press", 4, 9), point("chris", "Smith squat", 4, 9), point("chris", "Hip thrust", 3, 9),
        point("chris", "Hip abduction machine", 4, 9), point("chris", "Hip adduction machine", 4, 9), point("chris", "Seated calf raise", 7, 9),
        point("chris", "Chest press machine", 12, 7), point("chris", "Triceps pushdown", 8, 7),
        point("chris", "Seated dumbbell press", 12, 6), point("chris", "Lateral raise", 12, 6), point("chris", "Reverse pec deck", 11, 6),
        point("chris", "Lat pulldown", 4, 0), point("chris", "Seated cable row", 10, 0), point("chris", "Dumbbell curl", 6, 0),
    )

    @Test
    fun aLaggingMainPartPutsItsGroupInThePlan() {
        val s = suggestPlan(lopsided, listOf("chris"), now, makeId = ::id)!!
        val legs = s.loads.first { it.muscle == Muscle.Legs }
        assertEquals(Target.Hamstrings, legs.lagging?.target)
        assertEquals(11.0, legs.need) // hamstrings 4 + half of the 3 hip thrust sets, as if quads had 5.5 too
        assertTrue(s.loads.sortedBy { it.sets }.take(3).none { it.muscle == Muscle.Legs }) // on totals alone, legs would stay out
        // Glutes have 15.5 now: half sets from the squats, leg presses and Romanian deadlifts.
        assertEquals(listOf(Muscle.Core, Muscle.Legs, Muscle.Glutes), s.loads.filter { it.muscle in s.focus }.map { it.muscle })
        // The legs exercises start with the lagging part.
        assertEquals(Target.Hamstrings, s.targets[s.plan.exercises.first().id])
    }

    @Test
    fun levelPartsOrMinorOnesDontLag() {
        val even = suggestPlan(lopsided + point("chris", "Lying leg curl", 3, 12), listOf("chris"), now, makeId = ::id)!!
        assertNull(even.loads.first { it.muscle == Muscle.Legs }.lagging) // hamstrings 7 to quads 13
        // Lower back is never trained here, but it isn't a main part: back lags on lats (8 to upper back's 22).
        assertEquals(Target.Lats, even.loads.first { it.muscle == Muscle.Back }.lagging?.target)
        // Shoulders do lag: chest pressing counts half sets for front delts (12 + 12.5), leaving side delts at 12.
        assertEquals(Target.SideDelts, even.loads.first { it.muscle == Muscle.Shoulders }.lagging?.target)
        assertTrue(Muscle.Legs !in even.focus)
    }

    @Test
    fun setsAlsoCountHalfForMusclesTheyAlsoWork() {
        assertEquals(listOf(Target.Hamstrings), alsoWorks("Glute kickback machine", Target.Glutes))
        assertEquals(listOf(Target.Biceps, Target.RearDelts), alsoWorks("Seated cable row", Target.UpperBack))
        assertEquals(emptyList(), alsoWorks("Pec deck", Target.Chest))
        assertEquals(emptyList(), alsoWorks("Lying leg curl", Target.Hamstrings))
        val loads = muscleLoads(listOf(point("chris", "Seated cable row", 4, 1)), listOf("chris"), now - 56 * day)
        assertEquals(4.0, loads.first { it.muscle == Muscle.Back }.sets)
        assertEquals(2.0, loads.first { it.muscle == Muscle.Biceps }.sets)
        assertEquals(2.0, loads.first { it.muscle == Muscle.Shoulders }.targets.first { it.target == Target.RearDelts }.sets)
        // Your own setting replaces the guess, and an empty one means nothing else.
        val kick = listOf(point("chris", "Glute kickback machine", 4, 1))
        val own = mapOf(exerciseKey("Glute kickback machine") to Muscle.Glutes)
        assertEquals(2.0, muscleLoads(kick, listOf("chris"), now - 56 * day, own).first { it.muscle == Muscle.Legs }.sets)
        val none = muscleLoads(kick, listOf("chris"), now - 56 * day, own, mapOf(exerciseKey("Glute kickback machine") to emptyList()))
        assertEquals(0.0, none.first { it.muscle == Muscle.Legs }.sets)
        // A half set doesn't count as having trained it: last trained stays with the main part.
        assertNull(loads.first { it.muscle == Muscle.Biceps }.lastAt)
    }
}
