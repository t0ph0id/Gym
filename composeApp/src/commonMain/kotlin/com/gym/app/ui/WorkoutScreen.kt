package com.gym.app.ui

import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Link
import com.gym.app.circuitRuns
import com.gym.app.circuitProgress
import com.gym.app.nextInCircuit
import com.gym.app.t
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.items
import com.gym.app.formatDuration
import com.gym.app.warmUpsFor
import com.gym.app.workoutMuscles
import com.gym.app.toCatalog
import com.gym.app.GymViewModel
import com.gym.app.Loading
import com.gym.app.LocalAppPlatform
import com.gym.app.Screen
import com.gym.app.Workout
import com.gym.app.WorkoutSet
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.first
import com.gym.app.exerciseKey
import com.gym.app.defaultSetup
import com.gym.app.pastSetups
import com.gym.app.formatDateTime
import com.gym.app.CardioExtra
import com.gym.app.matchCardio
import com.gym.app.nowMillis
import com.gym.app.summary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutScreen(vm: GymViewModel, workoutId: String) {
    val found by remember(workoutId) { vm.workout(workoutId) }.collectAsState(null)
    val sets by remember(workoutId) { vm.sets(workoutId) }.collectAsState(emptyList())
    val partnership by vm.partnership.collectAsState()
    val workout = found?.value
    // The people in this workout: both of you, or one for a "Just me" workout.
    val members = remember(partnership, workout?.people) { workout?.let { vm.members(it) } ?: vm.members() }
    // My partner, when they're not in this workout (mine on my own, or theirs I haven't joined).
    val outsider = remember(partnership, workout?.people) { vm.members().drop(1).firstOrNull { workout?.includes(it) == false } }
    val starter = rememberWorkoutStarter(vm)
    val active = workout?.finishedAt == null
    // A finished workout opens read-only (no stray edits while looking back); Edit unlocks it.
    var editing by rememberSaveable(workoutId) { mutableStateOf(false) }
    val readOnly = !active && !editing
    // Live: how long it's been running, updated every half minute.
    var now by remember { mutableStateOf(nowMillis()) }
    LaunchedEffect(active) { while (active) { now = nowMillis(); delay(30_000) } }

    var confirmFinish by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var addingExercise by remember { mutableStateOf(false) }
    /** true = adding to the warm-up, false = the cool-down. */
    var addingCircuit by remember { mutableStateOf<Boolean?>(null) }
    var choosingGym by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var repeating by remember { mutableStateOf(false) }
    val workouts by vm.workouts.collectAsState()
    var menuOpen by remember { mutableStateOf(false) }
    val gyms by vm.gyms.list.collectAsState()
    val memory by vm.memory.collectAsState()

    val restEndsAt by vm.rest.endsAt.collectAsState()
    val emomRunning by vm.emom.running.collectAsState()
    // Saved warm-up routines for the muscles this workout trains (from the Saved tab).
    val savedLinks by vm.recipes.list.collectAsState()
    val ownList by vm.ownExercises.list.collectAsState()
    val savedWarmUps = remember(savedLinks, ownList, workout?.exercises) {
        workout?.let { w -> warmUpsFor(savedLinks, workoutMuscles(w, ownList.associate { exerciseKey(it.name) to it.toCatalog().muscle })) }.orEmpty()
    }
    var showingWarmUps by remember { mutableStateOf(false) }
    val platform = LocalAppPlatform.current
    // The screen stays on while the workout is running (phones on a bench time out mid-set).
    DisposableEffect(active, workout != null) {
        platform.keepScreenOn(active && workout != null)
        onDispose { platform.keepScreenOn(false) }
    }
    // Corrections to a finished workout: when you leave it, its charts, bests and remembered weights
    // are worked out again if any sets or exercises changed since it was opened.
    var opened by remember(workoutId) { mutableStateOf<Any?>(null) }
    LaunchedEffect(workoutId) { opened = fingerprint(vm.workout(workoutId).first().value, vm.sets(workoutId).first()) }
    val latest by rememberUpdatedState(fingerprint(workout, sets))
    val wasFinished by rememberUpdatedState(workout?.finishedAt != null)
    DisposableEffect(workoutId) {
        onDispose { if (wasFinished && opened != null && latest != opened) vm.refreshFinished(workoutId) }
    }
    // Cardio from my watch: fills warm-up/cool-down moves that match by kind and time (now, and every
    // few minutes while the workout runs, as the watch syncs); unmatched sessions are offered below.
    var cardioExtras by remember(workoutId) { mutableStateOf(emptyList<CardioExtra>()) }
    val includesMe = workout?.includes(vm.uid) == true
    LaunchedEffect(workoutId, includesMe, active) {
        if (!includesMe || !platform.canReadHealth) return@LaunchedEffect
        while (true) {
            val w = vm.workout(workoutId).first().value ?: break
            val now = nowMillis()
            // Up to 3 hours before starting it in the app, and 90 minutes after finishing (cool-down).
            val to = minOf(now, (w.finishedAt ?: now) + 90 * 60_000L)
            val sessions = platform.healthSessions(w.startedAt - 3 * 60 * 60_000L, to, ask = false)
            if (sessions != null) {
                val m = matchCardio(w, vm.sets(workoutId).first(), sessions, now, vm.dismissedCardio)
                if (m.fills.isNotEmpty()) vm.edits.fillCardio(w, m.fills)
                cardioExtras = m.extras
            }
            if (w.finishedAt != null && now - w.finishedAt > 90 * 60_000L) break
            delay(3 * 60_000L)
        }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Scaffold(
        bottomBar = {
            val emom = emomRunning?.takeIf { it.workoutId == workout?.id }
            if (emom != null) EmomBar(emom, onExtend = { by -> workout?.let { vm.edits.extendEmom(it, sets, by) } }, onStop = { vm.emom.stop() })
            else restEndsAt?.let { end -> RestBar(end, onAdjust = vm.rest::adjust, onSkip = { vm.rest.stop() }) }
        },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(workout?.name ?: t("Workout"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (workout != null) {
                            // One line, however big the phone's font is (it used to wrap next to Finish).
                            val done = workout.exercises.count { ex -> sets.filter { it.exerciseId == ex.id }.let { it.isNotEmpty() && it.all { s -> s.done } } }
                            Text(
                                if (active) t("Live · {0} · {1} of {2} done", formatDuration(workout.startedAt, now), done, workout.exercises.size)
                                else formatDateTime(workout.startedAt),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
                actions = {
                    if (workout != null) {
                        if (active) {
                            Button(onClick = { confirmFinish = true }) { Text(t("Finish")) }
                        } else if (editing) {
                            Button(onClick = { editing = false }) { Text(t("Done")) }
                        } else {
                            IconButton(onClick = { editing = true }) { Icon(Icons.Default.Edit, t("Edit workout")) }
                        }
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, t("Workout options")) }
                            DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(t("Rename")) },
                                    leadingIcon = { Icon(Icons.Default.Edit, null) },
                                    onClick = { menuOpen = false; renaming = true },
                                )
                                if (active && outsider != null && workout.includes(vm.uid)) DropdownMenuItem(
                                    text = { Text(t("Add {0}", vm.nameOf(outsider))) },
                                    leadingIcon = { Icon(Icons.Default.PersonAdd, null) },
                                    onClick = { menuOpen = false; vm.edits.joinWorkout(workout, outsider) },
                                )
                                if (!active) DropdownMenuItem(
                                    text = { Text(t("Repeat this workout")) },
                                    leadingIcon = { Icon(Icons.Default.Replay, null) },
                                    onClick = { menuOpen = false; repeating = true },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (active) t("Discard workout") else t("Delete workout")) },
                                    leadingIcon = { Icon(Icons.Default.Delete, null) },
                                    onClick = {
                                        menuOpen = false
                                        // A running workout can be brought back with Undo; a finished one asks first.
                                        if (active) vm.discardWorkout(workout, sets) else confirmDelete = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { pad ->
        when {
            found == null -> Loading(Modifier.padding(pad))
            workout == null -> Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                Text(t("This workout was deleted."), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> {
                // Grouped once per change, not filtered again by every card.
                val setsByExercise = remember(sets) { sets.groupBy { it.exerciseId } }
                // Cardio done up to 3 hours before starting the workout in the app still counts.
                val healthWindow = (workout.startedAt - 3 * 60 * 60_000L)..(workout.finishedAt ?: Long.MAX_VALUE)
                // Lazy index of the first exercise card: gym line, summary (finished), warm-up.
                val showExtras = cardioExtras.isNotEmpty() && workout.includes(vm.uid)
                val firstCard = 1 + (if (!active) 1 else 0) + (if (showExtras) 1 else 0) + (if (!workout.warmUp.isEmpty) 1 else 0) +
                    (if (savedWarmUps.isNotEmpty() && !readOnly) 1 else 0)
                LazyColumn(
                Modifier.fillMaxSize().padding(pad).imePadding(),
                state = listState,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Column {
                        if (readOnly) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                                Icon(Icons.Default.Place, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(4.dp))
                                Text(vm.gymName(workout.gymId), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else AssistChip(
                            onClick = { if (gyms.size > 1) choosingGym = true else vm.navigate(Screen.Gyms) },
                            label = { Text(vm.gymName(workout.gymId)) },
                            leadingIcon = { Icon(Icons.Default.Place, null, Modifier.size(18.dp)) },
                            trailingIcon = { Icon(Icons.Default.ArrowDropDown, t("Change gym"), Modifier.size(18.dp)) },
                        )
                        // U10: where your partner is, live (from the set they last changed).
                        val partner = members.getOrNull(1)
                        if (active && partner != null) {
                            PartnerPosition(vm.nameOf(partner), workout, sets, partner) { exerciseId ->
                                val i = workout.exercises.indexOfFirst { it.id == exerciseId }
                                if (i >= 0) scope.launch { listState.animateScrollToItem(firstCard + i) }
                            }
                        }
                    }
                }
                if (active && !workout.includes(vm.uid)) {
                    // Your partner's "Just me" workout: you can watch, or join in.
                    item {
                        JoinBanner(vm.nameOf(workout.people.first())) { vm.edits.joinWorkout(workout) }
                    }
                }
                if (!active) {
                    item { WorkoutSummary(vm, workout, sets, members) }
                }
                if (showExtras) {
                    item(key = "cardioExtras") {
                        CardioSuggestions(
                            cardioExtras,
                            onAdd = { vm.edits.addCardio(workout, it); cardioExtras = cardioExtras - it },
                            onDismiss = { vm.dismissedCardio += it.session.start; cardioExtras = cardioExtras - it },
                        )
                    }
                }
                if (savedWarmUps.isNotEmpty() && !readOnly) {
                    item(key = "savedWarmUps") { SavedWarmUpsLink(savedWarmUps) { showingWarmUps = true } }
                }
                if (!workout.warmUp.isEmpty && readOnly) {
                    item(key = "warmUp") { CircuitSummary(t("Warm-up"), workout.warmUp) }
                } else if (!workout.warmUp.isEmpty) {
                    item(key = "warmUp") {
                        CircuitEditor(t("Warm-up"), t("No moves left."), workout.warmUp, onChange = { vm.edits.updateCircuit(workout, true, it) }, healthWindow = healthWindow, healthUid = vm.uid) {
                            addingCircuit = true
                        }
                    }
                }
                if (workout.exercises.isEmpty()) {
                    item { EmptyState(t("No exercises yet"), t("Pick from the catalogue below.")) }
                }
                val circuits = circuitRuns(workout.exercises) { it.circuitId }
                fun circuitOf(index: Int) = circuits.firstOrNull { index in it }
                if (readOnly) {
                    itemsIndexed(workout.exercises, key = { _, ex -> ex.id }) { index, ex ->
                        CircuitFrame(circuitOf(index), index, t("Circuit")) {
                            FinishedExerciseCard(vm, ex, setsByExercise[ex.id].orEmpty(), members) { editing = true }
                        }
                    }
                } else itemsIndexed(workout.exercises, key = { _, ex -> ex.id }) { index, ex ->
                    val run = circuitOf(index)
                    val header = run?.takeIf { it.first == index }?.let { r ->
                        val progress = circuitProgress(workout.exercises.slice(r), sets, vm.uid)
                        when {
                            !active || !workout.includes(vm.uid) -> t("Circuit")
                            progress.finished -> t("Circuit · all {0} rounds done", progress.rounds)
                            else -> t("Circuit · round {0} of {1}", progress.round, progress.rounds)
                        }
                    }
                    CircuitFrame(run, index, header) {
                    ExerciseCard(
                        vm = vm,
                        workout = workout,
                        exercise = ex,
                        sets = setsByExercise[ex.id].orEmpty(),
                        members = members,
                        memory = memory,
                        canMoveUp = index > 0,
                        canMoveDown = index < workout.exercises.lastIndex,
                        // U2: when you tick the last set of an exercise, bring the next one into view.
                        onAllDone = {
                            if (run == null && index < workout.exercises.lastIndex) {
                                scope.launch { listState.animateScrollToItem(firstCard + index + 1) }
                            }
                        },
                        inCircuit = run != null,
                        joinedWithNext = run != null && index < run.last,
                        lastInCircuit = run == null || index == run.last,
                        // In a circuit, each tick takes you on to its next exercise (round again after the last).
                        onTicked = { ticked ->
                            if (run != null) {
                                val now = sets.map { if (it.id == ticked.id) ticked else it }
                                val next = nextInCircuit(run, index, workout.exercises, now, vm.uid)
                                    ?: (run.last + 1).takeIf { it <= workout.exercises.lastIndex }
                                if (next != null) scope.launch { listState.animateScrollToItem(firstCard + next) }
                            }
                        },
                    )
                    }
                }
                if (!readOnly) item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedButton(onClick = { addingExercise = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(t("Add exercise"))
                        }
                        // Sections the plan didn't have can still be added while training.
                        if (workout.warmUp.isEmpty || workout.mobility.isEmpty) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (workout.warmUp.isEmpty) {
                                    OutlinedButton(onClick = { addingCircuit = true }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(t("Warm-up"))
                                    }
                                }
                                if (workout.mobility.isEmpty) {
                                    OutlinedButton(onClick = { addingCircuit = false }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(t("Cool-down"))
                                    }
                                }
                            }
                        }
                    }
                }
                if (!workout.mobility.isEmpty && readOnly) {
                    item(key = "mobility") { CircuitSummary(t("Cool-down"), workout.mobility) }
                } else if (!workout.mobility.isEmpty) {
                    item(key = "mobility") {
                        CircuitEditor(t("Cool-down"), t("No moves left."), workout.mobility, onChange = { vm.edits.updateCircuit(workout, false, it) }, healthWindow = healthWindow, healthUid = vm.uid) {
                            addingCircuit = false
                        }
                    }
                }
            }
            }
        }
    }

    if (showingWarmUps) SavedWarmUpsDialog(savedWarmUps) { showingWarmUps = false }
    if (confirmFinish && workout != null) {
        val done = sets.count { it.done }
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text(t("Finish workout?")) },
            text = {
                Text(
                    t("{0} of {1} sets ticked off. Only ticked sets count towards your history, charts and remembered weights.", done, sets.size) + if (members.size > 1) " " + t("This finishes it for both of you.") else ""
                )
            },
            confirmButton = { TextButton(onClick = { confirmFinish = false; vm.finishWorkout(workout, sets) }) { Text(t("Finish")) } },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text(t("Keep going")) } },
        )
    }
    if (confirmDelete && workout != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(t("Delete this workout?")) },
            text = { Text(t("It's removed from both of your histories and charts.")) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.deleteWorkout(workout.id) }) { Text(t("Delete")) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(t("Cancel")) } },
        )
    }
    if (repeating && workout != null) {
        when {
            vm.myActive(workouts) != null -> {
                AlertDialog(
                    onDismissRequest = { repeating = false },
                    title = { Text(t("A workout is already running")) },
                    text = { Text(t("Finish or discard it first, then repeat this one.")) },
                    confirmButton = { TextButton(onClick = { repeating = false }) { Text(t("OK")) } },
                )
            }
            else -> LaunchedEffect(Unit) { repeating = false; starter.repeat(workout) }
        }
    }
    starter.Dialogs()
    if (renaming && workout != null) {
        // Current name pre-selected and focused, so you can just type the new one.
        var name by remember { mutableStateOf(TextFieldValue(workout.name, TextRange(0, workout.name.length))) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text(t("Rename workout")) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.copy(text = it.text.take(40)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.focusRequester(focus),
                )
            },
            confirmButton = {
                TextButton(onClick = { renaming = false; vm.edits.renameWorkout(workout, name.text) }, enabled = name.text.isNotBlank()) {
                    Text(t("Save"))
                }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(t("Cancel")) } },
        )
    }
    if (choosingGym && workout != null) {
        ChooseGymDialog(
            gyms = gyms,
            selectedId = workout.gymId ?: vm.homeGymId(),
            title = t("Where was this workout?"),
            confirmLabel = t("Save"),
            onDismiss = { choosingGym = false },
            onChoose = { choosingGym = false; vm.edits.changeWorkoutGym(workout, sets, it) },
        )
    }
    val circuitTarget = addingCircuit
    if (circuitTarget != null && workout != null) {
        val current = if (circuitTarget) workout.warmUp else workout.mobility
        ExercisePicker(
            vm = vm,
            alreadyAdded = current.exercises.map(::exerciseKey).toSet(),
            mobility = true,
            title = if (circuitTarget) t("Add to warm-up") else t("Add to cool-down"),
            onDismiss = { addingCircuit = null },
            onAdd = { names ->
                addingCircuit = null
                vm.edits.updateCircuit(workout, circuitTarget, current.copy(exercises = current.exercises + names))
            },
        )
    }
    if (addingExercise && workout != null) {
        // How each exercise was done before, so it's added with the same setup and its history.
        val points by vm.progress.collectAsState()
        val gymId = workout.gymId ?: vm.homeGymId()
        ExercisePicker(
            vm = vm,
            alreadyAdded = workout.exercises.map { exerciseKey(it.name) }.toSet(),
            onDismiss = { addingExercise = false },
            onAdd = { names ->
                addingExercise = false
                vm.edits.addExercises(workout, names)
            },
            setups = PickerSetups(
                of = { pastSetups(points, it, gymId, vm.uid) },
                default = { defaultSetup(pastSetups(points, it, gymId, vm.uid), gymId, anyGym = vm.isFreeWeight(it)) },
                gymName = { g -> if (g == gymId) null else vm.gymName(g) },
                onAdd = { names, chosen ->
                    addingExercise = false
                    vm.edits.addExercises(workout, names, chosen)
                },
            ),
        )
    }
}

