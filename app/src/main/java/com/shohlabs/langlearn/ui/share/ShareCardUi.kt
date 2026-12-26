package com.shohlabs.langlearn.ui.share

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Looper
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Share
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import com.shohlabs.langlearn.ui.responsive.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.TajikDictionaryApp
import com.shohlabs.langlearn.core.AppLinks
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.ChallengeCodeResult
import com.shohlabs.langlearn.domain.model.GamificationSummary
import com.shohlabs.langlearn.domain.model.PlacementResult
import com.shohlabs.langlearn.domain.model.WeeklyChallengeEngine
import com.shohlabs.langlearn.domain.model.WeeklyMedal
import com.shohlabs.langlearn.domain.model.WeeklyScore
import com.shohlabs.langlearn.domain.model.WeeklyTheme
import com.shohlabs.langlearn.domain.model.WeeklyWeek
import java.util.Locale
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color as ComposeColor

// MARK: localized helpers shared with WeeklyHub

fun WeeklyTheme.localizedTitle(context: Context): String = when (this) {
    WeeklyTheme.CORE -> context.getString(R.string.weekly_theme_core)
    WeeklyTheme.FOOD -> context.getString(R.string.topic_food)
    WeeklyTheme.VERBS -> context.getString(R.string.topic_verbs)
    WeeklyTheme.TRAVEL -> context.getString(R.string.topic_travel)
    WeeklyTheme.FAMILY -> context.getString(R.string.topic_family)
    WeeklyTheme.HOME -> context.getString(R.string.topic_home)
    WeeklyTheme.NATURE -> context.getString(R.string.topic_nature)
    WeeklyTheme.TIME -> context.getString(R.string.topic_time)
    WeeklyTheme.ANIMALS -> context.getString(R.string.topic_animals)
    WeeklyTheme.BODY -> context.getString(R.string.topic_body)
    WeeklyTheme.EDUCATION -> context.getString(R.string.topic_education)
    WeeklyTheme.ADJECTIVES -> context.getString(R.string.topic_adjectives)
}

fun WeeklyMedal.localizedTitle(context: Context): String = when (this) {
    WeeklyMedal.NONE -> context.getString(R.string.weekly_medal_none)
    WeeklyMedal.BRONZE -> context.getString(R.string.weekly_medal_bronze)
    WeeklyMedal.SILVER -> context.getString(R.string.weekly_medal_silver)
    WeeklyMedal.GOLD -> context.getString(R.string.weekly_medal_gold)
    WeeklyMedal.DIAMOND -> context.getString(R.string.weekly_medal_diamond)
}

// MARK: card builders (same cards, stats and order as iOS `ShareCardContent`)

object ShareCardsContent {
    // Retain the legacy parameter for source compatibility, but a round is not a CEFR test.
    @Suppress("UNUSED_PARAMETER")
    fun round(
        context: Context,
        xp: Int,
        accuracy: Int,
        newWords: Int,
        streakDays: Int,
        cefr: String,
        identity: ShareIdentity? = null,
    ): ShareCardContent {
        val stats = buildList {
            add(ShareStat("+$xp", "XP"))
            add(ShareStat("$accuracy%", context.getString(R.string.share_stat_accuracy)))
            if (newWords > 0) add(ShareStat("$newWords", context.getString(R.string.share_stat_new_words)))
            if (streakDays > 0) add(ShareStat("$streakDays", context.getString(R.string.share_stat_streak)))
        }
        return ShareCardContent(
            symbol = Icons.Filled.EmojiEvents,
            headline = context.getString(R.string.share_headline_round),
            subtitle = null,
            stats = stats,
            badge = context.getString(R.string.share_badge_round),
            identity = identity,
            footerPills = ShareCardContent.defaultFooterPills(context),
            appTitle = context.getString(R.string.app_name),
            brandSubtitle = context.getString(R.string.share_brand_subtitle),
            defaultQrDownloadLabel = context.getString(R.string.share_qr_download),
            defaultQrChallengeLabel = context.getString(R.string.share_qr_challenge),
        )
    }

    fun placement(
        context: Context,
        result: PlacementResult,
        levelTitle: String,
        identity: ShareIdentity? = null,
    ) = ShareCardContent(
        symbol = Icons.Filled.School,
        headline = context.getString(R.string.share_headline_level, result.cefrLevel.code),
        subtitle = levelTitle,
        stats = listOf(
            ShareStat("~${result.estimatedKnownWords}", context.getString(R.string.share_stat_known_words)),
            ShareStat(
                String.format(Locale.US, "%.0f%%", result.textRecognitionPercent),
                context.getString(R.string.share_stat_recognition),
            ),
            ShareStat("${result.correctCount}/${result.totalCount}", context.getString(R.string.share_stat_score)),
        ),
        badge = context.getString(R.string.share_badge_placement),
        identity = identity,
        footerPills = ShareCardContent.defaultFooterPills(context),
        appTitle = context.getString(R.string.app_name),
        brandSubtitle = context.getString(R.string.share_brand_subtitle),
        defaultQrDownloadLabel = context.getString(R.string.share_qr_download),
        defaultQrChallengeLabel = context.getString(R.string.share_qr_challenge),
    )

