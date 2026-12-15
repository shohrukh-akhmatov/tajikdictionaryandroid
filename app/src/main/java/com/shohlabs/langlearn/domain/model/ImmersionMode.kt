package com.shohlabs.langlearn.domain.model

enum class ImmersionMode(
    val code: String,
    val title: String,
    val subtitle: String,
) {
    SUPPORT(
        code = "SUPPORT",
        title = "Support (L1 Primary)",
        subtitle = "Full native-language cues and translations shown immediately.",
    ),
    BRIDGE(
        code = "BRIDGE",
        title = "Bilingual Bridge (B1+)",
        subtitle = "English context first; native translations stay behind a 1-tap reveal.",
    ),
    IMMERSION(
        code = "IMMERSION",
        title = "Immersion (B2–C2)",
        subtitle = "Think in English first; L1 glosses stay tucked away until requested.",
    ),
    ;

    companion object {
        fun fromCode(raw: String?): ImmersionMode =
            entries.firstOrNull { it.code.equals(raw?.trim(), ignoreCase = true) } ?: SUPPORT
    }
}
