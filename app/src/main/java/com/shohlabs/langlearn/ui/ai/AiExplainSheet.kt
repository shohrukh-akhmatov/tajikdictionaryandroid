package com.shohlabs.langlearn.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.VerifiedUser
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.json.JSONObject
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.cloud.AiAssistantResponse
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.ui.components.StudyAdGateCard
import com.shohlabs.langlearn.ui.study.SentenceCheckCard
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiExplainSheet(
    detail: EntryDetail,
    settings: SettingsRepository,
    preferredLanguage: Language,
    appLanguage: String,
    learnerLevel: String,
    learnerGoal: String,
    installId: String,
    aiMemoryEnabled: Boolean,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val activeProfile by settings.activeProfile.collectAsStateWithLifecycle(initialValue = LearnerProfile.defaultProfile())
    var roleplayUnlocked by remember { mutableStateOf(false) }
    var selectedAction by remember { mutableStateOf("explain") }
    var userInput by remember { mutableStateOf("") }
    var compareWith by remember { mutableStateOf("") }
    var scenario by remember { mutableStateOf("cafe") }
    var turnIndex by remember { mutableStateOf(0) }
    var response by remember { mutableStateOf<AiAssistantResponse?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var reported by remember { mutableStateOf(false) }

    val translations = remember(detail, preferredLanguage) {
        (detail.translations[preferredLanguage] ?: detail.translations.values.flatten())
            .map { it.headword }
            .distinct()
            .take(5)
    }
    val example = remember(detail) {
        detail.examples.firstOrNull()?.let { ex ->
            listOfNotNull(ex.tg.takeIf { it.isNotBlank() }, ex.en, ex.ru, ex.uz).joinToString(" — ")
        }
    }

    fun runQuery(action: String, forceOnline: Boolean = false) {
        if (!forceOnline && (action == "explain" || action == "compare" || action == "explain_mistake")) {
            response = SupabaseSyncClient.offlineGroundedFallback(
                action = action,
                headword = detail.entry.headword,
                pos = detail.entry.pos?.label,
                translations = translations,
                example = example,
                baseLang = appLanguage,
                targetLang = detail.entry.language.code,
                learnerLevel = learnerLevel.ifBlank { "A1" },
                learnerGoal = if (aiMemoryEnabled) learnerGoal.ifBlank { "everyday" } else "general",
                userInput = null,
                compareWith = compareWith.takeIf { action == "compare" },
            )
            isLoading = false
            return
        }
        isLoading = true
        scope.launch {
            response = SupabaseSyncClient.askAiAssistant(
                action = action,
                headword = detail.entry.headword,
                targetLang = detail.entry.language.code,
                baseLang = appLanguage,
                pos = detail.entry.pos?.label,
                translations = translations,
                example = example,
                learnerLevel = learnerLevel.ifBlank { "A1" },
                learnerGoal = if (aiMemoryEnabled) learnerGoal.ifBlank { "everyday" } else "general",
                userInput = userInput.takeIf { action == "correct" || action == "roleplay" },
                compareWith = compareWith.takeIf { action == "compare" },
                scenario = scenario.takeIf { action == "roleplay" },
                turnIndex = if (action == "roleplay") turnIndex else 0,
            )
            isLoading = false
        }
    }

    LaunchedEffect(detail.entry.id) {
        runQuery("explain")
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                Text(
                    stringResource(R.string.ai_assistant_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = LocalExtendedColors.current.successContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Filled.VerifiedUser,
                        contentDescription = null,
                        tint = LocalExtendedColors.current.success,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        stringResource(R.string.ai_grounded_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalExtendedColors.current.success,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = selectedAction == "explain",
                    onClick = { selectedAction = "explain"; runQuery("explain") },
                    label = { Text(stringResource(R.string.ai_action_explain)) },
                )
                FilterChip(
                    selected = selectedAction == "compare",
                    onClick = { selectedAction = "compare" },
                    label = { Text(stringResource(R.string.ai_action_compare)) },
                )
                FilterChip(
                    selected = selectedAction == "correct",
                    onClick = { selectedAction = "correct" },
                    label = { Text(stringResource(R.string.ai_action_correct)) },
                )
                FilterChip(
                    selected = selectedAction == "roleplay",
                    onClick = {
                        selectedAction = "roleplay"
                        turnIndex = 0
                        if (roleplayUnlocked || activeProfile.isChild) {
                            runQuery("roleplay")
                        }
                    },
                    label = { Text("Written Role-Play") },
                )
            }

            if (selectedAction == "compare") {
                OutlinedTextField(
                    value = compareWith,
                    onValueChange = { compareWith = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = {
                        Text(
                            text = "Compare \"${detail.entry.headword}\" with...",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingIcon = {
                        Button(
                            onClick = { if (compareWith.isNotBlank()) runQuery("compare") },
                            shape = RoundedCornerShape(10.dp),
                        ) { Text("Go") }
                    },
                )
            } else if (selectedAction == "correct") {
                SentenceCheckCard(settings = settings, word = detail.entry.headword)
            } else if (selectedAction == "roleplay") {
                if (!roleplayUnlocked && !activeProfile.isChild) {
                    StudyAdGateCard(
                        title = stringResource(R.string.gate_roleplay_title),
                        message = stringResource(R.string.gate_roleplay_msg),
                        actionLabel = stringResource(R.string.study_gate_continue),
                        isChildProfile = false,
                        onContinue = {
                            roleplayUnlocked = true
                            turnIndex = 0
                            runQuery("roleplay")
                        },
                    )
                } else {
                Text(
                    "Written contextual production practice",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        "cafe" to "Café",
                        "airport" to "Airport",
                        "job_interview" to "Job",
                        "doctor" to "Doctor",
                        "housing" to "Housing",
                    ).forEach { (key, title) ->
                        FilterChip(
                            selected = scenario == key,
                            onClick = {
                                scenario = key
                                turnIndex = 0
                                userInput = ""
                                runQuery("roleplay")
                            },
                            label = { Text(title) },
                        )
                    }
                }
                OutlinedTextField(
                    value = userInput,
                    onValueChange = { userInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            text = "Reply using \"${detail.entry.headword}\"...",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingIcon = {
                        Button(
                            enabled = userInput.isNotBlank() && !isLoading,
                            onClick = {
                                turnIndex += 1
                                runQuery("roleplay")
                            },
                            shape = RoundedCornerShape(10.dp),
                        ) { Text("Send") }
                    },
                )
                }
            }

            val showResponseCard = selectedAction != "correct" &&
                (selectedAction != "roleplay" || roleplayUnlocked || activeProfile.isChild)
            if (showResponseCard) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isLoading) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("Thinking with dictionary facts…", style = MaterialTheme.typography.bodyMedium)
                        }
                    } else if (response != null) {
                        Text(
                            response!!.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            response!!.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    enabled = !reported && response != null,
                    onClick = {
                        reported = true
                        scope.launch {
                            SupabaseSyncClient.submitContentFeedback(
                                installId = installId,
                                entryId = detail.entry.id,
                                headword = detail.entry.headword,
                                feedbackType = "ai_report",
                                payloadJson = JSONObject()
                                    .put("action", selectedAction)
                                    .put("text", response?.text.orEmpty()),
                            )
                        }
                    },
                ) {
                    Icon(Icons.Filled.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(if (reported) "Reported — thank you" else "Report issue")
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.game_done))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
