package com.gym.app.ui

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gym.app.GymViewModel
import com.gym.app.LocalAppPlatform
import com.gym.app.ProgressGroup
import com.gym.app.ProgressPoint
import com.gym.app.ProgressRow
import com.gym.app.Target
import com.gym.app.TrendKind
import com.gym.app.changed
import com.gym.app.hadBest
import com.gym.app.exerciseKey
import com.gym.app.formatDateTime
import com.gym.app.matches
import com.gym.app.monthSummary
import com.gym.app.nowMillis
import com.gym.app.t
import com.gym.app.laggingPart
import com.gym.app.muscleName
import com.gym.app.BalancePeriod
import com.gym.app.muscleBalance
import com.gym.app.Muscle
import com.gym.app.MuscleLoad
import com.gym.app.progressRows
import com.gym.app.toCatalog
import com.gym.app.topText

private const val FOLDED_SETTING = "progress_folded"

/** The Progress tab's choices, kept while you switch tabs (and the folded groups across launches). */
class ProgressUi(private val platform: com.gym.app.AppPlatform) {
    // Starts on you, like the Muscle balance card above it.
    var both by mutableStateOf(false)
    /** "best", "up" or "new" while the summary filters the list. */
    var filter by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var folded by mutableStateOf(platform.loadSetting(FOLDED_SETTING)?.split(",")?.filter { it.isNotEmpty() }?.toSet() ?: emptySet())
        private set

    fun toggle(group: ProgressGroup) {
        folded = if (group.name in folded) folded - group.name else folded + group.name
        platform.saveSetting(FOLDED_SETTING, folded.joinToString(","))
    }
}

@Composable
fun rememberProgressUi(): ProgressUi {
    val platform = LocalAppPlatform.current
    return remember(platform) { ProgressUi(platform) }
}

/** What the Progress tab shows, worked out from the records (only while the tab is open). */
class ProgressData(
    val points: List<ProgressPoint>,
    val members: List<String>,
    val rows: List<ProgressRow>,
    val loads: List<MuscleLoad>,
    val now: Long,
)

/**
 * Collects the progress records and works out the rows and your muscle balance. Called only while
 * the Progress tab is showing, so the records aren't synced while you're elsewhere.
 */
@Composable
fun rememberProgressData(vm: GymViewModel): ProgressData {
    val points by vm.linkedProgress.collectAsState()
    val ownList by vm.ownExercises.list.collectAsState()
    val members = vm.members()
    val own = remember(ownList) { ownList.associate { exerciseKey(it.name) to it.toCatalog().muscle } }
    val ownAlso = remember(ownList) { ownList.mapNotNull { e -> e.toCatalog().alsoWorks?.let { exerciseKey(e.name) to it } }.toMap() }
    val rows = remember(points, members, own) { progressRows(points, members, own) }
    // Refreshed with the records, so a new month is picked up without leaving the tab.
    val now = remember(points) { nowMillis() }
    // Your own balance: with both of you, each muscle would show whoever trained it least.
    val loads = remember(points, own, ownAlso) {
        muscleBalance(points, listOf(vm.uid), now, BalancePeriod.Eight, own, ownAlso)?.loads.orEmpty()
    }
    return remember(points, members, rows, loads, now) { ProgressData(points, members, rows, loads, now) }
}

/**
 * Home's Progress tab as list items: your muscle balance, this month's summary, a search box, then
 * every exercise grouped by muscle (groups fold away), each with both people's latest top set and
 * how it changed since last time. One item per card, so only those on screen are drawn.
 */
fun LazyListScope.progressTab(
    vm: GymViewModel,
    ui: ProgressUi,
    data: ProgressData,
    hasHistory: Boolean,
    onBalance: () -> Unit,
    onOpen: (exerciseKey: String, variant: String) -> Unit,
) {
    if (data.points.isEmpty()) {
        item(key = "progress-empty") {
            // With finished workouts, an empty list just means the records are still loading.
            if (hasHistory) EmptyState("Loading…", "Getting your progress.")
            else EmptyState("No progress yet", "Finish a workout and each exercise shows up here with a chart.")
        }
        return
    }
    val members = data.members
    val who = if (ui.both && members.size > 1) members else listOf(vm.uid)
    val filter = ui.filter
    val shown = data.rows.filter { r ->
        r.matches(ui.query, vm::gymName) && when (filter) {
            "best" -> r.hadBest(who, data.now)
            "up" -> r.changed(TrendKind.Up, who, data.now)
            "new" -> r.changed(TrendKind.New, who, data.now)
            else -> true
        }
    }
    item(key = "progress-balance") { BalanceCard(data.loads, onBalance) }
    item(key = "progress-summary") {
        val summary = remember(data.rows, who, data.now) { monthSummary(data.rows, who, data.now) }
        SummaryCard(
            bests = summary.bests, up = summary.up, new = summary.new,
            showWho = members.size > 1, both = ui.both, onBoth = { ui.both = it; ui.filter = null },
            filter = filter, onFilter = { ui.filter = if (ui.filter == it) null else it },
        )
    }
    item(key = "progress-search") { SearchBox(ui.query, onChange = { ui.query = it }) }
    if (shown.isEmpty()) {
        item(key = "progress-none") {
            EmptyState("No matches", if (filter != null) "Nothing this month yet." else "No exercise matches \"${ui.query}\".")
        }
    }
    // While searching or filtering every group stays open, so matches are never hidden.
    val narrowed = ui.query.isNotBlank() || filter != null
    val byGroup = shown.groupBy { it.group }
    ProgressGroup.entries.forEach { group ->
        val inGroup = byGroup[group] ?: return@forEach
        val open = narrowed || group.name !in ui.folded
        item(key = "progress-group-${group.name}") {
            GroupHeader(group.label, inGroup.size, inGroup.maxOf { it.lastAt }, open, enabled = !narrowed) { ui.toggle(group) }
        }
        if (open) {
            items(inGroup, key = { "progress-row-${it.exerciseKey}|${it.variant}" }) { row ->
                ProgressRowCard(vm, row, members) { onOpen(row.exerciseKey, row.variant) }
            }
        }
    }
}

