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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.shohlabs.langlearn.data.user.FavoritesBackup
import com.shohlabs.langlearn.domain.model.CefrLevel
import com.shohlabs.langlearn.domain.model.DelayedTransfer
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.LearningSlotKey
import com.shohlabs.langlearn.domain.model.LookupToUseRouteGuard
import com.shohlabs.langlearn.domain.model.TodayLearningSlot
import com.shohlabs.langlearn.domain.model.PlacementResult
import com.shohlabs.langlearn.domain.model.ProfileKind
import com.shohlabs.langlearn.domain.model.ProfileStatsSnapshot
import com.shohlabs.langlearn.domain.model.hasTransferText
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

typealias ProfileActivationToken = com.shohlabs.langlearn.domain.model.ProfileActivationToken

enum class ThemeSetting { SYSTEM, LIGHT, DARK }

enum class FontScaleSetting(val scale: Float) {
    SMALL(0.9f),
    MEDIUM(1.0f),
    LARGE(1.2f),
}

private val Context.settingsStore by preferencesDataStore(name = "settings")

/** App preferences and multi-learner profile registry backed by Jetpack DataStore. */
class SettingsRepository(private val store: DataStore<Preferences>) {

    constructor(context: Context) : this(context.settingsStore)

    internal val privatePreviewActivation = PrivatePreviewActivation.forStore(store)
    private val activationEpoch = StoreActivationEpoch.forStore(store)

    val storeInstanceId: String get() = activationEpoch.storeInstanceId

    /** The variant fence is an in-memory Debug guard and a stateless no-op in Release. */
    private suspend fun editProfiles(transform: suspend (MutablePreferences) -> Unit): Preferences =
        privatePreviewActivation.aroundMutation(drain = { store.edit {} }) {
            try {
                store.edit(transform)
            } finally {
                incrementGenerationLocked()
            }
        }

    private val modeKey = stringPreferencesKey("dictionary_mode")
    private val studyModeKey = stringPreferencesKey("study_mode")
    private val themeKey = stringPreferencesKey("theme")
    private val appLanguageKey = stringPreferencesKey("app_language")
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
    private val activeProfileIdKey = stringPreferencesKey("active_profile_id")
    private val profileStatsJsonKey = stringPreferencesKey("profile_stats_json")
    private val askWhoIsLearningKey = booleanPreferencesKey("ask_who_is_learning")
    private val lastProfileSwitchMsKey = longPreferencesKey("last_profile_switch_ms")

    // ZABONOMUZ v2 keys (Zero-Willpower, Accountless Sync, Ambient Learning, Ads & Plus)
    private val installIdKey = stringPreferencesKey("install_id_v2")
    private val installTimestampMsKey = longPreferencesKey("install_timestamp_ms_v2")
    private val weeklyGoalDaysKey = intPreferencesKey("weekly_goal_days_v2")
    private val routineAnchorKey = stringPreferencesKey("routine_anchor_v2")
    private val notificationsEnabledKey = booleanPreferencesKey("notifications_enabled_v2")
    private val notificationCadenceKey = stringPreferencesKey("notification_cadence_v2")
    private val ignoredNotificationCountKey = intPreferencesKey("ignored_notif_count_v2")
    private val lockScreenPrivateKey = booleanPreferencesKey("lock_screen_private_v2")
    private val autoLearnAllLookupsKey = booleanPreferencesKey("auto_learn_all_lookups_v2")
    private val aiMemoryEnabledKey = booleanPreferencesKey("ai_memory_enabled_v2")
    private val learnerGoalTagKey = stringPreferencesKey("learner_goal_tag_v2")
    private val plusActiveKey = booleanPreferencesKey("plus_active_v2")
    private val adsRemovedKey = booleanPreferencesKey("ads_removed_v2")
    private val adFreeUntilEpochMsKey = longPreferencesKey("ad_free_until_epoch_ms_v2")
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

    /** Keys only an existing install can have written; used to skip onboarding for upgraders. */
    private val legacyUsageMarkers: List<Preferences.Key<*>> = listOf(
        modeKey, themeKey, speechRateKey, fontScaleKey, dailyGoalKey, hasCompletedPlacementKey,
    )

    private fun studyModeKeyFor(profileId: String) = stringPreferencesKey("study_mode_$profileId")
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
    private val profileMutationMutex = Mutex()

    private val _profileActivationGeneration = MutableStateFlow(activationEpoch.currentGeneration())
    val profileActivationGeneration: StateFlow<Long> = _profileActivationGeneration.asStateFlow()

    @Volatile
    private var cachedActiveProfileId: String = LearnerProfile.DEFAULT_PROFILE_ID

    private fun incrementGenerationLocked(): Long {
        val next = activationEpoch.advance()
        _profileActivationGeneration.value = next
        return next
    }

    /** Captures a tap-time [ProfileActivationToken] synchronously before dispatching async work. */
    fun captureActivationToken(profileId: String = cachedActiveProfileId): ProfileActivationToken =
        ProfileActivationToken(
            storeInstanceId = storeInstanceId,
            profileId = profileId,
            generation = profileActivationGeneration.value,
        )

    /** Authoritatively reads the active profile and generation under the profile mutation lock. */
    suspend fun currentActivationToken(): ProfileActivationToken = profileMutationMutex.withLock {
        val active = resolveActiveProfile(store.data.first())
        ProfileActivationToken(
            storeInstanceId = storeInstanceId,
            profileId = active.id,
            generation = profileActivationGeneration.value,
        )
    }

    /** Returns `true` iff [token] matches the current store instance, active profile, and generation. */
    suspend fun isTokenLive(token: ProfileActivationToken): Boolean =
        token == currentActivationToken()

