package com.facultyconnect.ai.util

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates standards-compliant binary PDF (%PDF-1.4), PPTX (OOXML Presentation),
 * and DOCX (OOXML Document) files from lecture notes so downloaded demo materials
 * open cleanly in external Android viewers without corruption errors.
 */
object DocumentBinaryGenerator {

    fun generateBytesForMaterial(
        fileExtension: String,
        title: String,
        subtitle: String,
        bodyText: String
    ): ByteArray {
        return when (fileExtension.uppercase()) {
            "PDF" -> generatePdfBytes(title, subtitle, bodyText)
            "PPTX", "PPT" -> generatePptxBytes(title, subtitle, bodyText)
            "DOCX", "DOC" -> generateDocxBytes(title, subtitle, bodyText)
            else -> buildString {
                appendLine(title)
                appendLine(subtitle)
                appendLine()
                append(bodyText)
            }.toByteArray(Charsets.UTF_8)
        }
    }

    fun generatePdfBytes(
        title: String,
        subtitle: String,
        bodyText: String
    ): ByteArray {
        val wrappedLines = buildList {
            addAll(wrapText(title, 70))
            addAll(wrapText(subtitle, 80))
            add("")
            bodyText.lines().forEach { line ->
                if (line.isBlank()) add("") else addAll(wrapText(line, 82))
            }
        }
        val linesPerPage = 38
        val pageChunks = wrappedLines.chunked(linesPerPage).ifEmpty { listOf(listOf(title)) }

        // Object layout:
        // 1: Catalog
        // 2: Pages
        // 3: Font (/Helvetica)
        // For each page i (0 until pageCount):
        //   4 + i*2     : Page object
        //   4 + i*2 + 1 : Content stream object
        val pageCount = pageChunks.size
        val firstPageObjId = 4
        val pageObjIds = (0 until pageCount).map { firstPageObjId + it * 2 }

        val objects = mutableListOf<Pair<Int, ByteArray>>()
        objects += 1 to "<< /Type /Catalog /Pages 2 0 R >>".toByteArray(Charsets.US_ASCII)
        val kids = pageObjIds.joinToString(" ") { "$it 0 R" }
        objects += 2 to "<< /Type /Pages /Kids [$kids] /Count $pageCount >>".toByteArray(Charsets.US_ASCII)
        objects += 3 to "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>".toByteArray(Charsets.US_ASCII)

        pageChunks.forEachIndexed { pageIndex, lines ->
            val pageObjId = firstPageObjId + pageIndex * 2
            val contentObjId = pageObjId + 1
            val streamContent = buildString {
                append("BT\n")
                append("/F1 11 Tf\n")
                append("16 TL\n")
                append("50 745 Td\n")
                lines.forEachIndexed { idx, line ->
                    val safe = escapePdfText(line)
                    if (idx == 0) {
                        append("($safe) Tj\n")
                    } else {
                        append("T* ($safe) Tj\n")
                    }
                }
                append("ET\n")
            }
            val streamBytes = streamContent.toByteArray(Charsets.ISO_8859_1)
            objects += pageObjId to (
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] " +
                    "/Contents $contentObjId 0 R /Resources << /Font << /F1 3 0 R >> >> >>"
                ).toByteArray(Charsets.US_ASCII)
            val contentHeader = "<< /Length ${streamBytes.size} >>\nstream\n".toByteArray(Charsets.US_ASCII)
            val contentFooter = "\nendstream".toByteArray(Charsets.US_ASCII)
            objects += contentObjId to (contentHeader + streamBytes + contentFooter)
        }

        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n".toByteArray(Charsets.US_ASCII))

        val offsets = LinkedHashMap<Int, Int>()
        for ((objId, bodyBytes) in objects) {
            offsets[objId] = out.size()
            out.write("$objId 0 obj\n".toByteArray(Charsets.US_ASCII))
            out.write(bodyBytes)
            out.write("\nendobj\n".toByteArray(Charsets.US_ASCII))
        }

