package com.shohlabs.langlearn.ads

import com.shohlabs.langlearn.BuildConfig

object AdConfig {
    /** Debug only: make UMP behave as if the device were in the EEA. */
    const val forceEeaGeography = false
}

/** Twelve owner-approved inline slots. No interstitial units or generic route-wide banner. */
enum class AdPlacement(val key: String, private val yandexId: String, private val googleId: String) {
    DICTIONARY_HOME_WORD("dictionary_home_word", BuildConfig.YANDEX_DICTIONARY_HOME_WORD_ID, BuildConfig.ADMOB_DICTIONARY_HOME_WORD_ID),
    DICTIONARY_HOME_WEEKLY_GOAL("dictionary_home_weekly_goal", BuildConfig.YANDEX_DICTIONARY_HOME_WEEKLY_GOAL_ID, BuildConfig.ADMOB_DICTIONARY_HOME_WEEKLY_GOAL_ID),
    WORD_DETAIL_CARD("word_detail_card", BuildConfig.YANDEX_WORD_DETAIL_CARD_ID, BuildConfig.ADMOB_WORD_DETAIL_CARD_ID),
    WORD_DETAIL_EXAMPLES("word_detail_examples", BuildConfig.YANDEX_WORD_DETAIL_EXAMPLES_ID, BuildConfig.ADMOB_WORD_DETAIL_EXAMPLES_ID),
    GRAMMAR_LIBRARY("grammar_library", BuildConfig.YANDEX_GRAMMAR_LIBRARY_ID, BuildConfig.ADMOB_GRAMMAR_LIBRARY_ID),
    GRAMMAR_LESSON_END("grammar_lesson_end", BuildConfig.YANDEX_GRAMMAR_LESSON_END_ID, BuildConfig.ADMOB_GRAMMAR_LESSON_END_ID),
    READ_LIBRARY("read_library", BuildConfig.YANDEX_READ_LIBRARY_ID, BuildConfig.ADMOB_READ_LIBRARY_ID),
    LEARN_PROGRESS("learn_progress", BuildConfig.YANDEX_LEARN_PROGRESS_ID, BuildConfig.ADMOB_LEARN_PROGRESS_ID),
    SEARCH_RESULTS("search_results", BuildConfig.YANDEX_SEARCH_RESULTS_ID, BuildConfig.ADMOB_SEARCH_RESULTS_ID),
    DUELS_LOBBY("duels_lobby", BuildConfig.YANDEX_DUELS_LOBBY_ID, BuildConfig.ADMOB_DUELS_LOBBY_ID),
    HISTORY_LIST("history_list", BuildConfig.YANDEX_HISTORY_LIST_ID, BuildConfig.ADMOB_HISTORY_LIST_ID),
    SAVED_LIST("saved_list", BuildConfig.YANDEX_SAVED_LIST_ID, BuildConfig.ADMOB_SAVED_LIST_ID),
    ;

    data class Ids(val yandex: String, val google: String)

    /** A build without approved ads or the slot's own IDs cannot request ads. */
    fun ids(): Ids? = if (BuildConfig.ADS_ENABLED && (yandexId.isNotBlank() || googleId.isNotBlank())) {
        Ids(yandexId, googleId)
    } else null

    /** Exact registered navigation destinations only; nested surfaces must also admit the mount. */
    fun matchesRoute(route: String?): Boolean = when (this) {
        DICTIONARY_HOME_WORD, DICTIONARY_HOME_WEEKLY_GOAL, SEARCH_RESULTS, HISTORY_LIST, SAVED_LIST -> route == "search"
        WORD_DETAIL_CARD, WORD_DETAIL_EXAMPLES -> route == "entry/{entryId}"
        GRAMMAR_LIBRARY -> route == "grammar_tab" || route == "grammar?unitId={unitId}"
        GRAMMAR_LESSON_END -> route == "grammar_topic/{topicId}?step={step}"
        READ_LIBRARY -> route == "watch" || route == "reader" || route == "reader_dictionary" // legacy Watch route now mounts Read only
        LEARN_PROGRESS -> route == "learn"
        DUELS_LOBBY -> route == "duels"
    }
}
