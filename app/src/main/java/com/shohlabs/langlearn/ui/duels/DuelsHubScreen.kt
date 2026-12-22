package com.shohlabs.langlearn.ui.duels

import android.os.SystemClock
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.BotDifficulty
import com.shohlabs.langlearn.domain.model.DuelWordEngine
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters

enum class DuelsSegment { CHAIN, LEAGUES, SPRINT }

internal const val PUBLIC_CHAMPIONS_HALL_URL = "https://jahon.web.app/champions"
internal enum class ExplicitMatchesStatus { NOT_CHECKED, CHECKING, UNCONFIRMED, AVAILABLE }

/** An explicit Hub action cannot survive an away-and-back gate transition. */
internal class ExplicitHubVisit {
    var token by mutableStateOf(Any())
        private set

    fun retire() {
        token = Any()
    }

    fun <T> beforeChange(previous: T, next: T): Boolean {
        if (previous == next) return false
        retire()
        return true
    }
}

internal fun allowsAdultHubOwner(owner: PracticeOwnership?, childUi: Boolean, registeredOnly: Boolean): Boolean =
    !childUi && owner != null && owner.kind == ProfileKind.ADULT && (!registeredOnly || owner.registered)

internal fun permitsExplicitHubAction(
    segment: DuelsSegment,
    inMatch: Boolean,
    queueing: Boolean,
    resumed: Boolean,
): Boolean = segment == DuelsSegment.CHAIN && !inMatch && !queueing && resumed

/** The legacy endpoint collapses a transport failure and a real empty list. */
internal fun explicitMatchesStatus(hasMatches: Boolean): ExplicitMatchesStatus =
    if (hasMatches) ExplicitMatchesStatus.AVAILABLE else ExplicitMatchesStatus.UNCONFIRMED

internal fun shouldReadLegacyLeague(
    segment: DuelsSegment,
    adult: Boolean,
    enabled: Boolean,
    inMatch: Boolean,
    updatingOptOut: Boolean,
): Boolean = segment == DuelsSegment.LEAGUES && adult && enabled && !inMatch && !updatingOptOut

internal data class LegacyLeagueCacheStamp(
    val owner: SavedRowsOrigin,
    val language: String,
    val optOut: Boolean,
    val loadedAtMs: Long,
    val utcWeekStart: LocalDate,
) {
    fun isFresh(owner: SavedRowsOrigin?, language: String, optOut: Boolean, nowMs: Long, week: LocalDate): Boolean =
        this.owner == owner && this.language == language && this.optOut == optOut &&
            utcWeekStart == week && nowMs >= loadedAtMs && nowMs - loadedAtMs < 600_000L
}

private fun currentLeagueWeek(): LocalDate =
    LocalDate.now(ZoneOffset.UTC).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

