package com.shohlabs.langlearn.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Star
import com.shohlabs.langlearn.ui.responsive.Button
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.Icon
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.AmbientReminderChoice
import com.shohlabs.langlearn.domain.model.RoutineAnchor
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.domain.model.Language
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.SettingsRepository

private const val STEP_COUNT = 4

/** A deliberate forward gesture at the exact last settled page, not a vertical scroll. */
internal fun shouldFinishIntroBySwipe(startPage: Int, endPage: Int, forwardPx: Float,
    maxVerticalPx: Float, thresholdPx: Float, multiplePointers: Boolean): Boolean =
    startPage == STEP_COUNT - 1 && endPage == STEP_COUNT - 1 && !multiplePointers &&
        thresholdPx > 0f && forwardPx >= thresholdPx && forwardPx >= maxVerticalPx * 1.5f

/** Process-only completed intro witness for the one-shot delayed OS permission prompt. */
internal data class OnboardingNotificationOrigin(val receipt: LearnOwnerReceipt, val frame: PracticePresentation,
    val choice: AmbientReminderChoice)

/** One mounted visit. An explicit fresh retry is allowed only before the
 * first submit, even when the old visit was retired by a pause. */
internal class OnboardingVisit {
    private var active = true
    private var submitted = false
    private var replaced = false

    @Synchronized fun isActive(): Boolean = active && !replaced

    @Synchronized fun beginSubmission(): Boolean {
        if (!active || submitted || replaced) return false
        submitted = true
        return true
    }

    @Synchronized fun retire() { active = false }

    @Synchronized fun canRetryBeforeSubmission(): Boolean = !submitted && !replaced

    @Synchronized fun replaceBeforeSubmission(): Boolean {
        if (!canRetryBeforeSubmission()) return false
        replaced = true
        active = false
        return true
    }
}

private data class OnboardingMount(
    val receipt: LearnOwnerReceipt,
    val witness: Any,
    val origin: SettingsRepository.OnboardingOrigin,
)

