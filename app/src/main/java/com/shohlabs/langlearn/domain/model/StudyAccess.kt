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
    fun requiresGate(scope: String, hasWriting: Boolean): Boolean =
        hasWriting || scope == "unit_test" || scope == "level_test"
}
