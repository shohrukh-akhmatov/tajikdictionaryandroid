package com.shohlabs.langlearn.core.reader

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.text.Normalizer
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.Inflater
import javax.xml.parsers.SAXParserFactory

object EpubTextExtractor {
    internal const val MAX_SOURCE_BYTES = 32 * 1024 * 1024
    internal const val MAX_ENTRY_BYTES = 2 * 1024 * 1024
    internal const val MAX_EXPANDED_BYTES = 128L * 1024 * 1024
    internal const val MAX_ENTRIES = 4096
    private const val MAX_NAME_BYTES = 4096
    internal const val MAX_XML_DEPTH = 128
    internal const val MAX_TOTAL_CHARS = 500_000
    private const val FLAG_DESCRIPTOR = 0x0008
    private const val ALLOWED_FLAGS = 0x080e // UTF-8, descriptor, deflate compression hints
    private const val STORED = 0
    private const val DEFLATED = 8
    private val TEXT_EXTENSIONS = setOf("xml", "opf", "xhtml", "html", "htm", "txt", "ncx")

    /** A bounded, complete local EPUB import; no ZIP entries are written to disk. */
    fun extract(inputStream: InputStream): String {
        val archive = readSource(inputStream)
        val entries = readDirectory(archive)
        val byPath = entries.filterNot { it.directory }.associateBy { it.path }
        if (byPath.keys.any { it.equals("META-INF/encryption.xml", ignoreCase = true) }) {
            throw IllegalArgumentException("DRM-protected EPUB files are not supported.")
        }

        // Verify every complete entry (including skipped images and other binary
        // data). No closeEntry() drain, unbounded expansion, or partial success.
        for (entry in entries) readPayload(archive, entry, retain = false)

        var decodedBytes = 0L
        fun text(path: String): String {
            val entry = byPath[path] ?: invalid()
            if (entry.size > MAX_ENTRY_BYTES) tooLarge()
            decodedBytes += entry.size
            if (decodedBytes > MAX_EXPANDED_BYTES) tooLarge()
            return strictUtf8(readPayload(archive, entry, retain = true) ?: invalid())
        }

        val container = text("META-INF/container.xml")
        val opfPath = extractOpfPath(container)?.let { canonicalPath(it) } ?: invalid()
        val opf = text(opfPath)
        val elements = parseXmlElements(opf, "package")
        val spine = extractSpine(elements)
        val manifest = extractManifest(elements)
        if (spine.isEmpty() || spine.size > MAX_ENTRIES) invalid()
        val opfDir = if ('/' in opfPath) opfPath.substringBeforeLast('/') + "/" else ""

        val output = StringBuilder()
        for (itemId in spine) {
            val href = manifest[itemId] ?: invalid()
            val path = resolveRelativePath(opfDir, href)
            val cleanText = stripHtmlAndDecodeEntities(text(path))
            if (cleanText.isNotEmpty()) {
                val separator = if (output.isEmpty()) 0 else 2
                if (cleanText.length > MAX_TOTAL_CHARS - output.length - separator) tooLarge()
                if (separator != 0) output.append("\n\n")
                output.append(cleanText)
            }
        }
        return output.toString().trim().takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("No readable text chapters found in EPUB.")
    }

    private fun invalid(): Nothing = throw IllegalArgumentException("Invalid or unsupported EPUB file.")
    private fun tooLarge(): Nothing = throw IllegalArgumentException("EPUB exceeds the supported size.")

    internal fun extractPlainText(input: InputStream): String {
        val text = strictUtf8(readSource(input, 4 * 1024 * 1024))
        if (text.length > MAX_TOTAL_CHARS) tooLarge()
        if (text.isBlank() || '\u0000' in text) invalid()
        return text
    }