/** Opens Muscle balance: the sets per muscle that Suggest a plan works from, as a chart. */
@Composable
private fun BalanceCard(loads: List<MuscleLoad>, onClick: () -> Unit) {
    val heat = remember(loads) { heatOf(loads) }
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (heat.isEmpty()) {
                Icon(Icons.Default.BarChart, null, tint = MaterialTheme.colorScheme.primary)
            } else {
                // Front and back, warmer for more sets in the last 8 weeks.
                BodyHeatMap(heat, showLabels = false)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t("Muscle balance"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    if (heat.isEmpty()) t("Sets per muscle and per week") else t("Yours, last 8 weeks: the warmer, the more sets"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // As Suggest a plan sees it: the least trained muscle (core left out; it's rarely planned).
                // Plus the part furthest behind in its group (abs next to obliques), as Suggest shows it.
                if (heat.isNotEmpty()) {
                    val least = loads.filter { it.muscle != Muscle.Core }.minByOrNull { it.sets }
                    val behind = laggingPart(loads)
                    listOfNotNull(
                        least?.let { t("Least trained: {0}", muscleName(it.muscle)) },
                        behind?.let { t("{0} behind", t(it.label)) },
                    ).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** This month in two short lines: the title with Me / Both, then bests, went up and new (tap to filter). */
@Composable
private fun SummaryCard(
    bests: Int, up: Int, new: Int,
    showWho: Boolean, both: Boolean, onBoth: (Boolean) -> Unit,
    filter: String?, onFilter: (String) -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("This month", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (showWho) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(!both, onClick = { onBoth(false) }, label = { Text(t("Me")) })
                        FilterChip(both, onClick = { onBoth(true) }, label = { Text(t("Both")) })
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Stat("$bests", if (bests == 1) "best" else "bests", Icons.Default.EmojiEvents, selected = filter == "best", modifier = Modifier.weight(1f)) { onFilter("best") }
                Stat("$up", "up", null, selected = filter == "up", modifier = Modifier.weight(1f)) { onFilter("up") }
                Stat("$new", "new", null, selected = filter == "new", modifier = Modifier.weight(1f)) { onFilter("new") }
            }
            if (filter != null) {
                Text(
                    "Only exercises that ${when (filter) { "best" -> "hit a new best"; "up" -> "went up"; else -> "are new" }} this month · tap again for all",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** "🏆 4 bests" / "4 up ›" on one line; tappable ones filter the list. */
@Composable
private fun Stat(
    value: String, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, selected: Boolean,
    modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
) {
    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Row(
        modifier.clip(RoundedCornerShape(8.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 4.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(4.dp))
        }
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = tint)
        Spacer(Modifier.width(4.dp))
        Text(
            label + if (onClick != null) " ›" else "",
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** A slim search field (about 40 dp tall instead of a full text field's 56). */
@Composable
private fun SearchBox(query: String, onChange: (String) -> Unit) {
    val style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface)
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 40.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Search, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                if (query.isEmpty()) Text("Search exercises, grips, machines", style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    value = query,
                    onValueChange = onChange,
                    singleLine = true,
                    textStyle = style,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search exercises" },
                )
            }
            if (query.isNotEmpty()) IconButton(onClick = { onChange("") }, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.Close, "Clear search", Modifier.size(18.dp)) }
        }
    }
}

@Composable
private fun GroupHeader(label: String, count: Int, lastAt: Long, open: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, onClick = onToggle).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "${if (count == 1) "1 exercise" else "$count exercises"} · last ${formatDateTime(lastAt).substringBefore(",")}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (enabled) Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, if (open) "Fold $label" else "Show $label")
    }
}

@Composable
private fun ProgressRowCard(vm: GymViewModel, row: ProgressRow, members: List<String>, onClick: () -> Unit) {
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(row.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                listOfNotNull(
                    row.target?.takeIf { Target.of(it.region).size > 1 }?.label,
                    if (row.sessions == 1) "1 session" else "${row.sessions} sessions",
                    formatDateTime(row.lastAt).substringBefore(","),
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            members.forEachIndexed { i, m ->
                val p = row.people[m] ?: return@forEachIndexed
                val accent = if (i == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(vm.nameOf(m), style = MaterialTheme.typography.bodyMedium, color = accent, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(84.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(p.latest.topText, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    if (p.best) Icon(Icons.Default.EmojiEvents, "New best", Modifier.size(16.dp).padding(end = 2.dp), tint = accent)
                    Text(
                        p.trend.text,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (p.trend.kind == TrendKind.Up) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (p.trend.kind == TrendKind.Up) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