    /** Atomically advances [profileActivationGeneration] across backup/restore boundaries. */
    suspend fun bumpProfileActivationGeneration(): Long = profileMutationMutex.withLock {
        resolveActiveProfile(store.data.first())
        incrementGenerationLocked()
    }

    /** Explicit slot status read; preserves corrupt records and distinguishes inactive profiles. */
    private fun readSlotStatus(prefs: Preferences, key: LearningSlotKey): SlotLoadResult {
        if (resolveActiveProfile(prefs).id != key.profileId) return SlotLoadResult.InactiveProfile
        val raw = prefs.asMap()[stringPreferencesKey(TodayLearningSlotCodec.name(key))]
            ?: return SlotLoadResult.Ready(TodayLearningSlot(key))
        val decoded = (raw as? String)?.let { TodayLearningSlotCodec.decode(key, it) }
            ?: return SlotLoadResult.Corrupt
        return SlotLoadResult.Ready(decoded)
    }

    /** Only a missing value can start a new slot. Preserve unreadable records for recovery. */
    private fun readSlot(prefs: Preferences, key: LearningSlotKey): TodayLearningSlot? =
        (readSlotStatus(prefs, key) as? SlotLoadResult.Ready)?.slot

    internal suspend fun loadSlot(key: LearningSlotKey): TodayLearningSlot =
        readSlot(store.data.first(), key) ?: TodayLearningSlot(key)

    internal suspend fun loadSlotStatus(key: LearningSlotKey): SlotLoadResult =
        readSlotStatus(store.data.first(), key)

    /** Captures a live Debug adult activation token bound to `(storeInstanceId, profileId, generation)`. */
    internal suspend fun capturePrivatePreviewToken(): ProfileActivationToken? {
        val previewToken = privatePreviewActivation.currentTokenOrNull() ?: return null
        val gen = profileActivationGeneration.value
        val prefs = store.data.first()
        val active = resolveActiveProfile(prefs)
        if (active.isChild) return null
        val token = ProfileActivationToken(storeInstanceId, active.id, gen, previewToken)
        return token.takeIf(::isActivationTokenLive)
    }

    internal fun isActivationTokenLive(token: ProfileActivationToken): Boolean =
        token.storeInstanceId == storeInstanceId &&
            token.profileId.isNotBlank() &&
            token.activationGeneration > 0L &&
            token.activationGeneration == activationEpoch.currentGeneration() &&
            privatePreviewActivation.matches(token.previewToken)

    private sealed interface CommitCheck {
        data class Ready(val slot: TodayLearningSlot) : CommitCheck
        data class Stop(val result: FirstResponseCommitResult) : CommitCheck
    }

    private fun checkCommitEligibility(
        prefs: Preferences,
        token: ProfileActivationToken,
        key: LearningSlotKey,
    ): CommitCheck {
        if (key.profileId != token.profileId || !isActivationTokenLive(token)) {
            return CommitCheck.Stop(
                FirstResponseCommitResult.Rejected(FirstResponseCommitResult.RejectionReason.STALE_TOKEN),
            )
        }
        val active = resolveActiveProfile(prefs)
        if (active.id != token.profileId) {
            return CommitCheck.Stop(
                FirstResponseCommitResult.Rejected(FirstResponseCommitResult.RejectionReason.STALE_TOKEN),
            )
        }
        if (active.isChild) {
            return CommitCheck.Stop(
                FirstResponseCommitResult.Rejected(FirstResponseCommitResult.RejectionReason.INELIGIBLE_PROFILE),
            )
        }
        return when (val status = readSlotStatus(prefs, key)) {
            SlotLoadResult.Corrupt -> CommitCheck.Stop(FirstResponseCommitResult.CorruptPayload)
            SlotLoadResult.InactiveProfile -> CommitCheck.Stop(
                FirstResponseCommitResult.Rejected(FirstResponseCommitResult.RejectionReason.STALE_TOKEN),
            )
            is SlotLoadResult.Ready -> {
                val existing = status.slot.submission
                if (existing != null) CommitCheck.Stop(FirstResponseCommitResult.AlreadyCommitted(existing))
                else CommitCheck.Ready(status.slot)
            }
        }
    }

