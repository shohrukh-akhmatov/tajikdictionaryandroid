package com.shohlabs.langlearn.domain.model

/** A dictionary language. [code] matches `entries.lang` in the bundled database. */
enum class Language(val code: String, val tag: String, val flag: String) {
    TAJIK("tg", "TJ", "🇹🇯"),
    RUSSIAN("ru", "RU", "🇷🇺"),
    ENGLISH("en", "EN", "🇬🇧"),
    UZBEK("uz", "UZ", "🇺🇿");

    companion object {
        fun fromCode(code: String): Language =
            entries.firstOrNull { it.code == code } ?: error("Unknown language code: $code")
    }
}

/**
 * Bidirectional dictionary & learning modes.
 * Supports `TJ ⇄ RU/EN`, `UZ ⇄ RU/EN`, and `RU ⇄ EN` (TJ ⇄ UZ is intentionally omitted).
 */
enum class DictionaryMode(val partner: Language, val title: String, val base: Language = Language.TAJIK) {
    TJ_RU(Language.RUSSIAN, "TJ ⇄ RU", Language.TAJIK),
    TJ_EN(Language.ENGLISH, "TJ ⇄ EN", Language.TAJIK),
    UZ_RU(Language.RUSSIAN, "UZ ⇄ RU", Language.UZBEK),
    UZ_EN(Language.ENGLISH, "UZ ⇄ EN", Language.UZBEK),
    RU_EN(Language.ENGLISH, "RU ⇄ EN", Language.RUSSIAN);

    val languages: Set<Language> get() = setOf(base, partner)

    val compactTitle: String get() = "${base.tag}·${partner.tag}"

    val flagPair: String get() = "${base.flag} ${partner.flag}"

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
