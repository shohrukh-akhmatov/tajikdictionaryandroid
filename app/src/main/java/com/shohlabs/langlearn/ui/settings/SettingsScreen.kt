package com.shohlabs.langlearn.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import com.shohlabs.langlearn.BuildConfig
import com.shohlabs.langlearn.core.BrandConfig
import com.shohlabs.langlearn.core.SupportDiagnostics
import com.shohlabs.langlearn.core.SupportFeedbackDialog
import java.text.NumberFormat
import java.util.Locale
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.shohlabs.langlearn.R
import androidx.activity.compose.LocalActivity
import androidx.compose.material.icons.filled.PrivacyTip
import com.shohlabs.langlearn.ads.AdsManager
import com.shohlabs.langlearn.ambient.AmbientLessonScheduler
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.AppLanguage
import com.shohlabs.langlearn.data.settings.FontScaleSetting
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.ThemeSetting
import com.shohlabs.langlearn.data.user.FavoritesBackup
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryInfo
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.domain.model.StudyPlan
import com.shohlabs.langlearn.ui.components.PlansButton
import com.shohlabs.langlearn.domain.model.NotificationCadence
import com.shohlabs.langlearn.domain.model.RoutineAnchor
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.SectionHeader
import com.shohlabs.langlearn.ui.study.ProfileAvatarCircle
import com.shohlabs.langlearn.ui.study.ProfileEditorDialog
import com.shohlabs.langlearn.ui.study.ProfileSwitcherSheet
import com.shohlabs.langlearn.ui.study.localizedDisplayName

/** Only these previously displayed, fixed public destinations may be opened. */
internal enum class SettingsExternalTarget {
    WEBSITE, SUPPORT, PRIVACY_POLICY, TERMS, AD_PRIVACY;

    fun url(useRuLinks: Boolean): String? = when (this) {
        WEBSITE -> if (useRuLinks) "https://shohrukh-akhmatov.github.io/tajikdictionary/?lang=ru" else "https://shohrukh-akhmatov.github.io/tajikdictionary/"
        SUPPORT -> if (useRuLinks) "https://shohrukh-akhmatov.github.io/support/?lang=ru" else "https://shohrukh-akhmatov.github.io/support/"
        PRIVACY_POLICY -> if (useRuLinks) "https://shohrukh-akhmatov.github.io/tajikdictionary/ru/privacy.html" else "https://shohrukh-akhmatov.github.io/tajikdictionary/en/privacy.html"
        TERMS -> if (useRuLinks) "https://shohrukh-akhmatov.github.io/tajikdictionary/ru/terms.html" else "https://shohrukh-akhmatov.github.io/tajikdictionary/en/terms.html"
        AD_PRIVACY -> null
    }
}

/** An immutable, one-use tap receipt; no deferred closure may mint a new owner. */
internal class SettingsExternalRequest(
    val owner: PracticeOwnership,
    val visit: Any,
    val frame: Any,
    val target: SettingsExternalTarget,
    val language: String,
)

internal class SettingsExternalGate {
    private enum class Phase { VALIDATING, WAITING_FOR_PARENT, PARENT_APPROVED }
    var visit by mutableStateOf(Any())
        private set
    private var active by mutableStateOf<SettingsExternalRequest?>(null)
    private var phase by mutableStateOf<Phase?>(null)
    private var localeTransition by mutableStateOf<Any?>(null)
    val changingLocale: Boolean get() = localeTransition != null
    val busy: Boolean get() = active != null || changingLocale
    val parentRequest: SettingsExternalRequest?
        get() = active.takeIf { phase == Phase.WAITING_FOR_PARENT }

    fun retire() {
        visit = Any()
        active = null
        phase = null
    }

    /** Retire every old mounted action synchronously before a locale setter suspends. */
    fun beginLocaleChange(): Any? {
        if (changingLocale) return null
        retire()
        return Any().also { localeTransition = it }
    }

    fun finishLocaleChange(change: Any) {
        if (localeTransition === change) {
            retire()
            localeTransition = null
        }
    }

    fun retireIfOwnerChanged(current: PracticeOwnership?) {
        if (active?.let { it.owner != current } == true) retire()
    }

    fun begin(
        owner: PracticeOwnership?, renderedVisit: Any, frame: Any,
        target: SettingsExternalTarget, language: String, resumed: Boolean,
    ): SettingsExternalRequest? {
        if (owner == null || !owner.registered || busy || visit !== renderedVisit || !resumed ||
            language !in AppLanguage.supportedCodes ||
            (owner.kind != ProfileKind.ADULT && owner.kind != ProfileKind.CHILD) ||
            (target == SettingsExternalTarget.AD_PRIVACY && owner.kind != ProfileKind.ADULT)
        ) return null
        return SettingsExternalRequest(owner, renderedVisit, frame, target, language).also {
            active = it
            phase = Phase.VALIDATING
        }
    }

