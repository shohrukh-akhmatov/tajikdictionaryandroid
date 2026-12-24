package com.shohlabs.langlearn.ui.duels

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import com.shohlabs.langlearn.core.json.MiniJson
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.net.CookieHandler
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.time.DayOfWeek
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.time.LocalDate

enum class DuelsSegment { CHAIN, CHAMPIONSHIP, LEAGUES }

/** This is a non-secret exact queue intent. A future authenticated provider must
 * echo it on every response, bind it to the same current principal, and compare
 * the generation on cancel/recovery (never delete a uid-only queue bucket). */
internal data class RankedQueueKey(
    val generation: String,
    val language: String,
    val timerPolicy: String,
    val matchFormat: String,
    val topicFilter: String,
    val championship: Boolean,
) {
    fun matches(match: SupabaseSyncClient.RemoteDuelMatch): Boolean =
        match.id.isNotBlank() && match.status == "active" && match.language == language &&
            match.timerPolicy == timerPolicy && match.matchFormat == matchFormat &&
            match.topicFilter == topicFilter
}

internal sealed interface RankedQueueReply {
    data class Waiting(val key: RankedQueueKey) : RankedQueueReply
    data class Matched(val key: RankedQueueKey, val match: SupabaseSyncClient.RemoteDuelMatch) : RankedQueueReply
    data class Cleared(val key: RankedQueueKey) : RankedQueueReply
    data object Unconfirmed : RankedQueueReply
}

/** No production implementation: the old callable has no generation CAS.
 * Every provider must re-check admits at the actual dispatch boundary and return
 * Cleared ONLY with authoritative exact absence/conditional cancellation proof,
 * including a fence against a still-in-flight enqueue for that same generation. */
internal interface RankedQueueService {
    suspend fun enqueue(key: RankedQueueKey, admits: () -> Boolean): RankedQueueReply
    suspend fun observe(key: RankedQueueKey, admits: () -> Boolean): RankedQueueReply
    suspend fun cancel(key: RankedQueueKey, admits: () -> Boolean): RankedQueueReply
    suspend fun recover(key: RankedQueueKey, admits: () -> Boolean): RankedQueueReply
}

internal class RankedQueueLeaseBook<Owner> {
    enum class Phase { STARTING, WAITING, CANCELLING, UNKNOWN, RECOVERING }
    data class Lease<Owner>(
        val key: RankedQueueKey, val owner: Owner, val startMs: Long,
        val phase: Phase, val attempt: Any,
    )
    private var retained: Lease<Owner>? = null

    fun begin(key: RankedQueueKey, owner: Owner, nowMs: Long): Boolean {
        if (retained != null || nowMs < 0 || nowMs > Long.MAX_VALUE - 60_000L) return false
        retained = Lease(key, owner, nowMs, Phase.STARTING, Any())
        return true
    }
    fun current(key: RankedQueueKey): Lease<Owner>? = retained?.takeIf { it.key == key }
    fun owns(key: RankedQueueKey, attempt: Any, vararg phases: Phase): Boolean =
        current(key)?.let { it.attempt === attempt && it.phase in phases } == true

    fun canObserve(key: RankedQueueKey, nowMs: Long): Boolean {
        val lease = current(key) ?: return false
        return lease.phase == Phase.WAITING && nowMs >= lease.startMs && nowMs - lease.startMs < 60_000L
    }
    fun remaining(key: RankedQueueKey, nowMs: Long): Long {
        val lease = current(key) ?: return 0
        if (nowMs < lease.startMs) return 0
        return (60_000L - (nowMs - lease.startMs)).coerceAtLeast(0L)
    }
    fun waiting(key: RankedQueueKey, attempt: Any, echoed: RankedQueueKey, nowMs: Long): Boolean {
        val lease = current(key) ?: return false
        if (!owns(key, attempt, Phase.STARTING, Phase.WAITING) || key != echoed ||
            nowMs < lease.startMs || remaining(key, nowMs) == 0L) return false
        retained = lease.copy(phase = Phase.WAITING)
        return true
    }
    fun matched(key: RankedQueueKey, attempt: Any, echoed: RankedQueueKey, nowMs: Long): Boolean {
        val lease = current(key) ?: return false
        if (!owns(key, attempt, Phase.STARTING, Phase.WAITING) || key != echoed ||
            nowMs < lease.startMs || remaining(key, nowMs) == 0L) return false
        retained = null
        return true
    }
    // A cancel is a distinct local attempt on the same remote generation.
    // Late search observers can neither retire nor clear this attempt.
    fun beginCancel(key: RankedQueueKey, attempt: Any): Any? {
        val lease = current(key) ?: return null
        if (!owns(key, attempt, Phase.STARTING, Phase.WAITING)) return null
        val cancelAttempt = Any()
        retained = lease.copy(phase = Phase.CANCELLING, attempt = cancelAttempt)
        return cancelAttempt
    }
    fun cleared(key: RankedQueueKey, attempt: Any, echoed: RankedQueueKey): Boolean {
        if (key != echoed || !owns(key, attempt, Phase.CANCELLING, Phase.RECOVERING, Phase.STARTING, Phase.WAITING))
            return false
        retained = null
        return true
    }
    fun unknown(key: RankedQueueKey, attempt: Any, vararg phases: Phase): Boolean {
        val lease = current(key) ?: return false
        if (!owns(key, attempt, *phases)) return false
        retained = lease.copy(phase = Phase.UNKNOWN)
        return true
    }
    fun beginRecovery(owner: Owner): RankedQueueKey? {
        val lease = retained ?: return null
        if (lease.phase != Phase.UNKNOWN || lease.owner != owner) return null
        // Each explicit recovery attempt has independently fenced ownership,
        // including retries for the same remote generation and learner.
        retained = lease.copy(phase = Phase.RECOVERING, attempt = Any())
        return lease.key
    }
}

/** Main-thread-only process-local lease retention; no secret or token is stored.
 * Native persistence/reconnect proof will be required before production binding. */
private val rankedQueueLeases = RankedQueueLeaseBook<PracticeOwnership>()

internal const val PUBLIC_CHAMPIONS_HALL_URL = "https://jahon.web.app/champions"
internal const val PUBLIC_CHAMPIONS_JSON_URL = "https://jahon.web.app/champions.json"
internal enum class HallArchiveStatus { NOT_CHECKED, LOADING, UNAVAILABLE, CONFIRMED }
internal data class PublicChampionWeek(val week: String, val winners: List<String>)
internal data class PublicChampionsArchive(val revision: Long, val weeks: List<PublicChampionWeek>) {
    val sortedWeeks: List<PublicChampionWeek> get() = weeks.sortedByDescending { it.week }
    fun follows(previous: PublicChampionsArchive?): Boolean =
        previous == null || revision > previous.revision ||
            (revision == previous.revision && sortedWeeks == previous.sortedWeeks)
}

