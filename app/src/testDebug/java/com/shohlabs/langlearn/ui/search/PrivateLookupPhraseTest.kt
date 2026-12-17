package com.shohlabs.langlearn.ui.search

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateLookupPhraseTest {
    private val revision = "a".repeat(64)
    private val lesson = "synthetic.lesson"
    private val valid = """
        {"schema_version":1,"scope":"owner_local_debug_only","phrase_id":"synthetic.phrase","phrase_revision":1,
         "direction":"en-tg","aliases":["I'd test","I would test","I’d test"],"lesson_id":"$lesson","lesson_sha256":"$revision"}
    """.trimIndent()

    @Test fun normalizedWholeAuthoredEnglishAliasesOnly() {
        val phrase = checkNotNull(PrivateLookupPhrase.decodeVerified(valid))
        assertTrue(phrase.matches("  I’D\u00a0\u0085 TEST  ", true, lesson, revision))
        assertTrue(phrase.matches("i would test", true, lesson, revision))
        assertFalse(phrase.matches("i would", true, lesson, revision))
        assertFalse(phrase.matches("i would test more", true, lesson, revision))
        assertFalse(phrase.matches("санҷиш", true, lesson, revision))
        assertFalse(phrase.matches("lets test", true, lesson, revision))
        assertTrue(phrase.matches(" ".repeat(244) + "i would test", true, lesson, revision))
        assertFalse(phrase.matches(" ".repeat(245) + "i would test", true, lesson, revision))
        assertFalse(phrase.matches("İ would test", true, lesson, revision))
        assertFalse(phrase.matches("I\u001Cwould test", true, lesson, revision))
        assertFalse(phrase.matches("Iʼd test", true, lesson, revision))
        assertFalse(phrase.matches("I would teſt", true, lesson, revision))
        assertFalse(phrase.matches("I'd te\u0301st", true, lesson, revision))
    }

    @Test fun directionAndExactLessonRevisionBothRequired() {
        val phrase = checkNotNull(PrivateLookupPhrase.decodeVerified(valid))
        assertFalse(phrase.matches("I would test", false, lesson, revision))
        assertFalse(phrase.matches("I would test", true, "other.lesson", revision))
        assertFalse(phrase.matches("I would test", true, lesson, "b".repeat(64)))
    }

    @Test fun malformedReverseOrWidenedScopeNeverDecodes() {
        assertNull(PrivateLookupPhrase.decodeVerified(valid.replace("en-tg", "tg-en")))
        assertNull(PrivateLookupPhrase.decodeVerified(valid.replace("owner_local_debug_only", "release")))
        assertNull(PrivateLookupPhrase.decodeVerified(valid.replace("I’d test", "I'd test")))
        assertNull(PrivateLookupPhrase.decodeVerified(valid.replace("\"phrase_revision\":1", "\"phrase_revision\":2")))
        assertNull(PrivateLookupPhrase.decodeVerified(valid + "{}"))
    }
}