    private fun matches(
        request: SettingsExternalRequest, current: PracticeOwnership?, currentFrame: Any,
        currentLanguage: String?, resumed: Boolean,
    ): Boolean = active === request && visit === request.visit && request.frame === currentFrame &&
        resumed && !changingLocale && currentLanguage == request.language &&
        current != null && current.registered && request.owner == current

    fun awaitParent(
        request: SettingsExternalRequest, current: PracticeOwnership?, currentFrame: Any,
        currentLanguage: String?, resumed: Boolean,
    ): Boolean {
        if (!matches(request, current, currentFrame, currentLanguage, resumed) || phase != Phase.VALIDATING ||
            request.owner.kind != ProfileKind.CHILD || request.target == SettingsExternalTarget.AD_PRIVACY
        ) return false
        phase = Phase.WAITING_FOR_PARENT
        return true
    }

    fun confirmParent(request: SettingsExternalRequest): Boolean {
        if (active !== request || phase != Phase.WAITING_FOR_PARENT || visit !== request.visit || changingLocale) return false
        phase = Phase.PARENT_APPROVED
        return true
    }

    fun consume(
        request: SettingsExternalRequest, current: PracticeOwnership?, currentFrame: Any,
        currentLanguage: String?, resumed: Boolean,
    ): Boolean {
        if (!matches(request, current, currentFrame, currentLanguage, resumed)) return false
        val allowed = when (request.owner.kind) {
            ProfileKind.ADULT -> phase == Phase.VALIDATING
            ProfileKind.CHILD -> phase == Phase.PARENT_APPROVED && request.target != SettingsExternalTarget.AD_PRIVACY
            else -> false
        }
        if (!allowed) return false
        cancel(request)
        return true
    }

    fun cancel(request: SettingsExternalRequest) {
        if (active === request) {
            active = null
            phase = null
        }
    }