/** Same bounded public static schema as the accepted iOS Hall reader.
 * Reuse the existing strict scanner, never parse an arbitrary recursive tree. */
internal object PublicHallArchive {
    const val MAX_BYTES = 16 * 1024
    private const val MAX_REVISION = 9_007_199_254_740_991L
    private val mondayPattern = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
    private val aliasPattern = Regex("[A-Za-z][A-Za-z0-9]{1,11}( [A-Za-z0-9]{1,12})?")

    fun isCanonicalMonday(value: String): Boolean =
        mondayPattern.matches(value) && runCatching {
            val date = LocalDate.parse(value)
            date.year >= 1 && date.dayOfWeek == DayOfWeek.MONDAY
        }.getOrDefault(false)

    fun isPublicAlias(value: String): Boolean = aliasPattern.matches(value)

    private fun fields(scanner: MiniJson.Scanner, consumer: (String) -> Unit): Set<String> {
        scanner.expect('{')
        val seen = mutableSetOf<String>()
        if (scanner.tryConsume('}')) return seen
        while (true) {
            val key = scanner.parseString()
            require(seen.add(key))
            scanner.expect(':')
            consumer(key)
            if (scanner.tryConsume('}')) return seen
            scanner.expect(',')
        }
    }

    private fun <T> boundedArray(scanner: MiniJson.Scanner, max: Int, read: () -> T): List<T> {
        scanner.expect('[')
        val values = mutableListOf<T>()
        if (scanner.tryConsume(']')) return values
        while (true) {
            require(values.size < max)
            values.add(read())
            if (scanner.tryConsume(']')) return values
            scanner.expect(',')
        }
    }

    private fun week(scanner: MiniJson.Scanner): PublicChampionWeek {
        var day: String? = null
        var winners: List<String>? = null
        val keys = fields(scanner) { key ->
            when (key) {
                "week" -> day = scanner.parseString().also { require(isCanonicalMonday(it)) }
                "winners" -> winners = boundedArray(scanner, 3) {
                    scanner.parseString().also { require(isPublicAlias(it)) }
                }.also { require(it.isNotEmpty()) }
                else -> error("Unknown Hall week key")
            }
        }
        require(keys == setOf("week", "winners"))
        return PublicChampionWeek(requireNotNull(day), requireNotNull(winners))
    }

    fun admit(body: ByteArray, status: Int, finalUrl: String?): PublicChampionsArchive? {
        if (status !in 200..299 || finalUrl != PUBLIC_CHAMPIONS_JSON_URL || body.size > MAX_BYTES) return null
        return runCatching {
            val raw = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(body)).toString()
            val scanner = MiniJson.Scanner(StringReader(raw), strict = true)
            var revision: Long? = null
            var weeks: List<PublicChampionWeek>? = null
            val keys = fields(scanner) { key ->
                when (key) {
                    "revision" -> {
                        scanner.skipWhitespace()
                        require(scanner.peek() in '1'.code..'9'.code)
                        // Strict integer only: reject decimal/exponent, bool, overflow.
                        revision = (scanner.parseValue() as? Long)?.also {
                            require(it in 1L..MAX_REVISION)
                        } ?: error("Invalid Hall revision")
                    }
                    "weeks" -> weeks = boundedArray(scanner, 104) { week(scanner) }
                    else -> error("Unknown Hall root key")
                }
            }
            require(keys == setOf("revision", "weeks"))
            scanner.skipWhitespace()
            require(scanner.peek() == -1)
            val rows = requireNotNull(weeks)
            require(rows.map { it.week }.distinct().size == rows.size)
            PublicChampionsArchive(requireNotNull(revision), rows)
        }.getOrNull()
    }
}

/** Last reversible admission before an IO operation. The caller owns the
 * Main-thread gate; no UI state is sampled on the IO dispatcher. */
internal suspend fun <T> dispatchPublicHallRead(
    admit: suspend () -> Boolean,
    cookiesClear: () -> Boolean,
    operation: () -> T,
): T? {
    currentCoroutineContext().ensureActive()
    if (!admit()) return null
    currentCoroutineContext().ensureActive()
    if (!cookiesClear()) return null
    currentCoroutineContext().ensureActive()
    return operation()
}

