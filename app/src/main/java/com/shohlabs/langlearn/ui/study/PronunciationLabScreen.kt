package com.shohlabs.langlearn.ui.study

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.io.File
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.PrebundledAudioCatalog
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.BundledSentenceAudioPlayer
import com.shohlabs.langlearn.ui.components.rememberTtsSpeaker
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors

private data class PhoneticPair(
    val left: String,
    val right: String,
    val ipaLeft: String,
    val ipaRight: String,
)

private data class PronunciationModule(
    val id: String,
    val title: String,
    val contrastLabel: String,
    val tipRes: Int,
    val pairs: List<PhoneticPair>,
)

private val PRONUNCIATION_MODULES = listOf(
    PronunciationModule(
        id = "th_s_z",
        title = "Interdental /θ/ & /ð/",
        contrastLabel = "think vs. sink · they vs. day",
        tipRes = R.string.pron_lab_tip_th_s_z,
        pairs = listOf(
            PhoneticPair("think", "sink", "/θɪŋk/", "/sɪŋk/"),
            PhoneticPair("thank", "sank", "/θæŋk/", "/sæŋk/"),
            PhoneticPair("three", "tree", "/θriː/", "/triː/"),
            PhoneticPair("they", "day", "/ðeɪ/", "/deɪ/"),
        ),
    ),
    PronunciationModule(
        id = "w_v",
        title = "/w/ vs. /v/",
        contrastLabel = "west vs. vest · wine vs. vine",
        tipRes = R.string.pron_lab_tip_w_v,
        pairs = listOf(
            PhoneticPair("west", "vest", "/west/", "/vest/"),
            PhoneticPair("wine", "vine", "/waɪn/", "/vaɪn/"),
            PhoneticPair("wet", "vet", "/wet/", "/vet/"),
            PhoneticPair("worse", "verse", "/wɜːs/", "/vɜːs/"),
        ),
    ),
    PronunciationModule(
        id = "short_long_i",
        title = "/ɪ/ vs. /iː/",
        contrastLabel = "ship vs. sheep · live vs. leave",
        tipRes = R.string.pron_lab_tip_short_long_i,
        pairs = listOf(
            PhoneticPair("ship", "sheep", "/ʃɪp/", "/ʃiːp/"),
            PhoneticPair("live", "leave", "/lɪv/", "/liːv/"),
            PhoneticPair("sit", "seat", "/sɪt/", "/siːt/"),
            PhoneticPair("bit", "beat", "/bɪt/", "/biːt/"),
        ),
    ),
    PronunciationModule(
        id = "ae_e",
        title = "/æ/ vs. /e/",
        contrastLabel = "bad vs. bed · man vs. men",
        tipRes = R.string.pron_lab_tip_ae_e,
        pairs = listOf(
            PhoneticPair("bad", "bed", "/bæd/", "/bed/"),
            PhoneticPair("man", "men", "/mæn/", "/men/"),
            PhoneticPair("sat", "set", "/sæt/", "/set/"),
            PhoneticPair("pan", "pen", "/pæn/", "/pen/"),
        ),
    ),
    PronunciationModule(
        id = "u_short_long",
        title = "/ʊ/ vs. /uː/",
        contrastLabel = "full vs. fool · pull vs. pool",
        tipRes = R.string.pron_lab_tip_u_short_long,
        pairs = listOf(
            PhoneticPair("full", "fool", "/fʊl/", "/fuːl/"),
            PhoneticPair("pull", "pool", "/pʊl/", "/puːl/"),
            PhoneticPair("look", "Luke", "/lʊk/", "/luːk/"),
            PhoneticPair("stood", "stewed", "/stʊd/", "/stjuːd/"),
        ),
    ),
    PronunciationModule(
        id = "velar_ng",
        title = "Velar /ŋ/ (no hard /g/)",
        contrastLabel = "sin vs. sing · thin vs. thing",
        tipRes = R.string.pron_lab_tip_velar_ng,
        pairs = listOf(
            PhoneticPair("sin", "sing", "/sɪn/", "/sɪŋ/"),
            PhoneticPair("thin", "thing", "/θɪn/", "/θɪŋ/"),
            PhoneticPair("win", "wing", "/wɪn/", "/wɪŋ/"),
            PhoneticPair("ran", "rang", "/ræn/", "/ræŋ/"),
        ),
    ),
    PronunciationModule(
        id = "aspiration_voicing",
        title = "Aspiration & Final Voicing",
        contrastLabel = "cap vs. cab · back vs. bag",
        tipRes = R.string.pron_lab_tip_aspiration_voicing,
        pairs = listOf(
            PhoneticPair("cap", "cab", "/kæp/", "/kæb/"),
            PhoneticPair("back", "bag", "/bæk/", "/bæɡ/"),
            PhoneticPair("bet", "bed", "/bet/", "/bed/"),
            PhoneticPair("coat", "code", "/kəʊt/", "/kəʊd/"),
        ),
    ),
    PronunciationModule(
        id = "word_stress",
        title = "Noun/Verb Word Stress",
        contrastLabel = "PREsent (noun) vs. preSENT (verb)",
        tipRes = R.string.pron_lab_tip_word_stress,
        pairs = listOf(
            PhoneticPair("record", "export", "/ˈrekɔːd/", "/ɪkˈspɔːt/"),
            PhoneticPair("present", "permit", "/ˈprezənt/", "/pəˈmɪt/"),
            PhoneticPair("increase", "project", "/ˈɪnkriːs/", "/prəˈdʒekt/"),
            PhoneticPair("desert", "dessert", "/ˈdezət/", "/dɪˈzɜːt/"),
        ),
    ),
)

