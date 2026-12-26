package com.gym.app.ui

import com.gym.app.tn
import com.gym.app.t
import com.gym.app.yourDays
import androidx.compose.material3.FilledIconButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import kotlin.math.PI
import kotlin.math.sin
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import com.gym.app.GymLocation
import com.gym.app.GymViewModel
import com.gym.app.matches
import com.gym.app.exerciseLabel
import com.gym.app.nowMillis
import com.gym.app.workoutCalendar
import com.gym.app.weekLabels
import com.gym.app.Partnership
import com.gym.app.Plan
import com.gym.app.Screen
import com.gym.app.Workout
import com.gym.app.formatDateTime
import com.gym.app.formatDuration

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(vm: GymViewModel) {
    val partnership by vm.partnership.collectAsState()
    val plans by vm.plans.collectAsState()
    val workouts by vm.workouts.collectAsState()
    val historyLimit by vm.historyLimit.collectAsState()
    val tab = vm.homeTab
    val recipes by vm.recipes.list.collectAsState()
    val recipesUi = rememberRecipesUi(vm)
    val progressUi = rememberProgressUi()
    // Only while the Progress tab shows, so its records aren't synced while you're elsewhere.
    val progressData = if (tab == 2) rememberProgressData(vm) else null
    var menuOpen by remember { mutableStateOf(false) }
    var suggesting by remember { mutableStateOf(false) }
    var choosingDay by remember { mutableStateOf(false) }
    // Your usual days, from History (Quick start offers them).
    val days = remember(workouts, vm.uid) { yourDays(workouts, vm.uid, nowMillis()) }
    var query by rememberSaveable { mutableStateOf("") }
    var gymFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val gyms by vm.gyms.list.collectAsState()
    val starter = rememberWorkoutStarter(vm)
    fun start(plan: Plan?) = starter.start(plan)

    // Only a workout I'm in blocks starting another; my partner's t("Just me") one can be joined instead.
    val active = vm.myActive(workouts)
    val partnerSolo = if (active == null) vm.partnerSolo(workouts) else null
    // My partner's finished t("Just me") workouts are theirs alone; only ones I was in are in my history.
    val history = workouts.filter { it.finishedAt != null && it.includes(vm.uid) }

    // The title bar slides away while you scroll down a long list and comes back on the way up;
    // the tabs below it stay pinned.
    val barScroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(barScroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                scrollBehavior = barScroll,
                title = { Text("Gym", fontWeight = FontWeight.Bold) },
                actions = {
                    // Paired: the two of you as small avatars (the full card is only needed for the code).
                    if (vm.hasPartner()) PairAvatars(vm)
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, t("More")) }
                        DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(t("Gyms")) },
                                onClick = { menuOpen = false; vm.navigate(Screen.Gyms) },
                            )
                            DropdownMenuItem(
                                text = { Text(t("Settings")) },
                                onClick = { menuOpen = false; vm.navigate(Screen.Settings) },
                            )
                        }
                    }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!vm.hasPartner()) item { PartnerCard(partnership, vm) }
            if (active != null) {
                item {
                    ActiveWorkoutCard(active, if (active.isSolo) t("Your workout in progress") else t("Workout in progress")) {
                        vm.navigate(Screen.Workout(active.id))
                    }
                }
            }
            if (partnerSolo != null) {
                item {
                    val who = vm.nameOf(partnerSolo.people.first())
                    ActiveWorkoutCard(partnerSolo, t("{0} is training", who), actionLabel = t("Join"), onAction = {
                        vm.edits.joinWorkout(partnerSolo)
                        vm.navigate(Screen.Workout(partnerSolo.id))
                    }) { vm.navigate(Screen.Workout(partnerSolo.id)) }
                }
            }
            // The tabs stay at the top while the list scrolls under them.
            stickyHeader(key = "tabs") {
                PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.surface) {
                    HomeTab(t("Plans"), tab == 0) { vm.homeTab = 0 }
                    HomeTab(t("History"), tab == 1) { vm.homeTab = 1 }
                    HomeTab(t("Progress"), tab == 2) { vm.homeTab = 2 }
                    HomeTab(t("Saved"), tab == 3) { vm.homeTab = 3 }
                }
            }
            if (tab == 0) {
                if (active != null) {
                    // U9: say why the start buttons are greyed out.
                    item {
                        Text(
                            t("Finish or discard the workout in progress to start another."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // Ways to start, side by side so the plans show without scrolling.
                item(key = "actions") {
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionTile(
                            Icons.Default.Bolt, t("Quick start"), if (days.isEmpty()) t("No plan") else t("Your days"),
                            enabled = active == null, modifier = Modifier.weight(1f),
                        ) { if (days.isEmpty()) start(null) else choosingDay = true }
                        ActionTile(Icons.Default.Lightbulb, t("Suggest"), t("For today"), modifier = Modifier.weight(1f)) { suggesting = true }
                    }
                }
                item(key = "plansHeader") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("Plans"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.navigate(Screen.EditPlan(null)) }) {
                            Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(t("New plan"))
                        }
                    }
                }
                if (plans.isEmpty()) {
                    item { EmptyState(t("No plans yet"), t("Make a training plan with the exercises you both do.")) }
                }
                items(plans, key = { it.id }) { plan ->
                    PlanCard(
                        plan,
                        canStart = active == null,
                        onStart = { start(plan) },
                        onEdit = { vm.navigate(Screen.EditPlan(plan.id)) },
                        onDuplicate = { vm.duplicatePlan(plan) },
                    )
                }
            } else if (tab == 3) {
                recipesTab(vm, recipesUi, recipes)
            } else if (tab == 2) {
                progressTab(
                    vm, progressUi, progressData!!, hasHistory = history.isNotEmpty(),
                    onBalance = { vm.navigate(Screen.MuscleBalance(both = false)) }, // the card shows your own balance
                ) { key, variant -> vm.navigate(Screen.Progress(key, variant)) }
            } else {
                if (history.isEmpty()) {
                    item { EmptyState(t("No workouts yet"), t("Finished workouts show up here.")) }
                } else {
                    // U8: how often you've trained lately, then search and filter.
                    item(key = "calendar") { WeekCalendar(history) }
                    item(key = "search") {
                        HistorySearch(query, { query = it }, gyms, gymFilter, { gymFilter = it })
                    }
                }
                val shown = history.filter {
                    (gymFilter == null || (it.gymId ?: vm.homeGymId()) == gymFilter) && it.matches(query, vm.gymName(it.gymId))
                }
                if (history.isNotEmpty() && shown.isEmpty()) {
                    item { EmptyState(t("No matches"), t("Nothing in these workouts matches. Older ones can be loaded below.")) }
                }
                items(shown, key = { it.id }) { w ->
                    HistoryCard(
                        w,
                        gymName = vm.gymName(w.gymId).takeIf { gyms.size > 1 },
                        solo = w.isSolo && vm.hasPartner(),
                    ) {
                        vm.navigate(Screen.Workout(w.id))
                    }
                }
                if (workouts.size >= historyLimit) {
                    item(key = "older") {
                        TextButton(onClick = vm::showOlderWorkouts, modifier = Modifier.fillMaxWidth()) {
                            Text(t("Show older workouts"))
                        }
                    }
                }
            }
        }
    }

    RecipesDialogs(vm, recipesUi, recipes)

    starter.Dialogs()
    if (choosingDay) {
        YourDaysDialog(
            vm = vm,
            days = days,
            onDay = { choosingDay = false; starter.startDay(it) },
            onEmpty = { choosingDay = false; start(null) },
            onDismiss = { choosingDay = false },
        )
    }
    if (suggesting) SuggestPlanDialog(
        vm, hasHistory = history.isNotEmpty(), canStart = active == null,
        onStart = starter::startSuggested, onDismiss = { suggesting = false },
    )

}

