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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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

/**
 * Multi-language study pair switcher for the Learn screen's word trainer card.
 * Supports all 5 active [DictionaryMode] pairs (`TJ ⇄ RU/EN`, `UZ ⇄ RU/EN`, `RU ⇄ EN`).
 */
@Composable
fun StudyLanguagePicker(settings: SettingsRepository, modifier: Modifier = Modifier) {
    val studyMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    val scope = rememberCoroutineScope()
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
                        .selectable(selected = isBaseSelected, role = Role.Tab) {
                            if (!isBaseSelected) {
                                val firstMode = DictionaryMode.entries.first { it.base == baseLang }
                                scope.launch { settings.setStudyMode(firstMode) }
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
                        .selectable(selected = selected, role = Role.Tab) {
                            if (!selected) scope.launch { settings.setStudyMode(item) }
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
    }
}

/**
 * Top-bar title inside the game: the deck [title] with a small "TJ ⇄ RU ▾" under it; tapping opens a menu to switch
 * the learning language. The caller restarts the round when [SettingsRepository.studyMode] changes (answers are
 * saved as they happen, so nothing is lost).
 */
@Composable
fun StudyLanguageTitle(title: String, settings: SettingsRepository) {
    val studyMode by settings.studyMode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    val a11y = "$title, ${stringResource(R.string.study_language)}: ${partnerName(studyMode)}"
    Box {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.DropdownList) { expanded = true }
                .semantics { contentDescription = a11y }
                .padding(horizontal = 4.dp, vertical = 2.dp),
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
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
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
                    onClick = {
                        expanded = false
                        if (item != studyMode) scope.launch { settings.setStudyMode(item) }
                    },
                )
            }
        }
    }
}
