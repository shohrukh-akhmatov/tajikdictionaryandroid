package com.shohlabs.langlearn.ui.today

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.shohlabs.langlearn.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.LearningSlotKey
import com.shohlabs.langlearn.domain.model.TodayLearningSlot
import com.shohlabs.langlearn.domain.model.TodayLearningSlot.Next
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.delay
import java.io.IOException

@Composable
internal fun LearningPreview(
    settings: SettingsRepository,
    normalOfferPresent: Boolean,
    clock: () -> Long = System::currentTimeMillis,
): Boolean {
    val profile by settings.activeProfile.collectAsStateWithLifecycle(initialValue = null)
    val adult = profile?.takeUnless { it.isChild } ?: return false
    val context = LocalContext.current.applicationContext
    val activation = settings.privatePreviewActivation
    val observedToken by activation.tokens.collectAsStateWithLifecycle()
    val load by produceState<PrivatePreviewLoad<PrivateCandidateOpening>>(PrivatePreviewLoad.Loading, context) {
        value = PrivatePreviewLoad.resolved(loadPrivateCandidateOpening(context))
    }
    val available = when (val current = load) {
        PrivatePreviewLoad.Loading -> {
            if (!normalOfferPresent) Text(
                "Checking local Debug preview…",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            return false
        }
        PrivatePreviewLoad.Absent -> {
            if (!normalOfferPresent) key(settings, adult.id) {
                var syntheticOpen by remember { mutableStateOf(false) }
                Button(onClick = {
                    val observed = profile
                    if (load == PrivatePreviewLoad.Absent && observed != null &&
                        !observed.isChild && observed.id == adult.id
                    ) syntheticOpen = true
                }) { Text("Offline writing · Debug preview") }
                if (syntheticOpen) {
                    PreviewSession(settings, LearningSlotKey(adult.id, "debug-picnic-v1"), clock) {
                        syntheticOpen = false
                    }
                }
            }
            return false
        }
        is PrivatePreviewLoad.Available -> current.candidate
    }

    // An approved owner-local candidate wins over the optional normal offer. While an authoritative
    // mutation is in flight the preview shows no action; every prior callback loses its token.
    val token = observedToken?.takeIf(activation::isCurrent) ?: return true
    key(settings, adult.id, token) {
        val localScope = rememberCoroutineScope()
        var choices by remember { mutableStateOf(LookupToUseTodayChoices<PrivateTodayRoute>()) }
        var privateOpen by remember { mutableStateOf<PrivateCandidateOpening?>(null) }
        fun currentRevision() = when (val current = load) {
            is PrivatePreviewLoad.Available -> current.candidate.revision
            else -> null
        }
        val route = PrivateTodayRoute(adult.id, available.revision, token)
        SideEffect { choices = choices.observe(route) }
        TodayRecommendationChoices(
            display = choices.presentation(route),
            rationale = stringResource(R.string.lookup_next_private_debug),
            onStart = {
                localScope.launch {
                    if (!activation.isCurrent(token)) return@launch
                    val fresh = settings.activeProfile.first()
                    val observed = profile
                    if (isActive && privateOpen == null && choices.canStart(route) &&
                        route.permits(fresh.id, fresh.isChild, currentRevision()) &&
                        route.permits(observed?.id, observed?.isChild ?: true, currentRevision())
                    ) {
                        activation.whileCurrent(token) { privateOpen = available }
                    }
                }
            },
            onChoice = { choice ->
                val observed = profile
                if (route.permits(observed?.id, observed?.isChild ?: true, currentRevision())) {
                    activation.whileCurrent(token) { choices = choices.choose(route, choice) }
                }
            },
        )
        privateOpen?.takeIf { opened ->
            val observed = profile
            activation.isCurrent(token) && PrivateTodayRoute(adult.id, opened.revision, token).permits(
                observed?.id, observed?.isChild ?: true,
                currentRevision(),
            )
        }?.let { content ->
            var response by remember(adult.id, content.revision) { mutableStateOf(PrivateFirstResponse.empty()) }
            var draft by remember(adult.id, content.revision) { mutableStateOf(PrivatePreviewDraft()) }
            Dialog(onDismissRequest = { privateOpen = null }) {
                Surface(shape = MaterialTheme.shapes.large) {
                    Column(
                        Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                        Arrangement.spacedBy(10.dp),
                    ) {
                        TextButton(onClick = { privateOpen = null }) { Text("Close") }
                        Text(content.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                        Text("Text only · Your response is not saved when you close this preview. No grade, progress or audio credit.")
                        Text(content.prompts.reader)
                        Text(content.passage)
                        Text(content.prompts.writePrompt)
                        Text(content.prompts.supportTg)
                        val first = response.submitted
                        if (first == null) {
                            OutlinedTextField(
                                value = draft.text,
                                onValueChange = { edit -> activation.whileCurrent(token) { draft = draft.edit(edit) } },
                                label = { Text("Your first response") },
                                isError = draft.overLimit,
                                supportingText = {
                                    if (draft.overLimit) {
                                        Text(
                                            "Edit exceeds the 2,000-unit limit. Your previous draft was kept.",
                                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                        )
                                    } else {
                                        Text("${draft.text.length} / 2,000 UTF-16 units")
                                    }
                                },
                            )
                            Button(
                                onClick = {
                                    val active = profile
                                    if (active != null && !active.isChild && active.id == adult.id) {
                                        activation.whileCurrent(token) {
                                            response = response.submit(draft.text)
                                            if (response.submitted != null) draft = PrivatePreviewDraft()
                                        }
                                    }
                                },
                                enabled = !draft.overLimit && PrivateFirstResponse.canSubmit(draft.text),
                            ) { Text("Submit first response") }
                        } else {
                            Text("First response")
                            Text(first)
                            val review = response.visibleReview(content.selfReview)
                            if (review != null) {
                                Text("Худсанҷӣ: намуна", Modifier.semantics { heading() })
                                Text(review.example)
                                Text("Шарҳи ин намуна аст, на баҳои ҷавоби шумо:")
                                Text(review.exampleFeedbackTg)
                                Text("Ҷавоби дигар ҳам метавонад дуруст бошад.")
                            } else if (content.selfReview != null) {
                                OutlinedButton(onClick = {
                                    val active = profile
                                    if (active != null && !active.isChild && active.id == adult.id) {
                                        activation.whileCurrent(token) {
                                            response = response.requestReview(content.selfReview)
                                        }
                                    }
                                }) { Text("Намунаро барои худсанҷӣ бинед") }
                            }
                        }
                    }
                }
            }
        }

    }
    return true
}

@Composable
private fun PreviewSession(
    settings: SettingsRepository,
    slotKey: LearningSlotKey,
    clock: () -> Long,
    close: () -> Unit,
) {
    var saved by remember { mutableStateOf<TodayLearningSlot?>(null) }
    var local by remember { mutableStateOf<TodayLearningSlot?>(null) }
    var failed by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    // Collect serially. While DataStore is busy, keep only the latest cumulative snapshot.
    LaunchedEffect(slotKey, retry) {
        try {
            writing = false
            var previous = saved ?: settings.loadSlot(slotKey)
            saved = previous
            if (local == null) local = previous
            snapshotFlow { local }.filterNotNull().collect { next ->
                if (failed || next == previous) return@collect
                writing = true
                var matched = false
                val ok = settings.updateSlot(slotKey) { current ->
                    matched = current == previous
                    if (matched) next else current
                }
                if (!ok || !matched) {
                    failed = true
                    return@collect
                }
                saved = next
                writing = false
                previous = next
            }
        } catch (_: IOException) {
            failed = true
        }
    }
    fun isSaving() = (writing || local != saved) && !failed
    val pending = isSaving()
    Dialog(onDismissRequest = { if (!isSaving()) close() }) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.imePadding().padding(16.dp)) {
                TextButton(onClick = { if (!isSaving()) close() }, enabled = !pending) { Text(if (pending) "Saving…" else "Close") }
                val slot = local
                when {
                    failed -> {
                        Text("Could not load or save. Closing discards unsaved changes.")
                        Button(onClick = { failed = false; retry++ }) { Text("Retry") }
                    }
                    slot == null -> Text("Loading…")
                    slot.submission != saved?.submission || slot.score != saved?.score ||
                        slot.probeResponse != saved?.probeResponse -> Text("Saving response…")
                    else -> Lesson(slot, clock) { edit ->
                        if (!failed) local = local?.previewEdit(slot, edit)
                    }
                }
            }
        }
    }
}