private data class LegacyLeagueSnapshot(
    val stamp: LegacyLeagueCacheStamp,
    val cohort: SupabaseSyncClient.DuelLeagueCohort,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DuelsHubScreen(
    privateIngress: com.shohlabs.langlearn.ui.PrivateCallIngress<com.shohlabs.langlearn.ui.PrivateCallMountedOwner>?,
    privateOwner: com.shohlabs.langlearn.ui.PrivateCallMountedOwner?,
    privateRoute: Any,
    privateCurrent: (com.shohlabs.langlearn.ui.PrivateCallMountedOwner) -> Boolean,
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
    weeklySprintAvailable: Boolean = false,
) {
    var segment by rememberSaveable { mutableStateOf(DuelsSegment.CHAIN) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val hubVisit = remember(lifecycle) { ExplicitHubVisit() }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) hubVisit.retire()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            hubVisit.retire()
        }
    }
    val renderedVisit = hubVisit.token

    // EN and RU only per product rule
    var selectedLang by rememberSaveable { mutableStateOf("en") }
    var botDifficulty by rememberSaveable { mutableStateOf(BotDifficulty.MEDIUM) }
    var selectedFormat by rememberSaveable { mutableStateOf("escalating") }
    var selectedTopic by rememberSaveable { mutableStateOf("") }

    var activeDuelConfig by remember { mutableStateOf<DuelLaunchConfig?>(null) }
    var activePrivateMatch by remember(renderedVisit) { mutableStateOf<PrivateMatchLaunch?>(null) }
    var isQueueing by remember { mutableStateOf(false) }
    var queueWaitSeconds by remember { mutableIntStateOf(0) }
    var joinCodeInput by remember { mutableStateOf("") }
    val observedHubOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val hubPresentation by settings.practicePresentation.collectAsStateWithLifecycle()
    val adultOwner = observedHubOwner?.takeIf {
        settings.practicePresentation.value === hubPresentation && hubPresentation.allows(it) &&
            allowsAdultHubOwner(it, isChildProfile, registeredOnly = false)
    }
    LaunchedEffect(settings, hubPresentation) {
        settings.refreshPracticePresentation()
    }
    val hallOwner = adultOwner?.takeIf { allowsAdultHubOwner(it, isChildProfile, registeredOnly = true) }
    var activeMatches by remember(adultOwner, renderedVisit) { mutableStateOf<List<SupabaseSyncClient.RemoteDuelMatch>>(emptyList()) }
    var matchesStatus by remember(adultOwner, renderedVisit) { mutableStateOf(ExplicitMatchesStatus.NOT_CHECKED) }
    val leagueOptOutValue by settings.duelLeagueOptOut.collectAsStateWithLifecycle(initialValue = null)
    val leagueOptOut = leagueOptOutValue ?: false
    val leagueOrigin by settings.savedRowsOrigin.collectAsStateWithLifecycle(initialValue = null)
    val leagueProfile by settings.activeProfile.collectAsStateWithLifecycle(initialValue = null)
    val leagueAdult = !isChildProfile && leagueProfile?.isChild == false &&
        leagueProfile?.id == leagueOrigin?.profileId && leagueOptOutValue != null
    val leaguesEnabled = SupabaseSyncClient.cachedConfig.duelLeaguesEnabled
    var leagueSnapshot by remember(leagueOrigin, selectedLang, leagueOptOut, leagueAdult, leaguesEnabled) {
        mutableStateOf<LegacyLeagueSnapshot?>(null)
    }
    var updatingLeagueOptOut by remember(leagueOrigin, selectedLang) { mutableStateOf(false) }
    val readLeague = shouldReadLegacyLeague(segment, leagueAdult, leaguesEnabled,
        activeDuelConfig != null, updatingLeagueOptOut)
    val leagueCohort = if (readLeague) {
        leagueSnapshot?.takeIf {
            it.stamp.isFresh(leagueOrigin, selectedLang, leagueOptOut,
                SystemClock.elapsedRealtime(), currentLeagueWeek())
        }?.cohort
    } else null

    var myInstallId by remember { mutableStateOf("") }
    var mySecret by remember { mutableStateOf("") }

    fun currentHubVisit(expectedVisit: Any): Boolean =
        hubVisit.token === expectedVisit && permitsExplicitHubAction(
            segment, activeDuelConfig != null || activePrivateMatch != null, isQueueing,
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
        )

    val privateMatchService = LocalPrivateMatchService.current
    // Private creator state is mounted above the lazy row, never a public queue or match config.
    val privateCallPanel = PrivateCallHubState(settings, hallOwner, hubPresentation, renderedVisit,
        duelEngine.lexiconVersion, ::currentHubVisit,
        onOpenPrivateMatch = { launch ->
            if (privateMatchService != null && launch.visit === renderedVisit && hallOwner != null) {
                activePrivateMatch = launch
            }
        })
    val invitation = rememberInvitation(
        privateIngress,
        privateOwner,
        privateRoute,
        userData,
        renderedVisit,
        duelEngine.lexiconVersion,
        onOpenPrivateMatch = { launch ->
            if (privateMatchService != null && launch.visit === renderedVisit && hallOwner != null) {
                activePrivateMatch = launch
            }
        },
    ) { owner ->
        privateCurrent(owner) && currentHubVisit(renderedVisit) && selectedLang == "en" &&
            owner.frame === settings.practicePresentation.value && owner.receipt.settingsOwner == hallOwner
    }

    fun selectSegment(next: DuelsSegment) {
        if (hubVisit.beforeChange(segment, next)) segment = next
    }

    fun setQueueing(next: Boolean) {
        if (hubVisit.beforeChange(isQueueing, next)) isQueueing = next
    }

    fun setActiveDuel(next: DuelLaunchConfig?) {
        if (hubVisit.beforeChange(activeDuelConfig, next)) activeDuelConfig = next
    }

    suspend fun refreshMatches(expected: PracticeOwnership?, expectedVisit: Any) {
        if (expected == null || matchesStatus == ExplicitMatchesStatus.CHECKING) return
        var allowed = false
        settings.withCurrentGeneralLearningOwnership(expected) { current ->
            if (settings.practicePresentation.value.allows(current) &&
                allowsAdultHubOwner(current, isChildProfile, registeredOnly = false) &&
                currentHubVisit(expectedVisit) && matchesStatus != ExplicitMatchesStatus.CHECKING
            ) {
                activeMatches = emptyList()
                matchesStatus = ExplicitMatchesStatus.CHECKING
                allowed = true
            }
        }
        if (!allowed) return
        try {
            val installId = settings.getOrCreateInstallId()
            val secret = settings.getOrCreateDuelSessionSecret()
            currentCoroutineContext().ensureActive()
            var requestAllowed = false
            settings.withCurrentGeneralLearningOwnership(expected) { current ->
                if (settings.practicePresentation.value.allows(current) &&
                    allowsAdultHubOwner(current, isChildProfile, registeredOnly = false) &&
                    currentHubVisit(expectedVisit)
                ) {
                    myInstallId = installId
                    mySecret = secret
                    requestAllowed = true
                }
            }
            if (!requestAllowed) return
            // Explicit user action only; the legacy transport currently cannot distinguish empty from failure.
            val returned = SupabaseSyncClient.duelGetActiveMatches(installId, secret)
            currentCoroutineContext().ensureActive()
            settings.withCurrentGeneralLearningOwnership(expected) { current ->
                if (settings.practicePresentation.value.allows(current) &&
                    allowsAdultHubOwner(current, isChildProfile, registeredOnly = false) &&
                    currentHubVisit(expectedVisit)
                ) {
                    activeMatches = returned
                    matchesStatus = explicitMatchesStatus(returned.isNotEmpty())
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Never show an empty-success claim if the legacy read cannot be confirmed.
            settings.withCurrentGeneralLearningOwnership(expected) { current ->
                if (settings.practicePresentation.value.allows(current) &&
                    allowsAdultHubOwner(current, isChildProfile, registeredOnly = false) &&
                    currentHubVisit(expectedVisit)
                ) {
                    activeMatches = emptyList()
                    matchesStatus = ExplicitMatchesStatus.UNCONFIRMED
                }
            }
        } finally {
            if (matchesStatus == ExplicitMatchesStatus.CHECKING) {
                matchesStatus = ExplicitMatchesStatus.NOT_CHECKED
            }
        }
    }

    fun openPublicHall(expected: PracticeOwnership, expectedVisit: Any) {
        scope.launch {
            settings.withCurrentGeneralLearningOwnership(expected) { current ->
                if (settings.practicePresentation.value.allows(current) &&
                    allowsAdultHubOwner(current, isChildProfile, registeredOnly = true) &&
                    currentHubVisit(expectedVisit) && matchesStatus != ExplicitMatchesStatus.CHECKING
                ) {
                    try {
                        uriHandler.openUri(PUBLIC_CHAMPIONS_HALL_URL)
                    } catch (_: Exception) {
                        Toast.makeText(context, R.string.duels_public_hall_unavailable, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    LaunchedEffect(readLeague, leagueOrigin, selectedLang, leagueOptOut) {
        if (!readLeague || leagueCohort != null) return@LaunchedEffect
        val origin = leagueOrigin ?: return@LaunchedEffect
        val language = selectedLang
        val optOut = leagueOptOut
        val week = currentLeagueWeek()
        var allowed = false
        settings.withCurrentSavedRows(origin) {
            allowed = !settings.activeProfile.first().isChild && settings.duelLeagueOptOut.first() == optOut
        }
        if (!allowed) return@LaunchedEffect
        val installId = settings.getOrCreateInstallId()
        currentCoroutineContext().ensureActive()
        // Do not cache failures, nor send hidden-tab or disabled-feature cohort reads.
        val cohort = SupabaseSyncClient.duelGetLeagueCohort(installId, language) ?: return@LaunchedEffect
        currentCoroutineContext().ensureActive()
        if (cohort.seasonId.isBlank() || cohort.leagueOptOut != optOut) return@LaunchedEffect
        settings.withCurrentSavedRows(origin) {
            if (!settings.activeProfile.first().isChild && settings.duelLeagueOptOut.first() == optOut &&
                currentLeagueWeek() == week) {
                leagueSnapshot = LegacyLeagueSnapshot(
                    LegacyLeagueCacheStamp(origin, language, optOut, SystemClock.elapsedRealtime(), week), cohort,
                )
            }
        }
    }

    LaunchedEffect(isChildProfile) {
        if (isChildProfile && segment == DuelsSegment.LEAGUES) selectSegment(DuelsSegment.CHAIN)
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
                setActiveDuel(DuelLaunchConfig(
                    isOnline = true,
                    language = res.match.language,
                    matchFormat = res.match.matchFormat,
                    timerPolicy = res.match.timerPolicy,
                    topicFilter = res.match.topicFilter,
                    initialMatch = res.match,
                ))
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
                setQueueing(false)
                setActiveDuel(DuelLaunchConfig(
                    isOnline = true,
                    language = matched.language,
                    matchFormat = matched.matchFormat,
                    timerPolicy = matched.timerPolicy,
                    topicFilter = matched.topicFilter,
                    initialMatch = matched,
                ))
                break
            }
        }
    }

    val openPrivate = activePrivateMatch
    if (openPrivate != null && privateMatchService != null && hallOwner != null && openPrivate.visit === renderedVisit) {
        val liveMatchService by androidx.compose.runtime.rememberUpdatedState(privateMatchService)
        val currentOwner = hallOwner
        val currentFrame = hubPresentation
        val currentPrivateOwner = privateOwner
        PrivateMatchScreen(
            launch = openPrivate,
            service = privateMatchService,
            duelEngine = duelEngine,
            admit = { action ->
                val visitOk = hubVisit.token === openPrivate.visit &&
                    activePrivateMatch === openPrivate &&
                    segment == DuelsSegment.CHAIN &&
                    activeDuelConfig == null &&
                    !isQueueing &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    liveMatchService === privateMatchService &&
                    settings.practicePresentation.value === currentFrame &&
                    currentFrame.allows(currentOwner)
                if (visitOk) {
                    if (openPrivate.slot == "acceptor") {
                        val receipt = currentPrivateOwner?.receipt
                        if (receipt != null) {
                            userData.withCurrentLearnOwnerReceipt(receipt) {
                                if (hubVisit.token === openPrivate.visit &&
                                    activePrivateMatch === openPrivate &&
                                    liveMatchService === privateMatchService &&
                                    settings.practicePresentation.value === currentFrame
                                ) action()
                            }
                        }
                    } else {
                        settings.withCurrentGeneralLearningOwnership(currentOwner) {
                            if (hubVisit.token === openPrivate.visit &&
                                activePrivateMatch === openPrivate &&
                                liveMatchService === privateMatchService &&
                                settings.practicePresentation.value === currentFrame
                            ) action()
                        }
                    }
                }
            },
            onBack = {
                activePrivateMatch = null
                hubVisit.retire()
            },
            modifier = modifier,
        )
        return
    }

    if (activeDuelConfig != null) {
        DuelMatchScreen(
            config = activeDuelConfig!!,
            engine = duelEngine,
            dictionary = dictionary,
            userData = userData,
            settings = settings,
            onOpenEntry = onOpenEntry,
            onBack = { setActiveDuel(null) },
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
                    onClick = { selectSegment(DuelsSegment.CHAIN) },
                    label = { Text(stringResource(R.string.duels_segment_chain)) },
                )
                if (!isChildProfile) {
                    FilterChip(
                        selected = segment == DuelsSegment.LEAGUES,
                        onClick = { selectSegment(DuelsSegment.LEAGUES) },
                        label = { Text(stringResource(R.string.duels_segment_leagues)) },
                    )
                }
                FilterChip(
                    selected = segment == DuelsSegment.SPRINT,
                    onClick = { selectSegment(DuelsSegment.SPRINT) },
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
                when (if (isChildProfile && segment == DuelsSegment.LEAGUES) DuelsSegment.CHAIN else segment) {
                    DuelsSegment.CHAIN -> {
                        // Language & Format setup (EN and RU only)
                        item(key = "lang_picker") {
                            AppCard {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("Duel Language (EN / RU)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    AdaptiveChipRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = selectedLang == "en",
                                            onClick = { if (selectedLang != "en") hubVisit.retire(); selectedLang = "en"; selectedTopic = "" },
                                            label = { Text("English (EN)") },
                                        )
                                        FilterChip(
                                            selected = selectedLang == "ru",
                                            onClick = { if (selectedLang != "ru") hubVisit.retire(); selectedLang = "ru"; selectedTopic = "" },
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
                                            setActiveDuel(DuelLaunchConfig(
                                                isOnline = false,
                                                language = selectedLang,
                                                matchFormat = selectedFormat,
                                                timerPolicy = if (selectedFormat == "classic") "per_turn_30s" else "per_turn_30s",
                                                topicFilter = selectedTopic,
                                                botDifficulty = botDifficulty,
                                            ))
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text("Start Practice Bot Duel")
                                    }
                                }
                            }
                        }

                        if (hallOwner != null) {
                            item(key = "private_link_challenge") {
                                if (invitation != null) InvitationSection(invitation)
                                else PrivateCallSection(privateCallPanel)
                            }
                            item(key = "public_champions_hall") {
                                AppCard {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(
                                            onClick = { openPublicHall(hallOwner, renderedVisit) },
                                            enabled = !isQueueing && matchesStatus != ExplicitMatchesStatus.CHECKING,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Icon(Icons.Filled.EmojiEvents, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(stringResource(R.string.duels_public_hall))
                                        }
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
                                                        setQueueing(false)
                                                        scope.launch {
                                                            SupabaseSyncClient.duelMatchmake(myInstallId, mySecret, "cancel", selectedLang)
                                                        }
                                                    },
                                                    modifier = Modifier.weight(1f),
                                                ) { Text("Cancel") }
                                                if (queueWaitSeconds >= 16) {
                                                    Button(
                                                        onClick = {
                                                            setQueueing(false)
                                                            scope.launch {
                                                                SupabaseSyncClient.duelMatchmake(myInstallId, mySecret, "cancel", selectedLang)
                                                            }
                                                            setActiveDuel(DuelLaunchConfig(
                                                                isOnline = false,
                                                                language = selectedLang,
                                                                matchFormat = selectedFormat,
                                                                timerPolicy = "per_turn_30s",
                                                                topicFilter = selectedTopic,
                                                                botDifficulty = botDifficulty,
                                                            ))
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
                                                                setActiveDuel(DuelLaunchConfig(
                                                                    isOnline = true,
                                                                    language = res.match.language,
                                                                    matchFormat = res.match.matchFormat,
                                                                    timerPolicy = res.match.timerPolicy,
                                                                    topicFilter = res.match.topicFilter,
                                                                    initialMatch = res.match,
                                                                ))
                                                            } else if (res.status == "queued") {
                                                                setQueueing(true)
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
                                                                setActiveDuel(DuelLaunchConfig(
                                                                    isOnline = true,
                                                                    language = res.match.language,
                                                                    matchFormat = res.match.matchFormat,
                                                                    timerPolicy = res.match.timerPolicy,
                                                                    topicFilter = res.match.topicFilter,
                                                                    initialMatch = res.match,
                                                                ))
                                                            } else if (res.status == "queued") {
                                                                Toast.makeText(context, "Async match queued — check back anytime!", Toast.LENGTH_SHORT).show()
                                                                refreshMatches(adultOwner, renderedVisit)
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
                                                        setActiveDuel(DuelLaunchConfig(
                                                            isOnline = true,
                                                            language = res.match.language,
                                                            matchFormat = res.match.matchFormat,
                                                            timerPolicy = res.match.timerPolicy,
                                                            topicFilter = res.match.topicFilter,
                                                            initialMatch = res.match,
                                                            friendInviteCode = res.code,
                                                        ))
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
                                                            setActiveDuel(DuelLaunchConfig(
                                                                isOnline = true,
                                                                language = res.match.language,
                                                                matchFormat = res.match.matchFormat,
                                                                timerPolicy = res.match.timerPolicy,
                                                                topicFilter = res.match.topicFilter,
                                                                initialMatch = res.match,
                                                            ))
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

                            // Active Live/Async Matches: no automatic entry or return read.
                            if (adultOwner != null) {
                                item(key = "check_online_matches") {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { scope.launch { refreshMatches(adultOwner, renderedVisit) } },
                                            enabled = !isQueueing && matchesStatus != ExplicitMatchesStatus.CHECKING,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(stringResource(R.string.duels_check_online_matches))
                                        }
                                        if (matchesStatus == ExplicitMatchesStatus.CHECKING) {
                                            androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                        } else if (matchesStatus == ExplicitMatchesStatus.UNCONFIRMED) {
                                            Text(stringResource(R.string.duels_online_matches_unconfirmed),
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                            if (adultOwner != null && matchesStatus == ExplicitMatchesStatus.AVAILABLE && activeMatches.isNotEmpty()) {
                                item(key = "active_matches_hdr") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("Active & Recent Matches", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    }
                                }
                                items(activeMatches, key = { it.id }) { m ->
                                    val yourTurn = m.status == "active" && m.currentTurnPlayer == myInstallId
                                    AppCard(
                                        modifier = Modifier.clickable(enabled = !isQueueing) {
                                            scope.launch {
                                                settings.withCurrentGeneralLearningOwnership(adultOwner) { current ->
                                                    if (settings.practicePresentation.value.allows(current) &&
                                                        allowsAdultHubOwner(current, isChildProfile, registeredOnly = false) &&
                                                        currentHubVisit(renderedVisit) && activeMatches.contains(m)
                                                    ) {
                                                        setActiveDuel(DuelLaunchConfig(
                                                            isOnline = true,
                                                            language = m.language,
                                                            matchFormat = m.matchFormat,
                                                            timerPolicy = m.timerPolicy,
                                                            topicFilter = m.topicFilter,
                                                            initialMatch = m,
                                                        ))
                                                    }
                                                }
                                            }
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
                                            enabled = leagueAdult && leaguesEnabled && !updatingLeagueOptOut,
                                            onCheckedChange = { optOut ->
                                                val origin = leagueOrigin
                                                if (origin != null && leagueAdult && leaguesEnabled && !updatingLeagueOptOut) {
                                                    val language = selectedLang
                                                    leagueSnapshot = null
                                                    updatingLeagueOptOut = true
                                                    scope.launch {
                                                        try {
                                                            // Preserve the existing explicit preference action; only invalidate the read cache.
                                                            settings.setDuelLeagueOptOut(optOut)
                                                            val inst = settings.getOrCreateInstallId()
                                                            val sec = settings.getOrCreateDuelSessionSecret()
                                                            SupabaseSyncClient.duelSetLeagueOptOut(inst, sec, language, optOut)
                                                        } finally {
                                                            updatingLeagueOptOut = false
                                                        }
                                                    }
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
                                    Button(onClick = onStartWeeklySprint, enabled = weeklySprintAvailable) {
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
