package com.rojinyol.erisim

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.Inflater
import java.util.zip.ZipInputStream

object DocumentTextExtractor {

    data class ExtractResult(
        val ok: Boolean,
        val fileName: String,
        val fileType: String,
        val text: String,
        val error: String = ""
    )

    fun extractFromUri(resolver: ContentResolver, uri: Uri): ExtractResult {
        val fileName = resolveFileName(resolver, uri)
        val lower = fileName.lowercase(Locale.US)
        val mime = (resolver.getType(uri) ?: "").lowercase(Locale.US)

        return try {
            val bytes = resolver.openInputStream(uri)?.use { readAllBytes(it, 12 * 1024 * 1024) }
                ?: return ExtractResult(false, fileName, "unknown", "", "Dosya açılamadı.")

            when {
                lower.endsWith(".docx") || mime.contains("wordprocessingml") -> {
                    val txt = extractDocx(bytes)
                    if (txt.isBlank()) {
                        ExtractResult(false, fileName, "docx", "", "Word belgesinden metin çıkarılamadı.")
                    } else {
                        ExtractResult(true, fileName, "docx", txt)
                    }
                }
                lower.endsWith(".pdf") || mime.contains("pdf") -> {
                    val txt = extractPdf(bytes)
                    if (txt.isBlank()) {
                        ExtractResult(
                            false,
                            fileName,
                            "pdf",
                            "",
                            "Bu PDF dosyasından metin okunamadı (taranmış görsel/fotoğraf PDF olabilir). Metin tabanlı PDF, Word (.docx) veya .txt kullanabilirsiniz."
                        )
                    } else {
                        ExtractResult(true, fileName, "pdf", txt)
                    }
                }
                else -> {
                    val txt = String(bytes, Charsets.UTF_8).trim()
                    if (txt.isBlank()) {
                        ExtractResult(false, fileName, "txt", "", "Dosya içeriği boş.")
                    } else {
                        ExtractResult(true, fileName, "txt", txt)
                    }
                }
            }
        } catch (e: Exception) {
            ExtractResult(false, fileName, "error", "", "Dosya okuma hatası: ${e.message}")
        }
    }

