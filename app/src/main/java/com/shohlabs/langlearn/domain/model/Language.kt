package com.shohlabs.langlearn.domain.model

/** A dictionary language. [code] matches `entries.lang` in the bundled database. */
enum class Language(val code: String, val tag: String) {
    TAJIK("tg", "TJ"),
    RUSSIAN("ru", "RU"),
    ENGLISH("en", "EN"),
    UZBEK("uz", "UZ");

    companion object {
        fun fromCode(code: String): Language =
            entries.firstOrNull { it.code == code } ?: error("Unknown language code: $code")
    }
}

/**
 * Bidirectional dictionary & learning modes.
 * Keeps `TJ_RU` and `TJ_EN` backward-compatible while supporting `RU_EN`, `UZ_EN`, `UZ_RU`, and `TJ_UZ`.
 */
enum class DictionaryMode(val partner: Language, val title: String, val base: Language = Language.TAJIK) {
    TJ_RU(Language.RUSSIAN, "TJK ⇄ RUS", Language.TAJIK),
    TJ_EN(Language.ENGLISH, "TJK ⇄ ENG", Language.TAJIK),
    RU_EN(Language.ENGLISH, "RUS ⇄ ENG", Language.RUSSIAN),
    UZ_EN(Language.ENGLISH, "UZB ⇄ ENG", Language.UZBEK),
    UZ_RU(Language.RUSSIAN, "UZB ⇄ RUS", Language.UZBEK),
    TJ_UZ(Language.UZBEK, "TJK ⇄ UZB", Language.TAJIK);

    val languages: Set<Language> get() = setOf(base, partner)

    /** Languages to show translations in, for an entry of [language], in this mode. */
    fun translationTarget(language: Language): Language =
        if (language == base) partner else base
}

/** Part-of-speech codes used in the database. */
enum class PartOfSpeech(val code: String, val label: String) {
    NOUN("n", "noun"), VERB("v", "verb"), ADJECTIVE("adj", "adj."), ADVERB("adv", "adv."),
    PRONOUN("pron", "pron."), NUMERAL("num", "num."), PREPOSITION("prep", "prep."),
    CONJUNCTION("conj", "conj."), INTERJECTION("intj", "interj."), PARTICLE("part", "part."),
    PHRASE("phr", "phrase");

    companion object {
        fun fromCode(code: String?): PartOfSpeech? = entries.firstOrNull { it.code == code }
    }
}
