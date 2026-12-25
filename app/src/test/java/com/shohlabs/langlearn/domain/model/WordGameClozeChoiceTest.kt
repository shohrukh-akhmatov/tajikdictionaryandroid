package com.shohlabs.langlearn.domain.model

import org.junit.Assert.*
import org.junit.Test

class WordGameClozeChoiceTest {
    private fun card(id: Long, preview: String, en: String? = null, ru: String? = null,
                     acceptedEn: List<String> = emptyList(), acceptedRu: List<String> = emptyList(),
                     language: Language = Language.TAJIK) =
        WordCardCandidate(entryId = id, language = language, headword = "калима $id",
            preview = preview, pos = PartOfSpeech.VERB, frequency = 90, topic = null, exampleTg = null,
            examplePartner = null, clozeEn = en, clozeRu = ru,
            clozeAcceptedEn = acceptedEn, clozeAcceptedRu = acceptedRu)

    private fun item(selected: WordCardCandidate, alternatives: List<WordCardCandidate>,
                     mode: DictionaryMode = DictionaryMode.TJ_EN, fallback: List<String> = emptyList()) =
        WordGameEngine.makeRoundItems(listOf(selected), listOf(selected) + alternatives, fallback, emptyMap(), mode).single()

    @Test fun inflectedClozeHasExactAnswerNotDictionaryHeadwordOrAcceptedSynonyms() {
        val selected = card(1, "go, travel", en = "Yesterday I {{went}} home.", acceptedEn = listOf("walked"))
        val alternatives = listOf(card(2, "go"), card(3, "WENT"), card(4, "walked"), card(5, "travel"),
            card(6, "slept"), card(7, "ate"), card(8, "worked"))
        val actual = item(selected, alternatives)
        assertEquals(ChallengeKind.TYPING, actual.challengeKind)
        assertEquals("went", actual.targetAnswer)
        assertEquals("went".toList().sorted(), actual.tiles.joinToString("").toList().sorted())
        assertEquals(1, actual.choices.count { it.equals("went", ignoreCase = true) })
        assertEquals(4, actual.choices.size)
        assertFalse(actual.choices.any { it.lowercase() in setOf("go", "travel", "walked") })
        assertTrue(WordGameEngine.canPresentMultipleChoice(actual))
        val converted = WordGameEngine.asMultipleChoiceIfReady(actual)
        assertEquals(ChallengeKind.MULTIPLE_CHOICE, converted.challengeKind)
        assertEquals(actual.copy(challengeKind = ChallengeKind.MULTIPLE_CHOICE), converted)
    }

    @Test fun phraseAndRussianInflectedClozeUseExactCompleteTarget() {
        val flight = card(1, "take off, depart", en = "The plane {{took off}}.", acceptedEn = listOf("left the ground"))
        val phrases = listOf(card(2, "left the ground"), card(3, "take off"),
            card(4, "red balloon"), card(5, "closed doors"), card(6, "bright star"))
        val english = item(flight, phrases)
        assertTrue(WordGameEngine.canPresentMultipleChoice(english))
        assertTrue("took off" in english.choices)
        assertEquals("took off".toList().sorted(), english.tiles.joinToString("").toList().sorted())
        assertFalse("take off" in english.choices)
        assertFalse("left the ground" in english.choices)
        assertTrue(english.choices.all { ' ' in it })

        val school = card(7, "средняя школа", ru = "Мой сын учится в {{средней школе}}.",
            acceptedRu = listOf("средняя школа"))
        val russian = item(school, listOf(card(8, "средняя школа"), card(9, "высокий дом"),
            card(10, "новая книга"), card(11, "красивый город")), DictionaryMode.TJ_RU)
        assertEquals("средней школе", russian.targetAnswer)
        assertTrue("средней школе" in russian.choices)
        assertFalse("средняя школа" in russian.choices)
        assertTrue(WordGameEngine.canPresentMultipleChoice(russian))
    }

    @Test fun insufficientSameShapeAlternativesKeepTypingInsteadOfFakeChoice() {
        val selected = card(1, "take off", en = "The plane {{took off}}.", acceptedEn = listOf("left the ground"))
        val actual = item(selected, listOf(card(2, "take off"), card(3, "left the ground"),
            card(4, "house"), card(5, "book")), fallback = listOf("water", "school", "friend"))
        assertEquals(listOf("took off"), actual.choices)
        assertFalse(WordGameEngine.canPresentMultipleChoice(actual))
        assertSame(actual, WordGameEngine.asMultipleChoiceIfReady(actual))
        val malformed = actual.copy(challengeKind = ChallengeKind.MULTIPLE_CHOICE)
        assertEquals(ChallengeKind.TYPING, WordGameEngine.asMultipleChoiceIfReady(malformed).challengeKind)
    }