/**
 * First-launch 4-page swipeable intro:
 * offline dictionary (with Tajik/Uzbek/Russian/English pairs) → routine anchor → practice → progress.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OnboardingScreen(
    settings: SettingsRepository,
    userData: UserDataRepository,
    onFinish: (startPlacement: Boolean, notificationOrigin: OnboardingNotificationOrigin?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val owner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    val observedWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var activeVisit by remember(settings, userData, lifecycle) { mutableStateOf(OnboardingVisit()) }
    val visit = activeVisit
    // A fresh visit always starts at page one, with none of the old draft.
    val pagerState = key(visit) { rememberPagerState(pageCount = { STEP_COUNT }) }
    val step = pagerState.currentPage.coerceAtMost(STEP_COUNT - 1)
    var resumed by remember(visit, lifecycle) {
        mutableStateOf(lifecycle.currentState == Lifecycle.State.RESUMED)
    }
    var mounted by remember(visit) { mutableStateOf<OnboardingMount?>(null) }
    var captureFailed by remember(visit) { mutableStateOf(false) }
    var saving by remember(visit) { mutableStateOf(false) }
    var unknown by remember(visit) { mutableStateOf(false) }
    var finished by remember(visit) { mutableStateOf(false) }
    var selectedAnchor by remember(visit) { mutableStateOf<RoutineAnchor?>(null) }

    DisposableEffect(visit, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {
                    resumed = false
                    visit.retire()
                    if (!finished) {
                        if (saving) unknown = true else captureFailed = true
                    }
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { visit.retire(); lifecycle.removeObserver(observer) }
    }

    val original = mounted
    val attachmentLive = original?.receipt?.settingsAttachment?.isCurrent?.collectAsStateWithLifecycle()?.value == true
    // The physical witness survives our own intentional study-mode epoch change.
    // Durable Settings admission checks the original/new frame in the writer.
    fun physicalCurrent(receipt: LearnOwnerReceipt, witness: Any): Boolean =
        visit.isActive() && receipt.settingsAttachment.isCurrent.value &&
            userData.currentLearnStoreWitness() === witness

    LaunchedEffect(owner, frame, observedWitness, visit) {
        // Never remint a changed owner/store into the old onboarding screen.
        if (mounted != null || captureFailed || !visit.isActive()) return@LaunchedEffect
        val expected = owner ?: return@LaunchedEffect
        val witness = observedWitness ?: return@LaunchedEffect
        val initialFrame = frame
        if (!initialFrame.allows(expected) || settings.practicePresentation.value !== initialFrame) return@LaunchedEffect
        try {
            val receipt = userData.captureLearnOwnerReceipt(expected)
            if (receipt == null || receipt.mountedStore.witness !== witness ||
                !physicalCurrent(receipt, witness)) {
                captureFailed = true
                return@LaunchedEffect
            }
            val origin = settings.captureOnboardingOrigin(expected, initialFrame) { physicalCurrent(receipt, witness) }
            if (origin == null || !physicalCurrent(receipt, witness)) captureFailed = true
            else mounted = OnboardingMount(receipt, witness, origin)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { captureFailed = true }
    }

    @Suppress("StateFlowValueCalledInComposition")
    val liveOnboardingFrame = settings.practicePresentation.value
    val originalCurrent = original != null && attachmentLive && observedWitness === original.witness &&
        owner == original.receipt.settingsOwner && frame === original.origin.presentation &&
        liveOnboardingFrame === original.origin.presentation &&
        physicalCurrent(original.receipt, original.witness)
    val canChoose = originalCurrent && !finished && !captureFailed && !unknown && !saving
    val displayedAnchor = selectedAnchor ?: RoutineAnchor.entries.firstOrNull { it.code == original?.origin?.anchorRaw }
        ?: RoutineAnchor.EVENING
    val placementAvailable = original?.origin?.dictionary?.owner?.mode?.partner == Language.ENGLISH

    val submit: (Boolean) -> Unit = { startPlacement ->
        val captured = mounted
        if (!saving && !finished && !unknown && !captureFailed && captured != null &&
            lifecycle.currentState == Lifecycle.State.RESUMED &&
            settings.practicePresentation.value === captured.origin.presentation &&
            userData.isCurrentReaderLibraryMount(captured.receipt, captured.origin.presentation, captured.witness) &&
            physicalCurrent(captured.receipt, captured.witness) &&
            (!startPlacement || captured.origin.dictionary.owner.mode.partner == Language.ENGLISH) &&
            activeVisit === visit && visit.beginSubmission()
        ) {
            val draft = SettingsRepository.OnboardingDraft(anchor = selectedAnchor, startPlacement = startPlacement)
            saving = true
            val current = { physicalCurrent(captured.receipt, captured.witness) }
            scope.launch {
                try {
                    when (val result = settings.finishOwnedOnboarding(captured.origin, draft, current)) {
                        is SettingsRepository.OnboardingCompletion.Committed -> {
                            val presented = settings.withCurrentOnboardingCompletion(result, current) {
                                finished = true
                                onFinish(result.startPlacement, result.freshReminderChoice?.let {
                                    OnboardingNotificationOrigin(captured.receipt, result.origin.presentation, it)
                                })
                            }
                            if (!presented) unknown = true
                        }
                        SettingsRepository.OnboardingCompletion.Denied -> captureFailed = true
                        SettingsRepository.OnboardingCompletion.Unconfirmed -> unknown = true
                    }
                } catch (cancelled: CancellationException) {
                    unknown = true
                    throw cancelled
                } catch (_: Exception) {
                    unknown = true
                } finally { saving = false }
            }
        }
    }

    val finishOnboarding: () -> Unit = { submit(false) }
    val finishWithPlacement: () -> Unit = { submit(true) }
    val goToStep: (Int) -> Unit = { target ->
        if (canChoose) {
            val clamped = target.coerceIn(0, STEP_COUNT - 1)
            scope.launch { pagerState.animateScrollToPage(clamped) }
        }
    }
    val next: () -> Unit = { goToStep(pagerState.currentPage + 1) }
    BackHandler(enabled = canChoose && step > 0) { goToStep(step - 1) }
    BackHandler(enabled = saving) { /* Wait for the one in-flight commit. */ }
    val liveCanChoose by rememberUpdatedState(canChoose)
    val liveFinish by rememberUpdatedState(finishOnboarding)
    val layoutDirection = LocalLayoutDirection.current
    val lastPageSwipe = Modifier.pointerInput(visit, pagerState, layoutDirection) {
        val threshold = 64.dp.toPx()
        // Observe the raw horizontal motion without consuming it: backward swipes
        // remain native pager gestures; vertical content scrolling remains native.
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val startPage = pagerState.settledPage
            if (!liveCanChoose || startPage != STEP_COUNT - 1 ||
                pagerState.currentPage != startPage || pagerState.isScrollInProgress) return@awaitEachGesture
            var maxVertical = 0f
            var multiple = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                multiple = multiple || event.changes.count { it.pressed || it.previousPressed } > 1
                val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                maxVertical = maxOf(maxVertical, abs(pointer.position.y - down.position.y))
                if (!pointer.pressed) {
                    val dx = pointer.position.x - down.position.x
                    val forward = if (layoutDirection == LayoutDirection.Ltr) -dx else dx
                    if (liveCanChoose && pagerState.currentPage == STEP_COUNT - 1 &&
                        shouldFinishIntroBySwipe(startPage, pagerState.settledPage, forward, maxVertical, threshold, multiple)) {
                        liveFinish()
                    }
                    break
                }
            } while (true)
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            if (unknown || captureFailed || (!saving && original != null && !originalCurrent)) {
                Box(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(stringResource(if (unknown) R.string.onboarding_save_unconfirmed else R.string.onboarding_setup_unavailable),
                            textAlign = TextAlign.Center)
                        // A retired or failed pre-save visit cannot borrow a new
                        // owner. Explicit Retry discards its draft, disables the
                        // old visit synchronously, and acquires a fresh read.
                        if (!unknown && !saving && !finished && visit.canRetryBeforeSubmission()) {
                            Button(
                                enabled = resumed,
                                onClick = {
                                    if (activeVisit === visit && resumed &&
                                        lifecycle.currentState == Lifecycle.State.RESUMED &&
                                        !unknown && !saving && !finished && visit.replaceBeforeSubmission()) {
                                        activeVisit = OnboardingVisit()
                                    }
                                },
                            ) { Text(stringResource(R.string.search_retry)) }
                        }
                    }
                }
                return@Column
            }
            if (saving || original == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.CircularProgressIndicator()
                }
                return@Column
            }
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (step > 0) {
                    IconButton(onClick = { goToStep(step - 1) }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = finishOnboarding) {
                    Text(stringResource(R.string.onboarding_skip), fontWeight = FontWeight.SemiBold)
                }
            }

            HorizontalPager(
                state = pagerState,
                userScrollEnabled = canChoose,
                modifier = Modifier.weight(1f).fillMaxWidth().then(lastPageSwipe),
                verticalAlignment = Alignment.Top,
            ) { current ->
                Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .widthIn(max = 520.dp)
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            when (current) {
                                0 -> {
                                    IntroSlide(
                                        icon = Icons.AutoMirrored.Filled.MenuBook,
                                        title = stringResource(R.string.onboarding_slide1_title),
                                        subtitle = "Тоҷикӣ · Oʻzbekcha · Русский · English",
                                        description = stringResource(R.string.onboarding_slide1_desc),
                                        actionLabel = stringResource(R.string.onboarding_next),
                                        onAction = next,
                                    )
                                }
                                1 -> {
                                    Column(
                                        modifier = Modifier.fillMaxSize().padding(bottom = 16.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxWidth()
                                                .verticalScroll(rememberScrollState())
                                                .padding(vertical = 16.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                                        ) {
                                            Box(
                                                modifier = Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(Icons.Filled.Schedule, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                                            }
                                            Text(stringResource(R.string.anchor_prompt_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                                            com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                RoutineAnchor.entries.forEach { anchor ->
                                                    val label = when (anchor) {
                                                        RoutineAnchor.MORNING_TEA -> stringResource(R.string.anchor_morning_tea)
                                                        RoutineAnchor.COMMUTE -> stringResource(R.string.anchor_commute)
                                                        RoutineAnchor.LUNCH -> stringResource(R.string.anchor_lunch)
                                                        RoutineAnchor.EVENING -> stringResource(R.string.anchor_evening)
                                                    }
                                                    FilterChip(
                                                        selected = displayedAnchor == anchor,
                                                        onClick = { if (canChoose) selectedAnchor = anchor },
                                                        label = { Text(label) },
                                                    )
                                                }
                                            }
                                        }
                                        Button(
                                            onClick = next,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                            shape = RoundedCornerShape(14.dp),
                                        ) {
                                            Text(stringResource(R.string.onboarding_next), fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                                2 -> IntroSlide(
                                    icon = Icons.Filled.SportsEsports,
                                    title = stringResource(R.string.onboarding_slide2_title),
                                    subtitle = null,
                                    description = stringResource(R.string.onboarding_slide2_desc),
                                    actionLabel = stringResource(R.string.onboarding_next),
                                    onAction = next,
                                )
                                else -> IntroSlide(
                                    icon = Icons.Filled.Star,
                                    title = stringResource(R.string.onboarding_slide3_title),
                                    subtitle = null,
                                    description = stringResource(R.string.onboarding_slide3_desc),
                                    actionLabel = stringResource(R.string.onboarding_get_started),
                                    onAction = finishOnboarding,
                                )
                            }
                        }
                    }
            }

            PageDots(step = step, modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 16.dp))
        }
    }
}

@Composable
private fun ColumnScope.IntroSlide(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    description: String,
    actionLabel: String,
    onAction: () -> Unit,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        Box(
            modifier = Modifier
                .size(120.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(64.dp),
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Text(
            description,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
    Button(
        onClick = onAction,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(14.dp),
    ) {
        Text(actionLabel, style = MaterialTheme.typography.titleMedium)
    }
    if (secondaryActionLabel != null && onSecondaryAction != null) {
        TextButton(onClick = onSecondaryAction, modifier = Modifier.fillMaxWidth()) {
            Text(secondaryActionLabel, style = MaterialTheme.typography.titleSmall)
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun PageDots(step: Int, modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(STEP_COUNT) { index ->
            val width by animateDpAsState(if (index == step) 20.dp else 8.dp, label = "dot$index")
            Box(
                modifier = Modifier
                    .height(8.dp)
                    .width(width)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (index == step) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
            )
        }
    }
}
