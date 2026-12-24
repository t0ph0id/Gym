package com.gym.app.ui

import androidx.compose.runtime.collectAsState

import com.gym.app.WARM_UP_MUSCLES

import com.gym.app.Muscle

import com.gym.app.KIND_WARM_UP

import com.gym.app.KIND_RECIPE

import androidx.compose.material.icons.filled.SelfImprovement

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.gym.app.GymViewModel
import com.gym.app.RECIPE_TAG_SUGGESTIONS
import com.gym.app.Recipe
import com.gym.app.firstUrl
import com.gym.app.formatDateTime
import com.gym.app.instagramEmbed

/** What the Saved tab is showing: recipes or warm-ups, search, filters and open dialogs. */
class RecipesUi(private val vm: GymViewModel) {
    /** Showing warm-up routines instead of recipes (kept in the view model, so it survives visiting a workout). */
    var warmUps: Boolean
        get() = vm.savedShowsWarmUps
        set(value) { vm.savedShowsWarmUps = value }
    /** Warm-ups for this muscle only ([Muscle] name). */
    var muscle by mutableStateOf<String?>(null)
    var adding by mutableStateOf(false)
    var editing by mutableStateOf<Recipe?>(null)
    /** The Instagram post whose caption is being read for its ingredients (its embed page). */
    var readingCaption by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var tag by mutableStateOf<String?>(null)
    var favouritesOnly by mutableStateOf(false)
}

@Composable
fun rememberRecipesUi(vm: GymViewModel): RecipesUi = remember(vm) { RecipesUi(vm) }

/**
 * Home's Recipes tab as list items: the header (add, search, filters) and then one item per recipe,
 * so only the cards on screen are drawn, however many recipes you collect.
 */
fun LazyListScope.recipesTab(vm: GymViewModel, ui: RecipesUi, all: List<Recipe>) {
    // Recipes and warm-up routines share this tab (and the same list); the chips pick which.
    val recipes = all.filter { it.isWarmUp == ui.warmUps }
    item(key = "recipes-head") { RecipesHeader(ui, recipes) }
    if (recipes.isEmpty()) {
        item(key = "recipes-empty") {
            if (ui.warmUps) EmptyState("No warm-ups yet", "Save warm-up routines (e.g. from Instagram) and tag their muscles; a workout shows the ones for its muscles.")
            else EmptyState("No recipes yet", "Links you save show up here for both of you.")
        }
        return
    }
    val q = ui.query.trim().lowercase()
    val shown = recipes.filter { r ->
        (!ui.favouritesOnly || r.favourite) &&
            (if (ui.warmUps) ui.muscle == null || ui.muscle in r.muscles else ui.tag == null || ui.tag in r.tags) &&
            (q.isEmpty() || r.title.lowercase().contains(q) || r.site.lowercase().contains(q) ||
                r.note.lowercase().contains(q) || r.tags.any { it.lowercase().contains(q) } ||
                r.muscles.any { m -> muscleLabel(m).lowercase().contains(q) })
    }
    if (shown.isEmpty()) item(key = "recipes-none") { EmptyState("No matches", "Try another search or filter.") }
    items(shown, key = { "recipe-" + it.id }) { r ->
        val clipboard = LocalClipboardManager.current
        val reading by vm.recipes.readingIngredients.collectAsState()
        RecipeCard(
            r,
            copying = reading == r.id,
            onCopyIngredients = {
                val post = instagramEmbed(r.url)
                if (post != null) ui.readingCaption = post
                else vm.recipes.copyIngredients(r) { clipboard.setText(AnnotatedString(it)) }
            },
            addedBy = vm.nameOf(r.addedBy),
            onFavourite = { vm.recipes.toggleFavourite(r) },
            onEdit = { ui.editing = r },
            onRefresh = { vm.recipes.refreshPreview(r) },
            onDelete = { vm.recipes.delete(r) },
        )
    }
}

/** "Shoulders", "Full body & cardio" for a stored [Muscle] name. */
internal fun muscleLabel(name: String): String = Muscle.entries.firstOrNull { it.name == name }?.let { com.gym.app.muscleName(it) } ?: name

