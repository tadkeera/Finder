package com.finder.smartfiles.indexing.extraction

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Xml
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.arabic.ArabicTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.util.PDFBoxResourceLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.util.zip.ZipFile

/**
 * Microsoft OOXML formats (docx / xlsx / pptx) are ZIP+XML packages.
 * We stream the XML parts with XmlPullParser — no heavy POI dependency,
 * memory-safe for large documents.
 */
class OoxmlExtractor : ContentExtractor {
    override val id = "ooxml"

    private val handled = setOf("docx", "xlsx", "pptx")

    override fun canHandle(input: ExtractionInput): Boolean =
        input.extension.lowercase() in handled

    override suspend fun extract(input: ExtractionInput): ExtractionResult =
        withContext(Dispatchers.IO) {
            val tmp = input.asTempFile()
            runCatching {
                ZipFile(tmp).use { zip ->
                    val ext = input.extension.lowercase()
                    val sb = StringBuilder()
                    when (ext) {
                        "docx" -> collectEntries(zip, { it == "word/document.xml" }, setOf("t"), sb)
                        "pptx" -> collectEntries(zip, { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }, setOf("t"), sb)
                        "xlsx" -> {
                            // shared strings + worksheet cell values cover searchable workbook text
                            collectEntries(zip, { it == "xl/sharedStrings.xml" }, setOf("t"), sb)
                            collectEntries(zip, { it.startsWith("xl/worksheets/") && it.endsWith(".xml") }, setOf("v", "t"), sb)
                        }
                    }
                    // Sheet/workbook metadata as fallback content
                    if (sb.isBlank()) collectEntries(zip, { it.endsWith(".xml") }, setOf("t", "v"), sb)
                    sb.toString().clipTo(ExtractionLimits.MAX_CONTENT_CHARS)
                }
            }.getOrDefault(ExtractionResult.EMPTY)
        }

    /** Stream one or more XML entries, appending text of the given element names. */
    private fun collectEntries(zip: ZipFile, select: (String) -> Boolean, tags: Set<String>, out: StringBuilder) {
        for (entry in zip.entries()) {
            if (out.length >= ExtractionLimits.MAX_CONTENT_CHARS) return
            if (entry.isDirectory || !select(entry.name)) continue
            runCatching {
                zip.getInputStream(entry).use { stream ->
                    val parser = Xml.newPullParser()
                    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                    parser.setInput(stream, null)
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT && out.length < ExtractionLimits.MAX_CONTENT_CHARS) {
                        if (event == XmlPullParser.START_TAG && parser.name in tags) {
                            out.append(parser.nextText()).append(' ')
                        }
                        event = parser.next()
                    }
                }
            }
        }
    }
}

/**
 * PDF text extraction via PDFBox-Android.
 * Scanned/image-only PDFs fall back to rendering the first pages and running OCR.
 */
class PdfExtractor(private val ocr: OcrExtractor) : ContentExtractor {
    override val id = "pdf"

    override fun canHandle(input: ExtractionInput): Boolean =
        input.extension.equals("pdf", true) || input.mimeType == "application/pdf"

    override suspend fun extract(input: ExtractionInput): ExtractionResult =
        withContext(Dispatchers.IO) {
            runCatching {
                PDFBoxResourceLoader.init(input.context)
                input.openStream().use { stream ->
                    PDDocument.load(stream).use { doc ->
                        val pages = doc.numberOfPages
                        val stripper = com.tom_roush.pdfbox.text.PDFTextStripper()
                        stripper.startPage = 1
                        stripper.endPage = minOf(pages, 60)
                        val text = stripper.getText(doc)
                        if (text.trim().length >= 40) {
                            text.clipTo(ExtractionLimits.MAX_CONTENT_CHARS)
                        } else {
                            // Likely scanned PDF → OCR first pages.
                            val ocrText = ocr.ocrPdfPages(input, maxPages = 3)
                            (text + "\n" + ocrText).clipTo(ExtractionLimits.MAX_CONTENT_CHARS)
                        }
                    }
                }
            }.getOrDefault(ExtractionResult.EMPTY)
        }
}

/**
 * Legacy binary Office formats (.doc/.xls/.ppt, OLE2) via Apache POI.
 * POI can fail on odd files or missing java.awt pieces at runtime — every failure
 * degrades gracefully to name-only indexing.
 */
class LegacyOfficeExtractor : ContentExtractor {
    override val id = "legacy-office"

    private val handled = setOf("doc", "xls", "ppt")

    override fun canHandle(input: ExtractionInput): Boolean =
        input.extension.lowercase() in handled

