package com.finder.smartfiles.indexing.extraction

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import java.io.File

/** Everything an extractor needs to read one file. */
data class ExtractionInput(
    val context: Context,
    val resolver: ContentResolver,
    val uri: Uri,
    val file: File?,
    val name: String,
    val mimeType: String,
    val extension: String,
    val size: Long,
    /** OCR is slow — only allowed during deep scans. */
    val allowOcr: Boolean = true
) {
    fun openStream() = if (file != null && file.canRead()) file.inputStream()
    else resolver.openInputStream(uri) ?: error("Cannot open $uri")

    /** Read at most [maxBytes] from this file (API-safe, no readNBytes). */
    fun readLimited(maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        openStream().use { s ->
            val buf = ByteArray(64 * 1024)
            var total = 0
            while (total < maxBytes) {
                val read = s.read(buf, 0, minOf(buf.size, maxBytes - total))
                if (read < 0) break
                out.write(buf, 0, read)
                total += read
            }
        }
        return out.toByteArray()
    }

    /** Materialize to a local temp file (needed for zip/OLE parsers). */
    fun asTempFile(): File {
        if (file != null && file.canRead()) return file
        val tmp = File.createTempFile("finder_extract", ".$extension", context.cacheDir)
        resolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Cannot open $uri" }
            tmp.outputStream().use { output -> input.copyTo(output) }
        }
        tmp.deleteOnExit()
        return tmp
    }
}

data class ExtractionResult(val text: String, val truncated: Boolean) {
    companion object {
        val EMPTY = ExtractionResult("", truncated = false)
    }
}

/** Pluggable content extraction engine (PDF / Office / text / archive / OCR). */
interface ContentExtractor {
    val id: String
    fun canHandle(input: ExtractionInput): Boolean
    suspend fun extract(input: ExtractionInput): ExtractionResult
}

object ExtractionLimits {
    /** Skip deep parsing for very large files (still name-indexed). */
    const val MAX_DEEP_PARSE_BYTES = 30L * 1024 * 1024
    /** Cap of stored characters per document. */
    const val MAX_CONTENT_CHARS = 200_000
    /** OCR only reasonably sized images. */
    const val MAX_OCR_BYTES = 10L * 1024 * 1024
}

internal fun String.clipTo(limit: Int): ExtractionResult =
    if (length <= limit) ExtractionResult(this, false)
    else ExtractionResult(substring(0, limit), true)

/** Plain-text-ish formats (+ crude RTF stripping). */
class TextExtractor : ContentExtractor {
    override val id = "text"

    private val textExts = setOf(
        "txt", "text", "md", "markdown", "csv", "tsv", "json", "xml", "html", "htm",
        "log", "srt", "vtt", "yaml", "yml", "ini", "cfg", "conf", "properties",
        "java", "kt", "py", "js", "ts", "c", "cpp", "h", "sh", "bat", "sql", "rtf"
    )

    override fun canHandle(input: ExtractionInput): Boolean =
        input.mimeType.startsWith("text/") ||
            input.extension.lowercase() in textExts ||
            input.mimeType in setOf("application/json", "application/xml", "application/xhtml+xml")

    override suspend fun extract(input: ExtractionInput): ExtractionResult {
        val bytes = input.readLimited(minOf(input.size, 2_000_000L).toInt().coerceAtLeast(1024))
        val raw = try {
            String(bytes, Charsets.UTF_8)
        } catch (_: Exception) {
            String(bytes, Charsets.ISO_8859_1)
        }
        val text = if (input.extension.equals("rtf", true)) stripRtf(raw) else raw
        return text.clipTo(ExtractionLimits.MAX_CONTENT_CHARS)
    }

    private fun stripRtf(rtf: String): String =
        rtf.replace(Regex("\\\\'([0-9a-fA-F]{2})")) { m -> String(byteArrayOf(m.groupValues[1].toInt(16).toByte()), Charsets.ISO_8859_1) }
            .replace(Regex("\\\\[a-z]+-?\\d* ?"), " ")
            .replace(Regex("[{}]"), " ")
}

/** Indexes filenames inside ZIP archives without extracting them to storage. */
class ZipIndexExtractor : ContentExtractor {
    override val id = "zip-index"

    override fun canHandle(input: ExtractionInput): Boolean =
        input.extension.equals("zip", true) || input.mimeType == "application/zip"

    override suspend fun extract(input: ExtractionInput): ExtractionResult {
        val tmp = input.asTempFile()
        return runCatching {
            java.util.zip.ZipFile(tmp).use { zip ->
                val names = zip.entries().asSequence().take(2000).joinToString("\n") { it.name }
                names.clipTo(ExtractionLimits.MAX_CONTENT_CHARS)
            }
        }.getOrDefault(ExtractionResult.EMPTY)
    }
}
