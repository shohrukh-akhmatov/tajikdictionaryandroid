package com.shohlabs.langlearn.ui.reader

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.core.text.TextNormalizer
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.LanguageTag
import com.shohlabs.langlearn.ui.components.rememberTtsSpeaker
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors

private val SAMPLE_PASSAGES = listOf(
    "A1 Café" to "Salom! Men bugun choy va non istayman. Rahmat, bu juda mazali. Good morning, can I have tea and fresh bread please?",
    "A2 Travel" to "Imrӯz man ba bozor va ba istgoh meravam. Kitob dar xona ast. Today I take the bus to the station and meet my friend.",
    "B1 Daily News" to "Сегодня утром в городе открылась новая библиотека и современный центр обучения языкам для всех возрастов.",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
    onPracticeUnknown: () -> Unit,
    onOpenEntry: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val flashcards by userData.flashcards.collectAsStateWithLifecycle(initialValue = emptyList())
    val mode by settings.mode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    val speaker = rememberTtsSpeaker()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var selectedPreset by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf(SAMPLE_PASSAGES.first().second) }
    var lookupDetail by remember { mutableStateOf<EntryDetail?>(null) }
    var lookupToken by remember { mutableStateOf<String?>(null) }

    val knownKeys = remember(flashcards) {
        flashcards
            .filter { it.isKnownSkipped || it.masteryStage >= 2 || it.repetitions >= 1 }
            .map { TextNormalizer.searchKey(it.headword) }
            .toSet()
    }
    val tokens = remember(text) {
        text.split(Regex("\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
    }
    val knownPercent = remember(tokens, knownKeys) {
        if (tokens.isEmpty()) 0 else {
            val hits = tokens.count { tok ->
                val clean = TextNormalizer.searchKey(tok)
                clean.length <= 2 || clean in knownKeys
            }
            ((hits * 100f) / tokens.size).toInt().coerceIn(0, 100)
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(R.string.reader_mode_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "presets") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SAMPLE_PASSAGES.forEachIndexed { idx, (label, passage) ->
                        FilterChip(
                            selected = selectedPreset == idx && text == passage,
                            onClick = {
                                selectedPreset = idx
                                text = passage
                            },
                            label = { Text(label) },
                        )
                    }
                }
            }

            item(key = "pct_banner") {
                AppCard(containerColor = LocalExtendedColors.current.successContainer.copy(alpha = 0.6f)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            stringResource(R.string.reader_known_pct, knownPercent),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(stringResource(R.string.reader_mode_sub), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            item(key = "interactive_text") {
                AppCard {
                    FlowRow(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        tokens.forEach { tok ->
                            val clean = TextNormalizer.searchKey(tok)
                            val isKnown = clean.length <= 2 || clean in knownKeys
                            Surface(
                                onClick = {
                                    lookupToken = tok.trim(',', '.', '!', '?', ';', ':', '"', '«', '»')
                                    scope.launch {
                                        val cleanQuery = lookupToken.orEmpty()
                                        val res = dictionary.search(cleanQuery, mode, limit = 3).results.firstOrNull()
                                        lookupDetail = res?.let { dictionary.detail(it.id, mode) }
                                    }
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = if (isKnown) {
                                    MaterialTheme.colorScheme.surface
                                } else {
                                    LocalExtendedColors.current.accentContainer.copy(alpha = 0.7f)
                                },
                            ) {
                                Text(
                                    text = tok,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isKnown) FontWeight.Normal else FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "paste_box") {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.reader_mode_sub)) },
                    minLines = 3,
                )
            }

            item(key = "practice_btn") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val studyMode = settings.studyMode.first()
                                var added = 0
                                val unknownTokens = tokens
                                    .map { it.trim(',', '.', '!', '?', ';', ':', '"', '«', '»') }
                                    .filter { TextNormalizer.searchKey(it).length >= 3 && TextNormalizer.searchKey(it) !in knownKeys }
                                    .distinctBy { TextNormalizer.searchKey(it) }
                                    .take(20)
                                for (tok in unknownTokens) {
                                    val hit = dictionary.search(tok, mode, limit = 1).results.firstOrNull() ?: continue
                                    val d = dictionary.detail(hit.id, studyMode) ?: continue
                                    val preview = d.translations[studyMode.translationTarget(d.entry.language)]
                                        ?.take(3)?.joinToString(", ") { it.headword }
                                        ?.ifBlank { hit.preview } ?: hit.preview
                                    if (preview.isNotBlank()) {
                                        userData.queueWordForPractice(d.entry.id, d.entry.language, d.entry.headword, preview)
                                        added += 1
                                    }
                                }
                                Toast.makeText(
                                    context,
                                    if (added > 0) "Added $added words to your study deck!" else "No new dictionary matches found.",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                if (added > 0) onPracticeUnknown()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Filled.BookmarkAdd, contentDescription = null)
                        Spacer(Modifier.size(6.dp))
                        Text("Build Study Deck from Unknown Words")
                    }
                    Button(
                        onClick = onPracticeUnknown,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.reader_practice_unknown))
                    }
                }
            }
        }
    }

    if (lookupToken != null) {
        ModalBottomSheet(onDismissRequest = { lookupToken = null; lookupDetail = null }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (lookupDetail == null) {
                    Text(lookupToken!!, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.entry_not_found), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val d = lookupDetail!!
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LanguageTag(d.entry.language)
                        Text(d.entry.stressedHeadword ?: d.entry.headword, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (speaker.canSpeak(d.entry.language)) {
                            IconButton(onClick = { speaker.speak(d.entry.headword, d.entry.language, 1.0f, "rdr_${d.entry.id}") }) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = stringResource(R.string.listen), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    val preview = d.translations.values.flatten().distinctBy { it.headword }.take(4).joinToString(", ") { it.headword }
                    Text(preview, style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val studyMode = settings.studyMode.first()
                                    val studyPreview = d.translations[studyMode.translationTarget(d.entry.language)]
                                        ?.take(3)?.joinToString(", ") { it.headword }?.ifBlank { preview } ?: preview
                                    userData.setFavorite(d.entry.id, d.entry.language, d.entry.headword, studyPreview, true)
                                    userData.queueWordForPractice(d.entry.id, d.entry.language, d.entry.headword, studyPreview)
                                    Toast.makeText(context, context.getString(R.string.detail_queued_toast), Toast.LENGTH_SHORT).show()
                                }
                                lookupToken = null
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(stringResource(R.string.quick_lookup_save_learn))
                        }
                        OutlinedButton(onClick = { val id = d.entry.id; lookupToken = null; onOpenEntry(id) }) {
                            Text(stringResource(R.string.quick_lookup_open_full))
                        }
                    }
                }
            }
        }
    }
}