    override suspend fun extract(input: ExtractionInput): ExtractionResult =
        withContext(Dispatchers.IO) {
            val tmp = input.asTempFile()
            runCatching {
                when (input.extension.lowercase()) {
                    "doc" -> {
                        org.apache.poi.poifs.filesystem.POIFSFileSystem(tmp.inputStream()).use { fs ->
                            org.apache.poi.hwpf.HWPFDocument(fs).use { doc ->
                                org.apache.poi.hwpf.extractor.WordExtractor(doc).use { it.text }
                            }
                        }
                    }
                    "xls" -> {
                        org.apache.poi.hssf.usermodel.HSSFWorkbook(tmp.inputStream()).use { wb ->
                            val sb = StringBuilder()
                            val fmt = org.apache.poi.ss.usermodel.DataFormatter()
                            for (i in 0 until wb.numberOfSheets) {
                                val sheet = wb.getSheetAt(i)
                                sb.append(sheet.sheetName).append('\n')
                                for (row in sheet) for (cell in row) sb.append(fmt.formatCellValue(cell)).append(' ')
                            }
                            sb.toString()
                        }
                    }
                    "ppt" -> {
                        org.apache.poi.hslf.usermodel.SlideShow(
                            org.apache.poi.hslf.usermodel.HSLFSlideShow(tmp.inputStream())
                        ).use { show ->
                            show.slides.joinToString("\n") { slide ->
                                slide.textRuns.joinToString(" ") { it.text }
                            }
                        }
                    }
                    else -> ""
                }.clipTo(ExtractionLimits.MAX_CONTENT_CHARS)
            }.getOrDefault(ExtractionResult.EMPTY)
        }
}

/**
 * ML Kit OCR — recognizes text inside images (Arabic + Latin models).
 * Results are only ever stored in the local index; never uploaded.
 */
class OcrExtractor(private val appContext: android.content.Context) : ContentExtractor {
    override val id = "ocr"

    override fun canHandle(input: ExtractionInput): Boolean =
        input.mimeType.startsWith("image/") &&
            input.size in 1..ExtractionLimits.MAX_OCR_BYTES

    override suspend fun extract(input: ExtractionInput): ExtractionResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val image = InputImage.fromFilePath(appContext, input.uri)
                val latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                val arabic = TextRecognition.getClient(ArabicTextRecognizerOptions.Builder().build())
                try {
                    val latinText = runCatching { latin.process(image).await().text }.getOrDefault("")
                    val arabicText = runCatching { arabic.process(image).await().text }.getOrDefault("")
                    val merged = (listOf(latinText, arabicText).distinct()
                        .filter { it.isNotBlank() }.joinToString("\n"))
                    merged.clipTo(20_000)
                } finally {
                    latin.close()
                    arabic.close()
                }
            }.getOrDefault(ExtractionResult.EMPTY)
        }

    /** Render PDF pages to bitmaps and OCR them (scanned-PDF fallback). */
    suspend fun ocrPdfPages(input: ExtractionInput, maxPages: Int): String =
        withContext(Dispatchers.IO) {
            runCatching {
                val pfd: ParcelFileDescriptor = if (input.file != null && input.file.canRead()) {
                    ParcelFileDescriptor.open(input.file, ParcelFileDescriptor.MODE_READ_ONLY)
                } else {
                    input.resolver.openFileDescriptor(input.uri, "r") ?: return@runCatching ""
                }
                pfd.use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        val sb = StringBuilder()
                        for (i in 0 until minOf(renderer.pageCount, maxPages)) {
                            renderer.openPage(i).use { page ->
                                val bmp = Bitmap.createBitmap(
                                    (page.width * 1.2f).toInt().coerceAtMost(1800),
                                    (page.height * 1.2f).toInt().coerceAtMost(1800),
                                    Bitmap.Config.ARGB_8888
                                )
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val text = runCatching {
                                    val img = InputImage.fromBitmap(bmp, 0)
                                    val arabic = TextRecognition.getClient(ArabicTextRecognizerOptions.Builder().build())
                                    val latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                                    try {
                                        listOf(
                                            runCatching { latin.process(img).await().text }.getOrDefault(""),
                                            runCatching { arabic.process(img).await().text }.getOrDefault("")
                                        ).distinct().joinToString("\n")
                                    } finally {
                                        latin.close(); arabic.close()
                                    }
                                }.getOrDefault("")
                                sb.append(text).append('\n')
                                bmp.recycle()
                            }
                        }
                        sb.toString()
                    }
                }
            }.getOrDefault("")
        }
}

/** Picks the right extractor chain for a file. Handles failures gracefully. */
class ExtractorRegistry(context: android.content.Context) {
    private val ocr = OcrExtractor(context.applicationContext)
    private val extractors: List<ContentExtractor> = listOf(
        TextExtractor(),
        OoxmlExtractor(),
        PdfExtractor(ocr),
        LegacyOfficeExtractor(),
        ZipIndexExtractor(),
        ocr // images — after documents so images never shadow other types
    )

    /** Documents/OCR extraction; images return empty unless [includeOcr] is set. */
    suspend fun extract(input: ExtractionInput, includeOcr: Boolean = true): ExtractionResult {
        if (input.size <= 0 || input.size > ExtractionLimits.MAX_DEEP_PARSE_BYTES) return ExtractionResult.EMPTY
        val candidates = extractors.filter { it.canHandle(input) && (includeOcr || it.id != "ocr") }
        for (extractor in candidates) {
            val result = runCatching { extractor.extract(input) }
                .getOrDefault(ExtractionResult.EMPTY)
            if (result.text.isNotBlank()) return result
        }
        return ExtractionResult.EMPTY
    }

    fun isDeepParseable(extension: String, mimeType: String): Boolean =
        extractors.any { it.canHandle(fakeInput(extension, mimeType)) }

    private fun fakeInput(ext: String, mime: String) = ExtractionInput(
        context = appContext, resolver = appContext.contentResolver,
        uri = Uri.EMPTY, file = null, name = "x.$ext", mimeType = mime,
        extension = ext, size = 1
    )

    private val appContext = context.applicationContext
}
