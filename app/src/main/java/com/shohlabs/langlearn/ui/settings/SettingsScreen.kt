package com.shohlabs.langlearn.ui.settings

import android.Manifest
import android.app.Activity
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
import java.util.UUID
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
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
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.FilterChip
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.ResponsiveContentBox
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.shohlabs.langlearn.R
import androidx.activity.compose.LocalActivity
import androidx.compose.material.icons.filled.PrivacyTip
import com.shohlabs.langlearn.ads.AdsManager
import com.shohlabs.langlearn.ambient.AmbientLessonScheduler
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.AppLanguage
import com.shohlabs.langlearn.data.settings.AmbientReminderChoice
import com.shohlabs.langlearn.data.settings.LearnerPreferenceChange
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.FontScaleSetting
import com.shohlabs.langlearn.data.settings.PracticeOwnership
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.ThemeSetting
import com.shohlabs.langlearn.data.user.FavoritesBackup
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryInfo
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.domain.model.StudyPlan
import com.shohlabs.langlearn.ui.components.PlansButton
import com.shohlabs.langlearn.domain.model.RoutineAnchor
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.SectionHeader
import com.shohlabs.langlearn.ui.study.ProfileAvatarCircle
import com.shohlabs.langlearn.ui.study.ProfileEditorDialog
import com.shohlabs.langlearn.ui.study.ProfileSwitcherSheet
import com.shohlabs.langlearn.ui.study.localizedDisplayName

/** Retained only by this mounted Settings screen; never transfer an OS
 * permission result to a different owner, visit, or newer choice. */
private data class ReminderPermissionRequest(
    val choice: AmbientReminderChoice,
    val owner: PracticeOwnership,
    val frame: PracticePresentation,
    val intent: Any,
)

/** In-memory explicit deletion confirmation. A new screen, learner, install,
 * or stored account may never reuse it. Latching retirement keeps off-Main
 * transport admission from resurrecting an invalidated confirmation. */
private class SettingsDeletionIntent(
    val receipt: LearnOwnerReceipt,
    val frame: PracticePresentation,
    val visit: Any,
    val target: com.shohlabs.langlearn.data.cloud.FirebaseAuthSession.DeletionTarget,
) {
    private val active = java.util.concurrent.atomic.AtomicBoolean(true)
    fun active(): Boolean = active.get()
    fun retire() { active.set(false) }
}

internal enum class OnlineAccountDisplay { NO_ACCOUNT, HELD, PENDING }
internal fun onlineAccountDisplay(hasStoredAccount: Boolean, deletionPending: Boolean): OnlineAccountDisplay =
    if (deletionPending) OnlineAccountDisplay.PENDING
    else if (hasStoredAccount) OnlineAccountDisplay.HELD
    else OnlineAccountDisplay.NO_ACCOUNT

/** Only these previously displayed, fixed public destinations may be opened. */
internal enum class SettingsExternalTarget {
    WEBSITE, SUPPORT, PRIVACY_POLICY, TERMS, AD_PRIVACY;

