package com.shohlabs.langlearn.data.dictionary

import com.shohlabs.langlearn.domain.model.ImmersionMode
import java.time.LocalDate

internal data class PicturedDailyWord<Word : Any, Picture : Any>(
    val word: Word,
    val picture: Picture,
)

/** The mounted Home card can only use a curated word paired with a successfully loaded picture. */
internal suspend fun <Word : Any, Picture : Any> selectPicturedDailyWord(
    pool: List<String>,
    date: LocalDate,
    lookupWord: (String) -> Word?,
    imageKeyFor: (Word) -> String?,
    loadPicture: suspend (String) -> Picture?,
): PicturedDailyWord<Word, Picture>? {
    if (pool.isEmpty()) return null
    val start = Math.floorMod(date.toEpochDay(), pool.size.toLong()).toInt()
    for (step in 0 until minOf(pool.size, 8)) {
        val headword = pool[(start + step) % pool.size]
        val word = lookupWord(headword) ?: continue
        val imageKey = imageKeyFor(word)?.takeIf { it.isNotBlank() } ?: continue
        val picture = loadPicture(imageKey) ?: continue
        return PicturedDailyWord(word, picture)
    }
    return null
}

/** The same sanitized preview feeds the Home text, fallback speech and share card. */
internal fun allowsPicturedDailyPreview(immersionLevel: String, previewLanguage: String): Boolean =
    when {
        ImmersionMode.SUPPORT.code.equals(immersionLevel.trim(), ignoreCase = true) -> true
        ImmersionMode.BRIDGE.code.equals(immersionLevel.trim(), ignoreCase = true) -> true
        ImmersionMode.IMMERSION.code.equals(immersionLevel.trim(), ignoreCase = true) -> previewLanguage == "en"
        else -> false
    }
