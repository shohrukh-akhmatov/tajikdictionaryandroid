package com.shohlabs.langlearn.ui.share

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.TajikDictionaryApp
import com.shohlabs.langlearn.core.AppLinks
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
            subtitle = context.getString(R.string.share_headline_level, cefr),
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
            context.getString(R.string.share_headline_progress)
        },
        subtitle = context.getString(R.string.share_subtitle_level, summary.level, levelTitle),
        stats = listOf(
            ShareStat("${summary.totalXp}", "XP"),
            ShareStat("${summary.masteredCount}", context.getString(R.string.share_stat_mastered)),
            ShareStat("~${summary.estimatedKnownWords}", context.getString(R.string.share_stat_known_words)),
            ShareStat(summary.cefrLevel.code, context.getString(R.string.share_stat_level)),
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
            R.string.share_duel_subtitle,
            opponentLabel,
            turnSeconds,
            language.uppercase(Locale.ROOT),
        )
        val stats = listOf(
            ShareStat("$totalWords", context.getString(R.string.duel_share_words_chained)),
            ShareStat(longestWord.ifBlank { "—" }, context.getString(R.string.duel_share_longest_word)),
            ShareStat("$myWordsCount", context.getString(R.string.duel_share_my_words)),
            ShareStat("${turnSeconds}s", context.getString(R.string.duel_share_turn_time)),
        )
        return ShareCardContent(
            symbol = Icons.Filled.EmojiEvents,
            headline = headline,
            subtitle = subtitle,
            stats = stats,
            badge = context.getString(R.string.share_duel_badge, turnSeconds),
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

/** Full-width high-contrast "Share result" button; [content] is built when tapped. */
@Composable
fun ShareCardButton(
    content: (Context) -> ShareCardContent,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    val context = LocalContext.current
    var presented by remember { mutableStateOf<ShareCardContent?>(null) }
    FilledTonalButton(
        onClick = { presented = content(context) },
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
    presented?.let { ShareCardDialog(it, onDismiss = { presented = null }) }
}

/** High-contrast Share pill/circle button (streak card, toolbar, unlocked achievements). */
@Composable
fun ShareCardIconButton(
    content: (Context) -> ShareCardContent,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    val context = LocalContext.current
    var presented by remember { mutableStateOf<ShareCardContent?>(null) }
    if (showLabel) {
        Surface(
            onClick = { presented = content(context) },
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
        Surface(
            onClick = { presented = content(context) },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            modifier = modifier.size(32.dp),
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
    presented?.let { ShareCardDialog(it, onDismiss = { presented = null }) }
}

/** Preview of the rendered card plus theme/format/privacy controls and Share / Copy buttons. */
@Composable
fun ShareCardDialog(content: ShareCardContent, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember(context) { (context.applicationContext as? TajikDictionaryApp)?.container?.settings }
    val activeProfile by settings?.activeProfile?.collectAsState(initial = null)
        ?: remember { mutableStateOf(null) }
    val storedShowName by settings?.showNameOnShareCards?.collectAsState(initial = false)
        ?: remember { mutableStateOf(false) }

    var selectedTheme by remember(content) { mutableStateOf(content.theme) }
    var selectedFormat by remember(content) { mutableStateOf(content.format) }
    var showNameOverride by remember(content, storedShowName) { mutableStateOf<Boolean?>(null) }
    var copiedJustNow by remember { mutableStateOf(false) }

    val isChild = activeProfile?.isChild ?: false
    val effectiveShowName = !isChild && (showNameOverride ?: storedShowName)

    val effectiveContent = remember(content, selectedTheme, selectedFormat, activeProfile, effectiveShowName) {
        val profile = activeProfile
        val identity = profile?.let {
            ShareIdentity(
                avatar = it.avatar,
                name = if (effectiveShowName) it.name else null,
            )
        } ?: content.identity?.let {
            if (isChild) it.copy(name = null) else it
        }
        val resolvedCode = if (isChild) {
            null
        } else {
            content.code?.let { rawCode ->
                val decoded = WeeklyChallengeEngine.decodeCode(rawCode)
                if (decoded is ChallengeCodeResult.Success) {
                    val updated = decoded.data.copy(
                        name = if (effectiveShowName) profile?.name ?: decoded.data.name else "",
                    )
                    WeeklyChallengeEngine.encodeCode(updated)
                } else {
                    rawCode
                }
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
    var card by remember(effectiveContent) { mutableStateOf<Bitmap?>(null) }
    val cta = stringResource(R.string.share_dock_cta)

    LaunchedEffect(effectiveContent) {
        val accentTint = when (effectiveContent.theme) {
            ShareTheme.PAMIR_MIDNIGHT -> ComposeColor(0xFF6FD8AC)
            ShareTheme.EMERALD_PRIDE, ShareTheme.NAVRUZ_SUNRISE -> ComposeColor(0xFFF5C451)
        }
        val symbol = symbolPainter.rasterize(120, accentTint)
        val brand = rasterizeAppLogo(context, 128)
        card = withContext(Dispatchers.Default) {
            runCatching { ShareCards.render(effectiveContent, cta, symbol, brand) }.getOrNull()
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 20.dp)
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
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.share_close)) }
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
                            .heightIn(max = 380.dp)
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

                if (activeProfile != null && !isChild) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.share_show_name),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Switch(
                            checked = effectiveShowName,
                            onCheckedChange = { checked ->
                                showNameOverride = checked
                                scope.launch { settings?.setShowNameOnShareCards(checked) }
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
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(
                                    ClipData.newPlainText(
                                        "challenge",
                                        "${AppLinks.challengeUrl(code)} ($code)",
                                    ),
                                )
                                copiedJustNow = true
                                Toast.makeText(context, R.string.share_copied, Toast.LENGTH_SHORT).show()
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
                        onClick = { ShareCards.share(context, effectiveContent, card) },
                        enabled = card != null,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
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
    Surface(
        onClick = onClick,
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

@Composable
private fun FormatChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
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
