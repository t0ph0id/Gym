package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class I18nTest {
    private val placeholder = Regex("""\{\d}""")

    @Test
    fun spanishKeepsEveryPlaceholder() {
        SPANISH.forEach { (en, es) ->
            assertEquals(placeholder.findAll(en).map { it.value }.toSet(), placeholder.findAll(es).map { it.value }.toSet(), en)
        }
    }

    @Test
    fun spanishIsNeverBlankOrLeftInEnglishByMistake() {
        val sameInBoth = setOf("Core", "Reps", "reps", "Normal")
        SPANISH.forEach { (en, es) ->
            assertTrue(es.isNotBlank(), en)
            if (en !in sameInBoth && !en.startsWith("muscle:")) assertTrue(en != es, "\"$en\" isn't translated")
        }
    }

    @Test
    fun weekdayInitialsStaySeven() {
        assertEquals(7, SPANISH.getValue("M T W T F S S").split(" ").size)
    }

    @Test
    fun placeholdersAreFilledInOrder() {
        assertEquals("Start Legs", t("Start {0}", "Legs"))
        assertEquals("5 days ago", daysAgoLabel(5))
        assertEquals("3 workouts", tn(3, "1 workout", "{0} workouts"))
    }

    @Test
    fun datesAndHeartRateFollowTheLanguage() {
        val stats = HealthStats(kcal = 48, avgBpm = 132, maxBpm = 150)
        try {
            I18n.change(Language.Spanish)
            kotlin.test.assertEquals("vie", dayShort(kotlinx.datetime.DayOfWeek.FRIDAY))
            kotlin.test.assertEquals("dic", monthShort(kotlinx.datetime.Month.DECEMBER))
            kotlin.test.assertEquals("48 kcal · media 132 ppm · máx 150", stats.label(withMax = true))
            I18n.change(Language.English)
            kotlin.test.assertEquals("Fri", dayShort(kotlinx.datetime.DayOfWeek.FRIDAY))
            kotlin.test.assertEquals("Dec", monthShort(kotlinx.datetime.Month.DECEMBER))
            kotlin.test.assertEquals("48 kcal · avg 132 bpm · max 150", stats.label(withMax = true))
        } finally {
            I18n.change(Language.System)
        }
    }
}
