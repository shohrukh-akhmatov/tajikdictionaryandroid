package com.shohlabs.langlearn.core.text

/**
 * Bidirectional Uzbek Latin <-> Cyrillic transliterator and apostrophe canonicalizer.
 * Handles official Latin (`oʻ`, `gʻ`, `sh`, `ch`, `ng`, `ʼ`) and Cyrillic (`ў`, `ғ`, `ш`, `ч`, `қ`, `ҳ`).
 */
object UzbekTransliterator {
    private val cyrillicChars = Regex("[\\u0400-\\u04FF]")
    private val latinChars = Regex("[A-Za-z]")
    private val apostrophes = Regex("[\u0027\u2018\u2019\u02BB\u02BC`]")

    fun looksLatin(text: String): Boolean =
        latinChars.containsMatchIn(text) && !cyrillicChars.containsMatchIn(text)

    fun looksCyrillic(text: String): Boolean =
        cyrillicChars.containsMatchIn(text)

    fun canonicalizeApostrophes(text: String): String =
        text
            .replace(Regex("([OoGg])[\u0027\u2018\u2019\u02BB\u02BC`]")) { "${it.groupValues[1]}\u02BB" }
            .replace(Regex("(?<![OoGg])[\u0027\u2018\u2019\u02BB\u02BC`]"), "\u02BC")

    fun toCyrillic(raw: String): String {
        val s = canonicalizeApostrophes(raw)
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val lower = c.lowercaseChar()
            val isUpper = c.isUpperCase()
            val next = s.getOrNull(i + 1)
            val two = if (next != null) "$lower${next.lowercaseChar()}" else ""

            val mapped = when (two) {
                "o\u02BB" -> { i += 2; if (isUpper) "Ў" else "ў" }
                "g\u02BB" -> { i += 2; if (isUpper) "Ғ" else "ғ" }
                "sh" -> { i += 2; if (isUpper) "Ш" else "ш" }
                "ch" -> { i += 2; if (isUpper) "Ч" else "ч" }
                "yo" -> { i += 2; if (isUpper) "Ё" else "ё" }
                "yu" -> { i += 2; if (isUpper) "Ю" else "ю" }
                "ya" -> { i += 2; if (isUpper) "Я" else "я" }
                "ye" -> { i += 2; if (isUpper) "Е" else "е" }
                else -> {
                    val prev = s.getOrNull(i - 1)
                    i += 1
                    val isWordStart = prev == null || !prev.isLetter()
                    val single = when (lower) {
                        'a' -> "а"; 'b' -> "б"; 'd' -> "д"
                        'e' -> if (isWordStart) "э" else "е"
                        'f' -> "ф"; 'g' -> "г"; 'h' -> "ҳ"; 'i' -> "и"
                        'j' -> "ж"; 'k' -> "к"; 'l' -> "л"; 'm' -> "м"
                        'n' -> "н"; 'o' -> "о"; 'p' -> "п"; 'q' -> "қ"
                        'r' -> "р"; 's' -> "с"; 't' -> "т"; 'u' -> "у"
                        'v' -> "в"; 'x' -> "х"; 'y' -> "й"; 'z' -> "з"
                        '\u02BC' -> "ъ"
                        else -> c.toString()
                    }
                    if (isUpper && single.length == 1) single.uppercase() else single
                }
            }
            sb.append(mapped)
        }
        return sb.toString()
    }

    fun toLatin(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (i in raw.indices) {
            val c = raw[i]
            val lower = c.lowercaseChar()
            val isUpper = c.isUpperCase()
            val mapped = when (lower) {
                'а' -> "a"; 'б' -> "b"; 'в' -> "v"; 'г' -> "g"
                'д' -> "d"; 'е' -> if (i == 0 || !raw[i - 1].isLetter()) "ye" else "e"
                'ё' -> "yo"; 'ж' -> "j"; 'з' -> "z"; 'и' -> "i"
                'й' -> "y"; 'к' -> "k"; 'л' -> "l"; 'м' -> "m"
                'н' -> "n"; 'о' -> "o"; 'п' -> "p"; 'р' -> "r"
                'с' -> "s"; 'т' -> "t"; 'у' -> "u"; 'ф' -> "f"
                'х' -> "x"; 'ц' -> "ts"; 'ч' -> "ch"; 'ш' -> "sh"
                'ъ' -> "\u02BC"; 'ь' -> ""; 'э' -> "e"; 'ю' -> "yu"
                'я' -> "ya"; 'ў' -> "o\u02BB"; 'қ' -> "q"; 'ғ' -> "g\u02BB"
                'ҳ' -> "h"
                else -> c.toString()
            }
            sb.append(if (isUpper && mapped.isNotEmpty()) mapped.replaceFirstChar { it.uppercase() } else mapped)
        }
        return sb.toString()
    }

    fun stripApostrophes(text: String): String = apostrophes.replace(text, "")
}
