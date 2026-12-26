package com.shohlabs.langlearn.ui

import android.net.Uri
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.widget.Toast
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.shohlabs.langlearn.billing.BillingManager
import com.shohlabs.langlearn.BuildConfig
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Person
import com.shohlabs.langlearn.ui.mywords.MyWordsScreen
import com.shohlabs.langlearn.ui.reader.ReaderScreen
import com.shohlabs.langlearn.ui.reader.ReaderLaunchSource
import com.shohlabs.langlearn.ui.study.ListeningSessionScreen
import com.shohlabs.langlearn.ui.today.TodayDashboardSection
import com.shohlabs.langlearn.ui.today.todayReviewRows
import com.shohlabs.langlearn.ui.you.YouScreen
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.VerticalDivider
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.TextButton
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.activity.compose.LocalActivity
import com.shohlabs.langlearn.ads.AdsManager
import com.shohlabs.langlearn.ads.AdPlacement
import com.shohlabs.langlearn.ads.LocalInlineAdAdmission
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.isImeVisible
import com.shohlabs.langlearn.ui.onboarding.OnboardingScreen
import com.shohlabs.langlearn.ui.onboarding.OnboardingNotificationOrigin
import com.shohlabs.langlearn.ui.study.LearnProgressScreen
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.shohlabs.langlearn.AppContainer
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.ambient.AmbientLessonScheduler
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.user.WordGameLaunchSnapshot
import com.shohlabs.langlearn.ui.components.HeaderProfileActions
import com.shohlabs.langlearn.ui.components.KeyboardDismissRoot
import com.shohlabs.langlearn.ui.detail.EntryDetailScreen
import com.shohlabs.langlearn.ui.detail.EntryDetailViewModel
import com.shohlabs.langlearn.ui.duels.DuelsHubScreen
import com.shohlabs.langlearn.ui.favorites.FavoritesScreen
import com.shohlabs.langlearn.ui.grammar.GrammarExercisePlayerScreen
import com.shohlabs.langlearn.ui.grammar.grammarPracticeMayNavigateToMastery
import com.shohlabs.langlearn.ui.grammar.GrammarRoadmapScreen
import com.shohlabs.langlearn.ui.grammar.GrammarTopicLessonScreen
import com.shohlabs.langlearn.ui.history.HistoryScreen
import com.shohlabs.langlearn.ui.search.DictionarySegment
import com.shohlabs.langlearn.ui.search.SearchScreen
import com.shohlabs.langlearn.ui.search.SearchViewModel
import com.shohlabs.langlearn.ui.search.TopicEntriesScreen
import com.shohlabs.langlearn.ui.settings.GrammarGuideScreen
import com.shohlabs.langlearn.ui.settings.SettingsScreen
import com.shohlabs.langlearn.ui.study.FluencySprintScreen
import com.shohlabs.langlearn.ui.study.GameDeckSource
import com.shohlabs.langlearn.ui.study.LearnScreen
import com.shohlabs.langlearn.ui.study.PlacementTestScreen
import com.shohlabs.langlearn.ui.study.PronunciationLabScreen
import com.shohlabs.langlearn.ui.study.StudyScreen
import com.shohlabs.langlearn.ui.study.VocabularyListScreen
import com.shohlabs.langlearn.ui.study.WordGameScreen
import com.shohlabs.langlearn.ui.study.WordGameLaunchTicket
import com.shohlabs.langlearn.ui.study.WordGameLaunchOperation
import com.shohlabs.langlearn.ui.study.dictionaryLaunchRequiresNoMutation
import com.shohlabs.langlearn.ui.study.WordGameLaunchTickets
import com.shohlabs.langlearn.ui.study.rememberWordGameSourceSnapshot
import com.shohlabs.langlearn.ui.study.sourceComebackPlan
import com.shohlabs.langlearn.ui.study.WritingStudioScreen

private const val LEARN_OPTIONS_ROUTE = "learn_options"

private enum class TopTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    DICTIONARY("search", R.string.tab_dictionary, Icons.AutoMirrored.Filled.MenuBook, Icons.AutoMirrored.Outlined.MenuBook),
    LEARN("learn", R.string.tab_learn, Icons.Filled.School, Icons.Outlined.School),
    GRAMMAR("grammar_tab", R.string.learn_segment_grammar, Icons.Filled.AutoStories, Icons.Outlined.AutoStories),
    READ("watch", R.string.watch_segment_read, Icons.Filled.Article, Icons.Outlined.Article),
    DUELS("duels", R.string.tab_duels, Icons.Filled.SportsEsports, Icons.Outlined.SportsEsports),
}

/** Only an idle, current dictionary surface may display the delayed intro prompt. */
internal fun permitsFreshIntroNotificationSurface(
    route: String?, entryCurrent: Boolean, routeResumed: Boolean,
    onboardingVisible: Boolean, placementPending: Boolean, activityResumed: Boolean,
    windowFocused: Boolean, keyboardVisible: Boolean, dictionaryIdle: Boolean,
    competingModal: Boolean,
): Boolean = route == TopTab.DICTIONARY.route && entryCurrent && routeResumed &&
    !onboardingVisible && !placementPending && activityResumed && windowFocused &&
    !keyboardVisible && dictionaryIdle && !competingModal

/** A navigation away-and-back still retires an old countdown, even for the same entry. */
internal fun exactIntroPromptRoute(renderedGeneration: Any, currentGeneration: Any): Boolean =
    renderedGeneration === currentGeneration

private class IntroDictionarySurface(val entry: NavBackStackEntry, val viewModel: SearchViewModel)

data class LaunchRequest(
    val query: String = "",
    val entryId: Long? = null,
    val openPractice: Boolean = false,
    val openSearch: Boolean = false,
    val referralCode: String = "",
    val challengeCode: String = "",
    val duelInviteCode: String = "",
    val grammarTargetId: String = "",
    val watchLessonId: String = "",
    val seq: Long = 0L,
)

/**
 * External social values have no verified preview/consent or learner-bound write
 * authority yet. Never queue them or reinterpret mixed input as local navigation.
 * Keep the ingress sequence so a rejected request cannot revive an older route.
 */
internal fun LaunchRequest.localNavigationOnly(): LaunchRequest =
    if (referralCode.isNotEmpty() || challengeCode.isNotEmpty() || duelInviteCode.isNotEmpty()) {
        LaunchRequest(seq = seq)
    } else {
        this
    }

/**
 * One explicit positive-sequence external search is delivered only once in
 * this Activity composition. Observe every newer request, even non-search
 * navigation, so a departed or delayed Dictionary effect cannot revive it.
 * Android reserves sequence zero for recreation; it has no new authority.
 */
internal class ExternalSearchDelivery {
    private var newestSequence = 0L
    private var pending: LaunchRequest? = null

    private fun isSearch(request: LaunchRequest): Boolean =
        request.query.isNotBlank() && request.entryId?.let { it > 0L } != true &&
            request.grammarTargetId.isBlank() && request.watchLessonId.isBlank() &&
            !request.openPractice && request.localNavigationOnly() == request

    fun observe(request: LaunchRequest) {
        when {
            request.seq > newestSequence -> {
                newestSequence = request.seq
                pending = request.takeIf(::isSearch)
            }
            request.seq == newestSequence && pending != null && pending != request -> {
                // A sequence identifies one immutable delivery, not a new input.
                pending = null
            }
        }
    }

    fun take(rendered: LaunchRequest, current: LaunchRequest, dictionaryCurrent: Boolean): String? {
        observe(current)
        if (!dictionaryCurrent || current.seq <= 0L || current.seq != newestSequence ||
            rendered != current || pending != current) return null
        pending = null
        return current.query
    }
}

internal enum class WordGameLaunchFeedback { CALLBACK, UNAVAILABLE, SILENT }

/** No generic launch error may appear on a departed route or successor learner. */
internal fun wordGameLaunchFeedback(
    success: Boolean, routeCurrent: Boolean, hasCallback: Boolean, sameMount: Boolean,
): WordGameLaunchFeedback = when {
    hasCallback && (success || routeCurrent) -> WordGameLaunchFeedback.CALLBACK
    !success && routeCurrent && sameMount && !hasCallback -> WordGameLaunchFeedback.UNAVAILABLE
    else -> WordGameLaunchFeedback.SILENT
}

