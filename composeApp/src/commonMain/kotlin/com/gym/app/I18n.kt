package com.gym.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The app's language: the phone's, or one picked in Settings (saved per phone). */
enum class Language(val code: String?) { System(null), English("en"), Spanish("es") }

/** The phone's language code ("en", "es", …). */
expect fun phoneLanguage(): String

/**
 * Translations, with the English text as the key: `t("Quick start")` gives "Inicio rápido" in
 * Spanish. Untranslated text stays English. Reading [language] in a composable redraws it on change.
 */
object I18n {
    var language by mutableStateOf(Language.System)
        private set
    private var platform: AppPlatform? = null

    fun load(platform: AppPlatform) {
        this.platform = platform
        language = Language.entries.firstOrNull { it.name == platform.loadSetting("language") } ?: Language.System
    }

    fun change(l: Language) {
        language = l
        platform?.saveSetting("language", l.name)
    }

    /** The language in use: the picked one, or the phone's when that's Spanish, else English. */
    val code: String
        get() = language.code ?: if (phoneLanguage().startsWith("es")) "es" else "en"

    fun translate(en: String): String = if (code == "es") SPANISH[en] ?: en else en
}

/** [en] in the app's language; `{0}`, `{1}`… are replaced by [args] in order. */
fun t(en: String, vararg args: Any?): String {
    var s = I18n.translate(en)
    args.forEachIndexed { i, a -> s = s.replace("{$i}", a.toString()) }
    return s
}

/** One/many: [one] when [n] is 1, else [many]; both may use `{0}` for [n]. */
fun tn(n: Int, one: String, many: String): String = t(if (n == 1) one else many, n)

/** A muscle's name in the app's language ("Back" the muscle is "Espalda", not the button's "Atrás"). */
fun muscleName(m: Muscle): String = if (m == Muscle.Back) I18n.translate("muscle:Back").let { if (it == "muscle:Back") m.label else it } else t(m.label)

private val DAYS_ES = listOf("lun", "mar", "mié", "jue", "vie", "sáb", "dom")
private val MONTHS_ES = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

/** "Fri" / "vie" */
fun dayShort(d: kotlinx.datetime.DayOfWeek): String =
    if (I18n.code == "es") DAYS_ES[d.ordinal] else d.name.lowercase().replaceFirstChar { it.uppercase() }.take(3)

/** "Dec" / "dic" */
fun monthShort(m: kotlinx.datetime.Month): String =
    if (I18n.code == "es") MONTHS_ES[m.ordinal] else m.name.lowercase().replaceFirstChar { it.uppercase() }.take(3)