@Composable
private fun RecipesHeader(ui: RecipesUi, recipes: List<Recipe>) {
    val what = if (ui.warmUps) "warm-up" else "recipe"
    val searching = ui.searching || ui.query.isNotEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Everything on one line: which list, then search and add as icons; the search box only when used.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // The chips scroll if they don't fit (large text), so the buttons keep their size.
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!ui.warmUps, onClick = { ui.warmUps = false; ui.query = "" }, label = { Text("Recipes") },
                    leadingIcon = { Icon(Icons.Default.Restaurant, null, Modifier.size(16.dp)) })
                FilterChip(ui.warmUps, onClick = { ui.warmUps = true; ui.query = "" }, label = { Text("Warm-ups") },
                    leadingIcon = { Icon(Icons.Default.SelfImprovement, null, Modifier.size(16.dp)) })
            }
            if (recipes.isNotEmpty()) {
                IconButton(onClick = { ui.searching = !searching; ui.query = "" }, modifier = Modifier.size(40.dp)) {
                    Icon(if (searching) Icons.Default.Close else Icons.Default.Search, if (searching) "Close search" else "Search")
                }
                FilledTonalIconButton(onClick = { ui.adding = true }, modifier = Modifier.size(40.dp)) { Icon(Icons.Default.Add, "Add a $what link") }
            }
        }
        if (recipes.isEmpty()) OutlinedButton(onClick = { ui.adding = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Add a $what link")
        }
        // How to add one, until the list has something in it: sharing in from another app where Gym
        // can receive shares (not on iPhone yet: that needs a share extension), else copying the link.
        if (recipes.isEmpty()) Text(
            if (com.gym.app.LocalAppPlatform.current.canReceiveShares) "Tip: on a $what in Chrome, Instagram or any app, tap Share → Gym."
            else "Tip: copy a $what's link (Share → Copy Link), then tap Add a $what link and paste it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (recipes.isNotEmpty()) {
            if (searching) OutlinedTextField(
                value = ui.query,
                onValueChange = { ui.query = it.take(40) },
                placeholder = { Text(if (ui.warmUps) "Search warm-ups" else "Search recipes") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = if (ui.query.isNotEmpty()) ({ IconButton(onClick = { ui.query = "" }) { Icon(Icons.Default.Close, "Clear search") } }) else null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val tagsInUse = remember(recipes) { recipes.flatMap { it.tags }.distinct().sorted() }
            // Warm-ups filter by muscle (in body order), recipes by tag.
            val musclesInUse = remember(recipes) { WARM_UP_MUSCLES.map { it.name }.filter { m -> recipes.any { m in it.muscles } } }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(
                        ui.favouritesOnly,
                        onClick = { ui.favouritesOnly = !ui.favouritesOnly },
                        label = { Text("Favourites") },
                        leadingIcon = { Icon(Icons.Default.Star, null, Modifier.size(16.dp)) },
                    )
                }
                if (ui.warmUps) {
                    items(musclesInUse) { m -> FilterChip(ui.muscle == m, onClick = { ui.muscle = if (ui.muscle == m) null else m }, label = { Text(muscleLabel(m)) }) }
                } else {
                    items(tagsInUse) { t -> FilterChip(ui.tag == t, onClick = { ui.tag = if (ui.tag == t) null else t }, label = { Text(t) }) }
                }
            }
        }
    }
}

/** The add-link and edit dialogs (shown above the Home screen). */
@Composable
fun RecipesDialogs(vm: GymViewModel, ui: RecipesUi, recipes: List<Recipe>) {
    if (ui.adding) {
        AddLinkDialog("", ui.warmUps, onDismiss = { ui.adding = false }) { text, warmUp, muscles ->
            ui.adding = false
            ui.warmUps = warmUp
            vm.recipes.addFromText(text, if (warmUp) KIND_WARM_UP else KIND_RECIPE, muscles)
        }
    }
    // A link shared into Gym from another app: recipe or warm-up?
    val shared by vm.sharedLink.collectAsState()
    shared?.let { text ->
        AddLinkDialog(text, ui.warmUps, onDismiss = { vm.sharedLink.value = null }) { link, warmUp, muscles ->
            vm.sharedLink.value = null
            ui.warmUps = warmUp
            vm.recipes.addFromText(link, if (warmUp) KIND_WARM_UP else KIND_RECIPE, muscles)
        }
    }
    ui.readingCaption?.let { post ->
        val clipboard = LocalClipboardManager.current
        CaptionDialog(post, onDismiss = { ui.readingCaption = null }, onFound = {
            ui.readingCaption = null
            clipboard.setText(AnnotatedString(it.joinToString("\n")))
            vm.recipes.sayCopied(it.size)
        })
    }
    ui.editing?.let { r ->
        val allTags = (RECIPE_TAG_SUGGESTIONS + recipes.flatMap { it.tags }).distinct()
        EditRecipeDialog(r, allTags, onDismiss = { ui.editing = null }, onSave = { ui.editing = null; vm.recipes.save(it) })
    }
}