    fun url(language: String): String? {
        if (language !in AppLanguage.supportedCodes) return null
        val useRuLinks = language != AppLanguage.ENGLISH
        return when (this) {
            WEBSITE -> when (language) {
                AppLanguage.ENGLISH -> "https://jahon.web.app/en/"
                AppLanguage.RUSSIAN -> "https://jahon.web.app/ru/"
                AppLanguage.TAJIK -> "https://jahon.web.app/tg/"
                AppLanguage.UZBEK -> "https://jahon.web.app/uz/"
                else -> null
            }
            SUPPORT -> if (useRuLinks) "https://shohrukh-akhmatov.github.io/support/?lang=ru" else "https://shohrukh-akhmatov.github.io/support/"
            PRIVACY_POLICY -> if (useRuLinks) "https://jahon.web.app/ru/privacy.html" else "https://jahon.web.app/en/privacy.html"
            TERMS -> if (useRuLinks) "https://jahon.web.app/ru/terms.html" else "https://jahon.web.app/en/terms.html"
            AD_PRIVACY -> null
        }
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
        if (owner == null || !(owner.registered || owner.admitsAdultFeature) || busy || visit !== renderedVisit || !resumed ||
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
        current != null && (current.registered || current.admitsAdultFeature) && request.owner == current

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

internal enum class SettingsBackupPickerKind { EXPORT, INSPECT }

/** A picker has no app-controlled result ID. Reserve one operation until its
 * matching result and all associated work drain, even if its owner revokes. */
internal class SettingsBackupPickerLease(
    val kind: SettingsBackupPickerKind,
    // A fresh registration key per operation, deliberately never restored
    // or reused by a successor route/Activity/process.
    val resultKey: String = "zabonomuz-backup-" + UUID.randomUUID().toString(),
) {
    private enum class Phase { BINDING, PICKER, PROCESSING, FINISHED }
    @Volatile private var phase = Phase.BINDING
    @Volatile private var revoked = false

    val current: Boolean get() = !revoked && phase != Phase.FINISHED
    val canProcess: Boolean get() = current && phase == Phase.PROCESSING
    fun launched(): Boolean {
        if (!current || phase != Phase.BINDING) return false
        phase = Phase.PICKER
        return true
    }
    fun receive(active: SettingsBackupPickerLease?, kind: SettingsBackupPickerKind, key: String): Boolean {
        if (active !== this || phase != Phase.PICKER || this.kind != kind || resultKey != key) return false
        phase = Phase.PROCESSING
        return true // Drain the correct callback even after revocation.
    }
    fun revoke() { revoked = true }
    fun finish() { revoked = true; phase = Phase.FINISHED }
}

private data class SettingsBackupMountedBinding(
    val owner: PracticeOwnership,
    val frame: PracticePresentation,
    val witness: Any,
    val receipt: LearnOwnerReceipt,
)

private class SettingsBackupPickerRequest(
    val lease: SettingsBackupPickerLease,
    val owner: PracticeOwnership,
    val frame: PracticePresentation,
    val witness: Any,
    val activity: Activity,
    val registry: ActivityResultRegistry,
    val mount: Any,
    val receipt: LearnOwnerReceipt,
) {
    // Main-thread only. Unregister exactly this operation's callback; a
    // delayed result for its never-reused registry key cannot become a
    // successor's result even after recreation.
    var registration: ActivityResultLauncher<*>? = null
    fun unregister() {
        val old = registration
        registration = null
        old?.let { runCatching { it.unregister() } }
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
    val reminderChoice by settings.ambientReminderChoices.collectAsStateWithLifecycle(initialValue = null)
    val notificationsEnabled = reminderChoice?.enabled == true
    val routineAnchorCode = reminderChoice?.anchor?.code ?: RoutineAnchor.EVENING.code
    val lockScreenPrivate = reminderChoice?.lockScreenPrivate ?: true
    val observedLearnerPreferences by settings.learnerPreferences.collectAsStateWithLifecycle(initialValue = null)
    val autoLearnAllLookups by settings.autoLearnAllLookups.collectAsStateWithLifecycle(initialValue = false)
    val info by produceState<DictionaryInfo?>(initialValue = null, dictionary) {
        value = dictionary.info()
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val privacyVisit = remember(settings) { com.shohlabs.langlearn.ads.PrivacyOnlyVisit() }
    var privacyActive by remember(settings) { mutableStateOf(false) }
    fun retirePrivacy() { privacyVisit.retire(); privacyActive = false }
    fun finishPrivacy(ticket: Any) {
        if (privacyVisit.finish(ticket)) privacyActive = false
    }
    val plan by settings.studyPlan.collectAsStateWithLifecycle(initialValue = StudyPlan.FREE)
    val profileLimit = StudyAccessPolicy.effectiveProfileLimit(plan)
    var showProfileSwitcher by remember { mutableStateOf(false) }
    var showAddProfileDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<LearnerProfile?>(null) }
    var profileEditorLaunch by remember { mutableStateOf<SettingsRepository.ProfileEditorReceipt?>(null) }
    val observedProfileOptions by settings.profileManagementOptions.collectAsStateWithLifecycle(initialValue = null)
    val renderedProfileOptions = observedProfileOptions?.takeIf {
        it.active == activeProfile && it.profiles == profiles
    }

    fun openProfileEditor(original: SettingsRepository.ProfileEditorReceipt?, closeSwitcher: Boolean) {
        val receipt = original ?: return
        if (profileEditorLaunch != null) return
        scope.launch {
            if (!settings.confirmProfileEditor(receipt) || profileEditorLaunch != null) return@launch
            retirePrivacy()
            profileEditorLaunch = receipt
            if (closeSwitcher) showProfileSwitcher = false
            editingProfile = receipt.target
            showAddProfileDialog = receipt.target == null
        }
    }

    var showSupportDialog by remember { mutableStateOf(false) }
    var parentGateAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val guardAdultAction: (() -> Unit) -> Unit = { action ->
        retirePrivacy()
        if (activeProfile.isChild) parentGateAction = action else action()
    }

    fun requestProfileSwitch(original: SettingsRepository.ProfileSwitchReceipt?, closeSwitcher: Boolean) {
        val receipt = original ?: return
        scope.launch {
            if (!settings.confirmProfileSwitch(receipt)) return@launch
            retirePrivacy()
            val action: () -> Unit = {
                scope.launch {
                    if (settings.switchProfileFromSheet(receipt, parentConfirmed = receipt.needsParent) && closeSwitcher)
                        showProfileSwitcher = false
                }
                Unit
            }
            if (receipt.needsParent) {
                if (parentGateAction == null) parentGateAction = action
            } else action()
        }
    }


    // Observations are only for rendering; every tap/gate return re-enters the
    // existing transition fence and validates the exact original receipt.
    val externalLifecycle = LocalLifecycleOwner.current.lifecycle
    val externalActivity = LocalActivity.current
    val externalGate = remember(settings, externalLifecycle) { SettingsExternalGate() }
    val observedExternalOwner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val externalFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    val renderedExternalOwner = observedExternalOwner?.takeIf {
        (it.registered || it.admitsAdultFeature) && settings.practicePresentation.value === externalFrame && externalFrame.allows(it)
    }
    val deletionMountedWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    var deletionConfirmation by remember(settings, externalLifecycle) { mutableStateOf<SettingsDeletionIntent?>(null) }
    var deletionSending by remember(settings, externalLifecycle) { mutableStateOf<SettingsDeletionIntent?>(null) }
    var deletionCapture by remember(settings, externalLifecycle) { mutableStateOf<Any?>(null) }
    var hasStoredOnlineAccount by remember(settings, externalLifecycle) {
        mutableStateOf(com.shohlabs.langlearn.data.cloud.FirebaseOnlineIdentityCoordinator.hasStoredAccount())
    }
    var onlineDeletionPending by remember(settings, externalLifecycle) {
        mutableStateOf(com.shohlabs.langlearn.data.cloud.FirebaseOnlineIdentityCoordinator.hasPendingDeletion())
    }
    fun refreshOnlineAccountStatus() {
        hasStoredOnlineAccount = com.shohlabs.langlearn.data.cloud.FirebaseOnlineIdentityCoordinator.hasStoredAccount()
        onlineDeletionPending = com.shohlabs.langlearn.data.cloud.FirebaseOnlineIdentityCoordinator.hasPendingDeletion()
    }
    fun retireDeletion() {
        deletionCapture = null
        deletionConfirmation?.retire()
        deletionConfirmation = null
        deletionSending?.retire()
    }
    // Safe read-only admission at the IO transport's actual send boundary.
    // No Compose state is sampled here; physical mount/frame are exact witnesses.
    fun deletionDispatchCurrent(request: SettingsDeletionIntent): Boolean = request.active() &&
        request.receipt.settingsAttachment.isCurrent.value &&
        userData.isCurrentReaderLibraryMount(request.receipt, request.frame, request.receipt.mountedStore.witness)

    fun deletionCurrent(request: SettingsDeletionIntent): Boolean =
        deletionDispatchCurrent(request) && externalGate.visit === request.visit &&
            observedExternalOwner == request.receipt.settingsOwner && externalFrame === request.frame &&
            activeProfile.id == request.receipt.profileId && !activeProfile.isChild &&
            externalLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            !externalGate.changingLocale && parentGateAction == null

    DisposableEffect(settings, externalLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshOnlineAccountStatus()
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) retireDeletion()
        }
        externalLifecycle.addObserver(observer)
        onDispose { retireDeletion(); externalLifecycle.removeObserver(observer) }
    }
    SideEffect {
        deletionConfirmation?.let { if (!deletionCurrent(it)) retireDeletion() }
        deletionSending?.let { if (!deletionCurrent(it)) it.retire() }
    }

    fun openDeletionConfirmation() {
        val owner = renderedExternalOwner ?: return
        val frame = externalFrame
        val visit = externalGate.visit
        val witness = deletionMountedWitness ?: return
        if (owner.kind != ProfileKind.ADULT || owner.learner.profileId != activeProfile.id ||
            activeProfile.isChild || deletionCapture != null || deletionConfirmation != null || deletionSending != null ||
            externalGate.changingLocale || parentGateAction != null ||
            !externalLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val capture = Any()
        deletionCapture = capture
        fun current(): Boolean = deletionCapture === capture && externalGate.visit === visit &&
            observedExternalOwner == owner && activeProfile.id == owner.learner.profileId &&
            !activeProfile.isChild && settings.practicePresentation.value === frame && frame.allows(owner) &&
            deletionMountedWitness === witness && userData.currentLearnStoreWitness() === witness &&
            !externalGate.changingLocale && parentGateAction == null &&
            externalLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        scope.launch {
            try {
                val receipt = userData.captureLearnOwnerReceipt(owner)
                val installId = settings.installId.first().takeIf { it.isNotBlank() }
                if (!current()) return@launch
                if (receipt == null || installId == null || receipt.mountedStore.witness !== witness ||
                    !userData.isCurrentReaderLibraryMount(receipt, frame, witness)) {
                    refreshOnlineAccountStatus()
                    android.widget.Toast.makeText(context, R.string.online_account_deletion_association_unavailable,
                        android.widget.Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val target = withContext(Dispatchers.IO) {
                    com.shohlabs.langlearn.data.cloud.FirebaseAuthSession.captureDeletionTarget(installId)
                }
                if (!current()) return@launch
                if (target == null || settings.installId.first() != installId) {
                    refreshOnlineAccountStatus()
                    android.widget.Toast.makeText(context, R.string.online_account_deletion_association_unavailable,
                        android.widget.Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val request = SettingsDeletionIntent(receipt, frame, visit, target)
                userData.withCurrentLearnOwnerReceipt(receipt) {
                    if (current() && deletionCurrent(request)) deletionConfirmation = request
                    else request.retire()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (current()) android.widget.Toast.makeText(context, R.string.online_account_deletion_association_unavailable,
                    android.widget.Toast.LENGTH_SHORT).show()
            } finally { if (deletionCapture === capture) deletionCapture = null }
        }
    }

    fun confirmOnlineDeletion(request: SettingsDeletionIntent) {
        if (deletionConfirmation !== request || deletionSending != null || !deletionCurrent(request)) {
            request.retire()
            if (deletionConfirmation === request) deletionConfirmation = null
            return
        }
        deletionConfirmation = null
        deletionSending = request
        scope.launch {
            try {
                suspend fun admitOriginalMount(): Boolean = withContext(Dispatchers.Main.immediate) {
                    if (deletionSending !== request || !deletionCurrent(request) ||
                        settings.installId.first() != request.target.installId) return@withContext false
                    var admitted = false
                    val exact = userData.withCurrentLearnOwnerReceipt(request.receipt) {
                        admitted = deletionSending === request && deletionCurrent(request)
                    }
                    exact && admitted && deletionCurrent(request)
                }
                if (!admitOriginalMount()) return@launch
                val result = com.shohlabs.langlearn.data.cloud.FirebaseOnlineIdentityCoordinator.deleteOnlineAccount(
                    settings, request.target, ::admitOriginalMount, { deletionDispatchCurrent(request) },
                )
                refreshOnlineAccountStatus()
                if (deletionSending === request && deletionCurrent(request)) {
                    android.widget.Toast.makeText(context, context.getString(when (result) {
                        com.shohlabs.langlearn.data.cloud.SupabaseSyncClient.AccountDeletionResult.UNCONFIRMED -> R.string.online_account_deletion_unconfirmed
                        com.shohlabs.langlearn.data.cloud.SupabaseSyncClient.AccountDeletionResult.REQUESTED_PENDING -> R.string.online_account_deletion_pending
                        com.shohlabs.langlearn.data.cloud.SupabaseSyncClient.AccountDeletionResult.FAILED -> R.string.online_account_deletion_failed
                    }), android.widget.Toast.LENGTH_SHORT).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                refreshOnlineAccountStatus()
                if (deletionSending === request && deletionCurrent(request))
                    android.widget.Toast.makeText(context,
                        if (onlineDeletionPending) R.string.online_account_deletion_unconfirmed else R.string.online_account_deletion_failed,
                        android.widget.Toast.LENGTH_SHORT).show()
            } finally {
                request.retire()
                if (deletionSending === request) deletionSending = null
            }
        }
    }

    val renderedExternalVisit = externalGate.visit
    val learnerPreferences = observedLearnerPreferences?.takeIf {
        it.matches(activeProfile, settings.practicePresentation.value) && it.frame === externalFrame
    }
    var weeklyWrite by remember(settings, externalLifecycle) { mutableStateOf<Any?>(null) }
    val latestLearnerPreferences by rememberUpdatedState(learnerPreferences)

    fun chooseWeeklyDays(days: Int) {
        val snapshot = learnerPreferences ?: return
        val visit = renderedExternalVisit
        if (weeklyWrite != null) return
        val request = Any()
        weeklyWrite = request
        fun current(): Boolean {
            val latest = latestLearnerPreferences
            return weeklyWrite === request && externalGate.visit === visit &&
                externalLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                !externalGate.changingLocale && latest != null && latest.owner == snapshot.owner &&
                latest.frame === snapshot.frame && settings.practicePresentation.value === snapshot.frame &&
                snapshot.frame.allows(snapshot.owner)
        }
        retirePrivacy()
        scope.launch {
            try {
                if (current()) settings.updateLearnerPreference(snapshot, LearnerPreferenceChange.WeeklyDays(days), ::current)
            } finally {
                if (weeklyWrite === request) weeklyWrite = null
            }
        }
    }

    DisposableEffect(externalLifecycle, externalGate) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) { externalGate.retire(); retirePrivacy() }
        }
        externalLifecycle.addObserver(observer)
        onDispose {
            externalLifecycle.removeObserver(observer)
            externalGate.retire()
            retirePrivacy()
        }
    }
    val privacyView = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(privacyView, privacyVisit) {
        val windowObserver = privacyView.viewTreeObserver
        val listener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (!focused) retirePrivacy()
        }
        windowObserver.addOnWindowFocusChangeListener(listener)
        onDispose {
            if (windowObserver.isAlive) windowObserver.removeOnWindowFocusChangeListener(listener)
            retirePrivacy()
        }
    }
    LaunchedEffect(settings, externalFrame) { settings.refreshPracticePresentation() }
    LaunchedEffect(renderedExternalOwner, externalFrame, parentGateAction, appLanguage) {
        retirePrivacy()
        externalGate.retireIfOwnerChanged(renderedExternalOwner)
        // This observation is not the dispatch check; it only dismisses an old challenge.
        externalGate.parentRequest?.let { if (it.language != appLanguage) externalGate.retire() }
        if (parentGateAction != null && externalGate.busy) externalGate.retire()
    }

    fun externalResumed(): Boolean =
        externalLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && parentGateAction == null

    fun processExternal(
        request: SettingsExternalRequest,
        parentConfirmed: Boolean,
        privacyTicket: Any? = null,
        privacyAllowed: () -> Boolean = { false },
    ) {
        scope.launch {
            var privacyDispatched = false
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
                    } else if ((request.target != SettingsExternalTarget.AD_PRIVACY ||
                            (privacyTicket != null && privacyVisit.current(privacyTicket) && privacyAllowed())) &&
                        externalGate.consume(request, current, liveFrame, activeLanguage, externalResumed())) {
                        // No identity, user data, arbitrary URI or delayed action is sent.
                        // Consume the receipt before the synchronous external dispatch.
                        if (request.target == SettingsExternalTarget.AD_PRIVACY) {
                            val activity = externalActivity
                            if (current.kind == ProfileKind.ADULT && activity != null &&
                                !activity.isFinishing && !activity.isDestroyed
                            ) runCatching {
                                privacyDispatched = true
                                AdsManager.presentPrivacyOptions(
                                    activity,
                                    stillRequested = {
                                        privacyTicket != null && privacyVisit.current(privacyTicket) && privacyAllowed() &&
                                            externalGate.visit === request.visit &&
                                            settings.practicePresentation.value === request.frame &&
                                            externalResumed() && AppLanguage.currentActive() == request.language
                                    },
                                    onResult = result@{ result ->
                                        if (privacyTicket == null || !privacyVisit.current(privacyTicket)) return@result
                                        val showResult = privacyAllowed() && externalGate.visit === request.visit &&
                                            settings.practicePresentation.value === request.frame &&
                                            externalResumed() && AppLanguage.currentActive() == request.language
                                        finishPrivacy(privacyTicket)
                                        if (!showResult) return@result
                                        val message = when (result) {
                                            AdsManager.PrivacyOnlyResult.SHOWN -> null
                                            AdsManager.PrivacyOnlyResult.NOT_REQUIRED -> R.string.settings_ad_privacy_not_required
                                            AdsManager.PrivacyOnlyResult.UNAVAILABLE -> R.string.settings_ad_privacy_unavailable
                                            AdsManager.PrivacyOnlyResult.FAILED -> R.string.settings_ad_privacy_retry
                                        }
                                        message?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show() }
                                    },
                                )
                            }.onFailure { privacyTicket?.let { finishPrivacy(it) } }
                        } else {
                            request.target.url(request.language)?.let { url ->
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            }
                        }
                    }
                }
            } finally {
                // Release only this attempt. A displayed parent challenge stays
                // pending until its exact success, cancellation or retirement.
                externalGate.cancelUnlessWaiting(request)
                if (!privacyDispatched) privacyTicket?.let { finishPrivacy(it) }
            }
        }
    }

    fun beginExternal(target: SettingsExternalTarget, language: String, privacyAllowed: () -> Boolean = { false }) {
        if (target == SettingsExternalTarget.AD_PRIVACY && privacyActive) { retirePrivacy(); return }
        if (language != AppLanguage.currentActive() || (target == SettingsExternalTarget.AD_PRIVACY && !privacyAllowed())) return
        val request = externalGate.begin(
            renderedExternalOwner, renderedExternalVisit, externalFrame, target, language, externalResumed(),
        ) ?: return
        retirePrivacy()
        val privacyTicket = if (target == SettingsExternalTarget.AD_PRIVACY) privacyVisit.begin().also { privacyActive = true } else null
        processExternal(request, parentConfirmed = false, privacyTicket = privacyTicket, privacyAllowed = privacyAllowed)
    }

    var reminderIntent by remember { mutableStateOf(Any()) }
    var reminderPermissionRequest by remember { mutableStateOf<ReminderPermissionRequest?>(null) }
    var reminderPermissionResult by remember { mutableStateOf<Pair<ReminderPermissionRequest, Boolean>?>(null) }
    // A recreated screen cannot consume the previous request, but must drain
    // the pending ActivityResult rather than associate it with a second prompt.
    var reminderPermissionOutstanding by rememberSaveable { mutableStateOf(false) }
    var reminderScreenResumed by remember(externalLifecycle) {
        mutableStateOf(externalLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(externalLifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            reminderScreenResumed = externalLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        externalLifecycle.addObserver(observer)
        onDispose {
            externalLifecycle.removeObserver(observer)
            reminderIntent = Any()
        }
    }

    fun currentReminderRequest(): ReminderPermissionRequest? {
        val choice = reminderChoice ?: return null
        val owner = observedExternalOwner ?: return null
        if (!externalResumed() || settings.practicePresentation.value !== externalFrame ||
            !externalFrame.allows(owner)) return null
        retirePrivacy()
        val intent = Any()
        reminderIntent = intent
        return ReminderPermissionRequest(choice, owner, externalFrame, intent)
    }

    fun reminderCurrent(request: ReminderPermissionRequest): Boolean =
        reminderIntent === request.intent && externalResumed() &&
            settings.practicePresentation.value === request.frame && request.frame.allows(request.owner)

    fun commitReminder(
        request: ReminderPermissionRequest,
        enabled: Boolean? = null,
        anchor: RoutineAnchor? = null,
        privacy: Boolean? = null,
    ) {
        scope.launch {
            settings.applyAmbientReminderChoice(
                request.choice, request.owner, request.frame,
                current = { reminderCurrent(request) },
                enabled = enabled, anchor = anchor, lockScreenPrivate = privacy,
                onCommittedDisabled = { previous ->
                    AmbientLessonScheduler.cancelCurrentLesson(context.applicationContext, previous)
                },
            )
            // Reads current durable choice even if this request was denied or
            // its acknowledgment was lost. Never schedule the captured draft.
            AmbientLessonScheduler.reconcile(context.applicationContext, settings)
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val request = reminderPermissionRequest
        reminderPermissionRequest = null
        reminderPermissionOutstanding = false
        if (request != null && reminderIntent === request.intent)
            reminderPermissionResult = request to granted
    }
    LaunchedEffect(reminderPermissionResult, reminderScreenResumed) {
        val result = reminderPermissionResult
        if (result != null && reminderScreenResumed) {
            reminderPermissionResult = null
            if (reminderCurrent(result.first)) commitReminder(result.first, enabled = result.second)
        }
    }

    // Explicit manual adult backup stays free. The ordinary external-link
    // visit retires on picker pause, so keep a distinct, process-only mounted
    // visit and one outstanding picker/processing generation until it drains.
    val backupRegistry = (externalActivity as? ActivityResultRegistryOwner)?.activityResultRegistry
    val backupMount = remember(settings, userData, externalLifecycle, externalActivity, backupRegistry) { Any() }
    var backupRequest by remember(backupMount) { mutableStateOf<SettingsBackupPickerRequest?>(null) }
    var backupResult by remember(backupMount) { mutableStateOf<Pair<SettingsBackupPickerRequest, Uri>?>(null) }
    // null: normal; false: retry locally; true: unknown picker dispatch, reopen Settings.
    var backupPickerRecovery by remember(backupMount) { mutableStateOf<Boolean?>(null) }
    var backupScreenResumed by remember(backupMount) {
        mutableStateOf(externalLifecycle.currentState == Lifecycle.State.RESUMED)
    }
    val backupWitness by userData.mountedLearnStoreWitness.collectAsStateWithLifecycle(initialValue = null)
    // Enable only after the visible route already holds its actual mounted
    // receipt. Never capture a new attachment on behalf of an old tap.
    val backupBinding by produceState<SettingsBackupMountedBinding?>(null,
        backupMount, renderedExternalOwner, externalFrame, backupWitness) {
        value = null
        val owner = renderedExternalOwner ?: return@produceState
        val frame = externalFrame
        val witness = backupWitness ?: return@produceState
        if (owner.kind != ProfileKind.ADULT || settings.practicePresentation.value !== frame ||
            !frame.allows(owner) || userData.currentLearnStoreWitness() !== witness) return@produceState
        val receipt = userData.captureLearnOwnerReceipt(owner) ?: return@produceState
        if (!receipt.settingsAttachment.isCurrent.value ||
            !userData.isCurrentReaderLibraryMount(receipt, frame, witness)) return@produceState
        value = SettingsBackupMountedBinding(owner, frame, witness, receipt)
        // Material attachment revocation masks the old binding. Fresh view
        // or changed mounted owner/frame may obtain a new visible binding.
        receipt.settingsAttachment.isCurrent.first { !it }
        value = null
    }
    val renderedBackupBinding = backupBinding

    fun finishBackup(request: SettingsBackupPickerRequest) {
        request.lease.finish()
        request.unregister()
        if (backupRequest === request) {
            if (backupPickerRecovery == true) backupPickerRecovery = null
            backupRequest = null
            if (backupResult?.first === request) backupResult = null
        }
    }

    // Direct source checks are authority; lifecycle/Flow observations merely
    // retire earlier. No database opening or remint of the rendered owner.
    fun backupPhysicalCurrent(request: SettingsBackupPickerRequest, receipt: LearnOwnerReceipt): Boolean =
        request.lease.current && receipt.settingsAttachment.isCurrent.value &&
            userData.isCurrentReaderLibraryMount(receipt, request.frame, request.witness)

    fun backupUiCurrent(request: SettingsBackupPickerRequest, requireResumed: Boolean): Boolean =
        backupRequest === request && request.lease.current && request.mount === backupMount &&
            externalActivity === request.activity && backupRegistry === request.registry &&
            !request.activity.isFinishing && !request.activity.isDestroyed &&
            parentGateAction == null && settings.practicePresentation.value === request.frame &&
            request.frame.allows(request.owner) &&
            (!requireResumed || externalResumed())

    suspend fun backupAdmitted(request: SettingsBackupPickerRequest, receipt: LearnOwnerReceipt): Boolean {
        if (!backupUiCurrent(request, true) || !backupPhysicalCurrent(request, receipt)) return false
        var admitted = false
        // Synchronous no-I/O callback only; do not enter the repository again
        // while its Settings/store locks are held.
        val exact = userData.withCurrentLearnOwnerReceipt(receipt) { admitted = backupUiCurrent(request, true) }
        return exact && admitted && backupUiCurrent(request, true) && backupPhysicalCurrent(request, receipt)
    }

    DisposableEffect(backupMount) {
        val observer = LifecycleEventObserver { _, event ->
            backupScreenResumed = externalLifecycle.currentState == Lifecycle.State.RESUMED
            // A normal picker pause is expected before its selected URI exists.
            // A real destroy, or pause during private processing, revokes.
            if (event == Lifecycle.Event.ON_DESTROY) {
                backupRequest?.let { request -> request.lease.revoke(); request.unregister() }
            } else if ((event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) &&
                backupRequest?.lease?.canProcess == true) backupRequest?.lease?.revoke()
        }
        externalLifecycle.addObserver(observer)
        onDispose {
            externalLifecycle.removeObserver(observer)
            backupRequest?.let { request -> request.lease.revoke(); request.unregister() }
        }
    }
    LaunchedEffect(backupRequest, backupWitness, externalFrame, observedExternalOwner, parentGateAction) {
        val request = backupRequest ?: return@LaunchedEffect
        if (!backupUiCurrent(request, false) || !backupPhysicalCurrent(request, request.receipt)) {
            request.lease.revoke()
        }
    }
    LaunchedEffect(backupRequest) {
        val request = backupRequest ?: return@LaunchedEffect
        request.receipt.settingsAttachment.isCurrent.collect { current ->
            if (!current && backupRequest === request) request.lease.revoke()
        }
    }

    fun receiveBackup(request: SettingsBackupPickerRequest, kind: SettingsBackupPickerKind, key: String, uri: Uri?) {
        // The Registry callback captures the original request and immutable
        // unique key; it never looks up current same-kind work as its owner.
        if (backupRequest !== request) {
            request.lease.revoke()
            request.unregister()
            return
        }
        if (!request.lease.receive(backupRequest?.lease, kind, key)) return
        val receipt = request.receipt
        if (uri == null || !backupUiCurrent(request, false) ||
            !backupPhysicalCurrent(request, receipt)) {
            finishBackup(request)
        } else {
            // ActivityResult can arrive at STARTED before RESUMED. Keep the
            // original result until this same mounted route resumes.
            backupResult = request to uri
        }
    }
    LaunchedEffect(backupResult, backupScreenResumed) {
        val result = backupResult ?: return@LaunchedEffect
        val (request, uri) = result
        val receipt = request.receipt
        if (!backupUiCurrent(request, false) || !backupPhysicalCurrent(request, receipt)) {
            finishBackup(request)
            return@LaunchedEffect
        }
        if (!backupScreenResumed) return@LaunchedEffect
        backupResult = null
        scope.launch {
            try {
                if (!request.lease.canProcess || !backupAdmitted(request, receipt)) return@launch
                val ok = try {
                    if (request.lease.kind == SettingsBackupPickerKind.EXPORT) {
                        // Original explicit adult authorization covers the local
                        // all-profile JSON snapshot only. Never restore here.
                        val payload = withContext(Dispatchers.IO) {
                            if (!request.lease.canProcess || !backupPhysicalCurrent(request, receipt)) {
                                return@withContext null
                            }
                            FavoritesBackup.validatedProfileExportBytes(userData.exportAllProfiles(settings))
                        }
                        if (!backupAdmitted(request, receipt)) return@launch
                        if (payload == null) false else withContext(Dispatchers.IO) {
                            // Last direct check before dispatching the chosen URI.
                            // After an admitted write starts, it cannot be recalled;
                            // never delete a possibly partial user file or show
                            // success after ownership/lifecycle loss.
                            if (!request.lease.canProcess || !backupPhysicalCurrent(request, receipt)) {
                                return@withContext false
                            }
                            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                                if (!request.lease.canProcess || !backupPhysicalCurrent(request, receipt)) {
                                    return@use false
                                }
                                out.write(payload)
                                out.flush()
                                request.lease.canProcess && backupPhysicalCurrent(request, receipt)
                            } == true
                        }
                    } else {
                        withContext(Dispatchers.IO) {
                            if (!request.lease.canProcess || !backupPhysicalCurrent(request, receipt)) {
                                return@withContext false
                            }
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                request.lease.canProcess && backupPhysicalCurrent(request, receipt) &&
                                    FavoritesBackup.inspectStream(input)
                            } == true
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) { false }
                if (request.lease.canProcess && backupAdmitted(request, receipt)) {
                    val status = if (!ok) R.string.backup_failed
                        else if (request.lease.kind == SettingsBackupPickerKind.EXPORT) R.string.backup_json_saved
                        else R.string.backup_held
                    snackbarHostState.showSnackbar(context.getString(status))
                }
            } finally {
                finishBackup(request)
            }
        }
    }

    fun beginBackup(kind: SettingsBackupPickerKind) {
        val owner = renderedExternalOwner ?: return
        val activity = externalActivity ?: return
        val registry = backupRegistry ?: return
        val binding = renderedBackupBinding ?: return
        if (backupBinding !== binding || owner.kind != ProfileKind.ADULT ||
            binding.owner != owner || binding.frame !== externalFrame ||
            backupRequest != null || !externalResumed() || externalGate.visit !== renderedExternalVisit ||
            externalGate.busy || activity.isFinishing || activity.isDestroyed ||
            settings.practicePresentation.value !== externalFrame || !externalFrame.allows(owner) ||
            !binding.receipt.settingsAttachment.isCurrent.value ||
            !userData.isCurrentReaderLibraryMount(binding.receipt, binding.frame, binding.witness)) return
        retirePrivacy()
        val request = SettingsBackupPickerRequest(SettingsBackupPickerLease(kind), owner,
            binding.frame, binding.witness, activity, registry, backupMount, binding.receipt)
        backupPickerRecovery = null
        backupRequest = request // Reserve before the first suspension.
        scope.launch {
            var dispatchAttempted = false
            try {
                if (!backupAdmitted(request, request.receipt) || externalGate.visit !== renderedExternalVisit ||
                    externalGate.busy) return@launch
                val key = request.lease.resultKey
                // Non-lifecycle register is intentional for an explicit
                // already-RESUMED action. Own unregister on finish/dispose.
                // The registry's unique key, not order/kind, routes the result.
                if (kind == SettingsBackupPickerKind.EXPORT) {
                    val launcher = request.registry.register(key,
                        ActivityResultContracts.CreateDocument("application/json")) { uri ->
                        receiveBackup(request, SettingsBackupPickerKind.EXPORT, key, uri)
                    }
                    request.registration = launcher
                    if (!backupUiCurrent(request, true) || !backupPhysicalCurrent(request, request.receipt) ||
                        !request.lease.launched()) return@launch
                    dispatchAttempted = true
                    launcher.launch("zabonomuz-profiles.json")
                } else {
                    val launcher = request.registry.register(key, ActivityResultContracts.OpenDocument()) { uri ->
                        receiveBackup(request, SettingsBackupPickerKind.INSPECT, key, uri)
                    }
                    request.registration = launcher
                    if (!backupUiCurrent(request, true) || !backupPhysicalCurrent(request, request.receipt) ||
                        !request.lease.launched()) return@launch
                    dispatchAttempted = true
                    launcher.launch(arrayOf("application/json", "text/*"))
                }
            } catch (cancelled: CancellationException) {
                request.lease.revoke()
                throw cancelled
            } catch (_: Exception) {
                // An ambiguous platform launch must not permit another result
                // to be adopted under a new same-kind generation. Reopen the
                // Settings route if no callback is delivered.
                if (backupRequest === request) backupPickerRecovery = dispatchAttempted
                request.lease.revoke()
            } finally {
                if (!dispatchAttempted) finishBackup(request)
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
                        androidx.compose.material3.IconButton(onClick = { retirePrivacy(); onBack() }) {
                            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val layout = LocalResponsiveLayout.current
        val useCompactChips = layout.isNarrowPhone || androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.25f
        ResponsiveContentBox(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = layout.screenHorizontalPadding, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(layout.sectionSpacing),
            ) {
            SectionHeader(title = stringResource(R.string.settings_app_language))
            AppCard {
                Column(modifier = Modifier.padding(layout.cardPadding)) {
                    val languages = listOf(
                        AppLanguage.RUSSIAN to stringResource(R.string.app_language_ru),
                        AppLanguage.TAJIK to stringResource(R.string.app_language_tg),
                        AppLanguage.UZBEK to stringResource(R.string.app_language_uz),
                        AppLanguage.ENGLISH to stringResource(R.string.app_language_en),
                    )
                    val selectLanguage: (String) -> Unit = { code ->
                        if (appLanguage != code) {
                            val change = externalGate.beginLocaleChange()
                            if (change != null) { retirePrivacy() }
                            if (change != null) scope.launch {
                                try {
                                    settings.setAppLanguage(code)
                                    AppLanguage.apply(code)
                                } finally {
                                    externalGate.finishLocaleChange(change)
                                }
                            }
                        }
                    }
                    if (useCompactChips) {
                        AdaptiveChipRow(modifier = Modifier.fillMaxWidth()) {
                            languages.forEach { (code, label) ->
                                FilterChip(
                                    selected = appLanguage == code,
                                    enabled = !externalGate.changingLocale,
                                    onClick = { selectLanguage(code) },
                                    label = { Text(label) },
                                )
                            }
                        }
                    } else {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            languages.forEachIndexed { index, (code, label) ->
                                SegmentedButton(
                                    selected = appLanguage == code,
                                    enabled = !externalGate.changingLocale,
                                    onClick = { selectLanguage(code) },
                                    shape = SegmentedButtonDefaults.itemShape(index, languages.size),
                                    colors = segmentedColors,
                                ) {
                                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }

            SectionHeader(title = stringResource(R.string.settings_appearance))
            AppCard {
                Column(
                    modifier = Modifier.padding(layout.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val themes = ThemeSetting.entries
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        themes.forEachIndexed { index, item ->
                            SegmentedButton(
                                selected = item == theme,
                                onClick = { retirePrivacy(); scope.launch { settings.setTheme(item) } },
                                shape = SegmentedButtonDefaults.itemShape(index, themes.size),
                                colors = segmentedColors,
                            ) {
                                Text(
                                    when (item) {
                                        ThemeSetting.SYSTEM -> stringResource(R.string.theme_system)
                                        ThemeSetting.LIGHT -> stringResource(R.string.theme_light)
                                        ThemeSetting.DARK -> stringResource(R.string.theme_dark)
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
                                onClick = { retirePrivacy(); scope.launch { settings.setFontScale(item) } },
                                shape = SegmentedButtonDefaults.itemShape(index, scales.size),
                                colors = segmentedColors,
                            ) {
                                Text(
                                    when (item) {
                                        FontScaleSetting.SMALL -> stringResource(R.string.font_small)
                                        FontScaleSetting.MEDIUM -> stringResource(R.string.font_medium)
                                        FontScaleSetting.LARGE -> stringResource(R.string.font_large)
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
                                onClick = { retirePrivacy(); scope.launch { settings.setSpeechRate(rate) } },
                                shape = SegmentedButtonDefaults.itemShape(index, speeds.size),
                                colors = segmentedColors,
                            ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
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
                            onClick = { retirePrivacy(); goalMenuOpen = true },
                            enabled = menuOrigin != null,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("${stringResource(R.string.settings_daily_goal)}: $dailyGoal") }
                        DropdownMenu(expanded = goalMenuOpen && menuOrigin != null, onDismissRequest = { goalMenuOpen = false }) {
                            SettingsRepository.dailyGoalOptions(dailyGoal).forEach { goal ->
                                DropdownMenuItem(
                                    text = { Text("$goal") },
                                    onClick = {
                                        retirePrivacy()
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
                        stringResource(R.string.nav_weekly_days),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    val weeklyOptions = listOf(2, 3, 5, 7)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        weeklyOptions.forEachIndexed { index, days ->
                            SegmentedButton(
                                selected = days == learnerPreferences?.weeklyDays,
                                enabled = learnerPreferences != null && weeklyWrite == null,
                                onClick = { chooseWeeklyDays(days) },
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
                    headlineContent = { Text(stringResource(R.string.nav_auto_lookup)) },
                    supportingContent = { Text(stringResource(R.string.nav_auto_lookup_off)) },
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
                    headlineContent = { Text(stringResource(R.string.ambient_channel_desc)) },
                    supportingContent = { Text(stringResource(R.string.nav_quiet_hours)) },
                    trailingContent = {
                        Switch(
                            checked = notificationsEnabled,
                            enabled = reminderChoice != null && observedExternalOwner != null,
                            onCheckedChange = reminderToggle@{ checked ->
                                val needsPermission = checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                if (needsPermission && reminderPermissionOutstanding) return@reminderToggle
                                val request = currentReminderRequest() ?: return@reminderToggle
                                if (needsPermission) {
                                    reminderPermissionRequest = request
                                    scope.launch {
                                        val launched = settings.admitAmbientReminderChoice(
                                            request.choice, request.owner, request.frame,
                                            current = { reminderCurrent(request) && !reminderPermissionOutstanding },
                                        ) {
                                            reminderPermissionOutstanding = true
                                            try {
                                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            } catch (_: Exception) {
                                                reminderPermissionOutstanding = false
                                                if (reminderPermissionRequest === request) reminderPermissionRequest = null
                                            }
                                        }
                                        if (!launched && reminderPermissionRequest === request)
                                            reminderPermissionRequest = null
                                    }
                                } else {
                                    commitReminder(request, enabled = checked)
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
                        if (useCompactChips) {
                            AdaptiveChipRow(modifier = Modifier.fillMaxWidth()) {
                                anchors.forEach { anchor ->
                                    val shortLabel = when (anchor) {
                                        RoutineAnchor.MORNING_TEA -> stringResource(R.string.nav_anchor_tea)
                                        RoutineAnchor.COMMUTE -> stringResource(R.string.nav_anchor_way)
                                        RoutineAnchor.LUNCH -> stringResource(R.string.nav_anchor_lunch)
                                        RoutineAnchor.EVENING -> stringResource(R.string.nav_anchor_night)
                                    }
                                    FilterChip(
                                        selected = anchor.code == routineAnchorCode,
                                        onClick = {
                                            currentReminderRequest()?.let { commitReminder(it, anchor = anchor) }
                                        },
                                        label = { Text(shortLabel) },
                                    )
                                }
                            }
                        } else {
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                anchors.forEachIndexed { index, anchor ->
                                    val shortLabel = when (anchor) {
                                        RoutineAnchor.MORNING_TEA -> stringResource(R.string.nav_anchor_tea)
                                        RoutineAnchor.COMMUTE -> stringResource(R.string.nav_anchor_way)
                                        RoutineAnchor.LUNCH -> stringResource(R.string.nav_anchor_lunch)
                                        RoutineAnchor.EVENING -> stringResource(R.string.nav_anchor_night)
                                    }
                                    SegmentedButton(
                                        selected = anchor.code == routineAnchorCode,
                                        onClick = {
                                            currentReminderRequest()?.let { commitReminder(it, anchor = anchor) }
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(index, anchors.size),
                                        colors = segmentedColors,
                                    ) { Text(shortLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                }
                            }
                        }
                    }
                    ListItem(
                        colors = transparentRow,
                        headlineContent = { Text(stringResource(R.string.nav_lock_private)) },
                        trailingContent = {
                            Switch(
                                checked = lockScreenPrivate,
                                onCheckedChange = { checked ->
                                    currentReminderRequest()?.let { commitReminder(it, privacy = checked) }
                                },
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
                    modifier = Modifier.clickable { retirePrivacy(); onOpenPlacement() },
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
                    modifier = Modifier.clickable { retirePrivacy(); onOpenStudy() },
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
                    modifier = Modifier.clickable { retirePrivacy(); onOpenGrammarGuide() },
                    leadingContent = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.grammar_guide_title)) },
                    supportingContent = { Text(stringResource(R.string.grammar_guide_sub)) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                )
            }

            PlansButton(settings, modifier = Modifier.fillMaxWidth())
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
                val backupEnabled = renderedExternalOwner?.kind == ProfileKind.ADULT &&
                    backupRequest == null && renderedBackupBinding != null && backupRegistry != null
                ListItem(
                    colors = transparentRow,
                    modifier = Modifier
                        .alpha(if (backupEnabled) 1f else 0.45f)
                        .clickable(enabled = backupEnabled) {
                            beginBackup(SettingsBackupPickerKind.EXPORT)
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
                    modifier = Modifier
                        .alpha(if (backupEnabled) 1f else 0.45f)
                        .clickable(enabled = backupEnabled) {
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
                        if (!cloudRestoreAllowed) beginBackup(SettingsBackupPickerKind.INSPECT)
                    },
                    leadingContent = { Icon(Icons.Filled.CloudDownload, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.backup_check)) },
                    supportingContent = { Text(stringResource(R.string.backup_held)) },
                )
                if (renderedExternalOwner?.kind == ProfileKind.ADULT) {
                    backupPickerRecovery?.let { uncertainDispatch ->
                        Text(
                            stringResource(if (uncertainDispatch) R.string.backup_picker_reopen else R.string.backup_picker_retry),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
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
                    modifier = Modifier.clickable { retirePrivacy(); showSupportDialog = true },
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
                    val linkEnabled = renderedExternalOwner != null && !externalGate.busy && parentGateAction == null
                    ListItem(
                        colors = transparentRow,
                        modifier = Modifier
                            .alpha(if (linkEnabled) 1f else 0.45f)
                            .clickable(enabled = linkEnabled) { beginExternal(target, renderedLanguage) },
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
                // Generic explicit privacy management remains accessible before any ads
                // have started (also for ad-free adults). The tap refreshes UMP only.
                if (externalActivity != null && renderedExternalOwner?.kind == ProfileKind.ADULT) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    ListItem(
                        colors = transparentRow,
                        modifier = Modifier.clickable(
                            enabled = (privacyActive || !externalGate.busy) && parentGateAction == null,
                        ) {
                            beginExternal(SettingsExternalTarget.AD_PRIVACY, renderedLanguage) {
                                !showSupportDialog && !showProfileSwitcher && !showAddProfileDialog &&
                                    editingProfile == null && profileEditorLaunch == null && parentGateAction == null &&
                                    backupRequest == null && reminderPermissionRequest == null && !reminderPermissionOutstanding &&
                                    externalActivity.hasWindowFocus()
                            }
                        },
                        leadingContent = { Icon(Icons.Filled.PrivacyTip, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(stringResource(if (privacyActive) R.string.settings_ad_privacy_cancel else R.string.settings_ad_privacy)) },
                    )
                }
            }
            }
            if (!activeProfile.isChild) {
                val display = onlineAccountDisplay(hasStoredOnlineAccount, onlineDeletionPending)
                androidx.compose.material3.ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stringResource(R.string.online_account_title),
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            stringResource(when (display) {
                                OnlineAccountDisplay.NO_ACCOUNT -> R.string.online_account_none
                                OnlineAccountDisplay.HELD -> R.string.online_account_held
                                OnlineAccountDisplay.PENDING -> R.string.online_account_pending_state
                            }),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (hasStoredOnlineAccount || onlineDeletionPending) {
                            OutlinedButton(
                                enabled = deletionCapture == null && deletionSending == null &&
                                    deletionConfirmation == null && renderedExternalOwner?.kind == ProfileKind.ADULT &&
                                    deletionMountedWitness != null,
                                onClick = ::openDeletionConfirmation,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(when {
                                    deletionCapture != null || deletionSending != null -> R.string.online_account_deletion_checking
                                    onlineDeletionPending -> R.string.online_account_deletion_retry
                                    else -> R.string.online_account_deletion_action
                                }))
                            }
                        }
                    }
                }
                val request = deletionConfirmation
                if (request != null && deletionCurrent(request)) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = {
                            request.retire()
                            if (deletionConfirmation === request) deletionConfirmation = null
                        },
                        title = { Text(stringResource(R.string.online_account_deletion_title)) },
                        text = { Text(stringResource(R.string.online_account_deletion_message)) },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = { confirmOnlineDeletion(request) }) {
                                Text(stringResource(R.string.online_account_deletion_confirm))
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(onClick = {
                                request.retire()
                                if (deletionConfirmation === request) deletionConfirmation = null
                            }) { Text(stringResource(R.string.cancel)) }
                        },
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
                requestProfileSwitch(renderedProfileOptions?.select?.get(targetId), closeSwitcher = true)
            },
            onAddProfileClick = {
                openProfileEditor(renderedProfileOptions?.add, closeSwitcher = true)
            },
            onEditProfileClick = { target ->
                openProfileEditor(renderedProfileOptions?.edit?.get(target), closeSwitcher = true)
            },
            onDismiss = { showProfileSwitcher = false },
        )
    }

    // Keep a stale add dialog dismissible when a plan changes. Its original
    // receipt still cannot write under the changed entitlement.
    if (showAddProfileDialog) {
        profileEditorLaunch?.takeIf { it.target == null }?.let { original ->
            ProfileEditorDialog(
                settings = settings,
                launchReceipt = original,
                existingCount = profiles.size,
                canDelete = false,
                onSaved = { showAddProfileDialog = false; profileEditorLaunch = null },
                onDismiss = { showAddProfileDialog = false; profileEditorLaunch = null },
            )
        }
    }

    editingProfile?.let { target ->
        profileEditorLaunch?.takeIf { it.target == target }?.let { original ->
            ProfileEditorDialog(
                settings = settings,
                launchReceipt = original,
                existingCount = profiles.size,
                canDelete = profiles.size > 1,
                onSaved = { editingProfile = null; profileEditorLaunch = null },
                onDelete = { receipt ->
                    scope.launch {
                        val deleted = settings.deleteProfileFromEditor(receipt)
                        if (deleted) {
                            editingProfile = null
                            profileEditorLaunch = null
                            userData.deleteProfileData(context, target.id)
                        }
                    }
                },
                onDismiss = { editingProfile = null; profileEditorLaunch = null },
            )
        }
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
        key(action) {
            com.shohlabs.langlearn.ui.components.ParentGateDialog(
                onSuccess = {
                    if (parentGateAction === action) {
                        parentGateAction = null
                        action()
                    }
                },
                onDismiss = { if (parentGateAction === action) parentGateAction = null },
            )
        }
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
