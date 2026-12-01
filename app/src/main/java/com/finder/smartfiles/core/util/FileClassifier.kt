package com.finder.smartfiles.core.util

import com.finder.smartfiles.data.model.FileCategory

/**
 * Automatic file classification: extension + MIME first, then
 * domain keywords (Arabic + English) found in the name or extracted content.
 */
object FileClassifier {

    private val extMap: Map<String, FileCategory> = buildMap {
        listOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "svg", "ico", "tiff", "raw", "dng")
            .forEach { put(it, FileCategory.IMAGE) }
        listOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "3gp", "m4v")
            .forEach { put(it, FileCategory.VIDEO) }
        listOf("mp3", "wav", "flac", "aac", "ogg", "m4a", "wma", "opus", "amr")
            .forEach { put(it, FileCategory.AUDIO) }
        put("pdf", FileCategory.PDF)
        listOf("doc", "docx", "dot", "dotx", "rtf").forEach { put(it, FileCategory.WORD) }
        listOf("xls", "xlsx", "csv", "xlsm").forEach { put(it, FileCategory.EXCEL) }
        listOf("ppt", "pptx", "pps", "ppsx").forEach { put(it, FileCategory.POWERPOINT) }
        listOf("txt", "text", "md", "log", "json", "xml", "html", "htm", "epub")
            .forEach { put(it, FileCategory.TEXT) }
        listOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "apk", "xapk", "iso")
            .forEach { put(it, if (it == "apk" || it == "xapk") FileCategory.APK else FileCategory.ARCHIVE) }
    }

    private val domainKeywords: Map<FileCategory, List<String>> = mapOf(
        FileCategory.MEDICAL to listOf(
            "medical", "clinic", "patient", "hospital", "lab", "laboratory", "xray", "x-ray",
            "prescription", "diagnosis", "report", "scan", "ray", "test result",
            "طبي", "طبية", "مستشفى", "عيادة", "مريض", "مختبر", "تحاليل", "تقرير", "أشعة", "وصفة", "دواء", "شافي"
        ),
        FileCategory.FINANCIAL to listOf(
            "invoice", "receipt", "bank", "salary", "budget", "tax", "payment", "accounting", "finance",
            "فاتورة", "إيصال", "حساب", "بنك", "راتب", "ميزانية", "ضريبة", "دفع", "مالية", "محاسبة"
        ),
        FileCategory.BUSINESS to listOf(
            "contract", "agreement", "proposal", "meeting", "business", "company", "client", "project plan",
            "عقد", "اتفاقية", "عرض", "اجتماع", "شركة", "عمل", "مشروع", "عملاء", "تقرير عمل"
        ),
        FileCategory.EDUCATIONAL to listOf(
            "lecture", "course", "study", "exam", "homework", "curriculum", "education", "tutorial", "lesson",
            "محاضرة", "دورة", "دراسة", "امتحان", "واجب", "منهج", "تعليم", "درس", "شرح", "ملخص"
        ),
        FileCategory.TECHNICAL to listOf(
            "api", "spec", "architecture", "design", "manual", "technical", "software", "database", "schema",
            "توثيق", "تقني", "مواصفات", "تصميم", "دليل", "برمج", "بيانات"
        ),
        FileCategory.PERSONAL to listOf(
            "personal", "passport", "id", "birth", "certificate", "family", "resume", "cv",
            "شخصي", "جواز", "هوية", "ميلاد", "شهادة", "عائلة", "سيرة", "ذاتية"
        )
    )

    private val documentLike = setOf(
        FileCategory.PDF, FileCategory.WORD, FileCategory.EXCEL,
        FileCategory.POWERPOINT, FileCategory.TEXT
    )

    /** Classify by extension/MIME, refined with name/content keywords for documents. */
    fun classify(name: String, mimeType: String, extension: String, content: String? = null): FileCategory {
        val ext = extension.lowercase().removePrefix(".")
        val base = extMap[ext] ?: when {
            mimeType.startsWith("image/") -> FileCategory.IMAGE
            mimeType.startsWith("video/") -> FileCategory.VIDEO
            mimeType.startsWith("audio/") -> FileCategory.AUDIO
            mimeType == "application/pdf" -> FileCategory.PDF
            mimeType == "application/vnd.android.package-archive" -> FileCategory.APK
            mimeType.startsWith("text/") -> FileCategory.TEXT
            else -> FileCategory.OTHER
        }
        if (base !in documentLike) return base

        val haystack = buildString {
            append(name.lowercase())
            append(' ')
            append(TextNormalizer.normalize(name))
            content?.let { append(' ').append(it.take(5000).lowercase()) }
        }
        for ((category, keywords) in domainKeywords) {
            for (keyword in keywords) {
                if (haystack.contains(keyword)) return category
            }
        }
        return base
    }
}
