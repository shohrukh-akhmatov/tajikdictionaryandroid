package com.shohlabs.langlearn.domain.model

enum class StudyAllowance(
    val key: String,
    val dailyBaseLimit: Int,
    val unlockBatchSize: Int,
) {
    SENTENCES("sentences", 3, 3),
    TRANSLATIONS("translations", 20, 20),
}

object StudyAccessRules {
    fun requiresGate(scope: String, hasWriting: Boolean): Boolean =
        hasWriting || scope == "unit_test" || scope == "level_test"
}
