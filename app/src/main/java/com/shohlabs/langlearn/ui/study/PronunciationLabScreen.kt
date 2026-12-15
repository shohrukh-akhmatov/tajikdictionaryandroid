package com.shohlabs.langlearn.ui.study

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
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    val tip: String,
    val pairs: List<PhoneticPair>,
)

private val PRONUNCIATION_MODULES = listOf(
    PronunciationModule(
        id = "th_s_z",
        title = "Interdental /θ/ & /ð/",
        contrastLabel = "think vs. sink · they vs. day",
        tip = "Place the tip of your tongue gently between your teeth — do not press against the ridge like /s/ or /z/.",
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
        tip = "For /w/, round both lips into a tiny 'u' circle without touching your lower lip to your teeth. Use upper teeth on lower lip only for /v/.",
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
        tip = "Relax your cheeks and keep /ɪ/ short and crisp (ship); smile gently and stretch /iː/ (sheep).",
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
        tip = "Drop your jaw lower for /æ/ (bad, man) than Tajik/Russian 'э' (bed, men).",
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
        tip = "Keep /ʊ/ lax and brief (book, full), unlike rounded long /uː/ (fool, pool).",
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
        tip = "Let air flow through your nose at the back of your tongue without releasing a hard 'k/g' click at the end of '-ing'.",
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
        tip = "Add a clear puff of air to stressed initial /p, t, k/, and keep final /b, d, g/ voiced without turning into /p, t, k/.",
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
        tip = "Two-syllable noun/verb pairs shift stress: nouns stress syllable 1 (REcord, PREsent); verbs stress syllable 2 (reCORD, preSENT).",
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

    val activeModule = PRONUNCIATION_MODULES[selectedModuleIdx]
    val activePair = activeModule.pairs[activePairIdx % activeModule.pairs.size]

    val shadowClips = remember(audioCatalog, shadowingLang) {
        audioCatalog.sentenceEntriesFor(shadowingLang, naturalOnly = true)
    }

    fun playPromptWord(word: String, rate: Float = 1.0f) {
        if (speaker.canSpeak(Language.ENGLISH, word)) {
            speaker.speak(word, Language.ENGLISH, rate, "pron_lab_${word}_$rate")
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    title = { Text("Pronunciation & Shadowing", fontWeight = FontWeight.Bold) },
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
                        text = { Text("8 L1 Modules") },
                        icon = { Icon(Icons.Filled.Hearing, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                    Tab(
                        selected = activeTab == PronLabTab.SHADOWING,
                        onClick = { activeTab = PronLabTab.SHADOWING },
                        text = { Text("4-Sec Shadowing") },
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
                        Text(activeModule.tip, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                            Text("Hear & Distinguish (Silent-Safe)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("Score: $drillCorrect/$drillTotal", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }

                        val targetWord = if (targetIsRight) activePair.right else activePair.left
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { playPromptWord(targetWord, 1.0f) }) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Play Word (1.0x)")
                            }
                            OutlinedButton(onClick = { playPromptWord(targetWord, 0.75f) }) {
                                Text("Slow 0.75x")
                            }
                        }

                        Text("Which word did you hear?", style = MaterialTheme.typography.bodyMedium)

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
                                "Correct! The spoken word was \"$targetWord\"."
                            } else {
                                "That clip was \"$targetWord\". Replay slowly above, then continue."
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
                                Text("Next Minimal Pair")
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
                                text = "4-Second Offline Clip Shadowing",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Listen to a natural bundled clip, shadow right along with the speaker's rhythm, and mark Smooth once you match pace. 100% offline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = shadowingLang == Language.ENGLISH,
                                    onClick = { shadowingLang = Language.ENGLISH; activeShadowIdx = 0 },
                                    label = { Text("English") },
                                )
                                FilterChip(
                                    selected = shadowingLang == Language.RUSSIAN,
                                    onClick = { shadowingLang = Language.RUSSIAN; activeShadowIdx = 0 },
                                    label = { Text("Russian") },
                                )
                                Text(
                                    text = "Smooth: $smoothCount",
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
                            text = "No bundled sentence clips found for this language.",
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
                                    text = "Clip ${activeShadowIdx + 1} / ${shadowClips.size}",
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
                                        Text("Smooth -> Next")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            activeShadowIdx = (activeShadowIdx + 1) % shadowClips.size
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text("Skip Clip")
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
                                text = "${idx + 1}. ${clip.first.replaceFirstChar { it.uppercase() }}",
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