@Composable
private fun PartnerCard(partnership: Partnership?, vm: GymViewModel) {
    val members = vm.members()
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                Avatar(vm.nameOf(members[0]), MaterialTheme.colorScheme.primary)
                if (members.size > 1) {
                    Box(Modifier.offset(x = 26.dp)) { Avatar(vm.nameOf(members[1]), MaterialTheme.colorScheme.tertiary) }
                }
            }
            Spacer(Modifier.width(if (members.size > 1) 42.dp else 16.dp))
            Column(Modifier.weight(1f)) {
                if (members.size > 1) {
                    Text("${vm.nameOf(members[0])} & ${vm.nameOf(members[1])}", style = MaterialTheme.typography.titleMedium)
                    Text(t("Training together"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(t("Waiting for your partner"), style = MaterialTheme.typography.titleMedium)
                    Text(t("Ask them to join with this code:"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    PairCode(partnership?.code.orEmpty())
                }
            }
        }
    }
}

/** The pair code, big, with a Share button to send it to your partner. */
@Composable
fun PairCode(code: String) {
    val platform = com.gym.app.LocalAppPlatform.current
    if (code.isEmpty()) {
        // Your partner just left, or the pair is still loading.
        Text(t("Getting a code… This needs internet."), style = MaterialTheme.typography.bodyMedium)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            code,
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = {
            platform.shareText(t("Join me on Gym: sign in, choose \"Join my partner\" and enter the code {0}", code))
        }) {
            Icon(Icons.Default.Share, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(t("Share"))
        }
    }
}

@Composable
fun Avatar(name: String, color: Color, size: Int = 40) {
    Box(
        Modifier.size(size.dp).background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.take(1).uppercase(),
            color = MaterialTheme.colorScheme.surface,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
private fun ActiveWorkoutCard(
    workout: Workout,
    label: String,
    actionLabel: String = t("Resume"),
    onAction: (() -> Unit)? = null,
    onResume: () -> Unit,
) {
    Card(
        onClick = onResume,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(workout.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Button(onClick = onAction ?: onResume) { Text(actionLabel) }
        }
    }
}

/**
 * One plan in a single compact row: name and exercises, with Start on the right. Tapping the card
 * edits it; ⋮ has Edit and Duplicate.
 */
@Composable
private fun PlanCard(plan: Plan, canStart: Boolean, onStart: () -> Unit, onEdit: () -> Unit, onDuplicate: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(onClick = onEdit, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(plan.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (plan.exercises.isEmpty()) t("No exercises")
                    else plan.exercises.joinToString(", ") { exerciseLabel(it.name, it.oneSide, it.grip, it.hold) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                listOfNotNull(
                    t("Warm-up").takeUnless { plan.warmUp.isEmpty },
                    t("Cool-down").takeUnless { plan.mobility.isEmpty },
                ).takeIf { it.isNotEmpty() }?.let {
                    Text("+ " + it.joinToString(" & ").lowercase().replaceFirstChar { c -> c.uppercase() }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, t("Plan options")) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(t("Edit")) }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text(t("Duplicate")) }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) }, onClick = { menu = false; onDuplicate() })
                }
            }
            FilledIconButton(onClick = onStart, enabled = canStart, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Default.PlayArrow, t("Start {0}", plan.name))
            }
        }
    }
}

