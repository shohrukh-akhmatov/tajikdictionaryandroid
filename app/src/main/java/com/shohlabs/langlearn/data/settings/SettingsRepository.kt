package com.shohlabs.langlearn.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.shohlabs.langlearn.core.json.MiniJson
import com.shohlabs.langlearn.data.user.FavoritesBackup
import com.shohlabs.langlearn.data.user.FreshCommittedQualifiedStoreBinding
import com.shohlabs.langlearn.data.user.FreshLocalQualifiedIntent
import com.shohlabs.langlearn.data.user.FreshQualifiedPristineFrame
import com.shohlabs.langlearn.data.user.FreshQualifiedPristineSource
import com.shohlabs.langlearn.data.user.FreshQualifiedPublication
import com.shohlabs.langlearn.data.user.FreshQualifiedPublicationCodec
import com.shohlabs.langlearn.data.user.FreshQualifiedPublicationOrigin
import com.shohlabs.langlearn.data.user.FreshQualifiedPublicationOutcome
import com.shohlabs.langlearn.data.user.FreshQualifiedPublicationRecord
import com.shohlabs.langlearn.data.user.FreshQualifiedPublicationVisit
import com.shohlabs.langlearn.data.user.FreshQualifiedStoreRegistration
import com.shohlabs.langlearn.data.user.SavedRowsOrigin
import com.shohlabs.langlearn.domain.model.CefrLevel
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.RoutineAnchor
import com.shohlabs.langlearn.domain.model.NotificationCadence
import com.shohlabs.langlearn.domain.model.ZeroWillpowerEngine
import com.shohlabs.langlearn.domain.model.PlacementResult
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.ProfileStatsSnapshot
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.domain.model.StudyAllowance
import com.shohlabs.langlearn.domain.model.SentenceCheck
import com.shohlabs.langlearn.domain.model.StudyPlan
import java.io.IOException
import java.io.StringReader
import java.security.SecureRandom
import java.util.UUID
import java.time.Instant
import java.time.ZoneId

/** Device-local neutral reminder preference; no learner records or content. */
internal data class AmbientReminderChoice(
    val generation: String?,
    val enabled: Boolean,
    val anchor: RoutineAnchor,
    val cadence: NotificationCadence,
    val lockScreenPrivate: Boolean,
)

/** Exact one-shot alarm receipt, not a delivery or engagement acknowledgement. */
internal data class AmbientReminderOccurrence(
    val generation: String,
    val occurrence: String,
    val atMs: Long,
    val zoneId: String,
)

internal data class AmbientReminderSchedule(
    val previous: AmbientReminderOccurrence?,
    val next: AmbientReminderOccurrence?,
    val deliver: Boolean,
    val retireDelivered: Boolean,
    val lockScreenPrivate: Boolean,
    val suggestionIndex: Int = 0,
)

// Gregorian civil date, shared with iOS: 2001-01-01 is word practice.
// No learner details, actual assignment, progress or online availability are inferred.
internal fun ambientReminderSuggestionIndex(epochDay: Long): Int =
    Math.floorMod(epochDay - java.time.LocalDate.of(2001, 1, 1).toEpochDay(), 3L).toInt()

/** A durable attempt reservation, not proof of OS delivery or user engagement. */
internal fun permitsAmbientReminderDate(
    lastAtMs: Long?, lastEpochDay: Long?, nowMs: Long, zone: ZoneId,
): Boolean = runCatching {
    if (lastAtMs == null && lastEpochDay == null) return@runCatching true
    if (lastAtMs == null || lastEpochDay == null || lastAtMs <= 0L || nowMs <= lastAtMs)
        return@runCatching false
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val originalDay = java.time.LocalDate.ofEpochDay(lastEpochDay)
    val reprojectedDay = Instant.ofEpochMilli(lastAtMs).atZone(zone).toLocalDate()
    today.isAfter(originalDay) && today.isAfter(reprojectedDay)
}.getOrDefault(false)

internal fun nextAmbientReminderAt(
    nowMs: Long,
    zone: ZoneId,
    anchor: RoutineAnchor,
    cadence: NotificationCadence,
    previousAtMs: Long? = null,
): Long {
    val now = Instant.ofEpochMilli(nowMs)
    val localDate = now.atZone(zone).toLocalDate()
    val hour = if (ZeroWillpowerEngine.isQuietHour(anchor.defaultHour))
        ZeroWillpowerEngine.QUIET_END_HOUR + 1 else anchor.defaultHour
    val interval = cadence.intervalDays.toLong()
    require(interval > 0L)
    fun at(date: java.time.LocalDate): Instant =
        date.atTime(hour, anchor.defaultMinute).atZone(zone).toInstant()

    if (previousAtMs == null) {
        // Fresh preference or zone: retain the existing first-slot policy.
        val today = at(localDate)
        val next = if (today.isAfter(now)) today else at(localDate.plusDays(interval))
        check(next.isAfter(now))
        return next.toEpochMilli()
    }

    // A current overdue occurrence (including an admitted delayed alarm) keeps
    // its exact local cadence, not the delivery day's date. Skip elapsed slots
    // with calendar arithmetic, preserving local wall time across DST.
    require(previousAtMs in 1L..nowMs)
    val previousDate = Instant.ofEpochMilli(previousAtMs).atZone(zone).toLocalDate()
    val days = java.time.temporal.ChronoUnit.DAYS.between(previousDate, localDate).coerceAtLeast(0L)
    val periods = (days / interval).coerceAtLeast(1L)
    var nextDate = previousDate.plusDays(Math.multiplyExact(periods, interval))
    var next = at(nextDate)
    if (!next.isAfter(now)) {
        nextDate = nextDate.plusDays(interval)
        next = at(nextDate)
    }
    check(next.isAfter(now))
    return next.toEpochMilli()
}

internal fun isAmbientReminderUuid(value: String): Boolean =
    runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)

enum class ThemeSetting { SYSTEM, LIGHT, DARK }

enum class FontScaleSetting(val scale: Float) {
    SMALL(0.9f),
    MEDIUM(1.0f),
    LARGE(1.2f),
}

private val Context.settingsStore by preferencesDataStore(name = "settings")

/** A committed Settings observation, not by itself permission to write Room or reveal stale UI. */
internal data class PracticeOwnership(
    val learner: SavedRowsOrigin,
    val mode: DictionaryMode,
    val studyModeEpoch: String,
    val kind: ProfileKind,
    val createdAtMs: Long,
    val registered: Boolean,
    internal val settingsIdentity: Any,
    val untouchedDefaultAdult: Boolean = false,
) {
    /** Admits either an explicitly registered adult or an untouched fresh-install default adult. */
    val admitsAdultFeature: Boolean
        get() = kind == ProfileKind.ADULT &&
            (registered || (untouchedDefaultAdult &&
                learner.profileId == LearnerProfile.DEFAULT_PROFILE_ID && createdAtMs == 0L))
}

/** All profile-summary settings from one committed preferences snapshot. */
internal data class ProfileStatsInputs(
    val owner: PracticeOwnership,
    val statsMode: DictionaryMode,
    val dailyGoal: Int,
    val placementLevel: CefrLevel?,
    val placementBaselineWords: Int,
)

/**
 * Exact local committed Plus-capable plan for this learner, not a remote billing proof.
 * Retain this receipt before asynchronous work; never mint its replacement on return.
 */
internal data class PaidWritingEntitlement(
    val owner: PracticeOwnership,
    val plan: StudyPlan,
    val epoch: String,
    internal val presentation: PracticePresentation,
)

internal const val MAX_QUALIFIED_STORE_CREATION_MS = 9_007_199_254_740_991L

/** Internal, exact raw registry observation; never durable historical registration evidence. */
internal data class QualifiedStoreRegistryObservation(
    val owner: PracticeOwnership,
    val registeredProfiles: List<QualifiedStoreRegistryProfile>,
    internal val rawRegistry: String,
    internal val presentation: PracticePresentation,
) {
    // Registry names and raw profile content must not appear in logs.
    override fun toString(): String = "QualifiedStoreRegistryObservation"
}

internal data class QualifiedStoreRegistryProfile(
    val id: String,
    val createdAtMs: Long,
    val kind: ProfileKind,
)

/** Frozen dictionary screen origin; study ownership stays independent of dictionary changes. */
internal data class DictionaryStudyOrigin(
    val owner: PracticeOwnership,
    val dictionaryMode: DictionaryMode,
    val dictionaryModeEpoch: String,
)

/** One mounted Reader sentence and one fresh token attempt; no ambient remint. */
internal class ReaderSentenceVisit(
    val origin: DictionaryStudyOrigin,
    val frame: PracticePresentation,
    val sentence: String,
    val mode: DictionaryMode,
) {
    internal class Attempt internal constructor(val token: String, internal val visit: ReaderSentenceVisit) {
        internal var admitted = false
    }
    private var retired = false
    private val mutableUnconfirmed = MutableStateFlow(false)
    val unconfirmedSignal: StateFlow<Boolean> = mutableUnconfirmed.asStateFlow()
    private var current: Attempt? = null

    @Synchronized
    fun begin(token: String): Attempt? {
        if (retired || mutableUnconfirmed.value || token.isBlank()) return null
        return Attempt(token, this).also { current = it }
    }

    /** The edit admission and synchronous revoke are ordered on this visit. */
    @Synchronized
    fun admit(attempt: Attempt, action: () -> Unit): Boolean {
        if (retired || mutableUnconfirmed.value || current !== attempt || attempt.admitted) return false
        attempt.admitted = true
        action()
        return true
    }

    @Synchronized
    fun publish(attempt: Attempt?, action: () -> Unit): Boolean {
        if (retired || mutableUnconfirmed.value || (attempt != null && current !== attempt)) return false
        action()
        return true
    }

    /**
     * Only an already-admitted edit can have an uncertain debit. Retire ALL
     * attempts of this visit, including a newer token selected while the old
     * DataStore acknowledgement was pending.
     */
    @Synchronized
    fun markUnconfirmed(attempt: Attempt) {
        if (attempt.visit === this && attempt.admitted) {
            current = null
            mutableUnconfirmed.value = true
        }
    }

    @Synchronized
    fun isUnconfirmed(): Boolean = mutableUnconfirmed.value

    /** One current mounted visit can show the neutral failure, not any result. */
    @Synchronized
    fun publishUnconfirmed(action: () -> Unit): Boolean {
        if (retired || !mutableUnconfirmed.value) return false
        action()
        return true
    }

    @Synchronized
    fun revoke() { retired = true; current = null }
}

internal enum class ReaderTranslationAllowance { ADMITTED, LIMIT, STALE, UNCONFIRMED }

/** Exact settings-only authority for an advisory checker (no Room data is needed). */
internal data class SentenceCheckAccess(
    val owner: PracticeOwnership,
    val plan: StudyPlan,
    val planEpoch: String,
    val frame: PracticePresentation,
)

/** Current draft generation and at most one final allowance admission per attempt. */
internal class SentenceCheckVisit(val access: SentenceCheckAccess) {
    internal class Attempt internal constructor(val draft: String, internal val visit: SentenceCheckVisit) {
        internal var admitted = false
        internal var debitStarted = false
        internal var confirmed = false
        internal var published = false
    }

    private var retired = false
    private var current: Attempt? = null
    private val mutableUnconfirmed = MutableStateFlow(false)
    val unconfirmed = mutableUnconfirmed.asStateFlow()

    @Synchronized fun begin(draft: String): Attempt? {
        if (retired || mutableUnconfirmed.value || draft.isBlank()) return null
        if (current?.let { !it.published } == true) return null
        return Attempt(draft, this).also { current = it }
    }

    @Synchronized fun isCurrent(attempt: Attempt): Boolean =
        !retired && !mutableUnconfirmed.value && current === attempt && !attempt.published

    /** Edit admission is serialized with explicit draft/lifecycle revocations. */
    @Synchronized fun admit(attempt: Attempt, action: () -> Unit): Boolean {
        if (!isCurrent(attempt) || attempt.admitted) return false
        attempt.admitted = true
        action()
        return true
    }

    @Synchronized fun confirmAdmitted(attempt: Attempt): Boolean {
        if (!isCurrent(attempt) || !attempt.admitted) return false
        attempt.confirmed = true
        return true
    }

    @Synchronized fun publish(attempt: Attempt, requireConfirmed: Boolean, action: () -> Unit): Boolean {
        if (!isCurrent(attempt) || (requireConfirmed && !attempt.confirmed)) return false
        attempt.published = true
        action()
        return true
    }

    @Synchronized fun invalidateDraft() { current = null }

    @Synchronized fun markUnconfirmed(attempt: Attempt): Boolean {
        if (attempt.visit !== this || !attempt.debitStarted) return false
        current = null
        mutableUnconfirmed.value = true
        return true
    }

    @Synchronized fun revoke() { retired = true; current = null }
}

internal enum class SentenceCheckAllowance { ADMITTED, LIMIT, STALE, UNCONFIRMED }

/** Owner-qualified fields used when assembling an actual WordGame round. No draft/report bytes. */
internal data class WordGameLaunchSettings(
    val owner: PracticeOwnership,
    val profile: LearnerProfile,
    val dailyGoal: Int,
    val weeklyGoalDays: Int,
    val placementLevel: CefrLevel?,
    val placementStartOffset: Int,
    val aiMemoryEnabled: Boolean,
    val analyticsOptIn: Boolean,
    val focusHeadwords: Set<String>,
)

/** A single committed learner-owned settings projection; not authority for a later tap. */
internal data class LearnerPreferencesSnapshot(
    val owner: PracticeOwnership,
    val frame: PracticePresentation,
    val weeklyDays: Int,
    val ifThenPlan: String,
    val immersionLevel: String,
) {
    fun matches(profile: LearnerProfile, currentFrame: PracticePresentation): Boolean =
        owner.learner.profileId == profile.id && owner.createdAtMs == profile.createdAtMs &&
            owner.kind == profile.kind && frame === currentFrame && frame.allows(owner)
}

internal sealed interface LearnerPreferenceChange {
    data class WeeklyDays(val days: Int) : LearnerPreferenceChange
    data class IfThenPlan(val plan: String) : LearnerPreferenceChange
    data class Immersion(val level: String) : LearnerPreferenceChange
}

internal data class EnglishPracticeSnapshot(
    val identity: PracticeOwnership,
    val draft: String?,
    val report: String?,
    internal val storageScope: String,
    val hasLegacyData: Boolean,
)

internal enum class EnglishPracticeSave { SAVED, DENIED, UNCONFIRMED }

/** An initial draft replace must compare the exact raw durable preimage.
 * Exact(null) is distinct from an ordinary in-round draft update. */
internal sealed interface EnglishPracticeDraftExpectation {
    data object Unconditional : EnglishPracticeDraftExpectation
    data class Exact(val raw: String?) : EnglishPracticeDraftExpectation
    data class Continuation(val reportPlan: EnglishPracticeReportPlan, val priorAttempt: EnglishPracticeVisit.Attempt) : EnglishPracticeDraftExpectation

    fun matches(actual: String?): Boolean = when (this) {
        Unconditional -> true
        is Exact -> raw == actual
        is Continuation -> actual == null
    }
}

internal enum class EnglishPracticeReportState { CONFIRMED, RETRYABLE, UNCONFIRMED, BLOCKED }

/** In-process evidence only. Owned values do not contain a per-attempt durable receipt. */
internal class EnglishPracticeReportPlan internal constructor(
    internal val settings: SettingsRepository,
    internal val visit: EnglishPracticeVisit,
    internal val attempt: EnglishPracticeVisit.Attempt,
    internal val revision: Any,
    internal val before: EnglishPracticeSnapshot,
    internal val value: String,
) {
    internal var acknowledged = false
    internal var confirmedForContinuation = false
}

internal data class EnglishPracticeReportOutcome(
    val state: EnglishPracticeReportState,
    val plan: EnglishPracticeReportPlan? = null,
)

/** Only a current mounted attempt may admit an edit. A newer action retires queued older drafts. */
internal class EnglishPracticeVisit {
    class Attempt internal constructor(internal val predecessorIdentity: Any? = null) {
        internal val identity = Any()
    }
    class Mutation internal constructor(val attempt: Attempt)

    val initialAttempt = Attempt()
    private var activeAttempt: Attempt? = initialAttempt
    private var latestMutation: Mutation? = null
    private var usedMutation: Mutation? = null

    @Synchronized fun advance(expected: Attempt): Attempt? {
        if (activeAttempt !== expected) return null
        latestMutation = null
        usedMutation = null
        return Attempt(expected.identity).also { activeAttempt = it }
    }

    @Synchronized fun owns(attempt: Attempt): Boolean = activeAttempt === attempt

    @Synchronized fun issue(attempt: Attempt): Mutation? {
        if (!owns(attempt)) return null
        usedMutation = null
        return Mutation(attempt).also { latestMutation = it }
    }

    @Synchronized fun admits(mutation: Mutation): Boolean =
        activeAttempt === mutation.attempt && latestMutation === mutation

    // Do not hold this monitor across a suspend/disk acknowledgment.
    @Synchronized fun editIfCurrent(
        mutation: Mutation,
        stillMounted: () -> Boolean,
        mutate: () -> Unit,
    ): Boolean {
        if (!admits(mutation) || usedMutation === mutation || !stillMounted()) return false
        usedMutation = mutation
        mutate()
        return true
    }

    @Synchronized fun close() {
        activeAttempt = null
        latestMutation = null
        usedMutation = null
    }
}

/** A process-local presentation frame. A transition retires the previous one before its edit. */
internal class PracticePresentation(
    private val savedEpoch: String? = null,
    private val profileId: String? = null,
    private val modeEpoch: String? = null,
    private val blocked: Boolean = false,
) {
    fun allows(owner: PracticeOwnership): Boolean = !blocked &&
        (savedEpoch == null || savedEpoch == owner.learner.epoch) &&
        (profileId == null || profileId == owner.learner.profileId) &&
        (modeEpoch == null || modeEpoch == owner.studyModeEpoch)
}

internal sealed interface EnglishPracticeRead {
    data class Ready(val snapshot: EnglishPracticeSnapshot) : EnglishPracticeRead
    data object Failed : EnglishPracticeRead
}

/**
 * Read-only pre-open candidate disposition, not a startup routing decision.
 * Even Absent grants no permission to open legacy storage or allocate fresh
 * storage. Exact retained evidence is process-local and not a Published receipt.
 */
internal sealed interface FreshQualifiedStartupCandidateDisposition {
    data object Absent : FreshQualifiedStartupCandidateDisposition
    data object Hold : FreshQualifiedStartupCandidateDisposition
    data class RetainedExact(val record: FreshQualifiedPublicationRecord) : FreshQualifiedStartupCandidateDisposition
}

internal data class SprinterPlanValue(val examTag: String, val targetEpochDay: Long)

/** One coherent committed pair, with the exact original settings preimage. */
internal data class SprinterPlanSnapshot(
    val owner: PracticeOwnership,
    val frame: PracticePresentation,
    val value: SprinterPlanValue?,
    internal val scopedTag: String?,
    internal val scopedDay: Long?,
    internal val legacyTag: String?,
    internal val legacyDay: Long?,
)

internal fun sprinterExamForMode(mode: DictionaryMode): String? = when (mode.partner) {
    Language.ENGLISH -> "ielts"
    Language.RUSSIAN -> "torfl_patent"
    else -> null
}