    fun cancelUnlessWaiting(request: SettingsExternalRequest) {
        if (active === request && phase != Phase.WAITING_FOR_PARENT) cancel(request)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: (() -> Unit)? = null,
    dictionary: DictionaryRepository,
    userData: UserDataRepository,
    settings: SettingsRepository,
    onOpenGrammarGuide: () -> Unit,
    onOpenStudy: () -> Unit,
    onOpenPlacement: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mode by settings.mode.collectAsStateWithLifecycle(initialValue = DictionaryMode.TJ_RU)
    val appLanguage by settings.appLanguage.collectAsStateWithLifecycle(initialValue = AppLanguage.currentActive())
    val theme by settings.theme.collectAsStateWithLifecycle(initialValue = ThemeSetting.SYSTEM)
    val speechRate by settings.speechRate.collectAsStateWithLifecycle(initialValue = 1.0f)
    val fontScale by settings.fontScale.collectAsStateWithLifecycle(initialValue = FontScaleSetting.MEDIUM)
    val goalSelection by settings.dailyGoalSelection.collectAsStateWithLifecycle(initialValue = null)
    val placementLevel by settings.placementLevel.collectAsStateWithLifecycle(initialValue = null)
    val hasCompletedPlacement by settings.hasCompletedPlacement.collectAsStateWithLifecycle(initialValue = false)
    val profiles by settings.profiles.collectAsStateWithLifecycle(initialValue = listOf(LearnerProfile.defaultProfile()))
    val activeProfile by settings.activeProfile.collectAsStateWithLifecycle(initialValue = LearnerProfile.defaultProfile())
    val profileStats by settings.profileStats.collectAsStateWithLifecycle(initialValue = emptyMap())
    val askWhoIsLearning by settings.askWhoIsLearning.collectAsStateWithLifecycle(initialValue = true)
    val notificationsEnabled by settings.notificationsEnabled.collectAsStateWithLifecycle(initialValue = false)
    val routineAnchorCode by settings.routineAnchor.collectAsStateWithLifecycle(initialValue = "evening")
    val lockScreenPrivate by settings.lockScreenPrivate.collectAsStateWithLifecycle(initialValue = true)
    val notificationCadenceCode by settings.notificationCadence.collectAsStateWithLifecycle(initialValue = "daily")
    val weeklyGoalDays by settings.weeklyGoalDays.collectAsStateWithLifecycle(initialValue = 3)
    val autoLearnAllLookups by settings.autoLearnAllLookups.collectAsStateWithLifecycle(initialValue = false)
    val info by produceState<DictionaryInfo?>(initialValue = null, dictionary) {
        value = dictionary.info()
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val plan by settings.studyPlan.collectAsStateWithLifecycle(initialValue = StudyPlan.FREE)
    val profileLimit = StudyAccessPolicy.effectiveProfileLimit(plan)
    var showProfileSwitcher by remember { mutableStateOf(false) }
    var showAddProfileDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<LearnerProfile?>(null) }
    var showSupportDialog by remember { mutableStateOf(false) }
    var parentGateAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val guardAdultAction: (() -> Unit) -> Unit = { action ->
        if (activeProfile.isChild) parentGateAction = action else action()
    }

    // Observations are only for rendering; every tap/gate return re-enters the
    // existing transition fence and validates the exact original receipt.
    val externalLifecycle = LocalLifecycleOwner.current.lifecycle
    val externalActivity = LocalActivity.current
    val externalGate = remember(settings, externalLifecycle) { SettingsExternalGate() }
    val observedExternalOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val externalFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    val renderedExternalOwner = observedExternalOwner?.takeIf {
        it.registered && settings.practicePresentation.value === externalFrame && externalFrame.allows(it)
    }
    val renderedExternalVisit = externalGate.visit

    DisposableEffect(externalLifecycle, externalGate) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) externalGate.retire()
        }
        externalLifecycle.addObserver(observer)
        onDispose {
            externalLifecycle.removeObserver(observer)
            externalGate.retire()
        }
    }
    LaunchedEffect(settings, externalFrame) { settings.refreshPracticePresentation() }
    LaunchedEffect(renderedExternalOwner, parentGateAction, appLanguage) {
        externalGate.retireIfOwnerChanged(renderedExternalOwner)
        // This observation is not the dispatch check; it only dismisses an old challenge.
        externalGate.parentRequest?.let { if (it.language != appLanguage) externalGate.retire() }
        if (parentGateAction != null && externalGate.busy) externalGate.retire()
    }

    fun externalResumed(): Boolean =
        externalLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && parentGateAction == null

    fun processExternal(request: SettingsExternalRequest, parentConfirmed: Boolean) {
        scope.launch {
            try {
                // Re-read committed language, not the stale Compose value. The mounted
                // setter retires the visit before suspension, and active locale is
                // checked again synchronously inside the current-owner admission.
                val committedLanguage = try {
                    settings.appLanguage.first()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                if (committedLanguage != request.language) return@launch
                settings.withCurrentGeneralLearningOwnership(request.owner) { current ->
                    val liveFrame = settings.practicePresentation.value
                    if (liveFrame !== request.frame || !liveFrame.allows(current) || !externalResumed()) {
                        return@withCurrentGeneralLearningOwnership
                    }
                    val activeLanguage = AppLanguage.currentActive()
                    if (request.owner.kind == ProfileKind.CHILD && !parentConfirmed) {
                        externalGate.awaitParent(request, current, liveFrame, activeLanguage, externalResumed())
                    } else if (externalGate.consume(request, current, liveFrame, activeLanguage, externalResumed())) {
                        // No identity, user data, arbitrary URI or delayed action is sent.
                        // Consume the receipt before the synchronous external dispatch.
                        if (request.target == SettingsExternalTarget.AD_PRIVACY) {
                            val activity = externalActivity
                            if (current.kind == ProfileKind.ADULT && activity != null &&
                                !activity.isFinishing && !activity.isDestroyed && AdsManager.isPrivacyOptionsRequired.value
                            ) runCatching { AdsManager.presentPrivacyOptions(activity) }
                        } else {
                            request.target.url(request.language != AppLanguage.ENGLISH)?.let { url ->
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            }
                        }
                    }
                }
            } finally {
                // Release only this attempt. A displayed parent challenge stays
                // pending until its exact success, cancellation or retirement.
                externalGate.cancelUnlessWaiting(request)
            }
        }
    }

    fun beginExternal(target: SettingsExternalTarget, language: String) {
        if (language != AppLanguage.currentActive()) return
        val request = externalGate.begin(
            renderedExternalOwner, renderedExternalVisit, externalFrame, target, language, externalResumed(),
        ) ?: return
        processExternal(request, parentConfirmed = false)
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        scope.launch {
            settings.setNotificationsEnabled(granted)
            AmbientLessonScheduler.schedule(
                context = context.applicationContext,
                enabled = granted,
                anchor = RoutineAnchor.fromCode(routineAnchorCode),
                cadence = NotificationCadence.fromCode(notificationCadenceCode),
            )
        }
    }

    // Process-only picker receipt. Recreated or replaced screens cannot adopt an old result.
    var backupOwner by remember { mutableStateOf<PracticeOwnership?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val owner = backupOwner
        backupOwner = null
        if (uri == null || owner == null || owner.kind != ProfileKind.ADULT) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = try {
                if (!settings.withCurrentGeneralLearningOwnership(owner) {}) return@launch
                val payload = userData.exportAllProfiles(settings).toByteArray(Charsets.UTF_8)
                withContext(Dispatchers.IO) {
                    if (!settings.withCurrentGeneralLearningOwnership(owner) {}) return@withContext false
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(payload)
                        out.flush()
                    } != null
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) { false }
            if (settings.withCurrentGeneralLearningOwnership(owner) {}) {
                snackbarHostState.showSnackbar(context.getString(
                    if (ok) R.string.backup_json_saved else R.string.backup_failed,
                ))
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val owner = backupOwner
        backupOwner = null
        if (uri == null || owner == null || owner.kind != ProfileKind.ADULT) return@rememberLauncherForActivityResult
        scope.launch {
            if (!settings.withCurrentGeneralLearningOwnership(owner) {}) return@launch
            val valid = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FavoritesBackup.inspectStream(input)
                    } == true
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) { false }
            }
            if (settings.withCurrentGeneralLearningOwnership(owner) {}) {
                snackbarHostState.showSnackbar(context.getString(
                    if (valid) R.string.backup_held else R.string.backup_failed,
                ))
            }
        }
    }

    val transparentRow = ListItemDefaults.colors(containerColor = Color.Transparent)
    val segmentedColors = SegmentedButtonDefaults.colors(
        activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
        activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    )

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = { Text(stringResource(R.string.tab_settings), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    if (onBack != null) {
                        androidx.compose.material3.IconButton(onClick = onBack) {
                            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 16.dp,
                    bottom = padding.calculateBottomPadding() + 16.dp
                ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SectionHeader(title = stringResource(R.string.settings_app_language))
            AppCard {
                Column(modifier = Modifier.padding(14.dp)) {
                    val languages = listOf(
                        AppLanguage.RUSSIAN to stringResource(R.string.app_language_ru),
                        AppLanguage.TAJIK to stringResource(R.string.app_language_tg),
                        AppLanguage.UZBEK to stringResource(R.string.app_language_uz),
                        AppLanguage.ENGLISH to stringResource(R.string.app_language_en),
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        languages.forEachIndexed { index, (code, label) ->
                            SegmentedButton(
                                selected = appLanguage == code,
                                enabled = !externalGate.changingLocale,
                                onClick = {
                                    if (appLanguage != code) {
                                        val change = externalGate.beginLocaleChange()
                                        if (change != null) scope.launch {
                                            try {
                                                settings.setAppLanguage(code)
                                                AppLanguage.apply(code)
                                            } finally {
                                                externalGate.finishLocaleChange(change)
                                            }
                                        }
                                    }
                                },
                                shape = SegmentedButtonDefaults.itemShape(index, languages.size),
                                colors = segmentedColors,
                            ) {
                                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            SectionHeader(title = stringResource(R.string.settings_appearance))
            AppCard {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val themes = ThemeSetting.entries
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        themes.forEachIndexed { index, item ->
                            SegmentedButton(
                                selected = item == theme,
                                onClick = { scope.launch { settings.setTheme(item) } },
                                shape = SegmentedButtonDefaults.itemShape(index, themes.size),
                                colors = segmentedColors,
                            ) {
                                Text(
                                    when (item) {
                                        ThemeSetting.SYSTEM -> stringResource(R.string.theme_system)
                                        ThemeSetting.LIGHT -> stringResource(R.string.theme_light)
                                        ThemeSetting.DARK -> stringResource(R.string.theme_dark)
                                    },
                                )
                            }
                        }
                    }

                    Text(
                        stringResource(R.string.settings_font_size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val scales = FontScaleSetting.entries
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        scales.forEachIndexed { index, item ->
                            SegmentedButton(
                                selected = item == fontScale,
                                onClick = { scope.launch { settings.setFontScale(item) } },
                                shape = SegmentedButtonDefaults.itemShape(index, scales.size),
                                colors = segmentedColors,
                            ) {
                                Text(
                                    when (item) {
                                        FontScaleSetting.SMALL -> stringResource(R.string.font_small)
                                        FontScaleSetting.MEDIUM -> stringResource(R.string.font_medium)
                                        FontScaleSetting.LARGE -> stringResource(R.string.font_large)
                                    },
                                )
                            }
                        }
                    }

                    Text(
                        stringResource(R.string.settings_speech_speed),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val speeds = listOf(0.75f to "0.75×", 1.0f to "1.0×")
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        speeds.forEachIndexed { index, (rate, label) ->
                            SegmentedButton(
                                selected = kotlin.math.abs(speechRate - rate) < 0.05f,
                                onClick = { scope.launch { settings.setSpeechRate(rate) } },
                                shape = SegmentedButtonDefaults.itemShape(index, speeds.size),
                                colors = segmentedColors,
                            ) { Text(label) }
                        }
                    }
                }
            }

            SectionHeader(title = stringResource(R.string.settings_learning))
            AppCard {
                ListItem(
                    colors = transparentRow,
                    modifier = Modifier.clickable { guardAdultAction { showProfileSwitcher = true } },
                    leadingContent = {
                        ProfileAvatarCircle(
                            avatar = activeProfile.avatar,
                            colorHex = activeProfile.colorHex,
                        )
                    },
                    headlineContent = { Text(activeProfile.localizedDisplayName(), fontWeight = FontWeight.SemiBold) },
                    supportingContent = {
                        Text(stringResource(R.string.profile_limit_badge, minOf(profiles.size, profileLimit), profileLimit))
                    },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                )
                if (profileLimit > 1 && profiles.size >= 2) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    ListItem(
                        colors = transparentRow,
                        leadingContent = { Icon(Icons.Filled.Group, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(stringResource(R.string.profile_ask_on_learn)) },
                        trailingContent = {
                            Switch(
                                checked = askWhoIsLearning,
                                onCheckedChange = { checked -> scope.launch { settings.setAskWhoIsLearning(checked) } },
                            )
                        },
                    )
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val menuSelection = goalSelection?.takeIf { it.first.profileId == activeProfile.id }
                    val menuOrigin = menuSelection?.first
                    val dailyGoal = menuSelection?.second ?: activeProfile.kind.defaultDailyGoal
                    var goalMenuOpen by remember(activeProfile.id, menuOrigin) { mutableStateOf(false) }
                    Box {
                        OutlinedButton(
                            onClick = { goalMenuOpen = true },
                            enabled = menuOrigin != null,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("${stringResource(R.string.settings_daily_goal)}: $dailyGoal") }
                        DropdownMenu(expanded = goalMenuOpen && menuOrigin != null, onDismissRequest = { goalMenuOpen = false }) {
                            SettingsRepository.dailyGoalOptions(dailyGoal).forEach { goal ->
                                DropdownMenuItem(
                                    text = { Text("$goal") },
                                    onClick = {
                                        goalMenuOpen = false
                                        menuOrigin?.let { expected ->
                                            scope.launch {
                                                settings.withCurrentSavedRows(expected) { settings.setDailyGoal(goal) }
                                            }
                                        }
                                    },
                                    modifier = Modifier.semantics { selected = goal == dailyGoal },
                                )
                            }
                        }
                    }
                    Text(
                        "Weekly goal (days/week)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    val weeklyOptions = listOf(2, 3, 5, 7)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        weeklyOptions.forEachIndexed { index, days ->
                            SegmentedButton(
                                selected = days == weeklyGoalDays,
                                onClick = { scope.launch { settings.setWeeklyGoalDays(days) } },
                                shape = SegmentedButtonDefaults.itemShape(index, weeklyOptions.size),
                                colors = segmentedColors,
                            ) { Text("$days") }
                        }
                    }
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                ListItem(
                    colors = transparentRow,
                    headlineContent = { Text("Auto-learn every lookup") },
                    supportingContent = { Text("Off: captures words looked up 2+ times") },
                    trailingContent = {
                        Switch(
                            checked = autoLearnAllLookups,
                            onCheckedChange = { checked -> scope.launch { settings.setAutoLearnAllLookups(checked) } },
                        )
                    },
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                ListItem(
                    colors = transparentRow,
                    headlineContent = { Text("Daily 1-card reminder") },
                    supportingContent = { Text("Quiet hours 22:00–08:00 · pauses if ignored") },
                    trailingContent = {
                        Switch(
                            checked = notificationsEnabled,
                            onCheckedChange = { checked ->
                                if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    scope.launch {
                                        settings.setNotificationsEnabled(checked)
                                        AmbientLessonScheduler.schedule(
                                            context = context.applicationContext,
                                            enabled = checked,
                                            anchor = RoutineAnchor.fromCode(routineAnchorCode),
                                            cadence = NotificationCadence.fromCode(notificationCadenceCode),
                                        )
                                    }
                                }
                            },
                        )
                    },
                )
                if (notificationsEnabled) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.anchor_prompt_title),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val anchors = RoutineAnchor.entries
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            anchors.forEachIndexed { index, anchor ->
                                val shortLabel = when (anchor) {
                                    RoutineAnchor.MORNING_TEA -> "Tea"
                                    RoutineAnchor.COMMUTE -> "Way"
                                    RoutineAnchor.LUNCH -> "Lunch"
                                    RoutineAnchor.EVENING -> "Night"
                                }
                                SegmentedButton(
                                    selected = anchor.code == routineAnchorCode,
                                    onClick = {
                                        scope.launch {
                                            settings.setRoutineAnchor(anchor.code)
                                            AmbientLessonScheduler.schedule(
                                                context = context.applicationContext,
                                                enabled = true,
                                                anchor = anchor,
                                                cadence = NotificationCadence.fromCode(notificationCadenceCode),
                                            )
                                        }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(index, anchors.size),
                                    colors = segmentedColors,
                                ) { Text(shortLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                    }
                    ListItem(
                        colors = transparentRow,
                        headlineContent = { Text("Hide meaning on lock screen") },
                        trailingContent = {
                            Switch(
                                checked = lockScreenPrivate,
                                onCheckedChange = { checked -> scope.launch { settings.setLockScreenPrivate(checked) } },
                            )
                        },
                    )
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                ListItem(
                    colors = transparentRow,
                    modifier = Modifier.clickable(onClick = onOpenPlacement),
                    leadingContent = { Icon(Icons.Filled.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.placement_title)) },
                    supportingContent = {
                        Text(
                            if (hasCompletedPlacement && placementLevel != null) {
                                stringResource(R.string.placement_current_level, placementLevel!!.code)
                            } else {
                                stringResource(R.string.placement_settings_sub)
                            },
                        )
                    },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                ListItem(
                    colors = transparentRow,
                    modifier = Modifier.clickable(onClick = onOpenStudy),
                    leadingContent = { Icon(Icons.Filled.Style, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.study_flashcards)) },
                    supportingContent = { Text(stringResource(R.string.study_flashcards_sub)) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                ListItem(
                    colors = transparentRow,
                    modifier = Modifier.clickable(onClick = onOpenGrammarGuide),
                    leadingContent = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.grammar_guide_title)) },
                    supportingContent = { Text(stringResource(R.string.grammar_guide_sub)) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                )
            }

            PlansButton(settings)
            SectionHeader(title = stringResource(R.string.settings_backup))
            AppCard {
                ListItem(
                    colors = transparentRow,
                    leadingContent = { Icon(Icons.Filled.CloudDone, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.sync_code_title)) },
                    supportingContent = { Text(stringResource(R.string.backup_local_only)) },
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                ListItem(
                    colors = transparentRow,
                    modifier = Modifier.clickable(enabled = renderedExternalOwner?.kind == ProfileKind.ADULT) {
                        val owner = renderedExternalOwner ?: return@clickable
                        if (backupOwner == null && externalResumed() && externalGate.visit === renderedExternalVisit &&
                            !externalGate.busy && settings.practicePresentation.value === externalFrame) {
                            backupOwner = owner
                            exportLauncher.launch("zabonomuz-profiles.json")
                        }
                    },
                    leadingContent = { Icon(Icons.Filled.CloudUpload, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.backup_export_json)) },
                    supportingContent = { Text(stringResource(R.string.backup_export_profiles_sub)) },
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                ListItem(
                    colors = transparentRow,
                    modifier = Modifier.clickable(enabled = renderedExternalOwner?.kind == ProfileKind.ADULT) {
                        val owner = renderedExternalOwner ?: return@clickable
                        // Cloud restore remains strictly gated behind CloudRestoreAdmission;
                        // local file check only, never merging or overwriting stored data.
                        val cloudRestoreAllowed = com.shohlabs.langlearn.data.referrals.CloudRestoreAdmission.canRestoreFromCloud(
                            plan = plan,
                            profileKind = owner.kind,
                            explicitConsentConfirmed = false,
                            sameOwnerVerified = false,
                            freshReadbackVerified = false,
                        )
                        if (!cloudRestoreAllowed && backupOwner == null && externalResumed() &&
                            externalGate.visit === renderedExternalVisit &&
                            !externalGate.busy && settings.practicePresentation.value === externalFrame) {
                            backupOwner = owner
                            importLauncher.launch(arrayOf("application/json", "text/*"))
                        }
                    },
                    leadingContent = { Icon(Icons.Filled.CloudDownload, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.backup_check)) },
                    supportingContent = { Text(stringResource(R.string.backup_held)) },
                )
            }

            SectionHeader(title = stringResource(R.string.settings_about))
            AppCard {
                ListItem(
                    colors = transparentRow,
                    leadingContent = { Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.app_name)) },
                    supportingContent = { Text(stringResource(R.string.settings_app_subtitle, BuildConfig.VERSION_NAME)) },
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                ListItem(
                    colors = transparentRow,
                    leadingContent = { Icon(Icons.Filled.Update, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    headlineContent = { Text(stringResource(R.string.settings_data_version)) },
                    supportingContent = { Text(info?.dataVersion?.ifEmpty { "—" } ?: "…") },
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                val parsedStats = remember(info?.stats) { parseDictionaryStats(info?.stats) }
                ListItem(
                    colors = transparentRow,
                    leadingContent = { Icon(Icons.Filled.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    headlineContent = { Text(stringResource(R.string.settings_stats)) },
                    supportingContent = {
                        Text(formatDictionaryStatsText(context, parsedStats) ?: "…")
                    },
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                ListItem(
                    colors = transparentRow,
                    modifier = Modifier.clickable { showSupportDialog = true },
                    leadingContent = { Icon(Icons.Filled.Feedback, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.settings_report_mistake)) },
                    supportingContent = { Text(stringResource(R.string.settings_report_mistake_sub)) },
                )
                val renderedLanguage = appLanguage
                val webLinks = listOf(
                    Triple(
                        Icons.Filled.Language,
                        R.string.settings_website,
                        SettingsExternalTarget.WEBSITE,
                    ),
                    Triple(
                        Icons.AutoMirrored.Filled.Help,
                        R.string.settings_support,
                        SettingsExternalTarget.SUPPORT,
                    ),
                    Triple(
                        Icons.Filled.PrivacyTip,
                        R.string.settings_privacy_policy,
                        SettingsExternalTarget.PRIVACY_POLICY,
                    ),
                    Triple(
                        Icons.Filled.Description,
                        R.string.settings_terms_of_use,
                        SettingsExternalTarget.TERMS,
                    ),
                )
                webLinks.forEach { (icon, titleRes, target) ->
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    ListItem(
                        colors = transparentRow,
                        modifier = Modifier.clickable(
                            enabled = renderedExternalOwner != null && !externalGate.busy && parentGateAction == null,
                        ) { beginExternal(target, renderedLanguage) },
                        leadingContent = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(stringResource(titleRes)) },
                    )
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Text(
                    text = stringResource(R.string.settings_frequency_attribution),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
                // GDPR: lets users in regions that need it change their ad consent (UMP privacy options).
                val privacyRequired by AdsManager.isPrivacyOptionsRequired.collectAsStateWithLifecycle()
                if (privacyRequired && externalActivity != null && renderedExternalOwner?.kind == ProfileKind.ADULT) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    ListItem(
                        colors = transparentRow,
                        modifier = Modifier.clickable(
                            enabled = !externalGate.busy && parentGateAction == null,
                        ) { beginExternal(SettingsExternalTarget.AD_PRIVACY, renderedLanguage) },
                        leadingContent = { Icon(Icons.Filled.PrivacyTip, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(stringResource(R.string.settings_privacy)) },
                    )
                }
            }
        }
    }

    if (showSupportDialog) {
        val diagnostics = remember(appLanguage, mode, activeProfile.kind) {
            SupportDiagnostics.buildSummary(
                context = context,
                extraContext = linkedMapOf(
                    "App language" to appLanguage,
                    "Dictionary mode" to mode.title,
                    "Kid mode" to activeProfile.isChild.toString(),
                    "Ads enabled" to BuildConfig.ADS_ENABLED.toString(),
                ),
            )
        }
        SupportFeedbackDialog(
            subject = "${BrandConfig.APP_DISPLAY_NAME} feedback",
            diagnostics = diagnostics,
            onDismiss = { showSupportDialog = false },
        )
    }

    if (showProfileSwitcher) {
        ProfileSwitcherSheet(
            settings = settings,
            profileLimit = profileLimit,
            profiles = if (profileLimit > 1) profiles else profiles.filter { it.id == activeProfile.id || (activeProfile.isChild && !it.isChild) },
            activeProfile = activeProfile,
            statsByProfile = profileStats,
            onSelectProfile = { targetId ->
                guardAdultAction {
                    showProfileSwitcher = false
                    scope.launch { settings.switchProfile(targetId) }
                }
            },
            onAddProfileClick = {
                showProfileSwitcher = false
                showAddProfileDialog = true
            },
            onEditProfileClick = { target ->
                showProfileSwitcher = false
                editingProfile = target
            },
            onDismiss = { showProfileSwitcher = false },
        )
    }

    if (showAddProfileDialog && profileLimit > 1) {
        ProfileEditorDialog(
            initialProfile = null,
            existingCount = profiles.size,
            canDelete = false,
            onSave = { name, avatar, colorHex, kind ->
                showAddProfileDialog = false
                scope.launch {
                    settings.addProfile(
                        name = name,
                        avatar = avatar,
                        colorHex = colorHex,
                        kind = kind,
                        switchToNew = true,
                    )
                }
            },
            onDismiss = { showAddProfileDialog = false },
        )
    }

    editingProfile?.let { target ->
        ProfileEditorDialog(
            initialProfile = target,
            existingCount = profiles.size,
            canDelete = profiles.size > 1,
            onSave = { name, avatar, colorHex, kind ->
                editingProfile = null
                scope.launch {
                    settings.updateProfile(
                        id = target.id,
                        name = name,
                        avatar = avatar,
                        colorHex = colorHex,
                        kind = kind,
                    )
                }
            },
            onDelete = {
                editingProfile = null
                scope.launch {
                    val deleted = settings.deleteProfile(target.id)
                    if (deleted) {
                        userData.deleteProfileData(context, target.id)
                    }
                }
            },
            onDismiss = { editingProfile = null },
        )
    }

    externalGate.parentRequest?.let { request ->
        key(request) {
            com.shohlabs.langlearn.ui.components.ParentGateDialog(
                onSuccess = {
                    if (externalGate.confirmParent(request)) processExternal(request, parentConfirmed = true)
                },
                onDismiss = { externalGate.cancel(request) },
            )
        }
    }

    parentGateAction?.let { action ->
        com.shohlabs.langlearn.ui.components.ParentGateDialog(
            onSuccess = {
                parentGateAction = null
                action()
            },
            onDismiss = { parentGateAction = null },
        )
    }
}

internal data class ParsedDictionaryStats(
    val tajik: Int?,
    val russian: Int?,
    val english: Int?,
    val translations: Int?,
    val practiceSentences: Int?,
)

private val STATS_JSON_PAIR_RE = Regex("\"([a-z_]+)\"\\s*:\\s*(\\d+)")

internal fun parseDictionaryStats(rawJson: String?): ParsedDictionaryStats? {
    if (rawJson.isNullOrBlank()) return null
    val map = HashMap<String, Int>()
    for (m in STATS_JSON_PAIR_RE.findAll(rawJson)) {
        val value = m.groupValues[2].toIntOrNull() ?: continue
        map[m.groupValues[1]] = value
    }
    if (map.isEmpty()) return null
    return ParsedDictionaryStats(
        tajik = map["tg"],
        russian = map["ru"],
        english = map["en"],
        translations = map["translations"],
        practiceSentences = map["cloze_cards"] ?: map["examples"],
    )
}

internal fun formatDictionaryStatsSummary(
    stats: ParsedDictionaryStats?,
    tajikLabel: String,
    russianLabel: String,
    englishLabel: String,
    translationsLabel: String,
    sentencesLabel: String,
): String? {
    stats ?: return null
    val nf = NumberFormat.getIntegerInstance()
    val line1 = buildList {
        stats.tajik?.takeIf { it > 0 }?.let { add("$tajikLabel: ${nf.format(it)}") }
        stats.russian?.takeIf { it > 0 }?.let { add("$russianLabel: ${nf.format(it)}") }
        stats.english?.takeIf { it > 0 }?.let { add("$englishLabel: ${nf.format(it)}") }
    }
    if (line1.isEmpty()) return null
    val line2 = buildList {
        stats.translations?.takeIf { it > 0 }?.let { add("$translationsLabel: ${nf.format(it)}") }
        stats.practiceSentences?.takeIf { it > 0 }?.let { add("$sentencesLabel: ${nf.format(it)}") }
    }
    return if (line2.isEmpty()) line1.joinToString(" · ") else "${line1.joinToString(" · ")}\n${line2.joinToString(" · ")}"
}

private fun formatDictionaryStatsText(context: Context, stats: ParsedDictionaryStats?): String? =
    formatDictionaryStatsSummary(
        stats = stats,
        tajikLabel = context.getString(R.string.lang_tajik),
        russianLabel = context.getString(R.string.lang_russian),
        englishLabel = context.getString(R.string.lang_english),
        translationsLabel = context.getString(R.string.settings_stat_translations),
        sentencesLabel = context.getString(R.string.settings_stat_practice_sentences),
    )