    @Test fun builtInFallbackNeedsExactLanguageAndNeverTreatsScriptAsLanguage() {
        val tajik = card(1, "хона")
        val uzbek = card(2, "uy")
        assertEquals(listOf("хона"), WordGameEngine.makeChoices(tajik, emptyList(), emptyList(), Language.TAJIK))
        assertEquals(listOf("uy"), WordGameEngine.makeChoices(uzbek, emptyList(), emptyList(), Language.UZBEK))
        assertEquals(listOf("uy"), WordGameEngine.makeChoices(uzbek, emptyList(), emptyList()))
        val explicitTajik = WordGameEngine.makeChoices(tajik, emptyList(), listOf("китоб", "мактаб"), Language.TAJIK)
        assertEquals(setOf("хона", "китоб", "мактаб"), explicitTajik.toSet())
        val explicitUzbek = WordGameEngine.makeChoices(uzbek, emptyList(), listOf("kitob", "maktab"), Language.UZBEK)
        assertEquals(setOf("uy", "kitob", "maktab"), explicitUzbek.toSet())
        // Current supported training directions have EN/RU partners and retain
        // their own built-in fallback when a single-word prompt has no pool.
        val english = item(card(3, "go", en = "Yesterday I {{went}}."), emptyList())
        val russian = item(card(4, "дом", ru = "Он увидел {{дом}}."), emptyList(), DictionaryMode.TJ_RU)
        assertTrue(WordGameEngine.canPresentMultipleChoice(english))
        assertTrue(WordGameEngine.canPresentMultipleChoice(russian))
    }

    @Test fun reverseAndMixedDirectionPoolCannotLeakForeignDistractors() {
        val selected = card(1, "калима", language = Language.RUSSIAN)
        val reverse = item(selected, listOf(card(2, "дом", language = Language.TAJIK),
            card(3, "китоб", language = Language.RUSSIAN),
            card(4, "мактаб", language = Language.RUSSIAN), card(5, "", language = Language.RUSSIAN).copy(headword = "хато")),
            DictionaryMode.TJ_RU,
            fallback = listOf("вода", "foreign phrase", "дигар"))
        assertEquals(setOf("калима", "китоб", "мактаб"), reverse.choices.toSet())
        assertTrue(WordGameEngine.canPresentMultipleChoice(reverse))
        val reverseUzbek = item(card(5, "kitob", language = Language.ENGLISH),
            listOf(card(6, "water", language = Language.UZBEK)), DictionaryMode.UZ_EN,
            fallback = listOf("house", "other"))
        assertEquals(listOf("kitob"), reverseUzbek.choices)
        assertFalse(WordGameEngine.canPresentMultipleChoice(reverseUzbek))
    }

    @Test fun reverseDictionaryClozeStillUsesExactPartnerTemplateLanguage() {
        val selected = card(1, "рафтан", en = "He {{walked}} home.", language = Language.ENGLISH)
        val actual = item(selected, listOf(card(2, "китоб", language = Language.ENGLISH)),
            DictionaryMode.TJ_EN, fallback = listOf("китоб", "foreign option"))
        assertEquals("walked", actual.targetAnswer)
        assertTrue("walked" in actual.choices)
        assertTrue("house" in actual.choices)
        assertFalse("китоб" in actual.choices)
        assertFalse("foreign option" in actual.choices)
        assertTrue(WordGameEngine.canPresentMultipleChoice(actual))
    }

    @Test fun unknownDirectionMissingPreviewAndUnsupportedMixedScriptsStayTyping() {
        val unknown = item(card(1, "house", language = Language.UZBEK),
            listOf(card(2, "book"), card(3, "water")), DictionaryMode.TJ_EN,
            fallback = listOf("school"))
        assertEquals(listOf("house"), unknown.choices)
        assertFalse(WordGameEngine.canPresentMultipleChoice(unknown))
        val missing = item(card(2, ""), listOf(card(3, "book"), card(4, "water")))
        assertFalse(WordGameEngine.canPresentMultipleChoice(missing))
        val uzbek = item(card(3, "oʻqish", language = Language.ENGLISH),
            listOf(card(5, "kitob", language = Language.ENGLISH), card(6, "maktab", language = Language.ENGLISH)),
            DictionaryMode.UZ_EN)
        assertTrue(WordGameEngine.canPresentMultipleChoice(uzbek))
        assertEquals(setOf("oʻqish", "kitob", "maktab"), uzbek.choices.toSet())
        assertFalse(WordGameEngine.canPresentMultipleChoice(uzbek.copy(choices = listOf("oʻqish", "kitob漢", "maktab"))))
    }

    @Test fun missingDuplicateAndAmbiguousChoicesAreNeverConvertible() {
        val selected = card(1, "go, travel", en = "Yesterday I {{went}} home.", acceptedEn = listOf("walked"))
        val actual = item(selected, listOf(card(2, "slept"), card(3, "ate"), card(4, "worked")))
        assertTrue(WordGameEngine.canPresentMultipleChoice(actual))
        for (choices in listOf(listOf("go", "slept", "ate"), listOf("went", "WENT", "ate"),
            listOf("went", "walked", "ate"), listOf("went", "travel", "ate"),
            listOf("went", "ate", "to ate"), listOf("went", "ate"),
            listOf("went", "ате", "slept"), listOf("went", "book漢", "slept"),
            listOf("went", "bоok", "slept"), listOf("went", "123", "slept"))) {
            val invalid = actual.copy(choices = choices)
            assertFalse("Invalid choices: $choices", WordGameEngine.canPresentMultipleChoice(invalid))
            assertSame(invalid, WordGameEngine.asMultipleChoiceIfReady(invalid))
        }
    }
}
