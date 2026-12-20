package com.shohlabs.langlearn.ui.study

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.HarperGrammarBridge
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.SentenceCheck
import com.shohlabs.langlearn.domain.model.StudyAllowance
import com.shohlabs.langlearn.domain.model.WritingIssue
import com.shohlabs.langlearn.ui.components.StudyAdGateCard
import com.shohlabs.langlearn.ui.responsive.Button
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SentenceCheckCard(
    settings: SettingsRepository,
    word: String? = null,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val remaining by settings.remainingAllowanceFlow(StudyAllowance.SENTENCES)
        .collectAsStateWithLifecycle(initialValue = StudyAllowance.SENTENCES.dailyBaseLimit)
    val activeProfile by settings.activeProfile
        .collectAsStateWithLifecycle(initialValue = LearnerProfile.defaultProfile())

    var draft by remember { mutableStateOf("") }
    var checked by remember { mutableStateOf<List<Pair<String, List<WritingIssue>>>>(emptyList()) }
    var isChecking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var needsBatchUnlock by remember { mutableStateOf(false) }

    val tooLongMsg = stringResource(R.string.sentence_check_too_long)
    val enterEnglishMsg = stringResource(R.string.sentence_check_enter_english)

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
                draft = it
                checked = emptyList()
                message = null
                needsBatchUnlock = false
            },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 6,
            placeholder = { Text(stringResource(R.string.sentence_check_placeholder)) },
        )
        Text(
            text = stringResource(R.string.sentence_check_left_fmt, remaining),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        if (remaining == 0) {
            StudyAdGateCard(
                title = stringResource(R.string.sentence_check_limit_title),
                message = stringResource(R.string.sentence_check_limit_body),
                actionLabel = stringResource(R.string.sentence_check_unlock_more),
                isChildProfile = activeProfile.isChild,
                onContinue = {
                    scope.launch {
                        settings.grantBonusAllowance(StudyAllowance.SENTENCES)
                        message = null
                        needsBatchUnlock = false
                    }
                },
            )
        } else {
            val batchTemplate = stringResource(R.string.sentence_check_batch_too_large_fmt)
            Button(
                enabled = draft.isNotBlank() && checked.isEmpty() && !isChecking,
                onClick = {
                    if (checked.isNotEmpty() || isChecking) return@Button
                    if (draft.toByteArray(Charsets.UTF_8).size > 4000) {
                        message = tooLongMsg
                        needsBatchUnlock = false
                        return@Button
                    }
                    val sentences = SentenceCheck.sentences(draft)
                    if (sentences.isEmpty()) {
                        message = enterEnglishMsg
                        needsBatchUnlock = false
                        return@Button
                    }
                    val draftSnapshot = draft
                    scope.launch {
                        if (settings.consumeAllowance(StudyAllowance.SENTENCES, count = sentences.size)) {
                            isChecking = true
                            message = null
                            needsBatchUnlock = false
                            val results = withContext(HarperGrammarBridge.grammarDispatcher) {
                                sentences.map { it to SentenceCheck.issues(it) }
                            }
                            if (draft == draftSnapshot) {
                                checked = results
                            }
                            isChecking = false
                        } else {
                            message = String.format(batchTemplate, sentences.size)
                            needsBatchUnlock = true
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
        if (needsBatchUnlock && remaining > 0 && !activeProfile.isChild) {
            StudyAdGateCard(
                title = stringResource(R.string.sentence_check_limit_title),
                message = stringResource(R.string.sentence_check_limit_body),
                actionLabel = stringResource(R.string.sentence_check_unlock_more),
                isChildProfile = false,
                onContinue = {
                    scope.launch {
                        settings.grantBonusAllowance(StudyAllowance.SENTENCES)
                        message = null
                        needsBatchUnlock = false
                    }
                },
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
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
            Spacer(Modifier.height(12.dp))
        }
    }
}
