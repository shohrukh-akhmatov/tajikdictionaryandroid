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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Help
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
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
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
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.settings.ThemeSetting
import com.shohlabs.langlearn.data.user.FavoritesBackup
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryInfo
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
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
    val dailyGoal by settings.dailyGoal.collectAsStateWithLifecycle(initialValue = 10)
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
    var showProfileSwitcher by remember { mutableStateOf(false) }
    var showAddProfileDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<LearnerProfile?>(null) }
    var showSupportDialog by remember { mutableStateOf(false) }
    var parentGateAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val guardAdultAction: (() -> Unit) -> Unit = { action ->
        if (activeProfile.isChild) parentGateAction = action else action()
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

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val payload = userData.exportAllProfiles(settings)
            val favs = userData.favorites.first()
            val cards = userData.flashcards.first()
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
            }
            val msg = if (ok) {
                context.getString(R.string.backup_exported, favs.size + cards.size)
            } else {
                context.getString(R.string.backup_failed)
            }
            snackbarHostState.showSnackbar(msg)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching {
                    val json = context.contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readText()
                    } ?: error("Empty file")
                    userData.importProfilesBackup(json, settings)
                }
            }
            val count = imported.getOrNull()
            val msg = if (imported.exceptionOrNull() is UserDataRepository.ProfileLimitException) {
                context.getString(R.string.plan_restore_pro)
            } else if (count != null) {
                context.getString(R.string.backup_imported, count)
            } else {
                context.getString(R.string.backup_failed)
            }
            snackbarHostState.showSnackbar(msg)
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
                                onClick = {
                                    if (appLanguage != code) {
                                        scope.launch {
                                            settings.setAppLanguage(code)
                                            AppLanguage.apply(code)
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
                        Text(stringResource(R.string.profile_limit_badge, minOf(profiles.size, plan.profileLimit), plan.profileLimit))
                    },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                )
                if (plan == StudyPlan.PRO && profiles.size >= 2) {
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
                    Text(
                        stringResource(R.string.settings_daily_goal),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val goals = listOf(5, 10, 15, 20)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        goals.forEachIndexed { index, goal ->
                            SegmentedButton(
                                selected = goal == dailyGoal,
                                onClick = { scope.launch { settings.setDailyGoal(goal) } },
                                shape = SegmentedButtonDefaults.itemShape(index, goals.size),
                                colors = segmentedColors,
                            ) { Text("$goal") }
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
                    supportingContent = { Text(stringResource(R.string.plan_backup)) },
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                ListItem(
                    colors = transparentRow,
                    modifier = Modifier.clickable { exportLauncher.launch("zabonomuz-profiles.json") },
                    leadingContent = { Icon(Icons.Filled.CloudUpload, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.backup_export_profiles_title)) },
                    supportingContent = { Text(stringResource(R.string.backup_export_profiles_sub)) },
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                ListItem(
                    colors = transparentRow,
                    modifier = Modifier.clickable {
                        importLauncher.launch(arrayOf("application/json", "text/*"))
                    },
                    leadingContent = { Icon(Icons.Filled.CloudDownload, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.backup_import_profiles_title)) },
                    supportingContent = { Text(stringResource(R.string.backup_import_profiles_sub)) },
                )
            }

            SectionHeader(title = stringResource(R.string.settings_about))
            AppCard {
                ListItem(
                    colors = transparentRow,
                    leadingContent = { Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(R.string.app_name)) },
                    supportingContent = { Text(stringResource(R.string.settings_app_subtitle)) },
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
                val useRuLinks = appLanguage != AppLanguage.ENGLISH
                val webLinks = listOf(
                    Triple(
                        Icons.Filled.Language,
                        R.string.settings_website,
                        if (useRuLinks) "https://shohrukh-akhmatov.github.io/tajikdictionary/?lang=ru" else "https://shohrukh-akhmatov.github.io/tajikdictionary/",
                    ),
                    Triple(
                        Icons.AutoMirrored.Filled.Help,
                        R.string.settings_support,
                        if (useRuLinks) "https://shohrukh-akhmatov.github.io/support/?lang=ru" else "https://shohrukh-akhmatov.github.io/support/",
                    ),
                    Triple(
                        Icons.Filled.PrivacyTip,
                        R.string.settings_privacy_policy,
                        if (useRuLinks) "https://shohrukh-akhmatov.github.io/tajikdictionary/ru/privacy.html" else "https://shohrukh-akhmatov.github.io/tajikdictionary/en/privacy.html",
                    ),
                    Triple(
                        Icons.Filled.Description,
                        R.string.settings_terms_of_use,
                        if (useRuLinks) "https://shohrukh-akhmatov.github.io/tajikdictionary/ru/terms.html" else "https://shohrukh-akhmatov.github.io/tajikdictionary/en/terms.html",
                    ),
                )
                webLinks.forEach { (icon, titleRes, url) ->
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    ListItem(
                        colors = transparentRow,
                        modifier = Modifier.clickable {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                        },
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
                val activity = LocalActivity.current
                if (privacyRequired && activity != null) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    ListItem(
                        colors = transparentRow,
                        modifier = Modifier.clickable { AdsManager.presentPrivacyOptions(activity) },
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
            profileLimit = plan.profileLimit,
            profiles = if (plan == StudyPlan.PRO) profiles else listOf(activeProfile),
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

    if (showAddProfileDialog && plan == StudyPlan.PRO) {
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