    // Progress summarizes recorded practice; an inferred level title is not verified proficiency.
    @Suppress("UNUSED_PARAMETER")
    fun progress(
        context: Context,
        summary: GamificationSummary,
        levelTitle: String,
        identity: ShareIdentity? = null,
    ) = ShareCardContent(
        symbol = Icons.Filled.LocalFireDepartment,
        headline = if (summary.currentStreakDays > 0) {
            context.getString(R.string.share_headline_streak, summary.currentStreakDays)
        } else {
            context.getString(R.string.progress_title)
        },
        subtitle = null,
        stats = listOf(
            ShareStat("${summary.totalXp}", "XP"),
            ShareStat("${summary.masteredCount}", context.getString(R.string.share_stat_mastered)),
            ShareStat("${summary.activeDaysCount}", context.getString(R.string.analytics_active_days)),
            ShareStat("${summary.currentStreakDays}", context.getString(R.string.share_stat_streak)),
        ),
        badge = context.getString(R.string.share_badge_progress),
        identity = identity,
        footerPills = ShareCardContent.defaultFooterPills(context),
        appTitle = context.getString(R.string.app_name),
        brandSubtitle = context.getString(R.string.share_brand_subtitle),
        defaultQrDownloadLabel = context.getString(R.string.share_qr_download),
        defaultQrChallengeLabel = context.getString(R.string.share_qr_challenge),
    )

    fun badge(
        context: Context,
        icon: ImageVector,
        title: String,
        subtitle: String,
        summary: GamificationSummary,
        identity: ShareIdentity? = null,
    ) = ShareCardContent(
        symbol = icon,
        headline = context.getString(R.string.share_headline_badge),
        subtitle = "$title — $subtitle",
        stats = listOf(
            ShareStat("${summary.totalXp}", "XP"),
            ShareStat("${summary.longestStreakDays}", context.getString(R.string.share_stat_best_streak)),
        ),
        badge = context.getString(R.string.share_badge_achievement),
        identity = identity,
        footerPills = ShareCardContent.defaultFooterPills(context),
        appTitle = context.getString(R.string.app_name),
        brandSubtitle = context.getString(R.string.share_brand_subtitle),
        defaultQrDownloadLabel = context.getString(R.string.share_qr_download),
        defaultQrChallengeLabel = context.getString(R.string.share_qr_challenge),
    )

    fun weekly(
        context: Context,
        week: WeeklyWeek,
        score: WeeklyScore,
        attemptNumber: Int,
        maxAttempts: Int,
        code: String? = null,
        identity: ShareIdentity? = null,
    ): ShareCardContent {
        val themeTitle = week.theme.localizedTitle(context)
        val medalTitle = score.medal.localizedTitle(context)
        val weekBadge = "${context.getString(R.string.weekly_challenge_title)} · ${context.getString(R.string.weekly_challenge_week_badge, week.index)}"
        val validCode = code?.takeIf { it.isNotBlank() }
        return ShareCardContent(
            symbol = Icons.Filled.EmojiEvents,
            headline = medalTitle,
            subtitle = "$themeTitle · ${score.score}/1000",
            stats = listOf(
                ShareStat("${score.score}", context.getString(R.string.share_stat_score)),
                ShareStat("${score.accuracy}%", context.getString(R.string.share_stat_accuracy)),
                ShareStat("${score.wordPoints.size}", context.getString(R.string.weekly_stat_words)),
                ShareStat("$attemptNumber/$maxAttempts", context.getString(R.string.weekly_stat_attempt)),
            ),
            badge = weekBadge,
            identity = identity,
            footerPills = ShareCardContent.defaultFooterPills(context),
            qrLabel = if (validCode != null) context.getString(R.string.share_qr_challenge) else null,
            shareUrl = if (validCode != null) AppLinks.challengeUrl(validCode) else AppLinks.downloadUrl(),
            code = validCode,
            appTitle = context.getString(R.string.app_name),
            brandSubtitle = context.getString(R.string.share_brand_subtitle),
            defaultQrDownloadLabel = context.getString(R.string.share_qr_download),
            defaultQrChallengeLabel = context.getString(R.string.share_qr_challenge),
        )
    }

