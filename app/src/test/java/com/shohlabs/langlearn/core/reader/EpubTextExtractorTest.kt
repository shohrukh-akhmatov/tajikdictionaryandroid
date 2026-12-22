package com.shohlabs.langlearn.core.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubTextExtractorTest {
    @Test
    fun plainTextIsCompleteStrictAndBounded() {
        val boundary = "🙂".repeat(250_000)
        assertEquals(boundary, EpubTextExtractor.extractPlainText(boundary.byteInputStream()))
        for (bytes in listOf((boundary + "x").toByteArray(), "a\u0000b".toByteArray(),
            " \n".toByteArray(), byteArrayOf(65, -61), ByteArray(4 * 1024 * 1024 + 1) { 65 })) {
            try {
                EpubTextExtractor.extractPlainText(bytes.inputStream())
                fail("Unexpected text prefix")
            } catch (_: IllegalArgumentException) { /* rejected */ }
        }
    }


    private fun buildEpubBytes(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    @Test
    fun extractsSpineInOrderDecodesEntitiesAndSkipsBinaryImages() {
        val containerXml = """
            <?xml version="1.0"?>
            <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
              <rootfiles>
                <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
              </rootfiles>
            </container>
        """.trimIndent()

        val opfXml = """
            <?xml version="1.0"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
              <manifest>
                <item id="ch1" href="text/ch1%20intro.xhtml#top" media-type="application/xhtml+xml"/>
                <item id="ch2" href="text/ch2.xhtml" media-type="application/xhtml+xml"/>
                <item id="cover" href="images/cover.png" media-type="image/png"/>
              </manifest>
              <spine>
                <itemref idref="ch1"/>
                <itemref idref="ch2"/>
              </spine>
            </package>
        """.trimIndent()

        val ch1Html = """
            <html><head><style>body{color:red}</style><script>alert(1)</script></head>
            <body><h1>Chapter&nbsp;1</h1><p>Tom &amp; Jerry&#39;s tea.</p></body></html>
        """.trimIndent()

        val ch2Html = "<html><body><p>Second chapter text.</p></body></html>"

        val epubBytes = buildEpubBytes(
            mapOf(
                "META-INF/container.xml" to containerXml.toByteArray(Charsets.UTF_8),
                "OEBPS/content.opf" to opfXml.toByteArray(Charsets.UTF_8),
                "OEBPS/text/ch1 intro.xhtml" to ch1Html.toByteArray(Charsets.UTF_8),
                "OEBPS/text/ch2.xhtml" to ch2Html.toByteArray(Charsets.UTF_8),
                "OEBPS/images/cover.png" to byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47),
            ),
        )

        val extracted = EpubTextExtractor.extract(ByteArrayInputStream(epubBytes))
        assertTrue(extracted.contains("Chapter 1"))
        assertTrue(extracted.contains("Tom & Jerry's tea."))
        assertTrue(extracted.indexOf("Chapter 1") < extracted.indexOf("Second chapter text."))
        assertFalse(extracted.contains("alert(1)"))
        assertFalse(extracted.contains("PNG"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDrmEncryptedEpub() {
        val epubBytes = buildEpubBytes(
            mapOf(
                "META-INF/encryption.xml" to "<encryption/>".toByteArray(Charsets.UTF_8),
            ),
        )
        EpubTextExtractor.extract(ByteArrayInputStream(epubBytes))
    }

    private fun bytes(value: String) = value.toByteArray(Charsets.UTF_8)

    private fun book(
        chapter: ByteArray = bytes("<p>Chapter text.</p>"),
        href: String = "chapter.xhtml",
        chapterPath: String = "OEBPS/chapter.xhtml",
        container: String = """<container><rootfiles><rootfile full-path="OEBPS/book.opf"/></rootfiles></container>""",
        opf: String = """<package><manifest><item id="c" href="$href"/></manifest><spine><itemref idref="c"/></spine></package>""",
    ): LinkedHashMap<String, ByteArray> = linkedMapOf(
        "META-INF/container.xml" to bytes(container),
        "OEBPS/book.opf" to bytes(opf),
        chapterPath to chapter,
    )

    private fun storedBook(entries: Map<String, ByteArray>): ByteArray =
        ByteArrayOutputStream().let { output ->
            ZipOutputStream(output).use { zip ->
                for ((name, data) in entries) {
                    val entry = ZipEntry(name).apply {
                        method = ZipEntry.STORED
                        size = data.size.toLong()
                        compressedSize = size
                        crc = CRC32().apply { update(data) }.value
                    }
                    zip.putNextEntry(entry)
                    zip.write(data)
                    zip.closeEntry()
                }
            }
            output.toByteArray()
        }

    private fun rejected(archive: ByteArray) {
        try {
            EpubTextExtractor.extract(ByteArrayInputStream(archive))
            fail("Malformed or oversized EPUB must not yield a partial result")
        } catch (_: IllegalArgumentException) {
            // Expected: no returned text.
        }
    }

    private fun signature(data: ByteArray, signature: Int, from: Int = 0): Int {
        for (i in from..data.size - 4) {
            if ((0..3).all { j -> (data[i + j].toInt() and 255) == ((signature ushr (j * 8)) and 255) }) return i
        }
        error("missing fixture ZIP record")
    }

    private fun put32(data: ByteArray, at: Int, value: Int) {
        repeat(4) { data[at + it] = (value ushr (it * 8)).toByte() }
    }

    @Test
    fun validStoredAndDeflatedBookRetainsPlusAndPercentEncodedRelativePaths() {
        val entries = book(href = "chapters/a+b%20c.xhtml#top", chapterPath = "OEBPS/chapters/a+b c.xhtml")
        assertEquals("Chapter text.", EpubTextExtractor.extract(ByteArrayInputStream(storedBook(entries))))
        assertEquals("Chapter text.", EpubTextExtractor.extract(ByteArrayInputStream(buildEpubBytes(entries))))
    }

    @Test
    fun rejectsDtdBeforeParsingAndMalformedOpfWithoutFallback() {
        val dtd = """<!DOCTYPE container SYSTEM "file:///not-an-epub-fixture"><container><rootfiles><rootfile full-path="OEBPS/book.opf"/></rootfiles></container>"""
        rejected(buildEpubBytes(book(container = dtd)))
        val opfDtd = """<!DOCTYPE package [<!ENTITY path "chapter.xhtml">]><package><manifest><item id="c" href="&path;"/></manifest><spine><itemref idref="c"/></spine></package>"""
        rejected(buildEpubBytes(book(opf = opfDtd)))
        rejected(buildEpubBytes(book(opf = "<package><manifest>")))
    }

    @Test
    fun rejectsDuplicatePathAliasesAndDuplicateManifestOrMissingSpineChapter() {
        for (alias in listOf("OEBPS/./chapter.xhtml", "oebps/chapter.xhtml", "OEBPS/other/../chapter.xhtml")) {
            rejected(buildEpubBytes(book().apply { put(alias, bytes("<p>Wrong text.</p>")) }))
        }
        val repeated = """<package><manifest><item id="c" href="chapter.xhtml"/><item id="c" href="else.xhtml"/></manifest><spine><itemref idref="c"/></spine></package>"""
        rejected(buildEpubBytes(book(opf = repeated)))
        val missing = """<package><manifest><item id="c" href="chapter.xhtml"/><item id="missing" href="absent.xhtml"/></manifest><spine><itemref idref="c"/><itemref idref="missing"/></spine></package>"""
        rejected(buildEpubBytes(book(opf = missing)))
        rejected(buildEpubBytes(book().apply { put("meta-inf/encryption.xml", bytes("<encryption/>")) }))
    }

    @Test
    fun refusesNonlocalOrEscapingHrefAndMalformedUtf8() {
        for (href in listOf("../%2e%2e/chapter.xhtml", "/chapter.xhtml", "https://example.invalid/chapter.xhtml",
            "%FF.xhtml", "%2fchapter.xhtml", "chapter.xhtml?other", "%G0.xhtml")) {
            rejected(buildEpubBytes(book(href = href)))
        }
        rejected(buildEpubBytes(book(chapter = byteArrayOf(0xc3.toByte(), 0x28))))
    }

    @Test
    fun refusesTruncatedOrMismatchedDirectoryAndBadStoredPayload() {
        val valid = storedBook(book())
        rejected(valid.copyOf(valid.size - 1))
        val central = signature(valid, 0x02014b50)
        rejected(valid.copyOf().also { put32(it, central + 42, 1) })
        rejected(valid.copyOf().also { put32(it, central + 24, 1) })
        rejected(valid.copyOf().also { data ->
            val nameLength = (data[26].toInt() and 255) or ((data[27].toInt() and 255) shl 8)
            val extraLength = (data[28].toInt() and 255) or ((data[29].toInt() and 255) shl 8)
            val payload = 30 + nameLength + extraLength
            data[payload] = (data[payload].toInt() xor 1).toByte()
        })
    }

    @Test
    fun refusesBadDeflateDescriptorAndSkippedBinaryCrc() {
        val deflated = buildEpubBytes(book())
        val descriptor = signature(deflated, 0x08074b50)
        rejected(deflated.copyOf().also { put32(it, descriptor + 8, 0) })
        val withBinary = book().apply { put("OEBPS/image.bin", byteArrayOf(1, 2, 3, 4)) }
        val stored = storedBook(withBinary)
        var local = signature(stored, 0x04034b50)
        repeat(withBinary.size - 1) { local = signature(stored, 0x04034b50, local + 4) }
        rejected(stored.copyOf().also { data ->
            val nameLength = (data[local + 26].toInt() and 255) or ((data[local + 27].toInt() and 255) shl 8)
            val extraLength = (data[local + 28].toInt() and 255) or ((data[local + 29].toInt() and 255) shl 8)
            val payload = local + 30 + nameLength + extraLength
            data[payload] = (data[payload].toInt() xor 1).toByte()
        })
    }

    @Test
    fun boundsSourceAndDeclaredExpandedSizeIncludingSkippedEntries() {
        var sourceReads = 0L
        val endless = object : InputStream() {
            override fun read(): Int { sourceReads++; return 0 }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b.fill(0, off, off + len)
                sourceReads += len
                return len
            }
        }
        try {
            EpubTextExtractor.extract(endless)
            fail("Source cap must reject rather than read indefinitely")
        } catch (_: IllegalArgumentException) { }
        assertEquals(EpubTextExtractor.MAX_SOURCE_BYTES.toLong() + 1, sourceReads)

        val withBinary = buildEpubBytes(book().apply { put("OEBPS/image.bin", byteArrayOf(1, 2, 3)) })
        var central = signature(withBinary, 0x02014b50)
        repeat(3) { central = signature(withBinary, 0x02014b50, central + 4) }
        rejected(withBinary.copyOf().also {
            put32(it, central + 24, EpubTextExtractor.MAX_EXPANDED_BYTES.toInt() + 1)
        })
    }

    @Test
    fun refusesOversizedEntryAndOutputRatherThanPersistingTruncatedChapter() {
        rejected(buildEpubBytes(book(chapter = ByteArray(EpubTextExtractor.MAX_ENTRY_BYTES + 1) { 'a'.code.toByte() })))
        val exact = "a".repeat(EpubTextExtractor.MAX_TOTAL_CHARS)
        assertEquals(exact, EpubTextExtractor.extract(ByteArrayInputStream(buildEpubBytes(book(chapter = bytes(exact))))))
        rejected(buildEpubBytes(book(chapter = bytes(exact + "a"))))
    }

    @Test
    fun validUnsignedDataDescriptorRemainsReadable() {
        val valid = buildEpubBytes(book())
        val firstDescriptor = signature(valid, 0x08074b50)
        // Drop just the optional descriptor signature and fix all offsets
        // that occur after it; no payload/CRC/size is changed.
        val unsigned = valid.copyOfRange(0, firstDescriptor) +
            valid.copyOfRange(firstDescriptor + 4, valid.size)
        var central = signature(unsigned, 0x02014b50)
        fun read32(data: ByteArray, at: Int): Int =
            (0..3).fold(0) { value, j -> value or ((data[at + j].toInt() and 255) shl (j * 8)) }
        val firstCentral = central
        repeat(3) { index ->
            val previousOffset = read32(unsigned, central + 42)
            if (previousOffset > firstDescriptor) put32(unsigned, central + 42, previousOffset - 4)
            if (index != 2) central = signature(unsigned, 0x02014b50, central + 4)
        }
        val eocd = signature(unsigned, 0x06054b50, central + 4)
        put32(unsigned, eocd + 16, firstCentral)
        assertEquals("Chapter text.", EpubTextExtractor.extract(ByteArrayInputStream(unsigned)))
    }

    @Test
    fun rejectsUnclosedChapterMarkupAndExcessEntryCount() {
        rejected(buildEpubBytes(book(chapter = bytes("<p>Partial chapter</p><script>unclosed"))))
        val tooMany = book().apply {
            repeat(EpubTextExtractor.MAX_ENTRIES) { put("OEBPS/skip-$it.bin", byteArrayOf()) }
        }
        rejected(buildEpubBytes(tooMany))
    }

    private fun nestedMarkup(documentDepth: Int): String =
        "<node>".repeat(documentDepth - 1) + "</node>".repeat(documentDepth - 1)

    @Test
    fun boundedStreamingContainerDepthAllowsBoundaryAndRefusesDeepDocuments() {
        fun container(depth: Int) = "<container>${nestedMarkup(depth)}" +
            """<rootfiles><rootfile full-path="OEBPS/book.opf"/></rootfiles></container>"""
        val boundary = buildEpubBytes(book(container = container(EpubTextExtractor.MAX_XML_DEPTH)))
        assertEquals("Chapter text.", EpubTextExtractor.extract(ByteArrayInputStream(boundary)))
        rejected(buildEpubBytes(book(container = container(EpubTextExtractor.MAX_XML_DEPTH + 1))))
        rejected(buildEpubBytes(book(container = container(10_000))))
    }

    @Test
    fun boundedStreamingOpfDepthAllowsBoundaryAndRefusesNestedFakeMetadata() {
        fun opf(depth: Int) = "<package>${nestedMarkup(depth)}" +
            """<manifest><item id="c" href="chapter.xhtml"/></manifest><spine><itemref idref="c"/></spine></package>"""
        val boundary = buildEpubBytes(book(opf = opf(EpubTextExtractor.MAX_XML_DEPTH)))
        assertEquals("Chapter text.", EpubTextExtractor.extract(ByteArrayInputStream(boundary)))
        rejected(buildEpubBytes(book(opf = opf(EpubTextExtractor.MAX_XML_DEPTH + 1))))
        rejected(buildEpubBytes(book(opf = opf(10_000))))
        val nestedContainer = """<container><wrapper><rootfiles><rootfile full-path="OEBPS/book.opf"/></rootfiles></wrapper></container>"""
        rejected(buildEpubBytes(book(container = nestedContainer)))
        val nestedOpf = """<package><wrapper><manifest><item id="c" href="chapter.xhtml"/></manifest><spine><itemref idref="c"/></spine></wrapper></package>"""
        rejected(buildEpubBytes(book(opf = nestedOpf)))
    }

    @Test
    fun officialAndLegacyMetadataNamespacesIgnoreForeignExtensionsButNotSubstitutes() {
        val nsContainer = "urn:oasis:names:tc:opendocument:xmlns:container"
        val nsOpf = "http://www.idpf.org/2007/opf"
        for (official in listOf(false, true)) {
            val cNamespace = if (official) " xmlns=\"$nsContainer\"" else ""
            val pNamespace = if (official) " xmlns=\"$nsOpf\"" else ""
            val container = """<container$cNamespace xmlns:x="urn:foreign"><x:rootfiles><x:rootfile full-path="wrong.opf"/></x:rootfiles><rootfiles><rootfile full-path="OEBPS/book.opf"/><x:rootfile full-path="wrong.opf"/></rootfiles></container>"""
            val opf = """<package$pNamespace xmlns:x="urn:foreign"><x:manifest><x:item id="wrong" href="wrong.xhtml"/></x:manifest><manifest><item id="c" href="chapter.xhtml"/><x:item id="c" href="wrong.xhtml"/></manifest><x:spine><x:itemref idref="wrong"/></x:spine><spine><itemref idref="c"/><x:itemref idref="wrong"/></spine></package>"""
            assertEquals("Chapter text.", EpubTextExtractor.extract(ByteArrayInputStream(
                buildEpubBytes(book(container = container, opf = opf))
            )))
        }
        val mixedContainer = """<container xmlns="$nsContainer"><rootfiles xmlns=""><rootfile full-path="OEBPS/book.opf"/></rootfiles></container>"""
        rejected(buildEpubBytes(book(container = mixedContainer)))
        val foreignRoot = """<container xmlns="urn:foreign"><rootfiles><rootfile full-path="OEBPS/book.opf"/></rootfiles></container>"""
        rejected(buildEpubBytes(book(container = foreignRoot)))
        val mixedOpf = """<package xmlns="$nsOpf"><manifest xmlns=""><item id="c" href="chapter.xhtml"/></manifest><spine><itemref idref="c"/></spine></package>"""
        rejected(buildEpubBytes(book(opf = mixedOpf)))
        val legacyMixedOpf = """<package><manifest xmlns="$nsOpf"><item id="c" href="chapter.xhtml"/></manifest><spine><itemref idref="c"/></spine></package>"""
        rejected(buildEpubBytes(book(opf = legacyMixedOpf)))
        val foreignSpine = """<package xmlns="$nsOpf" xmlns:x="urn:foreign"><manifest><item id="c" href="chapter.xhtml"/></manifest><x:spine><x:itemref idref="c"/></x:spine></package>"""
        rejected(buildEpubBytes(book(opf = foreignSpine)))
    }

    @Test
    fun validDirectMetadataCannotMaskMalformedSameNamespaceHierarchy() {
        val validAndWrongRootfile = """<container><rootfiles><rootfile full-path="OEBPS/book.opf"/><wrapper><rootfile full-path="wrong.opf"/></wrapper></rootfiles></container>"""
        rejected(buildEpubBytes(book(container = validAndWrongRootfile)))
        val validAndWrongItem = """<package><manifest><item id="c" href="chapter.xhtml"/><wrapper><item id="bad" href="absent.xhtml"/></wrapper></manifest><spine><itemref idref="c"/></spine></package>"""
        rejected(buildEpubBytes(book(opf = validAndWrongItem)))
        val validAndWrongItemref = """<package><manifest><item id="c" href="chapter.xhtml"/></manifest><spine><itemref idref="c"/><wrapper><itemref idref="missing"/></wrapper></spine></package>"""
        rejected(buildEpubBytes(book(opf = validAndWrongItemref)))
        val sameNamespaceInsideForeignWrapper = """<package xmlns:x="urn:foreign"><manifest><item id="c" href="chapter.xhtml"/></manifest><spine><itemref idref="c"/><x:wrapper><itemref idref="missing"/></x:wrapper></spine></package>"""
        rejected(buildEpubBytes(book(opf = sameNamespaceInsideForeignWrapper)))
    }
}
