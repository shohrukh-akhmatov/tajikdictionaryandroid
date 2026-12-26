package com.shohlabs.langlearn.ui.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.reader.ReadingAssistance
import com.shohlabs.langlearn.data.reader.ReadingTranslationResult
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.ReaderSentenceVisit
import com.shohlabs.langlearn.data.settings.ReaderTranslationAllowance
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.SearchResult
import com.shohlabs.langlearn.domain.model.SentenceExplainerAnalyzer
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.ui.components.StudyGateCard
import com.shohlabs.langlearn.ui.reader.ReaderAllowanceLabel
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect

private data class TokenLookupItem(
    val query: String,
    val match: SearchResult,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SentenceExplainerSheet(
    sentence: String,
    mode: DictionaryMode,
    dictionary: DictionaryRepository,
    onOpenEntry: (Long) -> Unit,
    onOpenGrammarTopic: (String) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    settings: SettingsRepository? = null,
    enforceReaderAllowance: Boolean = false,
    ownedVisit: ReaderSentenceVisit? = null,
    readerSourceLanguage: com.shohlabs.langlearn.domain.model.Language? = null,
) {
    val scope = rememberCoroutineScope()
    val patterns = remember(sentence) {
        SentenceExplainerAnalyzer.detectPatterns(sentence)
    }
    val tokens = remember(sentence) {
        SentenceExplainerAnalyzer.extractLookupTokens(sentence)
    }
    val gatedMode = enforceReaderAllowance
    if (gatedMode && (settings == null || ownedVisit == null || ownedVisit.sentence != sentence || ownedVisit.mode != mode)) return
    DisposableEffect(ownedVisit) { onDispose { ownedVisit?.revoke() } }
    val resolvedWords by produceState<List<TokenLookupItem>?>(initialValue = null, sentence, mode, gatedMode) {
        if (gatedMode) {
            value = emptyList()
            return@produceState
        }
        val hits = ArrayList<TokenLookupItem>()
        val seenIds = HashSet<Long>()
        for (tok in tokens) {
            val res = runCatching { dictionary.search(tok, mode, limit = 1) }.getOrNull()
                ?.results?.firstOrNull() ?: continue
            if (seenIds.add(res.id)) {
                hits += TokenLookupItem(query = tok, match = res)
            }
        }
        value = hits
    }
    var selectedToken by remember(sentence) { mutableStateOf<String?>(null) }
    var selectedResult by remember(sentence) { mutableStateOf<ReadingTranslationResult?>(null) }
    var selectedAttempt by remember(ownedVisit) { mutableStateOf<ReaderSentenceVisit.Attempt?>(null) }
    var limitReached by remember(ownedVisit) { mutableStateOf(false) }
    var allowanceUnconfirmed by remember(ownedVisit) { mutableStateOf(false) }
    var tokenNotFound by remember(sentence) { mutableStateOf(false) }
    var loadingToken by remember(sentence) { mutableStateOf(false) }

    // This belongs to the mounted sheet, not a selected-token lookup job.
    // A canceled DataStore acknowledgement still retires that entire visit.
    LaunchedEffect(ownedVisit, settings, gatedMode) {
        if (!gatedMode || ownedVisit == null || settings == null) return@LaunchedEffect
        ownedVisit.unconfirmedSignal.collect { unknown ->
            if (unknown) settings.withCurrentReaderSentenceUnconfirmed(ownedVisit) {
                selectedResult = null
                selectedAttempt = null
                selectedToken = null
                limitReached = false
                tokenNotFound = false
                loadingToken = false
                allowanceUnconfirmed = true
            }
        }
    }

    fun dismissOwned() {
        ownedVisit?.revoke()
        onDismissRequest()
    }
    fun navigate(attempt: ReaderSentenceVisit.Attempt? = null, action: () -> Unit) {
        if (!gatedMode) {
            dismissOwned()
            action()
        } else {
            val ownerSettings = settings ?: return
            val visit = ownedVisit ?: return
            scope.launch {
                ownerSettings.withCurrentReaderSentence(visit, attempt) {
                    dismissOwned()
                    action()
                }
            }
        }
    }

    ModalBottomSheet(onDismissRequest = ::dismissOwned, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.sentence_sheet_breakdown),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = sentence,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(14.dp),
                )
            }

            if (patterns.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.sentence_sheet_grammar),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                patterns.forEach { pattern ->
                    AppCard(
                        onClick = {
                            navigate { onOpenGrammarTopic(pattern.topicId) }
                        },
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = when (pattern.topicId) {
                                    "C1-U01-T01" -> stringResource(R.string.nav_pattern_inversion_title)
                                    "B1-U04-T01" -> stringResource(R.string.nav_pattern_hypothetical_title)
                                    "A2-U08-T02" -> stringResource(R.string.nav_pattern_conditional_title)
                                    "A2-U10-T01" -> stringResource(R.string.nav_pattern_passive_title)
                                    "A2-U02-T01" -> stringResource(R.string.nav_pattern_perfect_title)
                                    "A1-U05-T01" -> stringResource(R.string.nav_pattern_continuous_title)
                                    "A2-U04-T01" -> stringResource(R.string.nav_pattern_modal_title)
                                    "B1-U10-T01" -> stringResource(R.string.nav_pattern_contrast_title)
                                    "B1-U07-T01" -> stringResource(R.string.nav_pattern_relative_title)
                                    else -> pattern.title
                                },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Text(
                                        text = pattern.topicId,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Text(
                                text = when (pattern.topicId) {
                                    "C1-U01-T01" -> stringResource(R.string.nav_pattern_inversion_body)
                                    "B1-U04-T01" -> stringResource(R.string.nav_pattern_hypothetical_body)
                                    "A2-U08-T02" -> stringResource(R.string.nav_pattern_conditional_body)
                                    "A2-U10-T01" -> stringResource(R.string.nav_pattern_passive_body)
                                    "A2-U02-T01" -> stringResource(R.string.nav_pattern_perfect_body)
                                    "A1-U05-T01" -> stringResource(R.string.nav_pattern_continuous_body)
                                    "A2-U04-T01" -> stringResource(R.string.nav_pattern_modal_body)
                                    "B1-U10-T01" -> stringResource(R.string.nav_pattern_contrast_body)
                                    "B1-U07-T01" -> stringResource(R.string.nav_pattern_relative_body)
                                    else -> pattern.explanation
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Text(
                text = stringResource(R.string.sentence_sheet_key_words),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )

            if (gatedMode) {
                val ownerSettings = requireNotNull(settings)
                val visit = requireNotNull(ownedVisit)
                ReaderAllowanceLabel(settings = ownerSettings)
                if (tokens.isEmpty()) {
                    Text(
                        text = stringResource(R.string.sentence_sheet_tap_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        tokens.forEach { token ->
                            val isSelected = selectedToken == token
                            Surface(
                                enabled = !allowanceUnconfirmed,
                                onClick = {
                                    val attempt = if (allowanceUnconfirmed) null else visit.begin(token)
                                    if (attempt != null) {
                                        selectedAttempt = attempt
                                        selectedToken = token
                                        selectedResult = null
                                        limitReached = false
                                        allowanceUnconfirmed = false
                                        tokenNotFound = false
                                        loadingToken = true
                                        scope.launch {
                                            val res = try {
                                                ReadingAssistance.translateInPair(dictionary, token, visit.mode, readerSourceLanguage)
                                            } catch (cancelled: CancellationException) { throw cancelled }
                                            catch (_: Exception) { null }
                                            if (res == null) {
                                                ownerSettings.withCurrentReaderSentence(visit, attempt) {
                                                    loadingToken = false
                                                    tokenNotFound = true
                                                }
                                            } else {
                                                val outcome = ownerSettings.consumeReaderTranslationForOrigin(
                                                    visit,
                                                    attempt,
                                                    enforceQuota = !StudyAccessPolicy.isStudyUnlimited,
                                                )
                                                // The visit collector publishes any admitted unknown even
                                                // when this attempt coroutine is canceled or superseded.
                                                if (outcome == ReaderTranslationAllowance.UNCONFIRMED && visit.isUnconfirmed()) return@launch
                                                ownerSettings.withCurrentReaderSentence(visit, attempt) {
                                                    loadingToken = false
                                                    when (outcome) {
                                                        ReaderTranslationAllowance.ADMITTED -> selectedResult = res
                                                        ReaderTranslationAllowance.LIMIT -> limitReached = true
                                                        ReaderTranslationAllowance.UNCONFIRMED -> allowanceUnconfirmed = true
                                                        ReaderTranslationAllowance.STALE -> Unit
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                                },
                            ) {
                                Text(
                                    text = token,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                    when {
                        loadingToken -> {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                        limitReached -> {
                            StudyGateCard(
                                title = stringResource(R.string.reader_limit_title),
                                message = stringResource(R.string.reader_limit_body),
                                settings = ownerSettings,
                            )
                        }
                        allowanceUnconfirmed -> {
                            Text(
                                text = stringResource(R.string.reader_allowance_unconfirmed),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        selectedResult != null -> {
                            val res = selectedResult!!
                            val attempt = selectedAttempt
                            AppCard(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = res.detail.entry.headword,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = res.summary,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    if (visit.mode == visit.origin.dictionaryMode) {
                                        TextButton(
                                            onClick = {
                                                if (attempt != null) navigate(attempt) { onOpenEntry(res.detail.entry.id) }
                                            },
                                        ) {
                                            Text(stringResource(R.string.quick_lookup_open_full))
                                        }
                                    } else Text(
                                        stringResource(R.string.reader_full_entry_pair_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                        tokenNotFound -> {
                            Text(
                                text = stringResource(R.string.reader_word_not_found),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        else -> {
                            Text(
                                text = stringResource(R.string.reader_tap_word_to_translate),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                val words = resolvedWords
                if (words == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (words.isEmpty()) {
                    Text(
                        text = stringResource(R.string.sentence_sheet_tap_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        words.forEach { item ->
                            Surface(
                                onClick = {
                                    navigate { onOpenEntry(item.match.id) }
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    Text(
                                        text = item.match.headword,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = item.match.preview,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = ::dismissOwned) {
                    Text(stringResource(R.string.sentence_sheet_close))
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