    private fun readSource(input: InputStream, limit: Int = MAX_SOURCE_BYTES): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            // Read one byte past the cap to distinguish exact limit from truncation.
            val n = input.read(buffer, 0, minOf(buffer.size, limit - total + 1))
            if (n == -1) return out.toByteArray()
            if (n <= 0) invalid()
            if (n > limit - total) tooLarge()
            out.write(buffer, 0, n)
            total += n
        }
    }

    private data class Entry(
        val path: String,
        val rawName: ByteArray,
        val directory: Boolean,
        val flags: Int,
        val method: Int,
        val crc: Long,
        val compressed: Int,
        val size: Int,
        val localOffset: Int,
        val payloadOffset: Int = -1,
    )

    private fun ensureRange(data: ByteArray, offset: Int, length: Int) {
        if (offset < 0 || length < 0 || offset > data.size || length > data.size - offset) invalid()
    }

    private fun u16(data: ByteArray, at: Int): Int {
        ensureRange(data, at, 2)
        return (data[at].toInt() and 255) or ((data[at + 1].toInt() and 255) shl 8)
    }

    private fun u32(data: ByteArray, at: Int): Long =
        u16(data, at).toLong() or (u16(data, at + 2).toLong() shl 16)

    private fun boundedInt(number: Long): Int {
        if (number < 0 || number > Int.MAX_VALUE) invalid()
        return number.toInt()
    }

    private fun strictUtf8(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: Exception) { invalid() }

    // A complete ordinary single-disk ZIP only. No guessed local header walk,
    // ZIP64, encrypted entries, archive prefixes, or trailing unknown records.
    private fun readDirectory(data: ByteArray): List<Entry> {
        if (data.size < 22) invalid()
        var eocd = -1
        for (i in data.size - 22 downTo maxOf(0, data.size - 65_557)) {
            if (u32(data, i) == 0x06054b50L && u16(data, i + 20) == data.size - i - 22) {
                if (eocd >= 0) invalid()
                eocd = i
            }
        }
        if (eocd < 0 || u16(data, eocd + 4) != 0 || u16(data, eocd + 6) != 0) invalid()
        val count = u16(data, eocd + 10)
        if (count !in 1..MAX_ENTRIES || u16(data, eocd + 8) != count) invalid()
        val centralSize = boundedInt(u32(data, eocd + 12))
        val centralOffset = boundedInt(u32(data, eocd + 16))
        if (centralOffset !in 1..eocd || centralSize != eocd - centralOffset) invalid()
        val entries = ArrayList<Entry>(count)
        val aliases = HashSet<String>()
        var expanded = 0L
        var cursor = centralOffset
        repeat(count) {
            if (cursor > eocd - 46 || u32(data, cursor) != 0x02014b50L) invalid()
            val flags = u16(data, cursor + 8)
            val method = u16(data, cursor + 10)
            validateFlags(flags, method)
            val crc = u32(data, cursor + 16)
            val compressed = boundedInt(u32(data, cursor + 20))
            val size = boundedInt(u32(data, cursor + 24))
            val nameLength = u16(data, cursor + 28)
            val extraLength = u16(data, cursor + 30)
            val commentLength = u16(data, cursor + 32)
            val localOffset = boundedInt(u32(data, cursor + 42))
            val recordLength = 46 + nameLength + extraLength + commentLength
            if (nameLength !in 1..MAX_NAME_BYTES || recordLength > eocd - cursor ||
                u16(data, cursor + 34) != 0 || localOffset >= centralOffset
            ) invalid()
            if (method == STORED && compressed != size) invalid()
            expanded += size.toLong()
            if (expanded > MAX_EXPANDED_BYTES) tooLarge()
            val rawName = data.copyOfRange(cursor + 46, cursor + 46 + nameLength)
            val name = strictUtf8(rawName)
            val directory = name.endsWith('/') || name.endsWith('\\')
            val path = canonicalPath(name)
            if (!aliases.add(Normalizer.normalize(path, Normalizer.Form.NFC).lowercase(Locale.ROOT)) || directory && size != 0) invalid()
            if (!directory && path.substringAfterLast('.', "").lowercase(Locale.ROOT) in TEXT_EXTENSIONS &&
                size > MAX_ENTRY_BYTES
            ) tooLarge()
            validateExtra(data, cursor + 46 + nameLength, extraLength)
            entries += Entry(path, rawName, directory, flags, method, crc, compressed, size, localOffset)
            cursor += recordLength
        }
        if (cursor != eocd) invalid()

        val sorted = entries.sortedBy { it.localOffset }
        if (sorted.first().localOffset != 0) invalid()
        return sorted.mapIndexed { index, entry ->
            val next = sorted.getOrNull(index + 1)?.localOffset ?: centralOffset
            readLocal(data, entry, next)
        }
    }

    private fun validateFlags(flags: Int, method: Int) {
        if ((flags and ALLOWED_FLAGS.inv()) != 0 ||
            (method != STORED && method != DEFLATED) ||
            (method == STORED && (flags and 6) != 0)
        ) invalid()
    }

    private fun validateExtra(data: ByteArray, start: Int, length: Int) {
        ensureRange(data, start, length)
        var cursor = start
        val end = start + length
        while (cursor < end) {
            if (cursor > end - 4) invalid()
            val id = u16(data, cursor)
            val size = u16(data, cursor + 2)
            // ZIP64 and alternate Unicode path extra fields are not interpreted.
            // Reject rather than silently choose one of conflicting authorities.
            if (id == 0x0001 || id == 0x7075 || size > end - cursor - 4) invalid()
            cursor += 4 + size
        }
    }

    private fun readLocal(data: ByteArray, entry: Entry, next: Int): Entry {
        val offset = entry.localOffset
        if (offset > next - 30 || u32(data, offset) != 0x04034b50L ||
            u16(data, offset + 6) != entry.flags || u16(data, offset + 8) != entry.method
        ) invalid()
        val crc = u32(data, offset + 14)
        val compressed = u32(data, offset + 18)
        val size = u32(data, offset + 22)
        val nameLength = u16(data, offset + 26)
        val extraLength = u16(data, offset + 28)
        if (nameLength != entry.rawName.size || nameLength + extraLength > next - offset - 30) invalid()
        if (!data.copyOfRange(offset + 30, offset + 30 + nameLength).contentEquals(entry.rawName)) invalid()
        validateExtra(data, offset + 30 + nameLength, extraLength)
        val payload = offset + 30 + nameLength + extraLength
        if (entry.compressed > next - payload) invalid()
        val end = payload + entry.compressed
        if ((entry.flags and FLAG_DESCRIPTOR) == 0) {
            if (crc != entry.crc || compressed != entry.compressed.toLong() ||
                size != entry.size.toLong() || end != next
            ) invalid()
        } else {
            if ((crc != 0L && crc != entry.crc) ||
                (compressed != 0L && compressed != entry.compressed.toLong()) ||
                (size != 0L && size != entry.size.toLong())
            ) invalid()
            val descriptor = when (next - end) {
                12 -> end
                16 -> if (u32(data, end) == 0x08074b50L) end + 4 else invalid()
                else -> invalid()
            }
            if (u32(data, descriptor) != entry.crc ||
                u32(data, descriptor + 4) != entry.compressed.toLong() ||
                u32(data, descriptor + 8) != entry.size.toLong()
            ) invalid()
        }
        return entry.copy(payloadOffset = payload)
    }

    // Expand exact raw DEFLATE and verify CRC and the declared size of every
    // entry, even skipped images. Retain at most one bounded text entry.
    private fun readPayload(data: ByteArray, entry: Entry, retain: Boolean): ByteArray? {
        if (retain && entry.size > MAX_ENTRY_BYTES) tooLarge()
        val crc = CRC32()
        val out = if (retain) ByteArrayOutputStream(minOf(entry.size, 8192)) else null
        if (entry.method == STORED) {
            crc.update(data, entry.payloadOffset, entry.compressed)
            out?.write(data, entry.payloadOffset, entry.compressed)
        } else {
            val inflater = Inflater(true)
            try {
                inflater.setInput(data, entry.payloadOffset, entry.compressed)
                val buffer = ByteArray(8192)
                var total = 0
                var suppliedLookahead = false
                while (!inflater.finished()) {
                    val n = inflater.inflate(buffer)
                    if (n == 0 && !inflater.finished()) {
                        // Android/JDK document a raw-DEFLATE lookahead byte.
                        // It is not archive data: allow at most one and never
                        // accept a stream that actually consumes it.
                        if (!suppliedLookahead && inflater.needsInput() &&
                            inflater.bytesRead == entry.compressed.toLong()
                        ) {
                            suppliedLookahead = true
                            inflater.setInput(byteArrayOf(0))
                            continue
                        }
                        invalid()
                    }
                    if (n > entry.size - total) invalid()
                    crc.update(buffer, 0, n)
                    out?.write(buffer, 0, n)
                    total += n
                }
                if (total != entry.size || inflater.bytesRead != entry.compressed.toLong() ||
                    inflater.remaining != (if (suppliedLookahead) 1 else 0)
                ) invalid()
            } catch (_: java.util.zip.DataFormatException) {
                invalid()
            } finally {
                inflater.end()
            }
        }
        if (crc.value != entry.crc) invalid()
        return out?.toByteArray()
    }

    private fun canonicalPath(raw: String): String {
        val value = raw.replace('\\', '/')
        if (value.isEmpty() || value.startsWith('/') ||
            value.any { it < ' ' || it == '\u007f' || it == ':' || it == '?' }
        ) invalid()
        val segments = ArrayDeque<String>()
        for (part in value.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (segments.isEmpty()) invalid() else segments.removeLast()
                else -> segments.addLast(part)
            }
        }
        if (segments.isEmpty()) invalid()
        return segments.joinToString("/")
    }

    private fun percentDecode(raw: String): String {
        val out = ByteArrayOutputStream()
        var start = 0
        var i = 0
        while (i < raw.length) {
            if (raw[i] != '%') {
                i++
                continue
            }
            out.write(raw.substring(start, i).toByteArray(Charsets.UTF_8))
            if (i + 2 >= raw.length) invalid()
            fun hex(c: Char): Int = when (c) {
                in '0'..'9' -> c - '0'
                in 'a'..'f' -> c - 'a' + 10
                in 'A'..'F' -> c - 'A' + 10
                else -> invalid()
            }
            out.write(hex(raw[i + 1]) * 16 + hex(raw[i + 2]))
            i += 3
            start = i
        }
        out.write(raw.substring(start).toByteArray(Charsets.UTF_8))
        return strictUtf8(out.toByteArray())
    }

    internal fun resolveRelativePath(baseDir: String, rawHref: String): String {
        val href = percentDecode(rawHref.substringBefore('#'))
        if (href.isEmpty() || href.startsWith('/') || href.startsWith('\\') || href.contains(':') ||
            href.contains('?')
        ) invalid()
        return canonicalPath(baseDir + href)
    }

    private data class XmlFrame(val name: String, val namespace: String)

    private data class XmlElement(
        val name: String,
        val parent: String?,
        val depth: Int,
        val attributes: Map<String, String>,
    )

    private fun parseXmlElements(xml: String, expectedRoot: String): List<XmlElement> {
        // Parse only the already strict UTF-8 character stream, not input
        // that could negotiate another encoding. Reject DTD markup before
        // parser entry. Android platform parsers need not support Xerces flags.
        if (xml.contains("<!DOCTYPE", ignoreCase = true) ||
            xml.contains("<!ENTITY", ignoreCase = true) ||
            xml.count { it == '<' } > 65_536
        ) invalid()
        val stack = ArrayDeque<XmlFrame>()
        val elements = ArrayList<XmlElement>()
        val officialNamespace = when (expectedRoot) {
            "container" -> "urn:oasis:names:tc:opendocument:xmlns:container"
            "package" -> "http://www.idpf.org/2007/opf"
            else -> invalid()
        }
        var rootNamespace: String? = null
        var visited = 0
        fun local(localName: String, qName: String): String =
            localName.ifEmpty { qName }.substringAfterLast(':')
        val handler = object : DefaultHandler() {
            override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
                val name = local(localName, qName)
                // Reject excessive depth during the streaming parser call,
                // before another element is entered; no recursive DOM walk.
                if (stack.size >= MAX_XML_DEPTH || ++visited > 65_536 || name.isEmpty()) invalid()
                if (stack.isEmpty()) {
                    if (rootNamespace != null || name != expectedRoot ||
                        (uri.isNotEmpty() && uri != officialNamespace)
                    ) invalid()
                    rootNamespace = uri
                }
                val parent = stack.lastOrNull()
                stack.addLast(XmlFrame(name, uri))
                // Foreign extension elements cannot become core metadata,
                // even if their local names resemble manifest/spine/rootfile.
                // Keep their actual frames in the depth/parent check, however.
                if (uri != rootNamespace) return
                val rule = when (expectedRoot) {
                    "container" -> when (name) {
                        "rootfiles" -> Triple("container", 2, emptyList<String>())
                        "rootfile" -> Triple("rootfiles", 3, listOf("full-path"))
                        else -> return
                    }
                    "package" -> when (name) {
                        "manifest", "spine" -> Triple("package", 2, emptyList<String>())
                        "item" -> Triple("manifest", 3, listOf("id", "href"))
                        "itemref" -> Triple("spine", 3, listOf("idref"))
                        else -> return
                    }
                    else -> invalid()
                }
                // Same-namespace core metadata must have the real direct
                // structural parent. Never silently drop a malformed item or
                // itemref just because a second, valid direct entry exists.
                if (stack.size != rule.second || parent == null || parent.name != rule.first ||
                    parent.namespace != rootNamespace
                ) invalid()
                elements += XmlElement(name, parent.name, stack.size,
                    rule.third.associateWith { attributes.getValue("", it).orEmpty() })
            }

            override fun endElement(uri: String, localName: String, qName: String) {
                if (stack.isEmpty() || stack.removeLast() != XmlFrame(local(localName, qName), uri)) invalid()
            }

            override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
                throw SAXException("External XML entities are not allowed.")

            override fun error(e: SAXParseException) { throw e }
            override fun fatalError(e: SAXParseException) { throw e }
        }
        try {
            val parser = SAXParserFactory.newInstance().apply {
                isNamespaceAware = true
                isValidating = false
            }.newSAXParser().xmlReader
            parser.contentHandler = handler
            parser.errorHandler = handler
            parser.entityResolver = handler
            parser.parse(InputSource(StringReader(xml.trimStart('\uFEFF'))))
        } catch (_: Exception) { invalid() }
        if (rootNamespace == null || stack.isNotEmpty()) invalid()
        return elements
    }

    private fun extractOpfPath(containerXml: String): String? {
        val elements = parseXmlElements(containerXml, "container")
        if (elements.count { it.name == "rootfiles" } != 1 ||
            elements.none { it.name == "rootfiles" && it.parent == "container" && it.depth == 2 }
        ) invalid()
        val roots = elements.filter { it.name == "rootfile" }
        // EPUB may list multiple renditions; do not silently pick a different
        // book if its authoritative rootfile is absent or ambiguous here.
        return roots.singleOrNull()?.takeIf { it.parent == "rootfiles" && it.depth == 3 }
            ?.attributes?.get("full-path")?.takeIf { it.isNotBlank() }
    }

    private fun extractSpine(elements: List<XmlElement>): List<String> {
        if (elements.count { it.name == "spine" } != 1 ||
            elements.none { it.name == "spine" && it.parent == "package" && it.depth == 2 }
        ) invalid()
        return elements.filter { it.name == "itemref" && it.parent == "spine" && it.depth == 3 }
            .map { it.attributes["idref"]?.takeIf(String::isNotBlank) ?: invalid() }
    }

    private fun extractManifest(elements: List<XmlElement>): Map<String, String> {
        if (elements.count { it.name == "manifest" } != 1 ||
            elements.none { it.name == "manifest" && it.parent == "package" && it.depth == 2 }
        ) invalid()
        val manifest = mutableMapOf<String, String>()
        for (element in elements.filter { it.name == "item" && it.parent == "manifest" && it.depth == 3 }) {
            val id = element.attributes["id"].orEmpty()
            val href = element.attributes["href"].orEmpty()
            if (id.isBlank() || href.isBlank() || manifest.put(id, href) != null) invalid()
        }
        return manifest
    }

    internal fun stripHtmlAndDecodeEntities(html: String): String {
        // A bounded single forward pass instead of repeatedly scanning a large
        // malformed chapter with unanchored markup/section regexes.
        val plain = StringBuilder()
        var i = 0
        fun appendText(start: Int, end: Int) {
            // Only normal text contains entity references. Decode once before
            // appending, so text already decoded or preserved from CDATA is
            // never reinterpreted as another reference.
            if (end > start) plain.append(decodeEntities(html.substring(start, end)))
        }
        fun tagEnd(start: Int): Int {
            var quote: Char? = null
            for (j in start until html.length) {
                val ch = html[j]
                if (quote != null) {
                    if (ch == quote) quote = null
                } else if (ch == '"' || ch == '\'') {
                    quote = ch
                } else if (ch == '>') {
                    return j
                } else if (ch == '<') {
                    invalid()
                }
            }
            invalid()
        }
        val blockNames = setOf("br", "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "tr")
        val rawNames = setOf("style", "script", "title")
        while (i < html.length) {
            val open = html.indexOf('<', i)
            if (open < 0) {
                appendText(i, html.length)
                break
            }
            appendText(i, open)
            if (html.startsWith("<!--", open)) {
                val close = html.indexOf("-->", open + 4)
                if (close < 0) invalid()
                i = close + 3
                plain.append(' ')
                continue
            }
            if (html.startsWith("<![CDATA[", open)) {
                val close = html.indexOf("]]>", open + 9)
                if (close < 0) invalid()
                plain.append(html, open + 9, close)
                i = close + 3
                continue
            }
            var nameStart = open + 1
            val closing = html.getOrNull(nameStart) == '/'
            if (closing) nameStart++
            val first = html.getOrNull(nameStart)
            if (first == null || (!first.isLetter() && first != '!' && first != '?')) {
                plain.append('<')
                i = open + 1
                continue
            }
            val close = tagEnd(nameStart)
            var nameEnd = nameStart
            while (nameEnd < close && html[nameEnd].let { it.isLetterOrDigit() || it == ':' || it == '-' }) nameEnd++
            val name = html.substring(nameStart, nameEnd).lowercase(Locale.ROOT)
            val selfClosing = html.substring(nameEnd, close).trimEnd().endsWith('/')
            if (!closing && !selfClosing && name in rawNames) {
                var search = close + 1
                while (true) {
                    val endStart = html.indexOf("</$name", search, ignoreCase = true)
                    if (endStart < 0) invalid()
                    val after = endStart + name.length + 2
                    if (html.getOrNull(after)?.let { it == '>' || it.isWhitespace() } == true) {
                        i = tagEnd(after) + 1
                        break
                    }
                    search = after
                }
                plain.append(' ')
            } else {
                plain.append(if (name in blockNames) '\n' else ' ')
                i = close + 1
            }
        }
        val text = plain.toString()
        validateUnicodeText(text)
        return text
            .replace(Regex("[ \\t\\x0B\\f\\r]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .lines()
            .joinToString("\n") { it.trim() }
            .trim()
    }

    // A single replacement pass never scans its own replacements. Unknown
    // names and malformed nonnumeric references remain literal, as before.
    private val entityReference = Regex("&(?:nbsp|amp|lt|gt|quot|apos|mdash|ndash|hellip|laquo|raquo|#[0-9]+|#[xX][0-9a-fA-F]+);")

    private fun decodeEntities(input: String): String = entityReference.replace(input) { match ->
        val name = match.value.substring(1, match.value.length - 1)
        when (name) {
            "nbsp" -> " "
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            "mdash" -> "—"
            "ndash" -> "–"
            "hellip" -> "..."
            "laquo" -> "«"
            "raquo" -> "»"
            else -> {
                val code = if (name.startsWith("#x", ignoreCase = true)) {
                    name.substring(2).toIntOrNull(16)
                } else {
                    name.substring(1).toIntOrNull()
                } ?: invalid()
                if (code !in 1..0x10FFFF || code in 0xD800..0xDFFF) invalid()
                String(Character.toChars(code))
            }
        }
    }

    private fun validateUnicodeText(text: String) {
        var index = 0
        while (index < text.length) {
            val unit = text[index]
            if (unit == '\u0000') invalid()
            if (Character.isHighSurrogate(unit)) {
                if (index + 1 >= text.length || !Character.isLowSurrogate(text[index + 1])) invalid()
                index += 2
            } else {
                if (Character.isLowSurrogate(unit)) invalid()
                index++
            }
        }
    }
}