    /**
     * Durable commit-before-reveal barrier for the first unaided response (`LU-03`).
     *
     * Performs pre-write validation, writes atomically to DataStore via [persistenceHook],
     * and re-verifies [isActivationTokenLive] + active adult profile immediately after write.
     * If post-write authorization recheck fails, refuses success while preserving the committed
     * record on disk so retries see the immutable original and grant no fresh success.
     */
    internal suspend fun commitFirstResponse(
        token: ProfileActivationToken,
        key: LearningSlotKey,
        firstAttempt: String,
        nowMs: Long,
        maxUtf16Units: Int = 2_000,
        persistenceHook: (suspend (suspend () -> Unit) -> Unit)? = null,
    ): FirstResponseCommitResult {
        if (firstAttempt.isBlank() || firstAttempt.length > maxUtf16Units) {
            return FirstResponseCommitResult.Rejected(FirstResponseCommitResult.RejectionReason.INVALID_RESPONSE)
        }
        when (val preCheck = checkCommitEligibility(store.data.first(), token, key)) {
            is CommitCheck.Stop -> return preCheck.result
            is CommitCheck.Ready -> Unit
        }

        var writeOutcome: FirstResponseCommitResult? = null
        val performWrite: suspend () -> Unit = {
            store.edit { prefs ->
                val slot = when (val check = checkCommitEligibility(prefs, token, key)) {
                    is CommitCheck.Stop -> {
                        writeOutcome = check.result
                        return@edit
                    }
                    is CommitCheck.Ready -> check.slot
                }
                val updated = slot.edit(firstAttempt).submitFirst(nowMs)
                val committed = updated.submission ?: run {
                    writeOutcome = FirstResponseCommitResult.Rejected(
                        FirstResponseCommitResult.RejectionReason.INVALID_RESPONSE,
                    )
                    return@edit
                }
                prefs[stringPreferencesKey(TodayLearningSlotCodec.name(key))] =
                    TodayLearningSlotCodec.encode(updated)
                writeOutcome = FirstResponseCommitResult.Committed(committed)
            }
        }

        try {
            if (persistenceHook != null) {
                persistenceHook(performWrite)
            } else {
                performWrite()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            return FirstResponseCommitResult.WriteFailed(failure)
        }

        val outcome = writeOutcome ?: return FirstResponseCommitResult.WriteFailed(
            IllegalStateException("Persistence hook did not complete write"),
        )
        if (outcome !is FirstResponseCommitResult.Committed) {
            return outcome
        }

        // Post-write authorization recheck: verify token and active adult profile are still live.
        if (!isActivationTokenLive(token)) {
            return FirstResponseCommitResult.StaleAfterWrite
        }
        val postPrefs = store.data.first()
        val postActive = resolveActiveProfile(postPrefs)
        if (!isActivationTokenLive(token) || postActive.id != token.profileId || postActive.isChild) {
            return FirstResponseCommitResult.StaleAfterWrite
        }
        return outcome
    }

    private fun readDelayedTransferStatus(
        prefs: Preferences,
        scope: DelayedTransfer.Scope,
    ): DelayedTransferLoadResult {
        if (!scope.valid()) return DelayedTransferLoadResult.Corrupt
        if (resolveActiveProfile(prefs).id != scope.profileId) {
            return DelayedTransferLoadResult.InactiveProfile
        }
        val raw = prefs.asMap()[stringPreferencesKey(DelayedTransferCodec.name(scope))]
            ?: return DelayedTransferLoadResult.Absent
        val decoded = (raw as? String)?.let { DelayedTransferCodec.decode(scope, it) }
            ?: return DelayedTransferLoadResult.Corrupt
        val transfer = DelayedTransfer.fromRecord(decoded)
            ?: return DelayedTransferLoadResult.Corrupt
        return DelayedTransferLoadResult.Ready(transfer)
    }

    internal suspend fun loadDelayedTransferStatus(scope: DelayedTransfer.Scope): DelayedTransferLoadResult =
        readDelayedTransferStatus(store.data.first(), scope)

    private enum class AuthBlock { STALE_TOKEN, INELIGIBLE_PROFILE }

    private fun checkTokenAuthorization(
        prefs: Preferences,
        token: ProfileActivationToken,
        profileId: String,
    ): AuthBlock? {
        if (profileId != token.profileId || !isActivationTokenLive(token)) return AuthBlock.STALE_TOKEN
        val active = resolveActiveProfile(prefs)
        return when {
            active.id != token.profileId -> AuthBlock.STALE_TOKEN
            active.isChild -> AuthBlock.INELIGIBLE_PROFILE
            else -> null
        }
    }

    private suspend fun verifyPostWriteToken(token: ProfileActivationToken): Boolean {
        if (!isActivationTokenLive(token)) return false
        val postPrefs = store.data.first()
        return checkTokenAuthorization(postPrefs, token, token.profileId) == null
    }

    private suspend fun <R> runFencedTransferHook(
        persistenceHook: (suspend (suspend () -> Unit) -> Unit)?,
        performWrite: suspend () -> Unit,
        readOutcome: () -> R?,
        onFailure: (Throwable) -> R,
        missingMessage: String,
    ): R {
        try {
            if (persistenceHook != null) persistenceHook(performWrite) else performWrite()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            return onFailure(failure)
        }
        return readOutcome() ?: onFailure(IllegalStateException(missingMessage))
    }

    /**
     * Deduplicated D7 schedule creation (`LU-04`). Persists only to the independent D7 record key,
     * never writes original evidence, XP, FSRS, streak, mastery, or audio credit, and never
     * overwrites an existing schedule's initial qualifying timestamp or 7-day deadline.
     */
    internal suspend fun scheduleDelayedTransfer(
        token: ProfileActivationToken,
        first: DelayedTransfer.VettedFirst,
        probe: DelayedTransfer.VettedProbe,
        persistenceHook: (suspend (suspend () -> Unit) -> Unit)? = null,
    ): DelayedTransferScheduleResult {
        val candidate = DelayedTransfer.schedule(first, probe)
            ?: return DelayedTransferScheduleResult.Rejected(
                DelayedTransferScheduleResult.RejectionReason.INVALID_EVIDENCE_OR_PROBE,
            )
        return scheduleTransferInternal(
            token = token,
            scope = first.scope,
            buildCandidate = { candidate },
            persistenceHook = persistenceHook,
        )
    }

    /**
     * Schedules an independent D7 record from Packet 2's committed [TodayLearningSlot.Submission],
     * deduplicated per scope so retries retain the original qualifying timestamp and deadline.
     */
    internal suspend fun scheduleDelayedTransferFromSlot(
        token: ProfileActivationToken,
        scope: DelayedTransfer.Scope,
        originalContextId: String,
        probe: DelayedTransfer.VettedProbe,
        attemptId: String? = null,
        persistenceHook: (suspend (suspend () -> Unit) -> Unit)? = null,
    ): DelayedTransferScheduleResult {
        if (!scope.valid() || scope != probe.scope || !originalContextId.hasTransferText()) {
            return DelayedTransferScheduleResult.Rejected(
                DelayedTransferScheduleResult.RejectionReason.INVALID_EVIDENCE_OR_PROBE,
            )
        }
        return scheduleTransferInternal(
            token = token,
            scope = scope,
            buildCandidate = { prefs ->
                when (val slotStatus = readSlotStatus(prefs, scope.toLearningSlotKey())) {
                    SlotLoadResult.Corrupt -> throw CorruptSlotSignal()
                    SlotLoadResult.InactiveProfile -> null
                    is SlotLoadResult.Ready -> {
                        val submission = slotStatus.slot.submission ?: return@scheduleTransferInternal null
                        val resolvedAttemptId = attemptId
                            ?: DelayedTransfer.VettedFirst.defaultAttemptId(scope, submission)
                        val vettedFirst = DelayedTransfer.VettedFirst.fromSubmission(
                            scope = scope,
                            submission = submission,
                            originalContextId = originalContextId,
                            attemptId = resolvedAttemptId,
                        ) ?: return@scheduleTransferInternal null
                        DelayedTransfer.schedule(vettedFirst, probe)
                    }
                }
            },
            persistenceHook = persistenceHook,
        )
    }

    private class CorruptSlotSignal : Exception()

    private suspend fun scheduleTransferInternal(
        token: ProfileActivationToken,
        scope: DelayedTransfer.Scope,
        buildCandidate: (Preferences) -> DelayedTransfer?,
        persistenceHook: (suspend (suspend () -> Unit) -> Unit)?,
    ): DelayedTransferScheduleResult {
        fun checkPreOrTx(prefs: Preferences): DelayedTransferScheduleResult? {
            checkTokenAuthorization(prefs, token, scope.profileId)?.let { block ->
                val reason = when (block) {
                    AuthBlock.STALE_TOKEN -> DelayedTransferScheduleResult.RejectionReason.STALE_TOKEN
                    AuthBlock.INELIGIBLE_PROFILE -> DelayedTransferScheduleResult.RejectionReason.INELIGIBLE_PROFILE
                }
                return DelayedTransferScheduleResult.Rejected(reason)
            }
            return when (val status = readDelayedTransferStatus(prefs, scope)) {
                DelayedTransferLoadResult.Corrupt -> DelayedTransferScheduleResult.CorruptPayload
                DelayedTransferLoadResult.InactiveProfile -> DelayedTransferScheduleResult.Rejected(
                    DelayedTransferScheduleResult.RejectionReason.STALE_TOKEN,
                )
                is DelayedTransferLoadResult.Ready ->
                    DelayedTransferScheduleResult.AlreadyScheduled(status.transfer)
                DelayedTransferLoadResult.Absent -> null
            }
        }

        val initialPrefs = store.data.first()
        checkPreOrTx(initialPrefs)?.let { return it }
        try {
            if (buildCandidate(initialPrefs) == null) {
                return DelayedTransferScheduleResult.Rejected(
                    DelayedTransferScheduleResult.RejectionReason.INVALID_EVIDENCE_OR_PROBE,
                )
            }
        } catch (_: CorruptSlotSignal) {
            return DelayedTransferScheduleResult.CorruptPayload
        }

        var writeOutcome: DelayedTransferScheduleResult? = null
        val performWrite: suspend () -> Unit = {
            store.edit { prefs ->
                checkPreOrTx(prefs)?.let { stop ->
                    writeOutcome = stop
                    return@edit
                }
                val created = try {
                    buildCandidate(prefs)
                } catch (_: CorruptSlotSignal) {
                    writeOutcome = DelayedTransferScheduleResult.CorruptPayload
                    return@edit
                }
                if (created == null) {
                    writeOutcome = DelayedTransferScheduleResult.Rejected(
                        DelayedTransferScheduleResult.RejectionReason.INVALID_EVIDENCE_OR_PROBE,
                    )
                    return@edit
                }
                prefs[stringPreferencesKey(DelayedTransferCodec.name(scope))] =
                    DelayedTransferCodec.encode(created.toRecord())
                writeOutcome = DelayedTransferScheduleResult.Scheduled(created)
            }
        }

        val outcome = runFencedTransferHook(
            persistenceHook = persistenceHook,
            performWrite = performWrite,
            readOutcome = { writeOutcome },
            onFailure = { DelayedTransferScheduleResult.WriteFailed(it) },
            missingMessage = "Persistence hook did not complete D7 schedule write",
        )
        if (outcome !is DelayedTransferScheduleResult.Scheduled) return outcome
        return if (verifyPostWriteToken(token)) outcome else DelayedTransferScheduleResult.StaleAfterWrite
    }

    private fun checkDueTransfer(
        prefs: Preferences,
        token: ProfileActivationToken,
        scope: DelayedTransfer.Scope,
        nowMs: Long,
        onError: (DelayedTransferCommitResult.RejectionReason) -> Unit,
        onCorrupt: () -> Unit,
        onAlreadyCommitted: (DelayedTransfer.Evidence) -> Boolean,
    ): DelayedTransfer? {
        checkTokenAuthorization(prefs, token, scope.profileId)?.let { block ->
            val reason = when (block) {
                AuthBlock.STALE_TOKEN -> DelayedTransferCommitResult.RejectionReason.STALE_TOKEN
                AuthBlock.INELIGIBLE_PROFILE -> DelayedTransferCommitResult.RejectionReason.INELIGIBLE_PROFILE
            }
            onError(reason)
            return null
        }
        return when (val status = readDelayedTransferStatus(prefs, scope)) {
            DelayedTransferLoadResult.Corrupt -> {
                onCorrupt()
                null
            }
            DelayedTransferLoadResult.InactiveProfile -> {
                onError(DelayedTransferCommitResult.RejectionReason.STALE_TOKEN)
                null
            }
            DelayedTransferLoadResult.Absent -> {
                onError(DelayedTransferCommitResult.RejectionReason.NOT_SCHEDULED)
                null
            }
            is DelayedTransferLoadResult.Ready -> {
                val existing = status.transfer.committed(scope)
                when {
                    existing != null && onAlreadyCommitted(existing) -> null
                    nowMs < status.transfer.dueAtEpochMs -> {
                        onError(DelayedTransferCommitResult.RejectionReason.NOT_DUE)
                        null
                    }
                    else -> status.transfer
                }
            }
        }
    }

    /**
     * Durable commit-before-reveal barrier for an independent unaided D7 transfer response (`LU-04`).
     * Guided attempts (`wasUnaided = false`) are rejected from creating independent evidence.
     * Never modifies original `TodayLearningSlot`, XP, FSRS, streak, mastery, or audio credit.
     */
    internal suspend fun commitDelayedTransfer(
        token: ProfileActivationToken,
        scope: DelayedTransfer.Scope,
        response: String,
        nowMs: Long,
        wasUnaided: Boolean = true,
        persistenceHook: (suspend (suspend () -> Unit) -> Unit)? = null,
    ): DelayedTransferCommitResult {
        if (!wasUnaided) {
            return DelayedTransferCommitResult.Rejected(
                DelayedTransferCommitResult.RejectionReason.GUIDED_NOT_INDEPENDENT,
            )
        }
        if (!response.hasTransferText() || response.length > DelayedTransfer.MAX_RESPONSE_UTF16_UNITS) {
            return DelayedTransferCommitResult.Rejected(
                DelayedTransferCommitResult.RejectionReason.INVALID_RESPONSE,
            )
        }

        fun checkReady(prefs: Preferences): Pair<DelayedTransfer?, DelayedTransferCommitResult?> {
            var stop: DelayedTransferCommitResult? = null
            val transfer = checkDueTransfer(
                prefs = prefs,
                token = token,
                scope = scope,
                nowMs = nowMs,
                onError = { stop = DelayedTransferCommitResult.Rejected(it) },
                onCorrupt = { stop = DelayedTransferCommitResult.CorruptPayload },
                onAlreadyCommitted = { existing ->
                    stop = DelayedTransferCommitResult.AlreadyCommitted(existing)
                    true
                },
            )
            return transfer to stop
        }

        checkReady(store.data.first()).second?.let { return it }

        var writeOutcome: DelayedTransferCommitResult? = null
        val performWrite: suspend () -> Unit = {
            store.edit { prefs ->
                val (current, stop) = checkReady(prefs)
                if (stop != null || current == null) {
                    writeOutcome = stop
                    return@edit
                }
                val updated = current.submit(scope, nowMs, response, wasUnaided = true)
                val evidence = updated.committed(scope) ?: run {
                    writeOutcome = DelayedTransferCommitResult.Rejected(
                        DelayedTransferCommitResult.RejectionReason.INVALID_RESPONSE,
                    )
                    return@edit
                }
                prefs[stringPreferencesKey(DelayedTransferCodec.name(scope))] =
                    DelayedTransferCodec.encode(updated.toRecord())
                writeOutcome = DelayedTransferCommitResult.Committed(
                    evidence = evidence,
                    executedSideEffects = emptySet(),
                )
            }
        }

        val outcome = runFencedTransferHook(
            persistenceHook = persistenceHook,
            performWrite = performWrite,
            readOutcome = { writeOutcome },
            onFailure = { DelayedTransferCommitResult.WriteFailed(it) },
            missingMessage = "Persistence hook did not complete D7 commit",
        )
        if (outcome !is DelayedTransferCommitResult.Committed) return outcome
        return if (verifyPostWriteToken(token)) outcome else DelayedTransferCommitResult.StaleAfterWrite
    }

    /**
     * Records a guided replay separately from independent unaided delayed transfer evidence.
     * Leaves [DelayedTransfer.committed] unchanged.
     */
    internal suspend fun recordGuidedDelayedTransferReplay(
        token: ProfileActivationToken,
        scope: DelayedTransfer.Scope,
        response: String,
        nowMs: Long,
        persistenceHook: (suspend (suspend () -> Unit) -> Unit)? = null,
    ): DelayedTransferGuidedReplayResult {
        if (!response.hasTransferText() || response.length > DelayedTransfer.MAX_RESPONSE_UTF16_UNITS) {
            return DelayedTransferGuidedReplayResult.Rejected(
                DelayedTransferCommitResult.RejectionReason.INVALID_RESPONSE,
            )
        }

        fun checkReady(prefs: Preferences): Pair<DelayedTransfer?, DelayedTransferGuidedReplayResult?> {
            var stop: DelayedTransferGuidedReplayResult? = null
            val transfer = checkDueTransfer(
                prefs = prefs,
                token = token,
                scope = scope,
                nowMs = nowMs,
                onError = { stop = DelayedTransferGuidedReplayResult.Rejected(it) },
                onCorrupt = { stop = DelayedTransferGuidedReplayResult.CorruptPayload },
                onAlreadyCommitted = { false },
            )
            return transfer to stop
        }

        checkReady(store.data.first()).second?.let { return it }

        var writeOutcome: DelayedTransferGuidedReplayResult? = null
        val performWrite: suspend () -> Unit = {
            store.edit { prefs ->
                val (current, stop) = checkReady(prefs)
                if (stop != null || current == null) {
                    writeOutcome = stop
                    return@edit
                }
                val updated = current.recordGuidedReplay(scope, nowMs, response)
                if (updated === current) {
                    writeOutcome = DelayedTransferGuidedReplayResult.Rejected(
                        DelayedTransferCommitResult.RejectionReason.INVALID_RESPONSE,
                    )
                    return@edit
                }
                prefs[stringPreferencesKey(DelayedTransferCodec.name(scope))] =
                    DelayedTransferCodec.encode(updated.toRecord())
                writeOutcome = DelayedTransferGuidedReplayResult.Recorded(updated)
            }
        }

        val outcome = runFencedTransferHook(
            persistenceHook = persistenceHook,
            performWrite = performWrite,
            readOutcome = { writeOutcome },
            onFailure = { DelayedTransferGuidedReplayResult.WriteFailed(it) },
            missingMessage = "Persistence hook did not complete D7 guided replay write",
        )
        if (outcome !is DelayedTransferGuidedReplayResult.Recorded) return outcome
        return if (verifyPostWriteToken(token)) outcome else DelayedTransferGuidedReplayResult.StaleAfterWrite
    }

    /** Apply domain edits atomically. Ignore stale events after a profile switch. */
    internal suspend fun updateSlot(
        key: LearningSlotKey,
        editSlot: (TodayLearningSlot) -> TodayLearningSlot,
    ): Boolean {
        var saved = false
        store.edit { prefs ->
            val current = readSlot(prefs, key) ?: return@edit
            val next = editSlot(current)
            require(next.key == key)
            require(current.submission == null || next.submission == current.submission)
            require(current.score == null || next.score == current.score)
            require(current.probeResponse == null || next.probeResponse == current.probeResponse)
            prefs[stringPreferencesKey(TodayLearningSlotCodec.name(key))] = TodayLearningSlotCodec.encode(next)
            saved = true
        }
        return saved
    }

    private fun resolveActiveProfile(prefs: Preferences): LearnerProfile {
        val list = FavoritesBackup.decodeProfileList(prefs[profilesJsonKey])
        val activeId = prefs[activeProfileIdKey]
        val resolved = list.firstOrNull { it.id == activeId } ?: list.first()
        cachedActiveProfileId = resolved.id
        return resolved
    }

    val profiles: Flow<List<LearnerProfile>> = store.data.map { prefs ->
        FavoritesBackup.decodeProfileList(prefs[profilesJsonKey])
    }

    val activeProfile: Flow<LearnerProfile> = store.data.map { prefs ->
        resolveActiveProfile(prefs)
    }

    val activeProfileId: Flow<String> = activeProfile.map { it.id }

    internal val activeProfileScope: Flow<LookupToUseRouteGuard.ProfileScope> = store.data.map { prefs ->
        LookupToUseRouteGuard.ProfileScope(
            profileId = resolveActiveProfile(prefs).id,
            activationGeneration = activationEpoch.currentGeneration(),
        )
    }

    val profileStats: Flow<Map<String, ProfileStatsSnapshot>> = store.data.map { prefs ->
        FavoritesBackup.decodeProfileStats(prefs[profileStatsJsonKey])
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
    val weeklyGoalDays: Flow<Int> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val scoped = prefs[weeklyGoalDaysKeyFor(profile.id)]
        val raw = scoped ?: if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[weeklyGoalDaysKey] else null
        (raw ?: 3).coerceIn(1, 7)
    }
    val routineAnchor: Flow<String> = store.data.map { prefs -> prefs[routineAnchorKey] ?: "evening" }
    val notificationsEnabled: Flow<Boolean> = store.data.map { prefs -> prefs[notificationsEnabledKey] ?: false }
    val notificationCadence: Flow<String> = store.data.map { prefs -> prefs[notificationCadenceKey] ?: "daily" }
    val ignoredNotificationCount: Flow<Int> = store.data.map { prefs -> prefs[ignoredNotificationCountKey] ?: 0 }
    val lockScreenPrivate: Flow<Boolean> = store.data.map { prefs -> prefs[lockScreenPrivateKey] ?: true }
    val autoLearnAllLookups: Flow<Boolean> = store.data.map { prefs -> prefs[autoLearnAllLookupsKey] ?: false }
    val aiMemoryEnabled: Flow<Boolean> = store.data.map { prefs -> prefs[aiMemoryEnabledKey] ?: true }
    val learnerGoalTag: Flow<String> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val scoped = prefs[learnerGoalTagKeyFor(profile.id)]
        val fallback = if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[learnerGoalTagKey] else null
        scoped ?: fallback ?: ""
    }
    val plusActive: Flow<Boolean> = store.data.map { prefs -> prefs[plusActiveKey] ?: false }
    val adsRemoved: Flow<Boolean> = store.data.map { prefs -> prefs[adsRemovedKey] ?: false }
    val adFreeUntilEpochMs: Flow<Long> = store.data.map { prefs -> prefs[adFreeUntilEpochMsKey] ?: 0L }
    val adsRemovedEffective: Flow<Boolean> = kotlinx.coroutines.flow.combine(
        store.data.map { it[adsRemovedKey] ?: false },
        adFreeUntilEpochMs,
        kotlinx.coroutines.flow.flow {
            while (true) {
                emit(System.currentTimeMillis())
                kotlinx.coroutines.delay(10_000L)
            }
        }
    ) { permanent, expiry, now ->
        permanent || now < expiry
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
    val analyticsOptIn: Flow<Boolean> = store.data.map { prefs -> prefs[analyticsOptInKey] ?: false }
    val trialStartEpochMs: Flow<Long> = store.data.map { prefs -> prefs[trialStartEpochMsKey] ?: 0L }
    val ifThenPlan: Flow<String> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val scoped = prefs[ifThenPlanKeyFor(profile.id)]
        val fallback = if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[ifThenPlanKey] else null
        scoped ?: fallback ?: ""
    }
    
