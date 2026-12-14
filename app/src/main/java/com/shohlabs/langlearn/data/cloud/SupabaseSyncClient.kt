package com.shohlabs.langlearn.data.cloud

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class RemoteEconomyConfig(
    val inviterRewardCoins: Int = 30,
    val inviteeRewardCoins: Int = 30,
    val monthlyReferralCap: Int = 5,
    val attributionWindowDays: Int = 14,
    val dailyCoinCap: Int = 50,
    val hintCostCoins: Int = 5,
    val referralEnabled: Boolean = true,
    val dailyDueCap: Int = 25,
    val newUserAdGraceDays: Int = 3,
    val newUserAdGraceSessions: Int = 5,
    val interstitialMaxPerDay: Int = 4,
    val duelLeaguesEnabled: Boolean = false,
)

data class ReferralSummary(
    val code: String,
    val balance: Int,
    val qualifiedCount: Int,
    val pendingCount: Int,
)

data class AiAssistantResponse(
    val source: String,
    val label: String,
    val text: String,
)

data class StudyBuddyStatus(
    val buddyCode: String,
    val displayAlias: String,
    val weeklyActiveDays: Int,
    val weeklyGoalDays: Int,
    val partnerInstallId: String = "",
    val partnerCode: String = "",
    val partnerAlias: String = "",
    val partnerActiveDays: Int = 0,
    val partnerGoalDays: Int = 3,
    val lastNudgeNote: String = "",
    val canNudgeToday: Boolean = true,
)

/**
 * Zero-PII HTTP client for ZABONOMUZ's Supabase project (`ieefeasxkdnvbjdhqbzz`).
 * Uses public anon key only; never stores or transmits PII. All remote failures degrade gracefully offline.
 */
object SupabaseSyncClient {
    const val SUPABASE_URL = "https://ieefeasxkdnvbjdhqbzz.supabase.co"
    const val SUPABASE_ANON_KEY =
        "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImllZWZlYXN4a2RudmJqZGhxYnp6Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTY5MTYyMjQsImV4cCI6MjExMjQ5MjIyNH0.doCiXqjMkItcsPrcyfMNNMrUtXNW6QDsHlfnAAEwL4k"

    @Volatile
    var cachedConfig: RemoteEconomyConfig = RemoteEconomyConfig()
        private set

    fun sha256Hex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.trim().uppercase().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256RawHex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    suspend fun fetchRemoteConfigCached(settings: com.shohlabs.langlearn.data.settings.SettingsRepository): RemoteEconomyConfig {
        val (cachedRaw, fetchedAt) = settings.getCachedRemoteConfig()
        val now = System.currentTimeMillis()
        if (cachedRaw.isNotBlank()) {
            parseRemoteConfigArray(cachedRaw)?.let { cachedConfig = it }
            if (now - fetchedAt < 24L * 60L * 60L * 1000L) {
                return cachedConfig
            }
        }
        val fresh = fetchRemoteConfigRaw()
        if (fresh != null) {
            parseRemoteConfigArray(fresh)?.let {
                cachedConfig = it
                settings.saveCachedRemoteConfig(fresh, now)
            }
        }
        return cachedConfig
    }

