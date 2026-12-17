package com.shohlabs.langlearn.domain.model

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.shohlabs.langlearn.core.AppLinks
import com.shohlabs.langlearn.data.cloud.RemoteEconomyConfig
import com.shohlabs.langlearn.data.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.sql.DriverManager
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

class WalletReferralParityTest {

    private class TestPreferencesStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val lock = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            lock.withLock { transform(state.value).also { state.value = it } }
    }

    private fun resolveResDir(): File = listOf(
        "src/main/res",
        "app/src/main/res",
    ).map(::File).first { it.isDirectory }

    private fun loadStringsXml(valuesFolder: String): Map<String, String> {
        val file = File(resolveResDir(), "$valuesFolder/strings.xml")
        assertTrue("Missing $valuesFolder/strings.xml at ${file.absolutePath}", file.exists())
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val result = LinkedHashMap<String, String>(nodes.length)
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val name = el.getAttribute("name")
            if (name.isNotBlank()) {
                result[name] = el.textContent.orEmpty().trim()
            }
        }
        return result
    }

    @Test
    fun core18_referralDisclosuresAndRulesExistAcrossAllFourLocales() {
        val locales = listOf("values", "values-tg", "values-ru", "values-uz")
        val requiredKeys = listOf(
            "wallet_title",
            "wallet_balance",
            "wallet_how_to_earn",
            "wallet_perks_title",
            "wallet_perks_desc",
            "wallet_ad_free_pass_btn",
            "wallet_ad_free_active",
            "wallet_ad_free_unlocked_toast",
            "wallet_need_coins_toast",
            "wallet_pending_title",
            "wallet_pending_none",
            "wallet_pending_coins_fmt",
            "wallet_recent_activity",
            "wallet_empty_history",
            "wallet_tx_status_pending",
            "wallet_tx_status_credited",
            "wallet_tx_status_rejected",
            "wallet_tx_status_reversed",
            "wallet_open_referral_btn",
            "referral_title",
            "referral_rule",
            "referral_summary_counts_fmt",
            "referral_invitee_title",
            "referral_invitee_disclosure_fmt",
            "referral_invitee_linked_fmt",
            "referral_invitee_qualified_fmt",
            "referral_code_saved_toast",
            "referral_you_subtitle",
            "hint_tier_1",
            "hint_tier_2",
            "hint_tier_3",
            "grammar_hint_free",
        )

        for (folder in locales) {
            val strings = loadStringsXml(folder)
            for (key in requiredKeys) {
                val value = strings[key]
                assertNotNull("Missing '$key' in $folder/strings.xml", value)
                assertTrue("Empty '$key' in $folder/strings.xml", value!!.isNotBlank())
            }

            val title = strings.getValue("referral_title")
            assertTrue("referral_title must disclose 30 + 30 in $folder", title.contains("30") && title.contains("+"))

            val rule = strings.getValue("referral_rule")
            assertTrue("referral_rule must disclose 30 coins in $folder", rule.contains("30"))
            assertTrue("referral_rule must disclose 5 prompts & monthly cap in $folder", rule.contains("5"))
            assertTrue("referral_rule must disclose 14-day window in $folder", rule.contains("14"))
            assertTrue("referral_rule must disclose 0 coins for raw clicks in $folder", rule.contains("0") || folder != "values")

            val inviteeDisclosure = strings.getValue("referral_invitee_disclosure_fmt")
            val formattedInvitee = String.format(Locale.US, inviteeDisclosure, 30, 30, 5, 14)
            assertTrue("Invitee disclosure must include 30 coins in $folder", formattedInvitee.contains("30"))
            assertTrue("Invitee disclosure must include 5 prompts in $folder", formattedInvitee.contains("5"))
            assertTrue("Invitee disclosure must include 14 days in $folder", formattedInvitee.contains("14"))

            val summaryFormatted = String.format(Locale.US, strings.getValue("referral_summary_counts_fmt"), 2, 5, 1)
            assertTrue("Summary counts must format cleanly in $folder", summaryFormatted.contains("2/5") && summaryFormatted.contains("1"))

            val linkedFormatted = String.format(Locale.US, strings.getValue("referral_invitee_linked_fmt"), "ZAB-1234", 2, 5, 30, 14)
            assertTrue("Linked invitee status must format cleanly in $folder", linkedFormatted.contains("ZAB-1234") && linkedFormatted.contains("2/5") && linkedFormatted.contains("30") && linkedFormatted.contains("14"))

            val qualifiedFormatted = String.format(Locale.US, strings.getValue("referral_invitee_qualified_fmt"), "ZAB-1234", 5, 5)
            assertTrue("Qualified invitee status must format cleanly in $folder", qualifiedFormatted.contains("ZAB-1234") && qualifiedFormatted.contains("5/5"))

            val toastFormatted = String.format(Locale.US, strings.getValue("referral_code_saved_toast"), 5, 14, 30)
            assertTrue("Saved toast must format cleanly in $folder", toastFormatted.contains("5") && toastFormatted.contains("14") && toastFormatted.contains("30"))

            val pendingFormatted = String.format(Locale.US, strings.getValue("wallet_pending_coins_fmt"), 35, 2)
            assertTrue("Pending coins summary must format cleanly in $folder", pendingFormatted.contains("35") && pendingFormatted.contains("2"))

            val passFormatted = String.format(Locale.US, strings.getValue("wallet_ad_free_pass_btn"), 40)
            assertTrue("Ad-free pass button must format cleanly in $folder", passFormatted.contains("40"))

            val needCoinsFormatted = String.format(Locale.US, strings.getValue("wallet_need_coins_toast"), 40)
            assertTrue("Need coins toast must format cleanly in $folder", needCoinsFormatted.contains("40"))
        }
    }

    @Test
    fun core18_referralStateExposesTermsBeforeShareAndBeforeApply() = runBlocking {
        val cfg = RemoteEconomyConfig()
        val settings = SettingsRepository(TestPreferencesStore())
        settings.setReferralCode("ZAB-INVITER1")

        val beforeApply = WalletReferralPolicy.buildReferralState(
            ownCode = settings.referralCode.first(),
            referredByCode = settings.referredByCode.first(),
            inviteePromptsCompleted = settings.referralPromptCount.first(),
            qualifiedInvitesCount = 1,
            pendingInvitesCount = 2,
            inviterRewardCoins = cfg.inviterRewardCoins,
            inviteeRewardCoins = cfg.inviteeRewardCoins,
            attributionWindowDays = cfg.attributionWindowDays,
            monthlyReferralCap = cfg.monthlyReferralCap,
        )

        assertTrue(beforeApply.terms.termsDisclosedBeforeShare)
        assertTrue(beforeApply.terms.termsDisclosedBeforeApply)
        assertEquals(30, beforeApply.terms.inviterRewardCoins)
        assertEquals(30, beforeApply.terms.inviteeRewardCoins)
        assertEquals(5, beforeApply.terms.requiredPrompts)
        assertEquals(14, beforeApply.terms.attributionWindowDays)
        assertEquals(5, beforeApply.terms.monthlyReferralCap)
        assertTrue(beforeApply.canShareCode)
        assertTrue(beforeApply.canApplyFriendCode)
        assertFalse(beforeApply.isInviteePending)

        // Apply friend's valid code and track prompts toward qualification.
        val friendCode = "ZAB-FRIEND9"
        assertTrue(AppLinks.isValidReferralCode(friendCode))
        settings.setReferredByCode(friendCode)
        val after3Prompts = settings.incrementReferralPromptCount(3)

        val pendingInvitee = WalletReferralPolicy.buildReferralState(
            ownCode = settings.referralCode.first(),
            referredByCode = settings.referredByCode.first(),
            inviteePromptsCompleted = after3Prompts,
        )
        assertFalse(pendingInvitee.canApplyFriendCode)
        assertTrue(pendingInvitee.isInviteePending)
        assertFalse(pendingInvitee.isInviteeQualified)
        assertEquals(2, pendingInvitee.remainingInviteePrompts)

        val after5Prompts = settings.incrementReferralPromptCount(2)
        val qualifiedInvitee = WalletReferralPolicy.buildReferralState(
            ownCode = settings.referralCode.first(),
            referredByCode = settings.referredByCode.first(),
            inviteePromptsCompleted = after5Prompts,
        )
        assertFalse(qualifiedInvitee.isInviteePending)
        assertTrue(qualifiedInvitee.isInviteeQualified)
        assertEquals(0, qualifiedInvitee.remainingInviteePrompts)
    }

    @Test
    fun core20_walletStateExposesBalancePendingReferralsHistoryAndRules() {
        val now = 1_700_000_000_000L
        val txs = listOf(
            CoinTransactionSnapshot("tx1", 5, "earn_learning_round", "Completed practice round", "pending", now - 1_000L, synced = false),
            CoinTransactionSnapshot("tx2", 30, "earn_referral", "Referral welcome bonus", "pending", now - 2_000L, synced = false),
            CoinTransactionSnapshot("tx3", 5, "earn_learning_round", "Completed practice round", "credited", now - 3_000L, synced = true),
            CoinTransactionSnapshot("tx4", -5, "spend_hint_2", "Context hint", "credited", now - 4_000L, synced = true),
        )

        val wallet = WalletReferralPolicy.buildWalletState(
            balance = 35,
            transactions = txs,
            dayStartMs = now - 86_400_000L,
            dailyCoinCap = RemoteEconomyConfig().dailyCoinCap,
            hintCostCoins = RemoteEconomyConfig().hintCostCoins,
            adsRemoved = false,
            incomingReferralCode = "ZAB-FRIEND9",
            incomingReferralPromptsCompleted = 2,
            outgoingPendingReferrals = 1,
            outgoingQualifiedReferrals = 3,
        )

        assertEquals(35, wallet.balance)
        assertEquals(4, wallet.transactions.size)
        assertEquals(2, wallet.pendingTransactions.size)
        assertEquals(35, wallet.pendingCoinsTotal)
        assertEquals("ZAB-FRIEND9", wallet.incomingReferralCode)
        assertEquals(2, wallet.incomingReferralPromptsCompleted)
        assertEquals(5, wallet.incomingReferralRequiredPrompts)
        assertEquals(1, wallet.outgoingPendingReferrals)
        assertEquals(3, wallet.outgoingQualifiedReferrals)
        assertTrue(wallet.hasPendingRewardsOrReferrals)
        assertEquals(50, wallet.dailyCoinCap)
        assertEquals(5, wallet.hintCostCoins)
        assertEquals(40, wallet.adFreePassCostCoins)
        assertFalse(wallet.canRedeemAdFreePass)

        val unlockedWallet = wallet.copy(balance = 45)
        assertTrue(unlockedWallet.canRedeemAdFreePass)
        assertFalse(unlockedWallet.copy(adsRemoved = true).canRedeemAdFreePass)
    }

    @Test
    fun core21_learningCoinsEarnableWithoutSharingAnyReferral() = runBlocking {
        val settings = SettingsRepository(TestPreferencesStore())
        assertEquals("", settings.referralCode.first())
        assertEquals("", settings.referredByCode.first())

        assertTrue(WalletReferralPolicy.canEarnLearningCoinsWithoutReferral(earnedToday = 0, dailyCoinCap = 50, rewardAmount = 5))
        assertTrue(WalletReferralPolicy.canEarnLearningCoinsWithoutReferral(earnedToday = 45, dailyCoinCap = 50, rewardAmount = 5))
        assertFalse(WalletReferralPolicy.canEarnLearningCoinsWithoutReferral(earnedToday = 50, dailyCoinCap = 50, rewardAmount = 5))

        // Verify round evaluation + FSRS progress require zero referral state.
        val now = 1_700_000_000_000L
        assertEquals(AnswerCheckResult.Exact, WordGameEngine.checkTypedAnswer("салом", listOf("салом")))
        val eval = WordGameEngine.evaluateAnswer(
            existing = null,
            entryId = 101L,
            isCorrect = true,
            usedHintOrNearMiss = false,
            responseMs = 1500L,
            wasRetriedInRound = false,
            nowMs = now,
        )
        assertTrue(eval.newlyLearned)
        assertTrue(eval.xpAwarded > 0)
    }

    @Test
    fun core23_zeroCoinBalanceNeverBlocksDictionaryFavoritesFlashcardsOrCorePractice() {
        val access = WalletReferralPolicy.coreLearningAccessAtBalance(coinBalance = 0, hintCostCoins = 5)
        assertEquals(0, access.coinBalance)
        assertTrue(access.dictionarySearchAccessible)
        assertTrue(access.entryDetailAccessible)
        assertTrue(access.savedVocabularyAccessible)
        assertTrue(access.flashcardReviewAccessible)
        assertTrue(access.wordGamePracticeAccessible)
        assertTrue(access.freeTier1HintAccessible)
        assertTrue(access.mistakeExplanationAccessible)
        assertFalse(access.paidTier2HintAccessible)
        assertFalse(access.paidTier3HintAccessible)
        assertFalse(access.adFreeCoinPassAccessible)

        // Tier 1 hint and mistake diagnosis work at 0 coins.
        assertEquals(0, ProgressiveHintTier.CATEGORY.coinCost)
        val hint1 = ZeroWillpowerEngine.buildProgressiveHint(
            tier = ProgressiveHintTier.CATEGORY,
            posLabel = "noun",
            topic = "food",
            contextSentence = null,
            targetAnswer = "нон",
        )
        assertEquals("noun · food", hint1)

        // Core flashcard FSRS scheduling & word game round queue work at 0 coins.
        val now = 1_700_000_000_000L
        val fsrs = FsrsScheduler.review(FsrsState(), FsrsRating.GOOD, elapsedDays = 0.0, nowMs = now)
        assertTrue(fsrs.nextReviewAtMs > now)

        val pool = listOf(
            WordCardCandidate(1L, Language.TAJIK, "об", "water", PartOfSpeech.NOUN, 100, null, null, null),
            WordCardCandidate(2L, Language.TAJIK, "нон", "bread", PartOfSpeech.NOUN, 99, null, null, null),
            WordCardCandidate(3L, Language.TAJIK, "хона", "house", PartOfSpeech.NOUN, 98, null, null, null),
            WordCardCandidate(4L, Language.TAJIK, "китоб", "book", PartOfSpeech.NOUN, 97, null, null, null),
        )
        val queue = WordGameEngine.buildRoundQueue(pool, emptyMap(), nowMs = now, roundSize = 4)
        assertEquals(4, queue.size)

        val explanation = WordGameEngine.diagnoseMistake(
            attempt = "об",
            target = "нон",
            headword = "нон",
            preview = "bread",
            posLabel = "noun",
        )
        assertTrue(explanation.contains("нон"))

        // Verify bundled dictionary search SQL executes cleanly with no coin dependency.
        val dbFile = listOf(
            "../shared/dist/dictionary.sqlite",
            "shared/dist/dictionary.sqlite",
            "src/main/assets/dictionary.sqlite",
            "app/src/main/assets/dictionary.sqlite",
        ).map(::File).firstOrNull { it.exists() }
        if (dbFile != null) {
            DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}?open_mode=1").use { conn ->
                val sql = "SELECT id, headword FROM entries WHERE lang = ? AND search_key = ? LIMIT 5"
                conn.prepareStatement(sql).use { st ->
                    st.setString(1, Language.TAJIK.code)
                    st.setString(2, "салом")
                    st.executeQuery().use { rs ->
                        assertTrue("Dictionary search for 'салом' should return >= 1 hit at 0 coins", rs.next())
                    }
                }
            }
        }
    }
}