@Composable
internal fun TajikDictionaryRoot(
    container: AppContainer,
    launchRequest: LaunchRequest = LaunchRequest(),
    privateCallIngress: PrivateCallIngress<PrivateCallMountedOwner>? = null,
) {
    val localLaunchRequest = launchRequest.localNavigationOnly()
    val latestLocalLaunchRequest by rememberUpdatedState(localLaunchRequest)
    val externalSearchDelivery = remember { ExternalSearchDelivery() }
    SideEffect { externalSearchDelivery.observe(localLaunchRequest) }
    val navController = rememberNavController()
    val context = LocalContext.current
    val wordGameTickets = remember { WordGameLaunchTickets() }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = TopTab.entries.any { it.route == currentRoute }

    var defaultTabApplied by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        runCatching { SupabaseSyncClient.fetchRemoteConfigCached(container.settings) }
    }
    LaunchedEffect(localLaunchRequest.seq) {
        if (localLaunchRequest.seq == 0L) return@LaunchedEffect
        val entryId = localLaunchRequest.entryId
        if (entryId != null && entryId > 0L) {
            navController.navigate("entry/$entryId") { launchSingleTop = true }
        } else if (localLaunchRequest.grammarTargetId.isNotBlank()) {
            val gId = localLaunchRequest.grammarTargetId
            if ("-T" in gId) {
                navController.navigate("grammar_topic/${Uri.encode(gId)}?step=0") { launchSingleTop = true }
            } else {
                navController.navigate("grammar?unitId=${Uri.encode(gId)}") { launchSingleTop = true }
            }
        } else if (localLaunchRequest.watchLessonId.isNotBlank()) {
            // Video catalog is intentionally unavailable in this release. Do not open a hidden player.
        } else if (localLaunchRequest.openPractice) {
            // External/widget launches cannot name a rendered learner. Ask through Learn.
            navController.navigate(TopTab.LEARN.route) { launchSingleTop = true }
        } else if (localLaunchRequest.openSearch || localLaunchRequest.query.isNotBlank()) {
            navController.navigate(TopTab.DICTIONARY.route) {
                popUpTo(navController.graph.findStartDestination().id)
                launchSingleTop = true
            }
        }
    }

    // Decided once per launch (iOS `RootView.checkOnboarding`): legacy settings or any saved history,
    // favorites or flashcard progress mean an existing user, who never sees onboarding.
    var showOnboarding by rememberSaveable { mutableStateOf(false) }
    var onboardingChecked by rememberSaveable { mutableStateOf(false) }
    // A successful current intro completion creates this in memory exactly once.
    // Never restore it on process/activity recreation or existing-install startup.
    var introNotificationPrompt by remember(container) { mutableStateOf<OnboardingNotificationOrigin?>(null) }
    var introRouteGeneration by remember(navController) { mutableStateOf(Any()) }
    var introDictionarySurface by remember(navController) { mutableStateOf<IntroDictionarySurface?>(null) }
    DisposableEffect(navController) {
        val observer = NavController.OnDestinationChangedListener { _, _, _ -> introRouteGeneration = Any() }
        navController.addOnDestinationChangedListener(observer)
        onDispose { navController.removeOnDestinationChangedListener(observer) }
    }
    val scope = rememberCoroutineScope()

    fun openWordGame(
        entry: NavBackStackEntry,
        original: WordGameLaunchSnapshot,
        source: GameDeckSource,
        roundSize: Int? = null,
        starter: Boolean = false,
        priorityIds: List<Long> = emptyList(),
        comebackAtMs: Long? = null,
        homeReviewAtMs: Long? = null,
        dictionaryOrigin: DictionaryStudyOrigin? = null,
        onLaunchResult: ((Boolean) -> Unit)? = null,
    ) {
        fun stillHere(): Boolean = navController.currentBackStackEntry === entry &&
            entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        val launchFrame = container.settings.practicePresentation.value
        var reported = false
        fun report(success: Boolean) {
            if (reported) return
            reported = true
            val routeCurrent = stillHere()
            val sameMount = !success && onLaunchResult == null && routeCurrent &&
                container.userData.isCurrentReaderLibraryMount(
                    original.receipt, launchFrame, original.receipt.mountedStore.witness,
                )
            when (wordGameLaunchFeedback(success, routeCurrent, onLaunchResult != null, sameMount)) {
                WordGameLaunchFeedback.CALLBACK -> onLaunchResult?.invoke(success)
                WordGameLaunchFeedback.UNAVAILABLE ->
                    Toast.makeText(context, R.string.wordgame_session_unavailable, Toast.LENGTH_SHORT).show()
                WordGameLaunchFeedback.SILENT -> Unit
            }
        }
        val frozenIds = priorityIds.toList()
        if (frozenIds.isNotEmpty()) {
            if ((comebackAtMs == null) == (homeReviewAtMs == null) || starter || roundSize != frozenIds.size) return report(false)
            if (homeReviewAtMs != null) {
                if (source != GameDeckSource.DueReviews || frozenIds.size > 5 || frozenIds.distinct().size != frozenIds.size ||
                    !todayReviewRows(original.rows.flashcards, original.settings.owner.mode, homeReviewAtMs)
                        .map { it.entryId }.containsAll(frozenIds)) return report(false)
            } else {
                val whenRendered = comebackAtMs ?: return report(false)
                if (source != GameDeckSource.SmartMix || frozenIds.size > 7 ||
                    sourceComebackPlan(original, whenRendered)?.cardIds != frozenIds) return report(false)
            }
        } else if (comebackAtMs != null || homeReviewAtMs != null) return report(false)
        if (!stillHere()) return report(false)
        if (dictionaryOrigin != null) {
            if (dictionaryOrigin.owner != original.settings.owner) return report(false)
            if (!dictionaryLaunchRequiresNoMutation(dictionaryOrigin, original.settings.owner)) {
                // A transient launch cannot guarantee revocation before a DataStore commit.
                // The learner must explicitly choose their study direction before retrying.
                return report(false)
            }
        }

        val operation = WordGameLaunchOperation()
        var pendingJob: Job? = null
        fun revoke() {
            operation.revoke()
            pendingJob?.cancel()
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY
            ) revoke()
        }
        val destinationObserver = NavController.OnDestinationChangedListener { controller, _, _ ->
            if (controller.currentBackStackEntry !== entry) revoke()
        }
        var observing = true
        fun stopObserving() {
            if (observing) {
                observing = false
                entry.lifecycle.removeObserver(lifecycleObserver)
                navController.removeOnDestinationChangedListener(destinationObserver)
            }
        }
        entry.lifecycle.addObserver(lifecycleObserver)
        navController.addOnDestinationChangedListener(destinationObserver)
        if (!stillHere() || !operation.isActive()) {
            stopObserving()
            revoke()
            return report(false)
        }

        pendingJob = scope.launch {
            try {
                val userData = container.userData
                val settings = container.settings
                suspend fun ownerCurrent(): Boolean {
                    var valid = false
                    val admitted = userData.withCurrentLearnOwnerReceipt(original.receipt) {
                        valid = operation.isActive()
                    }
                    return admitted && valid
                }
                suspend fun directionCurrent(): Boolean {
                    val origin = dictionaryOrigin ?: return operation.isActive()
                    var valid = false
                    val admitted = settings.withCurrentDictionaryStudyOrigin(origin) {
                        valid = operation.isActive()
                    }
                    return admitted && valid
                }
                if (!operation.isActive() || !ownerCurrent() || !directionCurrent() || !stillHere()) return@launch

                val fresh = userData.readWordGameLaunchSnapshot(
                    original.receipt, includeSaved = original.rows.savedEntryIds != null,
                ) ?: return@launch
                if (source == GameDeckSource.Saved &&
                    (original.rows.savedFavorites == null || original.rows.savedFavorites != fresh.rows.savedFavorites)
                ) return@launch
                if (source == GameDeckSource.WeakWords && original.rows.flashcards != fresh.rows.flashcards) return@launch
                if (homeReviewAtMs != null) {
                    val observedAt = System.currentTimeMillis()
                    val exactDue = todayReviewRows(fresh.rows.flashcards, fresh.settings.owner.mode, observedAt)
                    if (observedAt < homeReviewAtMs || fresh != original ||
                        !exactDue.map { it.entryId }.containsAll(frozenIds) || frozenIds.any { id ->
                            fresh.rows.flashcards.singleOrNull { it.entryId == id } !=
                                original.rows.flashcards.singleOrNull { it.entryId == id }
                        }) return@launch
                }
                val ticket = WordGameLaunchTicket(original, source, roundSize, starter, frozenIds, dictionaryOrigin)
                if (!ticket.acceptsPriorityIn(fresh)) return@launch
                if (!ownerCurrent() || !directionCurrent() || !operation.isActive() || !stillHere()) return@launch

                // No suspension from final main-thread entry check to ticket issuance.
                // Remove observers before the expected navigation itself departs this entry.
                stopObserving()
                val key = wordGameTickets.issue(ticket)
                try {
                    navController.navigate("game/$key") { launchSingleTop = true }
                    report(true)
                } catch (failure: Exception) {
                    wordGameTickets.discard(key)
                    throw failure
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed prepare/navigation is not success and must not crash
                // the default Learn/Saved/Topic/Sprint callers.
                report(false)
            } finally {
                if (!reported) report(false)
                operation.revoke()
                stopObserving()
            }
        }
        if (!operation.isActive()) pendingJob?.cancel()
    }

    LaunchedEffect(Unit) {
        if (onboardingChecked) return@LaunchedEffect
        val settings = container.settings
        if (!settings.hasCompletedOnboarding.first()) {
            val userData = container.userData
            val hasUsage = userData.history.first().isNotEmpty() ||
                userData.favorites.first().isNotEmpty() ||
                userData.flashcards.first().isNotEmpty()
            if (hasUsage) {
                settings.setHasCompletedOnboarding(true)
            } else {
                // Persist the new pair exclusively for an untouched introductory cohort.
                // Explicit false and the dictionary default are one settings transaction.
                showOnboarding = settings.beginFreshOnboarding()
            }
        }
        onboardingChecked = true
    }

    // Ads (consent first) start only once onboarding — and the placement test, if chosen — is over.
    val activity = LocalActivity.current
    val introLifecycle = (activity as? LifecycleOwner)?.lifecycle
    var introPermissionOutstanding by remember(container, activity) { mutableStateOf<OnboardingNotificationOrigin?>(null) }
    var introPermissionGrant by remember(container, activity) { mutableStateOf<OnboardingNotificationOrigin?>(null) }
    var introResumed by remember(introLifecycle) { mutableStateOf(introLifecycle?.currentState == Lifecycle.State.RESUMED) }
    val introPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val request = introPermissionOutstanding
        introPermissionOutstanding = null
        // No grant or no original request means no settings write. This survives
        // the OS permission sheet's normal temporary pause, but not full departure.
        if (granted && request != null) introPermissionGrant = request
    }
    DisposableEffect(introLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            introResumed = introLifecycle?.currentState == Lifecycle.State.RESUMED
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY)
                introNotificationPrompt = null
            if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) {
                introPermissionOutstanding = null
                introPermissionGrant = null
            }
        }
        introLifecycle?.addObserver(observer)
        onDispose {
            introLifecycle?.removeObserver(observer)
            introNotificationPrompt = null
            introPermissionOutstanding = null
            introPermissionGrant = null
        }
    }
    LaunchedEffect(introPermissionGrant, introResumed, activity) {
        val request = introPermissionGrant ?: return@LaunchedEffect
        if (!introResumed || activity == null || introLifecycle == null) return@LaunchedEffect
        try {
            container.settings.applyAmbientReminderChoice(request.choice, request.receipt.settingsOwner, request.frame,
                current = {
                    introPermissionGrant === request && introLifecycle.currentState == Lifecycle.State.RESUMED &&
                        !activity.isFinishing && !activity.isDestroyed &&
                        container.userData.isCurrentReaderLibraryMount(request.receipt, request.frame, request.receipt.mountedStore.witness) &&
                        ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                }, enabled = true, onlyUntouchedOnboardingGrant = true)
        } finally {
            if (introPermissionGrant === request) introPermissionGrant = null
        }
        // The existing committed ambientReminderChoices observer reconciles only local alarms.
    }
    var adsWaitForPlacement by rememberSaveable { mutableStateOf(false) }
    var placementSeen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(onboardingChecked, showOnboarding, adsWaitForPlacement, currentRoute) {
        if (!onboardingChecked || showOnboarding) return@LaunchedEffect
        if (adsWaitForPlacement) {
            if (currentRoute == "placement") placementSeen = true
            if (!placementSeen || currentRoute == "placement") return@LaunchedEffect
            adsWaitForPlacement = false
        }
    }

    // Consent and SDK admission use the registered actual mounted learner store,
    // never the UI's fallback profile or a cached learner ID. Keep stable owner
    // identity across a legitimate SDK modal's temporary focus loss.
    val adsOwner by container.settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val adsFrame by container.settings.practicePresentation.collectAsStateWithLifecycle()
    val adsMountWitness by container.userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    val adsWindowFocused = LocalWindowInfo.current.isWindowFocused
    val adsActivityOwner = activity as? LifecycleOwner
    var adsActivityResumed by remember(activity) {
        mutableStateOf(adsActivityOwner?.lifecycle?.currentState == Lifecycle.State.RESUMED)
    }
    DisposableEffect(adsActivityOwner) {
        val owner = adsActivityOwner
        val observer = LifecycleEventObserver { _, _ ->
            adsActivityResumed = owner?.lifecycle?.currentState == Lifecycle.State.RESUMED
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    var adsAuthority by remember(container, activity) { mutableStateOf<AdsManager.AdultAuthority?>(null) }
    LaunchedEffect(container, activity, adsOwner, adsFrame, adsMountWitness) {
        val expected = adsOwner
        val frame = adsFrame
        val witness = adsMountWitness
        if (expected == null || !expected.admitsAdultFeature ||
            witness == null || activity == null || adsActivityOwner == null || !frame.allows(expected)) {
            // No registered adult proof: no authority is bound. Do not let an
            // unknown/stale root revoke another valid root's lease merely by
            // setting a process-global child flag.
            if (expected?.registered == true && expected.kind == ProfileKind.CHILD &&
                container.settings.practicePresentation.value === frame && frame.allows(expected)) {
                AdsManager.isChildProfileActive = true
            }
            return@LaunchedEffect
        }
        val receipt = container.userData.captureLearnOwnerReceipt(expected) ?: return@LaunchedEffect
        currentCoroutineContext().ensureActive()
        if (!container.userData.isCurrentAdMount(receipt, frame, witness) || adsOwner != expected) return@LaunchedEffect
        var mounted = true
        fun stable(): Boolean = mounted && adsOwner == expected &&
            container.userData.isCurrentAdMount(receipt, frame, witness) &&
            !activity.isFinishing && !activity.isDestroyed
        val authority = AdsManager.AdultAuthority(
            stillCurrent = ::stable,
            mayDispatch = {
                stable() && onboardingChecked && !showOnboarding && !adsWaitForPlacement &&
                    navController.currentBackStackEntry?.destination?.route != "placement" &&
                    adsActivityOwner.lifecycle.currentState == Lifecycle.State.RESUMED && activity.hasWindowFocus()
            },
        )
        if (!stable()) return@LaunchedEffect
        AdsManager.isChildProfileActive = false
        AdsManager.bindAdultAuthority(authority)
        adsAuthority = authority
        try {
            awaitCancellation()
        } finally {
            mounted = false
            AdsManager.releaseAdultAuthority(authority)
            if (adsAuthority === authority) adsAuthority = null
        }
    }
    val plusActive by container.settings.plusActive.collectAsStateWithLifecycle(initialValue = true)
    val adsRemoved by container.settings.adsRemovedEffective.collectAsStateWithLifecycle(initialValue = true)
    LaunchedEffect(plusActive, adsRemoved) { AdsManager.isAdsSuppressed = plusActive || adsRemoved }
    // Automatic UMP/SDK startup belongs to the exact admitted InlineBanner surface,
    // not this route-wide root (active exercises/matchmaking must never trigger it).
    val activeProfile by container.settings.activeProfile.collectAsStateWithLifecycle(initialValue = LearnerProfile.defaultProfile())
    // Private links never use LaunchRequest or saved navigation arguments.
    // The prior genuinely mounted owner must have been observed before paused
    // onNewIntent; a new unrelated learner cannot adopt that pending link.
    val rootVisit = remember { Any() }
    val privateOwner by container.settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val privateFrame by container.settings.practicePresentation.collectAsStateWithLifecycle()
    val privateLanguage by container.settings.appLanguage.collectAsStateWithLifecycle(initialValue = "en")
    var privateMounted by remember(privateOwner, privateFrame, rootVisit) { mutableStateOf<PrivateCallMountedOwner?>(null) }
    LaunchedEffect(privateCallIngress, privateOwner, privateFrame, rootVisit) {
        val expected = privateOwner ?: return@LaunchedEffect
        val frame = privateFrame
        if (privateCallIngress == null || !expected.admitsAdultFeature || !frame.allows(expected)) return@LaunchedEffect
        val receipt = container.userData.captureLearnOwnerReceipt(expected) ?: return@LaunchedEffect
        if (container.settings.practicePresentation.value === frame && frame.allows(receipt.settingsOwner) &&
            receipt.settingsOwner == expected && privateOwner == expected) {
            privateMounted = PrivateCallMountedOwner(receipt, frame, rootVisit)
        }
    }
    val ingressForeground = if (privateCallIngress != null) {
        privateCallIngress.foreground.collectAsStateWithLifecycle().value
    } else false
    val privateOffer = if (privateCallIngress != null) {
        privateCallIngress.offer.collectAsStateWithLifecycle().value
    } else null
    val privateColdOffer = if (privateCallIngress != null) {
        privateCallIngress.coldOffer.collectAsStateWithLifecycle().value
    } else null
    var privateProfileResolved by remember { mutableStateOf(false) }
    LaunchedEffect(container.settings) {
        container.settings.activeProfile.first()
        container.settings.generalLearningOwnership.first()
        privateProfileResolved = true
    }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    fun mountedPrivateCurrent(mounted: PrivateCallMountedOwner): Boolean =
        privateMounted === mounted && mounted.rootVisit === rootVisit &&
            mounted.receipt.settingsOwner == privateOwner && mounted.receipt.settingsOwner.admitsAdultFeature &&
            mounted.receipt.profileId == activeProfile.id && !activeProfile.isChild &&
            container.settings.practicePresentation.value === mounted.frame &&
            mounted.frame.allows(mounted.receipt.settingsOwner)
    fun privateRouteCurrent(entry: NavBackStackEntry): Boolean =
        onboardingChecked && !showOnboarding && navController.currentBackStackEntry === entry &&
            TopTab.entries.any { it.route == entry.destination.route } &&
            entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            (activity as? LifecycleOwner)?.lifecycle?.currentState == Lifecycle.State.RESUMED &&
            activity?.hasWindowFocus() == true && ingressForeground
    if (privateCallIngress != null) {
        DisposableEffect(privateCallIngress, navController, rootVisit) {
            val observer = NavController.OnDestinationChangedListener { controller, destination, _ ->
                privateCallIngress.routeChanged(controller.currentBackStackEntry, destination.route == TopTab.DUELS.route)
            }
            navController.addOnDestinationChangedListener(observer)
            onDispose {
                navController.removeOnDestinationChangedListener(observer)
                privateCallIngress.retireObservation()
            }
        }
        SideEffect {
            val mount = privateMounted?.takeIf(::mountedPrivateCurrent)
            val entry = backStackEntry?.takeIf { e ->
                onboardingChecked && !showOnboarding && TopTab.entries.any { it.route == e.destination.route }
            }
            // Keep the exact prior observation through Android's mandatory
            // delivery pause only. Never create a replacement while paused.
            privateCallIngress.observe(mount, entry,
                entry != null && windowFocused && privateRouteCurrent(entry))
        }
        LaunchedEffect(
            privateCallIngress,
            privateColdOffer,
            privateMounted,
            backStackEntry,
            onboardingChecked,
            showOnboarding,
            privateProfileResolved,
            privateOwner,
            activeProfile.id,
            activeProfile.isChild,
            ingressForeground,
            windowFocused,
            adsWaitForPlacement,
            currentRoute,
        ) {
            if (privateColdOffer == null) return@LaunchedEffect
            val startupResolved = onboardingChecked && (showOnboarding || privateProfileResolved)
            val adultRegistered = privateOwner?.admitsAdultFeature == true &&
                !activeProfile.isChild
            val noCompetingModal = !showOnboarding && !adsWaitForPlacement && currentRoute != "placement" &&
                TopTab.entries.any { it.route == currentRoute }
            val mount = privateMounted?.takeIf(::mountedPrivateCurrent)
            val entry = backStackEntry?.takeIf { e -> privateRouteCurrent(e) && windowFocused }
            privateCallIngress.bindColdOffer(
                owner = mount,
                route = entry,
                startupResolved = startupResolved,
                adultRegistered = adultRegistered,
                noCompetingModal = noCompetingModal,
            )
        }
    }
    val renderedPrivateOwner = privateMounted
    val renderedPrivateEntry = backStackEntry
    val visiblePrivateOffer = privateOffer?.takeIf { offer ->
        privateCallIngress != null && renderedPrivateOwner != null && renderedPrivateEntry != null &&
            windowFocused && mountedPrivateCurrent(renderedPrivateOwner) && privateRouteCurrent(renderedPrivateEntry) &&
            privateCallIngress.canOffer(offer, renderedPrivateOwner, renderedPrivateEntry)
    }
    val visibleTabs = remember(activeProfile.isChild) {
        if (activeProfile.isChild) {
            listOf(TopTab.LEARN, TopTab.DICTIONARY, TopTab.READ)
        } else {
            TopTab.entries.toList()
        }
    }
    var pendingDictionarySegment by rememberSaveable { mutableStateOf<DictionarySegment?>(null) }
    var pendingGrammarUnitId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(onboardingChecked, showOnboarding) {
        if (!onboardingChecked || showOnboarding || defaultTabApplied) return@LaunchedEffect
        defaultTabApplied = true
        if (localLaunchRequest.entryId != null || localLaunchRequest.query.isNotBlank() || localLaunchRequest.openPractice || localLaunchRequest.openSearch || localLaunchRequest.grammarTargetId.isNotBlank() || localLaunchRequest.watchLessonId.isNotBlank()) {
            return@LaunchedEffect
        }
        if (activeProfile.isChild) {
            navController.navigate(TopTab.LEARN.route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (com.shohlabs.langlearn.BuildConfig.PLAY_BILLING_ENABLED) activity?.let { scope.launch { BillingManager.restorePurchases(container.settings, it) } }
        activity?.applicationContext?.let { appCtx ->
            scope.launch { AmbientLessonScheduler.reconcile(appCtx, container.settings) }
        }
    }
    val reminderChoice by container.settings.ambientReminderChoices.collectAsStateWithLifecycle(initialValue = null)
    LaunchedEffect(container.settings, activity, reminderChoice) {
        activity?.applicationContext?.let { appCtx ->
            // Read and admit one actual committed configuration in the scheduler.
            // Rendering/default flow observations cannot schedule an old choice.
            AmbientLessonScheduler.reconcile(appCtx, container.settings)
        }
    }
    val imeVisible = isImeVisible()
    // Preserve the same fresh-intro request across temporary in-app navigation,
    // but arrange a new full countdown only after the exact idle dictionary route returns.
    val dictionarySurface = introDictionarySurface
    val dictionaryQuery = if (dictionarySurface != null)
        dictionarySurface.viewModel.query.collectAsStateWithLifecycle().value else null
    val routeState = backStackEntry?.lifecycle?.currentStateFlow
    val routeResumed = if (routeState != null)
        routeState.collectAsStateWithLifecycle().value == Lifecycle.State.RESUMED else false
    val pendingPrivatePreview = if (privateCallIngress != null)
        privateCallIngress.destinationPreview.collectAsStateWithLifecycle().value != null else false
    val competingIntroModal = visiblePrivateOffer != null || privateOffer != null ||
        privateColdOffer != null || pendingPrivatePreview
    val renderedIntroGeneration = introRouteGeneration
    val introSurfaceAllowed = permitsFreshIntroNotificationSurface(
        currentRoute, dictionarySurface?.entry === backStackEntry && backStackEntry != null,
        routeResumed, showOnboarding, adsWaitForPlacement, introResumed,
        windowFocused, imeVisible, dictionaryQuery?.isBlank() == true, competingIntroModal,
    )
    val latestIntroSurfaceAllowed by rememberUpdatedState(introSurfaceAllowed)
    // Owner/mount invalidation is not a temporary competing route; do not
    // keep a request that could be resurrected on return. The actual choice
    // is re-read under the settings fence rather than trusting a flow sample.
    LaunchedEffect(introNotificationPrompt, activity, introLifecycle, adsOwner, adsFrame, adsMountWitness) {
        val request = introNotificationPrompt ?: return@LaunchedEffect
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || activity == null || introLifecycle == null ||
            !container.userData.isCurrentReaderLibraryMount(request.receipt, request.frame, request.receipt.mountedStore.witness) ||
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) introNotificationPrompt = null
    }
    LaunchedEffect(introNotificationPrompt, activity, introLifecycle, introSurfaceAllowed,
        dictionarySurface, backStackEntry, renderedIntroGeneration) {
        val request = introNotificationPrompt ?: return@LaunchedEffect
        val entry = backStackEntry ?: return@LaunchedEffect
        val surface = dictionarySurface ?: return@LaunchedEffect
        if (!introSurfaceAllowed || activity == null || introLifecycle == null ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@LaunchedEffect

        fun ownerCurrent(): Boolean = introNotificationPrompt === request &&
            container.userData.isCurrentReaderLibraryMount(request.receipt, request.frame, request.receipt.mountedStore.witness)
        fun safeNow(): Boolean = latestIntroSurfaceAllowed &&
            exactIntroPromptRoute(renderedIntroGeneration, introRouteGeneration) &&
            introDictionarySurface === surface && surface.entry === entry &&
            navController.currentBackStackEntry === entry &&
            entry.destination.route == TopTab.DICTIONARY.route &&
            entry.lifecycle.currentState == Lifecycle.State.RESUMED &&
            surface.viewModel.query.value.isBlank() && !showOnboarding && !adsWaitForPlacement &&
            introLifecycle.currentState == Lifecycle.State.RESUMED && !activity.isFinishing &&
            !activity.isDestroyed && activity.hasWindowFocus() &&
            privateCallIngress?.offer?.value == null && privateCallIngress?.coldOffer?.value == null &&
            privateCallIngress?.destinationPreview?.value == null
        delay(3_000L)
        if (!ownerCurrent()) {
            if (introNotificationPrompt === request) introNotificationPrompt = null
            return@LaunchedEffect
        }
        if (!safeNow()) return@LaunchedEffect // navigation/keyboard/modal defers, never dispatches
        // Current permission and exact untouched owner/choice are re-read under
        // the settings fence immediately before synchronous OS dispatch.
        val admitted = container.settings.admitAmbientReminderChoice(request.choice, request.receipt.settingsOwner, request.frame,
            current = {
                ownerCurrent() && safeNow() && introPermissionOutstanding == null &&
                    ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            }, onlyUntouchedOnboardingPrompt = true) {
            introNotificationPrompt = null
            introPermissionOutstanding = request
            try { introPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
            catch (_: Exception) { if (introPermissionOutstanding === request) introPermissionOutstanding = null }
        }
        // A route/window transition during the suspended admission is temporary;
        // a still-idle denial or invalid owner is terminal for this one-shot request.
        if (!admitted && introNotificationPrompt === request && (!ownerCurrent() || safeNow()))
            introNotificationPrompt = null
    }
    // Do not start a competing banner-triggered UMP modal while the fresh
    // dictionary owns this pending intro permission or its OS result.
    val introOwnsDictionary = currentRoute == TopTab.DICTIONARY.route &&
        (introPermissionOutstanding != null || introPermissionGrant != null ||
            (introNotificationPrompt != null && dictionaryQuery?.isBlank() != false))
    val rootAdEntry = backStackEntry
    val rootAllowsInlineAds = BuildConfig.ADS_ENABLED && adsAuthority != null && onboardingChecked && !showOnboarding &&
        !adsWaitForPlacement && !activeProfile.isChild && !plusActive && !adsRemoved &&
        !imeVisible && adsActivityResumed && adsWindowFocused && visiblePrivateOffer == null && !introOwnsDictionary
    val inlineAdmission: (AdPlacement) -> Boolean = remember(navController, rootAdEntry, rootAllowsInlineAds) {
        { placement ->
            rootAllowsInlineAds && rootAdEntry != null && navController.currentBackStackEntry === rootAdEntry &&
                placement.matchesRoute(rootAdEntry.destination.route) &&
                onboardingChecked && !showOnboarding && !adsWaitForPlacement &&
                !(navController.currentBackStackEntry?.destination?.route == TopTab.DICTIONARY.route &&
                    (introPermissionOutstanding != null || introPermissionGrant != null ||
                        (introNotificationPrompt != null && introDictionarySurface?.viewModel?.query?.value?.isBlank() != false))) &&
                !activeProfile.isChild && !plusActive && !adsRemoved &&
                privateCallIngress?.offer?.value == null && privateCallIngress?.coldOffer?.value == null &&
                privateCallIngress?.destinationPreview?.value == null
        }
    }

    val responsiveLayout = LocalResponsiveLayout.current
    val useNavigationRail = showBottomBar && responsiveLayout.useNavigationRail

    Box(Modifier.fillMaxSize()) {
    KeyboardDismissRoot { dismissModifier ->
    Scaffold(
        modifier = dismissModifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0.dp),
        bottomBar = {
            if (showBottomBar) {
                Column {
                    if (visiblePrivateOffer != null && privateCallIngress != null &&
                        renderedPrivateOwner != null && renderedPrivateEntry != null) {
                        val offered = visiblePrivateOffer
                        val owner = renderedPrivateOwner
                        val entry = renderedPrivateEntry
                        Row(
                            modifier = if (useNavigationRail) Modifier.navigationBarsPadding() else Modifier,
                        ) {
                            TextButton(onClick = {
                                scope.launch {
                                    fun current(): Boolean = mountedPrivateCurrent(owner) && privateRouteCurrent(entry)
                                    if (!current() || !privateCallIngress.canOffer(offered, owner, entry)) return@launch
                                    var consumed: PrivateCallIngress.Preview<PrivateCallMountedOwner>? = null
                                    val admitted = container.userData.withCurrentLearnOwnerReceipt(owner.receipt) {
                                        if (current()) consumed = privateCallIngress.consume(offered, owner, entry)
                                    }
                                    val preview = consumed ?: return@launch
                                    if (!admitted || !current() || !privateCallIngress.beginDestination(preview, owner, entry)) {
                                        privateCallIngress.discardPreview(preview)
                                        return@launch
                                    }
                                    try {
                                        // No bearer, claim, room or service call: generic preview only.
                                        navController.navigate(TopTab.DUELS.route) { launchSingleTop = true }
                                        val destination = navController.currentBackStackEntry
                                        if (!privateCallIngress.finishDestination(preview, destination,
                                                destination?.destination?.route == TopTab.DUELS.route)) return@launch
                                    } catch (failure: RuntimeException) {
                                        privateCallIngress.discardPreview(preview)
                                    }
                                }
                            }) { Text(privateCallOpenLabel(privateLanguage)) }
                            TextButton(onClick = { privateCallIngress.dismiss(offered) }) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    }
                    if (!useNavigationRail) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            tonalElevation = 0.dp,
                        ) {
                            visibleTabs.forEach { tab ->
                                val selected = backStackEntry?.destination?.hierarchy?.any { it.route == tab.route } == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = null,
                                        )
                                    },
                                    label = {
                                        Text(
                                            stringResource(tab.labelRes),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        val openEntry: (Long) -> Unit = { id -> navController.navigate("entry/$id") }
        val openTopic: (String) -> Unit = { topic -> navController.navigate("topic/${Uri.encode(topic)}") }
        val navigateBackOrHome: () -> Unit = {
            if (!navController.popBackStack()) {
                if (navController.currentDestination?.route != TopTab.DICTIONARY.route) {
                    navController.navigate(TopTab.DICTIONARY.route) {
                        popUpTo(navController.graph.id) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }
        }

        CompositionLocalProvider(LocalInlineAdAdmission provides inlineAdmission) {
        Row(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (useNavigationRail) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
                    modifier = Modifier.fillMaxHeight(),
                ) {
                    Spacer(Modifier.weight(1f))
                    visibleTabs.forEach { tab ->
                        val selected = backStackEntry?.destination?.hierarchy?.any { it.route == tab.route } == true
                        NavigationRailItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = null,
                                )
                            },
                            label = {
                                Text(
                                    stringResource(tab.labelRes),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
                VerticalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                )
            }
        NavHost(
            navController = navController,
            startDestination = TopTab.DICTIONARY.route,
            modifier = Modifier.weight(1f).fillMaxHeight(),
            enterTransition = { fadeIn(animationSpec = tween(180)) },
            exitTransition = { fadeOut(animationSpec = tween(140)) },
        ) {
            composable(TopTab.DICTIONARY.route) { entry ->
                val dictOrigin by container.settings.dictionaryStudyOrigin.collectAsStateWithLifecycle(initialValue = null)
                val renderedDictionaryOrigin = dictOrigin
                val savedSource = rememberWordGameSourceSnapshot(container.userData, container.settings, includeSaved = true)
                val vm: SearchViewModel = viewModel(
                    factory = SearchViewModel.Factory(
                        dictionary = container.dictionary,
                        userData = container.userData,
                        settings = container.settings,
                        // Search state belongs to this ViewModel. Only the mounted
                        // one-use receipt below may inject an external query.
                        initialQuery = "",
                    ),
                )
                DisposableEffect(entry, vm) {
                    val surface = IntroDictionarySurface(entry, vm)
                    introDictionarySurface = surface
                    onDispose { if (introDictionarySurface === surface) introDictionarySurface = null }
                }
                LaunchedEffect(localLaunchRequest.seq, backStackEntry) {
                    externalSearchDelivery.take(
                        rendered = localLaunchRequest,
                        current = latestLocalLaunchRequest,
                        dictionaryCurrent = navController.currentBackStackEntry === entry,
                    )?.let(vm::onQueryChange)
                }
                SearchScreen(
                    viewModel = vm,
                    userData = container.userData,
                    onEntryClick = openEntry,
                    practiceSnapshot = savedSource?.takeIf { it.settings.owner == renderedDictionaryOrigin?.owner },
                    onPracticeSaved = { snapshot ->
                        renderedDictionaryOrigin?.let { origin ->
                            openWordGame(entry, snapshot, GameDeckSource.Saved, dictionaryOrigin = origin)
                        }
                    },
                    initialSegment = pendingDictionarySegment,
                    onInitialSegmentConsumed = { pendingDictionarySegment = null },
                    headerActions = {
                        HeaderProfileActions(
                            onOpenYou = { navController.navigate("you") },
                            isChildProfile = activeProfile.isChild,
                        )
                    },
                    todayDashboard = if (!activeProfile.isChild) {
                        { showWordFallbackBanner ->
                            TodayDashboardSection(
                                showWordFallbackBanner = showWordFallbackBanner,
                                userData = container.userData,
                                settings = container.settings,
                                dictionary = container.dictionary,
                                onStartHomeReview = { snapshot, ids, reviewedAt, result ->
                                    openWordGame(entry, snapshot, GameDeckSource.DueReviews, ids.size,
                                        priorityIds = ids, homeReviewAtMs = reviewedAt, onLaunchResult = result)
                                },
                                onOpenPlacement = { navController.navigate("placement") },
                                onStartComeback = { snapshot, cardIds, comebackAtMs ->
                                    if (cardIds.isNotEmpty() && cardIds.size <= 7) {
                                        openWordGame(entry, snapshot, GameDeckSource.SmartMix,
                                            cardIds.size, false, cardIds, comebackAtMs)
                                    }
                                },
                                onOpenListening = { navController.navigate("listening") },
                                onOpenReader = { navController.navigate("reader_dictionary") },
                                onOpenGrammarFsrsReview = { navController.navigate("grammar_test/fsrs_review/interleaved") },
                                onOpenGrammarUnit = { unitId ->
                                    pendingGrammarUnitId = unitId
                                    navController.navigate(TopTab.GRAMMAR.route) {
                                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                onOpenGrammarRoadmap = {
                                    navController.navigate(TopTab.GRAMMAR.route) {
                                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                onOpenGrammarTopic = { topicId -> navController.navigate("grammar_topic/${Uri.encode(topicId)}?step=0") },
                                onOpenWritingStudio = { navController.navigate("writing_studio") },
                                onOpenPronunciationLab = { navController.navigate("pronunciation_lab") },
                                onOpenFluencySprint = { navController.navigate("fluency_sprint") },
                            )
                        }
                    } else {
                        null
                    },
                )
            }
            composable(
                route = "topic/{topic}",
                arguments = listOf(navArgument("topic") { type = NavType.StringType }),
            ) { entry ->
                val topic = entry.arguments?.getString("topic") ?: return@composable
                val dictOrigin by container.settings.dictionaryStudyOrigin.collectAsStateWithLifecycle(initialValue = null)
                val topicSource = rememberWordGameSourceSnapshot(container.userData, container.settings)
                TopicEntriesScreen(
                    topic = topic,
                    dictionary = container.dictionary,
                    settings = container.settings,
                    onBack = { navigateBackOrHome() },
                    onEntryClick = openEntry,
                    dictionaryOrigin = dictOrigin,
                    practiceSnapshot = topicSource,
                    onStudyTopic = { topicId, origin, snapshot ->
                        openWordGame(entry, snapshot, GameDeckSource.Topic(topicId), dictionaryOrigin = origin)
                    },
                )
            }
            composable(TopTab.GRAMMAR.route) {
                GrammarRoadmapScreen(
                    grammar = container.grammar,
                    userData = container.userData,
                    settings = container.settings,
                    onBack = null,
                    onOpenTopic = { topicId -> navController.navigate("grammar_topic/${Uri.encode(topicId)}?step=0") },
                    onOpenExercise = { scopeType, targetId ->
                        navController.navigate("grammar_test/${Uri.encode(scopeType)}/${Uri.encode(targetId)}")
                    },
                    onOpenPlacement = { navController.navigate("placement") },
                    initialUnitId = pendingGrammarUnitId,
                    onInitialUnitConsumed = { pendingGrammarUnitId = null },
                    headerActions = {
                        HeaderProfileActions(
                            onOpenYou = { navController.navigate("you") },
                            isChildProfile = activeProfile.isChild,
                        )
                    },
                )
            }
            composable("my_words") {
                LaunchedEffect(Unit) {
                    pendingDictionarySegment = DictionarySegment.SAVED
                    navController.navigate(TopTab.DICTIONARY.route) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                    }
                }
            }
            composable("you") {
                YouScreen(
                    userData = container.userData,
                    settings = container.settings,
                    onOpenHistory = {
                        pendingDictionarySegment = DictionarySegment.HISTORY
                        navController.navigate(TopTab.DICTIONARY.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                        }
                    },
                    onOpenSettings = { navController.navigate("settings") },
                    onOpenProgress = { navController.navigate("progress") },
                    onBack = { navigateBackOrHome() },
                )
            }
            // Preserve the former route key for restored navigation state, but never mount Watch.
            composable(TopTab.READ.route) {
                ReaderScreen(
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    onOpenEntry = openEntry,
                    onOpenGrammarTopic = { topicId -> navController.navigate("grammar_topic/${Uri.encode(topicId)}?step=0") },
                    onBack = { navigateBackOrHome() },
                    tabRoot = true,
                    headerActions = {
                        HeaderProfileActions(
                            onOpenYou = { navController.navigate("you") },
                            isChildProfile = activeProfile.isChild,
                        )
                    },
                )
            }
            composable(TopTab.DUELS.route) { entry ->
                val sourceSnapshot = rememberWordGameSourceSnapshot(container.userData, container.settings)
                DuelsHubScreen(
                    privateIngress = privateCallIngress,
                    privateOwner = privateMounted,
                    privateRoute = entry,
                    privateCurrent = { owner -> mountedPrivateCurrent(owner) && privateRouteCurrent(entry) },
                    duelEngine = container.duelEngine,
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    isChildProfile = activeProfile.isChild,
                    onStartWeeklySprint = {
                        sourceSnapshot?.takeIf { !it.settings.profile.isChild }?.let {
                            openWordGame(entry, it, GameDeckSource.WeeklySprint, roundSize = 10)
                        }
                    },
                    weeklySprintAvailable = sourceSnapshot?.settings?.profile?.isChild == false,
                    rankedQueueService = null, // Await the verified participation / current-authority provider.
                    publicDuelEvents = null,
                    onOpenEntry = { id -> navController.navigate("entry/$id") },
                    headerActions = {
                        HeaderProfileActions(
                            onOpenYou = { navController.navigate("you") },
                            isChildProfile = activeProfile.isChild,
                        )
                    },
                )
            }
            composable("listening") {
                ListeningSessionScreen(
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    audioCatalog = container.sentenceAudio,
                    onBack = { navigateBackOrHome() },
                )
            }
            listOf("reader", "reader_dictionary").forEach { readerRoute ->
            composable(readerRoute) {
                ReaderScreen(
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    launchSource = if (readerRoute == "reader_dictionary") ReaderLaunchSource.DICTIONARY else ReaderLaunchSource.STUDY,
                    onOpenEntry = openEntry,
                    onOpenGrammarTopic = { topicId -> navController.navigate("grammar_topic/${Uri.encode(topicId)}?step=0") },
                    onBack = { navigateBackOrHome() },
                )
            }
            }
            composable("writing_studio") {
                WritingStudioScreen(
                    userData = container.userData,
                    settings = container.settings,
                    onOpenGrammarTopic = { topicId -> navController.navigate("grammar_topic/${Uri.encode(topicId)}?step=0") },
                    onBack = { navigateBackOrHome() },
                )
            }
            composable("pronunciation_lab") { pronunciationEntry ->
                PronunciationLabScreen(
                    audioCatalog = container.sentenceAudio,
                    settings = container.settings,
                    earDestinationLifecycle = pronunciationEntry.lifecycle,
                    isCurrentEarDestination = { navController.currentBackStackEntry === pronunciationEntry },
                    onBack = { navigateBackOrHome() },
                )
            }
            composable("fluency_sprint") { entry ->
                val sourceSnapshot = rememberWordGameSourceSnapshot(container.userData, container.settings)
                val fluencyOwner = sourceSnapshot?.settings?.owner?.learner
                FluencySprintScreen(
                    userData = container.userData,
                    settings = container.settings,
                    onStartNormalPractice = {
                        sourceSnapshot?.let { openWordGame(entry, it, GameDeckSource.SmartMix, roundSize = 5) }
                    },
                    normalPracticeAvailable = sourceSnapshot != null,
                    ownerId = fluencyOwner?.profileId,
                    storeIncarnation = fluencyOwner?.epoch,
                    onBack = { navigateBackOrHome() },
                )
            }
            listOf(TopTab.LEARN.route, LEARN_OPTIONS_ROUTE).forEach { learnRoute ->
                composable(learnRoute) { entry ->
                    LearnScreen(
                        dictionary = container.dictionary,
                        userData = container.userData,
                        settings = container.settings,
                        minimalLanding = learnRoute == TopTab.LEARN.route,
                        onOpenLearningOptions = { navController.navigate(LEARN_OPTIONS_ROUTE) { launchSingleTop = true } },
                        onBack = if (learnRoute == LEARN_OPTIONS_ROUTE) {
                            { navigateBackOrHome() }
                        } else null,
                        onStartGame = { snapshot, source, roundSize, isStarter ->
                            val deck = if (source is GameDeckSource.ExamPack && source.examTag == "torfl_patent") {
                                GameDeckSource.ExamPack(source.examTag, context.getString(R.string.nav_torfl_pack))
                            } else source
                            openWordGame(entry, snapshot, deck, roundSize, isStarter)
                        },
                        onOpenFlashcards = { topic ->
                            val route = if (topic == null) "study" else "study?topic=${Uri.encode(topic)}"
                            navController.navigate(route)
                        },
                        onOpenPlacement = { navController.navigate("placement") },
                        onOpenProgress = { navController.navigate("progress") },
                        onOpenListening = { navController.navigate("listening") },
                        onOpenReader = { navController.navigate("reader") },
                        onOpenWritingStudio = { navController.navigate("writing_studio") },
                        onOpenPronunciationLab = { navController.navigate("pronunciation_lab") },
                        onOpenFluencySprint = { navController.navigate("fluency_sprint") },
                        headerActions = {
                            HeaderProfileActions(
                                onOpenYou = { navController.navigate("you") },
                                isChildProfile = activeProfile.isChild,
                            )
                        },
                    )
                }
            }
            composable("progress") {
                LearnProgressScreen(
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    onBack = { navigateBackOrHome() },
                    onOpenPlacement = { navController.navigate("placement") },
                    onOpenVocabulary = { navController.navigate("vocabulary") },
                )
            }
            composable("settings") {
                SettingsScreen(
                    onBack = { navigateBackOrHome() },
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    onOpenGrammarGuide = { navController.navigate("grammar_guide") },
                    onOpenStudy = { navController.navigate("study") },
                    onOpenPlacement = { navController.navigate("placement") },
                )
            }
            composable(
                route = "game/{launchKey}",
                arguments = listOf(navArgument("launchKey") { type = NavType.StringType }),
            ) { entry ->
                val key = entry.arguments?.getString("launchKey")
                var ticket by remember(entry, key) { mutableStateOf<WordGameLaunchTicket?>(null) }
                var checked by remember(entry, key) { mutableStateOf(false) }
                LaunchedEffect(entry, key) {
                    val offered = key?.let { wordGameTickets.take(it) }
                    if (offered != null &&
                        container.userData.withCurrentLearnOwnerReceipt(offered.snapshot.receipt) {} &&
                        (offered.dictionaryOrigin?.let { container.settings.withCurrentDictionaryStudyOrigin(it) {} } ?: true)
                    ) {
                        ticket = offered
                    }
                    checked = true
                }
                val offered = ticket
                if (offered != null) {
                    val visit = remember(entry, offered) {
                        com.shohlabs.langlearn.data.user.UserDataRepository.WordGameGradeVisit(
                            offered.snapshot.receipt, offered.dictionaryOrigin,
                            allowsFreshCards = offered.source == GameDeckSource.SmartMix &&
                                offered.priorityCardIds.isEmpty() && offered.dictionaryOrigin == null,
                        )
                    }
                    DisposableEffect(entry, offered, visit) {
                        fun activateIfCurrent() {
                            if (navController.currentBackStackEntry === entry &&
                                entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                            ) visit.activate()
                        }
                        val lifecycleObserver = LifecycleEventObserver { _, event ->
                            when (event) {
                                Lifecycle.Event.ON_RESUME -> activateIfCurrent()
                                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY ->
                                    visit.revoke()
                                else -> Unit
                            }
                        }
                        val destinationObserver = NavController.OnDestinationChangedListener { controller, _, _ ->
                            if (controller.currentBackStackEntry !== entry) visit.revoke()
                            else activateIfCurrent()
                        }
                        entry.lifecycle.addObserver(lifecycleObserver)
                        navController.addOnDestinationChangedListener(destinationObserver)
                        activateIfCurrent()
                        onDispose {
                            visit.revoke()
                            entry.lifecycle.removeObserver(lifecycleObserver)
                            navController.removeOnDestinationChangedListener(destinationObserver)
                        }
                    }
                    WordGameScreen(
                        ticket = offered,
                        gradeVisit = visit,
                        dictionary = container.dictionary,
                        userData = container.userData,
                        settings = container.settings,
                        wordImages = container.wordImages,
                        onBack = {
                            visit.revoke()
                            navigateBackOrHome()
                        },
                    )
                } else if (checked) {
                    Column(modifier = Modifier.padding(24.dp)) {
                        Text(stringResource(R.string.wordgame_session_unavailable))
                        TextButton(onClick = { navigateBackOrHome() }) {
                            Text(stringResource(R.string.back))
                        }
                    }
                }
            }
            composable(
                route = "study?topic={topic}",
                arguments = listOf(
                    navArgument("topic") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                StudyScreen(
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    initialTopic = entry.arguments?.getString("topic"),
                    wordImages = container.wordImages,
                    onBack = { navigateBackOrHome() },
                )
            }
            composable(
                route = "grammar?unitId={unitId}",
                arguments = listOf(
                    navArgument("unitId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                val initialUnitId = entry.arguments?.getString("unitId")
                GrammarRoadmapScreen(
                    grammar = container.grammar,
                    userData = container.userData,
                    settings = container.settings,
                    onBack = { navigateBackOrHome() },
                    onOpenTopic = { topicId -> navController.navigate("grammar_topic/${Uri.encode(topicId)}?step=0") },
                    onOpenExercise = { scopeType, targetId ->
                        navController.navigate("grammar_test/${Uri.encode(scopeType)}/${Uri.encode(targetId)}")
                    },
                    onOpenPlacement = { navController.navigate("placement") },
                    initialUnitId = initialUnitId,
                )
            }
            composable("grammar_guide") {
                GrammarGuideScreen(onBack = { navigateBackOrHome() })
            }
            composable(
                route = "grammar_topic/{topicId}?step={step}",
                arguments = listOf(
                    navArgument("topicId") { type = NavType.StringType },
                    navArgument("step") {
                        type = NavType.IntType
                        defaultValue = 0
                    },
                ),
            ) { entry ->
                val topicId = entry.arguments?.getString("topicId") ?: return@composable
                val step = entry.arguments?.getInt("step") ?: 0
                GrammarTopicLessonScreen(
                    topicId = topicId,
                    initialStep = step,
                    grammar = container.grammar,
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    onBack = { navigateBackOrHome() },
                    onOpenExercise = { scopeType, targetId ->
                        navController.navigate("grammar_test/${Uri.encode(scopeType)}/${Uri.encode(targetId)}")
                    },
                    onOpenTopic = { linkedTopicId ->
                        navController.navigate("grammar_topic/${Uri.encode(linkedTopicId)}?step=0")
                    },
                    onReopen = { reopenStep ->
                        if (navController.currentBackStackEntry !== entry ||
                            !entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                            reopenStep !in 0..3) {
                            false
                        } else {
                            try {
                                // Explicit fresh route: no old read/visit/ticket is retained.
                                navController.navigate("grammar_topic/${Uri.encode(topicId)}?step=$reopenStep") {
                                    popUpTo(entry.destination.id) { inclusive = true }
                                }
                                navController.currentBackStackEntry?.let { next ->
                                    next !== entry && next.arguments?.getString("topicId") == topicId &&
                                        next.arguments?.getInt("step") == reopenStep
                                } == true
                            } catch (_: Exception) {
                                false
                            }
                        }
                    },
                )
            }
            composable(
                route = "grammar_test/{scopeType}/{targetId}",
                arguments = listOf(
                    navArgument("scopeType") { type = NavType.StringType },
                    navArgument("targetId") { type = NavType.StringType },
                ),
            ) { entry ->
                val scopeType = entry.arguments?.getString("scopeType") ?: return@composable
                val targetId = entry.arguments?.getString("targetId") ?: return@composable
                GrammarExercisePlayerScreen(
                    scopeType = scopeType,
                    targetId = targetId,
                    grammar = container.grammar,
                    userData = container.userData,
                    settings = container.settings,
                    onBack = { navigateBackOrHome() },
                    onOpenRemediationTopic = { topicId, step ->
                        navController.navigate("grammar_topic/${Uri.encode(topicId)}?step=$step")
                    },
                    onOpenMasteryTest = { topicId ->
                        // Only the exact current practice entry may replace itself.
                        // The new test is a fresh route with its own owner and attempt.
                        if (navController.currentBackStackEntry !== entry ||
                            !entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                            !grammarPracticeMayNavigateToMastery(scopeType, targetId, topicId)) {
                            false
                        } else {
                            try {
                                navController.navigate("grammar_test/topic_test/${Uri.encode(topicId)}") {
                                    popUpTo(entry.destination.id) { inclusive = true }
                                }
                                navController.currentBackStackEntry?.let { next ->
                                    next !== entry && next.arguments?.getString("scopeType") == "topic_test" &&
                                        next.arguments?.getString("targetId") == topicId
                                } == true
                            } catch (_: Exception) {
                                false
                            }
                        }
                    },
                )
            }
            composable("placement") {
                PlacementTestScreen(
                    dictionary = container.dictionary,
                    grammar = container.grammar,
                    userData = container.userData,
                    settings = container.settings,
                    onBack = { navigateBackOrHome() },
                )
            }
            composable("vocabulary") { entry ->
                val sourceSnapshot = rememberWordGameSourceSnapshot(container.userData, container.settings)
                VocabularyListScreen(
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    onBack = { navigateBackOrHome() },
                    onEntryClick = openEntry,
                    practiceSnapshot = sourceSnapshot,
                    onDrillWeak = { snapshot ->
                        openWordGame(entry, snapshot, GameDeckSource.WeakWords)
                    },
                )
            }
            composable(
                route = "entry/{entryId}",
                arguments = listOf(navArgument("entryId") { type = NavType.LongType }),
            ) { entry ->
                val id = entry.arguments?.getLong("entryId") ?: return@composable
                val vm: EntryDetailViewModel = viewModel(
                    key = "entry_$id",
                    factory = EntryDetailViewModel.Factory(
                        entryId = id,
                        dictionary = container.dictionary,
                        userData = container.userData,
                        settings = container.settings,
                    ),
                )
                EntryDetailScreen(
                    viewModel = vm,
                    settings = container.settings,
                    onBack = { navigateBackOrHome() },
                    onEntryClick = openEntry,
                    onTopicClick = openTopic,
                )
            }
        }
        }
        }
    }
    }

    val hasPreviousBackStack = remember(backStackEntry) { navController.previousBackStackEntry != null }
    androidx.activity.compose.BackHandler(
        enabled = !showOnboarding &&
            currentRoute != null &&
            currentRoute != TopTab.DICTIONARY.route &&
            !hasPreviousBackStack,
    ) {
        navController.navigate(TopTab.DICTIONARY.route) {
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }

    if (showOnboarding) {
        OnboardingScreen(
            settings = container.settings,
            userData = container.userData,
            onFinish = { startPlacement, notificationOrigin ->
                // The owned screen calls this only after the same durable
                // completed Settings receipt is read back and re-admitted.
                if (startPlacement) {
                    defaultTabApplied = true
                    placementSeen = false
                    adsWaitForPlacement = true
                }
                showOnboarding = false
                introNotificationPrompt = notificationOrigin
                if (startPlacement) {
                    navController.navigate(TopTab.LEARN.route) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                    navController.navigate("placement")
                }
            },
        )
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun isImeVisible(): Boolean = WindowInsets.isImeVisible
