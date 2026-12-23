package com.gym.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import com.gym.app.t
import com.gym.app.REST_DAYS
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gym.app.BalancePeriod
import com.gym.app.BalanceWeek
import com.gym.app.GymViewModel
import com.gym.app.Muscle
import com.gym.app.MuscleLoad
import com.gym.app.exerciseKey
import com.gym.app.muscleBalance
import com.gym.app.nowMillis
import com.gym.app.toCatalog

/**
 * Progress → Muscle balance: sets per muscle over a period as bars, least trained first, as Suggest a
 * plan counts them. Tap a muscle for its parts and its sets per week. In teal what's yours, in violet
 * your partner's; for both of you, each bar is whoever trained that muscle least.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MuscleBalanceScreen(vm: GymViewModel, startBoth: Boolean) {
    val points by vm.progress.collectAsState()
    val ownList by vm.ownExercises.list.collectAsState()
    val own = remember(ownList) { ownList.associate { exerciseKey(it.name) to it.toCatalog().muscle } }
    val ownAlso = remember(ownList) { ownList.mapNotNull { e -> e.toCatalog().alsoWorks?.let { exerciseKey(e.name) to it } }.toMap() }
    val members = vm.members()
    val hasPartner = members.size > 1
    var both by rememberSaveable { mutableStateOf(startBoth && hasPartner) }
    var period by rememberSaveable { mutableStateOf(BalancePeriod.Eight) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val who = if (both) members else listOf(vm.uid)
    val now = remember(points) { nowMillis() }
    val balance = remember(points, who, period, own, ownAlso) { muscleBalance(points, who, now, period, own, ownAlso) }
    val me = MaterialTheme.colorScheme.primary
    val partner = MaterialTheme.colorScheme.tertiary
    fun colorOf(uid: String?) = if (uid == null || uid == vm.uid) me else partner

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Muscle balance") },
                navigationIcon = { IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                // Wrapped rather than scrolling, so every choice shows at large text.
                // Each group stays together, so with larger text the periods move to a second line as one.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (hasPartner) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(!both, onClick = { both = false }, label = { Text(t("Me")) })
                        FilterChip(both, onClick = { both = true }, label = { Text(t("Both")) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BalancePeriod.entries.forEach { p ->
                            FilterChip(period == p, onClick = { period = p }, label = { Text(p.short) })
                        }
                    }
                }
            }
            if (balance == null) {
                item {
                    if (points.isEmpty()) EmptyState("Loading…", "Getting your workouts.")
                    else EmptyState("Nothing yet", "Finish a workout and its sets show up here per muscle.")
                }
                return@LazyColumn
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Sets in the last ${period.label} · ${balance.workouts} workout${if (balance.workouts == 1) "" else "s"}, least trained first",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        if (both) "Each muscle counts whoever of you trained it least, in their colour; grey when it's the same for both. Tap a muscle for its parts and weeks. The body map shows one person: pick Me to see it."
                        else "Tap a muscle for its parts and weeks.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // One body: with both of you each muscle would be whoever trained it least, which no one is.
            if (!both) item(key = "heat") {
                var big by remember { mutableStateOf(false) }
                val heat = heatOf(balance.loads)
                if (big) BodyHeatMapDialog(heat) { big = false }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BodyHeatMap(heat, Modifier.clickable(onClickLabel = t("Make it bigger")) { big = true })
                    HeatLegend()
                }
            }
            val max = balance.loads.maxOf { it.sets }.coerceAtLeast(1.0)
            items(balance.loads, key = { it.muscle.name }) { load ->
                val resting = load.muscle in balance.resting
                val isOpen = open == load.muscle.name
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.fillMaxWidth().clickable { open = if (isOpen) null else load.muscle.name }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // The same for both of you: grey, and "Both".
                        val color = if (load.even) MaterialTheme.colorScheme.outline else colorOf(load.lowest)
                        val label = if (!both) null else if (load.even) "Both" else load.lowest?.let(vm::nameOf)
                        MuscleBar(load, max, color, resting, label, isOpen)
                        if (isOpen) {
                            PartBars(load, color)
                            WeekBars(balance.weeks.getValue(load.muscle), who, ::colorOf)
                        }
                    }
                }
            }
            if (balance.resting.isNotEmpty()) {
                item {
                    Text(
                        if (both) "Faded: trained by either of you in the last $REST_DAYS days. Suggest a plan leaves these out."
                        else "Faded: trained in the last $REST_DAYS days. Suggest a plan leaves these out.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (both) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        (members.map { vm.nameOf(it) to colorOf(it) } + ("Both the same" to MaterialTheme.colorScheme.outline)).forEach { (name, c) ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.size(10.dp).background(c, CircleShape))
                                Text(name, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One muscle: name, a bar scaled to the most-trained muscle, and its sets (and whose, for both). */
@Composable
private fun MuscleBar(load: MuscleLoad, max: Double, color: Color, resting: Boolean, who: String?, open: Boolean) {
    Column(Modifier.alpha(if (resting) 0.5f else 1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(load.muscle.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(
                // "Graciela · 0 sets · just trained": whose count it is first, then that the muscle was
                // just worked (by either of you), so 0 sets and resting don't read as one claim.
                listOfNotNull(who, setsLabel(load.sets), "just trained".takeIf { resting }).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(
                if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                if (open) "Hide ${load.muscle.label} details" else "Show ${load.muscle.label} details",
                Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Bar((load.sets / max).toFloat(), color, height = 10)
    }
}

/** Legs, back and shoulders: a smaller bar per part, scaled to the busiest part. */
@Composable
private fun PartBars(load: MuscleLoad, color: Color) {
    if (load.targets.size < 2) return
    val max = load.targets.maxOf { it.sets }.coerceAtLeast(1.0)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        load.targets.forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t.target.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(92.dp))
                Box(Modifier.weight(1f)) { Bar((t.sets / max).toFloat(), color.copy(alpha = 0.75f), height = 6) }
                Text(formatSets(t.sets), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(32.dp))
            }
        }
    }
}

/** Sets per week, oldest on the left: one column per person, side by side. */
@Composable
private fun WeekBars(weeks: List<BalanceWeek>, who: List<String>, colorOf: (String) -> Color) {
    val max = weeks.maxOf { w -> who.maxOf { w.sets[it] ?: 0.0 } }.coerceAtLeast(1.0)
    val total = weeks.sumOf { w -> who.sumOf { w.sets[it] ?: 0.0 } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Sets per week", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (total == 0.0) {
            Text("None in this period.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return
        }
        val track = MaterialTheme.colorScheme.surfaceContainerHighest
        Row(Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
            weeks.forEach { w ->
                Row(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(1.dp), verticalAlignment = Alignment.Bottom) {
                    who.forEach { u ->
                        val n = w.sets[u] ?: 0.0
                        Box(
                            Modifier.weight(1f)
                                .fillMaxHeight(if (n == 0.0) 0.04f else (n / max).toFloat())
                                .background(if (n == 0.0) track else colorOf(u), RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)),
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(shortDay(weeks.first().monday), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("This week", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Bar(fraction: Float, color: Color, height: Int) {
    Box(Modifier.fillMaxWidth().height(height.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)) {
        if (fraction > 0f) Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).fillMaxHeight().background(color, CircleShape))
    }
}

/** "26 Oct" */
private fun shortDay(date: kotlinx.datetime.LocalDate): String =
    date.toString().takeLast(2).trimStart('0') + " " + com.gym.app.monthShort(date.month)
