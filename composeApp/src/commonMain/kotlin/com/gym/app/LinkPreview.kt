package com.gym.app

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What a page says about itself for link previews (the same tags chat apps use). */
data class LinkPreview(val title: String?, val site: String?, val imageUrl: String?)

/** The first web link in shared text, e.g. "Try this! https://example.com/pasta?x=1 so good" -> the URL. */
fun firstUrl(text: String): String? =
    Regex("""https?://[^\s<>"']+""").find(text)?.value?.trimEnd('.', ',', ')', ']', '!', '?', ';', ':')

/** "https://www.bbcgoodfood.com/recipes/x" -> "bbcgoodfood.com" */
fun siteOf(url: String): String =
    url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').removePrefix("www.")

/**
 * Reads Open Graph / Twitter card / <title> tags from a page's HTML. Relative picture links are made
 * absolute against [pageUrl].
 */
fun parseLinkPreview(html: String, pageUrl: String): LinkPreview {
    val head = html.take(300_000)
    val meta = mutableMapOf<String, String>()
    Regex("""<meta\s[^>]*>""", RegexOption.IGNORE_CASE).findAll(head).forEach { m ->
        val tag = m.value
        val key = attr(tag, "property") ?: attr(tag, "name") ?: return@forEach
        val content = attr(tag, "content") ?: return@forEach
        meta.getOrPut(key.lowercase()) { decodeEntities(content).trim() } // first one wins
    }
    val titleTag = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        .find(head)?.groupValues?.get(1)?.let { decodeEntities(it).trim() }
    val title = listOf(meta["og:title"], meta["twitter:title"], titleTag).firstOrNull { !it.isNullOrBlank() }
    val image = listOf(meta["og:image"], meta["og:image:url"], meta["twitter:image"]).firstOrNull { !it.isNullOrBlank() }
    return LinkPreview(
        title = title?.replace(Regex("\\s+"), " ")?.take(140),
        site = meta["og:site_name"]?.takeIf { it.isNotBlank() } ?: siteOf(pageUrl),
        imageUrl = image?.let { absolute(it, pageUrl) },
    )
}

private fun attr(tag: String, name: String): String? =
    Regex("""\b$name\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE).find(tag)
        ?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }

private fun absolute(link: String, pageUrl: String): String {
    val scheme = pageUrl.substringBefore("://")
    val origin = scheme + "://" + pageUrl.substringAfter("://").substringBefore('/')
    return when {
        link.startsWith("http://") || link.startsWith("https://") -> link
        link.startsWith("//") -> "$scheme:$link"
        link.startsWith("/") -> origin + link
        else -> pageUrl.substringBeforeLast('/') + "/" + link
    }
}

/**
 * The ingredients a recipe page lists, one per line of the recipe, or empty if it doesn't say.
 * Recipe sites publish them for search engines (schema.org), as a block of JSON or as marked-up HTML.
 */
fun parseIngredients(html: String): List<String> {
    val fromJson = Regex("""<script[^>]*application/ld\+json[^>]*>(.*?)</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        .findAll(html)
        .mapNotNull { m -> runCatching { Json.parseToJsonElement(m.groupValues[1].trim()) }.getOrNull() }
        .map { ingredientsIn(it) }
        .firstOrNull { it.isNotEmpty() }
    return fromJson ?: Regex("""<(\w+)[^>]*itemprop\s*=\s*["'](?:recipeIngredient|ingredients)["'][^>]*>(.*?)</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        .findAll(html).map { plainText(it.groupValues[2]) }.filter { it.isNotEmpty() }.toList()
}

/** The first ingredients list anywhere in [e] (sites nest the recipe at different depths). */
private fun ingredientsIn(e: JsonElement): List<String> = when (e) {
    is JsonArray -> e.asSequence().map(::ingredientsIn).firstOrNull { it.isNotEmpty() }.orEmpty()
    is JsonObject -> {
        val own = when (val list = e["recipeIngredient"] ?: e["ingredients"]) {
            is JsonArray -> list.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            is JsonPrimitive -> list.contentOrNull?.lines().orEmpty()
            else -> emptyList()
        }.map(::plainText).filter { it.isNotEmpty() }
        own.ifEmpty { e.values.asSequence().map(::ingredientsIn).firstOrNull { it.isNotEmpty() }.orEmpty() }
    }
    else -> emptyList()
}

/** Without tags, codes such as "&amp;frac12;" (some sites encode twice) or runs of spaces. */
private fun plainText(s: String): String =
    decodeEntities(decodeEntities(s.replace(Regex("<[^>]+>"), " "))).replace(Regex("""[\s\u00A0]+"""), " ").trim()

private val NAMED_ENTITIES = mapOf(
    "amp" to "&", "quot" to "\"", "apos" to "'", "lt" to "<", "gt" to ">", "nbsp" to " ",
    "frac12" to "½", "frac14" to "¼", "frac34" to "¾", "deg" to "°", "ndash" to "–", "mdash" to "—",
    "rsquo" to "’", "lsquo" to "‘", "eacute" to "é", "egrave" to "è", "ntilde" to "ñ",
    "auml" to "ä", "ouml" to "ö", "uuml" to "ü",
)

private fun decodeEntities(s: String): String =
    Regex("""&(#x[0-9a-fA-F]+|#[0-9]+|[a-z]+[0-9]*);""").replace(s) { m ->
        val e = m.groupValues[1]
        if (!e.startsWith("#")) return@replace NAMED_ENTITIES[e] ?: m.value
        val code = if (e.startsWith("#x")) e.drop(2).toIntOrNull(16) else e.drop(1).toIntOrNull()
        code?.let { c -> if (c in 0..0xFFFF) c.toChar().toString() else m.value } ?: m.value
    }

/** Fetches [url] and reads its preview; null if the page can't be reached within 10 s. */
suspend fun fetchLinkPreview(client: HttpClient, url: String): LinkPreview? = fetchPage(client, url) { parseLinkPreview(it, url) }

/** Fetches [url] and reads its ingredients (empty if it lists none); null if the page can't be reached within 10 s. */
suspend fun fetchIngredients(client: HttpClient, url: String): List<String>? = fetchPage(client, url, ::parseIngredients)

private suspend fun <T> fetchPage(client: HttpClient, url: String, read: (String) -> T): T? = withTimeoutOrNull(10_000) {
    runCatching {
        val response = client.get(url) {
            // Some sites only send preview tags to browsers.
            header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130 Mobile Safari/537.36")
            header("Accept-Language", "en,de;q=0.8")
        }
        if (!response.status.isSuccess()) null else read(response.bodyAsText())
    }.getOrNull()
}