    private fun parseRemoteConfigArray(raw: String): RemoteEconomyConfig? = runCatching {
        val arr = JSONArray(raw)
        var cfg = cachedConfig
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val key = item.optString("key")
            if (key == "duel_leagues_enabled") {
                val enabled = item.optBoolean("value_json", false)
                cfg = cfg.copy(duelLeaguesEnabled = enabled)
                continue
            }
            val v = item.optJSONObject("value_json") ?: continue
            cfg = when (key) {
                "economy" -> cfg.copy(
                    inviterRewardCoins = v.optInt("inviter_reward_coins", cfg.inviterRewardCoins),
                    inviteeRewardCoins = v.optInt("invitee_reward_coins", cfg.inviteeRewardCoins),
                    monthlyReferralCap = v.optInt("monthly_referral_cap", cfg.monthlyReferralCap),
                    attributionWindowDays = v.optInt("attribution_window_days", cfg.attributionWindowDays),
                    dailyCoinCap = v.optInt("daily_coin_cap", cfg.dailyCoinCap),
                    hintCostCoins = v.optInt("hint_cost_coins", cfg.hintCostCoins),
                    referralEnabled = v.optBoolean("referral_enabled", cfg.referralEnabled),
                )
                "learning" -> cfg.copy(
                    dailyDueCap = v.optInt("daily_due_cap", cfg.dailyDueCap),
                )
                "ads" -> cfg.copy(
                    newUserAdGraceDays = v.optInt("new_user_ad_grace_days", cfg.newUserAdGraceDays),
                    newUserAdGraceSessions = v.optInt("new_user_ad_grace_sessions", cfg.newUserAdGraceSessions),
                    interstitialMaxPerDay = v.optInt("interstitial_max_per_day", cfg.interstitialMaxPerDay),
                )
                else -> cfg
            }
        }
        cfg
    }.getOrNull()

    private suspend fun fetchRemoteConfigRaw(): String? = withContext(Dispatchers.IO) {
        runCatching { get("/rest/v1/remote_config?select=key,value_json") }.getOrNull()
    }

    suspend fun fetchRemoteConfig(): RemoteEconomyConfig = withContext(Dispatchers.IO) {
        runCatching {
            val raw = get("/rest/v1/remote_config?select=key,value_json") ?: return@runCatching cachedConfig
            parseRemoteConfigArray(raw)?.also { cachedConfig = it } ?: cachedConfig
        }.getOrDefault(cachedConfig)
    }

    suspend fun getOrCreateReferralCode(installId: String): ReferralSummary? = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("p_install_id", installId)
            val raw = post("/rest/v1/rpc/get_or_create_referral_code", body.toString()) ?: return@runCatching null
            val arr = JSONArray(raw)
            if (arr.length() == 0) return@runCatching null
            val o = arr.getJSONObject(0)
            ReferralSummary(
                code = o.optString("code"),
                balance = o.optInt("balance"),
                qualifiedCount = o.optInt("qualified_count"),
                pendingCount = o.optInt("pending_count"),
            )
        }.getOrNull()
    }

    suspend fun trackReferralEvent(code: String, actorInstallId: String?, eventType: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = JSONObject()
                    .put("p_code", code)
                    .put("p_actor_install_id", actorInstallId ?: JSONObject.NULL)
                    .put("p_event_type", eventType)
                post("/rest/v1/rpc/track_referral_event", body.toString()) != null
            }.getOrDefault(false)
        }

    suspend fun activateQualifiedReferral(inviteeInstallId: String, code: String, promptsCompleted: Int): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = JSONObject()
                    .put("p_invitee_install_id", inviteeInstallId)
                    .put("p_code", code)
                    .put("p_prompts_completed", promptsCompleted)
                val raw = post("/rest/v1/rpc/activate_qualified_referral", body.toString()) ?: return@runCatching false
                JSONObject(raw).optBoolean("credited", false)
            }.getOrDefault(false)
        }

    data class CoinRpcResult(
        val reachable: Boolean,
        val ok: Boolean,
        val reason: String? = null,
    )

    suspend fun recordCoinTransactionDetailed(
        installId: String,
        amount: Int,
        kind: String,
        reason: String,
        idempotencyKey: String,
    ): CoinRpcResult = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("p_install_id", installId)
                .put("p_amount", amount)
                .put("p_kind", kind)
                .put("p_reason", reason)
                .put("p_idempotency_key", idempotencyKey)
            val raw = post("/rest/v1/rpc/record_coin_transaction", body.toString())
                ?: return@runCatching CoinRpcResult(reachable = false, ok = false)
            val obj = JSONObject(raw)
            CoinRpcResult(
                reachable = true,
                ok = obj.optBoolean("ok", false),
                reason = obj.optString("reason").takeIf { it.isNotBlank() },
            )
        }.getOrElse { CoinRpcResult(reachable = false, ok = false) }
    }

    suspend fun recordCoinTransaction(
        installId: String,
        amount: Int,
        kind: String,
        reason: String,
        idempotencyKey: String,
    ): Boolean = recordCoinTransactionDetailed(installId, amount, kind, reason, idempotencyKey).ok

    data class BatchCoinItem(
        val idempotencyKey: String,
        val amount: Int,
        val kind: String,
        val reason: String,
    )

    suspend fun recordCoinTransactionsBatch(
        installId: String,
        items: List<BatchCoinItem>,
    ): Map<String, Boolean>? = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext emptyMap()
        runCatching {
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(
                    JSONObject()
                        .put("idempotency_key", item.idempotencyKey)
                        .put("amount", item.amount)
                        .put("kind", item.kind)
                        .put("reason", item.reason),
                )
            }
            val body = JSONObject()
                .put("p_install_id", installId)
                .put("p_items", arr)
            val raw = post("/rest/v1/rpc/record_coin_transactions_batch", body.toString())
                ?: return@runCatching null
            val obj = JSONObject(raw)
            if (!obj.optBoolean("ok", false)) return@runCatching null
            val resArr = obj.optJSONArray("results") ?: return@runCatching emptyMap<String, Boolean>()
            buildMap<String, Boolean> {
                for (i in 0 until resArr.length()) {
                    val r = resArr.getJSONObject(i)
                    val key = r.optString("idempotency_key")
                    if (key.isNotBlank()) put(key, r.optBoolean("ok", false))
                }
            }
        }.getOrNull()
    }

    suspend fun submitContentFeedback(
        installId: String?,
        entryId: Long?,
        headword: String?,
        feedbackType: String,
        payloadJson: JSONObject,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("p_install_id", installId ?: JSONObject.NULL)
                .put("p_entry_id", entryId ?: JSONObject.NULL)
                .put("p_headword", headword ?: JSONObject.NULL)
                .put("p_feedback_type", feedbackType)
                .put("p_payload", payloadJson)
            post("/rest/v1/rpc/submit_content_feedback", body.toString()) != null
        }.getOrDefault(false)
    }

    suspend fun pushSyncSnapshot(syncCode: String, payloadJsonString: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("p_sync_code_hash", sha256Hex(syncCode))
                .put("p_payload_json", JSONObject(payloadJsonString))
            post("/rest/v1/rpc/push_sync_snapshot", body.toString()) != null
        }.getOrDefault(false)
    }

    suspend fun pullSyncSnapshot(syncCode: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("p_sync_code_hash", sha256Hex(syncCode))
            val raw = post("/rest/v1/rpc/pull_sync_snapshot", body.toString()) ?: return@runCatching null
            val obj = JSONObject(raw)
            if (obj.optBoolean("found", false)) obj.optJSONObject("payload")?.toString() else null
        }.getOrNull()
    }

    suspend fun askAiAssistant(
        action: String,
        headword: String,
        targetLang: String,
        baseLang: String,
        pos: String?,
        translations: List<String>,
        example: String?,
        learnerLevel: String,
        learnerGoal: String,
        userInput: String? = null,
        compareWith: String? = null,
        scenario: String? = null,
        turnIndex: Int = 0,
        grammarTopicId: String? = null,
        grammarRule: String? = null,
        rubric: List<String> = emptyList(),
        modelAnswer: String? = null,
    ): AiAssistantResponse = withContext(Dispatchers.IO) {
        val online = runCatching {
            val body = JSONObject()
                .put("action", action)
                .put("headword", headword)
                .put("targetLang", targetLang)
                .put("baseLang", baseLang)
                .put("pos", pos.orEmpty())
                .put("translations", JSONArray(translations))
                .put("example", example.orEmpty())
                .put("learnerLevel", learnerLevel)
                .put("learnerGoal", learnerGoal)
                .put("userInput", userInput.orEmpty())
                .put("compareWith", compareWith.orEmpty())
                .put("scenario", scenario ?: "cafe")
                .put("turnIndex", turnIndex)
                .put("grammarTopicId", grammarTopicId.orEmpty())
                .put("grammarRule", grammarRule.orEmpty())
                .put("rubric", JSONArray(rubric))
                .put("modelAnswer", modelAnswer.orEmpty())
            val raw = post("/functions/v1/ai-assistant", body.toString()) ?: return@runCatching null
            val obj = JSONObject(raw)
            val txt = obj.optString("text")
            if (txt.isBlank()) null else AiAssistantResponse(
                source = obj.optString("source", "ai_grounded"),
                label = obj.optString("label", "AI Assistant"),
                text = txt,
            )
        }.getOrNull()
        online ?: offlineGroundedFallback(
            action, headword, pos, translations, example, baseLang, targetLang, learnerLevel, learnerGoal, userInput, compareWith, scenario ?: "cafe",
            rubric = rubric,
            modelAnswer = modelAnswer,
            grammarRule = grammarRule,
        )
    }

    suspend fun upsertStudyBuddyProfile(
        installId: String,
        buddyCode: String,
        displayAlias: String,
        weeklyActiveDays: Int,
        weeklyGoalDays: Int,
        lastActiveDay: String?,
    ): StudyBuddyStatus? = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("p_install_id", installId)
                .put("p_buddy_code", buddyCode)
                .put("p_display_alias", displayAlias)
                .put("p_weekly_active_days", weeklyActiveDays)
                .put("p_weekly_goal_days", weeklyGoalDays)
                .put("p_last_active_day", lastActiveDay ?: JSONObject.NULL)
            val raw = post("/rest/v1/rpc/upsert_study_buddy_profile", body.toString()) ?: return@runCatching null
            val arr = JSONArray(raw)
            if (arr.length() == 0) return@runCatching null
            val o = arr.getJSONObject(0)
            StudyBuddyStatus(
                buddyCode = o.optString("buddy_code", buddyCode),
                displayAlias = o.optString("display_alias", displayAlias),
                weeklyActiveDays = o.optInt("weekly_active_days", weeklyActiveDays),
                weeklyGoalDays = o.optInt("weekly_goal_days", weeklyGoalDays),
            )
        }.getOrNull()
    }

    suspend fun linkStudyBuddy(myInstallId: String, partnerBuddyCode: String): StudyBuddyStatus? =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = JSONObject()
                    .put("p_my_install_id", myInstallId)
                    .put("p_partner_buddy_code", partnerBuddyCode)
                val raw = post("/rest/v1/rpc/link_study_buddy", body.toString()) ?: return@runCatching null
                val arr = JSONArray(raw)
                if (arr.length() == 0) return@runCatching null
                val o = arr.getJSONObject(0)
                StudyBuddyStatus(
                    buddyCode = partnerBuddyCode,
                    displayAlias = "",
                    weeklyActiveDays = 0,
                    weeklyGoalDays = 3,
                    partnerInstallId = o.optString("partner_install_id"),
                    partnerCode = o.optString("partner_code"),
                    partnerAlias = o.optString("partner_alias", "Buddy"),
                    partnerActiveDays = o.optInt("partner_active_days"),
                    partnerGoalDays = o.optInt("partner_goal_days", 3),
                    lastNudgeNote = o.optString("last_nudge_note"),
                    canNudgeToday = o.optBoolean("can_nudge_today", true),
                )
            }.getOrNull()
        }

    suspend fun sendBuddyNudge(fromInstallId: String, toInstallId: String, note: String = "Keep going — 1 card today!"): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = JSONObject()
                    .put("p_from_install_id", fromInstallId)
                    .put("p_to_install_id", toInstallId)
                    .put("p_note", note)
                val raw = post("/rest/v1/rpc/send_buddy_nudge", body.toString()) ?: return@runCatching false
                JSONObject(raw).optBoolean("sent", false)
            }.getOrDefault(false)
        }

    suspend fun logAnonymousFunnelEvent(
        installId: String,
        eventName: String,
        props: JSONObject = JSONObject(),
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("install_hash", sha256Hex(installId).take(24))
                .put("event_name", eventName)
                .put("props", props)
            post("/rest/v1/anonymous_funnel_events", body.toString()) != null
        }.getOrDefault(false)
    }

    fun offlineGroundedFallback(
        action: String,
        headword: String,
        pos: String?,
        translations: List<String>,
        example: String?,
        baseLang: String,
        targetLang: String,
        learnerLevel: String,
        learnerGoal: String,
        userInput: String?,
        compareWith: String?,
        scenario: String = "cafe",
        rubric: List<String> = emptyList(),
        modelAnswer: String? = null,
        grammarRule: String? = null,
    ): AiAssistantResponse {
        val meanings = if (translations.isEmpty()) "—" else translations.joinToString(", ")
        val text = when {
            action == "grammar_write_coach" -> {
                val words = userInput?.trim()?.split(Regex("\\s+"))?.count { it.isNotEmpty() } ?: 0
                val checklist = if (rubric.isNotEmpty()) {
                    "\nChecklist:\n" + rubric.joinToString("\n") { "• $it" }
                } else ""
                val ruleLine = grammarRule?.trim()?.takeIf { it.isNotEmpty() }?.let { "\nRule reminder: ${it.take(180)}" }.orEmpty()
                val modelLine = modelAnswer?.trim()?.takeIf { it.isNotEmpty() }?.let { "\nModel pattern: $it" }.orEmpty()
                "Draft ($words words) received for $headword ($learnerLevel).$checklist$ruleLine$modelLine"
            }
            action == "roleplay" -> {
                val promptLine = if (targetLang == "ru") {
                    "Здравствуйте! Как я могу вам помочь?"
                } else {
                    "Hello! How can I help you today?"
                }
                val praise = if (!userInput.isNullOrBlank()) "✓ Good line: \"$userInput\".\n\n" else ""
                "${praise}✍️ WRITTEN ROLE-PLAY — ${scenario.uppercase()}\nPartner: \"$promptLine\"\n💡 Try answering with 1 short written sentence using \"$headword\"."
            }
            action == "explain_mistake" -> {
                val expected = compareWith?.trim()?.takeIf { it.isNotEmpty() } ?: translations.firstOrNull() ?: headword
                val attempt = userInput?.trim().orEmpty()
                val exLine = if (!example.isNullOrBlank()) "\nVerified example: $example" else ""
                if (attempt.isNotEmpty() && kotlin.math.abs(attempt.length - expected.length) <= 2 &&
                    attempt.lowercase().take(2) == expected.lowercase().take(2)
                ) {
                    "You wrote \"$attempt\" — very close to \"$expected\" for \"$headword\". Check the exact spelling.$exLine"
                } else {
                    "For \"$headword\" (${pos ?: "word"}: $meanings), this prompt expects \"$expected\" rather than \"${attempt.ifEmpty { "—" }}\".$exLine"
                }
            }
            action == "compare" && !compareWith.isNullOrBlank() ->
                "\"$headword\" (${pos ?: "word"}: $meanings) vs \"$compareWith\" — focus on the verified primary meaning \"${translations.firstOrNull().orEmpty()}\" for your $learnerGoal goal."
            action == "correct" && !userInput.isNullOrBlank() ->
                if (userInput.contains(headword, ignoreCase = true)) {
                    "Nice sentence using \"$headword\" ($meanings). Check word order for level $learnerLevel."
                } else {
                    "Try placing \"$headword\" ($meanings) directly in your sentence.${if (!example.isNullOrBlank()) "\nVerified example: $example" else ""}"
                }
            baseLang == "ru" ->
                "«$headword» (${pos ?: "слово"}, ~$learnerLevel): проверенные значения — $meanings.${if (!example.isNullOrBlank()) "\nПример: $example" else ""}\nСовет: составьте одну короткую фразу для цели «${learnerGoal.ifBlank { "общение" }}»."
            baseLang == "uz" ->
                "«$headword» (${pos ?: "soʻz"}, ~$learnerLevel): tasdiqlangan maʼnolari — $meanings.${if (!example.isNullOrBlank()) "\nMisol: $example" else ""}\nMaslahat: bugun shu soʻz bilan bitta qisqa gap tuzing."
            else ->
                "\"$headword\" (${pos ?: "word"}, ~$learnerLevel): verified meanings are $meanings.${if (!example.isNullOrBlank()) "\nExample: $example" else ""}\nTip: recall it once in a short phrase today."
        }
        return AiAssistantResponse(
            source = "offline_grounded",
            label = when (action) {
                "roleplay" -> "Written Role-Play Coach"
                "grammar_write_coach" -> "AI Writing Coach (Offline)"
                else -> "AI Assistant (Offline Verified)"
            },
            text = text,
        )
    }

    data class RemoteDuelMatch(
        val id: String,
        val language: String,
        val mode: String,
        val timerPolicy: String,
        val matchFormat: String,
        val topicFilter: String,
        val player1Id: String,
        val player2Id: String?,
        val status: String,
        val currentTurnPlayer: String?,
        val requiredLetter: String,
        val turnSeq: Int,
        val turnDeadlineEpochMs: Long?,
        val p1BankMs: Int,
        val p2BankMs: Int,
        val p1Lives: Int,
        val p2Lives: Int,
        val minWordLength: Int,
        val winnerId: String?,
        val endReason: String?,
        val disputeReason: String?,
        val p1Reaction: String?,
        val p2Reaction: String?,
    )

    data class RemoteDuelMove(
        val id: String,
        val turnSeq: Int,
        val playerId: String,
        val submittedText: String,
        val canonicalWord: String,
        val lemmaEntryId: Long?,
        val nextLetter: String,
        val accepted: Boolean,
    )

    data class DuelMatchmakeResult(
        val status: String,
        val code: String = "",
        val match: RemoteDuelMatch? = null,
        val error: String? = null,
    )

    data class DuelSubmitResult(
        val outcome: String,
        val move: RemoteDuelMove? = null,
        val match: RemoteDuelMatch? = null,
    )

    data class DuelLeagueEntry(
        val aliasTag: String,
        val isMe: Boolean,
        val rating: Double,
        val matchesPlayed: Int,
        val wins: Int,
        val division: String,
    )

    data class DuelLeagueCohort(
        val seasonId: String,
        val myRating: Double,
        val myDivision: String,
        val myMatches: Int,
        val myWins: Int,
        val leagueOptOut: Boolean,
        val cohort: List<DuelLeagueEntry>,
    )

    private fun parseIsoEpochMs(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        return runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrNull()
    }

    private fun parseMatchJson(o: JSONObject?): RemoteDuelMatch? {
        if (o == null || o.optString("id").isBlank()) return null
        return RemoteDuelMatch(
            id = o.optString("id"),
            language = o.optString("language", "en"),
            mode = o.optString("mode", "ranked_classic"),
            timerPolicy = o.optString("timer_policy", "per_turn_30s"),
            matchFormat = o.optString("match_format", "escalating"),
            topicFilter = o.optString("topic_filter", ""),
            player1Id = o.optString("player1_id"),
            player2Id = o.optString("player2_id").takeIf { it.isNotBlank() && it != "null" },
            status = o.optString("status", "waiting"),
            currentTurnPlayer = o.optString("current_turn_player").takeIf { it.isNotBlank() && it != "null" },
            requiredLetter = o.optString("required_letter", "a"),
            turnSeq = o.optInt("turn_seq", 0),
            turnDeadlineEpochMs = parseIsoEpochMs(o.optString("turn_deadline_at").takeIf { it != "null" }),
            p1BankMs = o.optInt("p1_bank_ms", 180_000),
            p2BankMs = o.optInt("p2_bank_ms", 180_000),
            p1Lives = o.optInt("p1_lives", 3),
            p2Lives = o.optInt("p2_lives", 3),
            minWordLength = o.optInt("min_word_length", 2),
            winnerId = o.optString("winner_id").takeIf { it.isNotBlank() && it != "null" },
            endReason = o.optString("end_reason").takeIf { it.isNotBlank() && it != "null" },
            disputeReason = o.optString("dispute_reason").takeIf { it.isNotBlank() && it != "null" },
            p1Reaction = o.optString("p1_reaction").takeIf { it.isNotBlank() && it != "null" },
            p2Reaction = o.optString("p2_reaction").takeIf { it.isNotBlank() && it != "null" },
        )
    }

    private fun parseMoveJson(o: JSONObject?): RemoteDuelMove? {
        if (o == null || o.optString("id").isBlank()) return null
        val lemmaRaw = o.opt("lemma_entry_id")
        val lemmaId = (lemmaRaw as? Number)?.toLong()
        return RemoteDuelMove(
            id = o.optString("id"),
            turnSeq = o.optInt("turn_seq", 0),
            playerId = o.optString("player_id"),
            submittedText = o.optString("submitted_text"),
            canonicalWord = o.optString("canonical_word", o.optString("submitted_text")),
            lemmaEntryId = lemmaId,
            nextLetter = o.optString("next_letter"),
            accepted = o.optBoolean("accepted", true),
        )
    }

    suspend fun duelRegisterToken(installId: String, secretToken: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("p_install_id", installId)
                .put("p_token_hash", sha256RawHex(secretToken))
            val raw = post("/rest/v1/rpc/duel_register_token", body.toString()) ?: return@runCatching false
            JSONObject(raw).optBoolean("ok", false)
        }.getOrDefault(false)
    }

    suspend fun duelMatchmake(
        installId: String,
        secretToken: String,
        action: String,
        language: String = "en",
        timerPolicy: String = "per_turn_30s",
        matchFormat: String = "escalating",
        topicFilter: String = "",
        code: String? = null,
    ): DuelMatchmakeResult = withContext(Dispatchers.IO) {
        runCatching {
            duelRegisterToken(installId, secretToken)
            val body = JSONObject()
                .put("p_install_id", installId)
                .put("p_token", secretToken)
                .put("p_action", action)
                .put("p_language", language)
                .put("p_timer_policy", timerPolicy)
                .put("p_match_format", matchFormat)
                .put("p_topic_filter", topicFilter)
                .put("p_code", code ?: JSONObject.NULL)
            val raw = post("/rest/v1/rpc/duel_matchmake", body.toString())
                ?: return@runCatching DuelMatchmakeResult("error", error = "OFFLINE")
            val o = JSONObject(raw)
            val err = o.optString("error").takeIf { it.isNotBlank() }
            if (err != null) return@runCatching DuelMatchmakeResult("error", error = err)
            DuelMatchmakeResult(
                status = o.optString("status", "queued"),
                code = o.optString("code"),
                match = parseMatchJson(o.optJSONObject("match")),
            )
        }.getOrElse { DuelMatchmakeResult("error", error = "NETWORK_ERROR") }
    }

    suspend fun duelSubmitMove(
        matchId: String,
        playerId: String,
        secretToken: String,
        expectedTurnSeq: Int,
        submittedText: String,
        normWord: String,
        displayWord: String,
        lemmaEntryId: Long,
        nextLetter: String,
        idempotencyKey: String,
    ): DuelSubmitResult = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("p_match_id", matchId)
                .put("p_player_id", playerId)
                .put("p_token", secretToken)
                .put("p_expected_turn_seq", expectedTurnSeq)
                .put("p_submitted_text", submittedText)
                .put("p_norm_word", normWord)
                .put("p_display_word", displayWord)
                .put("p_lemma_entry_id", lemmaEntryId)
                .put("p_next_letter", nextLetter)
                .put("p_idempotency_key", idempotencyKey)
            val raw = post("/rest/v1/rpc/duel_submit_move", body.toString())
                ?: return@runCatching DuelSubmitResult("SERVICE_UNAVAILABLE")
            val o = JSONObject(raw)
            DuelSubmitResult(
                outcome = o.optString("outcome", "SERVICE_UNAVAILABLE"),
                move = parseMoveJson(o.optJSONObject("move")),
                match = parseMatchJson(o.optJSONObject("match")),
            )
        }.getOrElse { DuelSubmitResult("SERVICE_UNAVAILABLE") }
    }

    suspend fun duelPeerDispute(
        matchId: String,
        reporterId: String,
        secretToken: String,
        turnSeq: Int,
        reason: String,
    ): RemoteDuelMatch? = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("p_match_id", matchId)
                .put("p_reporter_id", reporterId)
                .put("p_token", secretToken)
                .put("p_turn_seq", turnSeq)
                .put("p_reason", reason)
            val raw = post("/rest/v1/rpc/duel_peer_dispute", body.toString()) ?: return@runCatching null
            parseMatchJson(JSONObject(raw).optJSONObject("match"))
        }.getOrNull()
    }

    suspend fun duelFinishOrClaim(
        matchId: String,
        actorId: String,
        secretToken: String,
        action: String,
    ): RemoteDuelMatch? = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("p_match_id", matchId)
                .put("p_actor_id", actorId)
                .put("p_token", secretToken)
                .put("p_action", action)
            val raw = post("/rest/v1/rpc/duel_finish_or_claim", body.toString()) ?: return@runCatching null
            parseMatchJson(JSONObject(raw).optJSONObject("match"))
        }.getOrNull()
    }

    suspend fun duelSendReaction(
        matchId: String,
        actorId: String,
        secretToken: String,
        reaction: String,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("p_match_id", matchId)
                .put("p_actor_id", actorId)
                .put("p_token", secretToken)
                .put("p_reaction", reaction)
            val raw = post("/rest/v1/rpc/duel_send_reaction", body.toString()) ?: return@runCatching false
            JSONObject(raw).optBoolean("ok", false)
        }.getOrDefault(false)
    }

    suspend fun duelRematch(
        prevMatchId: String,
        actorId: String,
        secretToken: String,
    ): RemoteDuelMatch? = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("p_prev_match_id", prevMatchId)
                .put("p_actor_id", actorId)
                .put("p_token", secretToken)
            val raw = post("/rest/v1/rpc/duel_rematch", body.toString()) ?: return@runCatching null
            parseMatchJson(JSONObject(raw).optJSONObject("match"))
        }.getOrNull()
    }

    suspend fun duelBlockOrReport(
        actorId: String,
        secretToken: String,
        targetId: String,
        action: String,
        matchId: String? = null,
        reason: String = "",
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("p_actor_id", actorId)
                .put("p_token", secretToken)
                .put("p_target_id", targetId)
                .put("p_action", action)
                .put("p_match_id", matchId ?: JSONObject.NULL)
                .put("p_reason", reason)
            val raw = post("/rest/v1/rpc/duel_block_or_report", body.toString()) ?: return@runCatching false
            JSONObject(raw).optBoolean("ok", false)
        }.getOrDefault(false)
    }

    suspend fun duelSetLeagueOptOut(
        installId: String,
        secretToken: String,
        language: String,
        optOut: Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            duelRegisterToken(installId, secretToken)
            val body = JSONObject()
                .put("p_install_id", installId)
                .put("p_token", secretToken)
                .put("p_language", language)
                .put("p_opt_out", optOut)
            val raw = post("/rest/v1/rpc/duel_set_league_opt_out", body.toString()) ?: return@runCatching false
            JSONObject(raw).optBoolean("ok", false)
        }.getOrDefault(false)
    }

    suspend fun duelGetLeagueCohort(installId: String, language: String): DuelLeagueCohort? = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("p_install_id", installId)
                .put("p_language", language)
            val raw = post("/rest/v1/rpc/duel_get_league_cohort", body.toString()) ?: return@runCatching null
            val o = JSONObject(raw)
            val arr = o.optJSONArray("cohort") ?: JSONArray()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    add(
                        DuelLeagueEntry(
                            aliasTag = item.optString("alias_tag", "------"),
                            isMe = item.optBoolean("is_me", false),
                            rating = item.optDouble("rating", 1500.0),
                            matchesPlayed = item.optInt("matches_played", 0),
                            wins = item.optInt("wins", 0),
                            division = item.optString("division", "bronze"),
                        ),
                    )
                }
            }
            DuelLeagueCohort(
                seasonId = o.optString("season_id"),
                myRating = o.optDouble("my_rating", 1500.0),
                myDivision = o.optString("my_division", "bronze"),
                myMatches = o.optInt("my_matches", 0),
                myWins = o.optInt("my_wins", 0),
                leagueOptOut = o.optBoolean("league_opt_out", false),
                cohort = list,
            )
        }.getOrNull()
    }

    suspend fun duelGetActiveMatches(installId: String, secretToken: String): List<RemoteDuelMatch> = withContext(Dispatchers.IO) {
        runCatching {
            duelRegisterToken(installId, secretToken)
            val body = JSONObject()
                .put("p_install_id", installId)
                .put("p_token", secretToken)
            val raw = post("/rest/v1/rpc/duel_get_active_matches", body.toString()) ?: return@runCatching emptyList()
            val arr = JSONObject(raw).optJSONArray("matches") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    parseMatchJson(arr.optJSONObject(i))?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun duelFetchMatchAndMoves(matchId: String): Pair<RemoteDuelMatch?, List<RemoteDuelMove>> = withContext(Dispatchers.IO) {
        runCatching {
            val mRaw = get("/rest/v1/duel_matches?id=eq.$matchId&select=*")
            val match = mRaw?.let { JSONArray(it).optJSONObject(0) }?.let(::parseMatchJson)
            val mvRaw = get("/rest/v1/duel_moves?match_id=eq.$matchId&accepted=eq.true&order=turn_seq.asc&select=*")
            val moves = buildList {
                if (mvRaw != null) {
                    val arr = JSONArray(mvRaw)
                    for (i in 0 until arr.length()) {
                        parseMoveJson(arr.optJSONObject(i))?.let(::add)
                    }
                }
            }
            match to moves
        }.getOrDefault(null to emptyList())
    }

    private fun get(path: String): String? {
        val conn = (URL(SUPABASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 7000
            setRequestProperty("apikey", SUPABASE_ANON_KEY)
            setRequestProperty("Authorization", "Bearer $SUPABASE_ANON_KEY")
        }
        return try {
            if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().readText() else null
        } finally {
            conn.disconnect()
        }
    }

    private fun post(path: String, jsonBody: String): String? {
        val conn = (URL(SUPABASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 6000
            readTimeout = 10000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("apikey", SUPABASE_ANON_KEY)
            setRequestProperty("Authorization", "Bearer $SUPABASE_ANON_KEY")
        }
        return try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(jsonBody) }
            if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().readText() else null
        } finally {
            conn.disconnect()
        }
    }
}
