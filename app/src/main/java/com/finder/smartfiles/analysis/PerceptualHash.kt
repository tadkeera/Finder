package com.finder.smartfiles.analysis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.content.Context

/**
 * dHash (difference hash) perceptual hashing for similar-image detection.
 * 9x8 grayscale gradient → 64-bit hash; Hamming distance measures similarity.
 */
object PerceptualHash {

    private const val HASH_SIZE = 8

    fun dHash(bitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(bitmap, HASH_SIZE + 1, HASH_SIZE, true)
        var hash = 0L
        for (y in 0 until HASH_SIZE) {
            for (x in 0 until HASH_SIZE) {
                val left = luminance(scaled.getPixel(x, y))
                val right = luminance(scaled.getPixel(x + 1, y))
                hash = hash shl 1
                if (left > right) hash = hash or 1L
            }
        }
        if (scaled != bitmap) scaled.recycle()
        return hash
    }

    fun dHashFromUri(context: Context, uri: Uri): Long? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight)
        }
        val bmp = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return@runCatching null
        try {
            dHash(bmp)
        } finally {
            bmp.recycle()
        }
    }.getOrNull()

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    private fun luminance(argb: Int): Int {
        return (Color.red(argb) * 299 + Color.green(argb) * 587 + Color.blue(argb) * 114) / 1000
    }

    private fun calculateInSampleSize(width: Int, height: Int): Int {
        var sample = 1
        var w = width
        var h = height
        while (w / 2 >= 256 && h / 2 >= 256) {
            w /= 2; h /= 2; sample *= 2
        }
        return sample
    }
}
