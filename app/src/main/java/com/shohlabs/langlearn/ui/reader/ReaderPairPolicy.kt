package com.shohlabs.langlearn.ui.reader

import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language

/** Entry point owns its language selection. The Reader selector is local and
 * never changes the learner's dictionary or study preference on navigation. */
enum class ReaderLaunchSource { STUDY, DICTIONARY }

internal fun readerLaunchPair(
    source: ReaderLaunchSource, dictionary: DictionaryMode?, study: DictionaryMode?,
): DictionaryMode? = when (source) {
    ReaderLaunchSource.STUDY -> study
    ReaderLaunchSource.DICTIONARY -> dictionary
}

// Saving only a mode loses the source/launch-pair provenance on Android
// process restoration. Keep the encoded override only for this exact entry.
internal fun readerSelectionKey(source: ReaderLaunchSource, launch: DictionaryMode, selected: DictionaryMode): String =
    "${source.name}:${launch.name}:${selected.name}"

internal fun readerSelectedPair(source: ReaderLaunchSource, launch: DictionaryMode, saved: String?): DictionaryMode =
    DictionaryMode.entries.firstOrNull { readerSelectionKey(source, launch, it) == saved } ?: launch

internal enum class ReaderPresetTopic { CAFE, TRAVEL, NEWS }
internal data class ReaderPreset(val topic: ReaderPresetTopic, val language: Language, val text: String)

/** Existing target-language prose only. The old mixed Uzbek/Tajik/English
 * examples had no reliable same-text translation provenance. Pair-specific
 * glosses come from the selected offline dictionary, never fabricated samples. */
internal fun readerSamplePassages(mode: DictionaryMode): List<ReaderPreset> =
    when (mode.partner) {
        Language.ENGLISH -> listOf(
            ReaderPreset(ReaderPresetTopic.CAFE, Language.ENGLISH, "Good morning, can I have tea and fresh bread please?"),
            ReaderPreset(ReaderPresetTopic.TRAVEL, Language.ENGLISH, "Today I take the bus to the station and meet my friend."),
        )
        Language.RUSSIAN -> listOf(
            ReaderPreset(ReaderPresetTopic.NEWS, Language.RUSSIAN, "Сегодня утром в городе открылась новая библиотека и современный центр обучения языкам для всех возрастов."),
        )
        else -> emptyList()
    }

// Bundled graded_readers.json declares lang=en. Do not present it as a
// Russian-only catalogue or switch the learner's direction implicitly.
internal fun readerAllowsGradedStories(mode: DictionaryMode): Boolean = Language.ENGLISH in mode.languages

internal fun readerCanOpenFullEntry(reader: DictionaryMode, dictionary: DictionaryMode?): Boolean = reader == dictionary

/** The user must choose a voice for unclassified pasted/imported text. */
internal fun readerVoiceChoices(mode: DictionaryMode, knownSource: Language?): List<Language> =
    if (knownSource == null) listOf(mode.base, mode.partner)
    else listOf(knownSource).filter { it in mode.languages }
