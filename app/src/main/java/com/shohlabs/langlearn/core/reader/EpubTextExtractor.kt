package com.shohlabs.langlearn.core.reader

import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.net.URLDecoder
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

object EpubTextExtractor {
    private const val MAX_ENTRY_BYTES = 2 * 1024 * 1024
    private const val MAX_TOTAL_CHARS = 500_000
    private val TEXT_EXTENSIONS = setOf("xml", "opf", "xhtml", "html", "htm", "txt", "ncx")

    fun extract(inputStream: InputStream): String {
        val zip = ZipInputStream(inputStream)
        var entry = zip.nextEntry
        val files = HashMap<String, String>()

        while (entry != null) {
            if (!entry.isDirectory) {
                val entryName = entry.name.replace('\\', '/')
                val ext = entryName.substringAfterLast('.', "").lowercase()
                if (entryName == "META-INF/encryption.xml") {
                    throw IllegalArgumentException("DRM-protected EPUB files are not supported.")
                }
                if (ext in TEXT_EXTENSIONS) {
                    val content = readEntryBounded(zip, MAX_ENTRY_BYTES).toString(Charsets.UTF_8)
                    files[entryName] = content
                    files[entryName.lowercase()] = content
                }
            }
            zip.closeEntry()
            entry = zip.nextEntry
        }

        val containerContent = files["META-INF/container.xml"] ?: files["meta-inf/container.xml"]
            ?: throw IllegalArgumentException("Invalid EPUB: missing container.xml")

        val opfPath = extractOpfPath(containerContent)?.replace('\\', '/')
            ?: throw IllegalArgumentException("Invalid EPUB: OPF path not found")

        val opfContent = files[opfPath] ?: files[opfPath.lowercase()]
            ?: throw IllegalArgumentException("Invalid EPUB: OPF file not found")

        val spineItemIds = extractSpine(opfContent)
        val manifestItems = extractManifest(opfContent)
        val opfDir = if ('/' in opfPath) opfPath.substringBeforeLast('/') + "/" else ""

        val textBuilder = StringBuilder()
        for (itemId in spineItemIds) {
            if (textBuilder.length >= MAX_TOTAL_CHARS) break
            val href = manifestItems[itemId] ?: continue
            val resolvedPath = resolveRelativePath(opfDir, href)
            val htmlContent = files[resolvedPath] ?: files[resolvedPath.lowercase()] ?: continue
            val cleanText = stripHtmlAndDecodeEntities(htmlContent)
            if (cleanText.isNotEmpty()) {
                val remaining = MAX_TOTAL_CHARS - textBuilder.length
                if (cleanText.length <= remaining) {
                    textBuilder.append(cleanText).append("\n\n")
                } else {
                    textBuilder.append(cleanText.substring(0, remaining))
                    break
                }
            }
        }

        val result = textBuilder.toString().trim()
        if (result.isEmpty()) {
            throw IllegalArgumentException("No readable text chapters found in EPUB.")
        }
        return result
    }

    private fun readEntryBounded(zip: ZipInputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val read = zip.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    internal fun resolveRelativePath(baseDir: String, rawHref: String): String {
        val noFragment = rawHref.substringBefore('#').trim()
        val decoded = runCatching { URLDecoder.decode(noFragment, "UTF-8") }.getOrDefault(noFragment)
        val combined = if (decoded.startsWith('/')) decoded.removePrefix("/") else baseDir + decoded
        val segments = ArrayDeque<String>()
        for (part in combined.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (segments.isNotEmpty()) segments.removeLast()
                else -> segments.addLast(part)
            }
        }
        return segments.joinToString("/")
    }

    private fun parseXmlElements(xml: String): List<Element> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        val builder = factory.newDocumentBuilder()
        val doc = builder.parse(InputSource(StringReader(xml.trimStart('\uFEFF'))))
        val nodes = doc.getElementsByTagName("*")
        return List(nodes.length) { i -> nodes.item(i) as Element }
    }

    private fun extractOpfPath(containerXml: String): String? =
        parseXmlElements(containerXml)
            .firstOrNull { (it.localName ?: it.nodeName).substringAfterLast(':') == "rootfile" }
            ?.getAttribute("full-path")
            ?.takeIf { it.isNotBlank() }

    private fun extractSpine(opfXml: String): List<String> {
        val elements = parseXmlElements(opfXml)
        val spine = mutableListOf<String>()
        for (el in elements) {
            val name = (el.localName ?: el.nodeName).substringAfterLast(':')
            val parentName = (el.parentNode?.localName ?: el.parentNode?.nodeName)?.substringAfterLast(':')
            if (name == "itemref" && parentName == "spine") {
                val idref = el.getAttribute("idref")
                if (idref.isNotBlank()) spine.add(idref)
            }
        }
        return spine
    }

    private fun extractManifest(opfXml: String): Map<String, String> {
        val elements = parseXmlElements(opfXml)
        val manifest = mutableMapOf<String, String>()
        for (el in elements) {
            val name = (el.localName ?: el.nodeName).substringAfterLast(':')
            val parentName = (el.parentNode?.localName ?: el.parentNode?.nodeName)?.substringAfterLast(':')
            if (name == "item" && parentName == "manifest") {
                val id = el.getAttribute("id")
                val href = el.getAttribute("href")
                if (id.isNotBlank() && href.isNotBlank()) {
                    manifest[id] = href
                }
            }
        }
        return manifest
    }

    internal fun stripHtmlAndDecodeEntities(html: String): String {
        val noBlocks = html
            .replace(Regex("<style[^>]*>.*?</style>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("<script[^>]*>.*?</script>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("<title[^>]*>.*?</title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("<(br|p|div|h[1-6]|li|tr)\\b[^>]*>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</(p|div|h[1-6]|li|tr)>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), " ")

        return decodeEntities(noBlocks)
            .replace(Regex("[ \\t\\x0B\\f\\r]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .lines()
            .joinToString("\n") { it.trim() }
            .trim()
    }

    private fun decodeEntities(input: String): String {
        var out = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "...")
            .replace("&laquo;", "«")
            .replace("&raquo;", "»")
        out = Regex("&#(\\d+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull()?.let { code ->
                runCatching { String(Character.toChars(code)) }.getOrNull()
            } ?: m.value
        }
        out = Regex("&#[xX]([0-9a-fA-F]+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.let { code ->
                runCatching { String(Character.toChars(code)) }.getOrNull()
            } ?: m.value
        }
        return out
    }
}