    fun wordSpotlight(
        context: Context,
        spotlight: WordSpotlight,
        badgeLabel: String? = null,
        identity: ShareIdentity? = null,
    ): ShareCardContent = ShareCardContent(
        symbol = Icons.AutoMirrored.Filled.MenuBook,
        headline = spotlight.headword,
        subtitle = spotlight.translations.firstOrNull(),
        stats = emptyList(),
        badge = badgeLabel ?: context.getString(R.string.share_spotlight_subtitle),
        identity = identity,
        footerPills = ShareCardContent.defaultFooterPills(context),
        spotlight = spotlight,
        appTitle = context.getString(R.string.app_name),
        brandSubtitle = context.getString(R.string.share_brand_subtitle),
        defaultQrDownloadLabel = context.getString(R.string.share_qr_download),
        defaultQrChallengeLabel = context.getString(R.string.share_qr_challenge),
    )

    fun podium(
        context: Context,
        week: WeeklyWeek,
        entries: List<PodiumEntry>,
        summaryLine: String?,
        code: String? = null,
        identity: ShareIdentity? = null,
    ): ShareCardContent {
        val validCode = code?.takeIf { it.isNotBlank() }
        return ShareCardContent(
            symbol = Icons.Filled.EmojiEvents,
            headline = week.theme.localizedTitle(context),
            subtitle = summaryLine,
            stats = emptyList(),
            badge = "${context.getString(R.string.weekly_leaderboard)} · ${week.key}",
            identity = identity,
            footerPills = ShareCardContent.defaultFooterPills(context),
            qrLabel = if (validCode != null) context.getString(R.string.share_qr_challenge) else null,
            shareUrl = if (validCode != null) AppLinks.challengeUrl(validCode) else AppLinks.downloadUrl(),
            code = validCode,
            podium = entries,
            appTitle = context.getString(R.string.app_name),
            brandSubtitle = context.getString(R.string.share_brand_subtitle),
            defaultQrDownloadLabel = context.getString(R.string.share_qr_download),
            defaultQrChallengeLabel = context.getString(R.string.share_qr_challenge),
        )
    }

    fun duelResult(
        context: Context,
        won: Boolean?,
        endReason: String,
        opponentLabel: String,
        language: String,
        turnSeconds: Int,
        totalWords: Int,
        longestWord: String,
        myWordsCount: Int,
        identity: ShareIdentity? = null,
        usesChessBank: Boolean = false,
    ): ShareCardContent {
        val headline = when (won) {
            true -> context.getString(R.string.duel_share_victory)
            false -> context.getString(R.string.duel_share_finished)
            null -> if (endReason == "peer_dispute") {
                context.getString(R.string.duel_share_voided)
            } else {
                context.getString(R.string.duel_share_draw)
            }
        }
        val subtitle = context.getString(
            if (usesChessBank) R.string.share_chess_duel_subtitle else R.string.share_duel_subtitle,
            opponentLabel,
            turnSeconds,
            language.uppercase(Locale.ROOT),
        )
        val stats = listOf(
            ShareStat("$totalWords", context.getString(R.string.duel_share_words_chained)),
            ShareStat(longestWord.ifBlank { "—" }, context.getString(R.string.duel_share_longest_word)),
            ShareStat("$myWordsCount", context.getString(R.string.duel_share_my_words)),
            ShareStat("${turnSeconds}s", context.getString(if (usesChessBank) R.string.duel_share_time_per_player else R.string.duel_share_turn_time)),
        )
        return ShareCardContent(
            symbol = Icons.Filled.EmojiEvents,
            headline = headline,
            subtitle = subtitle,
            stats = stats,
            badge = context.getString(if (usesChessBank) R.string.share_chess_duel_badge else R.string.share_duel_badge, turnSeconds),
            identity = identity,
            footerPills = ShareCardContent.defaultFooterPills(context),
            qrLabel = context.getString(R.string.share_qr_download),
            shareUrl = AppLinks.downloadUrl(),
            appTitle = context.getString(R.string.app_name),
            brandSubtitle = context.getString(R.string.share_brand_subtitle),
            tagline = context.getString(R.string.share_duel_tagline),
            defaultQrDownloadLabel = context.getString(R.string.share_qr_download),
            defaultQrChallengeLabel = context.getString(R.string.share_qr_challenge),
        )
    }
}

// MARK: buttons + preview dialog (the card is rendered only after a tap, never in lists)

// A rendered share control is bound once to its learner and presentation frame.
// The default/fallback profile is not permission to export a payload. A child
// path is intentionally unavailable here; no parent authorization is wired.
internal data class ShareCardLease(
    val owner: PracticeOwnership,
    val frame: PracticePresentation,
) {
    fun admits(observed: PracticeOwnership?, currentFrame: PracticePresentation): Boolean =
        owner.admitsAdultFeature && observed == owner &&
            currentFrame === frame && frame.allows(owner)
}

