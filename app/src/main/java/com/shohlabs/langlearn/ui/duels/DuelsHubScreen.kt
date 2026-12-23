package com.shohlabs.langlearn.ui.duels

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.shohlabs.langlearn.domain.model.duelTurnSeconds
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.Button
import com.shohlabs.langlearn.ui.responsive.FilterChip
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields

enum class DuelsSegment { CHAIN, CHAMPIONSHIP, LEAGUES }

internal const val PUBLIC_CHAMPIONS_HALL_URL = "https://jahon.web.app/champions"
private const val PUBLIC_CHAMPIONS_JSON_URL = "https://jahon.web.app/champions.json"
internal enum class ExplicitMatchesStatus { NOT_CHECKED, CHECKING, UNCONFIRMED, AVAILABLE }

private data class ChampionWeek(val week: String, val winners: List<String>)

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

private fun currentIsoWeekKey(): String {
    val today = LocalDate.now(ZoneOffset.UTC)
    val wf = WeekFields.ISO
    val week = today.get(wf.weekOfWeekBasedYear())
    val year = today.get(wf.weekBasedYear())
    return "%04d-W%02d".format(year, week)
}

private data class LegacyLeagueSnapshot(
    val stamp: LegacyLeagueCacheStamp,
    val cohort: SupabaseSyncClient.DuelLeagueCohort,
)