/** One public static request, no ambient cookies, redirect or identity parameters. */
private suspend fun fetchPublicChampionsArchive(currentOnMain: () -> Boolean): PublicChampionsArchive? =
    withContext(Dispatchers.IO) {
    try {
        // Re-admit the captured parent visit on Main after switching dispatchers;
        // HttpURLConnection is lazy, so repeat immediately before responseCode
        // starts the actual request. Never change a global CookieHandler.
        val admit: suspend () -> Boolean = { withContext(Dispatchers.Main.immediate) { currentOnMain() } }
        val cookiesClear = { CookieHandler.getDefault() == null }
        val conn = dispatchPublicHallRead(admit, cookiesClear) {
            (URL(PUBLIC_CHAMPIONS_JSON_URL).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                allowUserInteraction = false
                useCaches = false
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Accept-Encoding", "identity")
            }
        } ?: return@withContext null
        try {
            val started = SystemClock.elapsedRealtime()
            val status = dispatchPublicHallRead(admit, cookiesClear) { conn.responseCode }
                ?: return@withContext null
            if (status !in 200..299 || conn.url.toExternalForm() != PUBLIC_CHAMPIONS_JSON_URL ||
                conn.contentLengthLong > PublicHallArchive.MAX_BYTES.toLong()) return@withContext null
            val body = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buffer = ByteArray(2048)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (SystemClock.elapsedRealtime() - started > 12_000L) return@withContext null
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (body.size() + count > PublicHallArchive.MAX_BYTES) return@withContext null
                    body.write(buffer, 0, count)
                }
            }
            PublicHallArchive.admit(body.toByteArray(), status, conn.url.toExternalForm())
        } finally {
            conn.disconnect()
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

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

/** Legacy league transport lacks a current authenticated participant. */
@Suppress("UNUSED_PARAMETER")
internal fun shouldReadLegacyLeague(
    segment: DuelsSegment,
    adult: Boolean,
    enabled: Boolean,
    inMatch: Boolean,
    updatingOptOut: Boolean,
): Boolean = false

internal fun permitsRankedHubStart(queueProvider: Boolean, eventProvider: Boolean, originalMount: Boolean): Boolean =
    queueProvider && eventProvider && originalMount

internal fun permitsPublicHallAction(
    segment: DuelsSegment, owner: PracticeOwnership?, childUi: Boolean,
    inMatch: Boolean, queueing: Boolean, resumed: Boolean,
): Boolean = segment == DuelsSegment.CHAMPIONSHIP && allowsAdultHubOwner(owner, childUi, registeredOnly = true) &&
    !inMatch && !queueing && resumed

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
    rankedQueueService: RankedQueueService? = null,
    publicDuelEvents: PublicDuelMatchEventAdapter? = null,
) {
    var segment by rememberSaveable { mutableStateOf(DuelsSegment.CHAIN) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val hallLifecycleState by lifecycle.currentStateFlow.collectAsStateWithLifecycle()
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
    var activePublicLaunch by remember { mutableStateOf<PublicDuelOriginalLaunch?>(null) }
    var activePrivateMatch by remember(renderedVisit) { mutableStateOf<PrivateMatchLaunch?>(null) }
    var isQueueing by remember { mutableStateOf(false) }
    var queueWaitSeconds by remember { mutableIntStateOf(0) }
    var mountedQueue by remember { mutableStateOf<RankedQueueKey?>(null) }
    var mountedQueueVisit by remember { mutableStateOf<Any?>(null) }
    var mountedQueueAttempt by remember { mutableStateOf<Any?>(null) }
    var mountedQueueOrigin by remember { mutableStateOf<PublicDuelLaunchOrigin?>(null) }
    var mountedRecovery by remember { mutableStateOf<RankedQueueKey?>(null) }
    var mountedRecoveryVisit by remember { mutableStateOf<Any?>(null) }
    var mountedRecoveryAttempt by remember { mutableStateOf<Any?>(null) }
    var mountedRecoveryOrigin by remember { mutableStateOf<PublicDuelLaunchOrigin?>(null) }
    DisposableEffect(mountedQueue, mountedQueueVisit, mountedQueueAttempt,
        mountedRecovery, mountedRecoveryVisit, mountedRecoveryAttempt) {
        val queue = mountedQueue
        val queueVisit = mountedQueueVisit
        val queueAttempt = mountedQueueAttempt
        val recovery = mountedRecovery
        val recoveryVisit = mountedRecoveryVisit
        val recoveryAttempt = mountedRecoveryAttempt
        onDispose {
            // On key changes this dispose belongs to the previous attempt, not
            // the now-mounted operation (even if the remote key is identical).
            if (queue != null && queueVisit != null && queueAttempt != null &&
                mountedQueue == queue && mountedQueueVisit === queueVisit && mountedQueueAttempt === queueAttempt) {
                rankedQueueLeases.unknown(queue, queueAttempt, RankedQueueLeaseBook.Phase.STARTING,
                    RankedQueueLeaseBook.Phase.WAITING, RankedQueueLeaseBook.Phase.CANCELLING)
            }
            if (recovery != null && recoveryVisit != null && recoveryAttempt != null &&
                mountedRecovery == recovery && mountedRecoveryVisit === recoveryVisit &&
                mountedRecoveryAttempt === recoveryAttempt) {
                rankedQueueLeases.unknown(recovery, recoveryAttempt, RankedQueueLeaseBook.Phase.RECOVERING)
            }
        }
    }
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
    val renderedPublicFrame = hubPresentation
    val observedMountedWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    val renderedMountedWitness = observedMountedWitness
    val queueAttachmentFlow = mountedQueueOrigin?.receipt?.settingsAttachment?.isCurrent
    val recoveryAttachmentFlow = mountedRecoveryOrigin?.receipt?.settingsAttachment?.isCurrent
    val queueAttachmentLive = if (queueAttachmentFlow != null) queueAttachmentFlow.collectAsStateWithLifecycle().value else null
    val recoveryAttachmentLive = if (recoveryAttachmentFlow != null) recoveryAttachmentFlow.collectAsStateWithLifecycle().value else null
    // Capture the actual rendered mount before an explicit match request. A
    // delayed tap carries this value, never a newly sampled profile/receipt.
    var capturedPublicOrigin by remember(userData, settings, hallOwner, renderedPublicFrame,
        renderedVisit, renderedMountedWitness) { mutableStateOf<PublicDuelLaunchOrigin?>(null) }
    var matchesStatus by remember(adultOwner, renderedVisit) { mutableStateOf(ExplicitMatchesStatus.NOT_CHECKED) }
    var hallOpening by remember(renderedVisit) { mutableStateOf<Any?>(null) }
    var lastHallArchive by remember(settings, userData) { mutableStateOf<PublicChampionsArchive?>(null) }
    var archiveStatus by remember(renderedVisit, hallOwner, renderedPublicFrame, renderedMountedWitness) {
        mutableStateOf(HallArchiveStatus.NOT_CHECKED)
    }
    var archiveRequest by remember(renderedVisit, hallOwner, renderedPublicFrame, renderedMountedWitness) {
        mutableStateOf<Any?>(null)
    }

    fun currentHubVisit(expectedVisit: Any): Boolean =
        hubVisit.token === expectedVisit && permitsExplicitHubAction(
            segment, activeDuelConfig != null || activePrivateMatch != null, isQueueing,
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
        )

    fun originSignalsCurrent(origin: PublicDuelLaunchOrigin): Boolean {
        val expected = origin.receipt.settingsOwner
        return allowsAdultHubOwner(expected, isChildProfile, registeredOnly = true) &&
            observedHubOwner == expected && origin.receipt.settingsAttachment.isCurrent.value &&
            observedMountedWitness === origin.mountedWitness &&
            settings.practicePresentation.value === origin.frame && hubPresentation === origin.frame &&
            origin.frame.allows(expected) && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    }

    fun originPhysicalCurrent(origin: PublicDuelLaunchOrigin): Boolean =
        originSignalsCurrent(origin) &&
            userData.isCurrentAdMount(origin.receipt, origin.frame, origin.mountedWitness)

    fun renderedOriginCurrent(origin: PublicDuelLaunchOrigin): Boolean =
        currentHubVisit(origin.requestVisit) && originPhysicalCurrent(origin)

    LaunchedEffect(userData, settings, rankedQueueService, publicDuelEvents, hallOwner, renderedPublicFrame, renderedVisit, renderedMountedWitness) {
        // No current production queue provider, so do not perform even this
        // read-only mount capture for an unavailable public route.
        if (rankedQueueService == null || publicDuelEvents == null) return@LaunchedEffect
        val owner = hallOwner ?: return@LaunchedEffect
        val witness = renderedMountedWitness ?: return@LaunchedEffect
        if (!currentHubVisit(renderedVisit) || settings.practicePresentation.value !== renderedPublicFrame ||
            !renderedPublicFrame.allows(owner)) return@LaunchedEffect
        try {
            val receipt = userData.captureLearnOwnerReceipt(owner) ?: return@LaunchedEffect
            if (receipt.mountedStore.witness !== witness) return@LaunchedEffect
            val candidate = PublicDuelLaunchOrigin(receipt, renderedPublicFrame, renderedVisit, witness)
            if (renderedOriginCurrent(candidate)) userData.withCurrentLearnOwnerReceipt(receipt) {
                if (currentHubVisit(renderedVisit) && originSignalsCurrent(candidate)) capturedPublicOrigin = candidate
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Unavailable original receipt; no replacement capture for a tap.
        }
    }
    // Plain rendered value, not a delegated state read inside an old callback.
    val renderedPublicOrigin = capturedPublicOrigin?.takeIf {
        it.requestVisit === renderedVisit && it.frame === renderedPublicFrame &&
            it.receipt.settingsOwner == hallOwner && it.mountedWitness === renderedMountedWitness &&
            renderedOriginCurrent(it)
    }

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
        // Legacy callers cannot open an online screen without the exact
        // original mounted receipt. Offline bot and dismiss remain unchanged.
        if (next?.isOnline == true) {
            Toast.makeText(context, R.string.duels_online_unavailable_try_bot, Toast.LENGTH_SHORT).show()
            return
        }
        activePublicLaunch = null
        if (hubVisit.beforeChange(activeDuelConfig, next)) activeDuelConfig = next
    }

    // Called only inside the original physical receipt admission. This is the
    // intentional local navigation handoff, not a new owner authorization.
    fun publishOwnedOnlineDuel(next: DuelLaunchConfig, original: PublicDuelLaunchOrigin,
                               transitionVisit: Any): Boolean {
        if (!next.isOnline || next.initialMatch?.id.isNullOrBlank() ||
            !originSignalsCurrent(original) || hubVisit.token !== transitionVisit ||
            segment != DuelsSegment.CHAIN || isQueueing || activeDuelConfig != null ||
            activePrivateMatch != null
        ) return false
        if (!hubVisit.beforeChange(activeDuelConfig, next)) return false
        activePublicLaunch = PublicDuelOriginalLaunch(next, original, hubVisit.token)
        activeDuelConfig = next
        return true
    }

    // One exact generation lives until confirmed matched/cleared. No legacy
    // uid-only cancel is sent if the server cannot identify the lease.
    fun queueAdmits(owner: PracticeOwnership, visit: Any): Boolean =
        hubVisit.token === visit && segment == DuelsSegment.CHAIN &&
            activeDuelConfig == null && activePrivateMatch == null &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            settings.practicePresentation.value === hubPresentation && hubPresentation.allows(owner) &&
            allowsAdultHubOwner(owner, isChildProfile, registeredOnly = true)

    fun ownsMountedQueue(key: RankedQueueKey, visit: Any, attempt: Any): Boolean =
        mountedQueue == key && mountedQueueVisit === visit && mountedQueueAttempt === attempt

    fun retireMountedQueue(key: RankedQueueKey, visit: Any, attempt: Any,
                           vararg phases: RankedQueueLeaseBook.Phase) {
        if (ownsMountedQueue(key, visit, attempt)) rankedQueueLeases.unknown(key, attempt, *phases)
    }

    fun finishLocalQueue(key: RankedQueueKey, visit: Any, attempt: Any) {
        if (ownsMountedQueue(key, visit, attempt)) {
            mountedQueue = null
            mountedQueueVisit = null
            mountedQueueAttempt = null
            mountedQueueOrigin = null
            setQueueing(false)
        }
    }

    // Local retirement must not wait for a provider that ignores cancellation.
    // Sibling RPC/timer jobs race one result; both are cancelled afterwards.
    // The actual provider still must honor admission at dispatch and exact CAS.
    suspend fun boundedQueueReply(onUnconfirmed: () -> Unit, request: suspend () -> RankedQueueReply): RankedQueueReply? {
        val completion = CompletableDeferred<RankedQueueReply?>()
        fun unknown() {
            if (!completion.isCompleted) {
                onUnconfirmed()
                completion.complete(null)
            }
        }
        val rpc = scope.launch {
            try {
                completion.complete(request())
            } catch (cancelled: CancellationException) {
                unknown()
                throw cancelled
            } catch (_: Exception) {
                unknown()
            }
        }
        val timer = scope.launch {
            delay(2_000L)
            unknown()
        }
        return try { completion.await() } finally { rpc.cancel(); timer.cancel() }
    }

    suspend fun sendReservedCancel(key: RankedQueueKey, visit: Any, attempt: Any,
                                  admits: () -> Boolean): Boolean {
        val cancelPhase = RankedQueueLeaseBook.Phase.CANCELLING
        fun retire() = retireMountedQueue(key, visit, attempt, cancelPhase)
        val service = rankedQueueService ?: run { retire(); return false }
        val cancelAdmits = { ownsMountedQueue(key, visit, attempt) && admits() &&
            rankedQueueLeases.owns(key, attempt, cancelPhase) }
        if (!cancelAdmits()) {
            retire()
            return false
        }
        val response = try {
            boundedQueueReply(onUnconfirmed = { retire() }) {
                if (cancelAdmits()) service.cancel(key, cancelAdmits) else RankedQueueReply.Unconfirmed
            }
        } catch (cancelled: CancellationException) {
            retire()
            throw cancelled
        } catch (_: Exception) {
            retire()
            return false
        }
        if (cancelAdmits() && response is RankedQueueReply.Cleared &&
            rankedQueueLeases.cleared(key, attempt, response.key)) return true
        retire()
        return true
    }

    fun stopLiveSearch(practice: Boolean) {
        val key = mountedQueue ?: return
        val owner = rankedQueueLeases.current(key)?.owner ?: return
        // Never mint a new visit on Stop; that would reauthorize an old queue.
        val visit = mountedQueueVisit ?: return
        val searchAttempt = mountedQueueAttempt ?: return
        val original = mountedQueueOrigin ?: return
        if (!ownsMountedQueue(key, visit, searchAttempt) || !queueAdmits(owner, visit) ||
            !originPhysicalCurrent(original)) {
            retireMountedQueue(key, visit, searchAttempt, RankedQueueLeaseBook.Phase.STARTING,
                RankedQueueLeaseBook.Phase.WAITING, RankedQueueLeaseBook.Phase.CANCELLING)
            finishLocalQueue(key, visit, searchAttempt)
            return
        }
        // Reserve synchronously at the explicit tap, before any coroutine can
        // yield to an already-returning match/observe callback.
        val cancelAttempt = rankedQueueLeases.beginCancel(key, searchAttempt) ?: return
        mountedQueueAttempt = cancelAttempt
        val admits = { queueAdmits(owner, visit) && ownsMountedQueue(key, visit, cancelAttempt) &&
            originPhysicalCurrent(original) }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                currentCoroutineContext().ensureActive()
                sendReservedCancel(key, visit, cancelAttempt, admits)
            } catch (cancelled: CancellationException) {
                retireMountedQueue(key, visit, cancelAttempt, RankedQueueLeaseBook.Phase.CANCELLING)
                finishLocalQueue(key, visit, cancelAttempt)
                throw cancelled
            } catch (_: Exception) {
                retireMountedQueue(key, visit, cancelAttempt, RankedQueueLeaseBook.Phase.CANCELLING)
            }
            val stillCurrent = admits()
            retireMountedQueue(key, visit, cancelAttempt, RankedQueueLeaseBook.Phase.CANCELLING)
            finishLocalQueue(key, visit, cancelAttempt)
            if (practice && stillCurrent) {
                setActiveDuel(DuelLaunchConfig(
                    isOnline = false, language = key.language, matchFormat = key.matchFormat,
                    timerPolicy = key.timerPolicy, topicFilter = key.topicFilter, botDifficulty = botDifficulty,
                ))
            }
        }
    }

    fun startLiveSearch(policy: String, championship: Boolean = false) {
        val service = rankedQueueService
        val original = renderedPublicOrigin
        val owner = original?.receipt?.settingsOwner
        if (service == null || publicDuelEvents == null || original == null || owner == null || isQueueing ||
            !renderedOriginCurrent(original) || !queueAdmits(owner, original.requestVisit)) {
            Toast.makeText(context, R.string.duels_online_unavailable_try_bot, Toast.LENGTH_SHORT).show()
            return
        }
        val visit = original.requestVisit
        val recovery = rankedQueueLeases.beginRecovery(owner)
        if (recovery != null) {
            // Explicit user action only; do not start a replacement search
            // until the provider confirms exact absence. Never auto-join here.
            val attempt = rankedQueueLeases.current(recovery)?.attempt ?: return
            mountedRecovery = recovery
            mountedRecoveryVisit = visit
            mountedRecoveryAttempt = attempt
            mountedRecoveryOrigin = original
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                val ownsAttempt = { mountedRecovery == recovery && mountedRecoveryVisit === visit &&
                    mountedRecoveryAttempt === attempt }
                val admits = { ownsAttempt() && queueAdmits(owner, visit) &&
                    originPhysicalCurrent(original) &&
                    rankedQueueLeases.owns(recovery, attempt, RankedQueueLeaseBook.Phase.RECOVERING) }
                fun retire() {
                    if (ownsAttempt()) rankedQueueLeases.unknown(recovery, attempt, RankedQueueLeaseBook.Phase.RECOVERING)
                }
                try {
                    currentCoroutineContext().ensureActive()
                    var physicalRecovery = false
                    if (admits()) userData.withCurrentLearnOwnerReceipt(original.receipt) {
                        physicalRecovery = ownsAttempt() && queueAdmits(owner, visit) && originSignalsCurrent(original) &&
                            rankedQueueLeases.owns(recovery, attempt, RankedQueueLeaseBook.Phase.RECOVERING)
                    }
                    val result = if (physicalRecovery && admits()) boundedQueueReply(onUnconfirmed = { retire() }) {
                        if (admits()) service.recover(recovery, admits) else RankedQueueReply.Unconfirmed
                    } else RankedQueueReply.Unconfirmed
                    if (ownsAttempt() && (!admits() || result !is RankedQueueReply.Cleared ||
                        !rankedQueueLeases.cleared(recovery, attempt, result.key))) retire()
                } catch (cancelled: CancellationException) {
                    retire()
                    throw cancelled
                } catch (_: Exception) {
                    retire()
                } finally {
                    if (ownsAttempt()) {
                        val current = queueAdmits(owner, visit)
                        mountedRecovery = null
                        mountedRecoveryVisit = null
                        mountedRecoveryAttempt = null
                        mountedRecoveryOrigin = null
                        if (current) Toast.makeText(context, R.string.duels_online_unavailable_try_bot, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            return
        }
        val key = RankedQueueKey(UUID.randomUUID().toString(), selectedLang, policy,
            selectedFormat, "", championship)
        val start = SystemClock.elapsedRealtime()
        if (!rankedQueueLeases.begin(key, owner, start)) {
            Toast.makeText(context, R.string.duels_online_unavailable_try_bot, Toast.LENGTH_SHORT).show()
            return
        }
        val searchAttempt = rankedQueueLeases.current(key)?.attempt ?: return
        queueWaitSeconds = 0
        setQueueing(true)
        mountedQueue = key
        val queueVisit = hubVisit.token
        mountedQueueVisit = queueVisit
        mountedQueueAttempt = searchAttempt
        mountedQueueOrigin = original
        val ownsSearch = { ownsMountedQueue(key, queueVisit, searchAttempt) }
        val admitsSearchUi = { queueAdmits(owner, queueVisit) && ownsSearch() &&
            originSignalsCurrent(original) &&
            rankedQueueLeases.owns(key, searchAttempt, RankedQueueLeaseBook.Phase.STARTING, RankedQueueLeaseBook.Phase.WAITING) }
        val admits = { admitsSearchUi() && originPhysicalCurrent(original) }
        val enqueueAdmits = { admits() && rankedQueueLeases.owns(key, searchAttempt, RankedQueueLeaseBook.Phase.STARTING) &&
            rankedQueueLeases.remaining(key, SystemClock.elapsedRealtime()) > 0L }
        val observeAdmits = { admits() && rankedQueueLeases.canObserve(key, SystemClock.elapsedRealtime()) }
        fun retireSearch() = retireMountedQueue(key, queueVisit, searchAttempt,
            RankedQueueLeaseBook.Phase.STARTING, RankedQueueLeaseBook.Phase.WAITING)
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                currentCoroutineContext().ensureActive()
                if (!enqueueAdmits()) return@launch
                var physicalStart = false
                userData.withCurrentLearnOwnerReceipt(original.receipt) {
                    physicalStart = admitsSearchUi() && rankedQueueLeases.owns(key, searchAttempt, RankedQueueLeaseBook.Phase.STARTING)
                }
                if (!physicalStart || !enqueueAdmits()) return@launch
                var response = withTimeoutOrNull(rankedQueueLeases.remaining(key, SystemClock.elapsedRealtime())) {
                    if (enqueueAdmits()) service.enqueue(key, enqueueAdmits) else RankedQueueReply.Unconfirmed
                } ?: RankedQueueReply.Unconfirmed
                while (admits()) {
                    val now = SystemClock.elapsedRealtime()
                    when (response) {
                        is RankedQueueReply.Matched -> {
                            // Match projection is owned by the original rendered
                            // physical request, never a replacement mount at arrival.
                            val matched = response
                            var opened = false
                            userData.withCurrentLearnOwnerReceipt(original.receipt) {
                                if (admitsSearchUi() && key.matches(matched.match) &&
                                    rankedQueueLeases.matched(key, searchAttempt, matched.key, SystemClock.elapsedRealtime())) {
                                    val match = matched.match
                                    finishLocalQueue(key, queueVisit, searchAttempt)
                                    opened = publishOwnedOnlineDuel(DuelLaunchConfig(
                                        isOnline = true, language = match.language, matchFormat = match.matchFormat,
                                        timerPolicy = match.timerPolicy, topicFilter = match.topicFilter, initialMatch = match,
                                    ), original, hubVisit.token)
                                }
                            }
                            if (opened) return@launch
                            break
                        }
                        is RankedQueueReply.Cleared -> {
                            rankedQueueLeases.cleared(key, searchAttempt, response.key)
                            break
                        }
                        is RankedQueueReply.Waiting ->
                            if (!rankedQueueLeases.waiting(key, searchAttempt, response.key, now)) break
                        RankedQueueReply.Unconfirmed -> break
                    }
                    queueWaitSeconds = ((now - start) / 1_000L).toInt().coerceIn(0, 60)
                    val remaining = rankedQueueLeases.remaining(key, now)
                    if (remaining <= 0L) break
                    delay(minOf(2_000L, remaining))
                    if (!observeAdmits()) break
                    response = withTimeoutOrNull(rankedQueueLeases.remaining(key, SystemClock.elapsedRealtime())) {
                        if (observeAdmits()) service.observe(key, observeAdmits) else RankedQueueReply.Unconfirmed
                    } ?: RankedQueueReply.Unconfirmed
                }
                if (admits()) {
                    val cancelAttempt = rankedQueueLeases.beginCancel(key, searchAttempt)
                    if (cancelAttempt != null) {
                        mountedQueueAttempt = cancelAttempt
                        val cancelCurrent = { queueAdmits(owner, queueVisit) && originPhysicalCurrent(original) &&
                            ownsMountedQueue(key, queueVisit, cancelAttempt) }
                        try {
                            sendReservedCancel(key, queueVisit, cancelAttempt, cancelCurrent)
                            if (cancelCurrent()) Toast.makeText(context, R.string.duels_online_unavailable_try_bot, Toast.LENGTH_SHORT).show()
                        } finally {
                            retireMountedQueue(key, queueVisit, cancelAttempt, RankedQueueLeaseBook.Phase.CANCELLING)
                            finishLocalQueue(key, queueVisit, cancelAttempt)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                retireSearch()
                throw cancelled
            } catch (_: Exception) {
                retireSearch()
            } finally {
                // This callback owns only its original search. A parallel Stop,
                // timeout or later same-key recovery has a different attempt.
                retireSearch()
                finishLocalQueue(key, queueVisit, searchAttempt)
            }
        }
    }

    fun refreshMatches(expected: PracticeOwnership?, expectedVisit: Any) {
        // The former installId/secret list could not prove the current
        // Firebase participant or owner-bound history. Keep the explicit local
        // action truthful, with no legacy remote request or stale rows.
        if (expected != null && currentHubVisit(expectedVisit) &&
            observedHubOwner == expected && settings.practicePresentation.value === hubPresentation &&
            hubPresentation.allows(expected) && allowsAdultHubOwner(expected, isChildProfile, registeredOnly = false)
        ) {
            matchesStatus = ExplicitMatchesStatus.UNCONFIRMED
        }
    }

    suspend fun loadStaticHall(expected: PracticeOwnership, frame: com.shohlabs.langlearn.data.settings.PracticePresentation,
                               expectedVisit: Any, witness: Any?) {
        val physical = witness ?: return
        if (archiveRequest != null) return
        val request = Any()
        fun current(): Boolean = hubVisit.token === expectedVisit && archiveRequest === request &&
            permitsPublicHallAction(segment, expected, isChildProfile,
                activeDuelConfig != null || activePrivateMatch != null, isQueueing,
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) &&
            observedHubOwner == expected && settings.practicePresentation.value === frame &&
            hubPresentation === frame && frame.allows(expected) &&
            observedMountedWitness === physical && userData.currentLearnStoreWitness() === physical
        archiveRequest = request
        archiveStatus = HallArchiveStatus.LOADING
        try {
            if (!current()) return
            val receipt = userData.captureLearnOwnerReceipt(expected)
            if (receipt == null || !current() || receipt.mountedStore.witness !== physical ||
                !receipt.settingsAttachment.isCurrent.value ||
                !userData.isCurrentAdMount(receipt, frame, physical)) {
                if (current()) archiveStatus = HallArchiveStatus.UNAVAILABLE
                return
            }
            fun physicalCurrent() = current() && receipt.settingsAttachment.isCurrent.value &&
                userData.isCurrentAdMount(receipt, frame, physical)
            var accepted = false
            val admitted = userData.withCurrentLearnOwnerReceipt(receipt) { accepted = current() }
            val archive = if (admitted && accepted && physicalCurrent()) {
                fetchPublicChampionsArchive { physicalCurrent() }
            } else null
            if (current()) {
                if (archive != null && physicalCurrent() && archive.follows(lastHallArchive)) {
                    lastHallArchive = archive
                    archiveStatus = HallArchiveStatus.CONFIRMED
                } else archiveStatus = HallArchiveStatus.UNAVAILABLE
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (current()) archiveStatus = HallArchiveStatus.UNAVAILABLE
        } finally {
            if (archiveRequest === request) {
                if (archiveStatus == HallArchiveStatus.LOADING) archiveStatus = HallArchiveStatus.UNAVAILABLE
                archiveRequest = null
            }
        }
    }

    // One fetch per current mounted Championship visit, never on timers or match ticks.
    LaunchedEffect(segment, renderedVisit, hallOwner, renderedPublicFrame, renderedMountedWitness, hallLifecycleState) {
        val owner = hallOwner ?: return@LaunchedEffect
        if (segment == DuelsSegment.CHAMPIONSHIP && renderedMountedWitness != null &&
            hallLifecycleState.isAtLeast(Lifecycle.State.RESUMED) && archiveStatus == HallArchiveStatus.NOT_CHECKED) {
            loadStaticHall(owner, renderedPublicFrame, renderedVisit, renderedMountedWitness)
        }
    }

    fun openPublicHall(expected: PracticeOwnership, frame: com.shohlabs.langlearn.data.settings.PracticePresentation,
                       expectedVisit: Any, witness: Any?) {
        val physical = witness ?: return
        if (hallOpening != null) return
        val request = Any()
        fun current(): Boolean = hubVisit.token === expectedVisit && hallOpening === request &&
            permitsPublicHallAction(segment, expected, isChildProfile,
                activeDuelConfig != null || activePrivateMatch != null, isQueueing,
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) &&
            observedHubOwner == expected && settings.practicePresentation.value === frame &&
            hubPresentation === frame && frame.allows(expected) &&
            observedMountedWitness === physical && userData.currentLearnStoreWitness() === physical

        hallOpening = request
        scope.launch {
            try {
                if (!current()) return@launch
                val receipt = userData.captureLearnOwnerReceipt(expected)
                if (receipt == null || !current() || receipt.mountedStore.witness !== physical ||
                    !receipt.settingsAttachment.isCurrent.value ||
                    !userData.isCurrentAdMount(receipt, frame, physical)) {
                    if (current()) Toast.makeText(context, R.string.duels_public_hall_unavailable, Toast.LENGTH_SHORT).show()
                    return@launch
                }
                var accepted = false
                val admitted = userData.withCurrentLearnOwnerReceipt(receipt) { accepted = current() }
                if (admitted && accepted && current() && receipt.settingsAttachment.isCurrent.value &&
                    userData.isCurrentAdMount(receipt, frame, physical)) {
                    // Public Hall owns revision/row validation. No identity payload.
                    uriHandler.openUri(PUBLIC_CHAMPIONS_HALL_URL)
                } else if (current()) {
                    Toast.makeText(context, R.string.duels_public_hall_unavailable, Toast.LENGTH_SHORT).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (current()) Toast.makeText(context, R.string.duels_public_hall_unavailable, Toast.LENGTH_SHORT).show()
            } finally {
                if (hallOpening === request) hallOpening = null
            }
        }
    }

    LaunchedEffect(isChildProfile) {
        if (isChildProfile && segment != DuelsSegment.CHAIN) selectSegment(DuelsSegment.CHAIN)
    }

    // Legacy links are not an authenticated explicit acceptance or an original
    // mounted receipt. Consume locally only; the separate canonical private
    // invitation flow owns its own admission and is unchanged.
    LaunchedEffect(initialInviteCode, isChildProfile) {
        if (initialInviteCode.isNotBlank() && !isChildProfile) {
            onConsumeInviteCode()
            Toast.makeText(context, R.string.duels_online_unavailable_try_bot, Toast.LENGTH_SHORT).show()
        }
    }

    // Route/background loss retires the local presentation. Do not issue
    // a cleanup request with an old owner after unmount; keep exact unknown lease.
    LaunchedEffect(renderedVisit, hallOwner, segment, renderedMountedWitness, queueAttachmentLive, recoveryAttachmentLive) {
        val recovery = mountedRecovery
        val recoveryVisit = mountedRecoveryVisit
        val recoveryAttempt = mountedRecoveryAttempt
        if (recovery != null && recoveryVisit != null && recoveryAttempt != null) {
            val recoveryOwner = rankedQueueLeases.current(recovery)?.owner
            val original = mountedRecoveryOrigin
            if (recoveryOwner == null || original == null || !originPhysicalCurrent(original) ||
                !queueAdmits(recoveryOwner, recoveryVisit)) {
                if (mountedRecovery == recovery && mountedRecoveryVisit === recoveryVisit &&
                    mountedRecoveryAttempt === recoveryAttempt) {
                    rankedQueueLeases.unknown(recovery, recoveryAttempt, RankedQueueLeaseBook.Phase.RECOVERING)
                    mountedRecovery = null
                    mountedRecoveryVisit = null
                    mountedRecoveryAttempt = null
                    mountedRecoveryOrigin = null
                }
            }
        }
        val key = mountedQueue ?: return@LaunchedEffect
        val owner = rankedQueueLeases.current(key)?.owner
        val visit = mountedQueueVisit ?: return@LaunchedEffect
        val attempt = mountedQueueAttempt ?: return@LaunchedEffect
        val original = mountedQueueOrigin
        if (owner == null || original == null || !originPhysicalCurrent(original) || !queueAdmits(owner, visit)) {
            retireMountedQueue(key, visit, attempt, RankedQueueLeaseBook.Phase.STARTING,
                RankedQueueLeaseBook.Phase.WAITING, RankedQueueLeaseBook.Phase.CANCELLING)
            finishLocalQueue(key, visit, attempt)
        }
    }

    LaunchedEffect(mountedQueue) {
        val key = mountedQueue ?: return@LaunchedEffect
        val visit = mountedQueueVisit ?: return@LaunchedEffect
        val searchAttempt = mountedQueueAttempt ?: return@LaunchedEffect
        val original = mountedQueueOrigin ?: return@LaunchedEffect
        while (ownsMountedQueue(key, visit, searchAttempt) &&
            rankedQueueLeases.owns(key, searchAttempt, RankedQueueLeaseBook.Phase.STARTING, RankedQueueLeaseBook.Phase.WAITING)) {
            val lease = rankedQueueLeases.current(key) ?: return@LaunchedEffect
            val now = SystemClock.elapsedRealtime()
            queueWaitSeconds = ((now - lease.startMs) / 1_000L).toInt().coerceIn(0, 60)
            if (rankedQueueLeases.remaining(key, now) == 0L) {
                if (queueAdmits(lease.owner, visit) && ownsMountedQueue(key, visit, searchAttempt) &&
                    originPhysicalCurrent(original)) {
                    val cancelAttempt = rankedQueueLeases.beginCancel(key, searchAttempt)
                    if (cancelAttempt != null) {
                        mountedQueueAttempt = cancelAttempt
                        val admits = { queueAdmits(lease.owner, visit) && ownsMountedQueue(key, visit, cancelAttempt) &&
                            originPhysicalCurrent(original) }
                        try {
                            sendReservedCancel(key, visit, cancelAttempt, admits)
                            if (admits()) Toast.makeText(context, R.string.duels_online_unavailable_try_bot, Toast.LENGTH_SHORT).show()
                        } finally {
                            retireMountedQueue(key, visit, cancelAttempt, RankedQueueLeaseBook.Phase.CANCELLING)
                            finishLocalQueue(key, visit, cancelAttempt)
                        }
                    }
                } else {
                    retireMountedQueue(key, visit, searchAttempt, RankedQueueLeaseBook.Phase.STARTING,
                        RankedQueueLeaseBook.Phase.WAITING)
                    finishLocalQueue(key, visit, searchAttempt)
                }
                // Exact synchronous reservation is unique; an explicit Stop or
                // prior fallback cancel owns its own token and bounded reply.
                return@LaunchedEffect
            }
            delay(500L)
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

    val openingDuel = activeDuelConfig
    if (openingDuel != null) {
        val originalLaunch = activePublicLaunch
        DuelMatchScreen(
            config = openingDuel,
            engine = duelEngine,
            dictionary = dictionary,
            userData = userData,
            settings = settings,
            onOpenEntry = onOpenEntry,
            onBack = { setActiveDuel(null) },
            modifier = modifier,
            onlineEvents = publicDuelEvents,
            originalOnlineLaunch = originalLaunch,
            originalOnlineLaunchCurrent = { launch ->
                activePublicLaunch === launch && activeDuelConfig === launch.config &&
                    hubVisit.token === launch.routeVisit && segment == DuelsSegment.CHAIN &&
                    !isQueueing && activePrivateMatch == null && originSignalsCurrent(launch.origin)
            },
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

                        // Primary: local Practice with Bot (100% offline, available for all including Child Mode)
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
                                    Button(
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

                        // Ranked search only through actual paired queue/event providers.
                        if (!isChildProfile) {
                            item(key = "call_for_challenge") {
                                AppCard {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            Text(stringResource(R.string.duels_call_for_challenge), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        }
                                        val rankedReady = permitsRankedHubStart(rankedQueueService != null,
                                            publicDuelEvents != null, renderedPublicOrigin != null)
                                        Text(
                                            text = if (rankedReady || isQueueing)
                                                stringResource(R.string.duels_call_for_challenge_desc, selectedTurnSec)
                                            else stringResource(R.string.duels_online_unavailable_try_bot),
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
                                                    onClick = { stopLiveSearch(practice = false) },
                                                    modifier = Modifier.weight(1f),
                                                ) { Text(stringResource(R.string.cancel)) }
                                                if (queueWaitSeconds >= 10) {
                                                    Button(
                                                        onClick = { stopLiveSearch(practice = true) },
                                                        modifier = Modifier.weight(1f),
                                                    ) { Text(stringResource(R.string.duels_practice_with_bot)) }
                                                }
                                            }
                                        } else if (rankedReady) {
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

                        // Challenge a Friend (link-only, no invite code entry)
                        if (!isChildProfile && privateCallService == null && invitation == null) {
                            item(key = "friend_challenge") {
                                AppCard {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Filled.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            Text(stringResource(R.string.duels_challenge_friend), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        }
                                        Text(
                                            text = stringResource(R.string.duels_online_unavailable_try_bot),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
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
                                            onClick = { refreshMatches(adultOwner, renderedVisit) },
                                            enabled = !isQueueing && matchesStatus != ExplicitMatchesStatus.CHECKING,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(stringResource(R.string.duels_check_online_matches))
                                        }
                                        if (matchesStatus == ExplicitMatchesStatus.UNCONFIRMED) {
                                            Text(stringResource(R.string.duels_online_matches_unconfirmed),
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                            // No owner-qualified remote history provider is wired.
                            // Do not retain or show the old list/turn projection.
                        } else {
                            item(key = "child_notice") {
                                AppCard {
                                    Text(
                                        text = stringResource(R.string.duels_child_local_only),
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
                                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(stringResource(R.string.duels_championship_title),
                                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text(stringResource(R.string.duels_championship_online_held),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }

                        if (hallOwner != null) {
                            item(key = "public_champions_hall") {
                                AppCard {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(stringResource(R.string.duels_champions_list_title),
                                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        when (archiveStatus) {
                                            HallArchiveStatus.LOADING -> CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                            HallArchiveStatus.CONFIRMED -> {
                                                val weeks = lastHallArchive?.sortedWeeks
                                                if (weeks == null) {
                                                    Text(stringResource(R.string.duels_hall_archive_unavailable))
                                                } else if (weeks.isEmpty()) {
                                                    Text(stringResource(R.string.duels_champions_empty))
                                                } else weeks.forEach { week ->
                                                    Text(week.week, style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.Bold)
                                                    week.winners.forEachIndexed { index, alias ->
                                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            Text(alias, modifier = Modifier.weight(1f),
                                                                style = MaterialTheme.typography.bodyMedium)
                                                            Text(stringResource(when (index) {
                                                                0 -> R.string.duels_place_gold
                                                                1 -> R.string.duels_place_silver
                                                                else -> R.string.duels_place_bronze
                                                            }), style = MaterialTheme.typography.labelMedium)
                                                        }
                                                    }
                                                }
                                            }
                                            else -> Text(stringResource(R.string.duels_hall_archive_unavailable),
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                        OutlinedButton(
                                            onClick = { scope.launch { loadStaticHall(hallOwner, renderedPublicFrame, renderedVisit, renderedMountedWitness) } },
                                            enabled = archiveRequest == null && renderedMountedWitness != null && !isQueueing,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) { Text(stringResource(R.string.duels_hall_refresh)) }
                                        Text(stringResource(R.string.duels_hall_web_only),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        OutlinedButton(
                                            onClick = { openPublicHall(hallOwner, renderedPublicFrame, renderedVisit, renderedMountedWitness) },
                                            enabled = hallOpening == null && renderedMountedWitness != null && !isQueueing,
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
                                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(stringResource(R.string.duels_segment_leagues),
                                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text(stringResource(R.string.duels_leagues_online_held),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
