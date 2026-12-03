package com.facultyconnect.ai.util

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.w3c.dom.Element
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Extracts readable academic text from uploaded PPTX, DOCX, PDF, and plain-text documents
 * cleanly off the main thread for AI RAG chunking and unit quiz generation.
 */
object DocumentTextExtractor {

    const val MAX_EXTRACTED_CHARS = 100_000
    private const val MAX_PDF_PAGES = 25
    private const val MAX_READ_BYTES = 8 * 1024 * 1024
    private const val MAX_ZIP_ENTRIES = 200
    private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 8 * 1024 * 1024

    suspend fun extractFromUri(
        context: Context,
        uri: Uri,
        mimeType: String,
        fileName: String
    ): String = withContext(Dispatchers.IO) {
        runSuspendCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                extractFromStream(stream, mimeType, fileName)
            }
        }.getOrNull().orEmpty()
    }

    fun extractFromStream(
        inputStream: InputStream,
        mimeType: String,
        fileName: String
    ): String {
        val bytes = readBoundedBytes(inputStream) ?: return ""
        if (bytes.isEmpty()) return ""

        val ext = MaterialExportHelper.inferExtension(fileName, mimeType).uppercase()
        val extracted = when {
            ext == "PPTX" || mimeType.contains("presentation", ignoreCase = true) ->
                extractPptxText(bytes)
            ext == "DOCX" || mimeType.contains("wordprocessingml", ignoreCase = true) ->
                extractDocxText(bytes)
            ext == "PDF" || mimeType.equals("application/pdf", ignoreCase = true) ->
                extractPdfText(bytes, fileName)
            mimeType.startsWith("text/", ignoreCase = true) || ext in setOf("TXT", "MD", "CSV") ->
                extractPlainText(bytes)
            else -> ""
        }
        return extracted.trim().take(MAX_EXTRACTED_CHARS)
    }

    internal fun extractPptxText(bytes: ByteArray): String {
        val slideRegex = Regex("^ppt/slides/slide(\\d+)\\.xml$", RegexOption.IGNORE_CASE)
        val slides = mutableListOf<Pair<Int, String>>()
        var remainingBudget = MAX_TOTAL_UNCOMPRESSED_BYTES
        var entryCount = 0

        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (entryCount < MAX_ZIP_ENTRIES && remainingBudget > 0) {
                    val entry = zip.nextEntry ?: break
                    entryCount++
                    val match = slideRegex.matchEntire(entry.name)
                    if (!entry.isDirectory && match != null) {
                        val slideNum = match.groupValues[1].toIntOrNull() ?: Int.MAX_VALUE
                        val xmlBytes = readBoundedBytes(zip, maxBytes = remainingBudget)
                        if (xmlBytes != null && xmlBytes.isNotEmpty()) {
                            remainingBudget -= xmlBytes.size
                            val text = extractXmlRunsByParagraph(
                                xmlBytes,
                                textTagName = "t",
                                paragraphTagName = "p"
                            )
                            if (text.isNotBlank()) {
                                slides += slideNum to "Slide $slideNum:\n$text"
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
        } catch (_: Exception) {
            // Return whatever slides were parsed safely before malformed entry.
        }

        if (slides.isEmpty()) return ""

        return slides
            .sortedBy { it.first }
            .joinToString("\n\n") { it.second }
            .take(MAX_EXTRACTED_CHARS)
    }

    internal fun extractDocxText(bytes: ByteArray): String {
        var documentXml: ByteArray? = null
        var entryCount = 0

        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (entryCount < MAX_ZIP_ENTRIES) {
                    val entry = zip.nextEntry ?: break
                    entryCount++
                    if (!entry.isDirectory && entry.name.equals("word/document.xml", ignoreCase = true)) {
                        documentXml = readBoundedBytes(zip, maxBytes = MAX_TOTAL_UNCOMPRESSED_BYTES)
                        zip.closeEntry()
                        break
                    }
                    zip.closeEntry()
                }
            }
        } catch (_: Exception) {
            return ""
        }

        val xml = documentXml ?: return ""
        return extractXmlRunsByParagraph(xml, textTagName = "t", paragraphTagName = "p")
            .take(MAX_EXTRACTED_CHARS)
    }

    internal fun extractPdfText(bytes: ByteArray, fileName: String): String {
        val rawLatin = String(bytes, Charsets.ISO_8859_1)
        if ("/Encrypt" in rawLatin && !rawLatin.contains("Tj") && !rawLatin.contains("TJ")) {
            return "PDF document \"$fileName\" appears encrypted or password-protected. Paste key lecture notes for full RAG indexing."
        }

        val pageTexts = mutableListOf<String>()
        val streamRegex = Regex("stream\\r?\\n([\\s\\S]*?)\\r?\\nendstream")
        var remainingInflatedBudget = MAX_TOTAL_UNCOMPRESSED_BYTES
        for (match in streamRegex.findAll(rawLatin)) {
            if (pageTexts.size >= MAX_PDF_PAGES || remainingInflatedBudget <= 0) break
            val headerSliceStart = (match.range.first - 220).coerceAtLeast(0)
            val headerContext = rawLatin.substring(headerSliceStart, match.range.first)
            val streamBytes = match.groupValues[1].toByteArray(Charsets.ISO_8859_1)

            val decodedContent = if (headerContext.contains("/FlateDecode", ignoreCase = true)) {
                val inflated = inflateBytesSafely(streamBytes, maxBytes = remainingInflatedBudget)
                if (inflated != null) {
                    remainingInflatedBudget -= inflated.size
                }
                inflated ?: streamBytes
            } else {
                streamBytes
            }

            val contentString = String(decodedContent, Charsets.ISO_8859_1)
            val parsedText = extractPdfOperatorsText(contentString)
            if (parsedText.isNotBlank()) {
                pageTexts += parsedText
            }
        }

        if (pageTexts.isNotEmpty()) {
            return pageTexts
                .take(MAX_PDF_PAGES)
                .mapIndexed { idx, pageText -> "Page ${idx + 1}:\n$pageText" }
                .joinToString("\n\n")
                .take(MAX_EXTRACTED_CHARS)
        }

        val directOperatorFallback = extractPdfOperatorsText(rawLatin)
        if (directOperatorFallback.isNotBlank()) {
            return "Page 1:\n$directOperatorFallback".take(MAX_EXTRACTED_CHARS)
        }

        val asciiRuns = extractPrintableAsciiFallback(rawLatin)
        return if (asciiRuns.isNotBlank()) {
            asciiRuns.take(MAX_EXTRACTED_CHARS)
        } else {
            "Uploaded PDF document \"$fileName\" (${MaterialExportHelper.formatByteSize(bytes.size.toLong())}). Add summary notes if text layer is scanned/image-based."
        }
    }

    private fun extractPlainText(bytes: ByteArray): String {
        return String(bytes, Charsets.UTF_8).take(MAX_EXTRACTED_CHARS)
    }

    private fun extractXmlRunsByParagraph(
        xmlBytes: ByteArray,
        textTagName: String,
        paragraphTagName: String
    ): String {
        val pullParsed = runCatching {
            parseWithXmlPullParser(xmlBytes, textTagName, paragraphTagName)
        }.getOrNull()
        if (!pullParsed.isNullOrBlank()) return pullParsed

        return runCatching {
            parseWithDom(xmlBytes, textTagName, paragraphTagName)
        }.getOrNull().orEmpty()
    }

    private fun parseWithXmlPullParser(
        xmlBytes: ByteArray,
        textTagName: String,
        paragraphTagName: String
    ): String {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

        val paragraphs = mutableListOf<String>()
        val currentParagraph = StringBuilder()
        var inTextElement = false
        var eventType = parser.eventType

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val local = parser.name?.substringAfter(':')
                    when (local) {
                        paragraphTagName -> currentParagraph.setLength(0)
                        textTagName -> inTextElement = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inTextElement) {
                        val txt = parser.text.orEmpty()
                        if (txt.isNotEmpty()) {
                            if (currentParagraph.isNotEmpty() &&
                                !currentParagraph.endsWith(" ") &&
                                !txt.startsWith(" ")
                            ) {
                                currentParagraph.append(' ')
                            }
                            currentParagraph.append(txt)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val local = parser.name?.substringAfter(':')
                    when (local) {
                        textTagName -> inTextElement = false
                        paragraphTagName -> {
                            val line = currentParagraph.toString().trim()
                            if (line.isNotEmpty()) {
                                paragraphs += line
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        return paragraphs.joinToString("\n")
    }

    private fun parseWithDom(
        xmlBytes: ByteArray,
        textTagName: String,
        paragraphTagName: String
    ): String {
        val dbf = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = dbf.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
        val pNodes = doc.getElementsByTagNameNS("*", paragraphTagName)
        val paragraphs = mutableListOf<String>()

        for (i in 0 until pNodes.length) {
            val pEl = pNodes.item(i) as? Element ?: continue
            val tNodes = pEl.getElementsByTagNameNS("*", textTagName)
            val sb = StringBuilder()
            for (j in 0 until tNodes.length) {
                val piece = tNodes.item(j).textContent.orEmpty()
                if (piece.isNotEmpty()) {
                    if (sb.isNotEmpty() && !sb.endsWith(" ") && !piece.startsWith(" ")) {
                        sb.append(' ')
                    }
                    sb.append(piece)
                }
            }
            val line = sb.toString().trim()
            if (line.isNotEmpty()) {
                paragraphs += line
            }
        }
        return paragraphs.joinToString("\n")
    }

    private fun extractPdfOperatorsText(content: String): String {
        if (!content.contains("Tj") && !content.contains("TJ")) return ""
        val lines = mutableListOf<String>()
        val tjRegex = Regex("\\(((?:\\\\.|[^\\\\()])*)\\)\\s*(?:Tj|'|\\\")")
        val tjArrayRegex = Regex("\\[(.*?)\\]\\s*TJ", RegexOption.DOT_MATCHES_ALL)
        val innerLiteralRegex = Regex("\\(((?:\\\\.|[^\\\\()])*)\\)")

        val orderedMatches = mutableListOf<Pair<Int, String>>()
        tjRegex.findAll(content).forEach { match ->
            val decoded = decodePdfLiteral(match.groupValues[1]).trim()
            if (decoded.isNotEmpty()) {
                orderedMatches += match.range.first to decoded
            }
        }
        tjArrayRegex.findAll(content).forEach { match ->
            val combined = innerLiteralRegex.findAll(match.groupValues[1])
                .joinToString("") { decodePdfLiteral(it.groupValues[1]) }
                .trim()
            if (combined.isNotEmpty()) {
                orderedMatches += match.range.first to combined
            }
        }

        orderedMatches
            .sortedBy { it.first }
            .map { it.second }
            .forEach { fragment ->
                lines += fragment
            }

        return lines.joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun decodePdfLiteral(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    'b' -> { sb.append(' '); i += 2 }
                    '(', ')', '\\' -> { sb.append(next); i += 2 }
                    else -> { sb.append(next); i += 2 }
                }
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    private fun extractPrintableAsciiFallback(raw: String): String {
        val wordRegex = Regex("[A-Za-z][A-Za-z0-9 ,.;:()'/-]{18,}")
        val ignoredTokens = listOf("endobj", "endstream", "Type/Page", "FontDescriptor", "MediaBox", "FlateDecode")
        return wordRegex.findAll(raw)
            .map { it.value.trim() }
            .filter { line -> ignoredTokens.none { token -> line.contains(token) } }
            .distinct()
            .take(80)
            .joinToString("\n")
    }

    private fun inflateBytesSafely(
        compressed: ByteArray,
        maxBytes: Int = MAX_READ_BYTES
    ): ByteArray? {
        return try {
            InflaterInputStream(ByteArrayInputStream(compressed)).use { inflater ->
                readBoundedBytes(inflater, maxBytes)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readBoundedBytes(
        stream: InputStream,
        maxBytes: Int = MAX_READ_BYTES
    ): ByteArray? {
        val cap = maxBytes.coerceAtMost(MAX_READ_BYTES).coerceAtLeast(0)
        if (cap == 0) return ByteArray(0)
        return try {
            val buffer = ByteArray(8192)
            val out = ByteArrayOutputStream()
            var total = 0
            while (total < cap) {
                val read = stream.read(buffer)
                if (read <= 0) break
                val toWrite = minOf(read, cap - total)
                out.write(buffer, 0, toWrite)
                total += toWrite
            }
            out.toByteArray()
        } catch (_: Exception) {
            null
        }
    }
}
