package com.shohlabs.langlearn.ui.duels

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SmartToy
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.BotDifficulty
import com.shohlabs.langlearn.domain.model.DuelWordEngine
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class DuelsSegment { CHAIN, LEAGUES, SPRINT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuelsHubScreen(
    duelEngine: DuelWordEngine,
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    isChildProfile: Boolean,
    initialInviteCode: String = "",
    onConsumeInviteCode: () -> Unit = {},
    onStartWeeklySprint: () -> Unit,
    onOpenEntry: (Long) -> Unit,
    headerActions: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var segment by rememberSaveable { mutableStateOf(DuelsSegment.CHAIN) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // EN and RU only per product rule
    var selectedLang by rememberSaveable { mutableStateOf("en") }
    var botDifficulty by rememberSaveable { mutableStateOf(BotDifficulty.MEDIUM) }
    var selectedFormat by rememberSaveable { mutableStateOf("escalating") }
    var selectedTopic by rememberSaveable { mutableStateOf("") }

    var activeDuelConfig by remember { mutableStateOf<DuelLaunchConfig?>(null) }
    var isQueueing by remember { mutableStateOf(false) }
    var queueWaitSeconds by remember { mutableIntStateOf(0) }
    var joinCodeInput by remember { mutableStateOf("") }
    var activeMatches by remember { mutableStateOf<List<SupabaseSyncClient.RemoteDuelMatch>>(emptyList()) }
    var leagueCohort by remember { mutableStateOf<SupabaseSyncClient.DuelLeagueCohort?>(null) }
    val leagueOptOut by settings.duelLeagueOptOut.collectAsStateWithLifecycle(initialValue = false)

    var myInstallId by remember { mutableStateOf("") }
    var mySecret by remember { mutableStateOf("") }

    suspend fun refreshMatchesAndLeague() {
        if (isChildProfile) return
        if (myInstallId.isBlank()) myInstallId = settings.getOrCreateInstallId()
        if (mySecret.isBlank()) mySecret = settings.getOrCreateDuelSessionSecret()
        activeMatches = SupabaseSyncClient.duelGetActiveMatches(myInstallId, mySecret)
        leagueCohort = SupabaseSyncClient.duelGetLeagueCohort(myInstallId, selectedLang)
    }

    LaunchedEffect(isChildProfile, selectedLang, activeDuelConfig == null) {
        if (!isChildProfile && activeDuelConfig == null) {
            refreshMatchesAndLeague()
        }
    }

    // Handle zabonomuz://duel/<CODE> deep link
    LaunchedEffect(initialInviteCode, isChildProfile) {
        if (initialInviteCode.isNotBlank() && !isChildProfile) {
            joinCodeInput = initialInviteCode.uppercase()
            onConsumeInviteCode()
            val inst = settings.getOrCreateInstallId()
            val sec = settings.getOrCreateDuelSessionSecret()
            val res = SupabaseSyncClient.duelMatchmake(inst, sec, "join_friend_invite", code = initialInviteCode)
            if (res.match != null) {
                activeDuelConfig = DuelLaunchConfig(
                    isOnline = true,
                    language = res.match.language,
                    matchFormat = res.match.matchFormat,
                    timerPolicy = res.match.timerPolicy,
                    topicFilter = res.match.topicFilter,
                    initialMatch = res.match,
                )
            } else {
                Toast.makeText(context, res.error ?: "Invite expired or unavailable", Toast.LENGTH_SHORT).show()
            }
        }
    }

        // Live 1v1 queue poll loop
    LaunchedEffect(isQueueing) {
        if (!isQueueing) return@LaunchedEffect
        queueWaitSeconds = 0
        val inst = settings.getOrCreateInstallId()
        val sec = settings.getOrCreateDuelSessionSecret()
        while (isQueueing) {
            delay(2000L)
            queueWaitSeconds += 2
            val active = SupabaseSyncClient.duelGetActiveMatches(inst, sec)
            val matched = active.firstOrNull {
                it.status == "active" && it.mode == "ranked_classic" && it.language == selectedLang
            }
            if (matched != null) {
                isQueueing = false
                activeDuelConfig = DuelLaunchConfig(
                    isOnline = true,
                    language = matched.language,
                    matchFormat = matched.matchFormat,
                    timerPolicy = matched.timerPolicy,
                    topicFilter = matched.topicFilter,
                    initialMatch = matched,
                )
                break
            }
        }
    }

    if (activeDuelConfig != null) {
        DuelMatchScreen(
            config = activeDuelConfig!!,
            engine = duelEngine,
            dictionary = dictionary,
            userData = userData,
            settings = settings,
            onOpenEntry = onOpenEntry,
            onBack = { activeDuelConfig = null },
            modifier = modifier,
        )
        return
    }

    val topicChoices = remember(selectedLang) {
        if (selectedLang == "ru") {
            listOf("" to "All Words", "torfl" to "TORFL", "food" to "Food", "travel" to "Travel")
        } else {
            listOf("" to "All Words", "ielts" to "IELTS", "toefl" to "TOEFL", "food" to "Food", "travel" to "Travel")
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(R.string.tab_duels), fontWeight = FontWeight.Bold) },
                actions = { headerActions() },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            AdaptiveChipRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = segment == DuelsSegment.CHAIN,
                    onClick = { segment = DuelsSegment.CHAIN },
                    label = { Text(stringResource(R.string.duels_segment_chain)) },
                )
                if (!isChildProfile) {
                    FilterChip(
                        selected = segment == DuelsSegment.LEAGUES,
                        onClick = { segment = DuelsSegment.LEAGUES },
                        label = { Text(stringResource(R.string.duels_segment_leagues)) },
                    )
                }
                FilterChip(
                    selected = segment == DuelsSegment.SPRINT,
                    onClick = { segment = DuelsSegment.SPRINT },
                    label = { Text(stringResource(R.string.duels_segment_sprint)) },
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 16.dp,
                    bottom = padding.calculateBottomPadding() + 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (segment) {
                    DuelsSegment.CHAIN -> {
                        // Language & Format setup (EN and RU only)
                        item(key = "lang_picker") {
                            AppCard {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("Duel Language (EN / RU)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    AdaptiveChipRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = selectedLang == "en",
                                            onClick = { selectedLang = "en"; selectedTopic = "" },
                                            label = { Text("English (EN)") },
                                        )
                                        FilterChip(
                                            selected = selectedLang == "ru",
                                            onClick = { selectedLang = "ru"; selectedTopic = "" },
                                            label = { Text("Русский (RU)") },
                                        )
                                    }
                                    Text("Format", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        FilterChip(
                                            selected = selectedFormat == "escalating",
                                            onClick = { selectedFormat = "escalating" },
                                            label = { Text("Escalating (30s→15s)") },
                                        )
                                        FilterChip(
                                            selected = selectedFormat == "three_lives",
                                            onClick = { selectedFormat = "three_lives" },
                                            label = { Text("3 Lives") },
                                        )
                                        FilterChip(
                                            selected = selectedFormat == "classic",
                                            onClick = { selectedFormat = "classic" },
                                            label = { Text("Classic 30s") },
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        topicChoices.forEach { (key, label) ->
                                            FilterChip(
                                                selected = selectedTopic == key,
                                                onClick = { selectedTopic = key },
                                                label = { Text(label) },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Offline Practice Bot (100% offline, available for all including Child Mode)
                        item(key = "practice_bot") {
                            AppCard {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Filled.SmartToy, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Text("Offline Practice Bot", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    }
                                    Text(
                                        "Zero server load — runs locally against ${if (selectedLang == "ru") "19,500+ Russian" else "13,000+ English"} words with inline dictionary glosses & Used Words board.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    AdaptiveChipRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        BotDifficulty.entries.forEach { diff ->
                                            FilterChip(
                                                selected = botDifficulty == diff,
                                                onClick = { botDifficulty = diff },
                                                label = { Text(diff.label) },
                                            )
                                        }
                                    }
                                    Button(
                                        onClick = {
                                            activeDuelConfig = DuelLaunchConfig(
                                                isOnline = false,
                                                language = selectedLang,
                                                matchFormat = selectedFormat,
                                                timerPolicy = if (selectedFormat == "classic") "per_turn_30s" else "per_turn_30s",
                                                topicFilter = selectedTopic,
                                                botDifficulty = botDifficulty,
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text("Start Practice Bot Duel")
                                    }
                                }
                            }
                        }

                        if (!isChildProfile) {
                            // Live 1v1 Ranked + Async 1v1
                            item(key = "online_1v1") {
                                AppCard {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Filled.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            Text("1v1 Ranked & Async Duels", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        }
                                        Text(
                                            "Both apps verify every word locally. Only valid words touch Supabase.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        if (isQueueing) {
                                            Text(
                                                "Searching opponent (${queueWaitSeconds}s)…",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                OutlinedButton(
                                                    onClick = {
                                                        isQueueing = false
                                                        scope.launch {
                                                            SupabaseSyncClient.duelMatchmake(myInstallId, mySecret, "cancel", selectedLang)
                                                        }
                                                    },
                                                    modifier = Modifier.weight(1f),
                                                ) { Text("Cancel") }
                                                if (queueWaitSeconds >= 16) {
                                                    Button(
                                                        onClick = {
                                                            isQueueing = false
                                                            scope.launch {
                                                                SupabaseSyncClient.duelMatchmake(myInstallId, mySecret, "cancel", selectedLang)
                                                            }
                                                            activeDuelConfig = DuelLaunchConfig(
                                                                isOnline = false,
                                                                language = selectedLang,
                                                                matchFormat = selectedFormat,
                                                                timerPolicy = "per_turn_30s",
                                                                topicFilter = selectedTopic,
                                                                botDifficulty = botDifficulty,
                                                            )
                                                        },
                                                        modifier = Modifier.weight(1f),
                                                    ) { Text("Play Bot Instead") }
                                                }
                                            }
                                        } else {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                                Button(
                                                    onClick = {
                                                        scope.launch {
                                                            val inst = settings.getOrCreateInstallId()
                                                            val sec = settings.getOrCreateDuelSessionSecret()
                                                            myInstallId = inst
                                                            mySecret = sec
                                                            val res = SupabaseSyncClient.duelMatchmake(
                                                                installId = inst,
                                                                secretToken = sec,
                                                                action = "enqueue",
                                                                language = selectedLang,
                                                                timerPolicy = "per_turn_30s",
                                                                matchFormat = selectedFormat,
                                                                topicFilter = selectedTopic,
                                                            )
                                                            if (res.match != null) {
                                                                activeDuelConfig = DuelLaunchConfig(
                                                                    isOnline = true,
                                                                    language = res.match.language,
                                                                    matchFormat = res.match.matchFormat,
                                                                    timerPolicy = res.match.timerPolicy,
                                                                    topicFilter = res.match.topicFilter,
                                                                    initialMatch = res.match,
                                                                )
                                                            } else if (res.status == "queued") {
                                                                isQueueing = true
                                                            } else {
                                                                Toast.makeText(context, res.error ?: "Offline", Toast.LENGTH_SHORT).show()
                                                            }
                                                        }
                                                    },
                                                    modifier = Modifier.weight(1f),
                                                ) { Text("Live 1v1") }

                                                OutlinedButton(
                                                    onClick = {
                                                        scope.launch {
                                                            val inst = settings.getOrCreateInstallId()
                                                            val sec = settings.getOrCreateDuelSessionSecret()
                                                            myInstallId = inst
                                                            mySecret = sec
                                                            val res = SupabaseSyncClient.duelMatchmake(
                                                                installId = inst,
                                                                secretToken = sec,
                                                                action = "enqueue",
                                                                language = selectedLang,
                                                                timerPolicy = "async_24h",
                                                                matchFormat = "async_24h",
                                                                topicFilter = selectedTopic,
                                                            )
                                                            if (res.match != null) {
                                                                activeDuelConfig = DuelLaunchConfig(
                                                                    isOnline = true,
                                                                    language = res.match.language,
                                                                    matchFormat = res.match.matchFormat,
                                                                    timerPolicy = res.match.timerPolicy,
                                                                    topicFilter = res.match.topicFilter,
                                                                    initialMatch = res.match,
                                                                )
                                                            } else if (res.status == "queued") {
                                                                Toast.makeText(context, "Async match queued — check back anytime!", Toast.LENGTH_SHORT).show()
                                                                refreshMatchesAndLeague()
                                                            } else {
                                                                Toast.makeText(context, res.error ?: "Offline", Toast.LENGTH_SHORT).show()
                                                            }
                                                        }
                                                    },
                                                    modifier = Modifier.weight(1f),
                                                ) {
                                                    Icon(Icons.Filled.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Async 24h")
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Friend Challenge Card
                            item(key = "friend_challenge") {
                                AppCard {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Filled.GroupAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            Text("Friend Challenge", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        }
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    val inst = settings.getOrCreateInstallId()
                                                    val sec = settings.getOrCreateDuelSessionSecret()
                                                    val res = SupabaseSyncClient.duelMatchmake(
                                                        installId = inst,
                                                        secretToken = sec,
                                                        action = "create_friend_invite",
                                                        language = selectedLang,
                                                        timerPolicy = "per_turn_45s",
                                                        matchFormat = selectedFormat,
                                                        topicFilter = selectedTopic,
                                                    )
                                                    if (res.match != null) {
                                                        activeDuelConfig = DuelLaunchConfig(
                                                            isOnline = true,
                                                            language = res.match.language,
                                                            matchFormat = res.match.matchFormat,
                                                            timerPolicy = res.match.timerPolicy,
                                                            topicFilter = res.match.topicFilter,
                                                            initialMatch = res.match,
                                                            friendInviteCode = res.code,
                                                        )
                                                    } else {
                                                        Toast.makeText(context, res.error ?: "Offline", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text("Create Invite Code") }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(
                                                value = joinCodeInput,
                                                onValueChange = { joinCodeInput = it.uppercase().take(8) },
                                                singleLine = true,
                                                placeholder = {
                                                    Text(
                                                        text = "Enter 6-char code",
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                            OutlinedButton(
                                                enabled = joinCodeInput.trim().length >= 4,
                                                onClick = {
                                                    val code = joinCodeInput.trim().uppercase()
                                                    scope.launch {
                                                        val inst = settings.getOrCreateInstallId()
                                                        val sec = settings.getOrCreateDuelSessionSecret()
                                                        val res = SupabaseSyncClient.duelMatchmake(
                                                            installId = inst,
                                                            secretToken = sec,
                                                            action = "join_friend_invite",
                                                            code = code,
                                                        )
                                                        if (res.match != null) {
                                                            joinCodeInput = ""
                                                            activeDuelConfig = DuelLaunchConfig(
                                                                isOnline = true,
                                                                language = res.match.language,
                                                                matchFormat = res.match.matchFormat,
                                                                timerPolicy = res.match.timerPolicy,
                                                                topicFilter = res.match.topicFilter,
                                                                initialMatch = res.match,
                                                            )
                                                        } else {
                                                            Toast.makeText(context, res.error ?: "Code not found", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                },
                                            ) { Text("Join") }
                                        }
                                    }
                                }
                            }

                            // Active Live/Async Matches
                            if (activeMatches.isNotEmpty()) {
                                item(key = "active_matches_hdr") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("Active & Recent Matches", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        TextButton(onClick = { scope.launch { refreshMatchesAndLeague() } }) { Text("Refresh") }
                                    }
                                }
                                items(activeMatches, key = { it.id }) { m ->
                                    val yourTurn = m.status == "active" && m.currentTurnPlayer == myInstallId
                                    AppCard(
                                        modifier = Modifier.clickable {
                                            activeDuelConfig = DuelLaunchConfig(
                                                isOnline = true,
                                                language = m.language,
                                                matchFormat = m.matchFormat,
                                                timerPolicy = m.timerPolicy,
                                                topicFilter = m.topicFilter,
                                                initialMatch = m,
                                            )
                                        },
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column {
                                                Text(
                                                    text = "${m.language.uppercase()} · ${m.mode.replace('_', ' ')} (Turn ${m.turnSeq})",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                                Text(
                                                    text = when {
                                                        m.status == "waiting" -> "Waiting for opponent"
                                                        yourTurn -> "Your turn — Letter '${m.requiredLetter.uppercase()}'"
                                                        m.status == "active" -> "Opponent's turn"
                                                        else -> "Finished (${m.endReason ?: m.status})"
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (yourTurn) LocalExtendedColors.current.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Text("Open →", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        } else {
                            item(key = "child_notice") {
                                AppCard {
                                    Text(
                                        text = "Child Mode keeps public 1v1 matchmaking and leagues turned off. Enjoy unlimited offline Practice Bot duels above!",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            }
                        }
                    }

                    DuelsSegment.LEAGUES -> {
                        item(key = "leagues_card") {
                            val leaguesEnabled = SupabaseSyncClient.cachedConfig.duelLeaguesEnabled
                            AppCard {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            Icons.Filled.EmojiEvents,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(28.dp),
                                        )
                                        Column {
                                            Text(
                                                "Per-Language Leagues (${selectedLang.uppercase()} · Bronze–Diamond)",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            val c = leagueCohort
                                            if (c != null) {
                                                Text(
                                                    "${c.myDivision.replaceFirstChar { it.uppercase() }} · ${c.myRating.toInt()} Glicko-2 · ${c.myWins}/${c.myMatches} W",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        if (leaguesEnabled) "Weekly 30-player cohort standings. Zero pay-to-win."
                                        else "Leagues roll out via remote_config once enough active players join. Play ranked or practice duels to seed your rating!",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("Opt out of public leaderboards", style = MaterialTheme.typography.bodyMedium)
                                        Switch(
                                            checked = leagueOptOut,
                                            onCheckedChange = { optOut ->
                                                scope.launch {
                                                    settings.setDuelLeagueOptOut(optOut)
                                                    val inst = settings.getOrCreateInstallId()
                                                    val sec = settings.getOrCreateDuelSessionSecret()
                                                    SupabaseSyncClient.duelSetLeagueOptOut(inst, sec, selectedLang, optOut)
                                                    refreshMatchesAndLeague()
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        val cohortList = leagueCohort?.cohort.orEmpty()
                        if (cohortList.isNotEmpty()) {
                            items(cohortList.withIndex().toList(), key = { it.value.aliasTag }) { (idx, entry) ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (entry.isMe) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "#${idx + 1} · ${if (entry.isMe) "You" else "Learner-${entry.aliasTag}"}",
                                            fontWeight = if (entry.isMe) FontWeight.Bold else FontWeight.Medium,
                                        )
                                        Text(
                                            text = "${entry.rating.toInt()} (${entry.wins}W/${entry.matchesPlayed}M)",
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    DuelsSegment.SPRINT -> {
                        item(key = "sprint_card") {
                            AppCard {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            Icons.Filled.Bolt,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(28.dp),
                                        )
                                        Text(
                                            "Weekly Vocabulary Sprint",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        "Test your fast lexical recall in a focused 10-card round.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Button(onClick = onStartWeeklySprint) {
                                        Text(stringResource(R.string.study_action))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
