package com.shohlabs.langlearn.domain.model

import kotlin.math.max

/**
 * Pure domain representation of a coin ledger entry for Wallet UI and policy checks.
 */
data class CoinTransactionSnapshot(
    val id: String,
    val amount: Int,
    val kind: String,
    val reason: String,
    val status: String,
    val createdAtMs: Long,
    val synced: Boolean,
) {
    val isPending: Boolean get() = status == "pending"
    val isLearningEarning: Boolean get() = amount > 0 && kind.startsWith("earn_learning")
}

/**
 * Guaranteed referral terms disclosed to both inviter and invited learner before sharing or applying a code.
 */
data class ReferralDisclosureTerms(
    val inviterRewardCoins: Int = WalletReferralPolicy.DEFAULT_REFERRAL_REWARD_COINS,
    val inviteeRewardCoins: Int = WalletReferralPolicy.DEFAULT_REFERRAL_REWARD_COINS,
    val requiredPrompts: Int = WalletReferralPolicy.REFERRAL_REQUIRED_PROMPTS,
    val attributionWindowDays: Int = WalletReferralPolicy.DEFAULT_ATTRIBUTION_WINDOW_DAYS,
    val monthlyReferralCap: Int = WalletReferralPolicy.DEFAULT_MONTHLY_REFERRAL_CAP,
    val rawClickRewardCoins: Int = 0,
    val termsDisclosedBeforeShare: Boolean = true,
    val termsDisclosedBeforeApply: Boolean = true,
)

/**
 * UI/domain state for the Referral screen covering both inviter and invited-learner flows (`CORE-18`).
 */
data class ReferralScreenState(
    val ownCode: String,
    val referredByCode: String,
    val inviteePromptsCompleted: Int,
    val qualifiedInvitesCount: Int,
    val pendingInvitesCount: Int,
    val terms: ReferralDisclosureTerms = ReferralDisclosureTerms(),
) {
    val canShareCode: Boolean get() = ownCode.isNotBlank()
    val canApplyFriendCode: Boolean get() = referredByCode.isBlank()
    val isInviteePending: Boolean
        get() = referredByCode.isNotBlank() && inviteePromptsCompleted < terms.requiredPrompts
    val isInviteeQualified: Boolean
        get() = referredByCode.isNotBlank() && inviteePromptsCompleted >= terms.requiredPrompts
    val remainingInviteePrompts: Int
        get() = max(0, terms.requiredPrompts - inviteePromptsCompleted)
}

/**
 * UI/domain state for the Coin Wallet screen (`CORE-20`).
 */
data class WalletScreenState(
    val balance: Int,
    val earnedToday: Int,
    val dailyCoinCap: Int,
    val hintCostCoins: Int,
    val adFreePassCostCoins: Int,
    val adsRemoved: Boolean,
    val transactions: List<CoinTransactionSnapshot>,
    val pendingTransactions: List<CoinTransactionSnapshot>,
    val pendingCoinsTotal: Int,
    val incomingReferralCode: String,
    val incomingReferralPromptsCompleted: Int,
    val incomingReferralRequiredPrompts: Int,
    val outgoingPendingReferrals: Int,
    val outgoingQualifiedReferrals: Int,
) {
    val hasPendingRewardsOrReferrals: Boolean
        get() = pendingTransactions.isNotEmpty() ||
            (incomingReferralCode.isNotBlank() && incomingReferralPromptsCompleted < incomingReferralRequiredPrompts) ||
            outgoingPendingReferrals > 0

    val canRedeemAdFreePass: Boolean
        get() = balance >= adFreePassCostCoins && !adsRemoved

    val canEarnMoreLearningCoinsToday: Boolean
        get() = earnedToday < dailyCoinCap
}

/**
 * Access flags guaranteeing core dictionary and learning flows remain open at 0 coins (`CORE-23`).
 */
data class CoreLearningAccessSnapshot(
    val coinBalance: Int,
    val dictionarySearchAccessible: Boolean,
    val entryDetailAccessible: Boolean,
    val savedVocabularyAccessible: Boolean,
    val flashcardReviewAccessible: Boolean,
    val wordGamePracticeAccessible: Boolean,
    val freeTier1HintAccessible: Boolean,
    val mistakeExplanationAccessible: Boolean,
    val paidTier2HintAccessible: Boolean,
    val paidTier3HintAccessible: Boolean,
    val adFreeCoinPassAccessible: Boolean,
)

/**
 * Pure domain builders and invariants for Wallet, Referral Disclosure, Learning Coin Earning,
 * and Zero-Balance Core Learning Access (`CORE-18`, `CORE-20`, `CORE-21`, `CORE-23`).
 */
object WalletReferralPolicy {
    const val DEFAULT_REFERRAL_REWARD_COINS = 30
    const val REFERRAL_REQUIRED_PROMPTS = 5
    const val DEFAULT_ATTRIBUTION_WINDOW_DAYS = 14
    const val DEFAULT_MONTHLY_REFERRAL_CAP = 5
    const val LEARNING_ROUND_REWARD_COINS = 5
    const val DEFAULT_HINT_COST_COINS = 5
    const val AD_FREE_PASS_COST_COINS = 40