private enum class PronLabTab {
    MINIMAL_PAIRS,
    SHADOWING,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PronunciationLabScreen(
    audioCatalog: PrebundledAudioCatalog,
    settings: SettingsRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val speaker = rememberTtsSpeaker()
    var activeTab by remember { mutableStateOf(PronLabTab.MINIMAL_PAIRS) }
    var selectedModuleIdx by remember { mutableIntStateOf(0) }
    var activePairIdx by remember { mutableIntStateOf(0) }
    var targetIsRight by remember { mutableStateOf(false) }
    var quizFeedback by remember { mutableStateOf<Boolean?>(null) }
    var drillCorrect by remember { mutableIntStateOf(0) }
    var drillTotal by remember { mutableIntStateOf(0) }

    var shadowingLang by remember { mutableStateOf(Language.ENGLISH) }
    var activeShadowIdx by remember { mutableIntStateOf(0) }
    var smoothCount by remember { mutableIntStateOf(0) }

    // Local RAM/cache-only 4s shadowing recorder + playback (deleted on exit per §38.2)
    val shadowTempFile = remember(context) { File(context.cacheDir, "zabonomuz_shadow_tmp.m4a") }
    var wordPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var activeRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var hasRecordedShadow by remember { mutableStateOf(false) }
    var micStatus by remember { mutableStateOf<String?>(null) }

    fun stopAndCleanupAudio() {
        runCatching { wordPlayer?.stop() }
        runCatching { wordPlayer?.release() }
        wordPlayer = null
        runCatching { activeRecorder?.stop() }
        runCatching { activeRecorder?.release() }
        activeRecorder = null
        isRecording = false
        runCatching { if (shadowTempFile.exists()) shadowTempFile.delete() }
        hasRecordedShadow = false
    }

    DisposableEffect(Unit) {
        onDispose { stopAndCleanupAudio() }
    }

    fun startShadowRecording() {
        micStatus = null
        runCatching { activeRecorder?.release() }
        @Suppress("DEPRECATION")
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            MediaRecorder()
        }
        val started = runCatching {
            if (shadowTempFile.exists()) shadowTempFile.delete()
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioSamplingRate(16_000)
            rec.setAudioChannels(1)
            rec.setOutputFile(shadowTempFile.absolutePath)
            rec.prepare()
            rec.start()
            true
        }.getOrElse { err ->
            runCatching { rec.release() }
            micStatus = err.message ?: "Could not start recording"
            false
        }
        if (started) {
            activeRecorder = rec
            isRecording = true
            hasRecordedShadow = false
        }
    }

