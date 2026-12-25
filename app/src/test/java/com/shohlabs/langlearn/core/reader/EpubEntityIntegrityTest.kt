package com.shohlabs.langlearn.core.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubEntityIntegrityTest {
    private fun book(chapter: String): ByteArray = ByteArrayOutputStream().let { output ->
        val entries = linkedMapOf(
            "META-INF/container.xml" to "<container><rootfiles><rootfile full-path=\"OEBPS/book.opf\"/></rootfiles></container>",
            "OEBPS/book.opf" to "<package><manifest><item id=\"c\" href=\"chapter.xhtml\"/></manifest><spine><itemref idref=\"c\"/></spine></package>",
            "OEBPS/chapter.xhtml" to chapter,
        )
        ZipOutputStream(output).use { zip ->
            for ((name, value) in entries) {
                val bytes = value.toByteArray(Charsets.UTF_8)
                val entry = ZipEntry(name).apply {
                    method = ZipEntry.STORED
                    size = bytes.size.toLong()
                    compressedSize = size
                    crc = CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        output.toByteArray()
    }

    @Test fun completeImportedEpubDecodesSupportedReferencesExactlyOnce() {
        val chapter = "<html><body><p>&amp;lt; &amp;#65; &amp;amp; &lt;tag&gt; &#65; &#x1F642; &unknown; &#xGG; &amp;#0;</p></body></html>"
        assertEquals("&lt; &#65; &amp; <tag> A 🙂 &unknown; &#xGG; &#0;",
            EpubTextExtractor.extract(ByteArrayInputStream(book(chapter))))
    }

    @Test fun supportedNamedEntitiesAndCdataLiteralArePreserved() {
        assertEquals("Tom & Jerry's tea — \" &copy; ...",
            EpubTextExtractor.stripHtmlAndDecodeEntities("Tom &amp; Jerry&#39;s tea &mdash; &quot; &copy; &hellip;"))
        assertEquals("&amp; &#65; &lt;",
            EpubTextExtractor.stripHtmlAndDecodeEntities("<p><![CDATA[&amp; &#65; &lt;]]></p>"))
    }

    @Test fun malformedUnicodeRejectsCompleteEpubRatherThanTruncatingOrPersisting() {
        for (invalid in listOf("&#0;", "&#x0;", "&#55296;", "&#xDFFF;", "&#1114112;", "&#x110000;",
            "&#999999999999999999999999999;", "a\u0000b")) {
            try {
                EpubTextExtractor.extract(ByteArrayInputStream(book("<p>before $invalid after</p>")))
                fail("Malformed scalar must not yield a partial book")
            } catch (_: IllegalArgumentException) { }
        }
        // An invalid in-memory UTF-16 string is also refused before it can
        // become a replacement character during later storage encoding.
        for (invalid in listOf("a\uD800b", "a\uDC00b")) {
            try {
                EpubTextExtractor.stripHtmlAndDecodeEntities(invalid)
                fail("Unpaired surrogate must be rejected")
            } catch (_: IllegalArgumentException) { }
        }
    }
}