/** App preferences and multi-learner profile registry backed by Jetpack DataStore. */
class SettingsRepository internal constructor(
    private val store: DataStore<Preferences>,
    // The injected DataStore constructor supports legacy fixture/migration tests.
    // The actual application constructor always binds the installed platform policy.
    private val profileLimitForPlan: (StudyPlan) -> Int = { it.profileLimit },
) {
    constructor(context: Context) : this(context.settingsStore, StudyAccessPolicy::effectiveProfileLimit)

    internal fun effectiveProfileLimit(plan: StudyPlan): Int = profileLimitForPlan(plan)

    private val modeKey = stringPreferencesKey("dictionary_mode")
    private val dictionaryModeLaunchEpochKey = stringPreferencesKey("dictionary_mode_launch_epoch_v1")
    private val studyModeKey = stringPreferencesKey("study_mode")
    private val themeKey = stringPreferencesKey("theme")
    private val appLanguageKey = stringPreferencesKey("app_language")
    // Exact auto-selected value, not an authority to replace a former manual locale.
    private val startupDefaultAppLanguageKey = stringPreferencesKey("startup_default_app_language_v1")
    private val speechRateKey = floatPreferencesKey("speech_rate")
    private val fontScaleKey = stringPreferencesKey("font_scale")
    private val dailyGoalKey = intPreferencesKey("daily_goal")
    private val placementLevelKey = stringPreferencesKey("placement_level")
    private val placementCeilingFreqKey = intPreferencesKey("placement_ceiling_freq")
    private val placementBaselineWordsKey = intPreferencesKey("placement_baseline_words")
    private val hasCompletedPlacementKey = booleanPreferencesKey("has_completed_placement")
    private val hasCompletedOnboardingKey = booleanPreferencesKey("has_completed_onboarding")

    // Multi-user profile registry keys
    private val profilesJsonKey = stringPreferencesKey("profiles_json")
    private val profileEditorRevisionKey = stringPreferencesKey("profile_editor_revision_v1")
    private val activeProfileIdKey = stringPreferencesKey("active_profile_id")
    private val profileStatsJsonKey = stringPreferencesKey("profile_stats_json")
    private val askWhoIsLearningKey = booleanPreferencesKey("ask_who_is_learning")
    private val lastProfileSwitchMsKey = longPreferencesKey("last_profile_switch_ms")
    private val savedRowsEpochKey = stringPreferencesKey("saved_rows_epoch_v1")
    // Existing v1 practice bytes lack an incarnation receipt. Never overwrite or elevate them.
    private val ownedPracticeRestorePendingKey = booleanPreferencesKey("english_practice_owned_v2_restore_pending")
    // Only a candidate receipt. No existing active-profile resolver, backup
    // writer, mount or onboarding route consumes this new key.
    private val freshQualifiedPublicationCandidateKey = stringPreferencesKey("fresh_qualified_publication_candidate_v1")

    // ZABONOMUZ v2 keys (Zero-Willpower, Accountless Sync, Ambient Learning, Ads & Plus)
    private val installIdKey = stringPreferencesKey("install_id_v2")
    private val installTimestampMsKey = longPreferencesKey("install_timestamp_ms_v2")
    private val weeklyGoalDaysKey = intPreferencesKey("weekly_goal_days_v2")
    private val routineAnchorKey = stringPreferencesKey("routine_anchor_v2")
    private val notificationsEnabledKey = booleanPreferencesKey("notifications_enabled_v2")
    private val freshIntroNotificationEligibleKey = booleanPreferencesKey("fresh_intro_notification_eligible_v1")
    private val notificationCadenceKey = stringPreferencesKey("notification_cadence_v2")
    private val ignoredNotificationCountKey = intPreferencesKey("ignored_notif_count_v2")
    private val lockScreenPrivateKey = booleanPreferencesKey("lock_screen_private_v2")
    private val ambientReminderGenerationKey = stringPreferencesKey("ambient_reminder_generation_v1")
    private val ambientReminderAlarmGenerationKey = stringPreferencesKey("ambient_reminder_alarm_generation_v1")
    private val ambientReminderAlarmIdKey = stringPreferencesKey("ambient_reminder_alarm_id_v1")
    private val ambientReminderAlarmAtKey = longPreferencesKey("ambient_reminder_alarm_at_v1")
    private val ambientReminderAlarmZoneKey = stringPreferencesKey("ambient_reminder_alarm_zone_v1")
    private val ambientReminderAttemptAtKey = longPreferencesKey("ambient_reminder_attempt_at_v1")
    private val ambientReminderAttemptDayKey = longPreferencesKey("ambient_reminder_attempt_day_v1")
    private val autoLearnAllLookupsKey = booleanPreferencesKey("auto_learn_all_lookups_v2")
    private val aiMemoryEnabledKey = booleanPreferencesKey("ai_memory_enabled_v2")
    private val learnerGoalTagKey = stringPreferencesKey("learner_goal_tag_v2")
    private val planKey = stringPreferencesKey("study_plan_v3")
    private val plusActiveKey = booleanPreferencesKey("plus_active_v2")
    private val paidWritingPlanEpochKey = stringPreferencesKey("paid_writing_plan_epoch_v1")
    // A known subscription update that did not acknowledge its edit cannot authorize
    // a new paid action in this process. A later successful subscription update can recover.
    private val paidWritingPlanUnconfirmed = MutableStateFlow(false)
    private val adsRemovedKey = booleanPreferencesKey("ads_removed_v2")
    private val adFreeUntilEpochMsKey = longPreferencesKey("ad_free_until_epoch_ms_v2")
    private val studyUsageDayKey = longPreferencesKey("study_daily_usage_day_v1")
    private val studyUsageSentencesKey = intPreferencesKey("study_daily_usage_sentences_v1")
    private val studyUsageTranslationsKey = intPreferencesKey("study_daily_usage_translations_v1")
    private val referralCodeKey = stringPreferencesKey("referral_code_v2")
    private val referredByCodeKey = stringPreferencesKey("referred_by_code_v2")
    private val referralPromptCountKey = intPreferencesKey("referral_prompt_count_v2")
    private val syncCodeKey = stringPreferencesKey("sync_code_v2")
    private val linkedBuddyCodeKey = stringPreferencesKey("linked_buddy_code_v2")
    private val sprinterExamTagKey = stringPreferencesKey("sprinter_exam_tag_v2")
    private val sprinterTargetEpochDayKey = longPreferencesKey("sprinter_target_epoch_day_v2")
    private val analyticsOptInKey = booleanPreferencesKey("analytics_opt_in_v2")
    private val trialStartEpochMsKey = longPreferencesKey("trial_start_epoch_ms_v2")
    private val ifThenPlanKey = stringPreferencesKey("if_then_plan_v2")
    private val recurringMistakesJsonKey = stringPreferencesKey("recurring_mistakes_v2")
    private val duelSessionSecretKey = stringPreferencesKey("duel_session_secret_v1")
    private val remoteConfigCacheJsonKey = stringPreferencesKey("remote_config_cache_json_v1")
    private val remoteConfigFetchedAtMsKey = longPreferencesKey("remote_config_fetched_at_ms_v1")
    private val lastSyncedBuddySigKey = stringPreferencesKey("last_synced_buddy_sig_v1")
    private val duelLeagueOptOutKey = booleanPreferencesKey("duel_league_opt_out_v1")

    private fun deletedFavoriteIdsKeyFor(profileId: String) =
        stringPreferencesKey("deleted_fav_ids_$profileId")

    private fun championshipEnrolledWeekKeyFor(profileId: String) =
        stringPreferencesKey("championship_enrolled_week_$profileId")

    /** Keys only an existing install can have written; used to skip onboarding for upgraders. */
    private val legacyUsageMarkers: List<Preferences.Key<*>> = listOf(
        modeKey, themeKey, speechRateKey, fontScaleKey, dailyGoalKey, hasCompletedPlacementKey,
    )

    private fun studyModeKeyFor(profileId: String) = stringPreferencesKey("study_mode_$profileId")
    private fun practiceStudyModeEpochKeyFor(profileId: String) =
        stringPreferencesKey(practiceStudyModeEpochKeyName(profileId))
    private fun ownedPracticeRegistrationKey(profileId: String) =
        stringPreferencesKey("english_practice_owned_v2_registration_${ownedPracticePart(profileId)}")
    private fun ownedPracticeIdentityUncertainKey(profileId: String) =
        booleanPreferencesKey("english_practice_owned_v2_identity_uncertain_${ownedPracticePart(profileId)}")
    private fun dailyGoalKeyFor(profileId: String) = intPreferencesKey("daily_goal_$profileId")
    private fun placementLevelKeyFor(profileId: String) = stringPreferencesKey("placement_level_$profileId")
    private fun placementCeilingFreqKeyFor(profileId: String) = intPreferencesKey("placement_ceiling_freq_$profileId")
    private fun placementBaselineWordsKeyFor(profileId: String) = intPreferencesKey("placement_baseline_words_$profileId")
    private fun hasCompletedPlacementKeyFor(profileId: String) = booleanPreferencesKey("has_completed_placement_$profileId")

    private fun placementLevelKeyFor(profileId: String, mode: DictionaryMode) =
        stringPreferencesKey("placement_level_${profileId}_${mode.name}")
    private fun placementCeilingFreqKeyFor(profileId: String, mode: DictionaryMode) =
        intPreferencesKey("placement_ceiling_freq_${profileId}_${mode.name}")
    private fun placementBaselineWordsKeyFor(profileId: String, mode: DictionaryMode) =
        intPreferencesKey("placement_baseline_words_${profileId}_${mode.name}")
    private fun hasCompletedPlacementKeyFor(profileId: String, mode: DictionaryMode) =
        booleanPreferencesKey("has_completed_placement_${profileId}_${mode.name}")

    private fun diagGrammarLevelKeyFor(profileId: String, mode: DictionaryMode) = stringPreferencesKey("diag_grammar_${profileId}_${mode.name}")
    private fun diagVocabLevelKeyFor(profileId: String, mode: DictionaryMode) = stringPreferencesKey("diag_vocab_${profileId}_${mode.name}")
    private fun diagListeningLevelKeyFor(profileId: String, mode: DictionaryMode) = stringPreferencesKey("diag_listen_${profileId}_${mode.name}")
    private fun diagIeltsHighKeyFor(profileId: String, mode: DictionaryMode) = booleanPreferencesKey("diag_ielts_${profileId}_${mode.name}")
    private fun diagTestedOutKeyFor(profileId: String, mode: DictionaryMode) = stringPreferencesKey("diag_tested_out_${profileId}_${mode.name}")
    private fun diagWeakGrammarKeyFor(profileId: String, mode: DictionaryMode) = stringPreferencesKey("diag_weak_${profileId}_${mode.name}")
    private fun diagVocabFloorKeyFor(profileId: String, mode: DictionaryMode) = intPreferencesKey("diag_floor_${profileId}_${mode.name}")

    // Per-profile learner preference keys (H-16 isolation).
    private fun weeklyGoalDaysKeyFor(profileId: String) = intPreferencesKey("weekly_goal_days_v2_$profileId")
    private fun learnerGoalTagKeyFor(profileId: String) = stringPreferencesKey("learner_goal_tag_v2_$profileId")
    private fun ifThenPlanKeyFor(profileId: String) = stringPreferencesKey("if_then_plan_v2_$profileId")
    private fun immersionLevelKeyFor(profileId: String) = stringPreferencesKey("immersion_level_v2_$profileId")
    private fun sprinterExamTagKeyFor(profileId: String) = stringPreferencesKey("sprinter_exam_tag_v2_$profileId")
    private fun sprinterTargetEpochDayKeyFor(profileId: String) = longPreferencesKey("sprinter_target_epoch_day_v2_$profileId")
    private fun recurringMistakesJsonKeyFor(profileId: String) = stringPreferencesKey("recurring_mistakes_v2_$profileId")

    private fun resolveStudyMode(prefs: Preferences, profile: LearnerProfile): DictionaryMode {
        val scoped = prefs[studyModeKeyFor(profile.id)]
        val raw = if (scoped == null && profile.id == LearnerProfile.DEFAULT_PROFILE_ID) {
            prefs[studyModeKey]
        } else {
            scoped
        }
        return resolveStudyMode(raw, prefs[modeKey])
    }

    private fun hasAnyModeScopedPlacement(prefs: Preferences, profileId: String): Boolean =
        DictionaryMode.entries.any { prefs[hasCompletedPlacementKeyFor(profileId, it)] == true }

    // Weekly Challenges v1 per-profile keys (spec §7).
    private fun senderTagKeyFor(profileId: String) = intPreferencesKey("sender_tag_$profileId")
    private fun showNameOnShareCardsKeyFor(profileId: String) = booleanPreferencesKey("show_name_on_share_cards_$profileId")
    private fun streakShieldsKeyFor(profileId: String) = intPreferencesKey("streak_shields_$profileId")
    private fun recentGrammarFsrsItemsKeyFor(profileId: String) =
        stringPreferencesKey("recent_grammar_fsrs_items_$profileId")

    private val senderTagMutex = Mutex()

    private fun resolveActiveProfile(prefs: Preferences): LearnerProfile {
        val list = FavoritesBackup.decodeProfileList(prefs[profilesJsonKey])
        val activeId = prefs[activeProfileIdKey]
        return list.firstOrNull { it.id == activeId } ?: list.first()
    }

    val profiles: Flow<List<LearnerProfile>> = store.data.map { prefs ->
        FavoritesBackup.decodeProfileList(prefs[profilesJsonKey])
    }

    val activeProfile: Flow<LearnerProfile> = store.data.map { prefs ->
        resolveActiveProfile(prefs)
    }

    val activeProfileId: Flow<String> = activeProfile.map { it.id }

    // Unlike the legacy UI resolver, an ownership receipt cannot infer a learner
    // from a corrupt registry, duplicate ID, unknown role or dangling active ID.
    private fun resolvePracticeProfile(prefs: Preferences): LearnerProfile? {
        val raw = prefs[profilesJsonKey]
        val activeId = prefs[activeProfileIdKey]
        if (raw == null) {
            val guest = LearnerProfile.defaultProfile()
            return guest.takeIf { activeId == null || activeId == guest.id }
        }
        val rows = runCatching {
            val scanner = MiniJson.Scanner(StringReader(raw), strict = true)
            val parsed = scanner.parseValue() as? List<*> ?: return null
            scanner.skipWhitespace()
            if (scanner.peek() != -1) return null
            parsed
        }.getOrNull() ?: return null
        if (rows.isEmpty() || rows.size > LearnerProfile.MAX_PROFILES) return null
        val decoded = FavoritesBackup.decodeProfileList(raw)
        if (rows.size != decoded.size) return null
        val ids = mutableSetOf<String>()
        for ((index, value) in rows.withIndex()) {
            val row = value as? Map<*, *> ?: return null
            val id = row["id"] as? String ?: return null
            val role = row["kind"] as? String ?: return null
            val kind = ProfileKind.entries.firstOrNull {
                it.code.equals(role, ignoreCase = true) || it.name.equals(role, ignoreCase = true)
            } ?: return null
            val createdAt = row["createdAt"] as? Long ?: return null
            val profile = decoded[index]
            if (createdAt < 0 || !ids.add(id) || profile.id != id ||
                profile.kind != kind || profile.createdAtMs != createdAt) return null
        }
        return if (activeId == null) {
            decoded.firstOrNull()?.takeIf { it.id == LearnerProfile.DEFAULT_PROFILE_ID }
        } else {
            decoded.singleOrNull { it.id == activeId }
        }
    }

    private fun resolvePracticeMode(prefs: Preferences, profile: LearnerProfile): DictionaryMode? {
        val scoped = prefs[studyModeKeyFor(profile.id)]
        val raw = if (scoped == null && profile.id == LearnerProfile.DEFAULT_PROFILE_ID) {
            prefs[studyModeKey]
        } else scoped
        return if (raw == null) DictionaryMode.TJ_EN else parseMode(raw)
    }

    private val practiceSettingsIdentity = Any()
    private val mutablePracticePresentation = MutableStateFlow(PracticePresentation())
    internal val practicePresentation: StateFlow<PracticePresentation> = mutablePracticePresentation

    private fun resolvePracticeOwnership(prefs: Preferences): PracticeOwnership? {
        val profile = resolvePracticeProfile(prefs) ?: return null
        val mode = resolvePracticeMode(prefs, profile) ?: return null
        val untouchedDefaultAdult = prefs[profilesJsonKey] == null &&
            prefs[activeProfileIdKey] == null &&
            profile.id == LearnerProfile.DEFAULT_PROFILE_ID &&
            profile.kind == ProfileKind.ADULT &&
            profile.createdAtMs == 0L
        return PracticeOwnership(
            learner = SavedRowsOrigin(profile.id, prefs[savedRowsEpochKey].orEmpty()),
            mode = mode,
            studyModeEpoch = prefs[practiceStudyModeEpochKeyFor(profile.id)].orEmpty(),
            kind = profile.kind,
            createdAtMs = profile.createdAtMs,
            registered = prefs[profilesJsonKey] != null,
            settingsIdentity = practiceSettingsIdentity,
            untouchedDefaultAdult = untouchedDefaultAdult,
        )
    }

    /**
     * General local Learn navigation does not expose an owned English practice record.
     * Its receipt still needs a settled restore and an exact committed learner/mode.
     */
    private fun admittedGeneralLearningOwner(prefs: Preferences): PracticeOwnership? {
        if (prefs[ownedPracticeRestorePendingKey] == true) return null
        return resolvePracticeOwnership(prefs)
    }

    private fun admittedDictionaryStudyOrigin(prefs: Preferences): DictionaryStudyOrigin? {
        val owner = admittedGeneralLearningOwner(prefs) ?: return null
        val raw = prefs[modeKey]
        val dictionaryMode = if (raw == null) DictionaryMode.TJ_RU else parseMode(raw) ?: return null
        return DictionaryStudyOrigin(owner, dictionaryMode, prefs[dictionaryModeLaunchEpochKey].orEmpty())
    }

    private fun admittedPracticeOwner(prefs: Preferences): PracticeOwnership? {
        val owner = admittedGeneralLearningOwner(prefs) ?: return null
        return owner.takeUnless {
            prefs[ownedPracticeIdentityUncertainKey(it.learner.profileId)] == true
        }
    }

    /** Observation of one committed Preferences snapshot; callers must re-admit before use. */
    internal val practiceOwnership: Flow<PracticeOwnership?> = store.data
        .map { prefs -> runCatching { resolvePracticeOwnership(prefs) }.getOrNull() }
        .catch { error -> if (error is IOException) emit(null) else throw error }
        .distinctUntilChanged()

    /** General local learning display only; the tap must still re-admit the exact owner. */
    internal val generalLearningOwnership: Flow<PracticeOwnership?> = store.data
        .combine(practicePresentation) { prefs, frame ->
            runCatching {
                admittedGeneralLearningOwner(prefs)?.takeIf {
                    frame === practicePresentation.value && frame.allows(it)
                }
            }.getOrNull()
        }
        .catch { error -> if (error is IOException) emit(null) else throw error }
        .distinctUntilChanged()

    /** Dictionary-to-study launch origin only; a rendered tap must use this exact receipt. */
    internal val dictionaryStudyOrigin: Flow<DictionaryStudyOrigin?> = store.data
        .combine(practicePresentation) { prefs, frame ->
            runCatching {
                admittedDictionaryStudyOrigin(prefs)?.takeIf {
                    frame === practicePresentation.value && frame.allows(it.owner)
                }
            }.getOrNull()
        }
        .catch { error -> if (error is IOException) emit(null) else throw error }
        .distinctUntilChanged()

    /** Identity for a read of user-owned rows, independent of wall time and dictionary IDs. */
    internal val savedRowsOrigin: Flow<SavedRowsOrigin> = store.data.map { prefs ->
        SavedRowsOrigin(resolveActiveProfile(prefs).id, prefs[savedRowsEpochKey].orEmpty())
    }.distinctUntilChanged()

    private fun renewSavedRowsEpoch(prefs: MutablePreferences) {
        val epoch = UUID.randomUUID().toString()
        if (!practiceRestoreUnconfirmed) {
            mutablePracticePresentation.value = PracticePresentation(savedEpoch = epoch)
        }
        prefs[savedRowsEpochKey] = epoch
    }

    // The lock order for scoped Room operations is repository writeMutex -> this fence.
    // Plain profile transitions take only this fence; none acquires the repository lock.
    private val savedRowsTransitionFence = Mutex()
    private var englishPracticeRevision = Any()
    // A failed restore boundary may have committed. Do not silently reopen practice
    // under an uncertain generation; a later successfully fenced restore can recover.
    private var practiceRestoreUnconfirmed = false
    private var unavailableRestoreEpoch: String? = null
    private var freshQualifiedPublicationOriginIssued = false
    private var freshQualifiedPublicationOrigin: FreshQualifiedPublicationOrigin? = null
    private class RetainedFreshCandidate(
        val outcome: FreshQualifiedPublicationOutcome.CandidateStored,
        val origin: FreshQualifiedPublicationOrigin,
        val encoded: String,
    )
    private var retainedFreshCandidate: RetainedFreshCandidate? = null

    internal suspend fun withCurrentSavedRows(origin: SavedRowsOrigin, action: suspend () -> Unit) {
        savedRowsTransitionFence.withLock {
            val current = try {
                savedRowsOrigin.first()
            } catch (_: IOException) {
                return@withLock
            }
            if (current == origin && origin.epoch != unavailableRestoreEpoch) action()
        }
    }

    /**
     * Read/acknowledge only, under the existing transition fence. The callback must
     * be synchronous and must not acquire a Room writer, re-enter this fence or
     * schedule a later write based on this admission.
     */
    internal suspend fun withCurrentPracticeOwnership(
        expected: PracticeOwnership,
        action: (PracticeOwnership) -> Unit,
    ): Boolean = withCurrentLearningOwnership(expected, ::admittedPracticeOwner, action)

    /**
     * General local Learn navigation only. An unresolved owned-English-record identity
     * does not disable unrelated local learning, but a pending/unconfirmed restore or
     * an old learner/mode receipt does. Do not use this admission for owned records,
     * asynchronous writes, or a callback that re-enters the transition fence.
     */
    internal suspend fun withCurrentGeneralLearningOwnership(
        expected: PracticeOwnership,
        action: (PracticeOwnership) -> Unit,
    ): Boolean = withCurrentLearningOwnership(expected, ::admittedGeneralLearningOwner, action)

    private suspend fun withCurrentLearningOwnership(
        expected: PracticeOwnership,
        admit: (Preferences) -> PracticeOwnership?,
        action: (PracticeOwnership) -> Unit,
    ): Boolean = savedRowsTransitionFence.withLock {
        if (practiceRestoreUnconfirmed || expected.settingsIdentity !== practiceSettingsIdentity ||
            expected.learner.epoch == unavailableRestoreEpoch) return@withLock false
        val current = try {
            val prefs = store.data.first()
            admit(prefs)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (current == null || current != expected) return@withLock false
        currentCoroutineContext().ensureActive()
        action(current)
        true
    }

    /**
     * One local WordGame Room transaction may execute under this transition fence.
     * The repository must already hold its writeMutex and exact mounted registration.
     * No callback may re-enter Settings, the repository, network or other stores.
     * Unlike read-only admission, the fence remains held until withTransaction returns
     * (including rollback or an unknown commit acknowledgement on cancellation).
     * This is not a mounted-screen, exercise nonce, or per-card admission.
     */
    internal suspend fun <T : Any> withCurrentWordGameWriterOwnership(
        expected: PracticeOwnership,
        dictionaryOrigin: DictionaryStudyOrigin?,
        qualifiedFavoriteEntryId: Long? = null,
        legacyEntryId: Long? = null,
        legacyFavoriteRemoval: Boolean = false,
        legacyDictionaryFavorite: Boolean = false,
        legacyExpectedMarker: String? = null,
        legacyStudyEntryId: Long? = null,
        requireSettledPracticeOwner: Boolean = false,
        transaction: suspend () -> T,
    ): T? = savedRowsTransitionFence.withLock {
        if (practiceRestoreUnconfirmed || expected.settingsIdentity !== practiceSettingsIdentity ||
            expected.learner.epoch == unavailableRestoreEpoch ||
            (qualifiedFavoriteEntryId != null && legacyEntryId != null) ||
            (legacyEntryId != null && dictionaryOrigin == null) ||
            // Classic Study has its own direction and exact current general owner.
            // It must not borrow a dictionary/detail/qualified operation's authority.
            (legacyStudyEntryId != null && (dictionaryOrigin != null ||
                qualifiedFavoriteEntryId != null || legacyEntryId != null ||
                legacyDictionaryFavorite || legacyFavoriteRemoval || legacyExpectedMarker != null)) ||
            (legacyDictionaryFavorite && legacyEntryId == null) ||
            (legacyFavoriteRemoval && (!legacyDictionaryFavorite || legacyEntryId == null)) ||
            (legacyExpectedMarker != null && (!legacyDictionaryFavorite || legacyFavoriteRemoval)) ||
            (dictionaryOrigin != null && (dictionaryOrigin.owner != expected ||
                (!legacyDictionaryFavorite && dictionaryOrigin.dictionaryMode != expected.mode)))
        ) return@withLock null
        val current = try {
            val prefs = store.data.first()
            val owner = admittedGeneralLearningOwner(prefs)
            if (requireSettledPracticeOwner && admittedPracticeOwner(prefs) != expected) null
            else if (dictionaryOrigin != null && admittedDictionaryStudyOrigin(prefs) != dictionaryOrigin) null
            else if (qualifiedFavoriteEntryId != null && (
                !expected.registered || dictionaryOrigin == null ||
                    !admitsQualifiedFavoriteAgainstLegacyTombstones(
                        prefs[deletedFavoriteIdsKeyFor(expected.learner.profileId)], qualifiedFavoriteEntryId,
                    )
                )) null
            else if (legacyEntryId != null) {
                val raw = prefs[deletedFavoriteIdsKeyFor(expected.learner.profileId)]
                // Local default learners need not have a persisted registry. The exact
                // mounted owner is still required; this exception never applies to qualified writes.
                val markerOk = if (legacyExpectedMarker != null) raw == legacyExpectedMarker
                    else admitsQualifiedFavoriteAgainstLegacyTombstones(raw, legacyEntryId)
                if (!markerOk || (legacyFavoriteRemoval && !legacyFavoriteTombstoneCapacity(raw))) null else owner
            } else if (legacyStudyEntryId != null) {
                val raw = prefs[deletedFavoriteIdsKeyFor(expected.learner.profileId)]
                if (admitsQualifiedFavoriteAgainstLegacyTombstones(raw, legacyStudyEntryId)) owner else null
            } else owner
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (current != expected || !mutablePracticePresentation.value.allows(expected)) {
            return@withLock null
        }
        currentCoroutineContext().ensureActive()
        // Do not convert an exception during the transaction to an admission denial:
        // its caller must distinguish and retire an uncertain write, not blindly retry.
        transaction()
    }

    /**
     * Strict read-only current qualified-store candidate. Unlike generic learning, require
     * an actual raw registration and explicit active ID, not the legacy default fallback.
     * This only observes current Settings; it does not assign an incarnation or prove an
     * existing database belongs to this learner. Re-read the exact observation after
     * independent file checks. Do not acquire Room or inspect filesystem under this fence.
     */
    internal suspend fun readQualifiedStoreRegistry(
        expected: PracticeOwnership,
    ): QualifiedStoreRegistryObservation? = savedRowsTransitionFence.withLock {
        if (!expected.registered || expected.createdAtMs !in 1L..MAX_QUALIFIED_STORE_CREATION_MS ||
            practiceRestoreUnconfirmed || expected.settingsIdentity !== practiceSettingsIdentity ||
            expected.learner.epoch == unavailableRestoreEpoch
        ) return@withLock null
        val observation = try {
            val prefs = store.data.first()
            val owner = admittedPracticeOwner(prefs) ?: return@withLock null
            val activeId = prefs[activeProfileIdKey] ?: return@withLock null
            val raw = prefs[profilesJsonKey] ?: return@withLock null
            val frame = mutablePracticePresentation.value
            if (owner != expected || activeId != expected.learner.profileId || !frame.allows(expected)) {
                return@withLock null
            }
            // admittedPracticeOwner already validated every raw row against the strict
            // decoder, including duplicate/malformed IDs, roles and creation timestamps.
            val profiles = FavoritesBackup.decodeProfileList(raw).map {
                QualifiedStoreRegistryProfile(it.id, it.createdAtMs, it.kind)
            }
            if (profiles.any { it.createdAtMs !in 0L..MAX_QUALIFIED_STORE_CREATION_MS }) return@withLock null
            QualifiedStoreRegistryObservation(owner, profiles, raw, frame)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        currentCoroutineContext().ensureActive()
        observation
    }

    /**
     * Future original pre-open Settings witness, before the intent can allocate
     * anything. Actual startup ownership/complete raw-domain evidence is still
     * a separate prerequisite; no auto-registration or profile mutation.
     */
    internal suspend fun captureFreshQualifiedPublicationOrigin(
        visit: FreshQualifiedPublicationVisit,
        intent: FreshLocalQualifiedIntent,
    ): FreshQualifiedPublicationOrigin? = savedRowsTransitionFence.withLock {
        if (freshQualifiedPublicationOriginIssued || !visit.isActive() || !intent.isUnconsumed() ||
            practiceRestoreUnconfirmed || unavailableRestoreEpoch != null
        ) return@withLock null
        val pristine = try {
            store.data.first().asMap().isEmpty()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { false }
        currentCoroutineContext().ensureActive()
        if (!pristine || !visit.isActive() || !intent.isUnconsumed()) return@withLock null
        val origin = FreshQualifiedPublicationOrigin(this, visit, intent, mutablePracticePresentation.value)
        freshQualifiedPublicationOriginIssued = true
        freshQualifiedPublicationOrigin = origin
        origin
    }

    /**
     * One immutable candidate key only. The actual producer instance privately
     * owns a successful in-memory binding/frame; consume that capability even
     * if verification denies, cancellation occurs or the commit is unconfirmed.
     * No marker-only authority, Settings profile publication or startup wiring.
     */
    internal suspend fun publishFreshQualifiedCandidate(
        context: Context,
        producer: FreshQualifiedStoreRegistration,
        binding: FreshCommittedQualifiedStoreBinding,
        frame: FreshQualifiedPristineFrame,
        source: FreshQualifiedPristineSource,
    ): FreshQualifiedPublicationOutcome {
        val verifyClosedImage = producer.consumePublicationSuccess(binding, frame)
            ?: return FreshQualifiedPublicationOutcome.Denied
        val origin = frame.publicationOrigin ?: return FreshQualifiedPublicationOutcome.Denied
        if (origin.settings !== this || origin.visit !== frame.startupVisit || origin.intent !== frame.intent ||
            !origin.visit.isActive()
        ) return FreshQualifiedPublicationOutcome.Denied

        // All marker/path/other-domain evidence is checked outside the Settings
        // mutex. The future real exclusive startup visit must remain current;
        // this does not claim a globally atomic filesystem/preferences commit.
        val record = FreshQualifiedPublication.verifyRetained(context, frame, binding, source, verifyClosedImage)
            ?: return FreshQualifiedPublicationOutcome.Denied
        val encoded = FreshQualifiedPublicationCodec.encode(record) ?: return FreshQualifiedPublicationOutcome.Denied
        // Last exact image/path check before the fenced preference edit. Never
        // perform filesystem IO under the Settings mutex; actual startup
        // exclusivity remains a separate required future proof.
        if (!verifyClosedImage()) return FreshQualifiedPublicationOutcome.Denied
        return savedRowsTransitionFence.withLock {
            val callerContext = currentCoroutineContext()
            fun liveOriginal(): Boolean =
                origin.visit.isActive() && origin.settings === this &&
                    mutablePracticePresentation.value === origin.presentation &&
                    !practiceRestoreUnconfirmed && unavailableRestoreEpoch == null
            if (freshQualifiedPublicationOrigin !== origin || !liveOriginal()) {
                return@withLock FreshQualifiedPublicationOutcome.Denied
            }
            // Retire the original one-time witness; the producer has already
            // consumed the exact success. There is no retry/adopt/remint path.
            freshQualifiedPublicationOrigin = null
            var inserted = false
            try {
                callerContext.ensureActive()
                val committed = store.edit { prefs ->
                    callerContext.ensureActive()
                    currentCoroutineContext().ensureActive()
                    // Exact current raw pristine domain inside the edit, not a
                    // lossy default learner resolver or a prior observation.
                    if (!liveOriginal() || prefs.asMap().isNotEmpty() ||
                        prefs[freshQualifiedPublicationCandidateKey] != null
                    ) return@edit
                    prefs[freshQualifiedPublicationCandidateKey] = encoded
                    inserted = true
                }
                if (!inserted) return@withLock FreshQualifiedPublicationOutcome.Denied

                fun exactReadback(prefs: Preferences): Boolean =
                    prefs.asMap().size == 1 && prefs[freshQualifiedPublicationCandidateKey] == encoded &&
                        FreshQualifiedPublicationCodec.decode(prefs[freshQualifiedPublicationCandidateKey].orEmpty()) == record
                if (!liveOriginal() || !exactReadback(committed)) {
                    return@withLock FreshQualifiedPublicationOutcome.Unconfirmed
                }
                val readback = store.data.first()
                callerContext.ensureActive()
                if (!liveOriginal() || !exactReadback(readback)) {
                    return@withLock FreshQualifiedPublicationOutcome.Unconfirmed
                }
                val result = FreshQualifiedPublicationOutcome.CandidateStored(record)
                // Only the actual successful readback can mint this exact
                // process-local result reference. A lost return cannot be
                // reconstructed from marker files, the preference or a new DTO.
                retainedFreshCandidate = RetainedFreshCandidate(result, origin, encoded)
                result
            } catch (cancelled: CancellationException) {
                // A cancellation can hide a committed edit. Do not announce
                // success, undo bytes or retry with a new binding.
                throw cancelled
            } catch (_: Exception) {
                FreshQualifiedPublicationOutcome.Unconfirmed
            }
        }
    }

    /**
     * Future pre-open adapter may classify the candidate, but cannot adopt or
     * activate it from this observation. Consume the private retained result on
     * ANY attempted classification, including absent/foreign/malformed/unknown
     * reads. No DataStore edit, profile registration, route or epoch mutation.
     */
    internal suspend fun inspectFreshQualifiedStartupCandidate(
        receipt: FreshQualifiedPublicationOutcome.CandidateStored? = null,
    ): FreshQualifiedStartupCandidateDisposition = savedRowsTransitionFence.withLock {
        val retained = retainedFreshCandidate
        retainedFreshCandidate = null
        val prefs = try {
            store.data.first()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@withLock FreshQualifiedStartupCandidateDisposition.Hold
        }
        currentCoroutineContext().ensureActive()
        val raw = prefs.asMap()
        if (practiceRestoreUnconfirmed || unavailableRestoreEpoch != null ||
            raw.keys.any { it.name == ownedPracticeRestorePendingKey.name }
        ) return@withLock FreshQualifiedStartupCandidateDisposition.Hold

        val candidate = raw.entries.filter { it.key.name == freshQualifiedPublicationCandidateKey.name }
        if (candidate.isEmpty()) {
            // Absence means only that this key was not present on the read.
            // A previously retained or caller-supplied receipt without its
            // exact raw bytes is ambiguous, not a fresh/pristine fallback.
            return@withLock if (retained == null && receipt == null) {
                FreshQualifiedStartupCandidateDisposition.Absent
            } else FreshQualifiedStartupCandidateDisposition.Hold
        }

        val encoded = candidate.singleOrNull()?.value as? String
            ?: return@withLock FreshQualifiedStartupCandidateDisposition.Hold
        if (raw.size != 1 || raw[freshQualifiedPublicationCandidateKey] != encoded) {
            return@withLock FreshQualifiedStartupCandidateDisposition.Hold
        }
        val decoded = FreshQualifiedPublicationCodec.decode(encoded)
            ?: return@withLock FreshQualifiedStartupCandidateDisposition.Hold
        val actual = retained ?: return@withLock FreshQualifiedStartupCandidateDisposition.Hold
        val origin = actual.origin
        if (receipt !== actual.outcome || actual.encoded != encoded || actual.outcome.record != decoded ||
            origin.settings !== this || !origin.visit.isActive() ||
            mutablePracticePresentation.value !== origin.presentation ||
            origin.intent.profileId != decoded.profileId ||
            origin.intent.createdAtMs != decoded.profileCreatedAtMs ||
            origin.intent.incarnationUuid != decoded.incarnationUuid ||
            origin.intent.requestUuid != decoded.requestUuid || origin.intent.kind.code != decoded.initialRole
        ) return@withLock FreshQualifiedStartupCandidateDisposition.Hold
        currentCoroutineContext().ensureActive()
        if (!origin.visit.isActive() || mutablePracticePresentation.value !== origin.presentation) {
            return@withLock FreshQualifiedStartupCandidateDisposition.Hold
        }
        FreshQualifiedStartupCandidateDisposition.RetainedExact(decoded)
    }

    /** Read-only dictionary launch admission; no study-mode change or Room I/O. */
    internal suspend fun withCurrentDictionaryStudyOrigin(
        expected: DictionaryStudyOrigin,
        action: () -> Unit,
    ): Boolean = savedRowsTransitionFence.withLock {
        if (practiceRestoreUnconfirmed || expected.owner.settingsIdentity !== practiceSettingsIdentity ||
            expected.owner.learner.epoch == unavailableRestoreEpoch) return@withLock false
        val current = try {
            admittedDictionaryStudyOrigin(store.data.first())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (current != expected || !mutablePracticePresentation.value.allows(expected.owner)) {
            return@withLock false
        }
        currentCoroutineContext().ensureActive()
        action()
        true
    }

    /**
     * Lookup history belongs to the exact dictionary visit, even when the
     * learner's study direction differs. Only the history writer uses this
     * capability; writeMutex and the mounted store are already held by it.
     * No favorite/tombstone, practice grading or migration authority is granted.
     */
    internal suspend fun <T : Any> withCurrentDictionaryHistoryWriterOwnership(
        expected: DictionaryStudyOrigin,
        frame: PracticePresentation,
        transaction: suspend () -> T,
    ): T? = savedRowsTransitionFence.withLock {
        val owner = expected.owner
        if (practiceRestoreUnconfirmed || owner.settingsIdentity !== practiceSettingsIdentity ||
            owner.learner.epoch == unavailableRestoreEpoch ||
            mutablePracticePresentation.value !== frame || !frame.allows(owner)
        ) return@withLock null
        val current = try { admittedDictionaryStudyOrigin(store.data.first()) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
        if (current != expected || mutablePracticePresentation.value !== frame || !frame.allows(owner))
            return@withLock null
        currentCoroutineContext().ensureActive()
        transaction()
    }

    private fun resolveWordGameLaunchSettings(prefs: Preferences): WordGameLaunchSettings? {
        val current = admittedGeneralLearningOwner(prefs) ?: return null
        val profile = resolvePracticeProfile(prefs) ?: return null
        val id = current.learner.profileId
        if (profile.id != id || profile.kind != current.kind ||
            profile.createdAtMs != current.createdAtMs
        ) return null
        val goalRaw = prefs[dailyGoalKeyFor(id)]
            ?: if (id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[dailyGoalKey] else null
        val goal = goalRaw?.takeIf { it > 0 } ?: profile.kind.defaultDailyGoal
        val weeklyRaw = prefs[weeklyGoalDaysKeyFor(id)]
            ?: if (id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[weeklyGoalDaysKey] else null

        // Only a current mode-qualified level/baseline can affect round selection.
        // An old generic or diagnostic report is not a training grade.
        val personalHistoryAdmitted = admittedPracticeOwner(prefs) == current
        val placed = personalHistoryAdmitted && !hasLegacyDiagnostic(prefs, id, current.mode) &&
            prefs[hasCompletedPlacementKeyFor(id, current.mode)] == true
        val level = if (placed) safeCefr(prefs[placementLevelKeyFor(id, current.mode)]) else null
        val baseline = if (placed && level != null) {
            (prefs[placementBaselineWordsKeyFor(id, current.mode)] ?: 0).coerceAtLeast(0)
        } else 0
        val memoryEnabled = prefs[aiMemoryEnabledKey] ?: true
        // Never promote legacy/global recurring memory to this owner.
        val focus = if (memoryEnabled && personalHistoryAdmitted) {
            recurringFocusWords(decodeMistakeCounts(prefs[recurringMistakesJsonKeyFor(id)]))
                .map { it.lowercase() }.toSet()
        } else emptySet()

        return WordGameLaunchSettings(
            owner = current,
            profile = profile,
            dailyGoal = goal,
            weeklyGoalDays = (weeklyRaw ?: 3).coerceIn(1, 7),
            placementLevel = level,
            placementStartOffset = baseline,
            aiMemoryEnabled = memoryEnabled,
            analyticsOptIn = prefs[analyticsOptInKey] ?: false,
            focusHeadwords = focus,
        )
    }

    /** Committed input-change signal for the already mounted source, not write authority. */
    internal val wordGameLaunchSettings: Flow<WordGameLaunchSettings?> = store.data
        .combine(practicePresentation) { prefs, frame ->
            runCatching {
                resolveWordGameLaunchSettings(prefs)?.takeIf {
                    frame === practicePresentation.value && frame.allows(it.owner)
                }
            }.getOrNull()
        }
        .catch { error -> if (error is IOException) emit(null) else throw error }
        .distinctUntilChanged()

    /**
     * Read the actual owner's learning inputs from a single committed preferences snapshot.
     * This method does not take a Room lock or expose any diagnostic/report payload.
     */
    internal suspend fun readWordGameLaunchSettings(expected: PracticeOwnership): WordGameLaunchSettings? =
        savedRowsTransitionFence.withLock {
            if (practiceRestoreUnconfirmed || expected.settingsIdentity !== practiceSettingsIdentity ||
                expected.learner.epoch == unavailableRestoreEpoch) return@withLock null
            val current = try {
                resolveWordGameLaunchSettings(store.data.first())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } ?: return@withLock null
            if (current.owner != expected || !mutablePracticePresentation.value.allows(expected)) return@withLock null
            currentCoroutineContext().ensureActive()
            current
        }

    /** Exact last committed input check; callback synchronous, no Room I/O or writes. */
    internal suspend fun withCurrentWordGameLaunchSettings(
        expected: WordGameLaunchSettings,
        dictionaryOrigin: DictionaryStudyOrigin? = null,
        action: () -> Unit,
    ): Boolean = savedRowsTransitionFence.withLock {
        val owner = expected.owner
        if (practiceRestoreUnconfirmed || owner.settingsIdentity !== practiceSettingsIdentity ||
            owner.learner.epoch == unavailableRestoreEpoch) return@withLock false
        val current = try {
            val prefs = store.data.first()
            if (dictionaryOrigin != null &&
                (dictionaryOrigin.owner != owner || dictionaryOrigin.dictionaryMode != owner.mode ||
                    admittedDictionaryStudyOrigin(prefs) != dictionaryOrigin)
            ) return@withLock false
            resolveWordGameLaunchSettings(prefs)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (current != expected || !mutablePracticePresentation.value.allows(owner)) return@withLock false
        currentCoroutineContext().ensureActive()
        action()
        true
    }

    /** Recover identity-only presentation from a fresh committed general owner.
     * Owned English records still require their separate strict read and admission.
     */
    internal suspend fun refreshPracticePresentation() = savedRowsTransitionFence.withLock {
        val current = try {
            val prefs = store.data.first()
            admittedGeneralLearningOwner(prefs)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return@withLock
        if (practiceRestoreUnconfirmed || current.learner.epoch == unavailableRestoreEpoch) return@withLock
        currentCoroutineContext().ensureActive()
        if (!mutablePracticePresentation.value.allows(current)) {
            mutablePracticePresentation.value = PracticePresentation(
                savedEpoch = current.learner.epoch,
                profileId = current.learner.profileId,
                modeEpoch = current.studyModeEpoch,
            )
        }
    }

    internal suspend fun <T> withSavedRowsRestore(action: suspend () -> T): T =
        savedRowsTransitionFence.withLock {
            // Invalidate callbacks before any imported rows can change. No rows loaded during
            // an unfinished restore may become authorized just because its caller was canceled.
            val restoringEpoch = UUID.randomUUID().toString()
            practiceRestoreUnconfirmed = true
            mutablePracticePresentation.value = PracticePresentation(blocked = true)
            var startingEpoch: String? = null
            var startedTransform = false
            try {
                store.edit {
                    startingEpoch = it[savedRowsEpochKey]
                    startedTransform = true
                    it[savedRowsEpochKey] = restoringEpoch
                    // Temporary admission fence, not an incarnation change.
                    it[ownedPracticeRestorePendingKey] = true
                }
            } catch (failure: Exception) {
                // No restore action was entered. A fresh absent marker and unchanged
                // epoch prove the initial edit did not commit; preserve old access.
                withContext(NonCancellable) {
                    val observed = runCatching { store.data.first() }.getOrNull()
                    if (observed != null && observed[ownedPracticeRestorePendingKey] != true &&
                        observed[savedRowsEpochKey] != restoringEpoch &&
                        (!startedTransform || observed[savedRowsEpochKey] == startingEpoch)) {
                        practiceRestoreUnconfirmed = false
                        mutablePracticePresentation.value = PracticePresentation(
                            savedEpoch = observed[savedRowsEpochKey].orEmpty(),
                        )
                    }
                }
                throw failure
            }
            unavailableRestoreEpoch = restoringEpoch
            try {
                action()
            } finally {
                // The action can be canceled after Room committed. Revoke its epoch even then.
                withContext(NonCancellable) {
                    var revokedEpoch: String? = null
                    fun acceptConfirmedBoundary(prefs: Preferences) {
                        val expected = revokedEpoch ?: return
                        if (prefs[ownedPracticeRestorePendingKey] == true ||
                            prefs[savedRowsEpochKey] != expected) return
                        practiceRestoreUnconfirmed = false
                        mutablePracticePresentation.value = PracticePresentation(savedEpoch = expected)
                    }
                    try {
                        val committed = store.edit {
                            renewSavedRowsEpoch(it)
                            revokedEpoch = it[savedRowsEpochKey]
                            it.remove(ownedPracticeRestorePendingKey)
                        }
                        acceptConfirmedBoundary(committed)
                    } catch (failure: Exception) {
                        // A lost ACK can still prove this exact final revoke by reading
                        // its committed epoch and absent marker. Do not retry the import.
                        runCatching { store.data.first() }.getOrNull()?.let(::acceptConfirmedBoundary)
                        throw failure
                    }
                }
                unavailableRestoreEpoch = null
            }
        }

    val profileStats: Flow<Map<String, ProfileStatsSnapshot>> = store.data.map { prefs ->
        FavoritesBackup.decodeProfileStats(prefs[profileStatsJsonKey])
    }

    // Preserve the existing summary's goal and placement semantics, but never
    // sample its profile ID, mode, goal and placement in separate emissions.
    private fun resolveProfileStatsInputs(prefs: Preferences): ProfileStatsInputs? {
        val owner = admittedGeneralLearningOwner(prefs) ?: return null
        val profile = resolvePracticeProfile(prefs) ?: return null
        val id = profile.id
        val mode = resolveStudyMode(prefs, profile)
        val goal = prefs[dailyGoalKeyFor(id)]
            ?: (if (id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[dailyGoalKey] else null)
            ?: profile.kind.defaultDailyGoal
        val levelScoped = prefs[placementLevelKeyFor(id, mode)]
        val baselineScoped = prefs[placementBaselineWordsKeyFor(id, mode)]
        val diagnosed = hasLegacyDiagnostic(prefs, id, mode)
        val levelRaw = when {
            diagnosed -> null
            levelScoped != null -> levelScoped
            hasAnyModeScopedPlacement(prefs, id) -> null
            else -> prefs[placementLevelKeyFor(id)]
                ?: if (id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[placementLevelKey] else null
        }
        val baseline = when {
            diagnosed -> 0
            baselineScoped != null -> baselineScoped
            hasAnyModeScopedPlacement(prefs, id) -> 0
            else -> prefs[placementBaselineWordsKeyFor(id)]
                ?: (if (id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[placementBaselineWordsKey] else null)
                ?: 0
        }
        return ProfileStatsInputs(
            owner, mode, if (goal > 0) goal else profile.kind.defaultDailyGoal,
            levelRaw?.let { runCatching { CefrLevel.valueOf(it) }.getOrNull() }, baseline,
        )
    }

    internal val profileStatsInputs: Flow<ProfileStatsInputs?> = store.data
        .combine(practicePresentation) { prefs, frame ->
            resolveProfileStatsInputs(prefs)?.takeIf {
                frame === practicePresentation.value && frame.allows(it.owner)
            }
        }.catch { failure -> if (failure is IOException) emit(null) else throw failure }
        .distinctUntilChanged()

    /**
     * Called from the mounted Room writer's existing lock order. The comparison
     * and write are in one Preferences edit; no stale/removed learner is recreated.
     */
    internal suspend fun updateMountedProfileStats(
        expected: ProfileStatsInputs,
        snapshot: ProfileStatsSnapshot,
    ): Boolean = savedRowsTransitionFence.withLock {
        if (practiceRestoreUnconfirmed || expected.owner.learner.epoch == unavailableRestoreEpoch ||
            expected.owner.learner.profileId != snapshot.profileId ||
            !mutablePracticePresentation.value.allows(expected.owner)
        ) return@withLock false
        var written = false
        store.edit { prefs ->
            if (resolveProfileStatsInputs(prefs) != expected ||
                !mutablePracticePresentation.value.allows(expected.owner)) return@edit
            val stats = FavoritesBackup.decodeProfileStats(prefs[profileStatsJsonKey]).toMutableMap()
            stats[snapshot.profileId] = snapshot
            prefs[profileStatsJsonKey] = FavoritesBackup.encodeProfileStats(stats)
            written = true
        }
        currentCoroutineContext().ensureActive()
        written
    }

    val askWhoIsLearning: Flow<Boolean> = store.data.map { prefs ->
        prefs[askWhoIsLearningKey] ?: true
    }

    val lastProfileSwitchMs: Flow<Long> = store.data.map { prefs ->
        prefs[lastProfileSwitchMsKey] ?: 0L
    }

    val installId: Flow<String> = store.data.map { prefs ->
        prefs[installIdKey].orEmpty()
    }

    suspend fun getOrCreateInstallId(): String {
        val existing = store.data.first()[installIdKey]
        if (!existing.isNullOrBlank()) return existing
        val fresh = UUID.randomUUID().toString()
        store.edit { prefs ->
            if (prefs[installIdKey].isNullOrBlank()) prefs[installIdKey] = fresh
            if (prefs[installTimestampMsKey] == null) prefs[installTimestampMsKey] = System.currentTimeMillis()
        }
        return store.data.first()[installIdKey] ?: fresh
    }

    val installTimestampMs: Flow<Long> = store.data.map { prefs -> prefs[installTimestampMsKey] ?: 0L }
    private fun resolveWeeklyGoalDays(prefs: Preferences, id: String): Int {
        val scoped = prefs[weeklyGoalDaysKeyFor(id)]
        val raw = scoped ?: if (id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[weeklyGoalDaysKey] else null
        return (raw ?: 3).coerceIn(1, 7)
    }

    val weeklyGoalDays: Flow<Int> = store.data.map { prefs ->
        resolveWeeklyGoalDays(prefs, resolveActiveProfile(prefs).id)
    }
    val routineAnchor: Flow<String> = store.data.map { prefs -> prefs[routineAnchorKey] ?: "evening" }
    val notificationsEnabled: Flow<Boolean> = store.data.map { prefs -> prefs[notificationsEnabledKey] ?: false }
    val notificationCadence: Flow<String> = store.data.map { prefs -> prefs[notificationCadenceKey] ?: "daily" }
    val ignoredNotificationCount: Flow<Int> = store.data.map { prefs -> prefs[ignoredNotificationCountKey] ?: 0 }
    val lockScreenPrivate: Flow<Boolean> = store.data.map { prefs -> prefs[lockScreenPrivateKey] ?: true }

    private fun ambientReminderChoice(prefs: Preferences): AmbientReminderChoice? {
        val generation = prefs[ambientReminderGenerationKey]
        if (generation != null && !isAmbientReminderUuid(generation)) return null
        val anchor = prefs[routineAnchorKey]?.let { raw ->
            RoutineAnchor.entries.singleOrNull { it.code == raw } ?: return null
        } ?: RoutineAnchor.EVENING
        val cadence = prefs[notificationCadenceKey]?.let { raw ->
            NotificationCadence.entries.singleOrNull { it.code == raw } ?: return null
        } ?: NotificationCadence.DAILY
        return AmbientReminderChoice(
            generation, prefs[notificationsEnabledKey] == true, anchor, cadence,
            prefs[lockScreenPrivateKey] ?: true,
        )
    }

    internal val ambientReminderChoices: Flow<AmbientReminderChoice?> =
        store.data.map { prefs -> runCatching { ambientReminderChoice(prefs) }.getOrNull() }
            .catch { error -> if (error is IOException) emit(null) else throw error }
            .distinctUntilChanged()

    private fun ambientReminderOccurrence(prefs: Preferences): AmbientReminderOccurrence? {
        val generation = prefs[ambientReminderAlarmGenerationKey] ?: return null
        val occurrence = prefs[ambientReminderAlarmIdKey] ?: return null
        val atMs = prefs[ambientReminderAlarmAtKey] ?: return null
        val zone = prefs[ambientReminderAlarmZoneKey] ?: return null
        if (!isAmbientReminderUuid(generation) || !isAmbientReminderUuid(occurrence) ||
            atMs <= 0L || runCatching { ZoneId.of(zone) }.isFailure) return null
        return AmbientReminderOccurrence(generation, occurrence, atMs, zone)
    }

    private fun writeAmbientReminderOccurrence(prefs: MutablePreferences, value: AmbientReminderOccurrence?) {
        if (value == null) {
            prefs.remove(ambientReminderAlarmGenerationKey)
            prefs.remove(ambientReminderAlarmIdKey)
            prefs.remove(ambientReminderAlarmAtKey)
            prefs.remove(ambientReminderAlarmZoneKey)
        } else {
            prefs[ambientReminderAlarmGenerationKey] = value.generation
            prefs[ambientReminderAlarmIdKey] = value.occurrence
            prefs[ambientReminderAlarmAtKey] = value.atMs
            prefs[ambientReminderAlarmZoneKey] = value.zoneId
        }
    }

    private fun rotateAmbientReminder(prefs: MutablePreferences) {
        // Retain the previous exact occurrence so reconciliation can cancel its
        // PendingIntent, but its generation is no longer permitted to deliver.
        prefs[ambientReminderGenerationKey] = UUID.randomUUID().toString()
    }

    /**
     * Only a synchronous, local alarm/notification callback executes under the
     * same transition fence as preference changes. No Room, learner reads, SDK
     * permission prompt or re-entry. An occurrence is consumed durably before
     * posting; an unknown save is not permission to retry or report delivery.
     */
    internal suspend fun withAmbientReminderSchedule(
        nowMs: Long,
        zone: ZoneId,
        delivered: AmbientReminderOccurrence?,
        action: (AmbientReminderSchedule) -> Unit,
    ): Boolean = savedRowsTransitionFence.withLock {
        val observed = try { store.data.first() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return@withLock false }
        val choice = try { ambientReminderChoice(observed) }
        catch (_: Exception) { null }
        val previous = try { ambientReminderOccurrence(observed) }
        catch (_: Exception) { null }
        if (choice == null) {
            if (delivered == null) action(AmbientReminderSchedule(previous, null, false, true, true))
            return@withLock false
        }
        if (delivered != null && (!choice.enabled || delivered != previous ||
                    delivered.generation != choice.generation || delivered.zoneId != zone.id ||
                    nowMs < delivered.atMs)) return@withLock false

        val nowLocal = Instant.ofEpochMilli(nowMs).atZone(zone)
        val today = nowLocal.toLocalDate()
        val lastAttemptAt = observed[ambientReminderAttemptAtKey]
        val lastAttemptDay = observed[ambientReminderAttemptDayKey]
        val dateAdmitted = permitsAmbientReminderDate(lastAttemptAt, lastAttemptDay, nowMs, zone)
        val deliver = delivered != null &&
            Instant.ofEpochMilli(delivered.atMs).atZone(zone).toLocalDate() == today &&
            !ZeroWillpowerEngine.isQuietHour(nowLocal.hour) && dateAdmitted
        val suggestionIndex = if (resolvePracticeProfile(observed)?.kind == ProfileKind.ADULT)
            ambientReminderSuggestionIndex(today.toEpochDay()) else 0

        val generation = if (choice.enabled) choice.generation ?: UUID.randomUUID().toString() else choice.generation
        val sameSchedule = previous?.takeIf { choice.enabled &&
            it.generation == generation && it.zoneId == zone.id }
        val reuse = delivered == null && sameSchedule != null && sameSchedule.atMs > nowMs
        val next = try {
            when {
                !choice.enabled || generation == null -> null
                reuse -> sameSchedule
                else -> {
                    var at = nextAmbientReminderAt(nowMs, zone, choice.anchor, choice.cadence, sameSchedule?.atMs)
                    // A changed preference or time zone must not cue a second
                    // reminder today; keep the user-selected calendar cadence.
                    if ((!dateAdmitted || deliver) && Instant.ofEpochMilli(at).atZone(zone).toLocalDate() == today) {
                        at = nextAmbientReminderAt(at, zone, choice.anchor, choice.cadence)
                    }
                    AmbientReminderOccurrence(generation, UUID.randomUUID().toString(), at, zone.id)
                }
            }
        } catch (_: Exception) {
            // Invalid resumed slot or an unrepresentable future time is not
            // permission to consume, cancel a different alarm or report delivery.
            return@withLock false
        }
        try {
            if (generation != choice.generation || previous != next) {
                val caller = currentCoroutineContext()
                val committed = store.edit { prefs ->
                    caller.ensureActive()
                    check(ambientReminderChoice(prefs) == choice && ambientReminderOccurrence(prefs) == previous &&
                        prefs[ambientReminderAttemptAtKey] == lastAttemptAt &&
                        prefs[ambientReminderAttemptDayKey] == lastAttemptDay)
                    if (generation != null) prefs[ambientReminderGenerationKey] = generation
                    writeAmbientReminderOccurrence(prefs, next)
                    if (deliver) {
                        prefs[ambientReminderAttemptAtKey] = nowMs
                        prefs[ambientReminderAttemptDayKey] = today.toEpochDay()
                    }
                }
                val confirmed = store.data.first()
                val expected = choice.copy(generation = generation)
                if (ambientReminderChoice(committed) != expected ||
                    ambientReminderChoice(confirmed) != expected ||
                    ambientReminderOccurrence(committed) != next ||
                    ambientReminderOccurrence(confirmed) != next ||
                    committed[ambientReminderAttemptAtKey] != (if (deliver) nowMs else lastAttemptAt) ||
                    confirmed[ambientReminderAttemptAtKey] != (if (deliver) nowMs else lastAttemptAt) ||
                    committed[ambientReminderAttemptDayKey] != (if (deliver) today.toEpochDay() else lastAttemptDay) ||
                    confirmed[ambientReminderAttemptDayKey] != (if (deliver) today.toEpochDay() else lastAttemptDay)
                ) return@withLock false
            }
            currentCoroutineContext().ensureActive()
            action(AmbientReminderSchedule(
                previous, next, deliver,
                !choice.enabled || (delivered == null && previous?.generation != generation),
                choice.lockScreenPrivate, suggestionIndex,
            ))
            true
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
    }

    internal suspend fun admitAmbientReminderChoice(
        expected: AmbientReminderChoice,
        owner: PracticeOwnership,
        frame: PracticePresentation,
        current: () -> Boolean,
        onlyUntouchedOnboardingPrompt: Boolean = false,
        action: () -> Unit,
    ): Boolean = savedRowsTransitionFence.withLock {
        if (practiceRestoreUnconfirmed || owner.settingsIdentity !== practiceSettingsIdentity ||
            owner.learner.epoch == unavailableRestoreEpoch ||
            (onlyUntouchedOnboardingPrompt && !owner.untouchedDefaultAdult)) return@withLock false
        val prefs = try { store.data.first() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return@withLock false }
        val admitted = runCatching {
            ambientReminderChoice(prefs) == expected && admittedGeneralLearningOwner(prefs) == owner &&
                mutablePracticePresentation.value === frame && frame.allows(owner) && current() &&
                (!onlyUntouchedOnboardingPrompt || (prefs[hasCompletedOnboardingKey] == true && prefs[notificationsEnabledKey] == null))
        }.getOrDefault(false)
        if (!admitted) return@withLock false
        currentCoroutineContext().ensureActive()
        action()
        true
    }

    /** Actual mounted Settings event, including a late OS permission result. */
    internal suspend fun applyAmbientReminderChoice(
        expected: AmbientReminderChoice,
        owner: PracticeOwnership,
        frame: PracticePresentation,
        current: () -> Boolean,
        enabled: Boolean? = null,
        anchor: RoutineAnchor? = null,
        lockScreenPrivate: Boolean? = null,
        onCommittedDisabled: (AmbientReminderOccurrence?) -> Unit = {},
        onlyUntouchedOnboardingGrant: Boolean = false,
    ): Boolean = savedRowsTransitionFence.withLock {
        if (practiceRestoreUnconfirmed || owner.settingsIdentity !== practiceSettingsIdentity ||
            owner.learner.epoch == unavailableRestoreEpoch ||
            (onlyUntouchedOnboardingGrant && (enabled != true || !owner.untouchedDefaultAdult))) return@withLock false
        fun admits(prefs: Preferences): Boolean = current() &&
            mutablePracticePresentation.value === frame && frame.allows(owner) &&
            admittedGeneralLearningOwner(prefs) == owner && ambientReminderChoice(prefs) == expected &&
            (!onlyUntouchedOnboardingGrant || (prefs[hasCompletedOnboardingKey] == true && prefs[notificationsEnabledKey] == null))
        try {
            if (!admits(store.data.first())) return@withLock false
            val caller = currentCoroutineContext()
            var result: AmbientReminderChoice? = null
            val committed = store.edit { prefs ->
                caller.ensureActive()
                if (!admits(prefs)) return@edit
                enabled?.let { prefs[notificationsEnabledKey] = it }
                anchor?.let { prefs[routineAnchorKey] = it.code }
                lockScreenPrivate?.let { prefs[lockScreenPrivateKey] = it }
                rotateAmbientReminder(prefs)
                check(current())
                result = checkNotNull(ambientReminderChoice(prefs))
            }
            val candidate = result ?: return@withLock false
            val confirmed = store.data.first()
            val exact = ambientReminderChoice(committed) == candidate &&
                ambientReminderChoice(confirmed) == candidate
            if (exact && !candidate.enabled) onCommittedDisabled(ambientReminderOccurrence(confirmed))
            current() && exact
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
    }
    val autoLearnAllLookups: Flow<Boolean> = store.data.map { prefs -> prefs[autoLearnAllLookupsKey] ?: false }
    val aiMemoryEnabled: Flow<Boolean> = store.data.map { prefs -> prefs[aiMemoryEnabledKey] ?: true }
    val learnerGoalTag: Flow<String> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val scoped = prefs[learnerGoalTagKeyFor(profile.id)]
        val fallback = if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[learnerGoalTagKey] else null
        scoped ?: fallback ?: ""
    }
    private fun plan(prefs: Preferences): StudyPlan =
        StudyPlan.entries.firstOrNull { it.name == prefs[planKey] }
            ?: if (prefs[plusActiveKey] == true) StudyPlan.PLUS else StudyPlan.FREE

    private fun resolvePaidWritingEntitlement(
        prefs: Preferences,
        frame: PracticePresentation,
    ): PaidWritingEntitlement? {
        val owner = admittedGeneralLearningOwner(prefs) ?: return null
        if (!frame.allows(owner)) return null
        val raw = prefs[planKey]
        val legacy = prefs[plusActiveKey]
        // Preserve the original legacy Plus cache when the canonical key is absent.
        // A malformed canonical or contradictory cached pair is not paid authority.
        val committed = if (raw == null) {
            if (legacy == true) StudyPlan.PLUS else StudyPlan.FREE
        } else {
            StudyPlan.entries.firstOrNull { it.name == raw } ?: return null
        }
        if (legacy != null && legacy != committed.includesPlus) return null
        if (!committed.includesPlus) return null
        // The timed ad-free reward is not a Plus entitlement. Play's verified local
        // subscription cache has no expiry field; do not infer one or claim remote validity.
        return PaidWritingEntitlement(owner, committed, prefs[paidWritingPlanEpochKey].orEmpty(), frame)
    }

    /** A rendered paid Writing action must carry this exact receipt, not a Compose plan flag. */
    internal val paidWritingEntitlement: Flow<PaidWritingEntitlement?> = store.data
        .combine(practicePresentation) { prefs, frame ->
            runCatching {
                resolvePaidWritingEntitlement(prefs, frame)?.takeIf {
                    frame === practicePresentation.value
                }
            }.getOrNull()
        }
        .combine(paidWritingPlanUnconfirmed) { receipt, unconfirmed ->
            receipt?.takeUnless {
                unconfirmed || paidWritingPlanUnconfirmed.value ||
                    it.presentation !== practicePresentation.value
            }
        }
        .catch { error -> if (error is IOException) emit(null) else throw error }
        .distinctUntilChanged()

    /**
     * Re-admit a rendered receipt immediately before a local synchronous action.
     * Re-admit the very same receipt after any Room read. If the result depends
     * on learning inputs, supply the original [expectedLearning] too: both are
     * resolved from one committed Preferences snapshot, never nested fences.
     * Do not acquire a Room writer, re-enter this fence, or schedule later writes
     * in [action]. Repository writeMutex may already be held.
     */
    internal suspend fun withCurrentPaidWritingEntitlement(
        expected: PaidWritingEntitlement,
        expectedLearning: WordGameLaunchSettings? = null,
        action: () -> Unit,
    ): Boolean = savedRowsTransitionFence.withLock {
        val owner = expected.owner
        if (paidWritingPlanUnconfirmed.value || practiceRestoreUnconfirmed ||
            owner.settingsIdentity !== practiceSettingsIdentity ||
            owner.learner.epoch == unavailableRestoreEpoch ||
            (expectedLearning != null && expectedLearning.owner != owner)) return@withLock false
        val current = try {
            val prefs = store.data.first()
            if (expectedLearning != null && resolveWordGameLaunchSettings(prefs) != expectedLearning) {
                return@withLock false
            }
            resolvePaidWritingEntitlement(prefs, mutablePracticePresentation.value)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (current != expected || !mutablePracticePresentation.value.allows(owner)) {
            return@withLock false
        }
        currentCoroutineContext().ensureActive()
        action()
        true
    }

    private fun resolveOpenWritingEntitlement(
        prefs: Preferences,
        frame: PracticePresentation,
    ): PaidWritingEntitlement? {
        val owner = admittedGeneralLearningOwner(prefs) ?: return null
        if (!frame.allows(owner)) return null
        return PaidWritingEntitlement(owner, StudyPlan.PLUS, "open_access", frame)
    }

    /**
     * Writing Studio admission respecting [StudyAccessPolicy]: delegates to
     * [paidWritingEntitlement] when billing is active, or admits any valid
     * current owner with full owner/presentation fences when billing is off.
     */
    internal val writingEntitlement: Flow<PaidWritingEntitlement?>
        get() = if (StudyAccessPolicy.isBillingActive) {
            paidWritingEntitlement
        } else {
            store.data
                .combine(practicePresentation) { prefs, frame ->
                    runCatching {
                        resolveOpenWritingEntitlement(prefs, frame)?.takeIf {
                            frame === practicePresentation.value
                        }
                    }.getOrNull()
                }
                .catch { error -> if (error is IOException) emit(null) else throw error }
                .distinctUntilChanged()
        }

    internal suspend fun withCurrentWritingEntitlement(
        expected: PaidWritingEntitlement,
        expectedLearning: WordGameLaunchSettings? = null,
        action: () -> Unit,
    ): Boolean {
        if (StudyAccessPolicy.isBillingActive) {
            return withCurrentPaidWritingEntitlement(expected, expectedLearning, action)
        }
        return savedRowsTransitionFence.withLock {
            val owner = expected.owner
            if (practiceRestoreUnconfirmed ||
                owner.settingsIdentity !== practiceSettingsIdentity ||
                owner.learner.epoch == unavailableRestoreEpoch ||
                (expectedLearning != null && expectedLearning.owner != owner)
            ) return@withLock false
            val current = try {
                val prefs = store.data.first()
                if (expectedLearning != null && resolveWordGameLaunchSettings(prefs) != expectedLearning) {
                    return@withLock false
                }
                resolveOpenWritingEntitlement(prefs, mutablePracticePresentation.value)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (current != expected || !mutablePracticePresentation.value.allows(owner)) {
                return@withLock false
            }
            currentCoroutineContext().ensureActive()
            action()
            true
        }
    }

    val studyPlan = store.data.map(::plan)
    val plusActive: Flow<Boolean> = studyPlan.map { it.includesPlus }
    val adsRemoved: Flow<Boolean> = store.data.map { prefs -> prefs[adsRemovedKey] ?: false }
    private fun milestoneKey(owner: PracticeOwnership) = stringPreferencesKey(
        "practice_milestones_v1_${owner.kind.name}_${owner.createdAtMs}_${owner.learner.profileId}",
    )

    private fun pendingMilestoneJournalKey(owner: PracticeOwnership) = stringPreferencesKey(
        "practice_milestones_pending_v1_${owner.kind.name}_${owner.createdAtMs}_${owner.learner.profileId}",
    )

    internal fun milestones(owner: PracticeOwnership): Flow<PracticeMilestones?> = store.data.map { prefs ->
        if (admittedGeneralLearningOwner(prefs) == owner) {
            prefs[milestoneKey(owner)]?.let(PracticeMilestones::decode)
        } else null
    }

    private fun fluencyCheckpointPrefKey(ownerId: String) =
        stringPreferencesKey("fluency_checkpoint_v1_$ownerId")

    private val fluencyCheckpointCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Owner-scoped durable Fluency Sprint checkpoint store (confirmed JSON only). */
    internal val fluencyCheckpointStore: com.shohlabs.langlearn.domain.model.FluencyCheckpointStore by lazy {
        object : com.shohlabs.langlearn.domain.model.FluencyCheckpointStore {
            override fun loadConfirmed(
                ownerId: String,
                storeIncarnation: String,
            ): com.shohlabs.langlearn.domain.model.FluencySprintCheckpoint? {
                val raw = fluencyCheckpointCache[ownerId] ?: return null
                return com.shohlabs.langlearn.domain.model.FluencyCheckpointJson.decodeValidated(raw)
                    ?.takeIf { it.matchesScope(ownerId, storeIncarnation) }
            }

            override fun saveConfirmed(checkpoint: com.shohlabs.langlearn.domain.model.FluencySprintCheckpoint): Boolean {
                if (!checkpoint.isValid()) return false
                val encoded = com.shohlabs.langlearn.domain.model.FluencyCheckpointJson.encode(checkpoint)
                fluencyCheckpointCache[checkpoint.ownerId] = encoded
                return true
            }

            override fun clear(ownerId: String, storeIncarnation: String) {
                val existing = loadConfirmed(ownerId, storeIncarnation)
                if (existing != null) fluencyCheckpointCache.remove(ownerId)
            }
        }
    }

    internal suspend fun hydrateFluencyCheckpoint(ownerId: String) {
        val raw = runCatching { store.data.first()[fluencyCheckpointPrefKey(ownerId)] }.getOrNull()
        if (raw != null) fluencyCheckpointCache[ownerId] = raw
    }

    internal suspend fun persistFluencyCheckpoint(ownerId: String) {
        val raw = fluencyCheckpointCache[ownerId]
        store.edit { prefs ->
            val key = fluencyCheckpointPrefKey(ownerId)
            if (raw != null) prefs[key] = raw else prefs.remove(key)
        }
    }

    /** Enqueues a verified durable receipt into the owner-scoped pending journal before projection. */
    internal suspend fun enqueueQualifiedPracticeReceipt(
        owner: PracticeOwnership,
        receipt: QualifiedPracticeReceipt,
        current: () -> Boolean,
    ): PracticeJournalWrite = savedRowsTransitionFence.withLock {
        val pendingKey = pendingMilestoneJournalKey(owner)
        val ownerId = owner.learner.profileId
        fun admits(prefs: Preferences): Boolean =
            resolveWordGameLaunchSettings(prefs)?.owner == owner && !practiceRestoreUnconfirmed &&
                owner.kind == ProfileKind.ADULT && mutablePracticePresentation.value.allows(owner) && current()
        var outcome = PracticeJournalWrite.HELD
        var expectedJournal: String? = null
        try {
            val caller = currentCoroutineContext()
            val committed = store.edit { prefs ->
                caller.ensureActive()
                if (!admits(prefs)) return@edit
                val priorRaw = prefs[pendingKey]
                val prior = if (priorRaw == null) PendingPracticeReceiptJournal(ownerId)
                    else PendingPracticeReceiptJournal.decode(priorRaw, ownerId) ?: run {
                        outcome = PracticeJournalWrite.MALFORMED
                        return@edit // preserve exact malformed/foreign/over-cap bytes
                    }
                val admission = prior.admit(receipt)
                outcome = when (admission.disposition) {
                    PendingPracticeAdmission.FULL -> PracticeJournalWrite.FULL
                    PendingPracticeAdmission.CONFLICT -> PracticeJournalWrite.CONFLICT
                    PendingPracticeAdmission.INVALID -> PracticeJournalWrite.INVALID
                    PendingPracticeAdmission.ADDED, PendingPracticeAdmission.EXACT_ALREADY_PENDING ->
                        PracticeJournalWrite.CONFIRMED
                }
                if (outcome != PracticeJournalWrite.CONFIRMED) return@edit
                expectedJournal = admission.journal.encode()
                if (expectedJournal != priorRaw) prefs[pendingKey] = checkNotNull(expectedJournal)
                check(admits(prefs))
                caller.ensureActive()
            }
            if (outcome != PracticeJournalWrite.CONFIRMED) return@withLock outcome
            val confirmed = store.data.first()
            if (committed[pendingKey] == expectedJournal && confirmed[pendingKey] == expectedJournal &&
                admits(confirmed)) PracticeJournalWrite.CONFIRMED else PracticeJournalWrite.UNCONFIRMED
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            PracticeJournalWrite.UNCONFIRMED
        }
    }

    /** Projects only positively admitted receipts, retaining all other exact rows. */
    internal suspend fun replayPendingPracticeReceipts(
        owner: PracticeOwnership,
        current: () -> Boolean,
    ): PracticeJournalWrite = savedRowsTransitionFence.withLock {
        val key = milestoneKey(owner)
        val pendingKey = pendingMilestoneJournalKey(owner)
        val ownerId = owner.learner.profileId
        fun admits(prefs: Preferences): Boolean =
            resolveWordGameLaunchSettings(prefs)?.owner == owner && !practiceRestoreUnconfirmed &&
                owner.kind == ProfileKind.ADULT && mutablePracticePresentation.value.allows(owner) && current()
        var outcome = PracticeJournalWrite.HELD
        var expectedMilestone: String? = null
        var expectedJournal: String? = null
        try {
            val caller = currentCoroutineContext()
            val committed = store.edit { prefs ->
                caller.ensureActive()
                if (!admits(prefs)) return@edit
                val rawJournal = prefs[pendingKey]
                val raw = prefs[key]
                expectedMilestone = raw
                expectedJournal = rawJournal
                if (rawJournal != null) {
                    val journal = PendingPracticeReceiptJournal.decode(rawJournal, ownerId) ?: run {
                        outcome = PracticeJournalWrite.MALFORMED
                        return@edit
                    }
                    if (journal.pending.isEmpty()) {
                        prefs.remove(pendingKey)
                        expectedJournal = null
                    } else {
                        val launch = resolveWordGameLaunchSettings(prefs) ?: return@edit
                        val now = System.currentTimeMillis()
                        val today = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                        val prior = if (raw == null) PracticeMilestones.empty(today, launch.dailyGoal)
                            else PracticeMilestones.decode(raw) ?: run {
                                outcome = PracticeJournalWrite.MALFORMED
                                return@edit // leave both raw values intact
                            }
                        val (next, retained) = journal.replayOnto(
                            prior, launch.dailyGoal, persistConfirmed = true, observedDay = today, observedAtMs = now,
                        )
                        if (next != prior) {
                            expectedMilestone = next.encode()
                            // Never consume journal rows if the projected state
                            // cannot be represented by the actual persisted codec.
                            check(PracticeMilestones.decode(checkNotNull(expectedMilestone)) == next)
                            prefs[key] = checkNotNull(expectedMilestone)
                        }
                        expectedJournal = retained.takeUnless { it.pending.isEmpty() }?.encode()
                        if (expectedJournal != rawJournal) {
                            if (expectedJournal == null) prefs.remove(pendingKey)
                            else prefs[pendingKey] = checkNotNull(expectedJournal)
                        }
                    }
                }
                check(admits(prefs))
                caller.ensureActive()
                outcome = PracticeJournalWrite.CONFIRMED
            }
            if (outcome != PracticeJournalWrite.CONFIRMED) return@withLock outcome
            val confirmed = store.data.first()
            if (committed[key] == expectedMilestone && confirmed[key] == expectedMilestone &&
                committed[pendingKey] == expectedJournal && confirmed[pendingKey] == expectedJournal &&
                admits(confirmed)) PracticeJournalWrite.CONFIRMED else PracticeJournalWrite.UNCONFIRMED
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            PracticeJournalWrite.UNCONFIRMED
        }
    }

    // Called only after the matching mounted Room grade has committed and been read back.
    // A benefit failure must never replay or roll back the grade. Confirmation here is
    // for the exact journal/projection transaction, never another grade or grant.
    internal suspend fun recordCompletedItem(
        owner: PracticeOwnership, origin: DictionaryStudyOrigin?, id: Long,
        unaided: Boolean, dayKey: String, current: () -> Boolean,
    ): PracticeJournalWrite = savedRowsTransitionFence.withLock {
        val key = milestoneKey(owner)
        val pendingKey = pendingMilestoneJournalKey(owner)
        val ownerId = owner.learner.profileId
        fun admits(prefs: Preferences): Boolean =
            resolveWordGameLaunchSettings(prefs)?.owner == owner && !practiceRestoreUnconfirmed &&
                owner.kind == ProfileKind.ADULT && mutablePracticePresentation.value.allows(owner) &&
                (origin == null || admittedDictionaryStudyOrigin(prefs) == origin) && current()
        var outcome = PracticeJournalWrite.HELD
        var expectedMilestone: String? = null
        var expectedJournal: String? = null
        try {
            val caller = currentCoroutineContext()
            val committed = store.edit { prefs ->
                caller.ensureActive()
                val launch = resolveWordGameLaunchSettings(prefs) ?: return@edit
                val now = System.currentTimeMillis()
                val today = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                if (today.toString() != dayKey || !admits(prefs)) return@edit
                val receipt = QualifiedPracticeReceipt(
                    receiptId = "wg_${dayKey}_${id}_${if (unaided) 1 else 0}",
                    activityKind = QualifiedPracticeActivity.WORD_GAME,
                    ownerId = ownerId,
                    itemId = id,
                    unaided = unaided,
                    completedAtEpochMs = now,
                    localDayKey = dayKey,
                    isoWeekKey = QualifiedPracticeReceipt.isoWeekKeyOf(today),
                    verifiedDurable = true,
                )
                val priorRaw = prefs[pendingKey]
                val priorJournal = if (priorRaw == null) PendingPracticeReceiptJournal(ownerId)
                    else PendingPracticeReceiptJournal.decode(priorRaw, ownerId) ?: run {
                        outcome = PracticeJournalWrite.MALFORMED
                        return@edit
                    }
                val raw = prefs[key]
                expectedMilestone = raw
                val prior = if (raw == null) PracticeMilestones.empty(today, launch.dailyGoal)
                    else PracticeMilestones.decode(raw)
                if (prior != null && priorJournal.skipsNewWordGameBenefit(
                        receipt, prior, launch.dailyGoal, today, now,
                    )) {
                    // This newly produced optional benefit cannot change the
                    // current day's distinct-item projection. Do not admit it,
                    // claim it was applied, or modify any unresolved journal row.
                    outcome = PracticeJournalWrite.HELD
                    return@edit
                }
                val admission = priorJournal.admit(receipt)
                outcome = when (admission.disposition) {
                    PendingPracticeAdmission.FULL -> PracticeJournalWrite.FULL
                    PendingPracticeAdmission.CONFLICT -> PracticeJournalWrite.CONFLICT
                    PendingPracticeAdmission.INVALID -> PracticeJournalWrite.INVALID
                    PendingPracticeAdmission.ADDED, PendingPracticeAdmission.EXACT_ALREADY_PENDING ->
                        PracticeJournalWrite.CONFIRMED
                }
                if (outcome != PracticeJournalWrite.CONFIRMED) return@edit
                val journal = admission.journal
                if (prior == null) {
                    // An exact admitted receipt can remain pending even if the
                    // existing milestone is unreadable; never replace that value.
                    expectedJournal = journal.encode()
                } else {
                    val (next, retained) = journal.replayOnto(
                        prior, launch.dailyGoal, persistConfirmed = true, observedDay = today, observedAtMs = now,
                    )
                    if (next != prior) {
                        val encoded = next.encode()
                        if (PracticeMilestones.decode(encoded) == next) {
                            expectedMilestone = encoded
                            prefs[key] = encoded
                            expectedJournal = retained.takeUnless { it.pending.isEmpty() }?.encode()
                        } else {
                            // No representable positive projection: keep every
                            // admitted receipt, including the newly added one.
                            expectedJournal = journal.encode()
                        }
                    } else {
                        expectedJournal = retained.takeUnless { it.pending.isEmpty() }?.encode()
                    }
                }
                if (expectedJournal != priorRaw) {
                    if (expectedJournal == null) prefs.remove(pendingKey)
                    else prefs[pendingKey] = checkNotNull(expectedJournal)
                }
                check(admits(prefs))
                caller.ensureActive()
            }
            if (outcome != PracticeJournalWrite.CONFIRMED) return@withLock outcome
            val confirmed = store.data.first()
            if (committed[key] == expectedMilestone && confirmed[key] == expectedMilestone &&
                committed[pendingKey] == expectedJournal && confirmed[pendingKey] == expectedJournal &&
                admits(confirmed)) PracticeJournalWrite.CONFIRMED else PracticeJournalWrite.UNCONFIRMED
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            PracticeJournalWrite.UNCONFIRMED
        }
    }

    internal suspend fun acceptPracticeGoal(
        launch: WordGameLaunchSettings, origin: DictionaryStudyOrigin?, shown: PracticeMilestones,
        target: Int, current: () -> Boolean,
    ) = savedRowsTransitionFence.withLock {
        val owner = launch.owner
        store.edit { prefs ->
            if (practiceRestoreUnconfirmed || resolveWordGameLaunchSettings(prefs) != launch ||
                !mutablePracticePresentation.value.allows(owner) || owner.kind != ProfileKind.ADULT ||
                (origin != null && admittedDictionaryStudyOrigin(prefs) != origin) ||
                prefs[milestoneKey(owner)] != shown.encode() ||
                shown.suggestion(java.time.LocalDate.now(), launch.dailyGoal) != target || !current()
            ) return@edit
            val id = owner.learner.profileId
            prefs[dailyGoalKeyFor(id)] = target
            if (id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[dailyGoalKey] = target
            prefs[milestoneKey(owner)] = shown.copy(goal = target, previous = emptyList()).encode()
        }
        Unit
    }

    val adFreeUntilEpochMs: Flow<Long> = store.data.map { prefs ->
        val owner = admittedGeneralLearningOwner(prefs)
        val local = owner?.let { prefs[milestoneKey(it)] }?.let(PracticeMilestones::decode)
        val activeLocalUntil = local?.takeIf { it.isGrantActive(System.currentTimeMillis()) }?.untilMs ?: 0L
        maxOf(prefs[adFreeUntilEpochMsKey] ?: 0L, activeLocalUntil)
    }
    val adsRemovedEffective: Flow<Boolean> = kotlinx.coroutines.flow.combine(
        studyPlan.map { it != StudyPlan.FREE },
        store.data.map { it[adsRemovedKey] ?: false },
        adFreeUntilEpochMs,
        kotlinx.coroutines.flow.flow {
            while (true) {
                emit(System.currentTimeMillis())
                kotlinx.coroutines.delay(10_000L)
            }
        },
    ) { plus, permanent, expiry, now ->
        plus || permanent || now < expiry
    }

    private fun usageKey(allowance: StudyAllowance): Preferences.Key<Int> = when (allowance) {
        StudyAllowance.SENTENCES -> studyUsageSentencesKey
        StudyAllowance.TRANSLATIONS -> studyUsageTranslationsKey
    }

    private fun computeRemaining(prefs: Preferences, allowance: StudyAllowance, todayEpoch: Long): Int {
        if (plan(prefs).includesPlus) return Int.MAX_VALUE
        if (prefs[studyUsageDayKey] != todayEpoch) return allowance.dailyBaseLimit
        val used = prefs[usageKey(allowance)] ?: 0
        return (allowance.dailyBaseLimit - used).coerceAtLeast(0)
    }

    fun remainingAllowanceFlow(
        allowance: StudyAllowance,
        todayEpochProvider: () -> Long = { java.time.LocalDate.now().toEpochDay() },
    ): Flow<Int> = kotlinx.coroutines.flow.combine(
        store.data,
        kotlinx.coroutines.flow.flow {
            while (true) {
                emit(todayEpochProvider())
                kotlinx.coroutines.delay(60_000L)
            }
        },
    ) { prefs, today ->
        computeRemaining(prefs, allowance, today)
    }

    suspend fun remainingAllowance(
        allowance: StudyAllowance,
        todayEpoch: Long = java.time.LocalDate.now().toEpochDay(),
    ): Int = computeRemaining(store.data.first(), allowance, todayEpoch)

    suspend fun consumeAllowance(
        allowance: StudyAllowance,
        count: Int = 1,
        todayEpoch: Long = java.time.LocalDate.now().toEpochDay(),
    ): Boolean {
        if (count <= 0) return false
        var consumed = false
        store.edit { prefs ->
            if (plan(prefs).includesPlus) {
                consumed = true
                return@edit
            }
            if (prefs[studyUsageDayKey] != todayEpoch) {
                prefs[studyUsageDayKey] = todayEpoch
                prefs[studyUsageSentencesKey] = 0
                prefs[studyUsageTranslationsKey] = 0
            }
            val available = computeRemaining(prefs, allowance, todayEpoch)
            if (count <= available) {
                val key = usageKey(allowance)
                prefs[key] = (prefs[key] ?: 0) + count
                consumed = true
            }
        }
        return consumed
    }

    /**
     * Installation allowance policy stays unchanged. Owner/visit checks occur
     * inside the actual committed Preferences transform before any reset or
     * debit. A debit already admitted may finish after departure; no refund or
     * retry is inferred from cancellation/uncertain commit.
     */
    internal suspend fun consumeReaderTranslationForOrigin(
        visit: ReaderSentenceVisit,
        attempt: ReaderSentenceVisit.Attempt,
        todayEpoch: Long = java.time.LocalDate.now().toEpochDay(),
        enforceQuota: Boolean = true,
    ): ReaderTranslationAllowance = savedRowsTransitionFence.withLock {
        val caller = currentCoroutineContext()
        val expected = visit.origin
        if (practiceRestoreUnconfirmed || expected.owner.settingsIdentity !== practiceSettingsIdentity ||
            expected.owner.learner.epoch == unavailableRestoreEpoch
        ) return@withLock ReaderTranslationAllowance.STALE
        if (visit.isUnconfirmed()) return@withLock ReaderTranslationAllowance.UNCONFIRMED
        var outcome = ReaderTranslationAllowance.STALE
        try {
            store.edit { prefs ->
                caller.ensureActive()
                if (admittedDictionaryStudyOrigin(prefs) != expected ||
                    mutablePracticePresentation.value !== visit.frame || !visit.frame.allows(expected.owner)
                ) return@edit
                visit.admit(attempt) {
                    caller.ensureActive()
                    if (!enforceQuota || plan(prefs).includesPlus) {
                        outcome = ReaderTranslationAllowance.ADMITTED
                    } else {
                        if (prefs[studyUsageDayKey] != todayEpoch) {
                            prefs[studyUsageDayKey] = todayEpoch
                            prefs[studyUsageSentencesKey] = 0
                            prefs[studyUsageTranslationsKey] = 0
                        }
                        val allowance = StudyAllowance.TRANSLATIONS
                        if (computeRemaining(prefs, allowance, todayEpoch) >= 1) {
                            val key = usageKey(allowance)
                            prefs[key] = (prefs[key] ?: 0) + 1
                            outcome = ReaderTranslationAllowance.ADMITTED
                        } else outcome = ReaderTranslationAllowance.LIMIT
                    }
                }
            }
            outcome
        } catch (cancelled: CancellationException) {
            // The original admitted edit may have committed. This latch occurs
            // before the Settings fence releases to any later token attempt.
            visit.markUnconfirmed(attempt)
            throw cancelled
        } catch (_: Exception) {
            visit.markUnconfirmed(attempt)
            ReaderTranslationAllowance.UNCONFIRMED
        }
    }

    /** Neutral failure admission belongs to the current visit, not the superseded token. */
    internal suspend fun withCurrentReaderSentenceUnconfirmed(
        visit: ReaderSentenceVisit,
        action: () -> Unit,
    ): Boolean {
        var published = false
        withCurrentDictionaryStudyOrigin(visit.origin) {
            if (mutablePracticePresentation.value === visit.frame && visit.frame.allows(visit.origin.owner)) {
                published = visit.publishUnconfirmed(action)
            }
        }
        return published
    }

    /** Final synchronous presentation/navigation only; no reentrant Settings or I/O. */
    internal suspend fun withCurrentReaderSentence(
        visit: ReaderSentenceVisit,
        attempt: ReaderSentenceVisit.Attempt? = null,
        action: () -> Unit,
    ): Boolean {
        var published = false
        withCurrentDictionaryStudyOrigin(visit.origin) {
            if (mutablePracticePresentation.value === visit.frame && visit.frame.allows(visit.origin.owner)) {
                published = visit.publish(attempt, action)
            }
        }
        return published
    }

    private fun resolveSentenceCheckAccess(prefs: Preferences, frame: PracticePresentation): SentenceCheckAccess? {
        val owner = admittedGeneralLearningOwner(prefs) ?: return null
        if (!frame.allows(owner)) return null
        return SentenceCheckAccess(owner, plan(prefs), prefs[paidWritingPlanEpochKey].orEmpty(), frame)
    }

    internal val sentenceCheckAccess: Flow<SentenceCheckAccess?> = store.data
        .combine(practicePresentation) { prefs, frame ->
            runCatching { resolveSentenceCheckAccess(prefs, frame) }.getOrNull()
        }.combine(paidWritingPlanUnconfirmed) { access, unconfirmed ->
            access?.takeUnless { unconfirmed || paidWritingPlanUnconfirmed.value ||
                it.frame !== practicePresentation.value }
        }.catch { failure -> if (failure is IOException) emit(null) else throw failure }
        .distinctUntilChanged()

    private fun permitsSentenceCheckAccess(expected: SentenceCheckAccess): Boolean =
        !paidWritingPlanUnconfirmed.value && !practiceRestoreUnconfirmed &&
            expected.owner.settingsIdentity === practiceSettingsIdentity &&
            expected.owner.learner.epoch != unavailableRestoreEpoch &&
            expected.frame === mutablePracticePresentation.value && expected.frame.allows(expected.owner)

    /**
     * Charge only a complete current advisory result. Unlimited Android remains
     * a read-only admission, not a Preferences write or allowance counter tick.
     * If an admitted debit loses its acknowledgement, never replay it.
     */
    internal suspend fun consumeSentenceCheckForOwner(
        visit: SentenceCheckVisit,
        attempt: SentenceCheckVisit.Attempt,
        count: Int,
        resultsCount: Int,
        todayEpoch: Long = java.time.LocalDate.now().toEpochDay(),
        enforceQuota: Boolean = !StudyAccessPolicy.isStudyUnlimited,
    ): SentenceCheckAllowance = savedRowsTransitionFence.withLock {
        val expected = visit.access
        val caller = currentCoroutineContext()
        if (visit.unconfirmed.value) return@withLock SentenceCheckAllowance.UNCONFIRMED
        if (count !in 1..4000 || count != resultsCount || !permitsSentenceCheckAccess(expected) ||
            !visit.isCurrent(attempt) || !SentenceCheck.withinBudget(attempt.draft) ||
            SentenceCheck.sentences(attempt.draft).size != count) return@withLock SentenceCheckAllowance.STALE
        var outcome = SentenceCheckAllowance.STALE
        try {
            if (!enforceQuota || expected.plan.includesPlus) {
                val prefs = store.data.first()
                caller.ensureActive()
                if (permitsSentenceCheckAccess(expected) &&
                    resolveSentenceCheckAccess(prefs, expected.frame) == expected) {
                    visit.admit(attempt) { outcome = SentenceCheckAllowance.ADMITTED }
                }
            } else {
                store.edit { prefs ->
                    caller.ensureActive()
                    if (!permitsSentenceCheckAccess(expected) ||
                        resolveSentenceCheckAccess(prefs, expected.frame) != expected) return@edit
                    visit.admit(attempt) {
                        caller.ensureActive()
                        val allowance = StudyAllowance.SENTENCES
                        if (computeRemaining(prefs, allowance, todayEpoch) < count) {
                            outcome = SentenceCheckAllowance.LIMIT
                        } else {
                            attempt.debitStarted = true
                            if (prefs[studyUsageDayKey] != todayEpoch) {
                                prefs[studyUsageDayKey] = todayEpoch
                                prefs[studyUsageSentencesKey] = 0
                                prefs[studyUsageTranslationsKey] = 0
                            }
                            val key = usageKey(allowance)
                            prefs[key] = (prefs[key] ?: 0) + count
                            outcome = SentenceCheckAllowance.ADMITTED
                        }
                    }
                }
            }
            caller.ensureActive()
            if (outcome == SentenceCheckAllowance.ADMITTED && !visit.confirmAdmitted(attempt))
                SentenceCheckAllowance.STALE else outcome
        } catch (cancelled: CancellationException) {
            visit.markUnconfirmed(attempt)
            throw cancelled
        } catch (_: Exception) {
            if (visit.markUnconfirmed(attempt)) SentenceCheckAllowance.UNCONFIRMED else SentenceCheckAllowance.STALE
        }
    }

    /** Final current owner + exact draft generation publication, no quota mutation. */
    internal suspend fun withCurrentSentenceCheckVisit(
        visit: SentenceCheckVisit,
        attempt: SentenceCheckVisit.Attempt,
        requireConfirmed: Boolean = false,
        action: () -> Unit,
    ): Boolean = savedRowsTransitionFence.withLock {
        val expected = visit.access
        if (!permitsSentenceCheckAccess(expected)) return@withLock false
        val current = try {
            resolveSentenceCheckAccess(store.data.first(), expected.frame)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { return@withLock false }
        if (!permitsSentenceCheckAccess(expected) || current != expected) return@withLock false
        currentCoroutineContext().ensureActive()
        visit.publish(attempt, requireConfirmed, action)
    }

    val referralCode: Flow<String> = store.data.map { prefs -> prefs[referralCodeKey].orEmpty() }
    val referredByCode: Flow<String> = store.data.map { prefs -> prefs[referredByCodeKey].orEmpty() }
    val referralPromptCount: Flow<Int> = store.data.map { prefs -> prefs[referralPromptCountKey] ?: 0 }
    val syncCode: Flow<String> = store.data.map { prefs -> prefs[syncCodeKey].orEmpty() }
    val linkedBuddyCode: Flow<String> = store.data.map { prefs -> prefs[linkedBuddyCodeKey].orEmpty() }
    val sprinterExamTag: Flow<String> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val scoped = prefs[sprinterExamTagKeyFor(profile.id)]
        val fallback = if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[sprinterExamTagKey] else null
        scoped ?: fallback ?: ""
    }
    val sprinterTargetEpochDay: Flow<Long> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val scoped = prefs[sprinterTargetEpochDayKeyFor(profile.id)]
        val fallback = if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[sprinterTargetEpochDayKey] else null
        scoped ?: fallback ?: 0L
    }
    private fun resolveSprinterPlan(prefs: Preferences, frame: PracticePresentation): SprinterPlanSnapshot? {
        val owner = admittedGeneralLearningOwner(prefs) ?: return null
        if (!frame.allows(owner) || !(StudyAccessPolicy.isStudyUnlimited || plan(prefs).includesPlus)) return null
        val id = owner.learner.profileId
        val scopedTag = prefs[sprinterExamTagKeyFor(id)]
        val scopedDay = prefs[sprinterTargetEpochDayKeyFor(id)]
        val legacyTag = if (id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[sprinterExamTagKey] else null
        val legacyDay = if (id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[sprinterTargetEpochDayKey] else null
        // Never combine half a scoped pair with half an unrelated legacy pair.
        val tag = if (scopedTag != null || scopedDay != null) scopedTag else legacyTag
        val day = if (scopedTag != null || scopedDay != null) scopedDay else legacyDay
        val value = when {
            tag == null && day == null -> null
            tag.isNullOrBlank() || day == null || day <= 0L -> return null
            else -> SprinterPlanValue(tag, day)
        }
        return SprinterPlanSnapshot(owner, frame, value, scopedTag, scopedDay, legacyTag, legacyDay)
    }

    internal val sprinterPlan: Flow<SprinterPlanSnapshot?> = store.data
        .combine(practicePresentation) { prefs, frame ->
            runCatching { resolveSprinterPlan(prefs, frame)?.takeIf { frame === practicePresentation.value } }.getOrNull()
        }
        .catch { error -> if (error is IOException) emit(null) else throw error }
        .distinctUntilChanged()

    /** Only an exact current plan preimage and mounted visit may change the pair.
     * Read back the actual durable pair; no inferred owner or silent retry. */
    internal suspend fun updateSprinterPlan(
        expected: SprinterPlanSnapshot,
        requested: SprinterPlanValue?,
        admit: () -> Boolean,
    ): Boolean = savedRowsTransitionFence.withLock {
        val owner = expected.owner
        val frame = expected.frame
        val id = owner.learner.profileId
        fun current(): Boolean = !practiceRestoreUnconfirmed &&
            owner.settingsIdentity === practiceSettingsIdentity &&
            owner.learner.epoch != unavailableRestoreEpoch &&
            mutablePracticePresentation.value === frame && frame.allows(owner) && admit()
        if (!current() || (requested != null &&
            (requested.examTag != sprinterExamForMode(owner.mode) || requested.targetEpochDay <= 0L))
        ) return@withLock false
        try {
            val caller = currentCoroutineContext()
            var admitted = false
            val committed = store.edit { prefs ->
                caller.ensureActive()
                if (!current() || resolveSprinterPlan(prefs, frame) != expected) return@edit
                val tagKey = sprinterExamTagKeyFor(id)
                val dayKey = sprinterTargetEpochDayKeyFor(id)
                if (requested == null) {
                    prefs.remove(tagKey)
                    prefs.remove(dayKey)
                    if (id == LearnerProfile.DEFAULT_PROFILE_ID) {
                        prefs.remove(sprinterExamTagKey)
                        prefs.remove(sprinterTargetEpochDayKey)
                    }
                } else {
                    prefs[tagKey] = requested.examTag
                    prefs[dayKey] = requested.targetEpochDay
                    if (id == LearnerProfile.DEFAULT_PROFILE_ID) {
                        prefs[sprinterExamTagKey] = requested.examTag
                        prefs[sprinterTargetEpochDayKey] = requested.targetEpochDay
                    }
                }
                admitted = true
                caller.ensureActive()
            }
            if (!admitted || !current()) return@withLock false
            val after = resolveSprinterPlan(committed, frame)
            val confirmed = resolveSprinterPlan(store.data.first(), frame)
            currentCoroutineContext().ensureActive()
            current() && after != null && confirmed == after && after.owner == owner && after.value == requested
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    val analyticsOptIn: Flow<Boolean> = store.data.map { prefs -> prefs[analyticsOptInKey] ?: false }
    val trialStartEpochMs: Flow<Long> = store.data.map { prefs -> prefs[trialStartEpochMsKey] ?: 0L }
    private fun resolveIfThenPlan(prefs: Preferences, id: String): String =
        prefs[ifThenPlanKeyFor(id)] ?: (if (id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[ifThenPlanKey] else null) ?: ""

    val ifThenPlan: Flow<String> = store.data.map { prefs ->
        resolveIfThenPlan(prefs, resolveActiveProfile(prefs).id)
    }
    
    // WS-10 Immersion Mode & Today Recipe properties
    private val immersionLevelKey = stringPreferencesKey("immersion_level_v2")
    private fun resolveImmersionLevel(prefs: Preferences, id: String): String =
        prefs[immersionLevelKeyFor(id)] ?: (if (id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[immersionLevelKey] else null) ?: "SUPPORT"

    val immersionLevel: Flow<String> = store.data.map { prefs ->
        resolveImmersionLevel(prefs, resolveActiveProfile(prefs).id)
    }

    private fun resolveLearnerPreferences(prefs: Preferences, frame: PracticePresentation): LearnerPreferencesSnapshot? {
        val owner = admittedGeneralLearningOwner(prefs) ?: return null
        if (!frame.allows(owner)) return null
        val id = owner.learner.profileId
        return LearnerPreferencesSnapshot(owner, frame, resolveWeeklyGoalDays(prefs, id),
            resolveIfThenPlan(prefs, id), resolveImmersionLevel(prefs, id))
    }

    internal val learnerPreferences: Flow<LearnerPreferencesSnapshot?> = store.data
        .combine(practicePresentation) { prefs, frame ->
            runCatching { resolveLearnerPreferences(prefs, frame) }.getOrNull()
        }
        .catch { error -> if (error is IOException) emit(null) else throw error }
        .distinctUntilChanged()

    /** Settings-local write only. The mounted visit admits the exact frozen learner,
     * and the transition fence spans the DataStore transform and acknowledgement. */
    internal suspend fun updateLearnerPreference(
        expected: LearnerPreferencesSnapshot,
        change: LearnerPreferenceChange,
        admit: () -> Boolean,
    ): Boolean = savedRowsTransitionFence.withLock {
        val owner = expected.owner
        val frame = expected.frame
        val id = owner.learner.profileId
        fun current(): Boolean = !practiceRestoreUnconfirmed &&
            owner.settingsIdentity === practiceSettingsIdentity &&
            owner.learner.epoch != unavailableRestoreEpoch &&
            mutablePracticePresentation.value === frame && frame.allows(owner) && admit()
        if (!current()) return@withLock false
        val requestedPlan = (change as? LearnerPreferenceChange.IfThenPlan)?.plan?.trim()?.take(120)
        val requestedDays = (change as? LearnerPreferenceChange.WeeklyDays)?.days?.coerceIn(1, 7)
        fun matchesChange(snapshot: LearnerPreferencesSnapshot): Boolean = when (change) {
            is LearnerPreferenceChange.WeeklyDays -> snapshot.weeklyDays == requestedDays
            is LearnerPreferenceChange.IfThenPlan -> snapshot.ifThenPlan == requestedPlan
            is LearnerPreferenceChange.Immersion -> snapshot.immersionLevel == change.level
        }
        try {
            currentCoroutineContext().ensureActive()
            var admitted = false
            val committed = store.edit { prefs ->
                val before = resolveLearnerPreferences(prefs, frame)
                if (!current() || before?.owner != owner) return@edit
                when (change) {
                    is LearnerPreferenceChange.WeeklyDays -> {
                        val days = requireNotNull(requestedDays)
                        prefs[weeklyGoalDaysKeyFor(id)] = days
                        if (id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[weeklyGoalDaysKey] = days
                    }
                    is LearnerPreferenceChange.IfThenPlan -> {
                        val plan = requireNotNull(requestedPlan)
                        val key = ifThenPlanKeyFor(id)
                        if (plan.isEmpty()) prefs.remove(key) else prefs[key] = plan
                        if (id == LearnerProfile.DEFAULT_PROFILE_ID) {
                            if (plan.isEmpty()) prefs.remove(ifThenPlanKey) else prefs[ifThenPlanKey] = plan
                        }
                    }
                    is LearnerPreferenceChange.Immersion -> {
                        prefs[immersionLevelKeyFor(id)] = change.level
                        if (id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[immersionLevelKey] = change.level
                    }
                }
                admitted = true
            }
            currentCoroutineContext().ensureActive()
            val after = resolveLearnerPreferences(committed, frame)
            admitted && current() && after != null && after.owner == owner && matchesChange(after)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }
    suspend fun setImmersionLevel(level: String) {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            prefs[immersionLevelKeyFor(profile.id)] = level
            if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[immersionLevelKey] = level
        }
    }
    val recurringMistakes: Flow<Map<String, Int>> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val raw = prefs[recurringMistakesJsonKeyFor(profile.id)]
            ?: if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[recurringMistakesJsonKey] else null
        decodeMistakeCounts(raw)
    }
    val duelLeagueOptOut: Flow<Boolean> = store.data.map { prefs -> prefs[duelLeagueOptOutKey] ?: false }

    val championshipEnrolledWeek: Flow<String> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        prefs[championshipEnrolledWeekKeyFor(profile.id)].orEmpty()
    }

    suspend fun setChampionshipEnrolledWeek(weekKey: String) {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            prefs[championshipEnrolledWeekKeyFor(profile.id)] = weekKey
        }
    }

    suspend fun getOrCreateDuelSessionSecret(): String {
        val existing = store.data.first()[duelSessionSecretKey]
        if (!existing.isNullOrBlank()) return existing
        val bytes = ByteArray(32)
        SECURE_RANDOM.nextBytes(bytes)
        val fresh = bytes.joinToString("") { "%02x".format(it) }
        store.edit { prefs ->
            if (prefs[duelSessionSecretKey].isNullOrBlank()) prefs[duelSessionSecretKey] = fresh
        }
        return store.data.first()[duelSessionSecretKey] ?: fresh
    }

    suspend fun setDuelLeagueOptOut(optOut: Boolean) {
        store.edit { it[duelLeagueOptOutKey] = optOut }
    }

    suspend fun getCachedRemoteConfig(): Pair<String, Long> {
        val prefs = store.data.first()
        return (prefs[remoteConfigCacheJsonKey].orEmpty()) to (prefs[remoteConfigFetchedAtMsKey] ?: 0L)
    }

    suspend fun saveCachedRemoteConfig(json: String, fetchedAtMs: Long) {
        store.edit {
            it[remoteConfigCacheJsonKey] = json
            it[remoteConfigFetchedAtMsKey] = fetchedAtMs
        }
    }

    suspend fun getLastSyncedBuddySignature(): String = store.data.first()[lastSyncedBuddySigKey].orEmpty()

    suspend fun setLastSyncedBuddySignature(sig: String) {
        store.edit { it[lastSyncedBuddySigKey] = sig }
    }

    suspend fun setWeeklyGoalDays(days: Int) {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            val clamped = days.coerceIn(1, 7)
            prefs[weeklyGoalDaysKeyFor(profile.id)] = clamped
            if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[weeklyGoalDaysKey] = clamped
        }
    }
    suspend fun setRoutineAnchor(anchor: String) { savedRowsTransitionFence.withLock {
        store.edit { it[routineAnchorKey] = anchor; rotateAmbientReminder(it) }
    } }
    suspend fun setNotificationsEnabled(enabled: Boolean) { savedRowsTransitionFence.withLock {
        store.edit { it[notificationsEnabledKey] = enabled; rotateAmbientReminder(it) }
    } }
    suspend fun setNotificationCadence(cadence: String, ignoredCount: Int) {
        savedRowsTransitionFence.withLock {
            store.edit {
                it[notificationCadenceKey] = cadence
                it[ignoredNotificationCountKey] = ignoredCount
                rotateAmbientReminder(it)
            }
        }
    }
    suspend fun setLockScreenPrivate(priv: Boolean) { savedRowsTransitionFence.withLock {
        store.edit { it[lockScreenPrivateKey] = priv; rotateAmbientReminder(it) }
    } }
    suspend fun setAutoLearnAllLookups(all: Boolean) { store.edit { it[autoLearnAllLookupsKey] = all } }
    suspend fun setAiMemoryEnabled(enabled: Boolean) { store.edit { it[aiMemoryEnabledKey] = enabled } }
    suspend fun setLearnerGoalTag(goal: String) {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            prefs[learnerGoalTagKeyFor(profile.id)] = goal
            if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[learnerGoalTagKey] = goal
        }
    }
    suspend fun updatePurchases(subscription: StudyPlan?, lifetimeAdsRemoved: Boolean?): Unit =
        savedRowsTransitionFence.withLock {
            // Billing's refresh mutex may be held by the caller. No SDK call, Room
            // operation, or other mutex acquisition occurs within this fence.
            val recovering = paidWritingPlanUnconfirmed.value
            if (subscription != null) paidWritingPlanUnconfirmed.value = true
            store.edit { prefs ->
                if (subscription != null) {
                    if (recovering || prefs[planKey] != subscription.name ||
                        prefs[plusActiveKey] != subscription.includesPlus) {
                        // Same committed edit retires paid -> free -> paid and
                        // legacy/canonical changes without disturbing other learners.
                        prefs[paidWritingPlanEpochKey] = UUID.randomUUID().toString()
                    }
                    prefs[planKey] = subscription.name
                    prefs[plusActiveKey] = subscription.includesPlus
                }
                if (lifetimeAdsRemoved != null) prefs[adsRemovedKey] = lifetimeAdsRemoved
            }
            // Null subscription means its store query failed: keep the existing
            // cache policy and do not clear an already unconfirmed known update.
            if (subscription != null) paidWritingPlanUnconfirmed.value = false
        }
    suspend fun setAdFreeUntilEpochMs(untilEpochMs: Long) {
        store.edit { 
            val current = it[adFreeUntilEpochMsKey] ?: 0L
            it[adFreeUntilEpochMsKey] = maxOf(current, System.currentTimeMillis(), untilEpochMs)
        }
    }
    suspend fun setReferralCode(code: String) { store.edit { it[referralCodeKey] = code } }
    suspend fun setReferredByCode(code: String) { store.edit { it[referredByCodeKey] = code } }
    suspend fun incrementReferralPromptCount(delta: Int = 1): Int {
        var next = 0
        store.edit {
            next = (it[referralPromptCountKey] ?: 0) + delta
            it[referralPromptCountKey] = next
        }
        return next
    }
    suspend fun setSyncCode(code: String) { store.edit { it[syncCodeKey] = code } }
    suspend fun setLinkedBuddyCode(code: String) { store.edit { it[linkedBuddyCodeKey] = code } }
    suspend fun setSprinterPlan(examTag: String, targetEpochDay: Long) {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            prefs[sprinterExamTagKeyFor(profile.id)] = examTag
            prefs[sprinterTargetEpochDayKeyFor(profile.id)] = targetEpochDay
            if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) {
                prefs[sprinterExamTagKey] = examTag
                prefs[sprinterTargetEpochDayKey] = targetEpochDay
            }
        }
    }
    suspend fun clearSprinterPlan() {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            prefs.remove(sprinterExamTagKeyFor(profile.id))
            prefs.remove(sprinterTargetEpochDayKeyFor(profile.id))
            if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) {
                prefs.remove(sprinterExamTagKey)
                prefs.remove(sprinterTargetEpochDayKey)
            }
        }
    }
    suspend fun setAnalyticsOptIn(optIn: Boolean) { store.edit { it[analyticsOptInKey] = optIn } }

    suspend fun recordTrialStartIfUnset(nowMs: Long = System.currentTimeMillis()): Boolean {
        var recorded = false
        store.edit { prefs ->
            if ((prefs[trialStartEpochMsKey] ?: 0L) == 0L) {
                prefs[trialStartEpochMsKey] = nowMs
                recorded = true
            }
        }
        return recorded
    }

    suspend fun setIfThenPlan(plan: String) {
        val clean = plan.trim().take(120)
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            val key = ifThenPlanKeyFor(profile.id)
            if (clean.isEmpty()) prefs.remove(key) else prefs[key] = clean
            if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) {
                if (clean.isEmpty()) prefs.remove(ifThenPlanKey) else prefs[ifThenPlanKey] = clean
            }
        }
    }

    suspend fun recordMistakeWord(headword: String) {
        val word = headword.trim().take(80)
        if (word.isEmpty()) return
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            val key = recurringMistakesJsonKeyFor(profile.id)
            val current = decodeMistakeCounts(prefs[key]).toMutableMap()
            current[word] = (current[word] ?: 0) + 1
            val trimmed = current.entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(40)
                .associate { it.key to it.value }
            prefs[key] = encodeMistakeCounts(trimmed)
        }
    }

    suspend fun clearRecurringMistakes() {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            prefs.remove(recurringMistakesJsonKeyFor(profile.id))
            if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs.remove(recurringMistakesJsonKey)
        }
    }

    /**
     * Read-only evidence for a new qualified favorite. Legacy tombstones may
     * contain bare historical IDs or canonical ID:timestamp rows. Any unknown
     * token blocks this operation; never normalize or rewrite the original raw
     * preference. Absence of a retained marker is not cross-package identity
     * proof or proof of all historical deletes (the legacy writer capped rows).
     */
    private fun admitsQualifiedFavoriteAgainstLegacyTombstones(raw: String?, entryId: Long): Boolean {
        if (entryId !in 1L..9_007_199_254_740_991L) return false
        if (raw == null) return true
        fun canonicalNonnegative(value: String): Long? {
            if (value.isEmpty() || value.length > 19 ||
                (value.length > 1 && value[0] == '0') ||
                value.any { it !in '0'..'9' }) return null
            return value.toLongOrNull()
        }
        val seen = mutableSetOf<Long>()
        for (token in raw.split(',')) {
            val parts = token.split(':')
            if (parts.size !in 1..2) return false
            val id = canonicalNonnegative(parts[0]) ?: return false
            if (id == 0L || id == entryId || !seen.add(id)) return false
            if (parts.size == 2 && canonicalNonnegative(parts[1]) == null) return false
        }
        return true
    }

    /** Do not drop historical markers merely to append one more legacy deletion. */
    private fun legacyFavoriteTombstoneCapacity(raw: String?): Boolean =
        raw == null || raw.count { it == ',' } < 499

    /**
     * Only the original still-admitted learner may append a marker after its exact
     * Room favorite deletion. The legacy raw bytes are retained; no normalization,
     * cap eviction or clear. This is not an atomic Room + Settings commit.
     */
    internal suspend fun recordOwnedLegacyFavoriteTombstone(
        expected: PracticeOwnership, origin: DictionaryStudyOrigin, entryId: Long,
    ): String? = savedRowsTransitionFence.withLock {
        if (practiceRestoreUnconfirmed ||
            expected.settingsIdentity !== practiceSettingsIdentity ||
            expected.learner.epoch == unavailableRestoreEpoch ||
            origin.owner != expected || !mutablePracticePresentation.value.allows(expected)
        ) return@withLock null
        val key = deletedFavoriteIdsKeyFor(expected.learner.profileId)
        val now = System.currentTimeMillis().takeIf { it > 0L } ?: return@withLock null
        var exact: String? = null
        store.edit { prefs ->
            if (admittedGeneralLearningOwner(prefs) != expected ||
                admittedDictionaryStudyOrigin(prefs) != origin ||
                !mutablePracticePresentation.value.allows(expected)
            ) return@edit
            val raw = prefs[key]
            if (!admitsQualifiedFavoriteAgainstLegacyTombstones(raw, entryId) ||
                !legacyFavoriteTombstoneCapacity(raw)
            ) return@edit
            val updated = if (raw == null) "$entryId:$now" else "$raw,$entryId:$now"
            prefs[key] = updated
            exact = updated
        }
        currentCoroutineContext().ensureActive()
        val appended = exact ?: return@withLock null
        val current = store.data.first()
        appended.takeIf {
            current[key] == it && admittedGeneralLearningOwner(current) == expected &&
                admittedDictionaryStudyOrigin(current) == origin &&
                mutablePracticePresentation.value.allows(expected)
        }
    }

    private fun parseTombstones(raw: String?): Map<Long, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(',').mapNotNull { part ->
            val pieces = part.trim().split(':')
            val id = pieces.getOrNull(0)?.trim()?.toLongOrNull() ?: return@mapNotNull null
            val ts = pieces.getOrNull(1)?.trim()?.toLongOrNull() ?: Long.MAX_VALUE
            id to ts
        }.toMap()
    }

    private fun encodeTombstones(map: Map<Long, Long>): String {
        val capped = map.entries.sortedBy { it.value }.takeLast(500)
        return capped.joinToString(",") { "${it.key}:${it.value}" }
    }

    suspend fun getDeletedFavoriteIds(profileId: String): Set<Long> =
        getDeletedFavoriteTombstones(profileId).keys

    suspend fun getDeletedFavoriteTombstones(profileId: String): Map<Long, Long> {
        val raw = store.data.first()[deletedFavoriteIdsKeyFor(profileId)] ?: return emptyMap()
        return parseTombstones(raw)
    }

    suspend fun recordDeletedFavoriteId(profileId: String, entryId: Long, nowMs: Long = System.currentTimeMillis()) {
        store.edit { prefs ->
            val key = deletedFavoriteIdsKeyFor(profileId)
            val map = parseTombstones(prefs[key]).toMutableMap()
            map[entryId] = nowMs
            prefs[key] = encodeTombstones(map)
        }
    }

    suspend fun clearDeletedFavoriteId(profileId: String, entryId: Long) {
        store.edit { prefs ->
            val key = deletedFavoriteIdsKeyFor(profileId)
            val map = parseTombstones(prefs[key]).toMutableMap()
            if (map.remove(entryId) != null) {
                if (map.isEmpty()) prefs.remove(key) else prefs[key] = encodeTombstones(map)
            }
        }
    }

    suspend fun mergeDeletedFavoriteIds(profileId: String, ids: Collection<Long>): Set<Long> =
        mergeDeletedFavoriteTombstones(profileId, ids.associateWith { Long.MAX_VALUE }).keys

    suspend fun mergeDeletedFavoriteTombstones(profileId: String, incoming: Map<Long, Long>): Map<Long, Long> {
        var merged: Map<Long, Long> = emptyMap()
        store.edit { prefs ->
            val key = deletedFavoriteIdsKeyFor(profileId)
            val combined = parseTombstones(prefs[key]).toMutableMap()
            for ((id, ts) in incoming) {
                combined[id] = maxOf(combined[id] ?: 0L, ts)
            }
            if (combined.isEmpty()) prefs.remove(key) else prefs[key] = encodeTombstones(combined)
            merged = combined
        }
        return merged
    }

    val mode: Flow<DictionaryMode> = store.data.map { prefs ->
        prefs[modeKey]?.let { runCatching { DictionaryMode.valueOf(it) }.getOrNull() } ?: DictionaryMode.TJ_RU
    }

    /**
     * Per-profile language pair used by the learning features (word game, flashcards, placement test).
     * Separate from [mode], so each learner on the device can study with Russian or English independently.
     */
    val studyMode: Flow<DictionaryMode> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val scoped = prefs[studyModeKeyFor(profile.id)]
        val raw = if (scoped == null && profile.id == LearnerProfile.DEFAULT_PROFILE_ID) {
            prefs[studyModeKey]
        } else {
            scoped
        }
        resolveStudyMode(raw, prefs[modeKey])
    }

    val theme: Flow<ThemeSetting> = store.data.map { prefs ->
        prefs[themeKey]?.let { runCatching { ThemeSetting.valueOf(it) }.getOrNull() } ?: ThemeSetting.SYSTEM
    }

    val appLanguage: Flow<String> = store.data.map { prefs ->
        AppLanguage.resolveSupported(prefs[appLanguageKey]) ?: AppLanguage.currentActive()
    }

    val speechRate: Flow<Float> = store.data.map { prefs ->
        prefs[speechRateKey] ?: 1.0f
    }

    val fontScale: Flow<FontScaleSetting> = store.data.map { prefs ->
        prefs[fontScaleKey]?.let { runCatching { FontScaleSetting.valueOf(it) }.getOrNull() }
            ?: FontScaleSetting.MEDIUM
    }

    internal val dailyGoalSelection: Flow<Pair<SavedRowsOrigin, Int>> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val scoped = prefs[dailyGoalKeyFor(profile.id)]
        val goal = if (scoped == null && profile.id == LearnerProfile.DEFAULT_PROFILE_ID) {
            prefs[dailyGoalKey] ?: profile.kind.defaultDailyGoal
        } else {
            scoped ?: profile.kind.defaultDailyGoal
        }
        val resolvedGoal = if (goal > 0) goal else profile.kind.defaultDailyGoal
        SavedRowsOrigin(profile.id, prefs[savedRowsEpochKey].orEmpty()) to resolvedGoal
    }

    val dailyGoal: Flow<Int> = dailyGoalSelection.map { it.second }


    private fun englishPracticeResultKey(profileId: String, mode: DictionaryMode) =
        stringPreferencesKey("english_practice_result_v1_${profileId}_${mode.name}")

    fun englishPracticeResult(profileId: String, mode: DictionaryMode): Flow<String?> =
        store.data.map { prefs -> prefs[englishPracticeResultKey(profileId, mode)] }

    private fun englishPracticeDraftKey(profileId: String, mode: DictionaryMode) =
        stringPreferencesKey("english_practice_draft_v1_${profileId}_${mode.name}")

    fun englishPracticeDraft(profileId: String, mode: DictionaryMode): Flow<String?> =
        store.data.map { it[englishPracticeDraftKey(profileId, mode)] }

    // Retain callers of the old storage API, but never let their edits look like our plan's recovery.
    suspend fun saveEnglishPracticeDraft(profileId: String, mode: DictionaryMode, value: String): Unit =
        savedRowsTransitionFence.withLock {
            store.edit { prefs ->
                if (mode.partner == Language.ENGLISH &&
                    resolveActiveProfile(prefs).let { it.id == profileId && resolveStudyMode(prefs, it) == mode }) {
                    englishPracticeRevision = Any()
                    prefs[englishPracticeDraftKey(profileId, mode)] = value
                }
            }
            Unit
        }

    suspend fun saveEnglishPracticeResult(profileId: String, mode: DictionaryMode, value: String): Boolean =
        savedRowsTransitionFence.withLock {
            var saved = false
            store.edit { prefs ->
                if (mode.partner == Language.ENGLISH &&
                    resolveActiveProfile(prefs).let { it.id == profileId && resolveStudyMode(prefs, it) == mode }) {
                    englishPracticeRevision = Any()
                    prefs[englishPracticeResultKey(profileId, mode)] = value
                    prefs.remove(englishPracticeDraftKey(profileId, mode))
                    saved = true
                }
            }
            saved
        }

    private fun ownedPracticePart(value: String): String =
        value.map { it.code.toString(16).padStart(4, '0') }.joinToString("")

    private fun ownedPracticeScope(prefs: Preferences, identity: PracticeOwnership): String =
        listOf(
            ownedPracticePart(identity.learner.profileId),
            identity.kind.code,
            identity.createdAtMs.toString(),
            // addProfile can materialize the built-in guest without replacing that learner.
            // A newly registered incarnation has its own token; a same-owner backup merge does not.
            if (identity.learner.profileId == LearnerProfile.DEFAULT_PROFILE_ID &&
                identity.kind == ProfileKind.ADULT && identity.createdAtMs == 0L) "default"
            else if (identity.registered) "registered" else "implicit",
            ownedPracticePart(prefs[ownedPracticeRegistrationKey(identity.learner.profileId)].orEmpty()),
            identity.mode.name,
        ).joinToString("_")

    private fun ownedPracticeDraftKey(scope: String) = stringPreferencesKey("english_practice_owned_draft_v2_$scope")
    private fun ownedPracticeReportKey(scope: String) = stringPreferencesKey("english_practice_owned_report_v2_$scope")

    private fun englishPracticeSnapshot(prefs: Preferences): EnglishPracticeSnapshot? {
        val identity = admittedPracticeOwner(prefs) ?: return null
        val id = identity.learner.profileId
        val mode = identity.mode
        val scope = ownedPracticeScope(prefs, identity)
        val english = mode.partner == Language.ENGLISH
        return EnglishPracticeSnapshot(
            identity = identity,
            draft = if (english) prefs[ownedPracticeDraftKey(scope)] else null,
            report = if (english) prefs[ownedPracticeReportKey(scope)] else null,
            storageScope = scope,
            hasLegacyData = english && (prefs[englishPracticeDraftKey(id, mode)] != null ||
                prefs[englishPracticeResultKey(id, mode)] != null),
        )
    }

    internal val englishPracticeRead: Flow<EnglishPracticeRead> = store.data
        .map { prefs ->
            val snapshot = runCatching { englishPracticeSnapshot(prefs) }.getOrNull()
            if (snapshot == null) EnglishPracticeRead.Failed else EnglishPracticeRead.Ready(snapshot)
        }
        .catch { error ->
            if (error is IOException) emit(EnglishPracticeRead.Failed) else throw error
        }
        .distinctUntilChanged()

    private fun ownedEnglishPractice(
        prefs: Preferences,
        expected: PracticeOwnership,
    ): EnglishPracticeSnapshot? {
        if (practiceRestoreUnconfirmed || expected.mode.partner != Language.ENGLISH ||
            expected.learner.epoch == unavailableRestoreEpoch) return null
        return englishPracticeSnapshot(prefs)?.takeIf { it.identity == expected }
    }

    /** Reveal retained data or acknowledge a committed result only from a fresh fenced read. */
    internal suspend fun withOwnedEnglishPractice(
        expected: PracticeOwnership,
        action: (EnglishPracticeSnapshot) -> Unit,
    ): Boolean = savedRowsTransitionFence.withLock {
        val fresh = try {
            ownedEnglishPractice(store.data.first(), expected)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return@withLock false
        currentCoroutineContext().ensureActive()
        action(fresh)
        true
    }

    /** Existing active-round API; no initial-draft replacement precondition. */
    internal suspend fun saveOwnedEnglishPracticeDraft(
        expected: PracticeOwnership,
        visit: EnglishPracticeVisit,
        mutation: EnglishPracticeVisit.Mutation,
        value: String,
        isMounted: () -> Boolean,
    ): EnglishPracticeSave = saveOwnedEnglishPracticeDraft(
        expected, visit, mutation, value, EnglishPracticeDraftExpectation.Unconditional, isMounted,
    )

    /** Same-lock and same-edit ownership and exact preimage when requested. */
    internal suspend fun saveOwnedEnglishPracticeDraft(
        expected: PracticeOwnership,
        visit: EnglishPracticeVisit,
        mutation: EnglishPracticeVisit.Mutation,
        value: String,
        expectedDraft: EnglishPracticeDraftExpectation,
        isMounted: () -> Boolean,
    ): EnglishPracticeSave = savedRowsTransitionFence.withLock {
        val caller = currentCoroutineContext()
        var edited = false
        var writtenScope: String? = null
        try {
            val committed = store.edit { prefs ->
                caller.ensureActive()
                val before = ownedEnglishPractice(prefs, expected) ?: return@edit
                if (!expectedDraft.matches(before.draft)) return@edit
                if (expectedDraft is EnglishPracticeDraftExpectation.Continuation) {
                    val plan = expectedDraft.reportPlan
                    if (!plan.confirmedForContinuation || plan.settings !== this || plan.visit !== visit ||
                        plan.attempt !== expectedDraft.priorAttempt || mutation.attempt.predecessorIdentity !== plan.attempt.identity ||
                        plan.revision !== englishPracticeRevision || plan.before.identity != expected ||
                        before.storageScope != plan.before.storageScope || before.report != plan.value) return@edit
                }
                edited = visit.editIfCurrent(mutation, isMounted) {
                    englishPracticeRevision = Any()
                    writtenScope = before.storageScope
                    prefs[ownedPracticeDraftKey(before.storageScope)] = value
                }
            }
            if (!edited) return@withLock EnglishPracticeSave.DENIED
            val fresh = ownedEnglishPractice(committed, expected)
            if (fresh != null && fresh.storageScope == writtenScope && fresh.draft == value &&
                (expectedDraft !is EnglishPracticeDraftExpectation.Continuation ||
                    fresh.report == expectedDraft.reportPlan.value)) EnglishPracticeSave.SAVED
            else EnglishPracticeSave.UNCONFIRMED
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            EnglishPracticeSave.UNCONFIRMED
        }
    }

    internal suspend fun saveOwnedEnglishPracticeReport(
        expected: PracticeOwnership,
        visit: EnglishPracticeVisit,
        mutation: EnglishPracticeVisit.Mutation,
        value: String,
        isMounted: () -> Boolean,
    ): EnglishPracticeReportOutcome = savedRowsTransitionFence.withLock {
        saveEnglishPracticeReportLocked(expected, visit, mutation, value, null, isMounted)
    }

    /** Inspect first even with a fresh UI ticket; only an exact unchanged preimage permits this explicit retry. */
    internal suspend fun retryOwnedEnglishPracticeReport(
        plan: EnglishPracticeReportPlan,
        visit: EnglishPracticeVisit,
        mutation: EnglishPracticeVisit.Mutation,
        isMounted: () -> Boolean,
    ): EnglishPracticeReportOutcome = savedRowsTransitionFence.withLock {
        val state = inspectEnglishPracticeReportLocked(plan, visit, mutation, isMounted)
        if (state != EnglishPracticeReportState.RETRYABLE) return@withLock EnglishPracticeReportOutcome(state, plan)
        saveEnglishPracticeReportLocked(plan.before.identity, visit, mutation, plan.value, plan, isMounted)
    }

    /** A read-only check plus synchronous acknowledgment under the original owner/attempt fence. */
    internal suspend fun inspectOwnedEnglishPracticeReport(
        plan: EnglishPracticeReportPlan,
        visit: EnglishPracticeVisit,
        mutation: EnglishPracticeVisit.Mutation,
        isMounted: () -> Boolean,
        onConfirmed: () -> Unit,
    ): EnglishPracticeReportState = savedRowsTransitionFence.withLock {
        val state = inspectEnglishPracticeReportLocked(plan, visit, mutation, isMounted)
        if (state == EnglishPracticeReportState.CONFIRMED &&
            ownsEnglishPracticeReportPlan(plan, visit, mutation, isMounted)
        ) {
            currentCoroutineContext().ensureActive()
            plan.confirmedForContinuation = true
            onConfirmed()
        }
        state
    }

    private fun ownsEnglishPracticeReportPlan(
        plan: EnglishPracticeReportPlan,
        visit: EnglishPracticeVisit,
        mutation: EnglishPracticeVisit.Mutation,
        isMounted: () -> Boolean,
    ): Boolean = plan.settings === this && plan.visit === visit && plan.attempt === mutation.attempt &&
        plan.revision === englishPracticeRevision && visit.admits(mutation) && isMounted()

    private suspend fun inspectEnglishPracticeReportLocked(
        plan: EnglishPracticeReportPlan,
        visit: EnglishPracticeVisit,
        mutation: EnglishPracticeVisit.Mutation,
        isMounted: () -> Boolean,
    ): EnglishPracticeReportState {
        fun stillOwns() = ownsEnglishPracticeReportPlan(plan, visit, mutation, isMounted)
        if (!stillOwns()) return EnglishPracticeReportState.BLOCKED
        val observed = try {
            ownedEnglishPractice(store.data.first(), plan.before.identity)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return EnglishPracticeReportState.UNCONFIRMED
        } ?: return EnglishPracticeReportState.BLOCKED
        if (!stillOwns() || observed.storageScope != plan.before.storageScope) return EnglishPracticeReportState.BLOCKED
        val distinguishable = plan.before.report != plan.value || plan.before.draft != null
        return when {
            observed.report == plan.value && observed.draft == null && (plan.acknowledged || distinguishable) ->
                EnglishPracticeReportState.CONFIRMED
            !distinguishable || plan.acknowledged -> EnglishPracticeReportState.BLOCKED
            observed == plan.before -> EnglishPracticeReportState.RETRYABLE
            else -> EnglishPracticeReportState.BLOCKED
        }
    }

    /** The retry preimage is compared AGAIN inside the edit, not only in the read-only check. */
    private suspend fun saveEnglishPracticeReportLocked(
        expected: PracticeOwnership,
        visit: EnglishPracticeVisit,
        mutation: EnglishPracticeVisit.Mutation,
        value: String,
        retry: EnglishPracticeReportPlan?,
        isMounted: () -> Boolean,
    ): EnglishPracticeReportOutcome {
        val caller = currentCoroutineContext()
        var prepared: EnglishPracticeReportPlan? = null
        return try {
            val committed = store.edit { prefs ->
                caller.ensureActive()
                val before = ownedEnglishPractice(prefs, expected) ?: return@edit
                if (retry != null && (before != retry.before || !ownsEnglishPracticeReportPlan(retry, visit, mutation, isMounted))) {
                    return@edit
                }
                visit.editIfCurrent(mutation, isMounted) {
                    val revision = Any()
                    englishPracticeRevision = revision
                    prepared = EnglishPracticeReportPlan(this, visit, mutation.attempt, revision, before, value)
                    prefs[ownedPracticeReportKey(before.storageScope)] = value
                    prefs.remove(ownedPracticeDraftKey(before.storageScope))
                }
            }
            val plan = prepared ?: return EnglishPracticeReportOutcome(EnglishPracticeReportState.BLOCKED)
            val fresh = ownedEnglishPractice(committed, expected)
            if (fresh != null && fresh.storageScope == plan.before.storageScope &&
                fresh.report == value && fresh.draft == null) {
                plan.acknowledged = true
                EnglishPracticeReportOutcome(EnglishPracticeReportState.CONFIRMED, plan)
            } else EnglishPracticeReportOutcome(EnglishPracticeReportState.UNCONFIRMED, plan)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            EnglishPracticeReportOutcome(EnglishPracticeReportState.UNCONFIRMED, prepared)
        }
    }

    // Keep legacy data readable for backups, but don't reuse identified diagnostic scores in training.
    private fun hasLegacyDiagnostic(prefs: Preferences, id: String, mode: DictionaryMode): Boolean =
        prefs[diagGrammarLevelKeyFor(id, mode)] != null

    val placementLevel: Flow<CefrLevel?> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val activeStudyMode = resolveStudyMode(prefs, profile)
        if (hasLegacyDiagnostic(prefs, profile.id, activeStudyMode)) return@map null
        val modeScoped = prefs[placementLevelKeyFor(profile.id, activeStudyMode)]
        val raw = when {
            modeScoped != null -> modeScoped
            hasAnyModeScopedPlacement(prefs, profile.id) -> null
            else -> prefs[placementLevelKeyFor(profile.id)]
                ?: if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[placementLevelKey] else null
        }
        raw?.let { r -> runCatching { CefrLevel.valueOf(r) }.getOrNull() }
    }

    val placementCeilingFreq: Flow<Int> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val activeStudyMode = resolveStudyMode(prefs, profile)
        if (hasLegacyDiagnostic(prefs, profile.id, activeStudyMode)) return@map 100
        val modeScoped = prefs[placementCeilingFreqKeyFor(profile.id, activeStudyMode)]
        val ceiling = when {
            modeScoped != null -> modeScoped
            hasAnyModeScopedPlacement(prefs, profile.id) -> 100
            else -> prefs[placementCeilingFreqKeyFor(profile.id)]
                ?: (if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[placementCeilingFreqKey] else null)
                ?: 100
        }
        if (ceiling in 40..100) ceiling else 100
    }

    val placementBaselineWords: Flow<Int> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val activeStudyMode = resolveStudyMode(prefs, profile)
        if (hasLegacyDiagnostic(prefs, profile.id, activeStudyMode)) return@map 0
        val modeScoped = prefs[placementBaselineWordsKeyFor(profile.id, activeStudyMode)]
        when {
            modeScoped != null -> modeScoped
            hasAnyModeScopedPlacement(prefs, profile.id) -> 0
            else -> prefs[placementBaselineWordsKeyFor(profile.id)]
                ?: (if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[placementBaselineWordsKey] else null)
                ?: 0
        }
    }

    val hasCompletedPlacement: Flow<Boolean> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val activeStudyMode = resolveStudyMode(prefs, profile)
        if (runCatching { englishPracticeSnapshot(prefs)?.report }.getOrNull() != null) return@map true
        if (prefs[englishPracticeResultKey(profile.id, activeStudyMode)] != null) return@map true
        if (hasLegacyDiagnostic(prefs, profile.id, activeStudyMode)) return@map false
        val modeScoped = prefs[hasCompletedPlacementKeyFor(profile.id, activeStudyMode)]
        when {
            modeScoped != null -> modeScoped
            hasAnyModeScopedPlacement(prefs, profile.id) -> false
            else -> prefs[hasCompletedPlacementKeyFor(profile.id)]
                ?: (if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[hasCompletedPlacementKey] else null)
                ?: false
        }
    }

    val diagnosticReport: Flow<com.shohlabs.langlearn.domain.model.DiagnosticReport?> =
        kotlinx.coroutines.flow.flowOf(null)

    private fun safeCefr(raw: String?): CefrLevel? {
        if (raw.isNullOrBlank()) return null
        return CefrLevel.entries.firstOrNull {
            it.code.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true)
        }
    }

    val recentGrammarFsrsItemIds: Flow<List<String>> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        prefs[recentGrammarFsrsItemsKeyFor(profile.id)]
            ?.split(",")
            ?.filter { it.isNotBlank() }
            ?: emptyList()
    }

    suspend fun recordGrammarFsrsSeenItems(itemIds: List<String>) {
        val cleaned = itemIds.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            val key = recentGrammarFsrsItemsKeyFor(profile.id)
            val existing = prefs[key]?.split(",")?.filter { it.isNotBlank() }.orEmpty()
            val merged = (existing.filter { it !in cleaned } + cleaned).takeLast(60)
            prefs[key] = merged.joinToString(",")
        }
    }

    /**
     * Stable per-profile 24-bit nonzero id embedded in Challenge Codes (spec §6.1/§7). Generated on
     * first read with [SecureRandom] and persisted, so it survives restarts and switches back.
     */
    val senderTag: Flow<Int> = flow { emit(ensureSenderTag()) }

    /** Returns (generating and persisting on first use) the active profile's stable sender tag. */
    suspend fun ensureSenderTag(): Int = senderTagMutex.withLock {
        val profile = activeProfile.first()
        val key = senderTagKeyFor(profile.id)
        prefsTag(key)?.let { return@withLock it }
        val generated = generateSenderTag()
        store.edit { prefs ->
            val current = prefs[key]
            if (current == null || current !in 1..MAX_SENDER_TAG) prefs[key] = generated
        }
        prefsTag(key) ?: generated
    }

    private suspend fun prefsTag(key: Preferences.Key<Int>): Int? =
        store.data.first()[key]?.takeIf { it in 1..MAX_SENDER_TAG }

    /** Share-card name visibility; always `false` while the active profile is a child. */
    val showNameOnShareCards: Flow<Boolean> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        if (profile.isChild) false else prefs[showNameOnShareCardsKeyFor(profile.id)] ?: true
    }

    /** Streak Shields available for the active profile (Steady Habit grants +1, spec §4). */
    val streakShieldsAvailable: Flow<Int> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        (prefs[streakShieldsKeyFor(profile.id)] ?: 0).coerceAtLeast(0)
    }

    /**
     * Whether the first-launch onboarding was finished or skipped. Never set on installs that predate
     * onboarding, so any setting they already saved counts as "done": existing users never see it.
     */
    val hasCompletedOnboarding: Flow<Boolean> = store.data.map { prefs ->
        prefs[hasCompletedOnboardingKey] ?: legacyUsageMarkers.any { prefs.contains(it) }
    }

    suspend fun setMode(mode: DictionaryMode): Unit = savedRowsTransitionFence.withLock {
        store.edit { prefs ->
            val raw = prefs[modeKey]
            val previous = if (raw == null) DictionaryMode.TJ_RU else parseMode(raw)
            if (previous != mode) prefs[dictionaryModeLaunchEpochKey] = UUID.randomUUID().toString()
            prefs[modeKey] = mode.name
        }
        Unit
    }

    private fun writeStudyMode(
        prefs: MutablePreferences,
        profileId: String,
        previous: DictionaryMode?,
        mode: DictionaryMode,
    ) {
        prefs[studyModeKeyFor(profileId)] = mode.name
        if (profileId == LearnerProfile.DEFAULT_PROFILE_ID) {
            prefs[studyModeKey] = mode.name
        }
        // The same DataStore edit revokes earlier requests on A -> B -> A.
        // Dictionary lookup mode has no effect on this independent authority.
        if (previous != mode) {
            val epoch = UUID.randomUUID().toString()
            if (!practiceRestoreUnconfirmed) {
                mutablePracticePresentation.value = PracticePresentation(profileId = profileId, modeEpoch = epoch)
            }
            prefs[practiceStudyModeEpochKeyFor(profileId)] = epoch
        }
    }

    suspend fun setStudyMode(mode: DictionaryMode): Unit = savedRowsTransitionFence.withLock {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            writeStudyMode(prefs, profile.id, resolvePracticeMode(prefs, profile), mode)
        }
        Unit
    }

    /**
     * Change the learning language for the exact rendered learner and visit only.
     * A queued UI tap must never follow the ambient active profile or reuse a
     * mode-away-and-back epoch. No Room work or navigation under this fence.
     */
    internal suspend fun setStudyModeOwned(
        expected: PracticeOwnership,
        frame: PracticePresentation,
        mode: DictionaryMode,
        admit: () -> Boolean,
    ): PracticeOwnership? = savedRowsTransitionFence.withLock {
        if (practiceRestoreUnconfirmed || expected.settingsIdentity !== practiceSettingsIdentity ||
            expected.learner.epoch == unavailableRestoreEpoch || !admit() ||
            mutablePracticePresentation.value !== frame || !frame.allows(expected)) return@withLock null
        val callerContext = currentCoroutineContext()
        var selected: PracticeOwnership? = null
        val committed = try {
            store.edit { prefs ->
                callerContext.ensureActive()
                if (!admit() || mutablePracticePresentation.value !== frame ||
                    !frame.allows(expected) || admittedGeneralLearningOwner(prefs) != expected) return@edit
                writeStudyMode(prefs, expected.learner.profileId, expected.mode, mode)
                selected = admittedGeneralLearningOwner(prefs)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@withLock null
        }
        val result = selected ?: return@withLock null
        if (result.mode != mode || result.learner != expected.learner ||
            result.settingsIdentity !== expected.settingsIdentity) return@withLock null
        val confirmed = try {
            if (admittedGeneralLearningOwner(committed) != result) return@withLock null
            admittedGeneralLearningOwner(store.data.first())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@withLock null
        }
        callerContext.ensureActive()
        if (confirmed != result || !mutablePracticePresentation.value.allows(result)) return@withLock null
        result
    }

    /**
     * Adopt a rendered dictionary direction for the same current learner only.
     * No Room access or navigation under the fence. Unknown acknowledgement returns
     * null; the caller must not retry the old tap or sample a replacement learner.
     */
    internal suspend fun adoptDictionaryStudyMode(expected: DictionaryStudyOrigin): PracticeOwnership? =
        savedRowsTransitionFence.withLock {
            if (practiceRestoreUnconfirmed || expected.owner.settingsIdentity !== practiceSettingsIdentity ||
                expected.owner.learner.epoch == unavailableRestoreEpoch) return@withLock null
            val callerContext = currentCoroutineContext()
            fun matches(prefs: Preferences): Boolean =
                admittedDictionaryStudyOrigin(prefs) == expected &&
                    mutablePracticePresentation.value.allows(expected.owner)
            try {
                if (!matches(store.data.first())) return@withLock null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@withLock null
            }
            callerContext.ensureActive()

            var selected: DictionaryStudyOrigin? = null
            val committed = try {
                store.edit { prefs ->
                    callerContext.ensureActive()
                    // The dictionary mode itself can change outside this fence.
                    // Recheck the exact origin inside the actual DataStore edit.
                    if (!matches(prefs)) return@edit
                    writeStudyMode(
                        prefs, expected.owner.learner.profileId,
                        expected.owner.mode, expected.dictionaryMode,
                    )
                    selected = admittedDictionaryStudyOrigin(prefs)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@withLock null
            }
            val result = selected ?: return@withLock null
            if (result.owner.mode != expected.dictionaryMode) return@withLock null
            val confirmed = try {
                if (admittedDictionaryStudyOrigin(committed) != result) return@withLock null
                admittedDictionaryStudyOrigin(store.data.first())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@withLock null
            }
            callerContext.ensureActive()
            if (confirmed != result || !mutablePracticePresentation.value.allows(result.owner)) {
                return@withLock null
            }
            result.owner
        }

    suspend fun setTheme(theme: ThemeSetting) {
        store.edit { it[themeKey] = theme.name }
    }

    suspend fun storedAppLanguageOrNull(): String? =
        AppLanguage.resolveSupported(store.data.first()[appLanguageKey])

    /** Apply the explicit OS per-app preference when present; otherwise preserve the
     * stored choice. Only a truly absent key acquires a fresh system default. */
    internal suspend fun initializeStartupLanguage(platformAppLanguage: String?, systemPrimary: String?): String {
        var chosen = AppLanguage.defaultFromSystemLanguage(systemPrimary)
        store.edit { prefs ->
            val raw = prefs[appLanguageKey]
            val explicit = AppLanguage.resolveSupported(platformAppLanguage)
            chosen = AppLanguage.startupLanguage(explicit, raw, systemPrimary)
            if (raw == null) {
                prefs[appLanguageKey] = chosen
                if (explicit == null) prefs[startupDefaultAppLanguageKey] = chosen
                else prefs.remove(startupDefaultAppLanguageKey)
            } else if (explicit != null && raw != chosen) {
                prefs[appLanguageKey] = chosen
                prefs.remove(startupDefaultAppLanguageKey)
            }
            // Recreated AppCompat applying the same auto-selected locale does not
            // turn that fresh default into an older explicit user preference.
        }
        return chosen
    }

    suspend fun setAppLanguage(code: String) {
        val resolved = AppLanguage.resolveSupported(code) ?: return
        store.edit {
            it[appLanguageKey] = resolved
            it.remove(startupDefaultAppLanguageKey)
        }
    }

    suspend fun setSpeechRate(rate: Float) {
        store.edit { it[speechRateKey] = rate }
    }

    suspend fun setFontScale(scale: FontScaleSetting) {
        store.edit { it[fontScaleKey] = scale.name }
    }

    suspend fun setDailyGoal(goal: Int) {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            prefs[dailyGoalKeyFor(profile.id)] = goal
            if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) {
                prefs[dailyGoalKey] = goal
            }
        }
    }

    suspend fun setHasCompletedOnboarding(done: Boolean) {
        store.edit {
            it[hasCompletedOnboardingKey] = done
            if (done) it.remove(freshIntroNotificationEligibleKey)
        }
    }

    /** Only machine-generated startup bookkeeping may precede a new intro default.
     * Any unknown key is conservatively an existing preference. The derived profile
     * summary can be created at startup, but it must be canonical and empty of progress. */
    private fun hasOnlyFreshOnboardingStartupPreferences(prefs: Preferences): Boolean {
        val startupKeys: Set<Preferences.Key<*>> = setOf(appLanguageKey, startupDefaultAppLanguageKey, profileStatsJsonKey,
            installIdKey, installTimestampMsKey, remoteConfigCacheJsonKey, remoteConfigFetchedAtMsKey)
        if (prefs.asMap().keys.any { it !in startupKeys }) return false
        val language = prefs[appLanguageKey]
        val autoDefault = prefs[startupDefaultAppLanguageKey]
        if (language != autoDefault || (language != null && language !in listOf(AppLanguage.ENGLISH, AppLanguage.RUSSIAN)))
            return false
        val rawStats = prefs[profileStatsJsonKey] ?: return true
        val stats = FavoritesBackup.decodeProfileStats(rawStats)
        val summary = stats[LearnerProfile.DEFAULT_PROFILE_ID] ?: return false
        return stats.size == 1 && FavoritesBackup.encodeProfileStats(stats) == rawStats &&
            summary.currentStreakDays == 0 && summary.longestStreakDays == 0 && summary.totalXp == 0 &&
            summary.masteredCount == 0 && summary.knownWordsCount == 0 && summary.todayReviewed == 0 &&
            summary.lastActiveDateKey == null && summary.weeklyScore == 0 && summary.weeklyAccuracy == 0 && summary.weeklyXp == 0
    }

    /** Called only after the root confirms no saved history/favorites/practice.
     * Keep legacy implicit TJ_RU and every saved choice on existing installs;
     * the new TJ_EN pair is written exclusively for an untouched intro cohort. */
    internal suspend fun beginFreshOnboarding(): Boolean = savedRowsTransitionFence.withLock {
        var admitted = false
        val committed = store.edit { prefs ->
            val completed = prefs[hasCompletedOnboardingKey]
            val hasLegacySetting = legacyUsageMarkers.any { prefs.contains(it) }
            if (completed == true || (completed == null && hasLegacySetting)) return@edit
            // A durable false from an old build is an existing incomplete intro,
            // not a fresh install. Modern interrupted intros already have their seed.
            if (completed == null && hasOnlyFreshOnboardingStartupPreferences(prefs)) {
                prefs[modeKey] = DictionaryMode.TJ_EN.name
                prefs[dictionaryModeLaunchEpochKey] = UUID.randomUUID().toString()
                if (prefs[notificationsEnabledKey] == null) prefs[freshIntroNotificationEligibleKey] = true
            }
            prefs[hasCompletedOnboardingKey] = false
            admitted = true
        }
        admitted && committed[hasCompletedOnboardingKey] == false && store.data.first()[hasCompletedOnboardingKey] == false
    }

    /** Exact incomplete setup preimage. No implicit registration of the local guest. */
    internal data class OnboardingOrigin(
        val dictionary: DictionaryStudyOrigin,
        val presentation: PracticePresentation,
        val registry: String?,
        val activeProfile: String?,
        val modeRaw: String?,
        val studyRaw: String?,
        val legacyStudyRaw: String?,
        val anchorRaw: String?,
        val languageRaw: String?,
        val completed: Boolean,
        val notificationIntroEligible: Boolean?,
    )

    internal data class OnboardingDraft(
        val mode: DictionaryMode? = null,
        val anchor: RoutineAnchor? = null,
        val interfaceLanguage: String? = null,
        val startPlacement: Boolean = false,
    )

    internal sealed interface OnboardingCompletion {
        data object Denied : OnboardingCompletion
        data object Unconfirmed : OnboardingCompletion
        data class Committed internal constructor(
            val origin: OnboardingOrigin,
            val startPlacement: Boolean,
            val appliedLanguage: String?,
            val freshReminderChoice: AmbientReminderChoice?,
        ) : OnboardingCompletion
    }

    private fun onboardingOrigin(prefs: Preferences): OnboardingOrigin? {
        val completed = prefs[hasCompletedOnboardingKey] ?: return null
        val dictionary = admittedDictionaryStudyOrigin(prefs) ?: return null
        return OnboardingOrigin(
            dictionary, mutablePracticePresentation.value,
            prefs[profilesJsonKey], prefs[activeProfileIdKey], prefs[modeKey],
            prefs[studyModeKeyFor(dictionary.owner.learner.profileId)], prefs[studyModeKey],
            prefs[routineAnchorKey], prefs[appLanguageKey], completed, prefs[freshIntroNotificationEligibleKey],
        )
    }

    /** Freeze only the already mounted, rendered local owner. Current is a read-only
     * visit/physical-store witness; it must not open Room or enter another mutex. */
    internal suspend fun captureOnboardingOrigin(
        owner: PracticeOwnership, frame: PracticePresentation, current: () -> Boolean,
    ): OnboardingOrigin? = savedRowsTransitionFence.withLock {
        if (practiceRestoreUnconfirmed || owner.learner.epoch == unavailableRestoreEpoch ||
            owner.settingsIdentity !== practiceSettingsIdentity ||
            mutablePracticePresentation.value !== frame || !frame.allows(owner) || !current()
        ) return@withLock null
        val observed = try { onboardingOrigin(store.data.first()) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
        currentCoroutineContext().ensureActive()
        observed?.takeIf {
            !it.completed && it.dictionary.owner == owner && it.presentation === frame &&
                mutablePracticePresentation.value === frame && current()
        }
    }

    /** One explicit confirmation of the original draft. Mode, study mode, chosen
     * locale/anchor, epochs and completion are a single DataStore edit. An
     * ambiguous save is never permission to retry or dismiss the old visit. */
    internal suspend fun finishOwnedOnboarding(
        expected: OnboardingOrigin, draft: OnboardingDraft, current: () -> Boolean,
    ): OnboardingCompletion = savedRowsTransitionFence.withLock {
        val owner = expected.dictionary.owner
        if (expected.completed || practiceRestoreUnconfirmed || owner.settingsIdentity !== practiceSettingsIdentity ||
            owner.learner.epoch == unavailableRestoreEpoch || !current()
        ) return@withLock OnboardingCompletion.Denied
        val requestedLanguage = draft.interfaceLanguage
        if (requestedLanguage != null && AppLanguage.resolveSupported(requestedLanguage) != requestedLanguage)
            return@withLock OnboardingCompletion.Denied
        if (draft.startPlacement && (draft.mode ?: owner.mode).partner != Language.ENGLISH)
            return@withLock OnboardingCompletion.Denied

        val callerContext = currentCoroutineContext()
        fun matches(prefs: Preferences): Boolean = current() &&
            mutablePracticePresentation.value === expected.presentation &&
            expected.presentation.allows(owner) && onboardingOrigin(prefs) == expected
        try {
            if (!matches(store.data.first())) return@withLock OnboardingCompletion.Denied
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return@withLock OnboardingCompletion.Denied }

        var staged: OnboardingOrigin? = null
        val committed = try {
            callerContext.ensureActive()
            store.edit { prefs ->
                callerContext.ensureActive()
                if (!matches(prefs)) return@edit
                draft.mode?.let { selected ->
                    if (expected.dictionary.dictionaryMode != selected)
                        prefs[dictionaryModeLaunchEpochKey] = UUID.randomUUID().toString()
                    prefs[modeKey] = selected.name
                    writeStudyMode(prefs, owner.learner.profileId, owner.mode, selected)
                }
                draft.anchor?.let {
                    prefs[routineAnchorKey] = it.code
                    rotateAmbientReminder(prefs)
                }
                requestedLanguage?.let {
                    prefs[appLanguageKey] = it
                    prefs.remove(startupDefaultAppLanguageKey)
                }
                prefs[hasCompletedOnboardingKey] = true
                // Eligibility is consumed by the successful intro, not on an app resume.
                prefs.remove(freshIntroNotificationEligibleKey)
                check(current())
                staged = checkNotNull(onboardingOrigin(prefs))
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return@withLock OnboardingCompletion.Unconfirmed }

        val candidate = staged ?: return@withLock OnboardingCompletion.Denied
        val candidateOwner = candidate.dictionary.owner
        val expectedMode = draft.mode ?: owner.mode
        if (candidateOwner != owner.copy(mode = expectedMode, studyModeEpoch = candidateOwner.studyModeEpoch) ||
            (owner.mode == expectedMode && candidateOwner.studyModeEpoch != owner.studyModeEpoch) ||
            (owner.mode != expectedMode && candidateOwner.studyModeEpoch == owner.studyModeEpoch) ||
            candidate.dictionary.dictionaryMode != (draft.mode ?: expected.dictionary.dictionaryMode) ||
            candidate.anchorRaw != (draft.anchor?.code ?: expected.anchorRaw) ||
            candidate.languageRaw != (requestedLanguage ?: expected.languageRaw) ||
            candidate.registry != expected.registry || candidate.activeProfile != expected.activeProfile ||
            !candidate.completed || candidate.notificationIntroEligible != null || !current() || !candidate.presentation.allows(candidateOwner)
        ) return@withLock OnboardingCompletion.Unconfirmed

        val confirmed = try {
            onboardingOrigin(committed) == candidate && onboardingOrigin(store.data.first()) == candidate
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
        callerContext.ensureActive()
        if (!confirmed || !current() || mutablePracticePresentation.value !== candidate.presentation)
            return@withLock OnboardingCompletion.Unconfirmed
        val freshChoice = if (expected.notificationIntroEligible == true && owner.untouchedDefaultAdult &&
            committed[notificationsEnabledKey] == null) ambientReminderChoice(committed) else null
        OnboardingCompletion.Committed(candidate, draft.startPlacement, requestedLanguage, freshChoice)
    }

    /** Fresh committed read, same original physical store and still-live visit.
     * UI acknowledgement only; no I/O or nested repository/Settings call in action. */
    internal suspend fun withCurrentOnboardingCompletion(
        receipt: OnboardingCompletion.Committed, current: () -> Boolean, action: () -> Unit,
    ): Boolean = savedRowsTransitionFence.withLock {
        val origin = receipt.origin
        if (!origin.completed || practiceRestoreUnconfirmed || !current() ||
            origin.dictionary.owner.settingsIdentity !== practiceSettingsIdentity ||
            origin.dictionary.owner.learner.epoch == unavailableRestoreEpoch ||
            mutablePracticePresentation.value !== origin.presentation
        ) return@withLock false
        val confirmed = try { onboardingOrigin(store.data.first()) == origin }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
        currentCoroutineContext().ensureActive()
        if (!confirmed || !current() || mutablePracticePresentation.value !== origin.presentation ||
            !origin.presentation.allows(origin.dictionary.owner)) return@withLock false
        action()
        true
    }

    suspend fun setAskWhoIsLearning(ask: Boolean) {
        store.edit { it[askWhoIsLearningKey] = ask }
    }

    suspend fun setShowNameOnShareCards(value: Boolean) {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            prefs[showNameOnShareCardsKeyFor(profile.id)] = value
        }
    }

    /** Adds [count] Streak Shields to the active profile (ignores non-positive [count]). */
    suspend fun addStreakShield(count: Int = 1) {
        if (count <= 0) return
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            val key = streakShieldsKeyFor(profile.id)
            prefs[key] = (prefs[key] ?: 0).coerceAtLeast(0) + count
        }
    }

    suspend fun recordProfileConfirmed(nowMs: Long = System.currentTimeMillis()) {
        store.edit { it[lastProfileSwitchMsKey] = nowMs }
    }

    suspend fun applyPlacement(result: PlacementResult) {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            val activeStudyMode = resolveStudyMode(prefs, profile)
            writePlacementForProfile(
                prefs = prefs,
                profileId = profile.id,
                level = result.cefrLevel,
                ceilingFreq = result.cefrLevel.recommendedCeilingFrequency,
                baselineWords = result.cefrLevel.baselineKnownWords,
                studyMode = activeStudyMode,
            )
        }
    }

    suspend fun applyDiagnosticPlacement(report: com.shohlabs.langlearn.domain.model.DiagnosticReport) {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            val activeStudyMode = resolveStudyMode(prefs, profile)
            prefs[diagGrammarLevelKeyFor(profile.id, activeStudyMode)] = report.grammarLevel.name
            prefs[diagVocabLevelKeyFor(profile.id, activeStudyMode)] = report.vocabLevel.name
            report.listeningLevel?.let {
                prefs[diagListeningLevelKeyFor(profile.id, activeStudyMode)] = it.name
            } ?: prefs.remove(diagListeningLevelKeyFor(profile.id, activeStudyMode))
            prefs[diagIeltsHighKeyFor(profile.id, activeStudyMode)] = report.ieltsHigh
            prefs[diagTestedOutKeyFor(profile.id, activeStudyMode)] = report.testedOutGrammarUnitIds.joinToString(",")
            prefs[diagWeakGrammarKeyFor(profile.id, activeStudyMode)] = report.weakGrammarUnitIds.joinToString(",")
            prefs[diagVocabFloorKeyFor(profile.id, activeStudyMode)] = report.vocabFloorRank
            
            // Also write legacy fallback for now
            writePlacementForProfile(
                prefs = prefs,
                profileId = profile.id,
                level = report.grammarLevel,
                ceilingFreq = report.grammarLevel.recommendedCeilingFrequency,
                baselineWords = report.vocabLevel.baselineKnownWords,
                studyMode = activeStudyMode
            )
        }
    }

    suspend fun applyDiagnosticBackup(diag: FavoritesBackup.DiagnosticBackup) {
        val grammar = safeCefr(diag.grammarLevel)
        val vocab = safeCefr(diag.vocabLevel)
        val listening = safeCefr(diag.listeningLevel)
        if (grammar == null && vocab == null && listening == null) return
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            val activeStudyMode = resolveStudyMode(prefs, profile)
            if (grammar != null) prefs[diagGrammarLevelKeyFor(profile.id, activeStudyMode)] = grammar.name
            if (vocab != null) prefs[diagVocabLevelKeyFor(profile.id, activeStudyMode)] = vocab.name
            if (listening != null) {
                prefs[diagListeningLevelKeyFor(profile.id, activeStudyMode)] = listening.name
            } else {
                prefs.remove(diagListeningLevelKeyFor(profile.id, activeStudyMode))
            }
            prefs[diagIeltsHighKeyFor(profile.id, activeStudyMode)] = diag.ieltsHigh
            prefs[diagTestedOutKeyFor(profile.id, activeStudyMode)] = diag.testedOutGrammarUnitIds.joinToString(",")
            prefs[diagWeakGrammarKeyFor(profile.id, activeStudyMode)] = diag.weakGrammarUnitIds.joinToString(",")
            prefs[diagVocabFloorKeyFor(profile.id, activeStudyMode)] = diag.vocabFloorRank.coerceAtLeast(0)
        }
    }

    suspend fun applyManualCefrOverride(level: CefrLevel) {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            val activeStudyMode = resolveStudyMode(prefs, profile)
            prefs[diagGrammarLevelKeyFor(profile.id, activeStudyMode)] = level.name
            prefs[diagVocabLevelKeyFor(profile.id, activeStudyMode)] = level.name
            prefs[diagVocabFloorKeyFor(profile.id, activeStudyMode)] = level.baselineKnownWords
            prefs[diagIeltsHighKeyFor(profile.id, activeStudyMode)] = level >= CefrLevel.C1
            writePlacementForProfile(
                prefs = prefs,
                profileId = profile.id,
                level = level,
                ceilingFreq = level.recommendedCeilingFrequency,
                baselineWords = level.baselineKnownWords,
                studyMode = activeStudyMode,
            )
        }
    }

    suspend fun applyPlacementBackup(cefrCode: String, ceilingFreq: Int, baselineWords: Int) {
        val level = CefrLevel.entries.firstOrNull { it.code.equals(cefrCode, ignoreCase = true) || it.name.equals(cefrCode, ignoreCase = true) }
            ?: return
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            val activeStudyMode = resolveStudyMode(prefs, profile)
            writePlacementForProfile(prefs, profile.id, level, ceilingFreq, baselineWords, activeStudyMode)
        }
    }

    /** Receipt for one rendered editor only. Role is not an editable input.
     * The registry revision covers other learners (including inactive role ABA),
     * and the saved-row epoch covers active owner switches and restores. */
    internal data class ProfileManagementFrame internal constructor(
        val active: LearnerProfile,
        val profiles: List<LearnerProfile>,
        internal val registry: String?,
        internal val revision: String?,
        internal val epoch: String,
        internal val planEpoch: String?,
        internal val plan: StudyPlan,
        internal val profileLimit: Int,
        internal val repository: Any,
    )

    internal data class ProfileEditorReceipt internal constructor(
        val target: LearnerProfile?,
        val mayDelete: Boolean,
        internal val frame: ProfileManagementFrame,
    )

    internal data class ProfileSwitchReceipt internal constructor(
        val target: LearnerProfile,
        internal val frame: ProfileManagementFrame,
    ) {
        val needsParent get() = frame.active.isChild && frame.active.id != target.id
    }

    internal data class ProfileManagementOptions internal constructor(
        val active: LearnerProfile,
        val profiles: List<LearnerProfile>,
        val add: ProfileEditorReceipt?,
        val edit: Map<LearnerProfile, ProfileEditorReceipt>,
        val select: Map<String, ProfileSwitchReceipt>,
    )

    private fun profileManagementFrame(prefs: Preferences): ProfileManagementFrame? {
        val active = resolvePracticeProfile(prefs) ?: return null
        val epoch = prefs[savedRowsEpochKey].orEmpty()
        if (practiceRestoreUnconfirmed || epoch == unavailableRestoreEpoch ||
            prefs[ownedPracticeRestorePendingKey] == true || paidWritingPlanUnconfirmed.value) return null
        return ProfileManagementFrame(
            active, FavoritesBackup.decodeProfileList(prefs[profilesJsonKey]),
            prefs[profilesJsonKey], prefs[profileEditorRevisionKey], epoch,
            prefs[paidWritingPlanEpochKey], plan(prefs), effectiveProfileLimit(plan(prefs)), practiceSettingsIdentity,
        )
    }

    private fun profileEditorReceipt(
        prefs: Preferences,
        target: LearnerProfile?,
    ): ProfileEditorReceipt? {
        val frame = profileManagementFrame(prefs) ?: return null
        val active = frame.active
        val rows = frame.profiles
        if (target == null) {
            if (active.isChild || rows.size >= frame.profileLimit) return null
        } else {
            if (rows.singleOrNull { it.id == target.id } != target ||
                (target.id != active.id && (active.isChild || frame.profileLimit <= 1)) ||
                prefs[ownedPracticeIdentityUncertainKey(target.id)] == true) return null
        }
        return ProfileEditorReceipt(target, target != null && !active.isChild && rows.size > 1, frame)
    }

    private fun profileSwitchReceipt(prefs: Preferences, target: LearnerProfile): ProfileSwitchReceipt? {
        val frame = profileManagementFrame(prefs) ?: return null
        val active = frame.active
        if (frame.profiles.singleOrNull { it.id == target.id } != target ||
            (target.id != active.id && frame.profileLimit <= 1 && !(active.isChild && !target.isChild))) return null
        return ProfileSwitchReceipt(target, frame)
    }

    // Render the original receipts from one committed registry. A tap must
    // carry the same object and re-admit it under the transition fence; never
    // capture a fresh successor owner from a stale dialog or parent prompt.
    internal val profileManagementOptions: Flow<ProfileManagementOptions?> = store.data
        .combine(paidWritingPlanUnconfirmed) { prefs, unconfirmed -> prefs to unconfirmed }
        .combine(practicePresentation) { (prefs, unconfirmed), _ ->
            if (unconfirmed) return@combine null
            val frame = profileManagementFrame(prefs) ?: return@combine null
            ProfileManagementOptions(
                frame.active, frame.profiles, profileEditorReceipt(prefs, null),
                frame.profiles.mapNotNull { target ->
                    profileEditorReceipt(prefs, target)?.let { target to it }
                }.toMap(),
                frame.profiles.mapNotNull { target ->
                    profileSwitchReceipt(prefs, target)?.let { target.id to it }
                }.toMap(),
            )
        }
        .catch { error -> if (error is IOException) emit(null) else throw error }
        .distinctUntilChanged()

    // The capture helper remains useful for fixture setup. UI uses only
    // rendered options above and revalidates the exact receipt, never this.
    internal suspend fun captureProfileEditor(target: LearnerProfile?): ProfileEditorReceipt? =
        savedRowsTransitionFence.withLock {
            try {
                profileEditorReceipt(store.data.first(), target)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                null
            }
        }

    private fun isCurrentProfileEditor(prefs: Preferences, receipt: ProfileEditorReceipt): Boolean =
        receipt == profileEditorReceipt(prefs, receipt.target)

    internal suspend fun confirmProfileEditor(receipt: ProfileEditorReceipt): Boolean =
        savedRowsTransitionFence.withLock {
            try {
                isCurrentProfileEditor(store.data.first(), receipt)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                false
            }
        }

    internal suspend fun confirmProfileSwitch(receipt: ProfileSwitchReceipt): Boolean =
        savedRowsTransitionFence.withLock {
            try {
                receipt == profileSwitchReceipt(store.data.first(), receipt.target)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                false
            }
        }

    internal suspend fun switchProfileFromSheet(
        receipt: ProfileSwitchReceipt,
        parentConfirmed: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean = savedRowsTransitionFence.withLock {
        var switched = false
        store.edit { prefs ->
            if (receipt != profileSwitchReceipt(prefs, receipt.target) ||
                (receipt.needsParent && !parentConfirmed)) return@edit
            prefs[activeProfileIdKey] = receipt.target.id
            prefs[lastProfileSwitchMsKey] = nowMs
            renewSavedRowsEpoch(prefs)
            switched = true
        }
        switched
    }

    private fun renewProfileEditorRevision(prefs: MutablePreferences) {
        prefs[profileEditorRevisionKey] = UUID.randomUUID().toString()
    }

    /** New profiles are general profiles; the role is never taken from an editor.
     * Cosmetic edits retain the exact current stored role under the same write fence. */
    internal suspend fun saveProfileEditor(
        receipt: ProfileEditorReceipt,
        name: String,
        avatar: String,
        colorHex: String,
    ): Boolean {
        if (receipt.target == null) {
            return addProfile(name, avatar, colorHex, editorReceipt = receipt) != null
        }
        return savedRowsTransitionFence.withLock {
            val cleanName = name.trim().take(24).ifEmpty { LearnerProfile.DEFAULT_NAME }
            var saved = false
            store.edit { prefs ->
                if (!isCurrentProfileEditor(prefs, receipt)) return@edit
                val rows = FavoritesBackup.decodeProfileList(prefs[profilesJsonKey])
                val target = rows.singleOrNull { it.id == receipt.target.id } ?: return@edit
                val updated = target.copy(
                    name = cleanName,
                    avatar = avatar.ifBlank { target.avatar },
                    colorHex = colorHex.ifBlank { target.colorHex },
                )
                prefs[profilesJsonKey] = FavoritesBackup.encodeProfileList(
                    rows.map { if (it.id == target.id) updated else it },
                )
                renewProfileEditorRevision(prefs)
                saved = true
            }
            saved
        }
    }

    internal suspend fun deleteProfileFromEditor(receipt: ProfileEditorReceipt): Boolean =
        receipt.target?.id?.let { deleteProfile(it, editorReceipt = receipt) } ?: false

    /**
     * Adds a new local learner profile if the device has fewer than [LearnerProfile.MAX_PROFILES] (3).
     * Returns the created [LearnerProfile], or `null` when the 3-profile limit is already reached.
     */
    internal suspend fun addProfile(
        name: String,
        avatar: String,
        colorHex: String,
        kind: ProfileKind = ProfileKind.ADULT,
        switchToNew: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
        editorReceipt: ProfileEditorReceipt? = null,
    ): LearnerProfile? = savedRowsTransitionFence.withLock {
        val cleanName = name.trim().take(24).ifEmpty { LearnerProfile.DEFAULT_NAME }
        val cleanAvatar = avatar.takeIf { it.isNotBlank() } ?: LearnerProfile.DEFAULT_AVATAR
        val cleanColor = colorHex.takeIf { it.isNotBlank() } ?: LearnerProfile.DEFAULT_COLOR
        var created: LearnerProfile? = null
        store.edit { prefs ->
            if (editorReceipt != null && (editorReceipt.target != null || kind != ProfileKind.ADULT ||
                    !isCurrentProfileEditor(prefs, editorReceipt))) return@edit
            val current = FavoritesBackup.decodeProfileList(prefs[profilesJsonKey])
            if (current.size >= effectiveProfileLimit(plan(prefs))) return@edit
            var uniqueName = cleanName
            var suffix = 2
            while (current.any { it.name.equals(uniqueName, ignoreCase = true) }) {
                uniqueName = (cleanName.take(20) + " $suffix").take(24)
                suffix++
            }
            val newId = "p_" + UUID.randomUUID().toString().replace("-", "").take(12)
            val profile = LearnerProfile(
                id = newId,
                name = uniqueName,
                avatar = cleanAvatar,
                colorHex = cleanColor,
                kind = kind,
                createdAtMs = nowMs,
            )
            val updated = current + profile
            prefs[profilesJsonKey] = FavoritesBackup.encodeProfileList(updated)
            renewProfileEditorRevision(prefs)
            prefs[ownedPracticeRegistrationKey(newId)] = UUID.randomUUID().toString()
            prefs.remove(ownedPracticeIdentityUncertainKey(newId))
            prefs[dailyGoalKeyFor(newId)] = kind.defaultDailyGoal
            val defaultStudyMode = parseMode(prefs[modeKey]) ?: DictionaryMode.TJ_EN
            prefs[studyModeKeyFor(newId)] = defaultStudyMode.name
            if (switchToNew) {
                prefs[activeProfileIdKey] = newId
                prefs[lastProfileSwitchMsKey] = nowMs
                renewSavedRowsEpoch(prefs)
            }
            created = profile
        }
        created
    }

    internal suspend fun updateProfile(
        id: String,
        name: String,
        avatar: String,
        colorHex: String,
        kind: ProfileKind,
    ): Unit = savedRowsTransitionFence.withLock {
        val cleanName = name.trim().take(24).ifEmpty { LearnerProfile.DEFAULT_NAME }
        store.edit { prefs ->
            val current = FavoritesBackup.decodeProfileList(prefs[profilesJsonKey])
            val updated = current.map { existing ->
                if (existing.id == id) {
                    existing.copy(
                        name = cleanName,
                        avatar = avatar.ifBlank { existing.avatar },
                        colorHex = colorHex.ifBlank { existing.colorHex },
                        kind = kind,
                    )
                } else {
                    existing
                }
            }
            if (resolveActiveProfile(prefs).let { it.id == id && it.kind != kind }) {
                renewSavedRowsEpoch(prefs)
            }
            prefs[profilesJsonKey] = FavoritesBackup.encodeProfileList(updated)
            renewProfileEditorRevision(prefs)
        }
    }

    suspend fun switchProfile(id: String, nowMs: Long = System.currentTimeMillis()): Unit = savedRowsTransitionFence.withLock {
        store.edit { prefs ->
            val current = FavoritesBackup.decodeProfileList(prefs[profilesJsonKey])
            val exists = current.any { it.id == id }
            val active = resolveActiveProfile(prefs)
            val target = current.firstOrNull { it.id == id }
            val childToAdult = active.isChild && target?.kind == ProfileKind.ADULT
            if (exists && (effectiveProfileLimit(plan(prefs)) > 1 || active.id == id || childToAdult)) {
                prefs[activeProfileIdKey] = id
                prefs[lastProfileSwitchMsKey] = nowMs
                renewSavedRowsEpoch(prefs)
            }
        }
    }

    /**
     * Deletes the profile with [id] if at least one other profile remains.
     * Returns `true` if deleted, `false` if it was the only profile or was not found.
     */
    internal suspend fun deleteProfile(
        id: String,
        nowMs: Long = System.currentTimeMillis(),
        editorReceipt: ProfileEditorReceipt? = null,
    ): Boolean = savedRowsTransitionFence.withLock {
        var deleted = false
        store.edit { prefs ->
            if (editorReceipt != null && (editorReceipt.target?.id != id || !editorReceipt.mayDelete ||
                    !isCurrentProfileEditor(prefs, editorReceipt))) return@edit
            val current = FavoritesBackup.decodeProfileList(prefs[profilesJsonKey])
            if (current.size <= 1 || current.none { it.id == id }) return@edit
            val remaining = current.filterNot { it.id == id }
            prefs[profilesJsonKey] = FavoritesBackup.encodeProfileList(remaining)
            renewProfileEditorRevision(prefs)
            clearScopedKeys(prefs, id)
            if (id == LearnerProfile.DEFAULT_PROFILE_ID) {
                if (prefs[modeKey] != null) {
                    prefs[dictionaryModeLaunchEpochKey] = UUID.randomUUID().toString()
                }
                prefs.remove(modeKey)
                prefs.remove(studyModeKey)
                prefs.remove(dailyGoalKey)
                prefs.remove(placementLevelKey)
                prefs.remove(placementCeilingFreqKey)
                prefs.remove(placementBaselineWordsKey)
                prefs.remove(hasCompletedPlacementKey)
            }
            val stats = FavoritesBackup.decodeProfileStats(prefs[profileStatsJsonKey]).toMutableMap()
            stats.remove(id)
            prefs[profileStatsJsonKey] = FavoritesBackup.encodeProfileStats(stats)
            if (prefs[activeProfileIdKey] == id || remaining.none { it.id == prefs[activeProfileIdKey] }) {
                prefs[activeProfileIdKey] = remaining.first().id
                prefs[lastProfileSwitchMsKey] = nowMs
                renewSavedRowsEpoch(prefs)
            }
            deleted = true
        }
        deleted
    }

    suspend fun updateProfileStats(snapshot: ProfileStatsSnapshot) {
        store.edit { prefs ->
            val stats = FavoritesBackup.decodeProfileStats(prefs[profileStatsJsonKey]).toMutableMap()
            stats[snapshot.profileId] = snapshot
            prefs[profileStatsJsonKey] = FavoritesBackup.encodeProfileStats(stats)
        }
    }

    suspend fun getProfileSettingsBackup(profileId: String): FavoritesBackup.ProfileSettingsBackup {
        val prefs = store.data.first()
        val list = FavoritesBackup.decodeProfileList(prefs[profilesJsonKey])
        val profile = list.firstOrNull { it.id == profileId } ?: LearnerProfile.defaultProfile()
        val isDef = profileId == LearnerProfile.DEFAULT_PROFILE_ID
        val studyRaw = prefs[studyModeKeyFor(profileId)] ?: if (isDef) prefs[studyModeKey] else null
        val mode = resolveStudyMode(studyRaw, prefs[modeKey])
        val goal = prefs[dailyGoalKeyFor(profileId)]
            ?: (if (isDef) prefs[dailyGoalKey] else null)
            ?: profile.kind.defaultDailyGoal
        val modeHasPlacement = prefs[hasCompletedPlacementKeyFor(profileId, mode)]
        val legacyHasPlacement = prefs[hasCompletedPlacementKeyFor(profileId)]
            ?: (if (isDef) prefs[hasCompletedPlacementKey] else null)
        val hasPlacement = modeHasPlacement ?: legacyHasPlacement ?: false
        val levelRaw = if (hasPlacement) {
            prefs[placementLevelKeyFor(profileId, mode)]
                ?: prefs[placementLevelKeyFor(profileId)]
                ?: (if (isDef) prefs[placementLevelKey] else null)
        } else {
            null
        }
        val ceiling = prefs[placementCeilingFreqKeyFor(profileId, mode)]
            ?: prefs[placementCeilingFreqKeyFor(profileId)]
            ?: (if (isDef) prefs[placementCeilingFreqKey] else null)
            ?: 100
        val baseline = prefs[placementBaselineWordsKeyFor(profileId, mode)]
            ?: prefs[placementBaselineWordsKeyFor(profileId)]
            ?: (if (isDef) prefs[placementBaselineWordsKey] else null)
            ?: 0
        
        val diagGrammarLvl = prefs[diagGrammarLevelKeyFor(profileId, mode)]

        return FavoritesBackup.ProfileSettingsBackup(
            studyMode = mode.name,
            dailyGoal = if (goal > 0) goal else profile.kind.defaultDailyGoal,
            placementLevel = levelRaw,
            placementCeilingFreq = ceiling,
            placementBaselineWords = baseline,
            diagnosticGrammarLevel = diagGrammarLvl,
            diagnosticVocabLevel = prefs[diagVocabLevelKeyFor(profileId, mode)],
            diagnosticListeningLevel = prefs[diagListeningLevelKeyFor(profileId, mode)],
            diagnosticIeltsHigh = prefs[diagIeltsHighKeyFor(profileId, mode)] ?: false,
            diagnosticTestedOutGrammarUnitIds = prefs[diagTestedOutKeyFor(profileId, mode)]?.split(",")?.filter { it.isNotBlank() } ?: emptyList(),
            diagnosticWeakGrammarUnitIds = prefs[diagWeakGrammarKeyFor(profileId, mode)]?.split(",")?.filter { it.isNotBlank() } ?: emptyList(),
            diagnosticVocabFloorRank = prefs[diagVocabFloorKeyFor(profileId, mode)] ?: 0,
        )
    }

    /**
     * Merges an imported profile and its settings into the device registry (respecting [LearnerProfile.MAX_PROFILES]).
     * Matches an existing profile by ID or case-insensitive name, or creates a new profile if under the limit.
     */
    suspend fun upsertImportedProfile(
        incoming: LearnerProfile,
        settingsBackup: FavoritesBackup.ProfileSettingsBackup,
        makeActive: Boolean = false,
    ): LearnerProfile? = withSavedRowsRestore {
        upsertImportedProfileDuringRestore(incoming, settingsBackup, makeActive)
    }

    // Called only inside the complete restore fence; never reacquire that non-reentrant lock.
    internal suspend fun upsertImportedProfileDuringRestore(
        incoming: LearnerProfile,
        settingsBackup: FavoritesBackup.ProfileSettingsBackup,
        makeActive: Boolean,
    ): LearnerProfile? {
        var resolved: LearnerProfile? = null
        store.edit { prefs ->
            val current = FavoritesBackup.decodeProfileList(prefs[profilesJsonKey]).toMutableList()
            val singleSlot = effectiveProfileLimit(plan(prefs)) <= 1
            val matchIndex = if (singleSlot && current.size == 1) 0 else current.indexOfFirst { it.id == incoming.id }
            if (singleSlot && current.getOrNull(matchIndex)?.id != resolveActiveProfile(prefs).id) return@edit
            val target: LearnerProfile = if (matchIndex >= 0) {
                val existing = current[matchIndex]
                // The legacy importer merges into this registration and does not prove
                // a new learner. If incoming identity disagrees, hold this profile's
                // practice reads/writes; never erase its old bytes or affect other profiles.
                if (existing.id != incoming.id || existing.createdAtMs != incoming.createdAtMs) {
                    prefs[ownedPracticeIdentityUncertainKey(existing.id)] = true
                }
                val merged = existing.copy(
                    name = incoming.name.ifBlank { existing.name },
                    avatar = incoming.avatar.ifBlank { existing.avatar },
                    colorHex = incoming.colorHex.ifBlank { existing.colorHex },
                    // A backup cannot silently remove an existing legacy restriction.
                    kind = if (existing.isChild) ProfileKind.CHILD else incoming.kind,
                )
                current[matchIndex] = merged
                merged
            } else if (current.size < effectiveProfileLimit(plan(prefs))) {
                current += incoming
                prefs[ownedPracticeRegistrationKey(incoming.id)] = UUID.randomUUID().toString()
                prefs.remove(ownedPracticeIdentityUncertainKey(incoming.id))
                incoming
            } else {
                return@edit
            }
            prefs[profilesJsonKey] = FavoritesBackup.encodeProfileList(current)
            renewProfileEditorRevision(prefs)
            val studyMode = parseMode(settingsBackup.studyMode) ?: DictionaryMode.TJ_EN
            prefs[studyModeKeyFor(target.id)] = studyMode.name
            if (target.id == LearnerProfile.DEFAULT_PROFILE_ID) {
                prefs[studyModeKey] = studyMode.name
            }
            val goal = if (settingsBackup.dailyGoal > 0) settingsBackup.dailyGoal else target.kind.defaultDailyGoal
            prefs[dailyGoalKeyFor(target.id)] = goal
            if (target.id == LearnerProfile.DEFAULT_PROFILE_ID) {
                prefs[dailyGoalKey] = goal
            }
            settingsBackup.placementLevel?.let { code ->
                val level = safeCefr(code)
                if (level != null) {
                    writePlacementForProfile(
                        prefs = prefs,
                        profileId = target.id,
                        level = level,
                        ceilingFreq = settingsBackup.placementCeilingFreq,
                        baselineWords = settingsBackup.placementBaselineWords,
                        studyMode = studyMode,
                    )
                }
            }
            val diagGrammar = safeCefr(settingsBackup.diagnosticGrammarLevel)
            val diagVocab = safeCefr(settingsBackup.diagnosticVocabLevel)
            val diagListening = safeCefr(settingsBackup.diagnosticListeningLevel)
            if (diagGrammar != null || diagVocab != null || diagListening != null) {
                val m = studyMode
                if (diagGrammar != null) prefs[diagGrammarLevelKeyFor(target.id, m)] = diagGrammar.name
                if (diagVocab != null) prefs[diagVocabLevelKeyFor(target.id, m)] = diagVocab.name
                if (diagListening != null) {
                    prefs[diagListeningLevelKeyFor(target.id, m)] = diagListening.name
                } else {
                    prefs.remove(diagListeningLevelKeyFor(target.id, m))
                }
                prefs[diagIeltsHighKeyFor(target.id, m)] = settingsBackup.diagnosticIeltsHigh
                prefs[diagTestedOutKeyFor(target.id, m)] = settingsBackup.diagnosticTestedOutGrammarUnitIds.joinToString(",")
                prefs[diagWeakGrammarKeyFor(target.id, m)] = settingsBackup.diagnosticWeakGrammarUnitIds.joinToString(",")
                prefs[diagVocabFloorKeyFor(target.id, m)] = settingsBackup.diagnosticVocabFloorRank.coerceAtLeast(0)
            }
            if (makeActive && effectiveProfileLimit(plan(prefs)) > 1) {
                prefs[activeProfileIdKey] = target.id
            }
            resolved = target
        }
        return resolved
    }

    private fun writePlacementForProfile(
        prefs: MutablePreferences,
        profileId: String,
        level: CefrLevel,
        ceilingFreq: Int,
        baselineWords: Int,
        studyMode: DictionaryMode = DictionaryMode.TJ_EN,
    ) {
        prefs[placementLevelKeyFor(profileId, studyMode)] = level.name
        prefs[placementCeilingFreqKeyFor(profileId, studyMode)] = ceilingFreq
        prefs[placementBaselineWordsKeyFor(profileId, studyMode)] = baselineWords
        prefs[hasCompletedPlacementKeyFor(profileId, studyMode)] = true
        prefs[placementLevelKeyFor(profileId)] = level.name
        prefs[placementCeilingFreqKeyFor(profileId)] = ceilingFreq
        prefs[placementBaselineWordsKeyFor(profileId)] = baselineWords
        prefs[hasCompletedPlacementKeyFor(profileId)] = true
        if (profileId == LearnerProfile.DEFAULT_PROFILE_ID) {
            prefs[placementLevelKey] = level.name
            prefs[placementCeilingFreqKey] = ceilingFreq
            prefs[placementBaselineWordsKey] = baselineWords
            prefs[hasCompletedPlacementKey] = true
        }
    }

    private fun clearScopedKeys(prefs: MutablePreferences, profileId: String) {
        // Only reached by explicit profile deletion. Fixed-width hex plus the separator
        // selects this exact registration ID, including all of its earlier v2 scopes.
        val prefix = ownedPracticePart(profileId) + "_"
        val draftPrefix = "english_practice_owned_draft_v2_$prefix"
        val reportPrefix = "english_practice_owned_report_v2_$prefix"
        prefs.asMap().keys.map { it.name }
            .filter { it.startsWith(draftPrefix) || it.startsWith(reportPrefix) }
            .forEach { prefs.remove(stringPreferencesKey(it)) }
        prefs.remove(ownedPracticeRegistrationKey(profileId))
        prefs.remove(ownedPracticeIdentityUncertainKey(profileId))
        prefs.remove(studyModeKeyFor(profileId))
        prefs.remove(practiceStudyModeEpochKeyFor(profileId))
        prefs.remove(dailyGoalKeyFor(profileId))
        prefs.remove(placementLevelKeyFor(profileId))
        prefs.remove(placementCeilingFreqKeyFor(profileId))
        prefs.remove(placementBaselineWordsKeyFor(profileId))
        prefs.remove(hasCompletedPlacementKeyFor(profileId))
        DictionaryMode.entries.forEach { m ->
            prefs.remove(placementLevelKeyFor(profileId, m))
            prefs.remove(placementCeilingFreqKeyFor(profileId, m))
            prefs.remove(placementBaselineWordsKeyFor(profileId, m))
            prefs.remove(hasCompletedPlacementKeyFor(profileId, m))
            prefs.remove(diagGrammarLevelKeyFor(profileId, m))
            prefs.remove(diagVocabLevelKeyFor(profileId, m))
            prefs.remove(diagListeningLevelKeyFor(profileId, m))
            prefs.remove(diagIeltsHighKeyFor(profileId, m))
            prefs.remove(diagTestedOutKeyFor(profileId, m))
            prefs.remove(diagWeakGrammarKeyFor(profileId, m))
            prefs.remove(diagVocabFloorKeyFor(profileId, m))
        }
        prefs.remove(senderTagKeyFor(profileId))
        prefs.remove(showNameOnShareCardsKeyFor(profileId))
        prefs.remove(streakShieldsKeyFor(profileId))
        prefs.remove(deletedFavoriteIdsKeyFor(profileId))
        prefs.remove(recentGrammarFsrsItemsKeyFor(profileId))
        prefs.remove(weeklyGoalDaysKeyFor(profileId))
        prefs.remove(learnerGoalTagKeyFor(profileId))
        prefs.remove(ifThenPlanKeyFor(profileId))
        prefs.remove(immersionLevelKeyFor(profileId))
        prefs.remove(sprinterExamTagKeyFor(profileId))
        prefs.remove(sprinterTargetEpochDayKeyFor(profileId))
        prefs.remove(recurringMistakesJsonKeyFor(profileId))
    }

    internal companion object {
        /** Offer the approved ladder while retaining an existing positive custom value. */
        fun dailyGoalOptions(current: Int): List<Int> {
            val ladder = listOf(5, 10, 15, 25, 35, 50)
            return if (current > 0 && current !in ladder) (ladder + current).sorted() else ladder
        }

        /** Cards/day for the 120-card exam deck, without addition overflow. */
        fun sprinterDailyPace(daysLeft: Long): Long {
            val days = daysLeft.coerceAtLeast(1L)
            val roundedUp = 120L / days + (if (120L % days == 0L) 0L else 1L)
            return roundedUp.coerceIn(5L, 50L)
        }

        /** Largest value of the 24-bit `senderTag` field (spec §6.1); zero is reserved/invalid. */
        const val MAX_SENDER_TAG = 0xFFFFFF

        private val SECURE_RANDOM: SecureRandom by lazy { SecureRandom() }

        /** A uniformly random valid 24-bit nonzero sender tag (spec §7). */
        internal fun generateSenderTag(random: SecureRandom = SECURE_RANDOM): Int {
            while (true) {
                val value = random.nextInt(MAX_SENDER_TAG + 1)
                if (value != 0) return value
            }
        }

        fun parseMode(raw: String?): DictionaryMode? = raw?.let { runCatching { DictionaryMode.valueOf(it) }.getOrNull() }

        /** Saved study mode, else TJ_EN. */
        fun resolveStudyMode(studyRaw: String?, dictionaryRaw: String?): DictionaryMode {
            return parseMode(studyRaw) ?: DictionaryMode.TJ_EN
        }

        // Fixed-width UTF-16 code units are injective even for unfamiliar profile IDs.
        internal fun practiceStudyModeEpochKeyName(profileId: String): String =
            "practice_study_mode_epoch_v1_" +
                profileId.map { it.code.toString(16).padStart(4, '0') }.joinToString("")

        fun recurringFocusWords(
            counts: Map<String, Int>,
            minCount: Int = 2,
            limit: Int = 8,
        ): List<String> = counts.entries
            .filter { it.value >= minCount && it.key.isNotBlank() }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(limit)
            .map { it.key }

        internal fun decodeMistakeCounts(raw: String?): Map<String, Int> {
            if (raw.isNullOrBlank()) return emptyMap()
            return runCatching {
                val obj = org.json.JSONObject(raw)
                buildMap {
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = obj.optInt(k, 0)
                        if (k.isNotBlank() && v > 0) put(k, v)
                    }
                }
            }.getOrDefault(emptyMap())
        }

        internal fun encodeMistakeCounts(counts: Map<String, Int>): String {
            val obj = org.json.JSONObject()
            counts.forEach { (k, v) -> obj.put(k, v) }
            return obj.toString()
        }
    }
}
