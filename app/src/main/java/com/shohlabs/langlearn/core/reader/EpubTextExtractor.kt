package com.shohlabs.langlearn.core.reader

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

object EpubTextExtractor {
    fun extract(inputStream: InputStream): String {
        val zip = ZipInputStream(inputStream)
        var entry = zip.nextEntry
        val files = mutableMapOf<String, String>()

        while (entry != null) {
            if (!entry.isDirectory) {
                val content = zip.readBytes().toString(Charsets.UTF_8)
                files[entry.name] = content
            }
            zip.closeEntry()
            entry = zip.nextEntry
        }

        // Simple DRM check
        if (files.containsKey("META-INF/encryption.xml")) {
            throw IllegalArgumentException("DRM-protected EPUB files are not supported.")
        }

        // Find OPF file from container.xml
        val containerContent = files["META-INF/container.xml"]
            ?: throw IllegalArgumentException("Invalid EPUB: missing container.xml")

        val opfPath = extractOpfPath(containerContent)
            ?: throw IllegalArgumentException("Invalid EPUB: OPF path not found")

        val opfContent = files[opfPath]
            ?: throw IllegalArgumentException("Invalid EPUB: OPF file not found")

        // Get spine items in order
        val spineItemIds = extractSpine(opfContent)
        val manifestItems = extractManifest(opfContent)

        val opfDir = if (opfPath.contains("/")) opfPath.substringBeforeLast("/") + "/" else ""

        val textBuilder = StringBuilder()

        for (itemId in spineItemIds) {
            val href = manifestItems[itemId] ?: continue
            val htmlPath = opfDir + href

            val htmlContent = files[htmlPath]
            if (htmlContent != null) {
                textBuilder.append(stripHtmlTags(htmlContent))
                textBuilder.append("\n\n")
            }
        }

        return textBuilder.toString().trim()
    }

    private fun extractOpfPath(containerXml: String): String? {
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(containerXml.reader())

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG && parser.name == "rootfile") {
                for (i in 0 until parser.attributeCount) {
                    if (parser.getAttributeName(i) == "full-path") {
                        return parser.getAttributeValue(i)
                    }
                }
            }
            eventType = parser.next()
        }
        return null
    }

    private fun extractSpine(opfXml: String): List<String> {
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(opfXml.reader())

        val spine = mutableListOf<String>()
        var inSpine = false

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG) {
                if (parser.name == "spine") {
                    inSpine = true
                } else if (inSpine && parser.name == "itemref") {
                    for (i in 0 until parser.attributeCount) {
                        if (parser.getAttributeName(i) == "idref") {
                            spine.add(parser.getAttributeValue(i))
                        }
                    }
                }
            } else if (eventType == XmlPullParser.END_TAG) {
                if (parser.name == "spine") {
                    inSpine = false
                }
            }
            eventType = parser.next()
        }
        return spine
    }

    private fun extractManifest(opfXml: String): Map<String, String> {
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(opfXml.reader())

        val manifest = mutableMapOf<String, String>()
        var inManifest = false

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG) {
                if (parser.name == "manifest") {
                    inManifest = true
                } else if (inManifest && parser.name == "item") {
                    var id = ""
                    var href = ""
                    for (i in 0 until parser.attributeCount) {
                        when (parser.getAttributeName(i)) {
                            "id" -> id = parser.getAttributeValue(i)
                            "href" -> href = parser.getAttributeValue(i)
                        }
                    }
                    if (id.isNotEmpty() && href.isNotEmpty()) {
                        manifest[id] = href
                    }
                }
            } else if (eventType == XmlPullParser.END_TAG) {
                if (parser.name == "manifest") {
                    inManifest = false
                }
            }
            eventType = parser.next()
        }
        return manifest
    }

    private fun stripHtmlTags(html: String): String {
        return html.replace(Regex("<style[^>]*>.*?</style>", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("<script[^>]*>.*?</script>", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