    fun stopShadowRecording() {
        runCatching { activeRecorder?.stop() }
        runCatching { activeRecorder?.release() }
        activeRecorder = null
        isRecording = false
        hasRecordedShadow = shadowTempFile.exists() && shadowTempFile.length() > 0L
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startShadowRecording()
        else micStatus = "Microphone permission needed only if you want to record & compare (optional)."
    }

    LaunchedEffect(isRecording) {
        if (!isRecording) return@LaunchedEffect
        delay(4_000L)
        if (isRecording) stopShadowRecording()
    }

    fun playRecordedShadow() {
        if (!shadowTempFile.exists()) return
        runCatching { wordPlayer?.stop() }
        runCatching { wordPlayer?.release() }
        val p = MediaPlayer()
        val ok = runCatching {
            p.setDataSource(shadowTempFile.absolutePath)
            p.prepare()
            p.setOnCompletionListener { runCatching { it.release() } }
            p.start()
            true
        }.getOrDefault(false)
        if (ok) {
            wordPlayer = p
        } else {
            runCatching { p.release() }
        }
    }

    val activeModule = PRONUNCIATION_MODULES[selectedModuleIdx]
    val activePair = activeModule.pairs[activePairIdx % activeModule.pairs.size]

    val shadowClips = remember(audioCatalog, shadowingLang) {
        audioCatalog.sentenceEntriesFor(shadowingLang, naturalOnly = true)
    }

