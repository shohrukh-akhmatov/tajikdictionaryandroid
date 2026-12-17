package com.shohlabs.langlearn.ui.study

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.School
import com.shohlabs.langlearn.ui.responsive.AssistChip
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shohlabs.langlearn.ui.responsive.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Scaffold
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.draw.clip
import com.shohlabs.langlearn.core.text.TajikTransliterator
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.localizedTopicName
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlin.math.max
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.WordImageCatalog
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.ReviewRating
import com.shohlabs.langlearn.domain.model.TopicCount
import com.shohlabs.langlearn.ui.components.EmptyState
import com.shohlabs.langlearn.ui.components.LanguageTag
import com.shohlabs.langlearn.ui.components.WordIllustration

data class StudyCard(
    val entryId: Long,
    val language: Language,
    val headword: String,
    val preview: String,
    val imageKey: String? = null,
)

private sealed interface StudyDeck {
    data object Frequency : StudyDeck
    data object Illustrated : StudyDeck
    data object Saved : StudyDeck
    data class Topic(val topic: String) : StudyDeck
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyScreen(
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    initialTopic: String? = null,
    wordImages: WordImageCatalog = WordImageCatalog.Empty,
    onBack: () -> Unit,
) {
    val mode by settings.studyMode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_EN)
    val hasCompletedPlacement by settings.hasCompletedPlacement.collectAsStateWithLifecycle(initialValue = false)
    val placementBaselineWords by settings.placementBaselineWords.collectAsStateWithLifecycle(initialValue = 0)
    val favorites by userData.favorites.collectAsStateWithLifecycle(initialValue = emptyList())
    val progress by userData.flashcards.collectAsStateWithLifecycle(initialValue = emptyList())
    val topics by produceState<List<TopicCount>>(initialValue = emptyList(), dictionary, mode) {
        value = dictionary.topics(mode)
    }