// A foreground grant is intentionally a fresh identity every time RESUMED
// is left. Even if the same learner returns, old asynchronous requests cannot
// revive a sheet or launch a chooser after Activity/navigation pause.
internal class ShareForegroundSession(private val isActuallyResumed: () -> Boolean) {
    private var grant by mutableStateOf<Any?>(null)

    fun refresh() {
        if (isActuallyResumed()) {
            if (grant == null) grant = Any()
        } else revoke()
    }

    fun onLifecycleEvent(event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> revoke()
            else -> refresh()
        }
    }

    fun revoke() { grant = null }

    fun capture(): Any? = grant?.takeIf { isActuallyResumed() }

    fun admits(expected: Any): Boolean = capture() === expected
}

internal class ShareActionReceipt(
    val lease: ShareCardLease,
    val foregroundGrant: Any,
)

internal class ShareCardPresentation(
    val receipt: ShareActionReceipt,
    val content: ShareCardContent,
    // Owned snapshots retain their original synchronous source admission.
    // Generic share callers use existing owner/foreground-only behavior.
    val sourceCurrent: () -> Boolean = { true },
) {
    val lease: ShareCardLease get() = receipt.lease
}

// Bound to the first settled render. Never rebind an old screen's card to a
// replacement learner or a different activation of the same numeric/profile ID.
internal class ShareCardGate(
    private val settings: SettingsRepository?,
    private val scope: CoroutineScope,
    private val foreground: ShareForegroundSession,
) {
    private var bound by mutableStateOf<ShareCardLease?>(null)
    private var observed by mutableStateOf<PracticeOwnership?>(null)
    private var alive by mutableStateOf(true)
    var presentation by mutableStateOf<ShareCardPresentation?>(null)
        private set

    fun observe(owner: PracticeOwnership?, frame: PracticePresentation?) {
        if (!alive) return
        observed = owner
        if (bound == null && owner != null && frame != null &&
            frame === settings?.practicePresentation?.value && frame.allows(owner)) {
            bound = ShareCardLease(owner, frame)
        }
        if (bound?.let { !currentOwner(it) } == true) {
            // Once a mounted origin loses authority, it must never become
            // live again (including a Child → Adult or A → B → A transition).
            close()
        }
    }

    private fun currentOwner(lease: ShareCardLease): Boolean =
        alive && bound === lease &&
            settings?.practicePresentation?.value?.let { lease.admits(observed, it) } == true

    // Check actual lifecycle state at the tap and again at the synchronous
    // dispatch boundary. Composition state is only for presentation.
    val canPresent: Boolean get() = bound?.let(::currentOwner) == true && foreground.capture() != null

    fun isCurrent(expected: ShareCardPresentation): Boolean =
        presentation === expected && isCurrentAction(expected.receipt) && admitsSource(expected.sourceCurrent)

    private fun admitsSource(current: () -> Boolean): Boolean =
        try { current() } catch (_: Exception) { false }

    fun canPresentOwned(owner: PracticeOwnership, current: () -> Boolean): Boolean =
        bound?.let { it.owner == owner && currentOwner(it) } == true &&
            foreground.capture() != null && admitsSource(current)

    // For an already-admitted owner-scoped repository export, the caller
    // holds the repository/Settings fence. Do not re-enter that fence here.
    fun captureAction(owner: PracticeOwnership? = null): ShareActionReceipt? {
        val lease = bound?.takeIf { currentOwner(it) && (owner == null || it.owner == owner) } ?: return null
        val grant = foreground.capture() ?: return null
        return ShareActionReceipt(lease, grant)
    }

    fun isCurrentAction(expected: ShareActionReceipt): Boolean =
        currentOwner(expected.lease) && foreground.admits(expected.foregroundGrant)

    fun refreshForeground() {
        if (!alive) return
        foreground.refresh()
        if (foreground.capture() == null) presentation = null
    }

    fun onLifecycleEvent(event: Lifecycle.Event) {
        if (!alive) return
        foreground.onLifecycleEvent(event)
        if (foreground.capture() == null) presentation = null
    }

    fun revokeForeground() {
        foreground.revoke()
        presentation = null
    }

    fun performAction(action: () -> Unit) {
        val expected = captureAction() ?: return
        val repository = settings ?: return
        scope.launch {
            repository.withCurrentGeneralLearningOwnership(expected.lease.owner) {
                if (isCurrentAction(expected)) action()
            }
        }
    }

    fun present(build: () -> ShareCardContent) {
        val expected = captureAction() ?: return
        val repository = settings ?: return
        scope.launch {
            repository.withCurrentGeneralLearningOwnership(expected.lease.owner) {
                if (isCurrentAction(expected) && presentation == null) {
                    val content = build()
                    if (isCurrentAction(expected)) presentation = ShareCardPresentation(expected, content)
                }
            }
        }
    }

    /** An owner-scoped payload cannot be bound to an ambient successor owner. */
    fun presentOwned(owner: PracticeOwnership, current: () -> Boolean, build: () -> ShareCardContent) {
        if (!canPresentOwned(owner, current)) return
        val expected = captureAction(owner) ?: return
        val repository = settings ?: return
        // A source invalidated while its preview was visible cannot block a new
        // explicitly requested share. Never revive the old presentation.
        presentation?.let { if (!isCurrent(it)) presentation = null }
        scope.launch {
            repository.withCurrentGeneralLearningOwnership(owner) {
                if (isCurrentAction(expected) && admitsSource(current) && presentation == null) {
                    val content = build()
                    if (isCurrentAction(expected) && admitsSource(current))
                        presentation = ShareCardPresentation(expected, content, current)
                }
            }
        }
    }

    fun perform(expected: ShareCardPresentation, action: () -> Unit) {
        val repository = settings ?: return
        if (!isCurrent(expected)) return
        scope.launch {
            repository.withCurrentGeneralLearningOwnership(expected.lease.owner) {
                // Recheck the exact sheet and frame immediately before the actual
                // synchronous clipboard / native chooser action, not at render time.
                if (isCurrent(expected)) action()
            }
        }
    }

    /** Re-admit after asynchronous preparation without holding the owner lock during IO. */
    suspend fun performPrepared(expected: ShareCardPresentation, action: () -> Unit) {
        val repository = settings ?: return
        if (!isCurrent(expected)) return
        repository.withCurrentGeneralLearningOwnership(expected.lease.owner) {
            if (isCurrent(expected)) action()
        }
    }

    fun dismiss(expected: ShareCardPresentation) {
        if (presentation === expected) presentation = null
    }

    fun close() {
        alive = false
        revokeForeground()
    }
}

