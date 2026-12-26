package io.github.namanwtf.kaon.keyboard.stickers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Makes a picture the user picked (the system photo picker: no storage permission) one of their own stickers: decoded at a
 * small size, turned upright, scaled to fit [SIDE] pixels and written as a new WebP in `files/stickers/own/`. Only the pixels
 * are kept: not the original, its name, its place or its metadata (where and when a photo was taken). Call off the main thread.
 */
object StickerImport {
    const val SIDE = 512
    const val MAX_OWN = 200
    private const val MAX_PIXELS = 50_000_000L

    enum class Result { ADDED, UNREADABLE, FULL }

    /** [open] gives a fresh stream of the picture each time (it is read for its size, its rotation and its pixels). */
    fun add(open: () -> InputStream, filesDir: File): Result {
        val dir = StickerFiles.own(filesDir)
        if (StickerFiles.ownFiles(filesDir).size >= MAX_OWN) return Result.FULL
        var tmp: File? = null
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open().use { BitmapFactory.decodeStream(it, null, bounds) }
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0 || w.toLong() * h > MAX_PIXELS) return Result.UNREADABLE
            var sample = 1
            while (maxOf(w, h) / (sample * 2) >= SIDE) sample *= 2
            var bmp = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
                ?: return Result.UNREADABLE
            val degrees = try {
                when (open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } catch (_: Exception) {
                0f
            }
            val scale = minOf(1f, SIDE.toFloat() / maxOf(bmp.width, bmp.height))
            if (degrees != 0f || scale < 1f) {
                val m = Matrix().apply { postScale(scale, scale); postRotate(degrees) }
                val turned = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                if (turned !== bmp) bmp.recycle()
                bmp = turned
            }
            if (!dir.isDirectory && !dir.mkdirs()) return Result.UNREADABLE
            val name = "%013x-%04x".format(System.currentTimeMillis(), (Math.random() * 0x10000).toInt()) + ".webp"
            val out = File(dir, name)
            val t = File(dir, "$name.tmp")
            tmp = t
            @Suppress("DEPRECATION")
            val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
            val written = t.outputStream().use { bmp.compress(format, QUALITY, it) }
            bmp.recycle()
            if (!written || !t.renameTo(out)) return Result.UNREADABLE
            return Result.ADDED
        } catch (_: IOException) {
            return Result.UNREADABLE
        } catch (_: OutOfMemoryError) {
            return Result.UNREADABLE
        } catch (_: RuntimeException) {
            return Result.UNREADABLE // a picture the decoder or the picker's provider refuses
        } finally {
            tmp?.delete()
        }
    }

    /** Deletes one of the user's own stickers ([file] must be in their folder; anything else is left alone). */
    fun remove(file: File, filesDir: File): Boolean =
        file.parentFile?.canonicalPath == StickerFiles.own(filesDir).canonicalPath && StickerFiles.NAME.matches(file.name) && file.delete()

    private const val QUALITY = 85
}
