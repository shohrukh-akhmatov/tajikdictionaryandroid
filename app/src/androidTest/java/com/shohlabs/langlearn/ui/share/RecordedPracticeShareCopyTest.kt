package com.shohlabs.langlearn.ui.share

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.domain.model.CefrLevel
import com.shohlabs.langlearn.domain.model.GamificationSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class RecordedPracticeShareCopyTest {

    private fun localizedContext(language: String): Context {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(Locale.forLanguageTag(language))
        return context.createConfigurationContext(configuration)
    }

    private fun summary(streak: Int) = GamificationSummary(
        totalXp = 47, level = 8, xpInCurrentLevel = 3, xpForNextLevel = 20,
        currentStreakDays = streak, longestStreakDays = 12, activeDaysCount = 17,
        totalStudySeconds = 48, totalReviews = 30, overallAccuracyPercent = 72,
        todayReviewed = 5, todayLearned = 2, dailyGoal = 5, encounteredCount = 21,
        learningCount = 10, masteredCount = 7, dueNowCount = 2,
        estimatedKnownWords = 9999, textRecognitionPercent = 96.0, cefrLevel = CefrLevel.C2,
        totalLexiconCount = 20000, tierBreakdown = emptyList(), recent7Days = emptyList(),
        badges = emptyList(),
    )

    @Test
    fun progressInEveryLocaleUsesNeutralTitleAndOnlyRecordedMetrics() {
        for ((language, title) in listOf(
            "en" to "Progress", "ru" to "Прогресс", "tg" to "Пешрафт", "uz" to "Taraqqiyot",
        )) {
            val context = localizedContext(language)
            val identity = ShareIdentity("fixture-avatar", "Fixture")
            for (streak in listOf(0, 4)) {
                val card = ShareCardsContent.progress(context, summary(streak), "inferred-title", identity)
                assertEquals(if (streak == 0) title else context.getString(R.string.share_headline_streak, streak), card.headline)
                assertNull(card.subtitle)
                assertEquals(
                    listOf(
                        ShareStat("47", "XP"),
                        ShareStat("7", context.getString(R.string.share_stat_mastered)),
                        ShareStat("17", context.getString(R.string.analytics_active_days)),
                        ShareStat("$streak", context.getString(R.string.share_stat_streak)),
                    ),
                    card.stats,
                )
                assertEquals(identity, card.identity)
                val text = card.shareText(context)
                assertFalse(text.contains("9999"))
                assertFalse(text.contains("C2"))
                assertFalse(text.contains("inferred-title"))
            }
        }
    }

    @Test
    fun roundOmitsInferredLevelWithoutChangingRecordedStats() {
        for (language in listOf("en", "ru", "tg", "uz")) {
            val context = localizedContext(language)
            val card = ShareCardsContent.round(context, 11, 83, 2, 4, "C2")
            assertEquals(context.getString(R.string.share_headline_round), card.headline)
            assertNull(card.subtitle)
            assertEquals(
                listOf(
                    ShareStat("+11", "XP"),
                    ShareStat("83%", context.getString(R.string.share_stat_accuracy)),
                    ShareStat("2", context.getString(R.string.share_stat_new_words)),
                    ShareStat("4", context.getString(R.string.share_stat_streak)),
                ),
                card.stats,
            )
            assertFalse(card.shareText(context).contains("C2"))
            val noBonus = ShareCardsContent.round(context, 0, 0, 0, 0, "C2")
            assertEquals(
                listOf(ShareStat("+0", "XP"), ShareStat("0%", context.getString(R.string.share_stat_accuracy))),
                noBonus.stats,
            )
        }
    }
}
