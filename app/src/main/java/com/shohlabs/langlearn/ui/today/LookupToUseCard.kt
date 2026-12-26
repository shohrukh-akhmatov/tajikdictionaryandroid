package com.shohlabs.langlearn.ui.today

import com.shohlabs.langlearn.ui.components.AssessmentKeyboard
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.domain.model.LookupToUseAction
import com.shohlabs.langlearn.domain.model.LookupToUseFeedbackMessage
import com.shohlabs.langlearn.domain.model.LookupToUsePhase
import com.shohlabs.langlearn.domain.model.LookupToUseSessionState
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.bringIntoViewOnKeyboard
import com.shohlabs.langlearn.ui.responsive.Button
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors

/**
 * Minimal Lookup-to-Use card (LU-01–05) for Today.
 *
 * Production editorial HOLD: callers pass `null` unless a manifest passed
 * `LookupToUseLoader.admitForProduction(...)` OR an explicit preview seam injected a session
 * badged with `isPreview == true`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LookupToUseCard(
    state: LookupToUseSessionState,
    promptText: String,
    modelAnswer: String,
    onAction: (LookupToUseAction, String) -> Unit,
    onOpenDay7: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (state.phase == LookupToUsePhase.UNAVAILABLE) return

    var draft by remember(state.lessonKey, state.phase) { mutableStateOf("") }

    AppCard(
        modifier = modifier,
        borderColor = if (state.isPreview) {
            LocalExtendedColors.current.accentAmber.copy(alpha = 0.7f)
        } else {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
        },
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.lu_card_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (state.isPreview) {
                    Surface(
                        color = LocalExtendedColors.current.accentAmber.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.lu_preview_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            if (promptText.isNotBlank()) {
                Text(
                    text = promptText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when (state.phase) {
                LookupToUsePhase.READY,
                LookupToUsePhase.DEFERRED,
                -> {
                    if (state.phase == LookupToUsePhase.DEFERRED) {
                        Text(
                            text = stringResource(R.string.lu_deferred_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = { onAction(LookupToUseAction.START, "") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.lu_action_start))
                        }
                        if (state.phase == LookupToUsePhase.READY) {
                            OutlinedButton(
                                onClick = { onAction(LookupToUseAction.LATER, "") },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(stringResource(R.string.lu_action_later))
                            }
                        }
                        TextButton(onClick = { onAction(LookupToUseAction.SKIP, "") }) {
                            Text(stringResource(R.string.lu_action_skip))
                        }
                    }
                }

                LookupToUsePhase.SKIPPED -> {
                    Text(
                        text = stringResource(R.string.lu_skipped_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                LookupToUsePhase.FIRST_ATTEMPT_ACTIVE -> {
                    // Model answer is strictly hidden during the first attempt.
                    Text(
                        text = stringResource(R.string.lu_model_hidden_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AssessmentKeyboard {
                        OutlinedTextField(keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                            value = draft,
                            onValueChange = { draft = it },
                            label = { Text(stringResource(R.string.lu_input_label)) },
                            placeholder = { Text(stringResource(R.string.lu_input_placeholder)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().bringIntoViewOnKeyboard(extraBottomDp = 88.dp),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { onAction(LookupToUseAction.SUBMIT_FIRST_ATTEMPT, draft) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.lu_action_submit))
                        }
                        OutlinedButton(
                            onClick = { onAction(LookupToUseAction.LATER, "") },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(stringResource(R.string.lu_action_later))
                        }
                    }
                }

                LookupToUsePhase.FIRST_ATTEMPT_RECORDED -> {
                    Text(
                        text = stringResource(R.string.lu_first_attempt_saved),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = LocalExtendedColors.current.success,
                    )
                    state.lastFeedback?.let { fb ->
                        Text(
                            text = stringResource(when (fb.displayMessage) {
                                LookupToUseFeedbackMessage.EMPTY_RESPONSE -> R.string.domain_lu_empty
                                LookupToUseFeedbackMessage.EXACT_MATCH -> R.string.domain_lu_exact
                                LookupToUseFeedbackMessage.POLITE_ALTERNATIVE -> R.string.domain_lu_alternative
                                LookupToUseFeedbackMessage.ACCEPTED_VARIANT -> R.string.domain_lu_variant
                                LookupToUseFeedbackMessage.POLITE_REQUEST -> R.string.domain_lu_polite
                                LookupToUseFeedbackMessage.COMPARE_MODEL -> R.string.domain_lu_compare
                            }),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (state.showModelAnswer && modelAnswer.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.lu_model_answer_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = modelAnswer,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                    Text(
                        text = stringResource(R.string.lu_day7_scheduled),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val isDue = state.day7Schedule?.isDue(System.currentTimeMillis()) == true
                    if (isDue) {
                        Button(
                            onClick = onOpenDay7,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(stringResource(R.string.lu_action_open_day7))
                        }
                    }
                }

                LookupToUsePhase.DAY7_TRANSFER_ACTIVE -> {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.lu_day7_no_hint_label),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    AssessmentKeyboard {
                        OutlinedTextField(keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                            value = draft,
                            onValueChange = { draft = it },
                            label = { Text(stringResource(R.string.lu_input_label)) },
                            placeholder = { Text(stringResource(R.string.lu_input_placeholder)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().bringIntoViewOnKeyboard(extraBottomDp = 88.dp),
                        )
                    }
                    Button(
                        onClick = { onAction(LookupToUseAction.SUBMIT_DAY7_TRANSFER, draft) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.lu_action_submit_day7))
                    }
                }

                LookupToUsePhase.COMPLETED -> {
                    Text(
                        text = stringResource(R.string.lu_day7_completed),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = LocalExtendedColors.current.success,
                    )
                    state.lastFeedback?.let { fb ->
                        Text(
                            text = stringResource(when (fb.displayMessage) {
                                LookupToUseFeedbackMessage.EMPTY_RESPONSE -> R.string.domain_lu_empty
                                LookupToUseFeedbackMessage.EXACT_MATCH -> R.string.domain_lu_exact
                                LookupToUseFeedbackMessage.POLITE_ALTERNATIVE -> R.string.domain_lu_alternative
                                LookupToUseFeedbackMessage.ACCEPTED_VARIANT -> R.string.domain_lu_variant
                                LookupToUseFeedbackMessage.POLITE_REQUEST -> R.string.domain_lu_polite
                                LookupToUseFeedbackMessage.COMPARE_MODEL -> R.string.domain_lu_compare
                            }),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                LookupToUsePhase.UNAVAILABLE -> Unit
            }

            state.lastPersistError?.let {
                Text(
                    text = stringResource(R.string.domain_lu_save_unconfirmed),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
