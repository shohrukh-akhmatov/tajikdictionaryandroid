package com.shohlabs.langlearn.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderProseTapTest {
    private val source = "One  word.\nДу"
    private val ranges = Regex("\\S+").findAll(source).map { it.range }.toList()

    @Test fun wordAndEndBoundaryResolveAgainstCurrentText() {
        val generation = Any()
        fun hit(offset: Int) = readerProseTapTokenIndex(
            generation, generation, source, source, source, offset, ranges,
        )
        assertEquals(0, hit(0))
        assertEquals(0, hit(3)) // cursor after One
        assertNull(hit(4)) // gap, not nearest unrelated word
        assertEquals(1, hit(5))
        assertEquals(1, hit(9))
        assertEquals(1, hit(10)) // cursor at end of word.
        assertEquals(2, hit(11))
        assertEquals(2, hit(source.length))
        assertNull(hit(-1))
        assertNull(hit(source.length + 1))
    }

    @Test fun unchangedProseCannotUseRetiredRouteOrOwnerGeneration() {
        val old = Any()
        val current = Any()
        assertNull(readerProseTapTokenIndex(old, current, source, source, source, 5, ranges))
        assertEquals(1, readerProseTapTokenIndex(current, current, source, source, source, 5, ranges))
        assertNull(readerProseTapTokenIndex(old, current, source, source, source, 5, ranges))
    }

    @Test fun staleLayoutOrSourceCannotTranslateAnotherRenderedText() {
        val generation = Any()
        assertNull(readerProseTapTokenIndex(generation, generation, source, "A new passage", source, 5, ranges))
        assertNull(readerProseTapTokenIndex(generation, generation, source, source, "Old layout", 5, ranges))
    }
}