private fun findShareActivity(context: Context): Activity? {
    var cursor = context
    // Require a real, current Activity even through a themed context. A
    // malformed wrapper or application-only context must fail closed.
    repeat(16) {
        if (cursor is Activity) return cursor as Activity
        val wrapper = cursor as? ContextWrapper ?: return null
        val next = wrapper.baseContext
        if (next === cursor) return null
        cursor = next
    }
    return null
}

@Composable
internal fun rememberShareCardGate(): ShareCardGate {
    val context = LocalContext.current
    val settings = remember(context) { (context.applicationContext as? TajikDictionaryApp)?.container?.settings }
    val owner by settings?.generalLearningOwnership?.collectAsState(initial = null)
        ?: remember { mutableStateOf<PracticeOwnership?>(null) }
    val frame = settings?.practicePresentation?.collectAsState()?.value
    val scope = rememberCoroutineScope()
    val activity = remember(context) { findShareActivity(context) }
    val activityOwner = activity as? LifecycleOwner
    val mountedOwner = LocalLifecycleOwner.current
    val gate = remember(settings, scope, activity, mountedOwner) {
        ShareCardGate(settings, scope, ShareForegroundSession {
            Looper.myLooper() === Looper.getMainLooper() &&
                activity != null && !activity.isFinishing && !activity.isDestroyed &&
                activityOwner?.lifecycle?.currentState == Lifecycle.State.RESUMED &&
                mountedOwner.lifecycle.currentState == Lifecycle.State.RESUMED
        })
    }
    SideEffect { gate.observe(owner, frame) }
    DisposableEffect(gate, activityOwner, mountedOwner) {
        val observer = LifecycleEventObserver { _, event -> gate.onLifecycleEvent(event) }
        activityOwner?.lifecycle?.addObserver(observer)
        if (mountedOwner !== activityOwner) mountedOwner.lifecycle.addObserver(observer)
        gate.refreshForeground()
        onDispose {
            gate.close()
            activityOwner?.lifecycle?.removeObserver(observer)
            if (mountedOwner !== activityOwner) mountedOwner.lifecycle.removeObserver(observer)
        }
    }
    return gate
}

@Composable
internal fun ShareCardGate.Preview() {
    presentation?.let { expected ->
        if (isCurrent(expected)) ShareCardDialog(expected, this, onDismiss = { dismiss(expected) })
    }
}

