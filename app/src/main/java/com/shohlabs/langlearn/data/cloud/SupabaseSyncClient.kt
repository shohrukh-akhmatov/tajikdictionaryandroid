package com.shohlabs.langlearn.data.cloud

import com.shohlabs.langlearn.domain.model.EnglishDuelWordWireV2
import com.shohlabs.langlearn.domain.model.WritingAnalyzer
import com.shohlabs.langlearn.domain.model.chessBankMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.shohlabs.langlearn.core.json.MiniJson
import java.io.StringReader
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class RemoteEconomyConfig(
    val duelsBackend: String = "firebase",
    val inviterRewardCoins: Int = 0,
    val inviteeRewardCoins: Int = 0,
    val monthlyReferralCap: Int = 5,
    val attributionWindowDays: Int = 14,
    val dailyCoinCap: Int = 50,
    val hintCostCoins: Int = 5,
    val referralEnabled: Boolean = false,
    val dailyDueCap: Int = 25,
    val newUserAdGraceDays: Int = 3,
    val newUserAdGraceSessions: Int = 5,
    val interstitialsEnabled: Boolean = false,
    val interstitialMaxPerDay: Int = 3,
    val duelLeaguesEnabled: Boolean = false,
    val championshipEnabled: Boolean = true,
    val referralsEnabled: Boolean = false,
    val cloudSyncEnabled: Boolean = false,
    val studyBuddyEnabled: Boolean = false,
    val functionsBaseUrl: String = "",
    val rtdbUrl: String = "",
)