@Composable
private fun HistoryCard(workout: Workout, gymName: String?, solo: Boolean = false, onClick: () -> Unit) {
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                formatDateTime(workout.startedAt) + "  ·  " + formatDuration(workout.startedAt, workout.finishedAt ?: workout.startedAt),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(workout.name, style = MaterialTheme.typography.titleMedium)
            val where = listOfNotNull(gymName, if (solo) t("Just me") else null)
            if (where.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (gymName != null) Icons.Default.Place else Icons.Default.Person, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Text(where.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (workout.exercises.isNotEmpty()) {
                Text(
                    workout.exercises.joinToString(", ") { exerciseLabel(it.name, it.oneSide, it.grip, it.hold) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** This week's days on one line (filled = trained); tapped open, the last 8 weeks with each week's count. */
@Composable
private fun WeekCalendar(history: List<Workout>) {
    val weeks = remember(history) { workoutCalendar(history.map { it.startedAt }, nowMillis(), weeks = 8) }
    val filled = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    var open by rememberSaveable { mutableStateOf(false) }
    Card(onClick = { open = !open }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            val thisWeek = weeks.last().total
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    t("This week: {0} · last 8 weeks: {1}", tn(thisWeek, "1 workout", "{0} workouts"), weeks.sumOf { it.total }),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    if (open) t("Show this week only") else t("Show the last 8 weeks"),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            if (!open) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    t("M T W T F S S").split(" ").forEachIndexed { i, day ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(day, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Box(Modifier.size(14.dp).background(if (weeks.last().perDay[i] > 0) filled else empty, RoundedCornerShape(3.dp)))
                        }
                    }
                }
                return@Column
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    t("M T W T F S S").split(" ").forEach {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.height(14.dp))
                    }
                }
                val labels = weekLabels(weeks)
                weeks.forEachIndexed { i, week ->
                    val current = i == weeks.lastIndex
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        week.perDay.forEach { n ->
                            Box(Modifier.size(14.dp).background(if (n > 0) filled else empty, RoundedCornerShape(3.dp)))
                        }
                        Text(
                            "${week.total}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                            color = if (week.total > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Which week: the Monday's date, with the month where it changes; this week in colour.
                        val (day, month) = labels[i]
                        Text(
                            day,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(month.orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** Search by workout, exercise or gym name, plus a gym filter when you have more than one gym. */
@Composable
private fun HistorySearch(
    query: String,
    onQuery: (String) -> Unit,
    gyms: List<GymLocation>,
    gymFilter: String?,
    onGymFilter: (String?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { onQuery(it.take(40)) },
            placeholder = { Text(t("Search workouts or exercises")) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { onQuery("") }) { Icon(Icons.Default.Close, t("Clear search")) } }) else null,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (gyms.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { FilterChip(gymFilter == null, onClick = { onGymFilter(null) }, label = { Text(t("All gyms")) }) }
                items(gyms, key = { it.id }) { g ->
                    FilterChip(gymFilter == g.id, onClick = { onGymFilter(g.id) }, label = { Text(g.name) })
                }
            }
        }
    }
}

/** A compact start button: icon, title and one line of detail. */
@Composable
private fun ActionTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    detail: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    // Half the width each: the icon sits in a tinted circle beside the text, so the tile stays low.
    OutlinedCard(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxHeight()) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(36.dp).background(
                    if (enabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                    CircleShape,
                ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(20.dp), tint = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The two of you, overlapping, in the top bar. */
@Composable
private fun PairAvatars(vm: GymViewModel) {
    val members = vm.members()
    // The other Easter egg: a tap turns your initials into 6 and 9, and another turns them back (no
    // ripple, so nothing gives it away). They stay that way on this phone, also after a restart.
    val platform = com.gym.app.LocalAppPlatform.current
    var numbers by remember { mutableStateOf(platform.loadSetting(SIX_NINE_SETTING) == "true") }
    val turn by animateFloatAsState(if (numbers) 1f else 0f, tween(600))
    val tap = Modifier.clickable(remember { MutableInteractionSource() }, indication = null) {
        numbers = !numbers
        platform.saveSetting(SIX_NINE_SETTING, numbers.toString())
    }
    // Each circle spins once, growing a little and shrinking back; what's in it changes halfway.
    val spin = Modifier.graphicsLayer {
        rotationZ = turn * 360f
        val size = 1f + 0.25f * sin(turn * PI.toFloat())
        scaleX = size
        scaleY = size
    }
    val swapped = turn > 0.5f
    Box(tap.padding(end = 4.dp).height(48.dp).width(54.dp), contentAlignment = Alignment.CenterStart) {
        Box(spin) { Avatar(if (swapped) "6" else vm.nameOf(members[0]), MaterialTheme.colorScheme.primary, size = 32) }
        members.getOrNull(1)?.let {
            Box(Modifier.offset(x = 22.dp).then(spin)) { Avatar(if (swapped) "9" else vm.nameOf(it), MaterialTheme.colorScheme.tertiary, size = 32) }
        }
    }
}

private const val SIX_NINE_SETTING = "sixNine"

/**
 * A Home tab with less side padding than the default, so all four names stay on one line even with
 * the phone's text size turned up.
 */
@Composable
private fun HomeTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Tab(
        selected, onClick = onClick,
        selectedContentColor = MaterialTheme.colorScheme.primary,
        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 14.dp),
        )
    }
}

@Composable
fun EmptyState(title: String, body: String) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