/** Full-width high-contrast "Share result" button; [content] is built when tapped. */
@Composable
fun ShareCardButton(
    content: (Context) -> ShareCardContent,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    val context = LocalContext.current
    val gate = rememberShareCardGate()
    if (!gate.canPresent) return
    FilledTonalButton(
        onClick = { gate.present { content(context) } },
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.primary,
        ),
    ) {
        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label ?: stringResource(R.string.share_action), fontWeight = FontWeight.Bold)
    }
    gate.Preview()
}

/** High-contrast Share pill/circle button (streak card, toolbar, unlocked achievements). */
@Composable
fun ShareCardIconButton(
    content: (Context) -> ShareCardContent,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    val context = LocalContext.current
    val gate = rememberShareCardGate()
    if (!gate.canPresent) return
    ShareCardIconButtonSurface(modifier, showLabel) { gate.present { content(context) } }
    gate.Preview()
}

/** Source-bound overload for actual owned repository-derived content. */
@Composable
internal fun ShareCardIconButton(
    expectedOwner: PracticeOwnership,
    sourceCurrent: () -> Boolean,
    content: (Context) -> ShareCardContent,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    val context = LocalContext.current
    val gate = rememberShareCardGate()
    if (!gate.canPresentOwned(expectedOwner, sourceCurrent)) return
    ShareCardIconButtonSurface(modifier, showLabel) {
        gate.presentOwned(expectedOwner, sourceCurrent) { content(context) }
    }
    gate.Preview()
}

