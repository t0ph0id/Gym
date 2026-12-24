package com.gym.app.state

import com.gym.app.KIND_RECIPE
import com.gym.app.KIND_WARM_UP
import com.gym.app.Recipe
import com.gym.app.UndoNotice
import com.gym.app.fetchIngredients
import com.gym.app.fetchLinkPreview
import com.gym.app.firstUrl
import com.gym.app.newId
import com.gym.app.nowMillis
import com.gym.app.siteOf
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Recipe links you share as a pair: added from the share sheet or pasted, previews filled in automatically. */
class Recipes internal constructor(
    private val ctx: VmContext,
    private val uid: () -> String,
    private val offerUndo: (UndoNotice) -> Unit,
) {
    val list: StateFlow<List<Recipe>> = ctx.perPair(emptyList()) { ctx.repo.recipes(it) }

    private val httpDelegate = lazy { HttpClient() }
    private val http by httpDelegate

    /** Frees the web client used for link previews (when the view model goes away). */
    fun close() {
        if (httpDelegate.isInitialized()) http.close()
    }

    /**
     * Saves the first link in [text] (as shared from Chrome, Instagram, ...) straight away, then
     * fills in its title, site and picture from the page. Says what happened in the snackbar.
     */
    fun addFromText(text: String, kind: String = KIND_RECIPE, muscles: List<String> = emptyList()) {
        val url = firstUrl(text)
        if (url == null) {
            ctx.message.value = "There's no link in that"
            return
        }
        list.value.firstOrNull { sameLink(it.url, url) }?.let {
            ctx.message.value = "Already saved: ${it.title}"
            return
        }
        val site = siteOf(url)
        val recipe = Recipe(
            id = newId(), url = url, title = site, site = site, addedBy = uid(), addedAt = nowMillis(),
            kind = kind, muscles = if (kind == KIND_WARM_UP) muscles else emptyList(),
        )
        val pid = ctx.currentPid
        ctx.task { ctx.repo.saveRecipe(pid, recipe) }
        ctx.message.value = if (kind == KIND_WARM_UP) "Saved to Warm-ups" else "Saved to Recipes"
        fillPreview(pid, recipe)
    }

    /** Reads the page again for its title and picture (e.g. after being offline when it was added). */
    fun refreshPreview(recipe: Recipe) = fillPreview(ctx.currentPid, recipe)

    private fun fillPreview(pid: String, recipe: Recipe) {
        ctx.scope.launch(Dispatchers.Default) {
            val preview = fetchLinkPreview(http, recipe.url) ?: return@launch
            // Removed while the page loaded: nothing to fill in (and no "not found" error).
            if (list.value.none { it.id == recipe.id }) return@launch
            ctx.task {
                ctx.repo.setRecipePreview(
                    pid, recipe.id,
                    title = preview.title ?: recipe.title,
                    site = preview.site ?: recipe.site,
                    imageUrl = preview.imageUrl ?: recipe.imageUrl,
                )
            }
        }
    }

    /** The recipe whose ingredients are being read from its page (its id), for the button's spinner. */
    val readingIngredients = MutableStateFlow<String?>(null)

    /** Reads the ingredients from the recipe's page and hands them to [copy], one per line. Says what happened in the snackbar. */
    fun copyIngredients(recipe: Recipe, copy: (String) -> Unit) {
        if (readingIngredients.value != null) return
        readingIngredients.value = recipe.id
        ctx.scope.launch {
            try {
                val found = withContext(Dispatchers.Default) { fetchIngredients(http, recipe.url) }
                when {
                    found == null -> ctx.message.value = "Couldn't load the page. Try again, or tap the recipe to open it"
                    found.isEmpty() -> ctx.message.value = "No ingredients list found. Tap the recipe to open it"
                    else -> {
                        copy(found.joinToString("\n"))
                        sayCopied(found.size)
                    }
                }
            } finally {
                readingIngredients.value = null
            }
        }
    }

    fun sayCopied(count: Int) {
        ctx.message.value = if (count == 1) "Copied 1 ingredient" else "Copied $count ingredients"
    }

    fun save(recipe: Recipe) {
        val pid = ctx.currentPid
        ctx.task { ctx.repo.saveRecipe(pid, recipe) }
    }

    fun toggleFavourite(recipe: Recipe) {
        val pid = ctx.currentPid
        ctx.task { ctx.repo.setRecipeFavourite(pid, recipe.id, !recipe.favourite) }
    }

    fun delete(recipe: Recipe) {
        val pid = ctx.currentPid
        ctx.task { ctx.repo.deleteRecipe(pid, recipe.id) }
        offerUndo(UndoNotice(if (recipe.isWarmUp) "Warm-up removed" else "Recipe removed") { ctx.task { ctx.repo.saveRecipe(pid, recipe) } })
    }

    /** Same page, ignoring http/https, "www." and a trailing slash. */
    private fun sameLink(a: String, b: String): Boolean {
        fun norm(u: String) = u.substringAfter("://").removePrefix("www.").trimEnd('/')
        return norm(a) == norm(b)
    }
}