    fun playPromptWord(word: String, rate: Float = 1.0f) {
        val assetPath = "audio/pron_lab/${word.trim().lowercase()}.mp3"
        runCatching { wordPlayer?.stop() }
        runCatching { wordPlayer?.release() }
        val player = MediaPlayer()
        val played = runCatching {
            context.assets.openFd(assetPath).use { afd ->
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            player.prepare()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                runCatching { player.playbackParams = PlaybackParams().apply { setSpeed(rate) } }
            }
            player.setOnCompletionListener { runCatching { it.release() } }
            player.start()
            wordPlayer = player
            true
        }.getOrDefault(false)
        if (!played) {
            runCatching { player.release() }
            if (speaker.canSpeak(Language.ENGLISH, word)) {
                speaker.speak(word, Language.ENGLISH, rate, "pron_lab_${word}_$rate")
            }
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    title = { Text(stringResource(R.string.pron_lab_title), fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    },
                )
                SecondaryTabRow(selectedTabIndex = activeTab.ordinal) {
                    Tab(
                        selected = activeTab == PronLabTab.MINIMAL_PAIRS,
                        onClick = { activeTab = PronLabTab.MINIMAL_PAIRS },
                        text = { Text(stringResource(R.string.pron_lab_tab_modules)) },
                        icon = { Icon(Icons.Filled.Hearing, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                    Tab(
                        selected = activeTab == PronLabTab.SHADOWING,
                        onClick = { activeTab = PronLabTab.SHADOWING },
                        text = { Text(stringResource(R.string.pron_lab_tab_shadowing)) },
                        icon = { Icon(Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                }
            }
        },
    ) { padding ->
        if (activeTab == PronLabTab.MINIMAL_PAIRS) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PRONUNCIATION_MODULES.forEachIndexed { idx, mod ->
                        FilterChip(
                            selected = selectedModuleIdx == idx,
                            onClick = {
                                selectedModuleIdx = idx
                                activePairIdx = 0
                                quizFeedback = null
                                targetIsRight = (idx + activePairIdx) % 2 == 1
                            },
                            label = { Text(mod.title) },
                        )
                    }
                }

                AppCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(activeModule.contrastLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(stringResource(activeModule.tipRes), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                AppCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.pron_lab_hear_distinguish), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(stringResource(R.string.pron_lab_score, drillCorrect, drillTotal), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }

                        val targetWord = if (targetIsRight) activePair.right else activePair.left
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { playPromptWord(targetWord, 1.0f) }) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.pron_lab_play_word))
                            }
                            OutlinedButton(onClick = { playPromptWord(targetWord, 0.75f) }) {
                                Text(stringResource(R.string.pron_lab_slow_play))
                            }
                        }

                        Text(stringResource(R.string.pron_lab_which_word), style = MaterialTheme.typography.bodyMedium)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            listOf(
                                Triple(false, activePair.left, activePair.ipaLeft),
                                Triple(true, activePair.right, activePair.ipaRight),
                            ).forEach { (isRight, word, ipa) ->
                                OutlinedButton(
                                    onClick = {
                                        if (quizFeedback == null) {
                                            val ok = (isRight == targetIsRight)
                                            quizFeedback = ok
                                            drillTotal += 1
                                            if (ok) drillCorrect += 1
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(word, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text(ipa, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }

                        quizFeedback?.let { ok ->
                            val label = if (ok) {
                                stringResource(R.string.pron_lab_correct_word, targetWord)
                            } else {
                                stringResource(R.string.pron_lab_incorrect_word, targetWord)
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (ok) LocalExtendedColors.current.success else MaterialTheme.colorScheme.error,
                            )
                            Button(
                                onClick = {
                                    val nextIdx = (activePairIdx + 1) % activeModule.pairs.size
                                    activePairIdx = nextIdx
                                    targetIsRight = !targetIsRight
                                    quizFeedback = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.pron_lab_next_pair))
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "shadow_header") {
                    AppCard {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.pron_lab_shadowing_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(R.string.pron_lab_shadowing_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = shadowingLang == Language.ENGLISH,
                                    onClick = { shadowingLang = Language.ENGLISH; activeShadowIdx = 0 },
                                    label = { Text(stringResource(R.string.lang_english)) },
                                )
                                FilterChip(
                                    selected = shadowingLang == Language.RUSSIAN,
                                    onClick = { shadowingLang = Language.RUSSIAN; activeShadowIdx = 0 },
                                    label = { Text(stringResource(R.string.lang_russian)) },
                                )
                                Text(
                                    text = stringResource(R.string.pron_lab_smooth_count, smoothCount),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = LocalExtendedColors.current.success,
                                    modifier = Modifier.align(Alignment.CenterVertically).padding(start = 8.dp),
                                )
                            }
                        }
                    }
                }

                if (shadowClips.isEmpty()) {
                    item(key = "no_clips") {
                        Text(
                            text = stringResource(R.string.pron_lab_no_clips),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                } else {
                    val activeClip = shadowClips[activeShadowIdx % shadowClips.size]
                    item(key = "active_player") {
                        AppCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = stringResource(R.string.pron_lab_clip_position, activeShadowIdx + 1, shadowClips.size),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = activeClip.first.replaceFirstChar { it.uppercase() },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                BundledSentenceAudioPlayer(
                                    audioFileName = activeClip.second,
                                    autoPlay = false,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(
                                        onClick = {
                                            if (isRecording) {
                                                stopShadowRecording()
                                            } else {
                                                val granted = ContextCompat.checkSelfPermission(
                                                    context,
                                                    Manifest.permission.RECORD_AUDIO,
                                                ) == PackageManager.PERMISSION_GRANTED
                                                if (granted) startShadowRecording()
                                                else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            imageVector = if (isRecording) Icons.Filled.Stop else Icons.Filled.Mic,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (isRecording) "Stop (4s)" else "Record & Compare")
                                    }
                                    if (hasRecordedShadow && !isRecording) {
                                        OutlinedButton(
                                            onClick = { playRecordedShadow() },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Play Mine")
                                        }
                                    }
                                }
                                micStatus?.let { msg ->
                                    Text(
                                        text = msg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = {
                                            smoothCount += 1
                                            activeShadowIdx = (activeShadowIdx + 1) % shadowClips.size
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.pron_lab_smooth_next))
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            activeShadowIdx = (activeShadowIdx + 1) % shadowClips.size
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(stringResource(R.string.pron_lab_skip_clip))
                                    }
                                }
                            }
                        }
                    }

                    itemsIndexed(shadowClips.take(25), key = { idx, item -> "${item.second}_$idx" }) { idx, clip ->
                        Surface(
                            onClick = { activeShadowIdx = idx },
                            shape = RoundedCornerShape(10.dp),
                            color = if (idx == activeShadowIdx) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLowest
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.pron_lab_item_number, idx + 1, clip.first.replaceFirstChar { it.uppercase() }),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
