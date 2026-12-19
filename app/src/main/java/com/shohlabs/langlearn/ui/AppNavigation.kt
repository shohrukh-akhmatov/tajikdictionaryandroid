package com.shohlabs.langlearn.ui

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Person
import com.shohlabs.langlearn.ui.mywords.MyWordsScreen
import com.shohlabs.langlearn.ui.reader.ReaderScreen
import com.shohlabs.langlearn.ui.study.ListeningSessionScreen
import com.shohlabs.langlearn.ui.today.TodayDashboardSection
import com.shohlabs.langlearn.ui.wallet.PlusPaywallSheet
import com.shohlabs.langlearn.ui.wallet.ReferralScreen
import com.shohlabs.langlearn.ui.wallet.WalletScreen
import com.shohlabs.langlearn.ui.you.YouScreen
import androidx.compose.material.icons.filled.PlayCircleFilled
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlayCircleOutline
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
import androidx.compose.material3.Scaffold
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.activity.compose.LocalActivity
import com.shohlabs.langlearn.ads.AdsManager
import com.shohlabs.langlearn.ads.AdPlacement
import com.shohlabs.langlearn.ads.PinnedBanner
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import com.shohlabs.langlearn.ui.onboarding.OnboardingScreen
import com.shohlabs.langlearn.ui.study.LearnProgressScreen
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.shohlabs.langlearn.AppContainer
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.domain.model.LearnerProfile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.ambient.AmbientLessonScheduler
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.domain.model.ChallengeCodeResult
import com.shohlabs.langlearn.domain.model.NotificationCadence
import com.shohlabs.langlearn.domain.model.RoutineAnchor
import com.shohlabs.langlearn.domain.model.WeeklyChallengeEngine
import com.shohlabs.langlearn.ui.components.HeaderProfileActions
import com.shohlabs.langlearn.ui.components.KeyboardDismissRoot
import com.shohlabs.langlearn.ui.detail.EntryDetailScreen
import com.shohlabs.langlearn.ui.detail.EntryDetailViewModel
import com.shohlabs.langlearn.ui.duels.DuelsHubScreen
import com.shohlabs.langlearn.ui.favorites.FavoritesScreen
import com.shohlabs.langlearn.ui.grammar.GrammarExercisePlayerScreen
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
import com.shohlabs.langlearn.ui.study.WritingStudioScreen
import com.shohlabs.langlearn.ui.watch.WatchHubScreen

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
    WATCH("watch", R.string.tab_watch, Icons.Filled.PlayCircleFilled, Icons.Outlined.PlayCircleOutline),
    DUELS("duels", R.string.tab_duels, Icons.Filled.SportsEsports, Icons.Outlined.SportsEsports),
}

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

