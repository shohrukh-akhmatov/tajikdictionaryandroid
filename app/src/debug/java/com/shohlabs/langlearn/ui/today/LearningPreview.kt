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
import com.shohlabs.langlearn.data.settings.ProfileActivationToken
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.DelayedTransfer
import com.shohlabs.langlearn.domain.model.LearningSlotKey
import com.shohlabs.langlearn.domain.model.TodayLearningSlot
import com.shohlabs.langlearn.domain.model.TodayLearningSlot.Next
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.delay
import java.io.IOException

private val LocalPrivatePreviewCommitMemory = compositionLocalOf<PrivatePreviewCommitMemory?> { null }

@Composable
internal fun PrivatePreviewMemoryOwner(settings: SettingsRepository, content: @Composable () -> Unit) {
    val token by settings.privatePreviewActivation.tokens.collectAsStateWithLifecycle()
    val owner = remember(settings, token) { PrivatePreviewCommitMemory() }
    DisposableEffect(owner) { onDispose { owner.clearAndClose() } }
    CompositionLocalProvider(LocalPrivatePreviewCommitMemory provides owner, content = content)
}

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
    val generation = settings.profileActivationGeneration.value
    val storeId = settings.storeInstanceId
    val owner = LocalPrivatePreviewCommitMemory.current ?: return true
    key(owner, adult.id, token, generation, available.lessonId, available.revision) {
        val localScope = rememberCoroutineScope()
        var choices by remember { mutableStateOf(LookupToUseTodayChoices<PrivateTodayRoute>()) }
        var activeSession by remember { mutableStateOf<DurablePrivateFirstResponse?>(null) }
        val item = remember { Any() }
        fun currentRevision() = when (val current = load) {
            is PrivatePreviewLoad.Available -> current.candidate.revision
            else -> null
        }
        val route = PrivateTodayRoute(adult.id, available.revision, token)
        val capturedToken = remember(storeId, adult.id, generation, token) {
            ProfileActivationToken(storeId, adult.id, generation, token)
        }
        DisposableEffect(owner, route, item) {
            owner.attach(route, item)
            onDispose { owner.detach(item) }
        }
        SideEffect { choices = choices.observe(route) }
        TodayRecommendationChoices(
            display = choices.presentation(route),
            rationale = stringResource(R.string.lookup_next_private_debug),
            onStart = {
                localScope.launch {
                    if (!settings.isActivationTokenLive(capturedToken)) return@launch
                    val fresh = settings.activeProfile.first()
                    val observed = profile
                    if (isActive && activeSession == null && choices.canStart(route) &&
                        route.permits(fresh.id, fresh.isChild, currentRevision()) &&
                        route.permits(observed?.id, observed?.isChild ?: true, currentRevision())
                    ) {
                        val opened = DurablePrivateFirstResponse.open(
                            settings = settings,
                            candidateId = available.lessonId,
                            revision = available.revision,
                            expectedToken = capturedToken,
                        )
                        if (opened != null && isActive && settings.isActivationTokenLive(capturedToken) &&
                            owner.isCurrent(route, item) && activeSession == null
                        ) {
                            activeSession = opened
                        }
                    }
                }
            },
            onChoice = { choice ->
                val observed = profile
                if (route.permits(observed?.id, observed?.isChild ?: true, currentRevision())) {
                    activation.whileCurrent(token) {
                        if (owner.isCurrent(route, item)) choices = choices.choose(route, choice)
                    }
                }
            },
        )
        fun canUseRoute(): Boolean {
            val observed = profile
            return owner.isCurrent(route, item) &&
                settings.isActivationTokenLive(capturedToken) &&
                route.permits(observed?.id, observed?.isChild ?: true, currentRevision())
        }
        activeSession?.takeIf { canUseRoute() }?.let { session ->
            val uiState by session.state.collectAsStateWithLifecycle()
            if (uiState.rejectedStale) return@let
            val content = available
            var status by remember(session.session) { mutableStateOf<Int?>(null) }
            val draft = uiState.draft
            val response = uiState.response
            val first = response.submitted
            var delayedSession by remember(session.session) { mutableStateOf<PrivateDelayedTransfer?>(null) }
            val delayedProbeSpec = content.delayedProbe
            LaunchedEffect(session.session, first != null, delayedProbeSpec) {
                if (first == null || delayedProbeSpec == null || !canUseRoute()) return@LaunchedEffect
                val d7Scope = DelayedTransfer.Scope(adult.id, content.lessonId, content.revision)
                val probe = DelayedTransfer.VettedProbe(
                    scope = d7Scope,
                    unseenContextId = "${content.lessonId}:probe:d7",
                    prompt = delayedProbeSpec.prompt,
                    sameSkillAndUnseenReviewed = true,
                )
                val opened = PrivateDelayedTransfer.open(
                    settings = settings,
                    candidateId = content.lessonId,
                    revision = content.revision,
                    originalContextId = content.lessonId,
                    probe = probe,
                    nowMs = clock(),
                    expectedToken = capturedToken,
                )
                if (opened != null && isActive && canUseRoute()) {
                    delayedSession = opened
                }
            }
            val delayedStateFlow: StateFlow<PrivateDelayedTransfer.State?> = remember(delayedSession) {
                delayedSession?.state ?: MutableStateFlow(null)
            }
            val delayedState by delayedStateFlow.collectAsStateWithLifecycle()
            if (delayedState?.rejectedStale == true) return@let
            LaunchedEffect(delayedSession, delayedState?.dueAtEpochMs, delayedState?.isCompleted) {
                val coordinator = delayedSession ?: return@LaunchedEffect
                val dueAt = delayedState?.dueAtEpochMs ?: return@LaunchedEffect
                if (delayedState?.isCompleted == true || delayedState?.corrupt == true) return@LaunchedEffect
                var now = clock()
                coordinator.refreshClock(now)
                while (now < dueAt && isActive) {
                    delay((dueAt - now).coerceIn(1L, 60_000L))
                    now = clock()
                    coordinator.refreshClock(now)
                }
            }
            val savingAny = uiState.submitting || (delayedState?.submitting == true)
            fun close() {
                if (!savingAny) {
                    activation.whileCurrent(token) {
                        if (activeSession === session) activeSession = null
                    }
                }
            }
            Dialog(onDismissRequest = { close() }) {
                Surface(shape = MaterialTheme.shapes.large) {
                    Column(
                        Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                        Arrangement.spacedBy(10.dp),
                    ) {
                        TextButton(onClick = { close() }, enabled = !savingAny) {
                            Text(if (savingAny) "Saving…" else "Close")
                        }
                        Text(content.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                        val coordinator = delayedSession
                        val eligibleD7 = delayedState?.takeIf { it.isEligible }
                        val d7Prompt = eligibleD7?.promptView
                        if (d7Prompt != null && coordinator != null) {
                            // D7-04 barrier: hide original answer, hints, model, and feedback while transfer is due.
                            Text("Seven-day recall · Debug preview", Modifier.semantics { heading() })
                            if (d7Prompt.isOverdue) {
                                Text("Still available · No penalty")
                            }
                            if (eligibleD7.saveFailed) {
                                Text(
                                    "Could not save your transfer response. Try again.",
                                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                )
                            }
                            Text(d7Prompt.prompt)
                            val d7Draft = eligibleD7.draft
                            OutlinedTextField(
                                value = d7Draft.text,
                                onValueChange = { edit ->
                                    if (canUseRoute()) coordinator.editDraft(edit)
                                },
                                enabled = eligibleD7.canEdit,
                                label = { Text("Your transfer response") },
                                isError = d7Draft.overLimit,
                                supportingText = {
                                    if (d7Draft.overLimit) {
                                        Text(
                                            "Edit exceeds the 2,000-unit limit. Your previous draft was kept.",
                                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                        )
                                    } else {
                                        Text("${d7Draft.text.length} / 2,000 UTF-16 units")
                                    }
                                },
                            )
                            Button(
                                onClick = {
                                    localScope.launch {
                                        if (!canUseRoute()) return@launch
                                        when (coordinator.submitTransfer(clock(), wasUnaided = true)) {
                                            PrivateDelayedTransfer.SubmitOutcome.Stale,
                                            PrivateDelayedTransfer.SubmitOutcome.StaleAfterWrite -> {
                                                if (activeSession === session) activeSession = null
                                            }
                                            else -> Unit
                                        }
                                    }
                                },
                                enabled = eligibleD7.canSubmit,
                            ) { Text(if (eligibleD7.submitting) "Saving…" else "Submit delayed transfer") }
                            return@Column
                        }
                        Text("Text only · Your first response is saved locally for this profile. No grade, progress or audio credit.")
                        val statusTextId = when {
                            uiState.corrupt -> R.string.private_preview_corrupt_slot
                            uiState.saveFailed -> R.string.private_preview_save_failed
                            else -> status
                        }
                        Text(
                            if (statusTextId != null) stringResource(statusTextId) else "",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        Text(content.prompts.reader)
                        Text(content.passage)
                        Text(content.prompts.writePrompt)
                        Text(content.prompts.supportTg)
                        when {
                            !uiState.loaded -> Text("Loading…")
                            uiState.corrupt || delayedState?.corrupt == true -> {
                                // Fail closed: corrupt stored payload keeps input, Review, and feedback locked.
                                if (delayedState?.corrupt == true && !uiState.corrupt) {
                                    Text("Saved delayed transfer could not be read. Review stays locked.")
                                }
                            }
                            first == null -> {
                                OutlinedTextField(
                                    value = draft.text,
                                    onValueChange = { edit ->
                                        if (canUseRoute()) session.editDraft(edit)
                                    },
                                    enabled = uiState.canEdit,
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
                                        localScope.launch {
                                            if (!canUseRoute()) return@launch
                                            when (session.submitFirstResponse(clock())) {
                                                is DurablePrivateFirstResponse.SubmitOutcome.Committed -> {
                                                    status = R.string.private_preview_response_locked
                                                }
                                                is DurablePrivateFirstResponse.SubmitOutcome.AlreadyCommitted -> {
                                                    status = R.string.private_preview_response_locked
                                                }
                                                DurablePrivateFirstResponse.SubmitOutcome.Corrupt -> {
                                                    status = R.string.private_preview_corrupt_slot
                                                }
                                                is DurablePrivateFirstResponse.SubmitOutcome.Failed -> {
                                                    status = R.string.private_preview_save_failed
                                                }
                                                DurablePrivateFirstResponse.SubmitOutcome.Stale,
                                                DurablePrivateFirstResponse.SubmitOutcome.StaleAfterWrite -> {
                                                    if (activeSession === session) activeSession = null
                                                }
                                                DurablePrivateFirstResponse.SubmitOutcome.DuplicateIgnored,
                                                DurablePrivateFirstResponse.SubmitOutcome.Rejected -> Unit
                                            }
                                        }
                                    },
                                    enabled = uiState.canSubmit,
                                ) { Text(if (uiState.submitting) "Saving…" else "Submit first response") }
                            }
                            else -> {
                                Text(stringResource(R.string.private_preview_first_response), Modifier.semantics { heading() })
                                Text(first)
                                delayedState?.committedEvidence?.let { evidence ->
                                    Text("Seven-day recall saved", Modifier.semantics { heading() })
                                    Text(evidence.originalResponse)
                                }
                                val review = uiState.visibleReview(content.selfReview)
                                if (review != null) {
                                    Text("Худсанҷӣ: намуна", Modifier.semantics { heading() })
                                    Text(review.example)
                                    Text("Шарҳи ин намуна аст, на баҳои ҷавоби шумо:")
                                    Text(review.exampleFeedbackTg)
                                    Text("Ҷавоби дигар ҳам метавонад дуруст бошад.")
                                } else if (content.selfReview != null) {
                                    OutlinedButton(onClick = {
                                        if (canUseRoute() && session.requestReview(content.selfReview)) {
                                            status = R.string.private_preview_review_available
                                        }
                                    }) { Text("Намунаро барои худсанҷӣ бинед") }
                                }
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
