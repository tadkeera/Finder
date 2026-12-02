package com.finder.smartfiles.indexing.extraction

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Xml
import com.googlecode.tesseract.android.TessBaseAPI
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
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
                        if (text.trim().length >= 40 || !input.allowOcr) {
                            text.clipTo(ExtractionLimits.MAX_CONTENT_CHARS)
                        } else {
                            // Likely scanned PDF → OCR first pages (deep scans only).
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
            val text: String = runCatching {
                when (input.extension.lowercase()) {
                    "doc" -> {
                        val extractor = org.apache.poi.hwpf.extractor.WordExtractor(tmp.inputStream())
                        extractor.text
                    }
                    "xls" -> {
                        val wb = org.apache.poi.hssf.usermodel.HSSFWorkbook(tmp.inputStream())
                        val sb = StringBuilder()
                        val fmt = org.apache.poi.ss.usermodel.DataFormatter()
                        for (i in 0 until wb.numberOfSheets) {
                            val sheet = wb.getSheetAt(i)
                            sb.append(sheet.sheetName).append('\n')
                            for (row in sheet) {
                                for (cell in row) {
                                    sb.append(fmt.formatCellValue(cell)).append(' ')
                                }
                            }
                        }
                        sb.toString()
                    }
                    "ppt" -> {
                        val show = org.apache.poi.hslf.usermodel.HSLFSlideShow(tmp.inputStream())
                        val sb = StringBuilder()
                        for (slide in show.slides) {
                            for (group in slide.textParagraphs) {
                                sb.append(org.apache.poi.hslf.usermodel.HSLFTextParagraph.getText(group))
                            }
                            sb.append('\n')
                        }
                        sb.toString()
                    }
                    else -> ""
                }
            }.getOrDefault("")
            text.clipTo(ExtractionLimits.MAX_CONTENT_CHARS)
        }
}

/**
 * On-device OCR via Tesseract 5 (tesseract4android) with Arabic + English models.
 * Traineddata ships inside the APK (assets/tessdata) and is copied to app-private
 * storage on first use. Results are only ever stored in the local index.
 */
class OcrExtractor(private val appContext: Context) : ContentExtractor {
    override val id = "ocr"

    override fun canHandle(input: ExtractionInput): Boolean =
        input.allowOcr &&
            input.mimeType.startsWith("image/") &&
            input.size in 1..ExtractionLimits.MAX_OCR_BYTES

    override suspend fun extract(input: ExtractionInput): ExtractionResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = decodeSampled(input) ?: return@runCatching ExtractionResult.EMPTY
                try {
                    ocrBitmap(bitmap).clipTo(20_000)
                } finally {
                    bitmap.recycle()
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
                                sb.append(ocrBitmap(bmp)).append('\n')
                                bmp.recycle()
                            }
                        }
                        sb.toString()
                    }
                }
            }.getOrDefault("")
        }

    private fun ocrBitmap(bitmap: Bitmap): String {
        val api = TessBaseAPI()
        return try {
            if (!api.init(ensureTessData(), LANGS)) return ""
            api.setImage(bitmap)
            api.getUTF8Text() ?: ""
        } catch (_: Throwable) {
            ""
        } finally {
            runCatching { api.recycle() }
        }
    }

    /** Copy bundled traineddata (Arabic + English) to app storage once. */
    private fun ensureTessData(): String {
        val root = File(appContext.filesDir, "tesseract")
        val tessdata = File(root, "tessdata")
        val needCopy = LANG_LIST.any { !File(tessdata, "$it.traineddata").exists() }
        if (needCopy) {
            tessdata.mkdirs()
            for (lang in LANG_LIST) {
                val target = File(tessdata, "$lang.traineddata")
                if (!target.exists()) {
                    appContext.assets.open("tessdata/$lang.traineddata").use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
        }
        return root.absolutePath
    }

    private fun decodeSampled(input: ExtractionInput): Bitmap? {
        // Bound decoding memory: sample down very large images.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        input.openStream().use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 1600 && bounds.outHeight / (sample * 2) >= 1600) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return input.openStream().use { BitmapFactory.decodeStream(it, null, opts) }
    }

    companion object {
        private const val LANGS = "ara+eng"
        private val LANG_LIST = listOf("ara", "eng")
    }
}

/** Picks the right extractor chain for a file. Handles failures gracefully. */
class ExtractorRegistry(context: Context) {
    private val appContext = context.applicationContext
    private val ocr = OcrExtractor(appContext)
    private val extractors: List<ContentExtractor> = listOf(
        TextExtractor(),
        OoxmlExtractor(),
        PdfExtractor(ocr),
        LegacyOfficeExtractor(),
        ZipIndexExtractor(),
        ocr // images — last so images never shadow document types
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

    fun isDeepParseable(extension: String, mimeType: String): Boolean {
        val probe = ExtractionInput(
            context = appContext, resolver = appContext.contentResolver,
            uri = android.net.Uri.EMPTY, file = null, name = "x.$extension",
            mimeType = mimeType, extension = extension, size = 1
        )
        return extractors.any { it.canHandle(probe) }
    }
}
