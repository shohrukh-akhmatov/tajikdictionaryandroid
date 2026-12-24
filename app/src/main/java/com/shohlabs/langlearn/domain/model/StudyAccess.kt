package com.shohlabs.langlearn.domain.model

enum class StudyPlan {
    FREE, AD_FREE, PLUS, PRO;

    val includesPlus get() = this >= PLUS
    val profileLimit get() = if (this == PRO) LearnerProfile.MAX_PROFILES else 1
}

enum class StudyAllowance(
    val key: String,
    val dailyBaseLimit: Int,
) {
    SENTENCES("sentences", 3),
    TRANSLATIONS("translations", 20),
}

object StudyAccessRules {
    /** Unit, level and placement tests remain free, including required writing. */
    fun requiresGate(scope: String, hasWriting: Boolean): Boolean = when (scope) {
        "unit_test", "level_test", "placement" -> false
        else -> hasWriting
    }
}

/**
 * Runtime access policy reflecting active Play Billing availability.
 * Without a merchant account (`PLAY_BILLING_ENABLED == false`), all study
 * features and daily quotas are unlocked while strictly keeping a single
 * account/profile per device (`profileLimit == 1`).
 */
object StudyAccessPolicy {
    val isBillingActive: Boolean get() = com.shohlabs.langlearn.BuildConfig.PLAY_BILLING_ENABLED
    val isStudyUnlimited: Boolean get() = !isBillingActive

    fun effectiveProfileLimit(plan: StudyPlan): Int =
        if (isBillingActive) plan.profileLimit else 1
}