    var selectedDeck by remember(initialTopic) {
        mutableStateOf<StudyDeck>(initialTopic?.let { StudyDeck.Topic(it) } ?: StudyDeck.Frequency)
    }
    var cards by remember { mutableStateOf<List<StudyCard>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var flipped by remember { mutableStateOf(false) }
    var reviewedCount by remember { mutableIntStateOf(0) }
    var gradingCard by remember { mutableStateOf(false) }
    var cardPresentedAtMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(selectedDeck, favorites, mode, hasCompletedPlacement, placementBaselineWords, progress) {
        val now = System.currentTimeMillis()
        val dueMap = progress.associateBy { it.entryId }
        val previousEntryId = cards.getOrNull(currentIndex)?.entryId
        val raw: List<StudyCard> = when (val deck = selectedDeck) {
            StudyDeck.Frequency -> {
                val startOffset = if (hasCompletedPlacement) placementBaselineWords else 0
                dictionary.learningCandidates(
                    topic = null,
                    mode = mode,
                    startOffset = startOffset,
                    limit = 100,
                ).map {
                    StudyCard(
                        it.entryId,
                        it.language,
                        it.headword,
                        it.preview,
                        wordImages.imageKeyFor(it.language, it.headword),
                    )
                }
            }

            StudyDeck.Illustrated -> {
                dictionary.illustratedCandidates(
                    mode = mode,
                    imageCatalog = wordImages,
                    limit = 450,
                ).mapNotNull { cand ->
                    val key = wordImages.imageKeyFor(cand.language, cand.headword) ?: return@mapNotNull null
                    StudyCard(cand.entryId, cand.language, cand.headword, cand.preview, key)
                }
            }

            is StudyDeck.Topic -> {
                dictionary.learningCandidates(topic = deck.topic, mode = mode, limit = 200)
                    .map {
                        StudyCard(
                            it.entryId,
                            it.language,
                            it.headword,
                            it.preview,
                            wordImages.imageKeyFor(it.language, it.headword),
                        )
                    }
            }

            StudyDeck.Saved -> {
                // Saved deck: resolve favourites to their Tajik concept, dedupe, and fall back to the
                // stored preview for anything the dictionary can no longer resolve.
                val resolved = dictionary.learningCandidates(
                    forEntryIds = favorites.map { it.entryId },
                    mode = mode,
                    canonicalizeToTajik = true,
                )
                val resolvedById = resolved.associateBy { it.entryId }
                val seen = HashSet<Long>()
                val list = ArrayList<StudyCard>(resolved.size + favorites.size)
                for (cand in resolved) {
                    if (seen.add(cand.entryId)) {
                        list += StudyCard(
                            cand.entryId,
                            cand.language,
                            cand.headword,
                            cand.preview,
                            wordImages.imageKeyFor(cand.language, cand.headword),
                        )
                    }
                }
                for (fav in favorites) {
                    if (fav.entryId in seen || resolvedById[fav.entryId] != null) continue
                    val freshPreview = dictionary.preview(fav.entryId, mode).ifBlank { fav.preview }
                    if (freshPreview.isNotBlank() && seen.add(fav.entryId)) {
                        val lang = Language.entries.firstOrNull { it.code == fav.lang } ?: continue
                        list += StudyCard(
                            fav.entryId,
                            lang,
                            fav.headword,
                            freshPreview,
                            wordImages.imageKeyFor(lang, fav.headword),
                        )
                    }
                }
                list
            }
        }
        // Preserve frequency-list order among cards that are equally due (or not yet studied).
        val indexed = raw.mapIndexed { index, card -> index to card }
        val activeIndexed = indexed.filter { (_, card) ->
            val item = dueMap[card.entryId]
            item?.isKnownSkipped != true && item?.isSuspended != 1
        }
        val dueOnly = activeIndexed.filter { (_, card) ->
            val item = dueMap[card.entryId]
            (item?.nextReviewAt ?: 0L) <= now
        }
        val chosen = if (dueOnly.isEmpty()) activeIndexed else dueOnly
        val newCards = chosen
            .sortedWith(compareBy({ dueMap[it.second.entryId]?.nextReviewAt ?: 0L }, { it.first }))
            .map { it.second }
        cards = newCards
        val preservedIndex = if (previousEntryId != null) newCards.indexOfFirst { it.entryId == previousEntryId } else -1
        if (preservedIndex >= 0) {
            currentIndex = preservedIndex
        } else {
            currentIndex = 0
            flipped = false
            reviewedCount = 0
        }
        gradingCard = false
        cardPresentedAtMs = System.currentTimeMillis()
    }

    val deckTitle = (selectedDeck as? StudyDeck.Topic)?.let {
        stringResource(R.string.study_topic_title, localizedTopicName(it.topic))
    } ?: stringResource(R.string.study_flashcards)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    StudyLanguageTitle(deckTitle, settings)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "deck_frequency") {
                    AssistChip(
                        onClick = { selectedDeck = StudyDeck.Frequency },
                        label = {
                            Text(
                                if (selectedDeck == StudyDeck.Frequency) "✓ ${stringResource(R.string.study_most_common)}"
                                else stringResource(R.string.study_most_common),
                            )
                        },
                    )
                }
                if (wordImages.totalMappedWords > 0) {
                    item(key = "deck_illustrated") {
                        AssistChip(
                            onClick = { selectedDeck = StudyDeck.Illustrated },
                            label = {
                                Text(
                                    if (selectedDeck == StudyDeck.Illustrated) "✓ ${stringResource(R.string.study_illustrated)}"
                                    else stringResource(R.string.study_illustrated),
                                )
                            },
                        )
                    }
                }
                item(key = "deck_saved") {
                    AssistChip(
                        onClick = { selectedDeck = StudyDeck.Saved },
                        label = {
                            Text(
                                if (selectedDeck == StudyDeck.Saved) "✓ ${stringResource(R.string.tab_saved)}"
                                else stringResource(R.string.tab_saved),
                            )
                        },
                    )
                }
                items(topics, key = { it.topic }) { topic ->
                    val name = localizedTopicName(topic.topic)
                    val isSelected = selectedDeck == StudyDeck.Topic(topic.topic)
                    AssistChip(
                        onClick = { selectedDeck = StudyDeck.Topic(topic.topic) },
                        label = {
                            Text(if (isSelected) "✓ $name" else name)
                        },
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            when {
                cards.isEmpty() -> {
                    EmptyState(
                        icon = Icons.Filled.School,
                        title = stringResource(R.string.study_empty_title),
                        message = stringResource(R.string.study_empty_message),
                    )
                }

                currentIndex >= cards.size -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.study_done_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.study_done_count, reviewedCount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = {
                                currentIndex = 0
                                reviewedCount = 0
                                flipped = false
                            },
                        ) { Text(stringResource(R.string.study_restart)) }
                    }
                }

