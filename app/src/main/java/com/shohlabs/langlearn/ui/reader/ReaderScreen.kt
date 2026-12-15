package com.shohlabs.langlearn.ui.reader

import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.core.reader.EpubTextExtractor
import com.shohlabs.langlearn.core.text.TextNormalizer
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.ReaderDocumentEntity
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.LanguageTag
import com.shohlabs.langlearn.ui.components.rememberTtsSpeaker
import com.shohlabs.langlearn.ui.search.SentenceExplainerSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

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
    onOpenEntry: (Long) -> Unit = {},
    onOpenGrammarTopic: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val flashcards by userData.flashcards.collectAsStateWithLifecycle(initialValue = emptyList())
    val savedDocs by userData.readerDocuments.collectAsStateWithLifecycle(initialValue = emptyList())
    val mode by settings.mode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    val speaker = rememberTtsSpeaker()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var selectedPreset by remember { mutableIntStateOf(0) }
    var activeSavedDocId by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf(SAMPLE_PASSAGES.first().second) }
    var lookupDetail by remember { mutableStateOf<EntryDetail?>(null) }
    var explainSentence by remember { mutableStateOf<String?>(null) }

    val knownKeys = remember(flashcards) {
        flashcards
            .filter { it.isKnownSkipped || it.masteryStage >= 2 || it.repetitions >= 1 }
            .map { TextNormalizer.searchKey(it.headword) }
            .toSet()
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val type = context.contentResolver.getType(uri).orEmpty().lowercase()
            val displayName = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull()
            }?.takeIf { it.isNotBlank() } ?: "Imported Document"

            val isEpub = type == "application/epub+zip" || displayName.lowercase().endsWith(".epub")
            val format = if (isEpub) "epub" else "txt"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        if (isEpub) {
                            EpubTextExtractor.extract(stream)
                        } else {
                            stream.bufferedReader(Charsets.UTF_8).readText().take(300_000)
                        }
                    }.orEmpty()
                }
            }

            result.onSuccess { imported ->
                val cleaned = imported.trim()
                if (cleaned.isNotBlank()) {
                    val docTokens = cleaned.split(Regex("\\s+")).filter { it.isNotBlank() }
                    val knownHits = docTokens.count { tok ->
                        val k = TextNormalizer.searchKey(tok)
                        k.length <= 2 || k in knownKeys
                    }
                    val entity = ReaderDocumentEntity(
                        id = UUID.randomUUID().toString(),
                        title = displayName.substringBeforeLast('.').take(40).ifBlank { displayName },
                        format = format,
                        bodyText = cleaned,
                        scrollOffset = 0,
                        totalTokens = docTokens.size,
                        knownTokens = knownHits,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                    userData.insertReaderDocument(entity)
                    activeSavedDocId = entity.id
                    text = cleaned
                    Toast.makeText(context, "Saved '${entity.title}' to Library", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Document contains no readable text", Toast.LENGTH_SHORT).show()
                }
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "Could not read file", Toast.LENGTH_LONG).show()
            }
        }
    }

    val tokens = remember(text) {
        text.split(Regex("\\s+")).map { it.trim() }.filter { it.isNotEmpty() }.take(2500)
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
    val activeLeadSentence = remember(text) {
        text.split(Regex("(?<=[.!?])\\s+"))
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.take(220)
            ?: text.take(220)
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
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SAMPLE_PASSAGES.forEachIndexed { idx, (label, passage) ->
                        FilterChip(
                            selected = activeSavedDocId == null && selectedPreset == idx && text == passage,
                            onClick = {
                                activeSavedDocId = null
                                selectedPreset = idx
                                text = passage
                            },
                            label = { Text(label) },
                        )
                    }
                    savedDocs.forEach { doc ->
                        FilterChip(
                            selected = activeSavedDocId == doc.id,
                            onClick = {
                                activeSavedDocId = doc.id
                                text = doc.bodyText
                            },
                            label = {
                                Text(
                                    text = doc.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            userData.deleteReaderDocument(doc.id)
                                            if (activeSavedDocId == doc.id) {
                                                activeSavedDocId = null
                                                text = SAMPLE_PASSAGES.first().second
                                            }
                                        }
                                    },
                                    modifier = Modifier.size(18.dp),
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Delete", modifier = Modifier.size(14.dp))
                                }
                            },
                        )
                    }
                    OutlinedButton(
                        onClick = { filePicker.launch(arrayOf("text/plain", "text/markdown", "application/epub+zip")) },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import TXT / EPUB")
                    }
                }
            }

            item(key = "stats") {
                AppCard(cornerRadius = 18.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Vocabulary Coverage",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "$knownPercent% known vocabulary (${tokens.size} words)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (knownPercent >= 80) Color(0xFF2E7D32) else MaterialTheme.colorScheme.primary,
                                )
                            }
                            IconButton(onClick = {
                                if (speaker.canSpeak(mode.partner)) {
                                    speaker.speak(text.take(300), mode.partner, 0.9f, "reader_full")
                                }
                            }) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Read Aloud")
                            }
                        }
                        if (activeLeadSentence.isNotBlank()) {
                            TextButton(
                                onClick = { explainSentence = activeLeadSentence },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Explain opening sentence grammar & words")
                            }
                        }
                    }
                }
            }

            item(key = "content") {
                AppCard(cornerRadius = 20.dp) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        tokens.forEach { token ->
                            val clean = TextNormalizer.searchKey(token)
                            val isKnown = clean.length <= 2 || clean in knownKeys
                            Surface(
                                color = if (isKnown) Color.Transparent else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                                shape = RoundedCornerShape(6.dp),
                                onClick = {
                                    if (clean.isEmpty()) return@Surface
                                    scope.launch {
                                        val outcome = dictionary.search(clean, mode, limit = 1)
                                        val firstResult = outcome.results.firstOrNull()
                                        if (firstResult != null) {
                                            lookupDetail = dictionary.detail(firstResult.id, mode)
                                        } else {
                                            Toast.makeText(context, "No entry found for '$clean'", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                            ) {
                                Text(
                                    text = token,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    lookupDetail?.let { detail ->
        ModalBottomSheet(onDismissRequest = { lookupDetail = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LanguageTag(detail.entry.language)
                    IconButton(onClick = {
                        if (speaker.canSpeak(detail.entry.language)) {
                            speaker.speak(detail.entry.headword, detail.entry.language)
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Pronounce")
                    }
                }
                Text(
                    text = detail.entry.headword,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                )
                val transList = detail.translations[mode.partner].orEmpty()
                if (transList.isNotEmpty()) {
                    Text(
                        text = "• ${transList.joinToString(", ") { it.headword }}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Button(
                    onClick = {
                        scope.launch {
                            val previewText = transList.firstOrNull()?.headword ?: detail.entry.headword
                            userData.queueWordForPractice(
                                entryId = detail.entry.id,
                                language = detail.entry.language,
                                headword = detail.entry.headword,
                                preview = previewText,
                            )
                            Toast.makeText(context, "Added '${detail.entry.headword}' to practice", Toast.LENGTH_SHORT).show()
                            lookupDetail = null
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.BookmarkAdd, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Save to Flashcards")
                }
            }
        }
    }

    explainSentence?.let { sentence ->
        SentenceExplainerSheet(
            sentence = sentence,
            mode = mode,
            dictionary = dictionary,
            onOpenEntry = onOpenEntry,
            onOpenGrammarTopic = onOpenGrammarTopic,
            onDismissRequest = { explainSentence = null },
        )
    }
}
