package com.shohlabs.langlearn.ui.study

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Spellcheck
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.SentenceCheckAllowance
import com.shohlabs.langlearn.data.settings.SentenceCheckVisit
import com.shohlabs.langlearn.domain.model.HarperGrammarBridge
import com.shohlabs.langlearn.domain.model.SentenceCheck
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.domain.model.StudyAllowance
import com.shohlabs.langlearn.domain.model.WritingIssue
import com.shohlabs.langlearn.ui.components.StudyGateCard
import com.shohlabs.langlearn.ui.components.bringIntoViewOnKeyboard
import com.shohlabs.langlearn.ui.responsive.Button
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SentenceCheckCard(
    settings: SettingsRepository,
    word: String? = null,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    // No quota ticker or allowance observation on the currently unlimited Android build.
    val remaining = if (StudyAccessPolicy.isStudyUnlimited) Int.MAX_VALUE else {
        remember(settings) { settings.remainingAllowanceFlow(StudyAllowance.SENTENCES) }
            .collectAsStateWithLifecycle(initialValue = null).value
    }
    val access by settings.sentenceCheckAccess.collectAsStateWithLifecycle(initialValue = null)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState == Lifecycle.State.RESUMED) }
    var visit by remember { mutableStateOf<SentenceCheckVisit?>(null) }
    var ownerRetired by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var checked by remember { mutableStateOf<List<Pair<String, List<WritingIssue>>>>(emptyList()) }
    var activeAttempt by remember { mutableStateOf<SentenceCheckVisit.Attempt?>(null) }
    var checkJob by remember { mutableStateOf<Job?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var needsBatchUnlock by remember { mutableStateOf(false) }

    fun invalidateDraft() {
        visit?.invalidateDraft()
        activeAttempt = null
        checkJob?.cancel()
        checkJob = null
        checked = emptyList()
        message = null
        needsBatchUnlock = false
    }
    fun retireOwner() {
        ownerRetired = true
        visit?.revoke()
        invalidateDraft()
    }
    fun ownerCurrent(currentVisit: SentenceCheckVisit): Boolean =
        visit === currentVisit && !ownerRetired && resumed &&
            lifecycle.currentState == Lifecycle.State.RESUMED &&
            access == currentVisit.access && frame === currentVisit.access.frame &&
            settings.practicePresentation.value === currentVisit.access.frame &&
            currentVisit.access.frame.allows(currentVisit.access.owner)

    LaunchedEffect(settings, frame) { settings.refreshPracticePresentation() }
    LaunchedEffect(access, frame) {
        val latest = access
        val original = visit
        if (original == null && !ownerRetired && latest != null &&
            latest.frame === frame && settings.practicePresentation.value === frame && frame.allows(latest.owner)) {
            visit = SentenceCheckVisit(latest)
        } else if (original != null && (latest != original.access || frame !== original.access.frame ||
                settings.practicePresentation.value !== original.access.frame)) {
            retireOwner() // No A -> B -> A re-admission in the same sheet.
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {
                    resumed = false
                    // Preserve the text for this same owner, never replay a check.
                    invalidateDraft()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            resumed = false
            ownerRetired = true
            visit?.revoke()
            invalidateDraft()
        }
    }

    val renderedVisit = visit
    if (renderedVisit == null || !ownerCurrent(renderedVisit)) {
        Text(stringResource(R.string.sentence_check_owner_unavailable),
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
        return
    }
    val unconfirmed by renderedVisit.unconfirmed.collectAsStateWithLifecycle()
    val isChecking = activeAttempt != null
    val withinBudget = remember(draft) { SentenceCheck.withinBudget(draft) }
    val tooLongMsg = stringResource(R.string.sentence_check_too_long)
    val enterEnglishMsg = stringResource(R.string.sentence_check_enter_english)
    val retryMsg = stringResource(R.string.sentence_check_failed_retry)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Filled.Spellcheck,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.sentence_check_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            text = stringResource(R.string.sentence_check_disclaimer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!word.isNullOrBlank()) {
            Text(
                text = stringResource(R.string.sentence_check_try_word_fmt, word),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        OutlinedTextField(
            value = draft,
            onValueChange = {
                if (ownerCurrent(renderedVisit)) {
                    invalidateDraft() // Every edit, including A -> B -> A, retires the old attempt.
                    draft = it
                }
            },
            modifier = Modifier.fillMaxWidth().bringIntoViewOnKeyboard(extraBottomDp = 88.dp),
            minLines = 2,
            maxLines = 6,
            placeholder = { Text(stringResource(R.string.sentence_check_placeholder)) },
        )
        if (remaining != null) Text(
            text = if (remaining == Int.MAX_VALUE) stringResource(R.string.plan_unlimited) else stringResource(R.string.sentence_check_left_fmt, remaining),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        if (!withinBudget) Text(tooLongMsg, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (unconfirmed) Text(stringResource(R.string.sentence_check_unconfirmed),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!unconfirmed && remaining == 0) {
            StudyGateCard(
                title = stringResource(R.string.sentence_check_limit_title),
                message = stringResource(R.string.sentence_check_limit_body),
                settings = settings,
            )
        } else if (!unconfirmed) {
            val batchTemplate = stringResource(R.string.sentence_check_batch_too_large_fmt)
            Button(
                enabled = withinBudget && draft.isNotBlank() && checked.isEmpty() && !isChecking && remaining != null,
                onClick = {
                    if (!ownerCurrent(renderedVisit) || checked.isNotEmpty() || isChecking ||
                        renderedVisit.unconfirmed.value || !SentenceCheck.withinBudget(draft)) return@Button
                    val sentences = SentenceCheck.sentences(draft)
                    if (sentences.isEmpty()) {
                        message = enterEnglishMsg
                        needsBatchUnlock = false
                        return@Button
                    }
                    if (remaining == null) return@Button
                    if (sentences.size > remaining) {
                        message = String.format(batchTemplate, sentences.size)
                        needsBatchUnlock = true
                        return@Button
                    }
                    val attempt = renderedVisit.begin(draft) ?: return@Button
                    activeAttempt = attempt
                    message = null
                    needsBatchUnlock = false
                    fun current() = ownerCurrent(renderedVisit) && activeAttempt === attempt &&
                        renderedVisit.isCurrent(attempt) && draft == attempt.draft
                    checkJob = scope.launch {
                        var acceptedResult = false
                        suspend fun publish(requireConfirmed: Boolean = false, action: () -> Unit): Boolean =
                            settings.withCurrentSentenceCheckVisit(renderedVisit, attempt, requireConfirmed) {
                                if (ownerCurrent(renderedVisit) && activeAttempt === attempt && draft == attempt.draft) action()
                            }
                        try {
                            if (!current()) return@launch
                            val results = withContext(HarperGrammarBridge.grammarDispatcher) {
                                sentences.map {
                                    coroutineContext.ensureActive()
                                    it to SentenceCheck.issues(it)
                                }
                            }
                            if (!current()) return@launch
                            when (settings.consumeSentenceCheckForOwner(renderedVisit, attempt, sentences.size, results.size)) {
                                SentenceCheckAllowance.ADMITTED -> {
                                    acceptedResult = true
                                    if (!publish(requireConfirmed = true) { checked = results } && current()) retireOwner()
                                }
                                SentenceCheckAllowance.LIMIT -> {
                                    if (!publish {
                                            message = String.format(batchTemplate, sentences.size)
                                            needsBatchUnlock = true
                                        } && current()) retireOwner()
                                }
                                SentenceCheckAllowance.STALE -> {
                                    if (current() && !publish { message = retryMsg }) retireOwner()
                                }
                                SentenceCheckAllowance.UNCONFIRMED -> Unit // sticky visit signal; no retry
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // A completed debit followed by a failed presentation is
                            // not a clean pre-charge failure that may be retried.
                            if (!(acceptedResult && renderedVisit.markUnconfirmed(attempt)) &&
                                current() && !publish { message = retryMsg }) retireOwner()
                        } finally {
                            if (activeAttempt === attempt) {
                                activeAttempt = null
                                checkJob = null
                            }
                        }
                    }
                },
                shape = RoundedCornerShape(12.dp),
            ) {
                if (isChecking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.sentence_check_button))
            }
        }
        message?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!unconfirmed && needsBatchUnlock && remaining != null && remaining in 1 until Int.MAX_VALUE &&
            renderedVisit.access.owner.kind != com.shohlabs.langlearn.domain.model.ProfileKind.CHILD) {
            StudyGateCard(
                title = stringResource(R.string.sentence_check_limit_title),
                message = stringResource(R.string.sentence_check_limit_body),
                settings = settings,
            )
        }
        checked.forEach { (sentence, issues) ->
            HorizontalDivider(thickness = 0.5.dp)
            Text(
                text = sentence,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
            if (issues.isEmpty()) {
                Text(
                    text = stringResource(R.string.sentence_check_no_mistakes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                issues.forEach { issue ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "“${issue.original}”",
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalExtendedColors.current.accentAmber,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (issue.suggestion.isNotBlank()) {
                            Text(text = issue.suggestion, style = MaterialTheme.typography.bodyMedium)
                        }
                        Text(
                            text = issue.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SentenceCheckSheet(
    settings: SettingsRepository,
    word: String? = null,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SentenceCheckCard(settings = settings, word = word)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.game_done))
                }
            }
        }
    }
}
