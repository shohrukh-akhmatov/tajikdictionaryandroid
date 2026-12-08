package com.shohlabs.langlearn.core.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TextNormalizerTest {
    @Test
    fun matchesSharedNormalizationVectors() {
        val file = listOf("../shared/spec/normalization_vectors.json", "shared/spec/normalization_vectors.json")
            .map(::File)
            .first { it.exists() }
        val text = file.readText()
        val pairRegex = Regex("""\{\s*"input"\s*:\s*"((?:[^"\\]|\\.)*)"\s*,\s*"expected"\s*:\s*"((?:[^"\\]|\\.)*)"\s*\}""")
        val vectors = pairRegex.findAll(text).map { m ->
            m.groupValues[1].replace("\\\"", "\"") to m.groupValues[2].replace("\\\"", "\"")
        }.toList()
        assertTrue("Expected shared normalization vectors in ${file.path}", vectors.size >= 14)
        vectors.forEach { (input, expected) ->
            assertEquals("Failed for input: $input", expected, TextNormalizer.searchKey(input))
        }
    }
}