    // WS-10 Immersion Mode & Today Recipe properties
    private val immersionLevelKey = stringPreferencesKey("immersion_level_v2")
    val immersionLevel: Flow<String> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val scoped = prefs[immersionLevelKeyFor(profile.id)]
        val fallback = if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[immersionLevelKey] else null
        scoped ?: fallback ?: "SUPPORT"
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
    suspend fun setRoutineAnchor(anchor: String) { store.edit { it[routineAnchorKey] = anchor } }
    suspend fun setNotificationsEnabled(enabled: Boolean) { store.edit { it[notificationsEnabledKey] = enabled } }
    suspend fun setNotificationCadence(cadence: String, ignoredCount: Int) {
        store.edit {
            it[notificationCadenceKey] = cadence
            it[ignoredNotificationCountKey] = ignoredCount
        }
    }
    suspend fun setLockScreenPrivate(priv: Boolean) { store.edit { it[lockScreenPrivateKey] = priv } }
    suspend fun setAutoLearnAllLookups(all: Boolean) { store.edit { it[autoLearnAllLookupsKey] = all } }
    suspend fun setAiMemoryEnabled(enabled: Boolean) { store.edit { it[aiMemoryEnabledKey] = enabled } }
    suspend fun setLearnerGoalTag(goal: String) {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            prefs[learnerGoalTagKeyFor(profile.id)] = goal
            if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) prefs[learnerGoalTagKey] = goal
        }
    }
    suspend fun setPlusEntitlement(plus: Boolean, adsRemoved: Boolean) {
        store.edit {
            it[plusActiveKey] = plus
            it[adsRemovedKey] = adsRemoved
        }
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

    val dailyGoal: Flow<Int> = store.data.map { prefs ->
        val profile = resolveActiveProfile(prefs)
        val scoped = prefs[dailyGoalKeyFor(profile.id)]
        val goal = if (scoped == null && profile.id == LearnerProfile.DEFAULT_PROFILE_ID) {
            prefs[dailyGoalKey] ?: profile.kind.defaultDailyGoal
        } else {
            scoped ?: profile.kind.defaultDailyGoal
        }
        if (goal > 0) goal else profile.kind.defaultDailyGoal
    }


    private fun englishPracticeResultKey(profileId: String, mode: DictionaryMode) =
        stringPreferencesKey("english_practice_result_v1_${profileId}_${mode.name}")

    fun englishPracticeResult(profileId: String, mode: DictionaryMode): Flow<String?> =
        store.data.map { prefs -> prefs[englishPracticeResultKey(profileId, mode)] }

    private fun englishPracticeDraftKey(profileId: String, mode: DictionaryMode) =
        stringPreferencesKey("english_practice_draft_v1_${profileId}_${mode.name}")

    fun englishPracticeDraft(profileId: String, mode: DictionaryMode): Flow<String?> =
        store.data.map { it[englishPracticeDraftKey(profileId, mode)] }

    suspend fun saveEnglishPracticeDraft(profileId: String, mode: DictionaryMode, value: String) {
        store.edit { prefs ->
            if (mode.partner == com.shohlabs.langlearn.domain.model.Language.ENGLISH &&
                resolveActiveProfile(prefs).let { it.id == profileId && resolveStudyMode(prefs, it) == mode }) {
                prefs[englishPracticeDraftKey(profileId, mode)] = value
            }
        }
    }

    suspend fun saveEnglishPracticeResult(profileId: String, mode: DictionaryMode, value: String): Boolean {
        var saved = false
        store.edit { prefs ->
            if (mode.partner == com.shohlabs.langlearn.domain.model.Language.ENGLISH &&
                resolveActiveProfile(prefs).let { it.id == profileId && resolveStudyMode(prefs, it) == mode }) {
                prefs[englishPracticeResultKey(profileId, mode)] = value
                prefs.remove(englishPracticeDraftKey(profileId, mode))
                saved = true
            }
        }
        return saved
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

    suspend fun setMode(mode: DictionaryMode) {
        store.edit { it[modeKey] = mode.name }
    }

    suspend fun setStudyMode(mode: DictionaryMode) {
        store.edit { prefs ->
            val profile = resolveActiveProfile(prefs)
            prefs[studyModeKeyFor(profile.id)] = mode.name
            if (profile.id == LearnerProfile.DEFAULT_PROFILE_ID) {
                prefs[studyModeKey] = mode.name
            }
        }
    }

    suspend fun setTheme(theme: ThemeSetting) {
        store.edit { it[themeKey] = theme.name }
    }

    suspend fun storedAppLanguageOrNull(): String? =
        AppLanguage.resolveSupported(store.data.first()[appLanguageKey])

    suspend fun setAppLanguage(code: String) {
        val resolved = AppLanguage.resolveSupported(code) ?: return
        store.edit { it[appLanguageKey] = resolved }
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
        store.edit { it[hasCompletedOnboardingKey] = done }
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

    /**
     * Adds a new local learner profile if the device has fewer than [LearnerProfile.MAX_PROFILES] (3).
     * Returns the created [LearnerProfile], or `null` when the 3-profile limit is already reached.
     */
    suspend fun addProfile(
        name: String,
        avatar: String,
        colorHex: String,
        kind: ProfileKind = ProfileKind.ADULT,
        switchToNew: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
    ): LearnerProfile? {
        val cleanName = name.trim().take(24).ifEmpty { LearnerProfile.DEFAULT_NAME }
        val cleanAvatar = avatar.takeIf { it.isNotBlank() } ?: LearnerProfile.DEFAULT_AVATAR
        val cleanColor = colorHex.takeIf { it.isNotBlank() } ?: LearnerProfile.DEFAULT_COLOR
        var created: LearnerProfile? = null
        profileMutationMutex.withLock {
            val updatedPrefs = privatePreviewActivation.aroundMutation(drain = { store.edit {} }) {
                store.edit { prefs ->
                    val current = FavoritesBackup.decodeProfileList(prefs[profilesJsonKey])
                    if (current.size >= LearnerProfile.MAX_PROFILES) return@edit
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
                    prefs[dailyGoalKeyFor(newId)] = kind.defaultDailyGoal
                    val defaultStudyMode = parseMode(prefs[modeKey]) ?: DictionaryMode.TJ_EN
                    prefs[studyModeKeyFor(newId)] = defaultStudyMode.name
                    if (switchToNew) {
                        prefs[activeProfileIdKey] = newId
                        prefs[lastProfileSwitchMsKey] = nowMs
                    }
                    created = profile
                }
            }
            if (created != null) {
                resolveActiveProfile(updatedPrefs)
                incrementGenerationLocked()
            }
        }
        return created
    }

    suspend fun updateProfile(
        id: String,
        name: String,
        avatar: String,
        colorHex: String,
        kind: ProfileKind,
    ) {
        val cleanName = name.trim().take(24).ifEmpty { LearnerProfile.DEFAULT_NAME }
        profileMutationMutex.withLock {
            var mutated = false
            val updatedPrefs = privatePreviewActivation.aroundMutation(drain = { store.edit {} }) {
                store.edit { prefs ->
                    val current = FavoritesBackup.decodeProfileList(prefs[profilesJsonKey])
                    if (current.none { it.id == id }) return@edit
                    mutated = true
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
                    prefs[profilesJsonKey] = FavoritesBackup.encodeProfileList(updated)
                }
            }
            if (mutated) {
                resolveActiveProfile(updatedPrefs)
                incrementGenerationLocked()
            }
        }
    }

    suspend fun switchProfile(id: String, nowMs: Long = System.currentTimeMillis()) {
        profileMutationMutex.withLock {
            var switched = false
            val updatedPrefs = privatePreviewActivation.aroundMutation(drain = { store.edit {} }) {
                store.edit { prefs ->
                    val current = FavoritesBackup.decodeProfileList(prefs[profilesJsonKey])
                    val exists = current.any { it.id == id }
                    if (exists) {
                        prefs[activeProfileIdKey] = id
                        prefs[lastProfileSwitchMsKey] = nowMs
                        switched = true
                    }
                }
            }
            if (switched) {
                resolveActiveProfile(updatedPrefs)
                incrementGenerationLocked()
            }
        }
    }

    /**
     * Deletes the profile with [id] if at least one other profile remains.
     * Returns `true` if deleted, `false` if it was the only profile or was not found.
     */
    suspend fun deleteProfile(id: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        var deleted = false
        profileMutationMutex.withLock {
            val updatedPrefs = privatePreviewActivation.aroundMutation(drain = { store.edit {} }) {
                store.edit { prefs ->
                    val current = FavoritesBackup.decodeProfileList(prefs[profilesJsonKey])
                    if (current.size <= 1 || current.none { it.id == id }) return@edit
                    val remaining = current.filterNot { it.id == id }
                    prefs[profilesJsonKey] = FavoritesBackup.encodeProfileList(remaining)
                    clearScopedKeys(prefs, id)
                    if (id == LearnerProfile.DEFAULT_PROFILE_ID) {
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
                    }
                    deleted = true
                }
            }
            if (deleted) {
                resolveActiveProfile(updatedPrefs)
                incrementGenerationLocked()
            }
        }
        return deleted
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
    ): LearnerProfile? {
        var resolved: LearnerProfile? = null
        profileMutationMutex.withLock {
            val updatedPrefs = privatePreviewActivation.aroundMutation(drain = { store.edit {} }) {
                store.edit { prefs ->
                    val current = FavoritesBackup.decodeProfileList(prefs[profilesJsonKey]).toMutableList()
                    val matchIndex = current.indexOfFirst { it.id == incoming.id }
                    val target: LearnerProfile = if (matchIndex >= 0) {
                        val existing = current[matchIndex]
                        val merged = existing.copy(
                            name = incoming.name.ifBlank { existing.name },
                            avatar = incoming.avatar.ifBlank { existing.avatar },
                            colorHex = incoming.colorHex.ifBlank { existing.colorHex },
                            kind = incoming.kind,
                        )
                        current[matchIndex] = merged
                        merged
                    } else if (current.size < LearnerProfile.MAX_PROFILES) {
                        current += incoming
                        incoming
                    } else {
                        return@edit
                    }
                prefs[profilesJsonKey] = FavoritesBackup.encodeProfileList(current)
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
                if (makeActive) {
                    prefs[activeProfileIdKey] = target.id
                }
                resolved = target
            }
            if (resolved != null) {
                resolveActiveProfile(updatedPrefs)
                incrementGenerationLocked()
            }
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
        prefs.remove(studyModeKeyFor(profileId))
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
        val prefix = TodayLearningSlotCodec.prefix(profileId)
        prefs.asMap().keys.filter { it.name.startsWith(prefix) }.forEach { prefs.remove(it) }
        val transferPrefix = DelayedTransferCodec.prefix(profileId)
        prefs.asMap().keys.filter { it.name.startsWith(transferPrefix) }.forEach { prefs.remove(it) }
    }

    internal companion object {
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