// Synthetic only. Production needs graded reader content and stable question IDs.
private val questions = listOf(
    Triple("Where do they meet?", listOf("Park", "Library"), "They meet at the park."),
    Triple("When?", listOf("Sunday", "Saturday"), "The plan is for Saturday."),
    Triple("Who brings fruit?", listOf("Sam", "Lee"), "Sam brings pears."),
)

@Composable
private fun Lesson(slot: TodayLearningSlot, clock: () -> Long, save: ((TodayLearningSlot) -> TodayLearningSlot) -> Unit) {
    var now by remember { mutableLongStateOf(clock()) }
    LaunchedEffect(slot.score) {
        val due = slot.submission?.probeDueAt ?: return@LaunchedEffect
        if (slot.score == null || slot.probeResponse != null) return@LaunchedEffect
        now = clock()
        while (now < due) {
            delay((due - now).coerceIn(1L, 60_000L))
            now = clock()
        }
    }
    val next = slot.next(now)
    key(slot.canReview, next, slot.probeResponse != null) {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
            Text("Picnic plans", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            if (next == Next.RETRIEVE) {
                var reply by remember { mutableStateOf("") }
                Text("From memory, ask a friend to bring a hat for a walk and say why.")
                OutlinedTextField(reply, { reply = it }, label = { Text("New response") })
                Button(onClick = { save { it.submitProbe(reply, clock()) } }, enabled = reply.isNotBlank()) {
                    Text("Submit new response")
                }
                return@Column
            }
            slot.probeResponse?.let { Text("Recall saved. $it") }
            if (slot.answers["text"] != 1) {
                Button(onClick = { save { it.edit(it.draft, mapOf("text" to 1)) } }) {
                    Text("Choose text only · No penalty")
                }
                return@Column
            }
            Text("Text only · Sam and Lee meet at the park on Saturday. Sam brings pears.")
            questions.forEachIndexed { index, (prompt, choices, explanation) ->
                val id = "q$index"
                Text(prompt, Modifier.semantics { heading() })
                choices.forEachIndexed { choice, label ->
                    val chosen = slot.answers[id] == choice
                    OutlinedButton(
                        onClick = { save { it.edit(it.draft, it.answers + (id to choice)) } },
                        enabled = !slot.canReview,
                        modifier = Modifier.fillMaxWidth().semantics { selected = chosen },
                    ) { Text(if (chosen) "$label (selected)" else label) }
                }
                if (slot.canReview) Text(explanation)
            }
            Text("Politely ask Lee to bring water and explain why.")
            OutlinedTextField(slot.draft, { value -> save { it.edit(value) } },
                label = { Text(if (slot.canReview) "Revision" else "Your response") })
            val first = slot.submission
            if (first == null) {
                Button(
                    onClick = { save { it.submitFirst(clock()) } },
                    enabled = slot.draft.isNotBlank() && questions.indices.all { "q$it" in slot.answers },
                ) { Text("Submit answers and writing") }
                return@Column
            }
            Text("First response · ${first.firstAttempt}")
            Text("Check your first response. Did you ask politely for water? Did you give a reason?")
            Text("Example · Could you bring water? It will be hot.")
            if (slot.score == null) {
                listOf("Neither", "One detail", "Both details").forEachIndexed { score, label ->
                    Button(onClick = { save { it.selfCheck(score) } }) { Text("Self-check · $label") }
                }
            } else {
                Text("Self-check ${slot.score}/2")
                Text(when (next) {
                    Next.GUIDED -> "Use the example to revise your request."
                    Next.RETRY -> "Try again with the missing detail."
                    else -> "Continue your usual practice."
                })
            }
        }
    }
}