    fun buildReferralState(
        ownCode: String,
        referredByCode: String = "",
        inviteePromptsCompleted: Int = 0,
        qualifiedInvitesCount: Int = 0,
        pendingInvitesCount: Int = 0,
        inviterRewardCoins: Int = DEFAULT_REFERRAL_REWARD_COINS,
        inviteeRewardCoins: Int = DEFAULT_REFERRAL_REWARD_COINS,
        attributionWindowDays: Int = DEFAULT_ATTRIBUTION_WINDOW_DAYS,
        monthlyReferralCap: Int = DEFAULT_MONTHLY_REFERRAL_CAP,
    ): ReferralScreenState = ReferralScreenState(
        ownCode = ownCode.trim(),
        referredByCode = referredByCode.trim(),
        inviteePromptsCompleted = max(0, inviteePromptsCompleted),
        qualifiedInvitesCount = max(0, qualifiedInvitesCount),
        pendingInvitesCount = max(0, pendingInvitesCount),
        terms = ReferralDisclosureTerms(
            inviterRewardCoins = inviterRewardCoins.coerceAtLeast(0),
            inviteeRewardCoins = inviteeRewardCoins.coerceAtLeast(0),
            requiredPrompts = REFERRAL_REQUIRED_PROMPTS,
            attributionWindowDays = attributionWindowDays.coerceAtLeast(1),
            monthlyReferralCap = monthlyReferralCap.coerceAtLeast(1),
        ),
    )

    fun buildWalletState(
        balance: Int,
        transactions: List<CoinTransactionSnapshot>,
        dayStartMs: Long = 0L,
        dailyCoinCap: Int = ZeroWillpowerEngine.DEFAULT_DAILY_COIN_CAP,
        hintCostCoins: Int = DEFAULT_HINT_COST_COINS,
        adFreePassCostCoins: Int = AD_FREE_PASS_COST_COINS,
        adsRemoved: Boolean = false,
        incomingReferralCode: String = "",
        incomingReferralPromptsCompleted: Int = 0,
        outgoingPendingReferrals: Int = 0,
        outgoingQualifiedReferrals: Int = 0,
    ): WalletScreenState {
        val safeDailyCap = dailyCoinCap.takeIf { it > 0 } ?: ZeroWillpowerEngine.DEFAULT_DAILY_COIN_CAP
        val pending = transactions.filter { it.isPending }
        val pendingCoins = pending.filter { it.amount > 0 }.sumOf { it.amount }
        val earnedToday = transactions
            .filter { it.isLearningEarning && it.createdAtMs >= dayStartMs && (it.status == "pending" || it.status == "credited") }
            .sumOf { it.amount }
        return WalletScreenState(
            balance = balance,
            earnedToday = earnedToday,
            dailyCoinCap = safeDailyCap,
            hintCostCoins = hintCostCoins.coerceAtLeast(0),
            adFreePassCostCoins = adFreePassCostCoins.coerceAtLeast(1),
            adsRemoved = adsRemoved,
            transactions = transactions,
            pendingTransactions = pending,
            pendingCoinsTotal = pendingCoins,
            incomingReferralCode = incomingReferralCode.trim(),
            incomingReferralPromptsCompleted = max(0, incomingReferralPromptsCompleted),
            incomingReferralRequiredPrompts = REFERRAL_REQUIRED_PROMPTS,
            outgoingPendingReferrals = max(0, outgoingPendingReferrals),
            outgoingQualifiedReferrals = max(0, outgoingQualifiedReferrals),
        )
    }

    /**
     * Checks whether a learner can earn coins from meaningful learning without sharing any referral.
     */
    fun canEarnLearningCoinsWithoutReferral(
        earnedToday: Int,
        dailyCoinCap: Int = ZeroWillpowerEngine.DEFAULT_DAILY_COIN_CAP,
        rewardAmount: Int = LEARNING_ROUND_REWARD_COINS,
    ): Boolean {
        val cap = dailyCoinCap.takeIf { it > 0 } ?: ZeroWillpowerEngine.DEFAULT_DAILY_COIN_CAP
        return rewardAmount > 0 && earnedToday < cap
    }

    /**
     * Core dictionary lookup, saved words, flashcards, word-game practice, Tier 1 hints, and
     * explanations are unconditionally accessible even at 0 coins.
     */
    fun coreLearningAccessAtBalance(
        coinBalance: Int,
        hintCostCoins: Int = DEFAULT_HINT_COST_COINS,
    ): CoreLearningAccessSnapshot {
        val safeBalance = max(0, coinBalance)
        val safeHintCost = max(0, hintCostCoins)
        return CoreLearningAccessSnapshot(
            coinBalance = safeBalance,
            dictionarySearchAccessible = true,
            entryDetailAccessible = true,
            savedVocabularyAccessible = true,
            flashcardReviewAccessible = true,
            wordGamePracticeAccessible = true,
            freeTier1HintAccessible = true,
            mistakeExplanationAccessible = true,
            paidTier2HintAccessible = safeBalance >= safeHintCost,
            paidTier3HintAccessible = safeBalance >= safeHintCost,
            adFreeCoinPassAccessible = safeBalance >= AD_FREE_PASS_COST_COINS,
        )
    }
}