@Composable
fun TajikDictionaryRoot(
    container: AppContainer,
    launchRequest: LaunchRequest = LaunchRequest(),
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = TopTab.entries.any { it.route == currentRoute }

    var pendingDuelInviteCode by rememberSaveable { mutableStateOf("") }
    var pendingWatchLessonId by rememberSaveable { mutableStateOf("") }
    var defaultTabApplied by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        runCatching { SupabaseSyncClient.fetchRemoteConfigCached(container.settings) }
    }
    LaunchedEffect(launchRequest.seq) {
        if (launchRequest.seq == 0L) return@LaunchedEffect
        val entryId = launchRequest.entryId
        if (entryId != null && entryId > 0L) {
            navController.navigate("entry/$entryId") { launchSingleTop = true }
        } else if (launchRequest.grammarTargetId.isNotBlank()) {
            val gId = launchRequest.grammarTargetId
            if ("-T" in gId) {
                navController.navigate("grammar_topic/${Uri.encode(gId)}?step=0") { launchSingleTop = true }
            } else {
                navController.navigate("grammar?unitId=${Uri.encode(gId)}") { launchSingleTop = true }
            }
        } else if (launchRequest.watchLessonId.isNotBlank()) {
            pendingWatchLessonId = launchRequest.watchLessonId
            navController.navigate(TopTab.WATCH.route) { launchSingleTop = true }
        } else if (launchRequest.duelInviteCode.isNotBlank()) {
            pendingDuelInviteCode = launchRequest.duelInviteCode.uppercase()
            navController.navigate(TopTab.DUELS.route) { launchSingleTop = true }
        } else if (launchRequest.challengeCode.isNotBlank()) {
            val raw = launchRequest.challengeCode.trim()
            when (val decoded = WeeklyChallengeEngine.decodeCode(raw)) {
                is ChallengeCodeResult.Success -> {
                    val data = decoded.data
                    val weekKey = runCatching {
                        val date = java.time.LocalDate.of(2025, 12, 29).plusWeeks(data.weekIndex.toLong())
                        WeeklyChallengeEngine.weekForDateKey(date.toString())?.key.orEmpty()
                    }.getOrDefault("")
                    if (weekKey.isNotBlank()) {
                        container.userData.importLeaderboardPeer(data, weekKey, data.weekIndex)
                    }
                }
                is ChallengeCodeResult.Failure -> Unit
            }
            navController.navigate(TopTab.DUELS.route) { launchSingleTop = true }
        } else if (launchRequest.referralCode.isNotBlank()) {
            val code = launchRequest.referralCode.uppercase()
            val existing = container.settings.referredByCode.first()
            if (existing.isBlank() && com.shohlabs.langlearn.core.AppLinks.isValidReferralCode(code)) {
                val inst = container.settings.getOrCreateInstallId()
                container.settings.setReferredByCode(code)
                SupabaseSyncClient.trackReferralEvent(code, inst, "pending_install")
            }
            navController.navigate("referral") { launchSingleTop = true }
        } else if (launchRequest.openPractice) {
            navController.navigate("game?source=smart&roundSize=5") { launchSingleTop = true }
        } else if (launchRequest.openSearch || launchRequest.query.isNotBlank()) {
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
    val scope = rememberCoroutineScope()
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
                // Explicit false: choices made during the flow write legacy keys, which must not end it early.
                settings.setHasCompletedOnboarding(false)
                showOnboarding = true
            }
        }
        onboardingChecked = true
    }

    // Ads (consent first) start only once onboarding — and the placement test, if chosen — is over.
    val activity = LocalActivity.current
    var adsWaitForPlacement by rememberSaveable { mutableStateOf(false) }
    var placementSeen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(onboardingChecked, showOnboarding, adsWaitForPlacement, currentRoute) {
        if (!onboardingChecked || showOnboarding) return@LaunchedEffect
        if (adsWaitForPlacement) {
            if (currentRoute == "placement") placementSeen = true
            if (!placementSeen || currentRoute == "placement") return@LaunchedEffect
            adsWaitForPlacement = false
        }
        activity?.let { AdsManager.start(it) }
    }
    val activeProfile by container.settings.activeProfile.collectAsStateWithLifecycle(initialValue = LearnerProfile.defaultProfile())
    val visibleTabs = remember(activeProfile.isChild) {
        if (activeProfile.isChild) {
            listOf(TopTab.LEARN, TopTab.DICTIONARY, TopTab.WATCH)
        } else {
            TopTab.entries.toList()
        }
    }
    var showPlusSheet by remember { mutableStateOf(false) }
    var pendingDictionarySegment by rememberSaveable { mutableStateOf<DictionarySegment?>(null) }
    var pendingGrammarUnitId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(onboardingChecked, showOnboarding) {
        if (!onboardingChecked || showOnboarding || defaultTabApplied) return@LaunchedEffect
        defaultTabApplied = true
        if (launchRequest.entryId != null || launchRequest.query.isNotBlank() || launchRequest.openPractice || launchRequest.openSearch || launchRequest.referralCode.isNotBlank() || launchRequest.challengeCode.isNotBlank() || launchRequest.duelInviteCode.isNotBlank() || launchRequest.grammarTargetId.isNotBlank() || launchRequest.watchLessonId.isNotBlank()) {
            return@LaunchedEffect
        }
        if (activeProfile.isChild) {
            navController.navigate(TopTab.LEARN.route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
            }
        }
    }

    val plusActive by container.settings.plusActive.collectAsStateWithLifecycle(initialValue = false)
    val adsRemoved by container.settings.adsRemovedEffective.collectAsStateWithLifecycle(initialValue = false)
    val installTsMs by container.settings.installTimestampMs.collectAsStateWithLifecycle(initialValue = 0L)
    val notificationsEnabled by container.settings.notificationsEnabled.collectAsStateWithLifecycle(initialValue = false)
    val routineAnchorCode by container.settings.routineAnchor.collectAsStateWithLifecycle(initialValue = "evening")
    val notificationCadenceCode by container.settings.notificationCadence.collectAsStateWithLifecycle(initialValue = "daily")
    LaunchedEffect(notificationsEnabled, routineAnchorCode, notificationCadenceCode) {
        activity?.applicationContext?.let { appCtx ->
            AmbientLessonScheduler.schedule(
                context = appCtx,
                enabled = notificationsEnabled,
                anchor = RoutineAnchor.fromCode(routineAnchorCode),
                cadence = NotificationCadence.fromCode(notificationCadenceCode),
            )
        }
    }
    LaunchedEffect(plusActive, adsRemoved) {
        AdsManager.isAdsSuppressed = plusActive || adsRemoved
    }
    LaunchedEffect(installTsMs) {
        if (installTsMs > 0L) AdsManager.installTimestampMs = installTsMs
        val rounds = container.userData.dailyStats.first().sumOf { it.roundsCompleted }
        AdsManager.lifetimeCompletedRounds = rounds
    }
    LaunchedEffect(activeProfile.isChild) {
        AdsManager.isChildProfileActive = activeProfile.isChild
    }
    // A pinned banner on every screen except Settings and trainer sessions (and off for child profiles);
    // the word detail screen has its own ad unit. Hidden while the keyboard is up.
    val bannerPlacement = bannerPlacementForRoute(
        route = currentRoute,
        showOnboarding = showOnboarding,
        isChildProfile = activeProfile.isChild,
    )
    val visiblePlacement = bannerPlacement?.takeIf { !isImeVisible() }

    Box(Modifier.fillMaxSize()) {
    KeyboardDismissRoot { dismissModifier ->
    Scaffold(
        modifier = dismissModifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0.dp),
        bottomBar = {
            if (showBottomBar || visiblePlacement != null) {
                Column {
                    if (visiblePlacement != null) PinnedBanner(visiblePlacement)
                    if (!showBottomBar) {
                        // No navigation bar on this screen: keep the banner above the system nav bar.
                        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                        return@Column
                    }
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
        },
    ) { padding ->
        val openEntry: (Long) -> Unit = { id -> navController.navigate("entry/$id") }
        val openTopic: (String) -> Unit = { topic -> navController.navigate("topic/${Uri.encode(topic)}") }

        NavHost(
            navController = navController,
            startDestination = TopTab.DICTIONARY.route,
            modifier = Modifier.padding(padding),
            enterTransition = { fadeIn(animationSpec = tween(180)) },
            exitTransition = { fadeOut(animationSpec = tween(140)) },
        ) {
            composable(TopTab.DICTIONARY.route) {
                val vm: SearchViewModel = viewModel(
                    factory = SearchViewModel.Factory(
                        dictionary = container.dictionary,
                        userData = container.userData,
                        settings = container.settings,
                        initialQuery = launchRequest.query,
                    ),
                )
                LaunchedEffect(launchRequest.seq) {
                    if (launchRequest.seq > 0L && launchRequest.query.isNotBlank()) {
                        vm.onQueryChange(launchRequest.query)
                    }
                }
                SearchScreen(
                    viewModel = vm,
                    userData = container.userData,
                    onEntryClick = openEntry,
                    onPracticeSaved = {
                        scope.launch {
                            container.settings.setStudyMode(container.settings.mode.first())
                            navController.navigate("game?source=saved")
                        }
                    },
                    initialSegment = pendingDictionarySegment,
                    onInitialSegmentConsumed = { pendingDictionarySegment = null },
                    headerActions = {
                        HeaderProfileActions(
                            userData = container.userData,
                            onOpenWallet = { navController.navigate("wallet") },
                            onOpenYou = { navController.navigate("you") },
                            isChildProfile = activeProfile.isChild,
                        )
                    },
                    todayDashboard = if (!activeProfile.isChild) {
                        {
                            TodayDashboardSection(
                                userData = container.userData,
                                settings = container.settings,
                                onContinuePractice = { size, isStarter ->
                                    navController.navigate("game?source=smart&roundSize=$size&starter=$isStarter")
                                },
                                onStartComeback = { cardIds ->
                                    val idsArg = cardIds.joinToString(",")
                                    navController.navigate("game?source=smart&roundSize=${cardIds.size.coerceIn(3, 10)}&starter=false&cardIds=${Uri.encode(idsArg)}")
                                },
                                onOpenListening = { navController.navigate("listening") },
                                onOpenReader = { navController.navigate("reader") },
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
                TopicEntriesScreen(
                    topic = topic,
                    dictionary = container.dictionary,
                    settings = container.settings,
                    onBack = { navController.popBackStack() },
                    onEntryClick = openEntry,
                    onStudyTopic = { t ->
                        scope.launch {
                            container.settings.setStudyMode(container.settings.mode.first())
                            navController.navigate("game?source=topic&topic=${Uri.encode(t)}")
                        }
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
                            userData = container.userData,
                            onOpenWallet = { navController.navigate("wallet") },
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
                    onOpenWallet = { navController.navigate("wallet") },
                    onOpenReferral = { navController.navigate("referral") },
                    onOpenPlus = { showPlusSheet = true },
                    onOpenHistory = {
                        pendingDictionarySegment = DictionarySegment.HISTORY
                        navController.navigate(TopTab.DICTIONARY.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                        }
                    },
                    onOpenSettings = { navController.navigate("settings") },
                    onOpenProgress = { navController.navigate("progress") },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(TopTab.WATCH.route) {
                WatchHubScreen(
                    mediaCatalog = container.mediaCatalog,
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    onOpenListeningSession = { navController.navigate("listening") },
                    onOpenReader = { navController.navigate("reader") },
                    onOpenEntry = openEntry,
                    initialLessonId = pendingWatchLessonId,
                    onConsumeLessonId = { pendingWatchLessonId = "" },
                    headerActions = {
                        HeaderProfileActions(
                            userData = container.userData,
                            onOpenWallet = { navController.navigate("wallet") },
                            onOpenYou = { navController.navigate("you") },
                            isChildProfile = activeProfile.isChild,
                        )
                    },
                )
            }
            composable(TopTab.DUELS.route) {
                DuelsHubScreen(
                    duelEngine = container.duelEngine,
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    isChildProfile = activeProfile.isChild,
                    initialInviteCode = pendingDuelInviteCode,
                    onConsumeInviteCode = { pendingDuelInviteCode = "" },
                    onStartWeeklySprint = { navController.navigate("game?source=weekly&roundSize=10") },
                    onOpenEntry = { id -> navController.navigate("entry/$id") },
                    headerActions = {
                        HeaderProfileActions(
                            userData = container.userData,
                            onOpenWallet = { navController.navigate("wallet") },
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
                    onBack = { navController.popBackStack() },
                )
            }
            composable("reader") {
                ReaderScreen(
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    onOpenEntry = openEntry,
                    onOpenGrammarTopic = { topicId -> navController.navigate("grammar_topic/${Uri.encode(topicId)}?step=0") },
                    onBack = { navController.popBackStack() },
                )
            }
            composable("writing_studio") {
                WritingStudioScreen(
                    userData = container.userData,
                    settings = container.settings,
                    onOpenGrammarTopic = { topicId -> navController.navigate("grammar_topic/${Uri.encode(topicId)}?step=0") },
                    onBack = { navController.popBackStack() },
                )
            }
            composable("pronunciation_lab") {
                PronunciationLabScreen(
                    audioCatalog = container.sentenceAudio,
                    settings = container.settings,
                    onBack = { navController.popBackStack() },
                )
            }
            composable("fluency_sprint") {
                FluencySprintScreen(
                    userData = container.userData,
                    onStartNormalPractice = { navController.navigate("game?source=smart&roundSize=5") },
                    onBack = { navController.popBackStack() },
                )
            }
            composable("wallet") {
                WalletScreen(
                    userData = container.userData,
                    settings = container.settings,
                    onBack = { navController.popBackStack() },
                )
            }
            composable("referral") {
                ReferralScreen(
                    settings = container.settings,
                    onBack = { navController.popBackStack() },
                )
            }
            listOf(TopTab.LEARN.route, LEARN_OPTIONS_ROUTE).forEach { learnRoute ->
                composable(learnRoute) {
                    LearnScreen(
                        dictionary = container.dictionary,
                        userData = container.userData,
                        settings = container.settings,
                        minimalLanding = learnRoute == TopTab.LEARN.route,
                        onOpenLearningOptions = { navController.navigate(LEARN_OPTIONS_ROUTE) { launchSingleTop = true } },
                        onBack = if (learnRoute == LEARN_OPTIONS_ROUTE) {
                            { navController.popBackStack() }
                        } else null,
                        onStartGame = { source, roundSize, isStarter ->
                            val base = when (source) {
                                GameDeckSource.SmartMix -> "game?source=smart"
                                GameDeckSource.WeeklySprint -> "game?source=weekly"
                                GameDeckSource.DueReviews -> "game?source=due"
                                GameDeckSource.WeakWords -> "game?source=weak"
                                GameDeckSource.Saved -> "game?source=saved"
                                is GameDeckSource.Topic -> "game?source=topic&topic=${Uri.encode(source.topic)}"
                                is GameDeckSource.ExamPack -> "game?source=exam&topic=${Uri.encode(source.examTag)}"
                            }
                            navController.navigate("$base&roundSize=$roundSize&starter=$isStarter") { launchSingleTop = true }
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
                                userData = container.userData,
                                onOpenWallet = { navController.navigate("wallet") },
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
                    onBack = { navController.popBackStack() },
                    onOpenPlacement = { navController.navigate("placement") },
                    onOpenVocabulary = { navController.navigate("vocabulary") },
                )
            }
            composable("settings") {
                SettingsScreen(
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    onOpenGrammarGuide = { navController.navigate("grammar_guide") },
                    onOpenStudy = { navController.navigate("study") },
                    onOpenPlacement = { navController.navigate("placement") },
                )
            }
            composable(
                route = "game?source={source}&topic={topic}&roundSize={roundSize}&starter={starter}&cardIds={cardIds}",
                arguments = listOf(
                    navArgument("source") {
                        type = NavType.StringType
                        defaultValue = "smart"
                    },
                    navArgument("topic") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("roundSize") {
                        type = NavType.IntType
                        defaultValue = -1
                    },
                    navArgument("starter") {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                    navArgument("cardIds") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                val src = entry.arguments?.getString("source") ?: "smart"
                val topic = entry.arguments?.getString("topic")
                val roundSizeArg = entry.arguments?.getInt("roundSize")?.takeIf { it > 0 }
                val starterArg = entry.arguments?.getBoolean("starter") ?: false
                val cardIdsArg = entry.arguments?.getString("cardIds")
                    ?.split(',')
                    ?.mapNotNull { it.trim().toLongOrNull() }
                    .orEmpty()
                val deckSource = when {
                    src == "weekly" -> GameDeckSource.WeeklySprint
                    src == "due" -> GameDeckSource.DueReviews
                    src == "weak" -> GameDeckSource.WeakWords
                    src == "saved" -> GameDeckSource.Saved
                    src == "topic" && !topic.isNullOrBlank() -> GameDeckSource.Topic(topic)
                    src == "exam" && !topic.isNullOrBlank() -> {
                        val label = when (topic) {
                            "ielts" -> "IELTS Academic"
                            "toefl" -> "TOEFL Core"
                            "torfl_patent" -> "TORFL / Work-Patent RU"
                            else -> topic.uppercase()
                        }
                        GameDeckSource.ExamPack(topic, label)
                    }
                    else -> GameDeckSource.SmartMix
                }
                WordGameScreen(
                    source = deckSource,
                    roundSize = roundSizeArg,
                    isStarterRound = starterArg,
                    priorityCardIds = cardIdsArg,
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    wordImages = container.wordImages,
                    onBack = { navController.popBackStack() },
                )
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
                    onBack = { navController.popBackStack() },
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
                    onBack = { navController.popBackStack() },
                    onOpenTopic = { topicId -> navController.navigate("grammar_topic/${Uri.encode(topicId)}?step=0") },
                    onOpenExercise = { scopeType, targetId ->
                        navController.navigate("grammar_test/${Uri.encode(scopeType)}/${Uri.encode(targetId)}")
                    },
                    onOpenPlacement = { navController.navigate("placement") },
                    initialUnitId = initialUnitId,
                )
            }
            composable("grammar_guide") {
                GrammarGuideScreen(onBack = { navController.popBackStack() })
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
                    onBack = { navController.popBackStack() },
                    onOpenExercise = { scopeType, targetId ->
                        navController.navigate("grammar_test/${Uri.encode(scopeType)}/${Uri.encode(targetId)}")
                    },
                    onOpenTopic = { linkedTopicId ->
                        navController.navigate("grammar_topic/${Uri.encode(linkedTopicId)}?step=0")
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
                    onBack = { navController.popBackStack() },
                    onOpenRemediationTopic = { topicId, step ->
                        navController.navigate("grammar_topic/${Uri.encode(topicId)}?step=$step")
                    },
                )
            }
            composable("placement") {
                PlacementTestScreen(
                    dictionary = container.dictionary,
                    grammar = container.grammar,
                    userData = container.userData,
                    settings = container.settings,
                    onBack = { navController.popBackStack() },
                )
            }
            composable("vocabulary") {
                VocabularyListScreen(
                    dictionary = container.dictionary,
                    userData = container.userData,
                    settings = container.settings,
                    onBack = { navController.popBackStack() },
                    onEntryClick = openEntry,
                    onDrillWeak = { navController.navigate("game?source=weak") },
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
                    onBack = { navController.popBackStack() },
                    onEntryClick = openEntry,
                    onTopicClick = openTopic,
                )
            }
        }
    }
    }

    if (showOnboarding) {
        OnboardingScreen(
            settings = container.settings,
            onFinish = { startPlacement ->
                scope.launch { container.settings.setHasCompletedOnboarding(true) }
                if (startPlacement) {
                    placementSeen = false
                    adsWaitForPlacement = true
                }
                showOnboarding = false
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
    if (showPlusSheet) {
        PlusPaywallSheet(
            settings = container.settings,
            onDismiss = { showPlusSheet = false },
        )
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun isImeVisible(): Boolean = WindowInsets.isImeVisible

/**
 * Returns the bottom banner [AdPlacement] for [route], or `null` on Settings, trainer sessions
 * (word game, flashcards, placement test, listening, wallet, referral), onboarding, or child profiles.
 */
internal fun bannerPlacementForRoute(
    route: String?,
    showOnboarding: Boolean,
    isChildProfile: Boolean,
): AdPlacement? = when {
    route == null || showOnboarding || isChildProfile -> null
    route == "settings" || route == "listening" || route == "wallet" || route == "referral" -> null
    route == "writing_studio" || route == "pronunciation_lab" || route == "fluency_sprint" -> null
    route.startsWith("game") || route.startsWith("study") || route == "placement" -> null
    route.startsWith("grammar_test") || route == "grammar_placement" || route.startsWith("media_lesson") || route.startsWith("duel_match") -> null
    route.startsWith("entry/") -> AdPlacement.ENTRY_BANNER
    else -> AdPlacement.BANNER
}