        val xrefOffset = out.size()
        val totalObjCount = objects.size + 1
        out.write("xref\n".toByteArray(Charsets.US_ASCII))
        out.write("0 $totalObjCount\n".toByteArray(Charsets.US_ASCII))
        out.write("0000000000 65535 f \n".toByteArray(Charsets.US_ASCII))
        for ((objId, _) in objects) {
            val offsetStr = offsets[objId].toString().padStart(10, '0')
            out.write("$offsetStr 00000 n \n".toByteArray(Charsets.US_ASCII))
        }
        out.write(
            "trailer\n<< /Size $totalObjCount /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n"
                .toByteArray(Charsets.US_ASCII)
        )
        return out.toByteArray()
    }

    fun generatePptxBytes(
        title: String,
        subtitle: String,
        bodyText: String
    ): ByteArray {
        val bodyParagraphs = bodyText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(title) }
        val slideGroups = bodyParagraphs.chunked(6)
        val totalSlides = 1 + slideGroups.size

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            writeZipEntry(zip, "[Content_Types].xml", buildPptxContentTypes(totalSlides))
            writeZipEntry(zip, "_rels/.rels", ROOT_RELS_PPTX)
            writeZipEntry(zip, "ppt/presentation.xml", buildPresentationXml(totalSlides))
            writeZipEntry(zip, "ppt/_rels/presentation.xml.rels", buildPresentationRels(totalSlides))
            writeZipEntry(zip, "ppt/theme/theme1.xml", THEME_XML)
            writeZipEntry(zip, "ppt/slideMasters/slideMaster1.xml", SLIDE_MASTER_XML)
            writeZipEntry(zip, "ppt/slideMasters/_rels/slideMaster1.xml.rels", SLIDE_MASTER_RELS)
            writeZipEntry(zip, "ppt/slideLayouts/slideLayout1.xml", SLIDE_LAYOUT_XML)
            writeZipEntry(zip, "ppt/slideLayouts/_rels/slideLayout1.xml.rels", SLIDE_LAYOUT_RELS)

            // Slide 1: Title Slide
            writeZipEntry(
                zip,
                "ppt/slides/slide1.xml",
                buildSlideXml(heading = title, bullets = listOf(subtitle, "FacultyConnect AI Study Material"))
            )
            writeZipEntry(zip, "ppt/slides/_rels/slide1.xml.rels", SLIDE_RELS_XML)

            // Subsequent Slides: Content Bullets
            slideGroups.forEachIndexed { idx, lines ->
                val slideNumber = idx + 2
                writeZipEntry(
                    zip,
                    "ppt/slides/slide$slideNumber.xml",
                    buildSlideXml(heading = "$title (${idx + 1}/${slideGroups.size})", bullets = lines)
                )
                writeZipEntry(zip, "ppt/slides/_rels/slide$slideNumber.xml.rels", SLIDE_RELS_XML)
            }
        }
        return baos.toByteArray()
    }

    fun generateDocxBytes(
        title: String,
        subtitle: String,
        bodyText: String
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            writeZipEntry(zip, "[Content_Types].xml", DOCX_CONTENT_TYPES)
            writeZipEntry(zip, "_rels/.rels", DOCX_ROOT_RELS)
            writeZipEntry(zip, "word/document.xml", buildDocxDocumentXml(title, subtitle, bodyText))
        }
        return baos.toByteArray()
    }

    private fun writeZipEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun wrapText(text: String, maxChars: Int): List<String> {
        val sanitized = text.replace("\t", "    ").trim()
        if (sanitized.length <= maxChars) return listOf(sanitized)
        val result = mutableListOf<String>()
        var remaining = sanitized
        while (remaining.length > maxChars) {
            val splitAt = remaining.lastIndexOf(' ', maxChars).takeIf { it > 0 } ?: maxChars
            result += remaining.substring(0, splitAt).trimEnd()
            remaining = remaining.substring(splitAt).trimStart()
        }
        if (remaining.isNotEmpty()) result += remaining
        return result
    }

    private fun escapePdfText(input: String): String {
        return buildString {
            for (ch in input) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '(' -> append("\\(")
                    ')' -> append("\\)")
                    '•' -> append('*')
                    '—', '–' -> append('-')
                    '’', '‘' -> append('\'')
                    '“', '”' -> append('"')
                    '…' -> append("...")
                    '×' -> append('x')
                    '÷' -> append('/')
                    '≤' -> append("<=")
                    '≥' -> append(">=")
                    '≠' -> append("!=")
                    '≈' -> append('~')
                    '→' -> append("->")
                    '←' -> append("<-")
                    '°' -> append(" deg")
                    '\u00A0' -> append(' ')
                    else -> if (ch.code in 32..126) append(ch) else append(' ')
                }
            }
        }
    }

    private fun escapeXml(input: String): String {
        return buildString {
            for (ch in input) {
                val code = ch.code
                val isValidXmlChar = code == 0x09 || code == 0x0A || code == 0x0D ||
                    (code in 0x20..0xD7FF) || (code in 0xE000..0xFFFD)
                if (!isValidXmlChar) continue
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    else -> append(ch)
                }
            }
        }
    }

    private fun buildPptxContentTypes(slideCount: Int): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        appendLine("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        appendLine("""  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        appendLine("""  <Default Extension="xml" ContentType="application/xml"/>""")
        appendLine("""  <Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>""")
        appendLine("""  <Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>""")
        appendLine("""  <Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>""")
        appendLine("""  <Override PartName="/ppt/theme/theme1.xml" ContentType="application/vnd.openxmlformats-officedocument.theme+xml"/>""")
        for (i in 1..slideCount) {
            appendLine("""  <Override PartName="/ppt/slides/slide$i.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>""")
        }
        append("""</Types>""")
    }

    private fun buildPresentationXml(slideCount: Int): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        appendLine("""<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">""")
        appendLine("""  <p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst>""")
        appendLine("""  <p:sldIdLst>""")
        for (i in 1..slideCount) {
            val sldId = 255 + i
            val rId = "rId${i + 1}"
            appendLine("""    <p:sldId id="$sldId" r:id="$rId"/>""")
        }
        appendLine("""  </p:sldIdLst>""")
        appendLine("""  <p:sldSz cx="9144000" cy="6858000" type="screen4x3"/>""")
        appendLine("""  <p:notesSz cx="6858000" cy="9144000"/>""")
        append("""</p:presentation>""")
    }

    private fun buildPresentationRels(slideCount: Int): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        appendLine("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        appendLine("""  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="slideMasters/slideMaster1.xml"/>""")
        for (i in 1..slideCount) {
            val rId = "rId${i + 1}"
            appendLine("""  <Relationship Id="$rId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide$i.xml"/>""")
        }
        appendLine("""  <Relationship Id="rId${slideCount + 2}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="theme/theme1.xml"/>""")
        append("""</Relationships>""")
    }

    private fun buildSlideXml(heading: String, bullets: List<String>): String = buildString {
        val safeHeading = escapeXml(heading)
        val paragraphsXml = bullets.joinToString("\n") { line ->
            """        <a:p><a:r><a:rPr lang="en-US" sz="1800"/><a:t>${escapeXml(line)}</a:t></a:r></a:p>"""
        }
        append(
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld>
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>
      <p:sp>
        <p:nvSpPr><p:cNvPr id="2" name="Title 1"/><p:cNvSpPr><a:spLocks noGrp="1"/></p:cNvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr>
        <p:spPr><a:xfrm><a:off x="457200" y="365760"/><a:ext cx="8229600" cy="1143000"/></a:xfrm></p:spPr>
        <p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr lang="en-US" sz="2800" b="1"/><a:t>$safeHeading</a:t></a:r></a:p></p:txBody>
      </p:sp>
      <p:sp>
        <p:nvSpPr><p:cNvPr id="3" name="Content 2"/><p:cNvSpPr><a:spLocks noGrp="1"/></p:cNvSpPr><p:nvPr><p:ph idx="1"/></p:nvPr></p:nvSpPr>
        <p:spPr><a:xfrm><a:off x="457200" y="1600200"/><a:ext cx="8229600" cy="4572000"/></a:xfrm></p:spPr>
        <p:txBody><a:bodyPr/><a:lstStyle/>
$paragraphsXml
        </p:txBody>
      </p:sp>
    </p:spTree>
  </p:cSld>
  <p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr>
</p:sld>"""
        )
    }

    private fun buildDocxDocumentXml(title: String, subtitle: String, bodyText: String): String {
        val lines = listOf(title, subtitle, "") + bodyText.lines()
        val bodyXml = lines.joinToString("\n") { line ->
            """    <w:p><w:r><w:t xml:space="preserve">${escapeXml(line)}</w:t></w:r></w:p>"""
        }
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
$bodyXml
  </w:body>
</w:document>"""
    }

    private const val ROOT_RELS_PPTX = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>"""

    private const val SLIDE_MASTER_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldMaster xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld><p:bg><p:bgRef idx="1001"><a:schemeClr val="bg1"/></p:bgRef></p:bg><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr></p:spTree></p:cSld>
  <p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>
  <p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst>
</p:sldMaster>"""

    private const val SLIDE_MASTER_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="../theme/theme1.xml"/>
</Relationships>"""

    private const val SLIDE_LAYOUT_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldLayout xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" type="titleAndBody" preserve="1">
  <p:cSld name="Title and Content"><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr></p:spTree></p:cSld>
  <p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr>
</p:sldLayout>"""

    private const val SLIDE_LAYOUT_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/>
</Relationships>"""

    private const val SLIDE_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
</Relationships>"""

    private const val THEME_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="FacultyConnect Theme">
  <a:themeElements>
    <a:clrScheme name="Academic">
      <a:dk1><a:srgbClr val="1E293B"/></a:dk1>
      <a:lt1><a:srgbClr val="FFFFFF"/></a:lt1>
      <a:dk2><a:srgbClr val="334155"/></a:dk2>
      <a:lt2><a:srgbClr val="F8FAFC"/></a:lt2>
      <a:accent1><a:srgbClr val="1E40AF"/></a:accent1>
      <a:accent2><a:srgbClr val="0F766E"/></a:accent2>
      <a:accent3><a:srgbClr val="B45309"/></a:accent3>
      <a:accent4><a:srgbClr val="7C3AED"/></a:accent4>
      <a:accent5><a:srgbClr val="16A34A"/></a:accent5>
      <a:accent6><a:srgbClr val="EA580C"/></a:accent6>
      <a:hlink><a:srgbClr val="1D4ED8"/></a:hlink>
      <a:folHlink><a:srgbClr val="6D28D9"/></a:folHlink>
    </a:clrScheme>
    <a:fontScheme name="Standard">
      <a:majorFont><a:latin typeface="Calibri"/><a:ea typeface=""/><a:cs typeface=""/></a:majorFont>
      <a:minorFont><a:latin typeface="Calibri"/><a:ea typeface=""/><a:cs typeface=""/></a:minorFont>
    </a:fontScheme>
    <a:fmtScheme name="Standard">
      <a:fillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill><a:solidFill><a:schemeClr val="phClr"/></a:solidFill><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:fillStyleLst>
      <a:lnStyleLst><a:ln w="9525"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:ln><a:ln w="9525"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:ln><a:ln w="9525"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:ln></a:lnStyleLst>
      <a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>
      <a:bgFillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill><a:solidFill><a:schemeClr val="phClr"/></a:solidFill><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:bgFillStyleLst>
    </a:fmtScheme>
  </a:themeElements>
</a:theme>"""

    private const val DOCX_CONTENT_TYPES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

    private const val DOCX_ROOT_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""
}
