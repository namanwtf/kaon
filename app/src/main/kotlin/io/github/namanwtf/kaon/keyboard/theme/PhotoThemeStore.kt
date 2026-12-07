package io.github.namanwtf.kaon.keyboard.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/**
 * The user's own photo for the keyboard's background, kept private: it is chosen with the system photo picker (no storage
 * permission), processed once ([PhotoProcessing]) and a small copy is written to the app's no-backup files
 * (`noBackupFilesDir/theme/photo.jpg`), which no backup or device transfer copies (the app also has `allowBackup="false"`).
 * Nothing else is kept: not the original, not its name or place. It never leaves the phone. [remove] deletes it; choosing
 * another theme does that too.
 */
object PhotoThemeStore {
    private const val DIR = "theme"
    private const val NAME = "photo.jpg"
    private const val JPEG_QUALITY = 88

    sealed interface Result {
        data class Saved(val width: Int, val height: Int) : Result
        data object Unreadable : Result
        data object TooSmall : Result
        data object TooLarge : Result
    }

    fun file(context: Context): File = File(File(context.noBackupFilesDir, DIR), NAME)

    fun exists(context: Context): Boolean = file(context).isFile

    /** The backdrop of the stored photo with the user's dim and blur, or null when there is none. */
    fun backdrop(context: Context, dimPercent: Int, blur: PhotoBlur): Backdrop.Photo? {
        val f = file(context)
        if (!f.isFile) return null
        return Backdrop.Photo(f.absolutePath, f.lastModified() * 31 + f.length(), dimPercent.coerceIn(PhotoLimits.MIN_DIM, PhotoLimits.MAX_DIM), blur)
    }

    /** Deletes the stored photo (and the picture drawn from it). */
    fun remove(context: Context) {
        val f = file(context)
        f.delete()
        File(f.parentFile, "$NAME.tmp").delete()
        synchronized(this) { cache = null }
    }

    /**
     * Reads [uri] (from the photo picker), checks it, crops, scales and lightly blurs it and stores the result, replacing any
     * earlier photo only when the new one was read completely. Call off the main thread.
     */
    fun import(context: Context, uri: Uri): Result {
        val resolver = context.contentResolver
        return import({ resolver.openInputStream(uri) ?: throw IOException("no stream") }, file(context))
    }

    /** [open] gives a fresh stream of the picture each time it is called (it is read for its size, its rotation and its pixels). */
    internal fun import(open: () -> InputStream, target: File): Result {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            limited(open()).use { BitmapFactory.decodeStream(it, null, bounds) }
            when (PhotoProcessing.check(bounds.outWidth, bounds.outHeight)) {
                PhotoProcessing.Check.UNREADABLE -> return Result.Unreadable
                PhotoProcessing.Check.TOO_SMALL -> return Result.TooSmall
                PhotoProcessing.Check.TOO_LARGE -> return Result.TooLarge
                PhotoProcessing.Check.OK -> Unit
            }
            val rotation = try {
                limited(open()).use { orientationDegrees(ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) }
            } catch (_: Exception) {
                0
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = PhotoProcessing.sampleSize(bounds.outWidth, bounds.outHeight) }
            var bmp = limited(open()).use { BitmapFactory.decodeStream(it, null, opts) } ?: return Result.Unreadable
            if (rotation != 0) {
                val m = Matrix().apply { postRotate(rotation.toFloat()) }
                val turned = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                if (turned !== bmp) bmp.recycle()
                bmp = turned
            }
            val crop = PhotoProcessing.cropRect(bmp.width, bmp.height)
            val size = PhotoProcessing.scaledSize(crop[2], crop[3])
            val cropped = Bitmap.createBitmap(bmp, crop[0], crop[1], crop[2], crop[3])
            val scaled = Bitmap.createScaledBitmap(cropped, size[0], size[1], true)
            if (cropped !== bmp) cropped.recycle()
            if (scaled !== bmp) bmp.recycle()
            val w = scaled.width
            val h = scaled.height
            val px = IntArray(w * h)
            scaled.getPixels(px, 0, w, 0, 0, w, h)
            scaled.recycle()
            PhotoProcessing.boxBlur(px, w, h, PhotoProcessing.LIGHT_BLUR_RADIUS)
            val out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.outputStream().use { if (!out.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)) throw IOException("not written") }
            out.recycle()
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) throw IOException("not stored")
            }
            synchronized(this) { cache = null }
            return Result.Saved(w, h)
        } catch (_: OutOfMemoryError) {
            return Result.TooLarge
        } catch (_: TooLong) {
            return Result.TooLarge
        } catch (_: Exception) {
            return Result.Unreadable
        }
    }

    private fun orientationDegrees(o: Int): Int = when (o) {
        ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
        else -> 0
    }

    private class TooLong : IOException()

    /** Fails once more than [PhotoProcessing.MAX_BYTES] were read, so an endless or giant stream is never taken in whole. */
    private fun limited(s: InputStream): InputStream = object : FilterInputStream(s) {
        private var count = 0L
        private fun add(n: Long) {
            if (n > 0) count += n
            if (count > PhotoProcessing.MAX_BYTES) throw TooLong()
        }
        override fun read(): Int = super.read().also { if (it >= 0) add(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { add(it.toLong()) }
        override fun skip(n: Long): Long = super.skip(n).also { add(it) }
    }

    // ---- the picture the keyboard draws ----

    private var cache: kotlin.Pair<Backdrop.Photo, Bitmap>? = null

    /**
     * The stored photo dimmed and blurred as [b] says, ready to draw (scaled to the keyboard with filtering). Made once and kept
     * for the next view (a fold or unfold makes new views); null when the file is gone or unreadable.
     */
    fun picture(b: Backdrop.Photo): Bitmap? {
        synchronized(this) { cache?.let { if (it.first == b) return it.second } }
        val f = File(b.path)
        if (!f.isFile) return null
        val down = PhotoProcessing.blurDownscale(b.blur)
        val src = try {
            BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = down })
        } catch (_: OutOfMemoryError) {
            null
        } ?: return null
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        src.recycle()
        if (down > 1) PhotoProcessing.boxBlur(px, w, h, 2, passes = 2)
        PhotoProcessing.dim(px, b.dimPercent)
        val out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        synchronized(this) { cache = b to out }
        return out
    }
}