                else -> {
                    val card = cards[currentIndex]
                    LinearProgressIndicator(
                        progress = { (currentIndex.toFloat() / cards.size.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${currentIndex + 1} / ${cards.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))

                    // Same path as the buttons: progress, XP and the daily log all update.
                    // Works on every card, including the last one (it then shows "Session complete").
                    val grade: (ReviewRating) -> Unit = { rating ->
                        if (!gradingCard) {
                            gradingCard = true
                            val elapsedMs = max(500L, System.currentTimeMillis() - cardPresentedAtMs)
                            scope.launch {
                                userData.reviewFlashcard(
                                    card.entryId,
                                    card.language,
                                    card.headword,
                                    card.preview,
                                    rating,
                                    elapsedMs,
                                )
                                reviewedCount += 1
                                currentIndex += 1
                                flipped = false
                                gradingCard = false
                                cardPresentedAtMs = System.currentTimeMillis()
                            }
                        }
                    }

                    val density = LocalDensity.current
                    val thresholdPx = with(density) { SwipeThreshold.toPx() }
                    val flingPx = with(density) { SwipeFlingVelocity.toPx() }
                    // Keyed by entryId so the next card always starts centred.
                    val dragOffset = remember(card.entryId) { Animatable(0f) }
                    var flyingOut by remember(card.entryId) { mutableStateOf(false) }
                    val swipe: (Boolean) -> Unit = { right ->
                        if (!flyingOut) {
                            flyingOut = true
                            scope.launch {
                                val target = with(density) { 700.dp.toPx() }
                                dragOffset.animateTo(
                                    if (right) target else -target,
                                    tween(durationMillis = 200, easing = FastOutLinearInEasing),
                                )
                                grade(if (right) ReviewRating.GOOD else ReviewRating.AGAIN)
                            }
                        }
                    }
                    val goodLabel = stringResource(R.string.study_good)
                    val againLabel = stringResource(R.string.study_again)

                    AppCard(
                        cornerRadius = 20.dp,
                        onClick = { if (!flyingOut) flipped = !flipped },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .graphicsLayer {
                                translationX = dragOffset.value
                                rotationZ = dragOffset.value / density.density / 25f
                                transformOrigin = TransformOrigin(0.5f, 1f)
                            }
                            .pointerInput(card.entryId) {
                                val tracker = VelocityTracker()
                                detectHorizontalDragGestures(
                                    onDragStart = { tracker.resetTracking() },
                                    onDragCancel = {
                                        if (!flyingOut) scope.launch { dragOffset.animateTo(0f, spring(dampingRatio = 0.7f)) }
                                    },
                                    onDragEnd = {
                                        if (!flyingOut) {
                                            val x = dragOffset.value
                                            val vx = tracker.calculateVelocity().x
                                            when {
                                                abs(x) > thresholdPx -> swipe(x > 0)
                                                abs(vx) > flingPx && sign(vx) == sign(x) -> swipe(vx > 0)
                                                else -> scope.launch {
                                                    dragOffset.animateTo(0f, spring(dampingRatio = 0.7f))
                                                }
                                            }
                                        }
                                    },
                                ) { change, dx ->
                                    if (!flyingOut) {
                                        change.consume()
                                        val next = dragOffset.value + dx
                                        // Track our own accumulated offset: the layer moves under the finger.
                                        tracker.addPosition(change.uptimeMillis, Offset(next, 0f))
                                        scope.launch { dragOffset.snapTo(next) }
                                    }
                                }
                            }
                            .semantics {
                                customActions = listOf(
                                    CustomAccessibilityAction(goodLabel) { grade(ReviewRating.GOOD); true },
                                    CustomAccessibilityAction(againLabel) { grade(ReviewRating.AGAIN); true },
                                )
                            },
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            SwipeStamp(offsetPx = dragOffset.value, thresholdPx = thresholdPx)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                val imageKey = card.imageKey
                                if (imageKey != null && (selectedDeck == StudyDeck.Illustrated || flipped)) {
                                    WordIllustration(
                                        imageKey = imageKey,
                                        contentDescription = card.headword,
                                        size = if (selectedDeck == StudyDeck.Illustrated) 148.dp else 120.dp,
                                        cornerRadius = 18.dp,
                                    )
                                }
                                LanguageTag(card.language)
                                Text(
                                    text = card.headword,
                                    style = MaterialTheme.typography.displaySmall,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                )
                                if (card.language == Language.TAJIK) {
                                    val latin = TajikTransliterator.toLatin(card.headword)
                                    if (latin.isNotEmpty()) {
                                        Text(
                                            text = "/$latin/",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                                if (flipped) {
                                    Text(
                                        text = card.preview.ifEmpty { "—" },
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        textAlign = TextAlign.Center,
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.study_tap_to_reveal),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.study_swipe_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))

                    if (!flipped) {
                        Button(
                            onClick = { if (!flyingOut) flipped = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.study_reveal)) }
                    } else {
                        val gradeIfIdle: (ReviewRating) -> Unit = { if (!flyingOut) grade(it) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { gradeIfIdle(ReviewRating.AGAIN) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                            ) { Text(stringResource(R.string.study_again)) }
                            FilledTonalButton(
                                onClick = { gradeIfIdle(ReviewRating.GOOD) },
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.study_good)) }
                            Button(
                                onClick = { gradeIfIdle(ReviewRating.EASY) },
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.study_easy)) }
                        }
                    }
                }
            }
        }
    }
}

/** Horizontal distance after which releasing the card counts as a swipe (iOS: 110 pt). */
private val SwipeThreshold = 110.dp

/** A fast fling in the drag's direction also counts as a swipe. */
private val SwipeFlingVelocity = 800.dp

/** "Good" / "Again" stamp that fades in while the card is dragged (iOS `swipeHint`). */
@Composable
private fun BoxScope.SwipeStamp(offsetPx: Float, thresholdPx: Float) {
    if (offsetPx == 0f) return
    val right = offsetPx > 0
    val color = if (right) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    val label = stringResource(if (right) R.string.study_good else R.string.study_again)
    Text(
        text = label.uppercase(),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Black,
        color = color,
        modifier = Modifier
            .align(if (right) Alignment.TopStart else Alignment.TopEnd)
            .graphicsLayer {
                alpha = min(1f, abs(offsetPx) / thresholdPx)
                rotationZ = if (right) -12f else 12f
            }
            .border(3.dp, color, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clearAndSetSemantics { },
    )
}
