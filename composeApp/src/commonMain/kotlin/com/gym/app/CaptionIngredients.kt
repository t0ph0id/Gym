package com.gym.app

/**
 * The page that shows an Instagram post with its caption without signing in (Instagram's own embed,
 * meant for other sites), or null if [url] isn't a post or reel. The post's normal page has no
 * caption unless you're signed in.
 */
fun instagramEmbed(url: String): String? {
    val site = siteOf(url).lowercase()
    if (site != "instagram.com" && !site.endsWith(".instagram.com")) return null
    val (type, code) = Regex("""/(p|tv|reels?)/([A-Za-z0-9_-]+)""").find(url.substringBefore('?'))?.destructured ?: return null
    return "https://www.instagram.com/${if (type == "reels") "reel" else type}/$code/embed/captioned/"
}

private val HEADING = Regex("""^[^a-z]*(?:the )?(?:ingredients?|ingredientes|zutaten|(?:what )?you(?:['’]ll)? need)\b(.*)$""", RegexOption.IGNORE_CASE)
private val END = Regex(
    """^(?:#|view all \d|view more|add a comment|[^a-z#]*(?:how to|method|instructions?|directions?|steps?|preparation|recipe:|macros|nutrition|calories|zubereitung|anleitung|preparaci|elaboraci|modo de|instrucciones|pasos)\b)""",
    RegexOption.IGNORE_CASE,
)
private val STEP = Regex("""^\d+\s*[.)]\s.*""")
private const val FRACTIONS = "½¼¾⅓⅔⅛"
private const val BULLETS = "-–—•*·▪▫◦‣●○✅✔"

/**
 * The ingredients in a post's caption, or empty if there's no clear list: the lines under a heading
 * such as "Ingredients" or "What you'll need", else the first three or more bulleted or measured
 * lines in a row. Bullets, emoji and sub-headings ("For the sauce:") are left out.
 */
fun captionIngredients(text: String): List<String> {
    val lines = text.lines().map { it.trim() }
    lines.forEachIndexed { i, line ->
        val rest = HEADING.find(line)?.groupValues?.get(1) ?: return@forEachIndexed
        // "Ingredients: 2 eggs, 1 banana" has it all on one line; "Ingredients (serves 2):" is only a heading.
        val inline = rest.substringAfter(':', "").split(',').map(::withoutBullet).filter { it.isNotEmpty() }
        if (inline.size > 1) return inline
        if (line.length <= 60) under(lines.drop(i + 1)).let { if (it.isNotEmpty()) return it }
    }
    var run = mutableListOf<String>()
    for (line in lines + "") {
        if (listed(line)) run += withoutBullet(line) else { if (run.size >= 3) return run; run = mutableListOf() }
    }
    return emptyList()
}

/** The list right below a heading: up to the method, the hashtags, or a gap followed by ordinary text. */
private fun under(lines: List<String>): List<String> {
    val found = mutableListOf<String>()
    var gap = false
    for (line in lines) {
        if (withoutBullet(line).isEmpty()) { gap = true; continue }
        if (END.containsMatchIn(line) || STEP.matches(line)) break
        val subHeading = line.endsWith(":")
        if (gap && found.isNotEmpty() && !subHeading && !listed(line)) break
        gap = false
        if (!subHeading) found += withoutBullet(line)
    }
    return found
}

/** Starts with a bullet or an amount ("- eggs", "200 g flour"), and isn't a numbered step. */
private fun listed(line: String): Boolean {
    val c = line.firstOrNull() ?: return false
    return !STEP.matches(line) && withoutBullet(line).isNotEmpty() && (c.isDigit() || c in FRACTIONS || c in BULLETS)
}

private fun withoutBullet(line: String): String =
    line.dropWhile { !it.isLetterOrDigit() && it !in FRACTIONS && it != '(' }.trim()