@Composable
private fun ShareCardIconButtonSurface(
    modifier: Modifier,
    showLabel: Boolean,
    onClick: () -> Unit,
) {
    if (showLabel) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.primary,
            modifier = modifier,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    Icons.Filled.Share,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    stringResource(R.string.share_button),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    } else {
        Box(
            modifier = modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Share,
                        contentDescription = stringResource(R.string.share_button),
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/** A failed render is distinct from a pending render and from cancellation. */
internal sealed interface ShareCardRenderState<out T> {
    data object Loading : ShareCardRenderState<Nothing>
    data object Failed : ShareCardRenderState<Nothing>
    data class Ready<T>(val value: T) : ShareCardRenderState<T>
}

internal suspend fun <T : Any> resolveShareCardRender(render: suspend () -> T): ShareCardRenderState<T> =
    try {
        currentCoroutineContext().ensureActive()
        val value = render()
        currentCoroutineContext().ensureActive()
        ShareCardRenderState.Ready(value)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // Rendering is optional; keep the existing sharing guarantees intact.
        currentCoroutineContext().ensureActive()
        ShareCardRenderState.Failed
    } catch (_: OutOfMemoryError) {
        // A preview allocation can fail on low-memory devices. No image was
        // published; the user can retry or close the sheet.
        currentCoroutineContext().ensureActive()
        ShareCardRenderState.Failed
    }

/** The request, exact render revision and bitmap identity must all still match. */
internal class ShareCardExportAttempt(private val renderRequest: Any, private val card: Any) {
    fun admits(
        active: ShareCardExportAttempt?,
        currentRenderRequest: Any,
        currentCard: Any?,
        presentationCurrent: Boolean,
        payloadCurrent: Boolean,
    ): Boolean = active === this && currentRenderRequest === renderRequest && currentCard === card &&
        presentationCurrent && payloadCurrent
}

/** Preview of the rendered card plus theme/format/privacy controls and Share / Copy buttons. */
@Composable
private fun ShareCardDialog(
    presentation: ShareCardPresentation,
    gate: ShareCardGate,
    onDismiss: () -> Unit,
) {
    if (!gate.isCurrent(presentation)) return
    val content = presentation.content
    val context = LocalContext.current
    val settings = remember(context) { (context.applicationContext as? TajikDictionaryApp)?.container?.settings }
    val activeProfile by settings?.activeProfile?.collectAsState(initial = null)
        ?: remember { mutableStateOf(null) }
    val storedShowName by settings?.showNameOnShareCards?.collectAsState(initial = false)
        ?: remember { mutableStateOf(false) }

    var selectedTheme by remember(content) { mutableStateOf(content.theme) }
    var selectedFormat by remember(content) { mutableStateOf(content.format) }
    var showNameOverride by remember(content, storedShowName) { mutableStateOf<Boolean?>(null) }
    var copiedJustNow by remember { mutableStateOf(false) }

    val profile = activeProfile ?: return
    val expectedOwner = presentation.lease.owner
    if (profile.id != expectedOwner.learner.profileId || profile.kind != ProfileKind.ADULT ||
        profile.createdAtMs != expectedOwner.createdAtMs) return
    val effectiveShowName = showNameOverride ?: storedShowName

    val effectiveContent = remember(content, selectedTheme, selectedFormat, activeProfile, effectiveShowName) {
        val identity = ShareIdentity(
            avatar = profile.avatar,
            name = if (effectiveShowName) profile.name else null,
        )
        val resolvedCode = content.code?.let { rawCode ->
            val decoded = WeeklyChallengeEngine.decodeCode(rawCode)
            if (decoded is ChallengeCodeResult.Success) {
                val updated = decoded.data.copy(name = if (effectiveShowName) profile.name else "")
                WeeklyChallengeEngine.encodeCode(updated)
            } else {
                null // Never forward an unrecognized code carrying unknown identity.
            }
        }
        val resolvedUrl = resolvedCode?.let { AppLinks.challengeUrl(it) } ?: AppLinks.downloadUrl()
        val resolvedPodium = content.podium?.map { entry ->
            if (entry.isMe && !effectiveShowName) {
                entry.copy(name = context.getString(R.string.profile_default_name))
            } else {
                entry
            }
        }
        content.copy(
            theme = selectedTheme,
            format = selectedFormat,
            identity = identity,
            code = resolvedCode,
            shareUrl = resolvedUrl,
            qrLabel = if (resolvedCode != null) context.getString(R.string.share_qr_challenge) else null,
            podium = resolvedPodium,
        )
    }

    val symbolPainter = rememberVectorPainter(effectiveContent.symbol)
    val cta = stringResource(R.string.share_dock_cta)
    var retryToken by remember(presentation, effectiveContent, cta) { mutableStateOf(Any()) }
    val renderRequest = remember(presentation, effectiveContent, cta, retryToken) { Any() }
    var renderState by remember(renderRequest) {
        mutableStateOf<ShareCardRenderState<Bitmap>>(ShareCardRenderState.Loading)
    }
    val currentRenderRequest by rememberUpdatedState(renderRequest)
    val card = (renderState as? ShareCardRenderState.Ready<Bitmap>)?.value
    val currentContent by rememberUpdatedState(effectiveContent)
    val currentCard by rememberUpdatedState(card)
    val currentProfile by rememberUpdatedState(profile)
    val exportScope = rememberCoroutineScope()
    var exportAttempt by remember(presentation) { mutableStateOf<ShareCardExportAttempt?>(null) }
    fun payloadIsCurrent(expected: ShareCardContent): Boolean =
        currentContent == expected && selectedTheme == expected.theme && selectedFormat == expected.format &&
            currentProfile == profile && effectiveShowName == (showNameOverride ?: storedShowName)

    LaunchedEffect(renderRequest) {
        val result = resolveShareCardRender {
            val accentTint = when (effectiveContent.theme) {
                ShareTheme.PAMIR_MIDNIGHT -> ComposeColor(0xFF6FD8AC)
                ShareTheme.EMERALD_PRIDE, ShareTheme.NAVRUZ_SUNRISE -> ComposeColor(0xFFF5C451)
            }
            val symbol = symbolPainter.rasterize(120, accentTint)
            val brand = rasterizeAppLogo(context, 128)
            withContext(Dispatchers.Default) {
                ShareCards.render(effectiveContent, cta, symbol, brand)
            }
        }
        if (currentRenderRequest === renderRequest && gate.isCurrent(presentation) &&
            payloadIsCurrent(effectiveContent)) {
            renderState = result
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val layout = com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout.current
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.share_close), maxLines = 1) }
                    Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FormatChip(
                            label = stringResource(R.string.share_format_feed),
                            selected = selectedFormat == ShareFormat.FEED,
                            onClick = { selectedFormat = ShareFormat.FEED },
                        )
                        FormatChip(
                            label = stringResource(R.string.share_format_story),
                            selected = selectedFormat == ShareFormat.STORY,
                            onClick = { selectedFormat = ShareFormat.STORY },
                        )
                    }
                }

                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .heightIn(max = if (layout.heightClass == com.shohlabs.langlearn.ui.responsive.WindowHeightClass.COMPACT) 200.dp else 360.dp)
                            .aspectRatio(
                                effectiveContent.format.width / effectiveContent.format.height.toFloat(),
                                matchHeightConstraintsFirst = selectedFormat == ShareFormat.STORY,
                            )
                            .clip(RoundedCornerShape(18.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bmp = card
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = effectiveContent.shareText(context),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else if (renderState == ShareCardRenderState.Failed) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(stringResource(R.string.share_failed))
                                OutlinedButton(
                                    onClick = {
                                        if (currentRenderRequest === renderRequest &&
                                            gate.isCurrent(presentation) && payloadIsCurrent(effectiveContent)) {
                                            retryToken = Any()
                                        }
                                    },
                                ) { Text(stringResource(R.string.search_retry)) }
                            }
                        } else {
                            CircularProgressIndicator()
                        }
                    }
                }

                // Theme picker
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ThemeChip(
                        label = stringResource(R.string.share_theme_emerald),
                        swatchA = ComposeColor(0xFF0A8A61),
                        swatchB = ComposeColor(0xFF032B1F),
                        selected = selectedTheme == ShareTheme.EMERALD_PRIDE,
                        onClick = { selectedTheme = ShareTheme.EMERALD_PRIDE },
                    )
                    ThemeChip(
                        label = stringResource(R.string.share_theme_pamir),
                        swatchA = ComposeColor(0xFF232A4D),
                        swatchB = ComposeColor(0xFF090C18),
                        selected = selectedTheme == ShareTheme.PAMIR_MIDNIGHT,
                        onClick = { selectedTheme = ShareTheme.PAMIR_MIDNIGHT },
                    )
                    ThemeChip(
                        label = stringResource(R.string.share_theme_navruz),
                        swatchA = ComposeColor(0xFFC05427),
                        swatchB = ComposeColor(0xFF2D1128),
                        selected = selectedTheme == ShareTheme.NAVRUZ_SUNRISE,
                        onClick = { selectedTheme = ShareTheme.NAVRUZ_SUNRISE },
                    )
                }

                run {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.share_show_name),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = effectiveShowName,
                            onCheckedChange = { checked ->
                                // Sheet-local preference: do not asynchronously write
                                // the newly selected profile's setting after an owner change.
                                showNameOverride = checked
                            },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val code = effectiveContent.code
                    if (code != null) {
                        OutlinedButton(
                            onClick = {
                                gate.perform(presentation) {
                                    if (gate.isCurrent(presentation) && payloadIsCurrent(effectiveContent)) {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(
                                            ClipData.newPlainText(
                                                "challenge",
                                                "${AppLinks.challengeUrl(code)} ($code)",
                                            ),
                                        )
                                        copiedJustNow = true
                                        Toast.makeText(context, R.string.share_copied, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(
                                if (copiedJustNow) Icons.Filled.Check else Icons.Filled.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(if (copiedJustNow) R.string.share_copied else R.string.share_copy_code),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Button(
                        onClick = {
                            val expectedCard = card ?: return@Button
                            if (exportAttempt != null) return@Button
                            val attempt = ShareCardExportAttempt(renderRequest, expectedCard)
                            exportAttempt = attempt
                            fun current(): Boolean = attempt.admits(
                                exportAttempt, currentRenderRequest, currentCard,
                                gate.isCurrent(presentation), payloadIsCurrent(effectiveContent),
                            )
                            val custody = SharePayloadCustody()
                            exportScope.launch {
                                try {
                                    // Start only from the exact durable owner; release
                                    // the ownership fence before blocking compression.
                                    var admitted = false
                                    gate.performPrepared(presentation) { admitted = current() }
                                    if (!admitted || !current()) return@launch
                                    try {
                                        withContext(Dispatchers.IO) {
                                            ShareCards.prepareShare(context, expectedCard, custody)
                                        }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        // Current-owner text fallback remains available.
                                    }
                                    currentCoroutineContext().ensureActive()
                                    if (current()) {
                                        gate.performPrepared(presentation) {
                                            if (current()) {
                                                ShareCards.dispatchPrepared(context, effectiveContent, custody, ::current)
                                            }
                                        }
                                    }
                                } finally {
                                    // The IO result may not be delivered on cancellation.
                                    // Custody was allocated before IO, so always retire it.
                                    withContext(NonCancellable + Dispatchers.IO) { custody.discardUnexposed() }
                                    if (exportAttempt === attempt) exportAttempt = null
                                }
                            }
                        },
                        enabled = card != null && exportAttempt == null,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        if (exportAttempt != null) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.share_button), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeChip(
    label: String,
    swatchA: ComposeColor,
    swatchB: ComposeColor,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(swatchA, swatchB)))
                        .border(1.dp, ComposeColor.White.copy(alpha = 0.7f), CircleShape),
                )
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun FormatChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

private fun rasterizeAppLogo(context: Context, px: Int): Bitmap? = runCatching {
    val drawable = androidx.core.content.ContextCompat.getDrawable(context, R.mipmap.ic_launcher) ?: return null
    val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    drawable.setBounds(0, 0, px, px)
    drawable.draw(canvas)
    bitmap
}.getOrNull()

private fun Painter.rasterize(px: Int, tint: ComposeColor): Bitmap {
    val image = ImageBitmap(px, px)
    val painter = this
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, ComposeCanvas(image), Size(px.toFloat(), px.toFloat())) {
        with(painter) { draw(size, colorFilter = ColorFilter.tint(tint)) }
    }
    return image.asAndroidBitmap()
}