data class ChampionshipStatus(
    val weekKey: String,
    val enrolled: Boolean,
    val points: Int = 0,
    val wins: Int = 0,
    val matchesPlayed: Int = 0,
    val bestChain: Int = 0,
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

/** One process-local public config attempt at a time; failures cool down,
 * without scheduling any retry or keeping a worker alive. */
internal class RemoteConfigRequestGate(private val monotonicNanos: () -> Long = System::nanoTime) {
    private val mutex = Mutex()
    private var failedAt: Long? = null

    suspend fun refresh(
        fresh: suspend () -> RemoteEconomyConfig?,
        attempt: suspend () -> RemoteEconomyConfig?,
    ): RemoteEconomyConfig? = mutex.withLock {
        fresh()?.let { return@withLock it }
        if (failedAt?.let { monotonicNanos() - it < 30_000_000_000L } == true) return@withLock null
        var succeeded = false
        try {
            attempt()?.also { succeeded = true }
        } finally {
            // Cancellation after admission is a failed attempt too. A waiting
            // caller cancelled before obtaining the lock never reaches here.
            failedAt = if (succeeded) null else monotonicNanos()
        }
    }
}

/**
 * Zero-PII HTTP client. Legacy Supabase calls are retired behind [LEGACY_SUPABASE_ENABLED]
 * while static configuration is loaded from Firebase Hosting CDN.
 */
object SupabaseSyncClient {
    const val FIREBASE_REMOTE_CONFIG_URL = "https://jahon.web.app/config/remote_config.json"
    private const val LEGACY_SUPABASE_ENABLED = false
    const val SUPABASE_URL = "https://ieefeasxkdnvbjdhqbzz.supabase.co"
    const val SUPABASE_ANON_KEY =
        "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImllZWZlYXN4a2RudmJqZGhxYnp6Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTY5MTYyMjQsImV4cCI6MjExMjQ5MjIyNH0.doCiXqjMkItcsPrcyfMNNMrUtXNW6QDsHlfnAAEwL4k"

    private val registeredDuelTokens = java.util.Collections.synchronizedSet(HashSet<String>())
    @Volatile private var lastSyncedBuddySig: String = ""
    @Volatile private var lastCachedBuddyStatus: StudyBuddyStatus? = null
    @Volatile private var lastSyncedSnapshotSig: String = ""
    private val matchMoveCache = java.util.concurrent.ConcurrentHashMap<String, MutableMap<Int, RemoteDuelMove>>()

    private val isLegacySupabaseActive: Boolean
        get() = LEGACY_SUPABASE_ENABLED && cachedConfig.duelsBackend == "supabase"

    private const val APPROVED_FUNCTIONS_BASE = "https://europe-west1-zabonomuz.cloudfunctions.net"
    internal const val MAX_ANDROID_SYNC_BYTES = 256_000
    internal const val SYNC_MIN_PUSH_INTERVAL_MS = 5L * 60L * 1000L
    private const val RATE_LIMIT_BACKOFF_MS = 10_000L
    @Volatile private var callableRateLimitUntilMs: Long = 0L
    @Volatile private var lastSyncPushAtMs: Long = 0L
    @Volatile private var cachedSyncRevision: Long = 0L
    @Volatile private var cachedSyncContentHash: String = ""
    @Volatile private var cachedSyncCodeHash: String = ""
    private val approvedFunctions = setOf(
        "registerUserAccount",
        "requestAccountDeletion",
        "submitContentFeedback",
        "pushSyncSnapshot",
        "pullSyncSnapshot",
        "upsertStudyBuddyProfile",
        "linkStudyBuddy",
        "sendBuddyNudge",
        "duelMatchmake",
        "duelPrivateChallenge",
        "duelSubmitMove",
        "duelFinishOrClaim",
        "duelSendReaction",
        "duelRematchPropose",
        "duelRematchAccept",
        "duelBlockOrReport",
        "duelSetLeagueOptOut",
        "duelGetLeagueCohort",
        "duelGetActiveMatches",
        "duelFetchMatchState",
        "duelChampionshipEnroll",
        "duelChampionshipWithdraw",
        "duelChampionshipStatus",
        "duelCallForChallenge",
        "upsertFcmToken",
    )

    internal fun approvedCallableUrl(base: String, functionName: String): String? =
        if (base == APPROVED_FUNCTIONS_BASE && functionName in approvedFunctions)
            "$APPROVED_FUNCTIONS_BASE/$functionName" else null

    internal fun approvedRtdbMatchChildUrl(
        rtdbBase: String,
        matchId: String,
        child: String,
        idToken: String,
    ): String? {
        val origin = FirebaseProjectConfig.approvedRtdbUrl(rtdbBase) ?: return null
        if (child !in setOf("h", "last", "rematch")) return null
        if (matchId.isBlank() || matchId.length > 128 || !matchId.matches(Regex("^[A-Za-z0-9_:-]+$"))) return null
        if (idToken.isBlank()) return null
        val encodedToken = java.net.URLEncoder.encode(idToken, "UTF-8")
        return "$origin/live/$matchId/$child.json?auth=$encodedToken"
    }

    internal fun validateClientSyncPushBudget(
        payloadUtf8Bytes: Int,
        lastPushAtMs: Long,
        nowMs: Long,
        maxBytes: Int = MAX_ANDROID_SYNC_BYTES,
    ): String? {
        if (payloadUtf8Bytes <= 0 || payloadUtf8Bytes > maxBytes) return "PAYLOAD_TOO_LARGE"
        if (lastPushAtMs > 0L && nowMs >= lastPushAtMs && nowMs - lastPushAtMs < SYNC_MIN_PUSH_INTERVAL_MS) {
            return "SYNC_COOLDOWN_ACTIVE"
        }
        return null
    }

    private const val REMOTE_CONFIG_MAX_BYTES = 16 * 1024
    private const val REMOTE_CONFIG_TTL_MS = 24L * 60L * 60L * 1000L
    private val remoteConfigRequestGate = RemoteConfigRequestGate()
    private data class RemoteConfigSnapshot(val config: RemoteEconomyConfig, val fetchedAt: Long)
    @Volatile private var remoteConfigSnapshot = RemoteConfigSnapshot(RemoteEconomyConfig(), 0L)

    internal fun visibleRemoteConfig(config: RemoteEconomyConfig, fetchedAt: Long, now: Long): RemoteEconomyConfig =
        if (isRemoteConfigFresh(now, fetchedAt)) config else RemoteEconomyConfig()

    internal fun isRemoteConfigFresh(now: Long, fetchedAt: Long): Boolean =
        fetchedAt > 0 && now >= fetchedAt && now - fetchedAt < REMOTE_CONFIG_TTL_MS

    private val isFirebaseFunctionsActive: Boolean
        get() {
            val snapshot = remoteConfigSnapshot
            return isRemoteConfigFresh(System.currentTimeMillis(), snapshot.fetchedAt) &&
                snapshot.config.duelsBackend == "firebase" &&
                snapshot.config.functionsBaseUrl == APPROVED_FUNCTIONS_BASE &&
                FirebaseAuthSession.trustedMountedUid() != null
        }

    val cachedConfig: RemoteEconomyConfig
        get() {
            val snapshot = remoteConfigSnapshot
            return visibleRemoteConfig(snapshot.config, snapshot.fetchedAt, System.currentTimeMillis())
        }

    fun sha256Hex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.trim().uppercase().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256RawHex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun freshRemoteConfig(): RemoteEconomyConfig? {
        val snapshot = remoteConfigSnapshot
        return snapshot.config.takeIf { isRemoteConfigFresh(System.currentTimeMillis(), snapshot.fetchedAt) }
    }

    suspend fun fetchRemoteConfigCached(settings: com.shohlabs.langlearn.data.settings.SettingsRepository): RemoteEconomyConfig =
        remoteConfigRequestGate.refresh(
            fresh = {
                freshRemoteConfig() ?: run {
                    remoteConfigSnapshot = RemoteConfigSnapshot(RemoteEconomyConfig(), 0L)
                    val (cachedRaw, fetchedAt) = settings.getCachedRemoteConfig()
                    val parsed = parseRemoteConfig(cachedRaw, RemoteEconomyConfig())
                    if (parsed != null && isRemoteConfigFresh(System.currentTimeMillis(), fetchedAt)) {
                        remoteConfigSnapshot = RemoteConfigSnapshot(parsed, fetchedAt)
                    }
                    freshRemoteConfig()
                }
            },
            attempt = attempt@{
                val raw = fetchRemoteConfigRaw() ?: return@attempt null
                val parsed = parseRemoteConfig(raw, RemoteEconomyConfig()) ?: return@attempt null
                val now = System.currentTimeMillis()
                settings.saveCachedRemoteConfig(raw, now)
                remoteConfigSnapshot = RemoteConfigSnapshot(parsed, now)
                freshRemoteConfig()
            },
        ) ?: RemoteEconomyConfig()

    internal fun parseRemoteConfig(raw: String, base: RemoteEconomyConfig = cachedConfig): RemoteEconomyConfig? {
        if (raw.length > REMOTE_CONFIG_MAX_BYTES ||
            raw.toByteArray(Charsets.UTF_8).size > REMOTE_CONFIG_MAX_BYTES ||
            raw.indexOf('\u0000') >= 0 || !withinRemoteConfigDepth(raw)) return null
        return runCatching {
            val scanner = MiniJson.Scanner(StringReader(raw), strict = true)
            val value = scanner.parseValue()
            scanner.skipWhitespace()
            if (scanner.peek() != -1) null
            else when (value) {
                is Map<*, *> -> parseFirebaseRemoteConfigObject(MiniJson.asObj(value), base)
                is List<*> -> parseRemoteConfigArray(raw, base)
                else -> null
            }
        }.getOrNull()?.copy(
            referralEnabled = false, referralsEnabled = false,
            inviterRewardCoins = 0, inviteeRewardCoins = 0,
        )
    }

    // Bound recursion before the existing strict MiniJson scanner. Actual JSON
    // grammar, object-key uniqueness and full EOF are checked by that scanner.
    private fun withinRemoteConfigDepth(raw: String): Boolean {
        var depth = 0
        var quoted = false
        var escaped = false
        for (c in raw) {
            if (quoted) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') quoted = false
            } else when (c) {
                '"' -> quoted = true
                '{', '[' -> if (++depth > 32) return false
                '}', ']' -> if (--depth < 0) return false
            }
        }
        return depth == 0 && !quoted
    }

    private fun parseFirebaseRemoteConfigObject(obj: Map<String, Any?>, base: RemoteEconomyConfig): RemoteEconomyConfig {
        fun boolField(key: String, fallback: Boolean): Boolean = obj[key] as? Boolean ?: fallback
        fun stringField(key: String, fallback: String): String = (obj[key] as? String)?.trim() ?: fallback
        val backend = stringField("duelsBackend", base.duelsBackend).lowercase().ifBlank { base.duelsBackend }
        val maxInterstitials = (obj["maxInterstitialsPerDay"] as? Long)
            ?.takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }?.toInt()
            ?: base.interstitialMaxPerDay
        return base.copy(
            duelsBackend = backend,
            duelLeaguesEnabled = boolField("duelLeaguesEnabled", base.duelLeaguesEnabled),
            championshipEnabled = boolField("championshipEnabled", base.championshipEnabled),
            referralsEnabled = boolField("referralsEnabled", base.referralsEnabled),
            cloudSyncEnabled = boolField("cloudSyncEnabled", base.cloudSyncEnabled),
            studyBuddyEnabled = boolField("studyBuddyEnabled", base.studyBuddyEnabled),
            interstitialsEnabled = boolField("interstitialsEnabled", base.interstitialsEnabled),
            interstitialMaxPerDay = maxInterstitials,
            functionsBaseUrl = stringField("functionsBaseUrl", base.functionsBaseUrl),
            rtdbUrl = stringField("rtdbUrl", base.rtdbUrl),
        )
    }

    private fun parseRemoteConfigArray(raw: String, base: RemoteEconomyConfig = cachedConfig): RemoteEconomyConfig? = runCatching {
        val arr = JSONArray(raw)
        var cfg = base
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

    internal fun acceptsRemoteConfigResponse(status: Int, responseUrl: String, expectedLength: Long): Boolean =
        status in 200..299 && responseUrl == FIREBASE_REMOTE_CONFIG_URL &&
            (expectedLength == -1L || expectedLength in 0L..REMOTE_CONFIG_MAX_BYTES.toLong())

    internal fun readBoundedRemoteConfig(input: InputStream): String? = runCatching {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(1024)
        val deadline = System.nanoTime() + 12_000_000_000L
        while (true) {
            if (System.nanoTime() - deadline >= 0) return null
            val count = input.read(buffer, 0, minOf(buffer.size, REMOTE_CONFIG_MAX_BYTES + 1 - output.size()))
            if (count < 0) break
            if (count == 0 || output.size() + count > REMOTE_CONFIG_MAX_BYTES) return null
            output.write(buffer, 0, count)
        }
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(output.toByteArray())).toString()
    }.getOrNull()

    private suspend fun fetchRemoteConfigRaw(): String? = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(FIREBASE_REMOTE_CONFIG_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 7000
                instanceFollowRedirects = false
                useCaches = false
            }
            try {
                if (!acceptsRemoteConfigResponse(conn.responseCode, conn.url.toExternalForm(), conn.contentLengthLong)) null
                else conn.inputStream.use(::readBoundedRemoteConfig)
            } finally {
                conn.disconnect()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchRemoteConfig(): RemoteEconomyConfig =
        remoteConfigRequestGate.refresh(
            fresh = {
                freshRemoteConfig().also { if (it == null) remoteConfigSnapshot = RemoteConfigSnapshot(RemoteEconomyConfig(), 0L) }
            },
            attempt = attempt@{
                val raw = fetchRemoteConfigRaw() ?: return@attempt null
                val parsed = parseRemoteConfig(raw, RemoteEconomyConfig()) ?: return@attempt null
                remoteConfigSnapshot = RemoteConfigSnapshot(parsed, System.currentTimeMillis())
                freshRemoteConfig()
            },
        ) ?: RemoteEconomyConfig()

    // Referral incentives are retired. Retain legacy method signatures only so
    // an old call site cannot accidentally resurrect a backend request.
    @Suppress("UNUSED_PARAMETER")
    suspend fun getOrCreateReferralCode(installId: String): ReferralSummary? = null

    @Suppress("UNUSED_PARAMETER")
    suspend fun trackReferralEvent(code: String, actorInstallId: String?, eventType: String): Boolean = false

    @Suppress("UNUSED_PARAMETER")
    suspend fun activateQualifiedReferral(inviteeInstallId: String, code: String, promptsCompleted: Int): Boolean = false

    data class CoinRpcResult(
        val reachable: Boolean,
        val ok: Boolean,
        val reason: String? = null,
        val retryable: Boolean = false,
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
            val response = postResponse("/rest/v1/rpc/record_coin_transaction", body.toString())
            val status = response.status
            if (status == null) return@runCatching CoinRpcResult(reachable = false, ok = false, retryable = true)
            if (status !in 200..299) {
                val retryable = status == 401 || status == 403 || status == 408 || status == 429 || status >= 500
                return@runCatching CoinRpcResult(
                    reachable = true,
                    ok = false,
                    reason = "HTTP $status",
                    retryable = retryable,
                )
            }
            val obj = JSONObject(response.body.orEmpty())
            CoinRpcResult(
                reachable = true,
                ok = obj.optBoolean("ok", false),
                reason = obj.optString("reason").takeIf { it.isNotBlank() },
                retryable = false,
            )
        }.getOrElse { CoinRpcResult(reachable = false, ok = false, retryable = true) }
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
        if (isFirebaseFunctionsActive) {
            return@withContext runCatching {
                val fbBody = JSONObject()
                    .put("installId", installId ?: JSONObject.NULL)
                    .put("entryId", entryId ?: JSONObject.NULL)
                    .put("headword", headword ?: JSONObject.NULL)
                    .put("feedbackType", feedbackType)
                    .put("payload", payloadJson)
                val raw = postFirebaseFunction("submitContentFeedback", fbBody) ?: return@runCatching false
                JSONObject(raw).optBoolean("ok", false)
            }.getOrDefault(false)
        }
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

    suspend fun pushSyncSnapshot(
        syncCode: String,
        payloadJsonString: String,
        consentConfirmed: Boolean = true,
        keyGeneration: String = "v1",
        schemaVersion: Int = 1,
    ): Boolean = withContext(Dispatchers.IO) {
        if (isFirebaseFunctionsActive) {
            return@withContext runCatching {
                val hash = sha256Hex(syncCode)
                val contentHash = sha256RawHex(payloadJsonString)
                val sig = "$hash|$contentHash"
                if (sig == lastSyncedSnapshotSig) return@runCatching true
                val byteLen = payloadJsonString.toByteArray(Charsets.UTF_8).size
                val nowMs = System.currentTimeMillis()
                if (validateClientSyncPushBudget(byteLen, lastSyncPushAtMs, nowMs) != null) {
                    return@runCatching false
                }
                val epoch = FirebaseAuthSession.trustedOwnerEpoch() ?: return@runCatching false
                val expectedRevision = if (cachedSyncCodeHash == hash) cachedSyncRevision else 0L
                val fbBody = JSONObject()
                    .put("syncCodeHash", hash)
                    .put("expectedBindingEpoch", epoch)
                    .put("keyGeneration", keyGeneration)
                    .put("payloadJson", payloadJsonString)
                    .put("schemaVersion", schemaVersion)
                    .put("expectedRevision", expectedRevision)
                    .put("operationId", java.util.UUID.randomUUID().toString())
                    .put("consentConfirmed", consentConfirmed)
                val raw = postFirebaseFunction("pushSyncSnapshot", fbBody) ?: return@runCatching false
                val obj = JSONObject(raw)
                val status = obj.optString("status")
                val ok = obj.optBoolean("ok", false) || status == "saved" || status == "replayed" || status == "unchanged"
                if (ok) {
                    lastSyncedSnapshotSig = sig
                    lastSyncPushAtMs = nowMs
                    cachedSyncCodeHash = hash
                    cachedSyncRevision = obj.optLong("revision", expectedRevision)
                    cachedSyncContentHash = obj.optString("contentHash", contentHash)
                }
                ok
            }.getOrDefault(false)
        }
        runCatching {
            val body = JSONObject()
                .put("p_sync_code_hash", sha256Hex(syncCode))
                .put("p_payload_json", JSONObject(payloadJsonString))
            post("/rest/v1/rpc/push_sync_snapshot", body.toString()) != null
        }.getOrDefault(false)
    }

    sealed interface PullSnapshotResult {
        data class Found(val payload: String) : PullSnapshotResult
        data class NotModified(val revision: Long, val contentHash: String) : PullSnapshotResult
        data object NotFound : PullSnapshotResult
        data object Failed : PullSnapshotResult
    }

    suspend fun pullSyncSnapshotResult(syncCode: String, keyGeneration: String = "v1"): PullSnapshotResult = withContext(Dispatchers.IO) {
        if (isFirebaseFunctionsActive) {
            return@withContext runCatching {
                val hash = sha256Hex(syncCode)
                val epoch = FirebaseAuthSession.trustedOwnerEpoch() ?: return@runCatching PullSnapshotResult.Failed
                val fbBody = JSONObject()
                    .put("syncCodeHash", hash)
                    .put("expectedBindingEpoch", epoch)
                    .put("keyGeneration", keyGeneration)
                if (cachedSyncCodeHash == hash && cachedSyncRevision > 0L && cachedSyncContentHash.length == 64) {
                    fbBody.put("knownRevision", cachedSyncRevision)
                    fbBody.put("knownContentHash", cachedSyncContentHash)
                }
                val raw = postFirebaseFunction("pullSyncSnapshot", fbBody) ?: return@runCatching PullSnapshotResult.Failed
                val obj = JSONObject(raw)
                when (obj.optString("status")) {
                    "not_modified" -> PullSnapshotResult.NotModified(
                        revision = obj.optLong("revision", cachedSyncRevision),
                        contentHash = obj.optString("contentHash", cachedSyncContentHash),
                    )
                    "found" -> {
                        val payload = obj.optString("payloadJson").takeIf { it.isNotEmpty() }
                            ?: obj.optJSONObject("payload")?.toString()
                        if (payload != null) {
                            cachedSyncCodeHash = hash
                            cachedSyncRevision = obj.optLong("revision", cachedSyncRevision)
                            cachedSyncContentHash = obj.optString("contentHash", sha256RawHex(payload))
                            PullSnapshotResult.Found(payload)
                        } else {
                            PullSnapshotResult.NotFound
                        }
                    }
                    "missing" -> PullSnapshotResult.NotFound
                    else -> if (obj.optBoolean("found", false)) {
                        val payload = obj.optJSONObject("payload")?.toString()
                        if (payload != null) PullSnapshotResult.Found(payload) else PullSnapshotResult.NotFound
                    } else {
                        PullSnapshotResult.NotFound
                    }
                }
            }.getOrElse { PullSnapshotResult.Failed }
        }
        runCatching {
            val body = JSONObject().put("p_sync_code_hash", sha256Hex(syncCode))
            val response = postResponse("/rest/v1/rpc/pull_sync_snapshot", body.toString())
            val status = response.status
            if (status == null || status !in 200..299) return@runCatching PullSnapshotResult.Failed
            val obj = JSONObject(response.body.orEmpty())
            if (obj.optBoolean("found", false)) {
                val payload = obj.optJSONObject("payload")?.toString()
                if (payload != null) PullSnapshotResult.Found(payload) else PullSnapshotResult.NotFound
            } else {
                PullSnapshotResult.NotFound
            }
        }.getOrElse { PullSnapshotResult.Failed }
    }

    suspend fun pullSyncSnapshot(syncCode: String): String? =
        (pullSyncSnapshotResult(syncCode) as? PullSnapshotResult.Found)?.payload

    suspend fun offlineStudyFeedback(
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
    ): AiAssistantResponse {
        val feedback = if (targetLang == "en" && (action == "roleplay" || action == "grammar_write_coach") &&
            !userInput.isNullOrBlank()
        ) {
            WritingAnalyzer.analyzeAsync(userInput).issues.joinToString("\n") {
                "• ${it.original} → ${it.suggestion.ifEmpty { it.reason }}"
            }.ifEmpty { "No common English mistakes found." }
        } else ""
        return offlineGroundedFallback(
            action = action,
            headword = headword,
            pos = pos,
            translations = translations,
            example = example,
            baseLang = baseLang,
            targetLang = targetLang,
            learnerLevel = learnerLevel,
            learnerGoal = learnerGoal,
            userInput = userInput,
            compareWith = compareWith,
            scenario = scenario ?: "cafe",
            rubric = rubric,
            modelAnswer = modelAnswer,
            grammarRule = grammarRule,
            feedback = feedback,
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
        val sig = "$installId|$buddyCode|$displayAlias|$weeklyActiveDays|$weeklyGoalDays|${lastActiveDay.orEmpty()}"
        if (sig == lastSyncedBuddySig && lastCachedBuddyStatus != null) {
            return@withContext lastCachedBuddyStatus
        }
        if (isFirebaseFunctionsActive) {
            return@withContext runCatching {
                val fbBody = JSONObject()
                    .put("buddyCode", buddyCode)
                    .put("displayAlias", displayAlias)
                    .put("weeklyActiveDays", weeklyActiveDays)
                    .put("weeklyGoalDays", weeklyGoalDays)
                    .put("lastActiveDay", lastActiveDay ?: JSONObject.NULL)
                val raw = postFirebaseFunction("upsertStudyBuddyProfile", fbBody) ?: return@runCatching null
                val o = JSONObject(raw)
                StudyBuddyStatus(
                    buddyCode = o.optString("buddy_code", buddyCode),
                    displayAlias = o.optString("display_alias", displayAlias),
                    weeklyActiveDays = o.optInt("weekly_active_days", weeklyActiveDays),
                    weeklyGoalDays = o.optInt("weekly_goal_days", weeklyGoalDays),
                ).also {
                    lastSyncedBuddySig = sig
                    lastCachedBuddyStatus = it
                }
            }.getOrNull()
        }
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
            if (isFirebaseFunctionsActive) {
                return@withContext runCatching {
                    val fbBody = JSONObject().put("partnerBuddyCode", partnerBuddyCode)
                    val raw = postFirebaseFunction("linkStudyBuddy", fbBody) ?: return@runCatching null
                    val o = JSONObject(raw)
                    StudyBuddyStatus(
                        buddyCode = partnerBuddyCode,
                        displayAlias = "",
                        weeklyActiveDays = 0,
                        weeklyGoalDays = 3,
                        partnerInstallId = "",
                        partnerCode = o.optString("partner_code"),
                        partnerAlias = o.optString("partner_alias", "Buddy"),
                        partnerActiveDays = o.optInt("partner_active_days"),
                        partnerGoalDays = o.optInt("partner_goal_days", 3),
                        lastNudgeNote = o.optString("last_nudge_note"),
                        canNudgeToday = o.optBoolean("can_nudge_today", true),
                    )
                }.getOrNull()
            }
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
                    // Never expose the partner's install identity as a client credential.
                    partnerInstallId = "",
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

    suspend fun sendBuddyNudgeByCode(fromInstallId: String, partnerBuddyCode: String, note: String = "Keep going — 1 card today!"): Boolean =
        withContext(Dispatchers.IO) {
            if (isFirebaseFunctionsActive) {
                return@withContext runCatching {
                    val fbBody = JSONObject()
                        .put("partnerBuddyCode", partnerBuddyCode)
                        .put("note", note)
                    val raw = postFirebaseFunction("sendBuddyNudge", fbBody) ?: return@runCatching false
                    JSONObject(raw).optBoolean("sent", false)
                }.getOrDefault(false)
            }
            runCatching {
                val body = JSONObject()
                    .put("p_from_install_id", fromInstallId)
                    .put("p_partner_buddy_code", partnerBuddyCode)
                    .put("p_note", note)
                val raw = post("/rest/v1/rpc/send_buddy_nudge_by_code", body.toString()) ?: return@runCatching false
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
        feedback: String = "",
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
                "Draft ($words words) received for $headword ($learnerLevel).\n$feedback$checklist$ruleLine$modelLine"
            }
            action == "roleplay" -> {
                val promptLine = if (targetLang == "ru") {
                    "Здравствуйте! Как я могу вам помочь?"
                } else {
                    "Hello! How can I help you today?"
                }
                val review = if (feedback.isEmpty()) "" else "$feedback\n\n"
                "${review}✍️ WRITTEN ROLE-PLAY — ${scenario.uppercase()}\nPartner: \"$promptLine\"\n💡 Try answering with 1 short written sentence using \"$headword\"."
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
                "grammar_write_coach" -> "Offline Writing Coach"
                else -> "Offline Study Coach"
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
        val generation: String = "",
        val revision: Long = 0L,
        val lexiconVersion: String = "",
        val champWeek: String? = null,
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

    private fun hasWordV2Marker(o: JSONObject?): Boolean =
        o != null && EnglishDuelWordWireV2.hasWordV2WireMarker(o::has)

    internal fun parseMatchJson(o: JSONObject?, fallbackId: String = ""): RemoteDuelMatch? {
        if (o == null || hasWordV2Marker(o)) return null
        val id = o.optString("id").ifBlank { o.optString("matchId").ifBlank { fallbackId } }
        if (id.isBlank()) return null
        val timerPolicy = o.optString("tp").ifBlank { o.optString("timer_policy", "per_turn_45s") }
        val bankLimit = chessBankMs(timerPolicy)
        val chess = bankLimit != null
        fun exactInteger(key: String, max: Long): Long? {
            val number = o.opt(key) as? Number ?: return null
            val value = number.toDouble()
            return value.takeIf { it.isFinite() && it >= 0.0 && it <= max.toDouble() &&
                it == it.toLong().toDouble() }?.toLong()
        }
        val chessBank1 = if (bankLimit != null) (exactInteger("b1", bankLimit)?.toInt() ?: return null) else null
        val chessBank2 = if (bankLimit != null) (exactInteger("b2", bankLimit)?.toInt() ?: return null) else null
        if (chess && o.opt("tp") != timerPolicy) return null
        val deadlineMs = if (chess) {
            if (o.isNull("dl")) null else exactInteger("dl", 9_007_199_254_740_991L)?.takeIf { it > 0L } ?: return null
        } else if (o.has("dl")) {
            o.optLong("dl", 0L).takeIf { it > 0L }
        } else {
            parseIsoEpochMs(o.optString("turn_deadline_at").takeIf { it != "null" })
        }
        val match = RemoteDuelMatch(
            id = id,
            language = o.optString("l").ifBlank { o.optString("language", "en") },
            mode = o.optString("mode", "ranked_classic"),
            timerPolicy = timerPolicy,
            matchFormat = o.optString("f").ifBlank { o.optString("match_format", "classic") },
            topicFilter = o.optString("topic_filter", ""),
            player1Id = o.optString("p1").ifBlank { o.optString("player1_id") },
            player2Id = (o.optString("p2").ifBlank { o.optString("player2_id") }).takeIf { it.isNotBlank() && it != "null" },
            status = o.optString("st").ifBlank { o.optString("status", "waiting") },
            currentTurnPlayer = (o.optString("turn").ifBlank { o.optString("current_turn_player") }).takeIf { it.isNotBlank() && it != "null" },
            requiredLetter = o.optString("req").ifBlank { o.optString("required_letter", "a") },
            turnSeq = if (o.has("seq")) o.optInt("seq", 0) else o.optInt("turn_seq", 0),
            turnDeadlineEpochMs = deadlineMs,
            p1BankMs = chessBank1 ?: o.optInt("p1_bank_ms", 180_000),
            p2BankMs = chessBank2 ?: o.optInt("p2_bank_ms", 180_000),
            p1Lives = if (o.has("l1")) o.optInt("l1", 3) else o.optInt("p1_lives", 3),
            p2Lives = if (o.has("l2")) o.optInt("l2", 3) else o.optInt("p2_lives", 3),
            minWordLength = if (o.has("minL")) o.optInt("minL", 2) else o.optInt("min_word_length", 2),
            winnerId = (o.optString("winner").ifBlank { o.optString("winner_id") }).takeIf { it.isNotBlank() && it != "null" },
            endReason = (o.optString("endReason").ifBlank { o.optString("end_reason") }).takeIf { it.isNotBlank() && it != "null" },
            disputeReason = o.optString("dispute_reason").takeIf { it.isNotBlank() && it != "null" },
            p1Reaction = (o.optString("rx1").ifBlank { o.optString("p1_reaction") }).takeIf { it.isNotBlank() && it != "null" },
            p2Reaction = (o.optString("rx2").ifBlank { o.optString("p2_reaction") }).takeIf { it.isNotBlank() && it != "null" },
            generation = o.optString("g").ifBlank { o.optString("generation") },
            revision = o.optLong("r", o.optLong("revision", 0L)),
            lexiconVersion = o.optString("lv").ifBlank { o.optString("lexiconVersion") },
            champWeek = o.optString("champWeek").takeIf { it.isNotBlank() && it != "null" },
        )
        return match.takeIf { validChessHeader(it) && (!chess ||
            (it.status != "active" && it.endReason !in setOf("timeout", "resign")) ||
            (o.opt("turn") is String && o.opt("turn") == it.currentTurnPlayer)) }
    }

    internal fun validChessHeader(m: RemoteDuelMatch): Boolean {
        val cap = chessBankMs(m.timerPolicy)?.toInt() ?: return true
        if (m.p1BankMs !in 0..cap || m.p2BankMs !in 0..cap) return false
        val activeBank = when (m.currentTurnPlayer) {
            m.player1Id -> m.p1BankMs
            m.player2Id -> m.p2BankMs.takeIf { m.player2Id != null }
            else -> null
        }
        val deadline = m.turnDeadlineEpochMs
        val participants = listOfNotNull(m.player1Id.takeIf { it.isNotBlank() }, m.player2Id)
        if (m.player1Id.isBlank() || m.player2Id?.isBlank() == true || participants.distinct().size != participants.size ||
            m.turnSeq < 0 || (m.currentTurnPlayer != null && m.currentTurnPlayer !in participants)) return false
        val freshBanks = m.p1BankMs == cap && m.p2BankMs == cap
        val positiveBanks = m.p1BankMs > 0 && m.p2BankMs > 0
        val noResult = m.winnerId == null && m.endReason == null
        return when (m.status) {
            "waiting" -> freshBanks && m.turnSeq == 0 && deadline == null && noResult
            "active" -> participants.size == 2 && activeBank != null && positiveBanks && noResult &&
                deadline != null && deadline >= activeBank.toLong() &&
                (m.turnSeq != 0 || freshBanks)
            "finished" -> participants.size == 2 && m.winnerId != null && m.winnerId in participants && !m.endReason.isNullOrBlank() &&
                (if (m.endReason == "timeout") {
                    activeBank == 0 && deadline != null && deadline > 0 &&
                        m.winnerId == (if (m.currentTurnPlayer == m.player1Id) m.player2Id else m.player1Id) &&
                        (if (m.currentTurnPlayer == m.player1Id) m.p2BankMs else m.p1BankMs) > 0
                } else positiveBanks)
            "voided" -> positiveBanks && m.winnerId == null && !m.endReason.isNullOrBlank()
            else -> false
        }
    }

    internal fun parseCompactLastMove(match: RemoteDuelMatch, last: JSONObject?): RemoteDuelMove? {
        if (last == null || hasWordV2Marker(last)) return null
        val seq = last.optInt("s", 0)
        if (seq <= 0) return null
        val lemmaId = last.optLong("i", 0L).takeIf { it > 0L }
        val pSlot = last.optInt("p", 1)
        val moverId = if (pSlot == 1) match.player1Id else (match.player2Id ?: "")
        val formId = last.optString("f")
        val nextLetter = last.optString("n")
        return RemoteDuelMove(
            id = "${match.id}:$seq",
            turnSeq = seq,
            playerId = moverId,
            submittedText = formId,
            canonicalWord = formId,
            lemmaEntryId = lemmaId,
            nextLetter = nextLetter,
            accepted = true,
        )
    }

    private fun parseMoveJson(o: JSONObject?): RemoteDuelMove? {
        if (o == null || hasWordV2Marker(o) || o.optString("id").isBlank()) return null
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

    private suspend fun ensureDuelTokenRegistered(installId: String, secretToken: String): Boolean {
        if (!isLegacySupabaseActive) return false
        val key = "$installId|${sha256RawHex(secretToken)}"
        if (key in registeredDuelTokens) return true
        val ok = duelRegisterToken(installId, secretToken)
        if (ok) registeredDuelTokens.add(key)
        return ok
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
        timerPolicy: String = "chess_30s",
        matchFormat: String = "escalating",
        topicFilter: String = "",
        code: String? = null,
        championship: Boolean = false,
        opId: String = java.util.UUID.randomUUID().toString(),
        ticketGeneration: String? = null,
        reservationId: String? = null,
    ): DuelMatchmakeResult = withContext(Dispatchers.IO) {
        if (isFirebaseFunctionsActive) {
            return@withContext runCatching {
                val fbBody = JSONObject()
                    .put("action", action)
                    .put("installId", installId)
                    .put("opId", opId)
                    .put("language", language)
                    .put("timerPolicy", timerPolicy)
                    .put("matchFormat", matchFormat)
                    .put("championship", championship)
                if (!ticketGeneration.isNullOrBlank()) fbBody.put("ticketGeneration", ticketGeneration)
                if (!reservationId.isNullOrBlank()) fbBody.put("reservationId", reservationId)
                if (!code.isNullOrBlank()) fbBody.put("code", code)
                val raw = postFirebaseFunction("duelMatchmake", fbBody)
                    ?: return@runCatching DuelMatchmakeResult("error", error = "OFFLINE")
                val o = JSONObject(raw)
                val err = o.optString("error").takeIf { it.isNotBlank() }
                if (err != null) return@runCatching DuelMatchmakeResult("error", error = err)
                DuelMatchmakeResult(
                    status = o.optString("status", "queued"),
                    code = o.optString("code"),
                    match = parseMatchJson(o.optJSONObject("match") ?: o.optJSONObject("header"), o.optString("matchId")),
                )
            }.getOrElse { DuelMatchmakeResult("error", error = "NETWORK_ERROR") }
        }
        runCatching {
            if (!ensureDuelTokenRegistered(installId, secretToken)) {
                return@runCatching DuelMatchmakeResult("error", error = "OFFLINE")
            }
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
        language: String = "en",
        formId: String? = null,
        generation: String = matchId,
        lexiconVersion: String = "2026.12.14",
    ): DuelSubmitResult = withContext(Dispatchers.IO) {
        if (isFirebaseFunctionsActive) {
            return@withContext runCatching {
                // §30.18.2 ID-only wire: send opaque formId + lemmaEntryId + opId; never send raw word text!
                val wireFormId = formId?.takeIf { it.isNotBlank() } ?: "$language:w:$lemmaEntryId"
                val fbBody = JSONObject()
                    .put("matchId", matchId)
                    .put("generation", generation)
                    .put("lexiconVersion", lexiconVersion)
                    .put("expectedTurnSeq", expectedTurnSeq)
                    .put("opId", idempotencyKey)
                    .put("formId", wireFormId)
                    .put("lemmaEntryId", lemmaEntryId)
                val raw = postFirebaseFunction("duelSubmitMove", fbBody)
                    ?: return@runCatching DuelSubmitResult("SERVICE_UNAVAILABLE")
                val o = JSONObject(raw)
                if (hasWordV2Marker(o) || hasWordV2Marker(o.optJSONObject("last")) ||
                    hasWordV2Marker(o.optJSONObject("move")) || hasWordV2Marker(o.optJSONObject("header")) ||
                    hasWordV2Marker(o.optJSONObject("match"))) return@runCatching DuelSubmitResult("SERVICE_UNAVAILABLE")
                val updated = parseMatchJson(o.optJSONObject("header") ?: o.optJSONObject("match"), matchId)
                val move = if (updated != null) {
                    RemoteDuelMove(
                        id = "$matchId:${expectedTurnSeq + 1}",
                        turnSeq = expectedTurnSeq + 1,
                        playerId = playerId,
                        submittedText = normWord,
                        canonicalWord = displayWord,
                        lemmaEntryId = lemmaEntryId,
                        nextLetter = updated.requiredLetter,
                        accepted = true,
                    ).also { mv ->
                        matchMoveCache.computeIfAbsent(matchId) { java.util.concurrent.ConcurrentHashMap() }[mv.turnSeq] = mv
                    }
                } else null
                DuelSubmitResult(
                    outcome = o.optString("outcome", "SERVICE_UNAVAILABLE"),
                    move = move,
                    match = updated,
                )
            }.getOrElse { DuelSubmitResult("SERVICE_UNAVAILABLE") }
        }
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
        if (isFirebaseFunctionsActive) {
            return@withContext runCatching {
                val fbBody = JSONObject()
                    .put("matchId", matchId)
                    .put("turnSeq", turnSeq)
                    .put("reason", "invalid_lexicon_entry")
                postFirebaseFunction("duelReportContent", fbBody)
                null
            }.getOrNull()
        }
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
        generation: String = matchId,
        expectedTurnSeq: Int = 0,
        opId: String = java.util.UUID.randomUUID().toString(),
    ): RemoteDuelMatch? = withContext(Dispatchers.IO) {
        if (isFirebaseFunctionsActive) {
            return@withContext runCatching {
                val fbBody = JSONObject()
                    .put("matchId", matchId)
                    .put("generation", generation)
                    .put("expectedTurnSeq", expectedTurnSeq)
                    .put("opId", opId)
                    .put("action", action)
                val raw = postFirebaseFunction("duelFinishOrClaim", fbBody) ?: return@runCatching null
                val obj = JSONObject(raw)
                val parsed = parseMatchJson(obj.optJSONObject("header") ?: obj.optJSONObject("match"), matchId)
                if (parsed?.status == "finished" || parsed?.status == "voided" || obj.optBoolean("roomDeleted", false)) {
                    matchMoveCache.remove(matchId)
                }
                parsed
            }.getOrNull()
        }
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
        generation: String = matchId,
        expectedRevision: Long = 1L,
    ): Boolean = withContext(Dispatchers.IO) {
        if (isFirebaseFunctionsActive) {
            return@withContext runCatching {
                val fbBody = JSONObject()
                    .put("matchId", matchId)
                    .put("generation", generation)
                    .put("expectedRevision", expectedRevision)
                    .put("reaction", reaction)
                val raw = postFirebaseFunction("duelSendReaction", fbBody) ?: return@runCatching false
                JSONObject(raw).optBoolean("ok", false)
            }.getOrDefault(false)
        }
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

    suspend fun duelRematchPropose(prevMatchId: String): Boolean = withContext(Dispatchers.IO) {
        if (!isFirebaseFunctionsActive) return@withContext false
        runCatching {
            val raw = postFirebaseFunction("duelRematchPropose", JSONObject().put("matchId", prevMatchId))
                ?: return@runCatching false
            JSONObject(raw).optBoolean("ok", false)
        }.getOrDefault(false)
    }

    suspend fun duelRematchAccept(prevMatchId: String, language: String = "en", timerPolicy: String = "chess_30s"): RemoteDuelMatch? =
        withContext(Dispatchers.IO) {
            if (!isFirebaseFunctionsActive) return@withContext null
            runCatching {
                val fbBody = JSONObject()
                    .put("matchId", prevMatchId)
                    .put("language", language)
                    .put("timerPolicy", timerPolicy)
                val raw = postFirebaseFunction("duelRematchAccept", fbBody) ?: return@runCatching null
                val o = JSONObject(raw)
                parseMatchJson(o.optJSONObject("header"), o.optString("matchId"))
            }.getOrNull()
        }

    suspend fun duelRematch(
        prevMatchId: String,
        actorId: String,
        secretToken: String,
    ): RemoteDuelMatch? = withContext(Dispatchers.IO) {
        if (isFirebaseFunctionsActive) {
            // §2.4 & §43.1: Consent-based 2-step rematch — never start a unilateral ticking clock!
            val accepted = duelRematchAccept(prevMatchId)
            if (accepted != null) return@withContext accepted
            duelRematchPropose(prevMatchId)
            return@withContext null
        }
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
        if (isFirebaseFunctionsActive) {
            return@withContext runCatching {
                val fbBody = JSONObject()
                    .put("targetUid", targetId)
                    .put("action", action)
                    .put("matchId", matchId ?: JSONObject.NULL)
                    .put("reason", reason)
                val raw = postFirebaseFunction("duelBlockOrReport", fbBody) ?: return@runCatching false
                JSONObject(raw).optBoolean("ok", false)
            }.getOrDefault(false)
        }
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
        if (isFirebaseFunctionsActive) {
            return@withContext runCatching {
                val fbBody = JSONObject().put("language", language).put("optOut", optOut)
                val raw = postFirebaseFunction("duelSetLeagueOptOut", fbBody) ?: return@runCatching false
                JSONObject(raw).optBoolean("ok", false)
            }.getOrDefault(false)
        }
        runCatching {
            if (!ensureDuelTokenRegistered(installId, secretToken)) return@runCatching false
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
        if (isFirebaseFunctionsActive) {
            return@withContext runCatching {
                val raw = postFirebaseFunction("duelGetLeagueCohort", JSONObject().put("language", language))
                    ?: return@runCatching null
                val o = JSONObject(raw)
                val arr = o.optJSONArray("cohort") ?: JSONArray()
                val list = buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.getJSONObject(i)
                        add(
                            DuelLeagueEntry(
                                aliasTag = item.optString("alias", item.optString("alias_tag", "------")),
                                isMe = item.optBoolean("is_me", false),
                                rating = item.optDouble("rating", 1500.0),
                                matchesPlayed = item.optInt("matches", item.optInt("matches_played", 0)),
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
        if (isFirebaseFunctionsActive) {
            return@withContext runCatching {
                val raw = postFirebaseFunction("duelGetActiveMatches", JSONObject()) ?: return@runCatching emptyList()
                val arr = JSONObject(raw).optJSONArray("matches") ?: return@runCatching emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        parseMatchJson(arr.optJSONObject(i))?.let(::add)
                    }
                }
            }.getOrDefault(emptyList())
        }
        runCatching {
            if (!ensureDuelTokenRegistered(installId, secretToken)) return@runCatching emptyList()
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
        if (isFirebaseFunctionsActive) {
            return@withContext runCatching {
                val raw = postFirebaseFunction("duelFetchMatchState", JSONObject().put("matchId", matchId))
                    ?: return@runCatching (null to emptyList())
                val o = JSONObject(raw)
                if (hasWordV2Marker(o) || hasWordV2Marker(o.optJSONObject("last"))) return@runCatching (null to emptyList())
                val match = parseMatchJson(o.optJSONObject("match"), matchId) ?: return@runCatching (null to emptyList())
                val cache = matchMoveCache.computeIfAbsent(matchId) { java.util.concurrent.ConcurrentHashMap() }
                parseCompactLastMove(match, o.optJSONObject("last"))?.let { lastMove ->
                    cache.putIfAbsent(lastMove.turnSeq, lastMove)
                }
                val moves = cache.values.sortedBy { it.turnSeq }
                if (match.status == "finished" || match.status == "voided") {
                    matchMoveCache.remove(matchId)
                }
                match to moves
            }.getOrDefault(null to emptyList())
        }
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

    suspend fun duelChampionshipEnroll(
        installId: String,
        secretToken: String,
        weekKey: String,
        alias: String,
        language: String = "en",
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isFirebaseFunctionsActive) return@withContext false
        runCatching {
            val body = JSONObject()
                .put("installId", installId)
                .put("weekKey", weekKey)
                .put("alias", alias)
                .put("language", language)
            val raw = postFirebaseFunction("duelChampionshipEnroll", body) ?: return@runCatching false
            JSONObject(raw).optBoolean("ok", false)
        }.getOrDefault(false)
    }

    suspend fun duelChampionshipWithdraw(
        installId: String,
        secretToken: String,
        weekKey: String,
        language: String = "en",
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isFirebaseFunctionsActive) return@withContext false
        runCatching {
            val body = JSONObject()
                .put("installId", installId)
                .put("weekKey", weekKey)
                .put("language", language)
            val raw = postFirebaseFunction("duelChampionshipWithdraw", body) ?: return@runCatching false
            JSONObject(raw).optBoolean("ok", false)
        }.getOrDefault(false)
    }

    suspend fun duelChampionshipStatus(
        installId: String,
        weekKey: String,
        language: String = "en",
    ): ChampionshipStatus? = withContext(Dispatchers.IO) {
        if (!isFirebaseFunctionsActive) return@withContext null
        runCatching {
            val body = JSONObject()
                .put("installId", installId)
                .put("weekKey", weekKey)
                .put("language", language)
            val raw = postFirebaseFunction("duelChampionshipStatus", body) ?: return@runCatching null
            val o = JSONObject(raw)
            val my = o.optJSONObject("myStats")
            ChampionshipStatus(
                weekKey = o.optString("weekKey", weekKey),
                enrolled = o.optBoolean("enrolled", false),
                points = my?.optInt("points", 0) ?: 0,
                wins = my?.optInt("wins", 0) ?: 0,
                matchesPlayed = my?.optInt("matchesPlayed", 0) ?: 0,
                bestChain = my?.optInt("bestChain", 0) ?: 0,
            )
        }.getOrNull()
    }

    suspend fun duelCallForChallenge(
        installId: String,
        secretToken: String,
        targetUid: String,
        language: String = "en",
        timerPolicy: String = "chess_30s",
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isFirebaseFunctionsActive) return@withContext false
        runCatching {
            val body = JSONObject()
                .put("installId", installId)
                .put("targetUid", targetUid)
                .put("language", language)
                .put("timerPolicy", timerPolicy)
            val raw = postFirebaseFunction("duelCallForChallenge", body) ?: return@runCatching false
            JSONObject(raw).optBoolean("ok", false)
        }.getOrDefault(false)
    }

    data class MatchStateEnvelope(
        val match: RemoteDuelMatch?,
        val lastMove: RemoteDuelMove?,
        val serverGeneration: String?,
        val serverRevision: Long?,
        val latestRevision: Long?,
    )

    suspend fun duelFetchMatchStateEnvelope(matchId: String): MatchStateEnvelope = withContext(Dispatchers.IO) {
        if (!FirebaseOnlineIdentityCoordinator.onlineGameplayAvailable() || !isFirebaseFunctionsActive) {
            return@withContext MatchStateEnvelope(null, null, null, null, null)
        }
        runCatching {
            val raw = postFirebaseFunction("duelFetchMatchState", JSONObject().put("matchId", matchId))
                ?: return@runCatching MatchStateEnvelope(null, null, null, null, null)
            val o = JSONObject(raw)
            if (o.optString("status") != "confirmed" || hasWordV2Marker(o) || hasWordV2Marker(o.optJSONObject("last"))) {
                return@runCatching MatchStateEnvelope(null, null, null, null, null)
            }
            val header = o.optJSONObject("match") ?: return@runCatching MatchStateEnvelope(null, null, null, null, null)
            val match = parseMatchJson(header, matchId) ?: return@runCatching MatchStateEnvelope(null, null, null, null, null)
            val gen = header.optString("g").takeIf { it.isNotBlank() } ?: matchId
            val rev = if (header.has("r")) header.optLong("r") else null
            val lastObj = o.optJSONObject("last")
            val lastRev = if (lastObj != null && lastObj.has("r")) lastObj.optLong("r") else null
            val lastMove = parseCompactLastMove(match, lastObj)
            MatchStateEnvelope(match, lastMove, gen, rev, lastRev)
        }.getOrElse { MatchStateEnvelope(null, null, null, null, null) }
    }

    suspend fun duelRawMatchmake(body: JSONObject): JSONObject? = withContext(Dispatchers.IO) {
        if (!FirebaseOnlineIdentityCoordinator.onlineGameplayAvailable() || !isFirebaseFunctionsActive) return@withContext null
        runCatching {
            val raw = postFirebaseFunction("duelMatchmake", body) ?: return@runCatching null
            JSONObject(raw)
        }.getOrNull()
    }

    suspend fun registerUserAccount(
        installId: String,
        appLang: String = "en",
        isChild: Boolean = false,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isFirebaseFunctionsActive) return@withContext false
        val owner = FirebaseAuthSession.registrationOwner() ?: return@withContext false
        runCatching {
            val body = JSONObject()
                .put("installId", installId)
                .put("platform", "android")
                .put("appLang", appLang)
                .put("isChild", isChild)
            val raw = postFirebaseFunction("registerUserAccount", body, requireOwnerEpoch = false, registrationOwner = owner)
                ?: return@runCatching false
            val epoch = registeredOwnerEpoch(JSONObject(raw), owner.uid, installId) ?: return@runCatching false
            FirebaseAuthSession.bindRegisteredInstall(owner, installId, epoch)
        }.getOrDefault(false)
    }

    private fun isCanonicalOwnerGeneration(value: String): Boolean = value.length == 36 &&
        value.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"))

    internal fun registeredOwnerEpoch(response: JSONObject, uid: String, installId: String): String? {
        val required = setOf("ok", "uid", "installId", "ownerEpoch", "replayed")
        val keys = response.keys().asSequence().toSet()
        if (keys != required && keys != required + "alias") return null
        if (response.opt("replayed") !is Boolean ||
            (response.has("alias") && response.opt("alias") !is String)) return null
        if (uid.isBlank() || installId.isBlank() || response.opt("ok") != true ||
            response.opt("uid") != uid || response.opt("installId") != installId) return null
        val epoch = response.opt("ownerEpoch") as? String ?: return null
        return epoch.takeIf(::isCanonicalOwnerGeneration)
    }

    internal enum class AccountDeletionResult { REQUESTED_PENDING, UNCONFIRMED, FAILED }

    internal fun deletionRequestReceiptPending(
        response: JSONObject, operationId: String,
    ): Boolean = isCanonicalOwnerGeneration(operationId) && response.keys().asSequence().toSet() ==
        setOf("requestAccepted", "deletionCompleted", "operationId", "status", "replayed") &&
        response.opt("replayed") is Boolean &&
        response.opt("operationId") == operationId &&
        response.opt("requestAccepted") == true &&
        response.opt("deletionCompleted") == false &&
        response.opt("status") == "requested"

    internal suspend fun requestAccountDeletion(
        owner: FirebaseAuthSession.DeletionOwner,
        dispatchCurrent: () -> Boolean,
    ): AccountDeletionResult = withContext(Dispatchers.IO) {
        if (!dispatchCurrent() || !FirebaseAuthSession.isCurrentDeletion(owner)) return@withContext AccountDeletionResult.UNCONFIRMED
        if (!isFirebaseFunctionsActive) return@withContext AccountDeletionResult.UNCONFIRMED
        runCatching {
            val body = JSONObject()
                .put("installId", owner.installId)
                .put("platform", "android")
                .put("operationId", owner.operationId)
                .put("expectedOwnerEpoch", owner.epoch)
                .put("confirmAccountDeletion", true)
            val raw = postFirebaseFunction("requestAccountDeletion", body,
                deletionOwner = owner, deletionDispatchCurrent = dispatchCurrent) ?: return@runCatching AccountDeletionResult.UNCONFIRMED
            // This endpoint only acknowledges a request; it is not a verified cascade-completion route.
            if (dispatchCurrent() && FirebaseAuthSession.isCurrentDeletion(owner) && deletionRequestReceiptPending(JSONObject(raw), owner.operationId))
                AccountDeletionResult.REQUESTED_PENDING else AccountDeletionResult.UNCONFIRMED
        }.getOrDefault(AccountDeletionResult.UNCONFIRMED)
    }

    suspend fun duelPrivateChallenge(
        operation: String,
        ownerReceipt: String,
        command: JSONObject,
    ): JSONObject? = withContext(Dispatchers.IO) {
        if (!isFirebaseFunctionsActive) return@withContext null
        runCatching {
            val envelope = JSONObject()
                .put("operation", operation)
                .put("ownerReceipt", ownerReceipt)
                .put("command", command)
            val raw = postFirebaseFunction("duelPrivateChallenge", envelope) ?: return@runCatching null
            JSONObject(raw)
        }.getOrNull()
    }

    suspend fun upsertFcmToken(
        token: String,
        platform: String = "android",
        quietStartHour: Int = 22,
        quietEndHour: Int = 8,
        notificationsOptIn: Boolean,
        installId: String = "",
        expectedRevision: Long? = null,
        operationId: String = java.util.UUID.randomUUID().toString(),
        timeZone: String = java.util.TimeZone.getDefault().id,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isFirebaseFunctionsActive) return@withContext false
        if (installId.length < 8) return@withContext false
        runCatching {
            val body = JSONObject()
                .put("installId", installId)
                .put("platform", platform)
                .put("notificationsOptIn", notificationsOptIn)
                .put("expectedRevision", expectedRevision ?: JSONObject.NULL)
                .put("operationId", operationId)
            if (notificationsOptIn) {
                val trimmed = token.trim()
                if (trimmed.length < 10 || trimmed.length > 4096) return@runCatching false
                body.put("token", trimmed)
                    .put("osPermissionGranted", true)
                    .put("timeZone", timeZone)
                    .put("quietStartHour", quietStartHour.coerceIn(0, 23))
                    .put("quietEndHour", quietEndHour.coerceIn(0, 23))
            }
            val raw = postFirebaseFunction("upsertFcmToken", body) ?: return@runCatching false
            JSONObject(raw).optBoolean("ok", false)
        }.getOrDefault(false)
    }

    // Held: no provider can prove the same learner/epoch/config through both independent reads.
    @Suppress("UNUSED_PARAMETER")
    suspend fun fetchRtdbLiveProjection(matchId: String): Pair<RemoteDuelMatch?, RemoteDuelMove?> = null to null

    /** Scoped raw callable exchange for the exact public queue protocol. Do not
     * use the legacy result normalizer: it discards server ticket receipts.
     * No account mint, fallback endpoint, redirects, automatic retry or stale
     * learner admission. The unbound auth/App Check providers keep this held.
     */
    internal suspend fun postRankedQueueCommand(
        expectedUid: String, expectedEpoch: String, fields: Map<String, Any>,
        admits: suspend () -> Boolean,
    ): String? = withContext(Dispatchers.IO) {
        val snapshot = remoteConfigSnapshot
        val endpoint = approvedCallableUrl(snapshot.config.functionsBaseUrl, "duelMatchmake")
            ?: return@withContext null
        fun current(): Boolean = expectedUid.isNotBlank() && expectedEpoch.isNotBlank() &&
            !FirebaseAuthSession.deletionPending() && remoteConfigSnapshot === snapshot && isFirebaseFunctionsActive &&
            FirebaseAuthSession.trustedMountedUid() == expectedUid &&
            FirebaseAuthSession.trustedOwnerEpoch() == expectedEpoch &&
            approvedCallableUrl(cachedConfig.functionsBaseUrl, "duelMatchmake") == endpoint
        suspend fun admitted(): Boolean {
            currentCoroutineContext().ensureActive()
            return current() && admits() && current()
        }
        if (!admitted() || System.currentTimeMillis() < callableRateLimitUntilMs) return@withContext null
        val appCheck = FirebaseAuthSession.currentAppCheckToken() ?: return@withContext null
        val idToken = FirebaseAuthSession.validIdToken()?.takeIf { it.isNotBlank() } ?: return@withContext null
        val envelope = JSONObject().put("data", JSONObject(fields)).toString()
        if (envelope.toByteArray(Charsets.UTF_8).size > 4096 || !admitted() ||
            FirebaseAuthSession.currentAppCheckToken() != appCheck) return@withContext null
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            doOutput = true
            connectTimeout = 6000
            readTimeout = 10000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $idToken")
            setRequestProperty("X-Firebase-AppCheck", appCheck)
        }
        try {
            if (!admitted() || FirebaseAuthSession.currentAppCheckToken() != appCheck) return@withContext null
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                if (!admitted() || FirebaseAuthSession.currentAppCheckToken() != appCheck) return@withContext null
                it.write(envelope)
            }
            val status = conn.responseCode
            if (!admitted()) return@withContext null
            if (status == 429) {
                callableRateLimitUntilMs = System.currentTimeMillis() + RATE_LIMIT_BACKOFF_MS
                return@withContext null
            }
            if (status !in 200..299) return@withContext null
            val response = conn.inputStream.use(::readBoundedRemoteConfig) ?: return@withContext null
            if (!admitted()) return@withContext null
            response
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    internal data class CallableAuthHeaders(val idToken: String, val appCheckToken: String)

    internal fun prepareCallableAuthHeaders(
        current: () -> Boolean,
        idTokenProvider: () -> String?,
        appCheckProvider: () -> String?,
    ): CallableAuthHeaders? {
        if (!current()) return null
        val idToken = idTokenProvider()?.takeIf { it.isNotBlank() } ?: return null
        if (!current()) return null
        val appCheckToken = appCheckProvider()?.takeIf { it.isNotBlank() } ?: return null
        if (!current()) return null
        return CallableAuthHeaders(idToken, appCheckToken)
    }

    internal fun parseCallableResult(raw: String): String? {
        // Reject permissive JSONObject grammar, duplicate keys and trailing data first.
        if (raw.indexOf('\u0000') >= 0 || !withinRemoteConfigDepth(raw)) return null
        return runCatching {
            val scanner = MiniJson.Scanner(StringReader(raw), strict = true)
            val root = scanner.parseValue() as? Map<*, *> ?: return@runCatching null
            scanner.skipWhitespace()
            if (scanner.peek() != -1 || root.keys != setOf("result") || root["result"] !is Map<*, *>)
                return@runCatching null
            JSONObject(raw).optJSONObject("result")?.toString()
        }.getOrNull()
    }

    private fun postFirebaseFunction(
        functionName: String,
        data: JSONObject,
        requireOwnerEpoch: Boolean = true,
        deletionOwner: FirebaseAuthSession.DeletionOwner? = null,
        registrationOwner: FirebaseAuthSession.RegistrationOwner? = null,
        deletionDispatchCurrent: () -> Boolean = { false },
    ): String? {
        fun deletionAdmission(): Boolean = if (deletionOwner == null) !FirebaseAuthSession.deletionPending() &&
            (registrationOwner == null || (functionName == "registerUserAccount" && FirebaseAuthSession.isCurrentRegistration(registrationOwner)))
            else functionName == "requestAccountDeletion" && deletionDispatchCurrent() && FirebaseAuthSession.isCurrentDeletion(deletionOwner)
        if (!isFirebaseFunctionsActive || !deletionAdmission()) return null
        val nowMs = System.currentTimeMillis()
        if (nowMs < callableRateLimitUntilMs) return null
        val uid = FirebaseAuthSession.trustedMountedUid() ?: return null
        val snapshot = remoteConfigSnapshot
        val endpoint = approvedCallableUrl(snapshot.config.functionsBaseUrl, functionName) ?: return null
        val epoch = if (requireOwnerEpoch) FirebaseAuthSession.trustedOwnerEpoch() ?: return null else FirebaseAuthSession.trustedOwnerEpoch()
        fun current() = remoteConfigSnapshot === snapshot && isFirebaseFunctionsActive && deletionAdmission() && FirebaseAuthSession.trustedMountedUid() == uid &&
            (!requireOwnerEpoch || FirebaseAuthSession.trustedOwnerEpoch() == epoch) &&
            approvedCallableUrl(cachedConfig.functionsBaseUrl, functionName) == endpoint
        val envelope = runCatching { JSONObject().put("data", data).toString() }.getOrNull() ?: return null
        val headers = prepareCallableAuthHeaders(::current, FirebaseAuthSession::validIdToken, FirebaseAuthSession::currentAppCheckToken)
            ?: return null
        if (!current()) return null
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            doOutput = true
            connectTimeout = 6000
            readTimeout = 10000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer ${headers.idToken}")
            setRequestProperty("X-Firebase-AppCheck", headers.appCheckToken)
        }
        return try {
            if (!current()) return null
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(envelope) }
            val status = conn.responseCode
            if (!current()) return null
            if (status == 429) {
                callableRateLimitUntilMs = System.currentTimeMillis() + RATE_LIMIT_BACKOFF_MS
                return null
            }
            if (status == 200) {
                val text = conn.inputStream.bufferedReader().readText()
                if (!current()) return null
                parseCallableResult(text)
            } else null
        } catch (_: Throwable) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun get(path: String): String? {
        if (!isLegacySupabaseActive) return null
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

    private data class HttpResponse(val status: Int?, val body: String?)

    private fun post(path: String, jsonBody: String): String? = postResponse(path, jsonBody).body

    private fun postResponse(path: String, jsonBody: String): HttpResponse {
        if (!isLegacySupabaseActive) return HttpResponse(null, null)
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
            val status = conn.responseCode
            val body = if (status in 200..299) conn.inputStream.bufferedReader().readText() else null
            HttpResponse(status, body)
        } catch (_: Throwable) {
            HttpResponse(null, null)
        } finally {
            conn.disconnect()
        }
    }
}
