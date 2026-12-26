package com.shohlabs.langlearn.ui.study

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language

@Composable
private fun partnerName(mode: DictionaryMode): String = when (mode.partner) {
    Language.ENGLISH -> stringResource(R.string.lang_english)
    Language.UZBEK -> stringResource(R.string.lang_uzbek)
    else -> stringResource(R.string.lang_russian)
}

@Composable
private fun baseName(lang: Language): String = when (lang) {
    Language.TAJIK -> stringResource(R.string.lang_tajik)
    Language.RUSSIAN -> stringResource(R.string.lang_russian)
    Language.UZBEK -> stringResource(R.string.lang_uzbek)
    Language.ENGLISH -> stringResource(R.string.lang_english)
}

/** A queued language change cannot borrow a later resumed presentation. */
internal class StudyLanguageSelectionGate {
    private var visit: Any? = null
    private var request: Any? = null
    @Synchronized fun mount(): Any = visit ?: Any().also { visit = it }
    @Synchronized fun retire() { visit = null; request = null }
    @Synchronized fun isCurrent(ticket: Any): Boolean = visit === ticket
    @Synchronized fun begin(ticket: Any): Any? =
        if (visit === ticket && request == null) Any().also { request = it } else null
    @Synchronized fun permits(ticket: Any, attempt: Any): Boolean = visit === ticket && request === attempt
    @Synchronized fun finish(ticket: Any, attempt: Any) {
        if (visit === ticket && request === attempt) request = null
    }
}

private class StudyLanguageSelection(
    val mode: DictionaryMode,
    val enabled: Boolean,
    val visit: Any?,
    val unconfirmed: Boolean,
    val select: (DictionaryMode) -> Unit,
)