/** On your partner's "Just me" workout: join in, which adds your sets to every exercise. */
@Composable
private fun JoinBanner(name: String, onJoin: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                t("{0} is training on their own. Join to add your sets.", name),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = onJoin) { Text(t("Join")) }
        }
    }
}

/** Countdown after ticking a set: time left, a progress bar, ±15 s and Skip. */
@Composable
private fun RestBar(endsAt: Long, onAdjust: (Int) -> Unit, onSkip: () -> Unit) {
    var now by remember { mutableStateOf(nowMillis()) }
    val total = remember(endsAt) { (endsAt - nowMillis()).coerceAtLeast(1) }
    LaunchedEffect(endsAt) {
        while (true) { now = nowMillis(); delay(250) }
    }
    val leftMs = (endsAt - now).coerceAtLeast(0)
    val over = leftMs == 0L
    val secs = ((leftMs + 999) / 1000).toInt()
    Surface(
        color = if (over) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 3.dp,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            LinearProgressIndicator(
                progress = { if (over) 1f else 1f - leftMs.toFloat() / total },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Timer, null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (over) t("Rest over. Next set!") else t("Rest") + "  ${secs / 60}:${(secs % 60).toString().padStart(2, '0')}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (!over) {
                    TextButton(onClick = { onAdjust(-15) }) { Text("−15s") }
                    TextButton(onClick = { onAdjust(15) }) { Text("+15s") }
                }
                TextButton(onClick = onSkip) { Text(if (over) t("OK") else t("Skip")) }
            }
        }
    }
}

