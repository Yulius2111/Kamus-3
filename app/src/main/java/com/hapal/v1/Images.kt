package com.hapal.v1
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import java.io.ByteArrayOutputStream

object Images {
    private fun at(b: ByteArray, i: Int, s: String) = i + s.length <= b.size && s.indices.all { b[i + it] == s[it].code.toByte() }
    fun isWebp(b: ByteArray, i: Int = 0) = at(b, i, "RIFF") && at(b, i + 8, "WEBP")
    fun isJpeg(b: ByteArray, i: Int = 0) = i + 1 < b.size && b[i] == 0xFF.toByte() && b[i + 1] == 0xD8.toByte()
    fun ext(b: ByteArray) = if (isWebp(b)) "webp" else if (at(b, 1, "PNG")) "png" else "jpg"

    // yang sudah webp dipakai apa adanya; yang gagal dibaca dikembalikan asli supaya tidak hilang
    @Suppress("DEPRECATION")
    fun toWebp(b: ByteArray): ByteArray {
        if (isWebp(b)) return b
        val bmp = BitmapFactory.decodeByteArray(b, 0, b.size) ?: return b
        val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        val out = ByteArrayOutputStream()
        val ok = bmp.compress(format, 90, out)
        bmp.recycle()
        return if (ok) out.toByteArray() else b
    }
}
