package com.finder.smartfiles.core.util

import com.finder.smartfiles.data.model.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class HashUtilsTest {

    @Test
    fun `sha256 matches known vectors`() {
        // SHA-256("abc")
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            HashUtils.sha256(ByteArrayInputStream("abc".toByteArray()))
        )
        // SHA-256("")
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            HashUtils.sha256(ByteArrayInputStream(ByteArray(0)))
        )
    }
}

class FileClassifierTest {

    @Test
    fun `extensions map to base categories`() {
        assertEquals(FileCategory.PDF, FileClassifier.classify("a.pdf", "application/pdf", "pdf"))
        assertEquals(FileCategory.IMAGE, FileClassifier.classify("a.png", "image/png", "png"))
        assertEquals(FileCategory.APK, FileClassifier.classify("game.apk", "application/vnd.android.package-archive", "apk"))
        assertEquals(FileCategory.ARCHIVE, FileClassifier.classify("backup.zip", "application/zip", "zip"))
    }

    @Test
    fun `medical keywords refine document categories`() {
        val cat = FileClassifier.classify(
            "lab calibration report.pdf", "application/pdf", "pdf",
            content = "laboratory equipment calibration"
        )
        assertEquals(FileCategory.MEDICAL, cat)
    }

    @Test
    fun `arabic financial keywords detected`() {
        val cat = FileClassifier.classify(
            "مستند.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx",
            content = "فاتورة البنك لشهر يناير"
        )
        assertEquals(FileCategory.FINANCIAL, cat)
    }

    @Test
    fun `media files ignore document keywords`() {
        val cat = FileClassifier.classify("medical report photo.jpg", "image/jpeg", "jpg")
        assertEquals(FileCategory.IMAGE, cat)
    }

    @Test
    fun `unknown types fall back to other`() {
        assertEquals(FileCategory.OTHER, FileClassifier.classify("x.xyz", "application/octet-stream", "xyz"))
    }
}