@Composable
private fun RecipeCard(
    r: Recipe,
    copying: Boolean,
    onCopyIngredients: () -> Unit,
    addedBy: String,
    onFavourite: () -> Unit,
    onEdit: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit,
) {
    val uri = LocalUriHandler.current
    var menu by remember { mutableStateOf(false) }
    Card(
        onClick = { runCatching { uri.openUri(r.url) } },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 12.dp, bottom = 12.dp)) {
            Box(
                Modifier.size(76.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (r.isWarmUp) Icons.Default.SelfImprovement else Icons.Default.Restaurant, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                r.imageUrl?.let {
                    AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(76.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            // The title beside the star, and the details beside the other buttons: two 40 dp rows are
            // about the picture's height, so the card isn't taller than it.
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = onFavourite, modifier = Modifier.size(40.dp)) {
                        Icon(
                            if (r.favourite) Icons.Default.Star else Icons.Default.StarBorder,
                            if (r.favourite) "Remove from favourites" else "Add to favourites",
                            tint = if (r.favourite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "${r.site} · $addedBy · ${formatDateTime(r.addedAt).substringBefore(",")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (r.note.isNotBlank()) {
                            Text(r.note, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                        val labels = if (r.isWarmUp) r.muscles.map(::muscleLabel) else r.tags
                        if (labels.isNotEmpty()) {
                            Text(labels.joinToString("  ·  "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                    if (!r.isWarmUp) IconButton(onClick = onCopyIngredients, enabled = !copying, modifier = Modifier.size(40.dp)) {
                        if (copying) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.ContentCopy, "Copy ingredients", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box {
                        IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) { Icon(Icons.Default.MoreVert, if (r.isWarmUp) "Warm-up options" else "Recipe options") }
                        DropdownMenu(menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(if (r.isWarmUp) "Edit note & muscles" else "Edit note & tags") }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menu = false; onEdit() })
                            DropdownMenuItem(text = { Text("Reload picture & title") }, leadingIcon = { Icon(Icons.Default.Refresh, null) }, onClick = { menu = false; onRefresh() })
                            DropdownMenuItem(text = { Text("Remove") }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { menu = false; onDelete() })
                        }
                    }
                }
            }
        }
    }
}

/**
 * Saves a link as a recipe or a warm-up (with the muscles it's for). [initial] is a link shared in
 * from another app (then the field is filled and only the choice is left), or "" to paste one.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddLinkDialog(initial: String, initialWarmUp: Boolean, onDismiss: () -> Unit, onAdd: (String, Boolean, List<String>) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    var warmUp by remember { mutableStateOf(initialWarmUp) }
    var muscles by remember { mutableStateOf(emptyList<String>()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (initial.isEmpty()) focus.requestFocus() }
    val valid = firstUrl(text) != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.isEmpty()) "Add a link" else "Save this link") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!warmUp, onClick = { warmUp = false }, label = { Text("Recipe") },
                        leadingIcon = { Icon(Icons.Default.Restaurant, null, Modifier.size(16.dp)) })
                    FilterChip(warmUp, onClick = { warmUp = true }, label = { Text("Warm-up") },
                        leadingIcon = { Icon(Icons.Default.SelfImprovement, null, Modifier.size(16.dp)) })
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(2000) },
                    placeholder = { Text("Paste a link") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                if (warmUp) {
                    Text("For which muscles?", style = MaterialTheme.typography.labelLarge)
                    MuscleChips(muscles) { muscles = it }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(text, warmUp, muscles) }, enabled = valid) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Muscle chips for a warm-up (several can be picked). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MuscleChips(selected: List<String>, onChange: (List<String>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        WARM_UP_MUSCLES.forEach { m ->
            FilterChip(m.name in selected, onClick = { onChange(if (m.name in selected) selected - m.name else selected + m.name) }, label = { Text(m.label) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditRecipeDialog(recipe: Recipe, allTags: List<String>, onDismiss: () -> Unit, onSave: (Recipe) -> Unit) {
    var title by remember { mutableStateOf(recipe.title) }
    var note by remember { mutableStateOf(recipe.note) }
    var tags by remember { mutableStateOf(recipe.tags) }
    var muscles by remember { mutableStateOf(recipe.muscles) }
    var newTag by remember { mutableStateOf("") }
    val options = (allTags + tags).distinct()
    fun addTag() {
        val t = newTag.trim().replaceFirstChar { it.uppercase() }.take(24)
        if (t.isNotEmpty() && tags.none { it.equals(t, ignoreCase = true) }) tags = tags + t
        newTag = ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (recipe.isWarmUp) "Edit warm-up" else "Edit recipe") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(140) },
                    label = { Text("Title") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(300) },
                    label = { Text("Note") },
                    placeholder = { Text("e.g. double the protein, less salt") },
                    minLines = 2,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (recipe.isWarmUp) {
                    Text("Muscles", style = MaterialTheme.typography.labelLarge)
                    MuscleChips(muscles) { muscles = it }
                } else Text("Tags", style = MaterialTheme.typography.labelLarge)
                if (!recipe.isWarmUp) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    options.forEach { t ->
                        FilterChip(t in tags, onClick = { tags = if (t in tags) tags - t else tags + t }, label = { Text(t) })
                    }
                }
                if (!recipe.isWarmUp) Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newTag,
                        onValueChange = { newTag = it.take(24) },
                        placeholder = { Text("New tag") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addTag() }),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = ::addTag, enabled = newTag.isNotBlank()) { Icon(Icons.Default.Add, "Add tag") }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(recipe.copy(title = title.trim().ifEmpty { recipe.title }, note = note.trim(), tags = tags, muscles = muscles)) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