    private fun resolveFileName(resolver: ContentResolver, uri: Uri): String {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx) ?: "belge"
            }
        }
        return uri.lastPathSegment ?: "belge"
    }

    private fun readAllBytes(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) throw IllegalStateException("Dosya 12 MB sınırını aşıyor.")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun extractDocx(bytes: ByteArray): String {
        val sb = StringBuilder()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    val xmlBytes = readAllBytes(zis, 8 * 1024 * 1024)
                    val factory = XmlPullParserFactory.newInstance()
                    val parser = factory.newPullParser()
                    parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
                    var event = parser.eventType
                    var inText = false
                    while (event != XmlPullParser.END_DOCUMENT) {
                        when (event) {
                            XmlPullParser.START_TAG -> {
                                val name = parser.name ?: ""
                                if (name == "w:t" || name == "t") inText = true
                                else if (name == "w:tab" || name == "tab") sb.append(" ")
                                else if (name == "w:br" || name == "br") sb.append("\n")
                            }
                            XmlPullParser.TEXT -> {
                                if (inText) sb.append(parser.text)
                            }
                            XmlPullParser.END_TAG -> {
                                val name = parser.name ?: ""
                                if (name == "w:t" || name == "t") inText = false
                                else if (name == "w:p" || name == "p") sb.append("\n\n")
                            }
                        }
                        event = parser.next()
                    }
                    break
                }
                entry = zis.nextEntry
            }
        }
        return normalizeText(sb.toString())
    }

    fun extractPdf(bytes: ByteArray): String {
        val latin = String(bytes, Charsets.ISO_8859_1)
        val streams = mutableListOf<String>()
        val cmap = mutableMapOf<Int, String>()

        val streamRegex = Regex("<<(.*?)>>\\s*stream\\r?\\n", setOf(RegexOption.DOT_MATCHES_ALL))
        var pos = 0
        while (pos < latin.length) {
            val m = streamRegex.find(latin, pos) ?: break
            val dict = m.groupValues[1]
            val startIdx = m.range.last + 1
            val endIdx = latin.indexOf("endstream", startIdx)
            if (endIdx < 0) break
            pos = endIdx + 9

            var rawSlice = bytes.copyOfRange(startIdx, endIdx)
            // Trim trailing CR/LF before endstream
            var endTrim = rawSlice.size
            while (endTrim > 0 && (rawSlice[endTrim - 1] == '\n'.code.toByte() || rawSlice[endTrim - 1] == '\r'.code.toByte())) {
                endTrim--
            }
            if (endTrim != rawSlice.size) rawSlice = rawSlice.copyOfRange(0, endTrim)

            val decodedBytes = if (dict.contains("/FlateDecode")) {
                inflateSafely(rawSlice)
            } else {
                rawSlice
            }
            if (decodedBytes.isEmpty()) continue

            val textStream = String(decodedBytes, Charsets.ISO_8859_1)
            if (textStream.contains("beginbfchar") || textStream.contains("beginbfrange")) {
                parseToUnicodeCMap(textStream, cmap)
            } else if (textStream.contains("BT") && (textStream.contains("Tj") || textStream.contains("TJ"))) {
                streams.add(textStream)
            }
        }

        // Eger stream regex yakalamadiysa dogrudan BT..ET bloklarini tara
        if (streams.isEmpty() && latin.contains("BT")) {
            streams.add(latin)
        }

        val out = StringBuilder()
        for (st in streams) {
            val extracted = extractTextOperators(st, cmap)
            if (extracted.isNotBlank()) {
                out.append(extracted).append("\n\n")
            }
        }
        return normalizeText(out.toString())
    }

    private fun inflateSafely(data: ByteArray): ByteArray {
        val inflater = Inflater()
        return try {
            inflater.setInput(data)
            val baos = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    baos.write(buf, 0, count)
                }
            }
            baos.toByteArray()
        } catch (_: Exception) {
            ByteArray(0)
        } finally {
            inflater.end()
        }
    }

    private fun parseToUnicodeCMap(cmapText: String, cmap: MutableMap<Int, String>) {
        val bfCharRegex = Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>")
        val secChar = Regex("beginbfchar(.*?)endbfchar", RegexOption.DOT_MATCHES_ALL)
        for (sec in secChar.findAll(cmapText)) {
            for (m in bfCharRegex.findAll(sec.groupValues[1])) {
                val code = m.groupValues[1].toIntOrNull(16) ?: continue
                cmap[code] = hexToUtf16(m.groupValues[2])
            }
        }
        val bfRangeRegex = Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>")
        val secRange = Regex("beginbfrange(.*?)endbfrange", RegexOption.DOT_MATCHES_ALL)
        for (sec in secRange.findAll(cmapText)) {
            for (m in bfRangeRegex.findAll(sec.groupValues[1])) {
                val s = m.groupValues[1].toIntOrNull(16) ?: continue
                val e = m.groupValues[2].toIntOrNull(16) ?: continue
                var dst = m.groupValues[3].toIntOrNull(16) ?: continue
                for (code in s..e.coerceAtMost(s + 256)) {
                    cmap[code] = String(Character.toChars(dst))
                    dst++
                }
            }
        }
    }

    private fun hexToUtf16(hex: String): String {
        val clean = if (hex.length % 2 == 1) "0$hex" else hex
        val bytes = ByteArray(clean.length / 2)
        for (i in bytes.indices) {
            bytes[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return if (bytes.size >= 2) String(bytes, Charsets.UTF_16BE) else String(bytes, Charsets.ISO_8859_1)
    }

    private fun extractTextOperators(stream: String, cmap: Map<Int, String>): String {
        val sb = StringBuilder()
        var i = 0
        val len = stream.length
        while (i < len) {
            val ch = stream[i]
            if (ch == '(') {
                val (lit, nextIdx) = readLiteralString(stream, i)
                i = nextIdx
                // Check if followed by Tj, ', ", or inside TJ
                val tail = stream.substring(i, (i + 12).coerceAtMost(len)).trimStart()
                if (tail.startsWith("Tj") || tail.startsWith("'") || tail.startsWith("\"") || tail.startsWith("]")) {
                    sb.append(decodePdfString(lit))
                } else {
                    sb.append(decodePdfString(lit))
                }
            } else if (ch == '<' && i + 1 < len && stream[i + 1] != '<') {
                val close = stream.indexOf('>', i + 1)
                if (close > i) {
                    val hex = stream.substring(i + 1, close).replace(Regex("\\s+"), "")
                    if (hex.matches(Regex("[0-9A-Fa-f]+"))) {
                        sb.append(decodeHexWithCMap(hex, cmap))
                    }
                    i = close + 1
                    continue
                }
                i++
            } else if (ch == 'T' && i + 1 < len && (stream[i + 1] == 'D' || stream[i + 1] == 'd' || stream[i + 1] == '*')) {
                sb.append("\n")
                i += 2
            } else if (ch == 'E' && i + 1 < len && stream[i + 1] == 'T') {
                sb.append("\n")
                i += 2
            } else {
                i++
            }
        }
        return sb.toString()
    }

    private fun readLiteralString(s: String, start: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var depth = 0
        var i = start
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                val n = s[i + 1]
                when (n) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    '(', ')', '\\' -> sb.append(n)
                    in '0'..'7' -> {
                        var oct = ""
                        var k = i + 1
                        while (k < s.length && k < i + 4 && s[k] in '0'..'7') {
                            oct += s[k]; k++
                        }
                        sb.append(oct.toInt(8).toChar())
                        i = k
                        continue
                    }
                    else -> sb.append(n)
                }
                i += 2
                continue
            }
            if (c == '(') {
                if (depth > 0) sb.append(c)
                depth++
            } else if (c == ')') {
                depth--
                if (depth <= 0) return Pair(sb.toString(), i + 1)
                sb.append(c)
            } else {
                sb.append(c)
            }
            i++
        }
        return Pair(sb.toString(), i)
    }

    private fun decodePdfString(raw: String): String {
        val bytes = raw.toByteArray(Charsets.ISO_8859_1)
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        return try {
            String(bytes, Charset.forName("windows-1254"))
        } catch (_: Exception) {
            raw
        }
    }

    private fun decodeHexWithCMap(hex: String, cmap: Map<Int, String>): String {
        if (cmap.isEmpty()) {
            val clean = if (hex.length % 2 == 1) "${hex}0" else hex
            val bytes = ByteArray(clean.length / 2)
            for (i in bytes.indices) bytes[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            return String(bytes, Charsets.ISO_8859_1)
        }
        val sb = StringBuilder()
        val step = if (hex.length % 4 == 0 && cmap.keys.any { it > 255 }) 4 else 2
        var i = 0
        while (i + step <= hex.length) {
            val code = hex.substring(i, i + step).toIntOrNull(16) ?: 0
            sb.append(cmap[code] ?: if (code in 32..126) code.toChar().toString() else " ")
            i += step
        }
        return sb.toString()
    }

    private fun normalizeText(raw: String): String {
        return raw
            .replace("\r\n", "\n")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }
}