private suspend fun fetchPublicChampions(): List<ChampionWeek> = withContext(Dispatchers.IO) {
    runCatching {
        val conn = (URL(PUBLIC_CHAMPIONS_JSON_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching emptyList()
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(text)
            val arr = root.optJSONArray("weeks") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length().coerceAtMost(104)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val week = obj.optString("week").takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) } ?: continue
                    val wArr = obj.optJSONArray("winners") ?: continue
                    val winners = buildList {
                        for (j in 0 until wArr.length().coerceAtMost(3)) {
                            wArr.optString(j).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                    if (winners.isNotEmpty()) add(ChampionWeek(week, winners))
                }
            }.sortedByDescending { it.week }
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(emptyList())
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    onStartWeeklySprint: () -> Unit = {},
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

    val selectedLang = "en"
    val selectedFormat = "classic"
    var botDifficulty by rememberSaveable { mutableStateOf(BotDifficulty.MEDIUM) }
    var selectedTimerPolicy by rememberSaveable { mutableStateOf("per_turn_45s") }
    val selectedTurnSec = duelTurnSeconds(selectedTimerPolicy)

    var activeDuelConfig by remember { mutableStateOf<DuelLaunchConfig?>(null) }
    var activePrivateMatch by remember(renderedVisit) { mutableStateOf<PrivateMatchLaunch?>(null) }
    var isQueueing by remember { mutableStateOf(false) }
    var queueTimerPolicy by remember { mutableStateOf("per_turn_45s") }
    var queueWaitSeconds by remember { mutableIntStateOf(0) }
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

    val enrolledWeek by settings.championshipEnrolledWeek.collectAsStateWithLifecycle(initialValue = "")
    val currentWeekKey = remember { currentIsoWeekKey() }
    val isEnrolledThisWeek = enrolledWeek == currentWeekKey
    var championWeeks by remember { mutableStateOf<List<ChampionWeek>>(emptyList()) }
    var isLoadingChampions by remember { mutableStateOf(false) }
    var didLoadChampions by remember { mutableStateOf(false) }

    var myInstallId by remember { mutableStateOf("") }
    var mySecret by remember { mutableStateOf("") }

    fun currentHubVisit(expectedVisit: Any): Boolean =
        hubVisit.token === expectedVisit && permitsExplicitHubAction(
            segment, activeDuelConfig != null || activePrivateMatch != null, isQueueing,
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
        )

    val privateCallService = LocalPrivateCallService.current
    val privateMatchService = LocalPrivateMatchService.current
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
        privateCurrent(owner) && currentHubVisit(renderedVisit) &&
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

    fun startLiveSearch(policy: String) {
        queueTimerPolicy = policy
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
                timerPolicy = policy,
                matchFormat = selectedFormat,
                topicFilter = "",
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
                val msg = if (res.error == null || res.error == "OFFLINE") {
                    context.getString(R.string.duels_online_unavailable_try_bot)
                } else {
                    res.error
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    suspend fun loadChampions() {
        if (isLoadingChampions) return
        isLoadingChampions = true
        try {
            championWeeks = fetchPublicChampions()
        } finally {
            isLoadingChampions = false
            didLoadChampions = true
        }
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
                    segment == DuelsSegment.CHAMPIONSHIP && activeDuelConfig == null && !isQueueing &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    hubVisit.token === expectedVisit && matchesStatus != ExplicitMatchesStatus.CHECKING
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

    LaunchedEffect(segment) {
        if (segment == DuelsSegment.CHAMPIONSHIP && !didLoadChampions) {
            loadChampions()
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
        if (isChildProfile && segment != DuelsSegment.CHAIN) selectSegment(DuelsSegment.CHAIN)
    }

    // Handle zabonomuz://duel/<CODE> deep link (no manual invite code entry needed)
    LaunchedEffect(initialInviteCode, isChildProfile) {
        if (initialInviteCode.isNotBlank() && !isChildProfile) {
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

    // Live 1v1 queue poll loop (capped at 60s matching server QUEUE_STALE_MS so idle screens never poll forever)
    LaunchedEffect(isQueueing, queueTimerPolicy) {
        if (!isQueueing) return@LaunchedEffect
        queueWaitSeconds = 0
        val inst = settings.getOrCreateInstallId()
        val sec = settings.getOrCreateDuelSessionSecret()
        while (isQueueing && queueWaitSeconds < 60) {
            delay(2000L)
            queueWaitSeconds += 2
            val active = SupabaseSyncClient.duelGetActiveMatches(inst, sec)
            val matched = active.firstOrNull {
                it.status == "active" && it.mode == "ranked_classic" &&
                    it.language == selectedLang && it.timerPolicy == queueTimerPolicy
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
                return@LaunchedEffect
            }
        }
        if (isQueueing) {
            setQueueing(false)
            SupabaseSyncClient.duelMatchmake(inst, sec, "cancel", selectedLang)
            Toast.makeText(context, R.string.duels_online_unavailable_try_bot, Toast.LENGTH_SHORT).show()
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

    val turnLengthChoices = remember {
        listOf(
            "per_turn_60s" to R.string.duels_length_usual_60s,
            "per_turn_45s" to R.string.duels_length_standard_45s,
            "per_turn_30s" to R.string.duels_length_blitz_30s,
        )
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
            if (!isChildProfile) {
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
                    FilterChip(
                        selected = segment == DuelsSegment.CHAMPIONSHIP,
                        onClick = { selectSegment(DuelsSegment.CHAMPIONSHIP) },
                        label = { Text(stringResource(R.string.duels_segment_championship)) },
                    )
                    FilterChip(
                        selected = segment == DuelsSegment.LEAGUES,
                        onClick = { selectSegment(DuelsSegment.LEAGUES) },
                        label = { Text(stringResource(R.string.duels_segment_leagues)) },
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = padding.calculateBottomPadding() + 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (if (isChildProfile) DuelsSegment.CHAIN else segment) {
                    DuelsSegment.CHAIN -> {
                        // Turn Length Card (default 45s; caller sets length)
                        item(key = "duel_length_card") {
                            AppCard {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Filled.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Text(stringResource(R.string.duels_length_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    }
                                    AdaptiveChipRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        turnLengthChoices.forEach { (policy, labelRes) ->
                                            FilterChip(
                                                selected = selectedTimerPolicy == policy,
                                                onClick = { selectedTimerPolicy = policy },
                                                label = { Text(stringResource(labelRes)) },
                                            )
                                        }
                                    }
                                    Text(
                                        text = stringResource(R.string.duels_length_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        // FIRST: Call for Challenge (live 1v1 matchmaking; no async)
                        if (!isChildProfile) {
                            item(key = "call_for_challenge") {
                                AppCard {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            Text(stringResource(R.string.duels_call_for_challenge), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        }
                                        Text(
                                            text = stringResource(R.string.duels_call_for_challenge_desc, selectedTurnSec),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        if (isQueueing) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                                Text(
                                                    text = stringResource(R.string.duels_searching_opponent, queueWaitSeconds),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                OutlinedButton(
                                                    onClick = {
                                                        setQueueing(false)
                                                        scope.launch {
                                                            SupabaseSyncClient.duelMatchmake(myInstallId, mySecret, "cancel", selectedLang)
                                                        }
                                                    },
                                                    modifier = Modifier.weight(1f),
                                                ) { Text(stringResource(R.string.cancel)) }
                                                if (queueWaitSeconds >= 10) {
                                                    Button(
                                                        onClick = {
                                                            val policy = queueTimerPolicy
                                                            setQueueing(false)
                                                            scope.launch {
                                                                SupabaseSyncClient.duelMatchmake(myInstallId, mySecret, "cancel", selectedLang)
                                                            }
                                                            setActiveDuel(DuelLaunchConfig(
                                                                isOnline = false,
                                                                language = selectedLang,
                                                                matchFormat = selectedFormat,
                                                                timerPolicy = policy,
                                                                topicFilter = "",
                                                                botDifficulty = botDifficulty,
                                                            ))
                                                        },
                                                        modifier = Modifier.weight(1f),
                                                    ) { Text(stringResource(R.string.duels_practice_with_bot)) }
                                                }
                                            }
                                        } else {
                                            Button(
                                                onClick = { startLiveSearch(selectedTimerPolicy) },
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text(stringResource(R.string.duels_call_for_challenge))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // SECOND: Practice with Bot (100% offline, available for all including Child Mode)
                        item(key = "practice_bot") {
                            AppCard {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Filled.SmartToy, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Text(stringResource(R.string.duels_practice_with_bot), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    }
                                    Text(
                                        text = stringResource(R.string.duels_practice_bot_desc, selectedTurnSec),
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
                                    OutlinedButton(
                                        onClick = {
                                            setActiveDuel(DuelLaunchConfig(
                                                isOnline = false,
                                                language = selectedLang,
                                                matchFormat = selectedFormat,
                                                timerPolicy = selectedTimerPolicy,
                                                topicFilter = "",
                                                botDifficulty = botDifficulty,
                                            ))
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(stringResource(R.string.duels_practice_with_bot))
                                    }
                                }
                            }
                        }

                        // Challenge a Friend (link-only, no invite code entry)
                        if (!isChildProfile) {
                            item(key = "friend_challenge") {
                                AppCard {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Filled.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            Text(stringResource(R.string.duels_challenge_friend), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        }
                                        Text(
                                            text = stringResource(R.string.duels_challenge_friend_desc, selectedTurnSec),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    val inst = settings.getOrCreateInstallId()
                                                    val sec = settings.getOrCreateDuelSessionSecret()
                                                    val res = SupabaseSyncClient.duelMatchmake(
                                                        installId = inst,
                                                        secretToken = sec,
                                                        action = "create_friend_invite",
                                                        language = selectedLang,
                                                        timerPolicy = selectedTimerPolicy,
                                                        matchFormat = selectedFormat,
                                                        topicFilter = "",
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
                                                        val msg = if (res.error == null || res.error == "OFFLINE") {
                                                            context.getString(R.string.duels_online_unavailable_try_bot)
                                                        } else {
                                                            res.error
                                                        }
                                                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(stringResource(R.string.duels_create_challenge_link))
                                        }
                                    }
                                }
                            }
                        }

                        if (hallOwner != null && (privateCallService != null || invitation != null)) {
                            item(key = "private_link_challenge") {
                                if (invitation != null) InvitationSection(invitation)
                                else PrivateCallSection(privateCallPanel)
                            }
                        }

                        if (!isChildProfile) {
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
                                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                        } else if (matchesStatus == ExplicitMatchesStatus.UNCONFIRMED) {
                                            Text(stringResource(R.string.duels_online_matches_unconfirmed),
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                            if (adultOwner != null && matchesStatus == ExplicitMatchesStatus.AVAILABLE && activeMatches.isNotEmpty()) {
                                item(key = "active_matches_hdr") {
                                    Text("Active & Recent Matches", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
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
                                        text = "Child Mode keeps public 1v1 matchmaking, championships, and leagues turned off. Enjoy unlimited offline Practice Bot duels above!",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            }
                        }
                    }

                    DuelsSegment.CHAMPIONSHIP -> {
                        item(key = "championship_hero") {
                            AppCard {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            Icons.Filled.EmojiEvents,
                                            contentDescription = null,
                                            tint = LocalExtendedColors.current.accentAmber,
                                            modifier = Modifier.size(32.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.duels_championship_title),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            Text(
                                                text = "English Word-Chain · $currentWeekKey",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        if (isEnrolledThisWeek) {
                                            Surface(
                                                color = LocalExtendedColors.current.success.copy(alpha = 0.14f),
                                                shape = RoundedCornerShape(999.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.duels_enrolled_badge),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = LocalExtendedColors.current.success,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                )
                                            }
                                        }
                                    }

                                    Text(
                                        text = stringResource(R.string.duels_championship_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )

                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        listOf(
                                            stringResource(R.string.duels_badge_weekly_season),
                                            "45s / turn",
                                            stringResource(R.string.duels_badge_top3),
                                        ).forEach { badge ->
                                            Surface(
                                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                                shape = RoundedCornerShape(999.dp),
                                            ) {
                                                Text(
                                                    text = badge,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                                )
                                            }
                                        }
                                    }

                                    if (isEnrolledThisWeek) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            Button(
                                                onClick = {
                                                    selectSegment(DuelsSegment.CHAIN)
                                                    startLiveSearch("per_turn_45s")
                                                },
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(stringResource(R.string.duels_play_championship))
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        settings.setChampionshipEnrolledWeek("")
                                                        val inst = settings.getOrCreateInstallId()
                                                        val sec = settings.getOrCreateDuelSessionSecret()
                                                        SupabaseSyncClient.duelChampionshipWithdraw(inst, sec, currentWeekKey, selectedLang)
                                                    }
                                                },
                                            ) {
                                                Text(stringResource(R.string.duels_withdraw))
                                            }
                                        }
                                    } else {
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    settings.setChampionshipEnrolledWeek(currentWeekKey)
                                                    Toast.makeText(context, R.string.duels_enrolled_toast, Toast.LENGTH_SHORT).show()
                                                    val inst = settings.getOrCreateInstallId()
                                                    val sec = settings.getOrCreateDuelSessionSecret()
                                                    SupabaseSyncClient.duelChampionshipEnroll(inst, sec, currentWeekKey, leagueProfile?.name ?: "Learner", selectedLang)
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Icon(Icons.Filled.Verified, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(stringResource(R.string.duels_enroll_championship))
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "champions_list") {
                            AppCard {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = stringResource(R.string.duels_champions_list_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        IconButton(
                                            onClick = { scope.launch { loadChampions() } },
                                            enabled = !isLoadingChampions,
                                        ) {
                                            if (isLoadingChampions) {
                                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                            } else {
                                                Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                                            }
                                        }
                                    }

                                    if (championWeeks.isEmpty()) {
                                        Text(
                                            text = stringResource(R.string.duels_champions_empty),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    } else {
                                        championWeeks.forEach { entry ->
                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(
                                                    text = "Week of ${entry.week}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                entry.winners.forEachIndexed { idx, name ->
                                                    val medal = when (idx) {
                                                        0 -> "🥇"
                                                        1 -> "🥈"
                                                        else -> "🥉"
                                                    }
                                                    val place = when (idx) {
                                                        0 -> stringResource(R.string.duels_place_gold)
                                                        1 -> stringResource(R.string.duels_place_silver)
                                                        else -> stringResource(R.string.duels_place_bronze)
                                                    }
                                                    Surface(
                                                        shape = RoundedCornerShape(10.dp),
                                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                        modifier = Modifier.fillMaxWidth(),
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            Text("$medal  $name", fontWeight = FontWeight.SemiBold)
                                                            Text(
                                                                text = place,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (hallOwner != null) {
                            item(key = "public_champions_hall") {
                                AppCard {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        OutlinedButton(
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
                                                            val inst = settings.getOrCreateInstallId()
                                                            val sec = settings.getOrCreateDuelSessionSecret()
                                                            val ok = SupabaseSyncClient.duelSetLeagueOptOut(inst, sec, language, optOut)
                                                            if (ok) {
                                                                settings.setDuelLeagueOptOut(optOut)
                                                            } else {
                                                                Toast.makeText(context, "Could not update leaderboard preference offline.", Toast.LENGTH_SHORT).show()
                                                            }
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
                }
            }
        }
    }
}