/** What a finished workout's charts and bests depend on, to tell whether it was corrected. */
private fun fingerprint(workout: Workout?, sets: List<WorkoutSet>): Any? = workout?.let { w ->
    w.exercises.map { listOf(it.id, it.name, it.gymId, it.brand, it.oneSide, it.hold, it.grip) } to
        sets.map { listOf(it.id, it.exerciseId, it.uid, it.order, it.weight, it.reps, it.done) }.sortedBy { it[0] as String }
}

/**
 * An exercise card, with a bar down its left side when it's in a circuit ([run], the circuit's
 * exercises) and [header] over the circuit's first one.
 */
@Composable
private fun CircuitFrame(run: IntRange?, index: Int, header: String?, content: @Composable () -> Unit) {
    if (run == null) {
        content()
        return
    }
    val accent = MaterialTheme.colorScheme.secondary
    Column {
        if (index == run.first && header != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 2.dp, bottom = 6.dp)) {
                Icon(Icons.Default.Link, null, Modifier.size(16.dp), tint = accent)
                Spacer(Modifier.width(6.dp))
                Text(header, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = accent)
            }
        }
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(accent, RoundedCornerShape(2.dp)))
            Spacer(Modifier.width(6.dp))
            Box(Modifier.weight(1f)) { content() }
        }
    }
}
