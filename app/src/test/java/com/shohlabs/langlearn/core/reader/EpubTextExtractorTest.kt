package com.shohlabs.langlearn.core.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubTextExtractorTest {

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
}