@Composable
private fun rememberStudyLanguageSelection(settings: SettingsRepository): StudyLanguageSelection {
    val observedMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    val owner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val renderedOwner = owner
    val renderedFrame = frame
    val scope = rememberCoroutineScope()
    val gate = remember(settings, lifecycle, renderedOwner, renderedFrame) { StudyLanguageSelectionGate() }
    var visit by remember(gate) { mutableStateOf<Any?>(null) }
    var pending by remember(gate) { mutableStateOf<Any?>(null) }
    var unconfirmed by remember(gate) { mutableStateOf(false) }
    DisposableEffect(gate, lifecycle) {
        fun mount() {
            if (lifecycle.currentState == Lifecycle.State.RESUMED) visit = gate.mount()
        }
        fun retire() {
            gate.retire()
            visit = null
            pending = null
            unconfirmed = false
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mount()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> retire()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        mount()
        onDispose { retire(); lifecycle.removeObserver(observer) }
    }
    val renderedVisit = visit
    fun current(): Boolean = renderedOwner != null && renderedVisit != null &&
        gate.isCurrent(renderedVisit) && lifecycle.currentState == Lifecycle.State.RESUMED &&
        settings.practicePresentation.value === renderedFrame && renderedFrame.allows(renderedOwner)
    val mode = renderedOwner?.mode ?: observedMode
    fun select(next: DictionaryMode) {
        val expected = renderedOwner ?: return
        val ticket = renderedVisit ?: return
        if (next == mode || pending != null || !current()) return
        val operation = gate.begin(ticket) ?: return
        pending = operation
        unconfirmed = false
        scope.launch {
            try {
                val selected = settings.setStudyModeOwned(expected, renderedFrame, next) {
                    gate.permits(ticket, operation) && lifecycle.currentState == Lifecycle.State.RESUMED &&
                        settings.practicePresentation.value === renderedFrame
                }
                // No optimistic language or success message. A valid committed
                // transition replaces the frame and is displayed by its flows.
                if (selected == null && gate.permits(ticket, operation) && current()) unconfirmed = true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (gate.permits(ticket, operation) && current()) unconfirmed = true
            } finally {
                gate.finish(ticket, operation)
                if (pending === operation) pending = null
            }
        }
    }
    return StudyLanguageSelection(mode, current() && pending == null, renderedVisit, unconfirmed && current(), ::select)
}

/**
 * Multi-language study pair switcher for the Learn screen's word trainer card.
 * Supports all 5 active [DictionaryMode] pairs (`TJ ⇄ RU/EN`, `UZ ⇄ RU/EN`, `RU ⇄ EN`).
 */
@Composable
fun StudyLanguagePicker(settings: SettingsRepository, modifier: Modifier = Modifier) {
    val selection = rememberStudyLanguageSelection(settings)
    val studyMode = selection.mode
    val label = stringResource(R.string.study_language)
    val baseOptions = listOf(Language.TAJIK, Language.UZBEK, Language.RUSSIAN)
    val targetModes = remember(studyMode.base) {
        DictionaryMode.entries.filter { it.base == studyMode.base }
    }
    Column(
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.selectableGroup().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            baseOptions.forEach { baseLang ->
                val isBaseSelected = studyMode.base == baseLang
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (isBaseSelected) MaterialTheme.colorScheme.secondary
                            else MaterialTheme.colorScheme.surfaceContainer,
                        )
                        .selectable(selected = isBaseSelected, enabled = selection.enabled, role = Role.Tab) {
                            if (!isBaseSelected) {
                                val firstMode = DictionaryMode.entries.first { it.base == baseLang }
                                selection.select(firstMode)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${baseName(baseLang)} ⇄",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isBaseSelected) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            targetModes.forEach { item ->
                val selected = item == studyMode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .sizeIn(minWidth = 48.dp, minHeight = 50.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainer,
                        )
                        .selectable(selected = selected, enabled = selection.enabled, role = Role.Tab) {
                            if (!selected) selection.select(item)
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        partnerName(item),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (selection.unconfirmed) {
            Text(stringResource(R.string.study_language_change_unconfirmed),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

/** Active practice owns a frozen direction and cannot change it mid-round. */
@Composable
fun ReadOnlyStudyLanguageTitle(title: String, studyMode: DictionaryMode) {
    val a11y = "$title, ${stringResource(R.string.study_language)}: ${baseName(studyMode.base)} ⇄ ${partnerName(studyMode)}"
    Column(modifier = Modifier.semantics { contentDescription = a11y }.padding(horizontal = 4.dp, vertical = 2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${studyMode.base.tag} ⇄ ${studyMode.partner.tag}",
            style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary)
    }
}

/** A browse-only vocabulary title may switch the settled learning direction. */
@Composable
fun StudyLanguageTitle(title: String, settings: SettingsRepository) {
    val selection = rememberStudyLanguageSelection(settings)
    val studyMode = selection.mode
    var expanded by remember(selection.visit, studyMode, selection.enabled) { mutableStateOf(false) }
    val a11y = "$title, ${stringResource(R.string.study_language)}: ${partnerName(studyMode)}"
    Box {
        Column(
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = selection.enabled, role = Role.DropdownList) { expanded = true }
                .semantics { contentDescription = a11y }
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${studyMode.base.tag} ⇄ ${studyMode.partner.tag}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
            }
            if (selection.unconfirmed) {
                // Keep the error local to the still-current browse owner.
                Text(stringResource(R.string.study_language_change_unconfirmed),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }
        DropdownMenu(expanded = expanded && selection.enabled, onDismissRequest = { expanded = false }) {
            Text(
                stringResource(R.string.study_language),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            DictionaryMode.entries.forEach { item ->
                DropdownMenuItem(
                    text = { Text("${item.base.tag} ⇄ ${partnerName(item)}") },
                    trailingIcon = {
                        if (item == studyMode) Icon(Icons.Filled.Check, contentDescription = null)
                    },
                    enabled = selection.enabled && item != studyMode,
                    onClick = {
                        expanded = false
                        if (item != studyMode) selection.select(item)
                    },
                )
            }
        }
    }
}
