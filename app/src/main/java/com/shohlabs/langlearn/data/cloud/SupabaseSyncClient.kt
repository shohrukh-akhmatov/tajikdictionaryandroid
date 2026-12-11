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

    suspend fun fetchRemoteConfig(): RemoteEconomyConfig = withContext(Dispatchers.IO) {
        runCatching {
            val raw = get("/rest/v1/remote_config?select=key,value_json") ?: return@runCatching cachedConfig
            val arr = JSONArray(raw)
            var cfg = cachedConfig
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val key = item.optString("key")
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
            cachedConfig = cfg
            cfg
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
    ): AiAssistantResponse {
        val meanings = if (translations.isEmpty()) "—" else translations.joinToString(", ")
        val text = when {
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
            label = if (action == "roleplay") "Written Role-Play Coach" else "AI Assistant (Offline Verified)",
            text = text,
        )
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
