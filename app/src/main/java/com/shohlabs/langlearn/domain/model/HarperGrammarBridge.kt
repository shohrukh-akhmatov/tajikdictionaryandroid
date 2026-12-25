package com.shohlabs.langlearn.domain.model

import com.shohlabs.langlearn.core.json.MiniJson
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

object HarperGrammarBridge {
    val isNativeLoaded: Boolean = runCatching {
        System.loadLibrary("harper_bridge")
    }.isSuccess

    /**
     * Single dedicated daemon thread used for all offline Harper grammar checks so:
     * - UI thread never blocks on cold dictionary load (especially on older/budget phones)
     * - Rust's thread_local LintGroup is allocated exactly once in RAM.
     */
    val grammarDispatcher: CoroutineDispatcher by lazy {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "jahon-harper-grammar").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }

    @JvmStatic
    private external fun nativeCheck(text: String): String

    fun check(text: String): List<WritingIssue> {
        if (!isNativeLoaded || text.isBlank()) return emptyList()
        val raw = runCatching { nativeCheck(text) }.getOrNull() ?: return emptyList()
        return runCatching {
            val arr = MiniJson.asArr(MiniJson.parse(raw))
            arr.mapNotNull { item ->
                val obj = MiniJson.asObj(item)
                if (obj.isEmpty()) return@mapNotNull null
                WritingIssue(
                    original = MiniJson.asStr(obj["snippet"]).orEmpty(),
                    suggestion = MiniJson.asStr(obj["suggestion"]).orEmpty(),
                    reason = MiniJson.asStr(obj["explanation"]).orEmpty(),
                    grammarTopicId = MiniJson.asStr(obj["topic_id"]).orEmpty(),
                    id = MiniJson.asStr(obj["id"]).orEmpty(),
                    harperKind = MiniJson.asStr(obj["kind"]),
                )
            }
        }.getOrDefault(emptyList())
    }

    suspend fun checkAsync(text: String): List<WritingIssue> =
        withContext(grammarDispatcher) { check(text) }
}
